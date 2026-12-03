package com.example.plugins.fm

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Comprehensive JVM unit test suite for **AuraDX** (`aura_dx`):
 * 1. Synthetic Yamaha DX7 `VMEM` (4104 bytes), Raw `4096B`, and `VCED` (163 bytes) `.syx` round-trip unpacking
 *    verifying all 6 operators (in reverse DX7 wire order OP6..OP1), algorithm, feedback, Pitch EG, LFO, and 10-byte ASCII names.
 * 2. Full DSP stability & audio output verification across ALL 32 DX7 algorithms (`renderStereo()` over 1024+ samples
 *    with zero NaN/Inf/overload and audible signal).
 * 3. All 20 built-in studio presets render cleanly + Edisyn-style `AuraDxMutator` strictly preserves tuning & ratios.
 */
class AuraDxTest {

    // -------------------------------------------------------------------------
    // Helpers to pack authentic Yamaha DX7 VMEM (4104B) and VCED (163B) buffers
    // -------------------------------------------------------------------------

    private fun packVmemVoice(voice: Dx7VoicePatch): ByteArray {
        val out = ByteArray(128)
        // DX7 stores operators in reverse order: slot 0 = OP6 .. slot 5 = OP1
        for (slot in 0 until 6) {
            val opIdx = 5 - slot
            val op = voice.operators[opIdx]
            val o = slot * 17
            out[o + 0] = (op.r1 and 0x7F).toByte()
            out[o + 1] = (op.r2 and 0x7F).toByte()
            out[o + 2] = (op.r3 and 0x7F).toByte()
            out[o + 3] = (op.r4 and 0x7F).toByte()
            out[o + 4] = (op.l1 and 0x7F).toByte()
            out[o + 5] = (op.l2 and 0x7F).toByte()
            out[o + 6] = (op.l3 and 0x7F).toByte()
            out[o + 7] = (op.l4 and 0x7F).toByte()
            out[o + 8] = (op.breakPoint and 0x7F).toByte()
            out[o + 9] = (op.leftDepth and 0x7F).toByte()
            out[o + 10] = (op.rightDepth and 0x7F).toByte()
            out[o + 11] = ((op.leftCurve and 0x03) or ((op.rightCurve and 0x03) shl 2)).toByte()
            val rawDet = (op.detune + 7).coerceIn(0, 14)
            out[o + 12] = ((op.rateScale and 0x07) or ((rawDet and 0x0F) shl 3)).toByte()
            out[o + 13] = ((op.ampModSens and 0x03) or ((op.velSens and 0x07) shl 2)).toByte()
            out[o + 14] = (op.outputLevel and 0x7F).toByte()
            out[o + 15] = ((op.oscMode and 0x01) or ((op.freqCoarse and 0x1F) shl 1)).toByte()
            out[o + 16] = (op.freqFine and 0x7F).toByte()
        }
        val g = 102
        out[g + 0] = (voice.pegR1 and 0x7F).toByte()
        out[g + 1] = (voice.pegR2 and 0x7F).toByte()
        out[g + 2] = (voice.pegR3 and 0x7F).toByte()
        out[g + 3] = (voice.pegR4 and 0x7F).toByte()
        out[g + 4] = (voice.pegL1 and 0x7F).toByte()
        out[g + 5] = (voice.pegL2 and 0x7F).toByte()
        out[g + 6] = (voice.pegL3 and 0x7F).toByte()
        out[g + 7] = (voice.pegL4 and 0x7F).toByte()
        out[g + 8] = (voice.algorithm and 0x1F).toByte()
        out[g + 9] = ((voice.feedback and 0x07) or (if (voice.oscKeySync) 0x08 else 0)).toByte()
        out[g + 10] = (voice.lfoSpeed and 0x7F).toByte()
        out[g + 11] = (voice.lfoDelay and 0x7F).toByte()
        out[g + 12] = (voice.lfoPmd and 0x7F).toByte()
        out[g + 13] = (voice.lfoAmd and 0x7F).toByte()
        out[g + 14] = (
            (if (voice.lfoSync) 0x01 else 0) or
                ((voice.lfoWave and 0x07) shl 1) or
                ((voice.pitchModSens and 0x07) shl 4)
            ).toByte()
        out[g + 15] = (voice.transpose and 0x7F).toByte()

        val padded = voice.name.padEnd(10, ' ').take(10)
        for (i in 0 until 10) {
            out[g + 16 + i] = (padded[i].code and 0x7F).toByte()
        }
        return out
    }

    private fun buildSyntheticVmemBank4104(voices: List<Dx7VoicePatch>): ByteArray {
        require(voices.size == 32)
        val syx = ByteArray(4104)
        syx[0] = 0xF0.toByte()
        syx[1] = 0x43.toByte()
        syx[2] = 0x00.toByte()
        syx[3] = 0x09.toByte() // 32-voice VMEM
        syx[4] = 0x20.toByte() // 4096 = 0x20 << 7 | 0x00
        syx[5] = 0x00.toByte()
        for (v in 0 until 32) {
            val packed = packVmemVoice(voices[v])
            System.arraycopy(packed, 0, syx, 6 + v * 128, 128)
        }
        syx[4102] = Dx7SysexParser.computeChecksum(syx, 6, 4096).toByte()
        syx[4103] = 0xF7.toByte()
        return syx
    }

    private fun buildSyntheticVced163(voice: Dx7VoicePatch): ByteArray {
        val syx = ByteArray(163)
        syx[0] = 0xF0.toByte()
        syx[1] = 0x43.toByte()
        syx[2] = 0x00.toByte()
        syx[3] = 0x00.toByte() // Single-voice VCED
        syx[4] = 0x01.toByte() // 155 = (1 << 7) | 27 (0x1B)
        syx[5] = 0x1B.toByte()
        for (slot in 0 until 6) {
            val opIdx = 5 - slot
            val op = voice.operators[opIdx]
            val o = 6 + slot * 21
            syx[o + 0] = op.r1.toByte()
            syx[o + 1] = op.r2.toByte()
            syx[o + 2] = op.r3.toByte()
            syx[o + 3] = op.r4.toByte()
            syx[o + 4] = op.l1.toByte()
            syx[o + 5] = op.l2.toByte()
            syx[o + 6] = op.l3.toByte()
            syx[o + 7] = op.l4.toByte()
            syx[o + 8] = op.breakPoint.toByte()
            syx[o + 9] = op.leftDepth.toByte()
            syx[o + 10] = op.rightDepth.toByte()
            syx[o + 11] = op.leftCurve.toByte()
            syx[o + 12] = op.rightCurve.toByte()
            syx[o + 13] = op.rateScale.toByte()
            syx[o + 14] = op.ampModSens.toByte()
            syx[o + 15] = op.velSens.toByte()
            syx[o + 16] = op.outputLevel.toByte()
            syx[o + 17] = op.oscMode.toByte()
            syx[o + 18] = op.freqCoarse.toByte()
            syx[o + 19] = op.freqFine.toByte()
            syx[o + 20] = (op.detune + 7).toByte()
        }
        val g = 6 + 126
        syx[g + 0] = voice.pegR1.toByte()
        syx[g + 1] = voice.pegR2.toByte()
        syx[g + 2] = voice.pegR3.toByte()
        syx[g + 3] = voice.pegR4.toByte()
        syx[g + 4] = voice.pegL1.toByte()
        syx[g + 5] = voice.pegL2.toByte()
        syx[g + 6] = voice.pegL3.toByte()
        syx[g + 7] = voice.pegL4.toByte()
        syx[g + 8] = voice.algorithm.toByte()
        syx[g + 9] = voice.feedback.toByte()
        syx[g + 10] = (if (voice.oscKeySync) 1 else 0).toByte()
        syx[g + 11] = voice.lfoSpeed.toByte()
        syx[g + 12] = voice.lfoDelay.toByte()
        syx[g + 13] = voice.lfoPmd.toByte()
        syx[g + 14] = voice.lfoAmd.toByte()
        syx[g + 15] = (if (voice.lfoSync) 1 else 0).toByte()
        syx[g + 16] = voice.lfoWave.toByte()
        syx[g + 17] = voice.pitchModSens.toByte()
        syx[g + 18] = voice.transpose.toByte()
        val padded = voice.name.padEnd(10, ' ').take(10)
        for (i in 0 until 10) {
            syx[g + 19 + i] = (padded[i].code and 0x7F).toByte()
        }
        syx[161] = Dx7SysexParser.computeChecksum(syx, 6, 155).toByte()
        syx[162] = 0xF7.toByte()
        return syx
    }

    private fun sampleVoice(idx: Int): Dx7VoicePatch {
        val ops = List(6) { opIdx ->
            Dx7OperatorPatch(
                r1 = 90 - opIdx * 3,
                r2 = 60 + opIdx * 2,
                r3 = 40 + opIdx,
                r4 = 55 + opIdx * 2,
                l1 = 99 - opIdx,
                l2 = 75 - opIdx * 4,
                l3 = 50 - opIdx * 5,
                l4 = 0,
                breakPoint = 39 + opIdx,
                leftDepth = opIdx * 5,
                rightDepth = 12 + opIdx * 3,
                leftCurve = opIdx and 3,
                rightCurve = (opIdx + 1) and 3,
                rateScale = (opIdx + 1) and 7,
                detune = opIdx - 3, // -3..+2
                ampModSens = opIdx and 3,
                velSens = (opIdx + 2) and 7,
                outputLevel = (99 - opIdx * 7).coerceIn(0, 99),
                oscMode = if (opIdx == 5) 1 else 0,
                freqCoarse = (opIdx * 2 + 1) and 31,
                freqFine = (opIdx * 13) % 99
            )
        }
        return Dx7VoicePatch(
            name = "E.PIANO %02d".format(idx + 1),
            operators = ops,
            pegR1 = 88, pegR2 = 77, pegR3 = 66, pegR4 = 55,
            pegL1 = 62, pegL2 = 50, pegL3 = 50, pegL4 = 48,
            algorithm = idx % 32,
            feedback = (idx + 3) % 8,
            oscKeySync = (idx % 2 == 0),
            lfoSpeed = 35 + idx,
            lfoDelay = 10,
            lfoPmd = 18,
            lfoAmd = 24,
            lfoSync = (idx % 3 == 0),
            lfoWave = idx % 6,
            pitchModSens = (idx + 1) % 8,
            transpose = 12 + (idx % 25)
        )
    }

    @Test
    fun vmem4104AndRaw4096AndVced163UnpackAllSixOperatorsAccurately() {
        val expectedVoices = List(32) { sampleVoice(it) }

        // 1. 4104-byte VMEM SysEx bank
        val vmemBytes = buildSyntheticVmemBank4104(expectedVoices)
        assertEquals(4104, vmemBytes.size)
        val parsedVmem = Dx7SysexParser.parseBytes(vmemBytes, bankName = "ROM1A")
        assertNotNull("VMEM 4104B should parse", parsedVmem)
        assertEquals(Dx7SysexFormat.VMEM_32, parsedVmem!!.format)
        assertEquals(32, parsedVmem.voices.size)

        for (i in 0 until 32) {
            assertEquals("Voice #$i mismatch in VMEM 4104B", expectedVoices[i], parsedVmem.voices[i])
        }

        // 2. Raw 4096-byte dump (stripped F0..F7 header & checksum)
        val raw4096 = vmemBytes.copyOfRange(6, 6 + 4096)
        assertEquals(4096, raw4096.size)
        val parsedRaw = Dx7SysexParser.parseBytes(raw4096, bankName = "RAW_BANK")
        assertNotNull("Raw 4096B should parse", parsedRaw)
        assertEquals(Dx7SysexFormat.RAW_4096, parsedRaw!!.format)
        assertEquals(32, parsedRaw.voices.size)
        assertEquals(expectedVoices[0], parsedRaw.voices[0])
        assertEquals(expectedVoices[31], parsedRaw.voices[31])

        // 3. Single-voice 163-byte VCED SysEx patch
        val targetVoice = sampleVoice(17).copy(name = "BASS 80S")
        val vcedBytes = buildSyntheticVced163(targetVoice)
        assertEquals(163, vcedBytes.size)
        val parsedVced = Dx7SysexParser.parseBytes(vcedBytes, bankName = "SINGLE")
        assertNotNull("VCED 163B should parse", parsedVced)
        assertEquals(Dx7SysexFormat.VCED_SINGLE, parsedVced!!.format)
        assertEquals(1, parsedVced.voices.size)
        assertEquals(targetVoice, parsedVced.voices[0])
    }

    @Test
    fun all32AlgorithmsRender1024SamplesCleanlyWithoutNanInfOrOverload() {
        val sampleRate = 44100f
        val frames = 1024
        val left = FloatArray(frames)
        val right = FloatArray(frames)

        for (algIdx in 0 until 32) {
            val synth = AuraDxInstance(sampleRate)
            // Configure every operator with musical audible levels & high feedback
            synth.setParameter(AuraDxParams.ALGORITHM, algIdx.toFloat())
            synth.setParameter(AuraDxParams.FEEDBACK, 7f)
            synth.setParameter(AuraDxParams.FM_BRIGHT, 0.35f)
            synth.setParameter(AuraDxParams.CHORUS, 0.45f)
            synth.setParameter(AuraDxParams.WARM_TONE, 0.85f)
            synth.setParameter(AuraDxParams.MASTER_GAIN, 0.90f)
            for (n in 1..6) {
                synth.setParameter(AuraDxParams.opKey(n, "on"), 1f)
                synth.setParameter(AuraDxParams.opKey(n, "lvl"), 92f)
                synth.setParameter(AuraDxParams.opKey(n, "coarse"), n.toFloat())
                synth.setParameter(AuraDxParams.opKey(n, "r1"), 99f)
                synth.setParameter(AuraDxParams.opKey(n, "l1"), 99f)
                synth.setParameter(AuraDxParams.opKey(n, "l3"), 80f)
            }

            // Trigger 4-note chord
            synth.noteOn(60, 0.92f)
            synth.noteOn(64, 0.88f)
            synth.noteOn(67, 0.85f)
            synth.noteOn(71, 0.80f)

            left.fill(0f)
            right.fill(0f)
            synth.renderStereo(left, right, frames)

            var maxAbs = 0f
            var energy = 0.0
            for (i in 0 until frames) {
                val l = left[i]
                val r = right[i]
                assertFalse("Alg ${algIdx + 1} produced NaN/Inf at L[$i]", !l.isFinite())
                assertFalse("Alg ${algIdx + 1} produced NaN/Inf at R[$i]", !r.isFinite())
                val a = maxOf(abs(l), abs(r))
                if (a > maxAbs) maxAbs = a
                energy += (l * l + r * r)
            }

            assertTrue("Alg ${algIdx + 1} produced silence (energy=$energy)", energy > 1e-4)
            assertTrue("Alg ${algIdx + 1} overloaded ceiling (peak=$maxAbs)", maxAbs <= 1.05f)
        }
    }

    @Test
    fun all20FactoryPresetsRenderCleanlyAndMutatorPreservesPitchAndRatios() {
        assertEquals(20, AuraDxPresets.allPresets.size)
        val desc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_DX)
        assertNotNull("AuraDX must be registered in AuraPluginRegistry", desc)
        assertEquals("AuraDX", desc!!.name)
        assertEquals("FM-6OP", desc.badge)
        assertTrue(desc.supportsExternalLibraries)
        assertEquals(listOf("syx"), desc.supportedExtensions)

        val frames = 4096
        val left = FloatArray(frames)
        val right = FloatArray(frames)

        for (preset in AuraDxPresets.allPresets) {
            val inst = AuraPluginRegistry.createInstrument(AuraPluginIds.AURA_DX, 44100f)
            preset.params.forEach { (k, v) -> inst.setParameter(k, v) }
            inst.noteOn(60, 0.9f)
            inst.noteOn(67, 0.85f)
            left.fill(0f)
            right.fill(0f)
            inst.renderStereo(left, right, frames)

            var peak = 0f
            var energy = 0.0
            for (i in 0 until frames) {
                assertTrue("Preset ${preset.name} NaN/Inf", left[i].isFinite() && right[i].isFinite())
                peak = maxOf(peak, abs(left[i]), abs(right[i]))
                energy += (left[i] * left[i] + right[i] * right[i])
            }
            assertTrue("Preset ${preset.name} silent", energy > 1e-5)
            assertTrue("Preset ${preset.name} overloaded ($peak)", peak <= 1.05f)
        }

        // Verify Edisyn-style AuraDxMutator never alters frequencies, ratios, detune, transpose, or Pitch EG
        val base = AuraDxPresets.defaultPreset().params
        val mutated = AuraDxMutator.mutate(base, Random(42))
        assertEquals(base[AuraDxParams.ALGORITHM], mutated[AuraDxParams.ALGORITHM])
        assertEquals(base[AuraDxParams.TRANSPOSE], mutated[AuraDxParams.TRANSPOSE])
        assertEquals(base[AuraDxParams.PEG_L1], mutated[AuraDxParams.PEG_L1])
        assertEquals(base[AuraDxParams.PEG_R1], mutated[AuraDxParams.PEG_R1])
        val alg = Dx7Algorithms.get((base[AuraDxParams.ALGORITHM] ?: 4f).roundToInt())
        for (i in 0 until 6) {
            val n = i + 1
            assertEquals(base[AuraDxParams.opKey(n, "mode")], mutated[AuraDxParams.opKey(n, "mode")])
            assertEquals(base[AuraDxParams.opKey(n, "coarse")], mutated[AuraDxParams.opKey(n, "coarse")])
            assertEquals(base[AuraDxParams.opKey(n, "fine")], mutated[AuraDxParams.opKey(n, "fine")])
            assertEquals(base[AuraDxParams.opKey(n, "det")], mutated[AuraDxParams.opKey(n, "det")])
            if (alg.isCarrier(i)) {
                assertEquals(
                    "Mutator must not alter Carrier OP$n output level",
                    base[AuraDxParams.opKey(n, "lvl")],
                    mutated[AuraDxParams.opKey(n, "lvl")]
                )
            }
        }
    }
}
