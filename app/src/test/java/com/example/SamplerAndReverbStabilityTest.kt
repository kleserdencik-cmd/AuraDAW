package com.example

import com.example.audio.InsertFxSpec
import com.example.audio.ReverbProcessor
import com.example.data.EffectType
import com.example.plugins.analog.AuraDivaInstance
import com.example.plugins.analog.AuraDivaParams
import com.example.plugins.analog.DivaChorusMode
import com.example.plugins.analog.DivaFilterModel
import com.example.plugins.effects.verb.AuraVerbInstance
import com.example.plugins.effects.verb.AuraVerbMode
import com.example.plugins.effects.verb.AuraVerbParams
import com.example.plugins.sampler.AuraSamplerInstance
import com.example.plugins.sampler.SoundFont2Parser
import com.example.plugins.wavetable.AuraWaveInstance
import com.example.plugins.wavetable.AuraWaveParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SamplerAndReverbStabilityTest {

    @Test
    fun sf2MultiPresetSwitchingNeverCrashesAndProducesCleanAudio() {
        val tmpDir = java.nio.file.Files.createTempDirectory("sf2_switch_test").toFile()
        try {
            val sf2File = File(tmpDir, "multi_preset_test.sf2")
            writeSyntheticMultiPresetSf2(sf2File)

            // 1. Metadata scan finds all 3 presets
            val index = SoundFont2Parser.parseMetadata(sf2File)
            assertNotNull("Expected valid SF2 metadata index", index)
            val presets = index!!.presetRefs
            assertEquals("Expected 3 presets in synthetic SF2", 3, presets.size)
            assertEquals("Warm Piano", presets[0].name)
            assertEquals("Bright Strings", presets[1].name)
            assertEquals("Deep Bass", presets[2].name)

            // 2. Load Preset 0 -> render -> switch to Preset 1 -> switch to Preset 2
            val sampler = AuraSamplerInstance(44100f)
            val left = FloatArray(512)
            val right = FloatArray(512)

            for (pIdx in 0..2) {
                sampler.loadLibraryAssetSync(sf2File.absolutePath, bank = 0, preset = pIdx)
                sampler.noteOn(60, 0.9f)
                sampler.noteOn(64, 0.85f)
                sampler.noteOn(67, 0.85f)

                var peak = 0f
                for (block in 0 until 8) {
                    sampler.renderStereo(left, right, 512)
                    for (i in 0 until 512) {
                        assertTrue("L sample must be finite", left[i].isFinite())
                        assertTrue("R sample must be finite", right[i].isFinite())
                        peak = maxOf(peak, abs(left[i]), abs(right[i]))
                    }
                }
                assertTrue("Preset $pIdx should emit audible signal (peak=$peak)", peak > 0.01f)
            }

            // 3. Stress rapid async preset switching while audio thread renders concurrently
            for (cycle in 0 until 12) {
                val targetPreset = cycle % 3
                sampler.loadLibraryAsset(sf2File.absolutePath, bank = 0, preset = targetPreset)
                sampler.noteOn(48 + (cycle % 12), 0.8f)
                sampler.renderStereo(left, right, 512)
                for (i in 0 until 512) {
                    assertTrue(left[i].isFinite())
                    assertTrue(right[i].isFinite())
                }
            }
            // Wait briefly for background loader to settle and verify final sync load works
            Thread.sleep(250L)
            sampler.loadLibraryAssetSync(sf2File.absolutePath, bank = 0, preset = 1)
            sampler.noteOn(60, 0.9f)
            sampler.renderStereo(left, right, 512)
            var finalPeak = 0f
            for (i in 0 until 512) {
                finalPeak = maxOf(finalPeak, abs(left[i]), abs(right[i]))
            }
            assertTrue("Final switched preset should play cleanly", finalPeak > 0.01f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun auraWaveAndAuraVerbRenderDensePolyChordsCleanlyAndFast() {
        val sampleRate = 44100f
        val blockSize = 512
        val left = FloatArray(blockSize)
        val right = FloatArray(blockSize)
        val chord = intArrayOf(48, 55, 60, 64, 67, 71, 74, 79)

        val wave = AuraWaveInstance(sampleRate)
        wave.setParameter(AuraWaveParams.OSC1_UNI, 5f)
        wave.setParameter(AuraWaveParams.OSC2_UNI, 4f)
        wave.setParameter(AuraWaveParams.HYPER_MIX, 0.45f)
        wave.setParameter(AuraWaveParams.RESONANCE, 0.45f)

        val verb = AuraVerbInstance(sampleRate)
        verb.setParameter(AuraVerbParams.MIX, 0.45f)
        verb.setParameter(AuraVerbParams.DECAY, 4.5f)
        verb.setParameter(AuraVerbParams.SHIMMER_AMT, 0.5f)
        val legacyReverb = ReverbProcessor()
        val reverbSpec = InsertFxSpec(
            id = 1L,
            pluginId = "legacy_reverb",
            type = EffectType.REVERB,
            isEnabled = true,
            param1 = 0.78f,
            param2 = 0.35f,
            param3 = 0.60f
        )

        val startNs = System.nanoTime()
        for (mode in AuraVerbMode.entries) {
            verb.setParameter(AuraVerbParams.MODE, mode.index.toFloat())
            wave.allNotesOff()
            for (n in chord) wave.noteOn(n, 0.92f)

            var maxPeak = 0f
            // Render ~0.45 seconds per mode (40 blocks * 512 = 20480 samples)
            for (b in 0 until 40) {
                if (b == 18) for (n in chord) wave.noteOff(n)
                wave.renderStereo(left, right, blockSize)
                verb.processStereo(left, right, blockSize)
                for (i in 0 until blockSize) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("AuraWave+AuraVerb(${mode.name}) L NaN/Inf", l.isFinite())
                    assertTrue("AuraWave+AuraVerb(${mode.name}) R NaN/Inf", r.isFinite())
                    val a = maxOf(abs(l), abs(r))
                    if (a > maxPeak) maxPeak = a
                }
            }
            assertTrue("Mode ${mode.name} should produce signal", maxPeak > 0.05f)
            assertTrue("Mode ${mode.name} peak must remain cleanly bounded ($maxPeak)", maxPeak <= 1.05f)
        }

        // Also test built-in ReverbProcessor with dense synth output
        wave.allNotesOff()
        for (n in chord) wave.noteOn(n, 0.95f)
        var legacyMax = 0f
        for (b in 0 until 20) {
            wave.renderStereo(left, right, blockSize)
            legacyReverb.process(left, right, blockSize, reverbSpec, 120.0)
            for (i in 0 until blockSize) {
                assertTrue(left[i].isFinite())
                assertTrue(right[i].isFinite())
                legacyMax = maxOf(legacyMax, abs(left[i]), abs(right[i]))
            }
        }
        assertTrue("Legacy reverb should remain cleanly bounded ($legacyMax)", legacyMax <= 1.05f)

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        // Rendered >2.5 seconds of stereo audio with 8-voice 5x-unison synth + reverb; must be well under real-time
        assertTrue("Synth+Reverb DSP too slow (${elapsedMs}ms for ~2.5s audio)", elapsedMs < 2000.0)
    }

    @Test
    fun auraDivaAllFiltersWithAuraVerbRenderCleanlyAndFast() {
        val sampleRate = 44100f
        val blockSize = 512
        val left = FloatArray(blockSize)
        val right = FloatArray(blockSize)
        val chord = intArrayOf(48, 55, 60, 64, 67, 71, 74, 79)

        val diva = AuraDivaInstance(sampleRate)
        diva.setParameter(AuraDivaParams.CHORUS_MODE, DivaChorusMode.I_PLUS_II.index.toFloat())
        diva.setParameter(AuraDivaParams.WARMTH, 0.55f)
        diva.setParameter(AuraDivaParams.VINTAGE, 0.6f)
        diva.setParameter(AuraDivaParams.RESONANCE, 0.55f)

        val verb = AuraVerbInstance(sampleRate)
        verb.setParameter(AuraVerbParams.MODE, AuraVerbMode.HALL.index.toFloat())
        verb.setParameter(AuraVerbParams.MIX, 0.42f)

        val startNs = System.nanoTime()
        for (model in DivaFilterModel.entries) {
            diva.setParameter(AuraDivaParams.FILTER_MODEL, model.index.toFloat())
            diva.allNotesOff()
            for (n in chord) diva.noteOn(n, 0.92f)

            var maxPeak = 0f
            for (b in 0 until 32) {
                if (b == 16) for (n in chord) diva.noteOff(n)
                diva.renderStereo(left, right, blockSize)
                verb.processStereo(left, right, blockSize)
                for (i in 0 until blockSize) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("AuraDiva(${model.name}) L NaN/Inf", l.isFinite())
                    assertTrue("AuraDiva(${model.name}) R NaN/Inf", r.isFinite())
                    maxPeak = maxOf(maxPeak, abs(l), abs(r))
                }
            }
            assertTrue("AuraDiva ${model.name} should emit audio", maxPeak > 0.04f)
            assertTrue("AuraDiva ${model.name} peak bounded ($maxPeak)", maxPeak <= 1.05f)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertTrue("AuraDiva+AuraVerb DSP too slow (${elapsedMs}ms for ~1.86s audio)", elapsedMs < 1800.0)
    }

    /**
     * Builds a spec-compliant RIFF SoundFont 2.01 file with 3 presets backed by 3 distinct 16-bit waveforms.
     */
    private fun writeSyntheticMultiPresetSf2(outFile: File) {
        val sampleRate = 44100
        val framesPerSample = 4096
        val sampleCount = 3
        val totalSamples = framesPerSample * sampleCount

        // Build PCM16 smpl chunk
        val smplBytes = ByteArray(totalSamples * 2)
        val smplBuf = ByteBuffer.wrap(smplBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (sIdx in 0 until sampleCount) {
            val freq = when (sIdx) {
                0 -> 261.63
                1 -> 329.63
                else -> 130.81
            }
            for (f in 0 until framesPerSample) {
                val phase = (f * freq / sampleRate) % 1.0
                val v = when (sIdx) {
                    0 -> sin(2.0 * PI * phase)
                    1 -> 1.0 - 4.0 * abs(phase - 0.5)
                    else -> 2.0 * phase - 1.0
                }
                smplBuf.putShort((v * 20000.0).toInt().coerceIn(-32767, 32767).toShort())
            }
        }

        // INFO list
        val ifil = chunk("ifil", ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(2).putShort(1).array())
        val inam = chunk("INAM", "SyntheticTestBank\u0000".toByteArray(Charsets.US_ASCII))
        val infoList = listChunk("INFO", concat(ifil, inam))

        // sdta list
        val sdtaList = listChunk("sdta", chunk("smpl", smplBytes))

        // pdta subchunks: 3 presets + EOP, 3 instruments + EOI, 3 samples + EOS
        val presetNames = arrayOf("Warm Piano", "Bright Strings", "Deep Bass")
        val phdr = ByteBuffer.allocate(4 * 38).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) {
            putFixedAscii(phdr, presetNames[i], 20)
            phdr.putShort(i.toShort()) // preset
            phdr.putShort(0)           // bank
            phdr.putShort(i.toShort()) // pbagNdx
            phdr.putInt(0); phdr.putInt(0); phdr.putInt(0)
        }
        putFixedAscii(phdr, "EOP", 20)
        phdr.putShort(255); phdr.putShort(255); phdr.putShort(3)
        phdr.putInt(0); phdr.putInt(0); phdr.putInt(0)

        val pbag = ByteBuffer.allocate(4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0..3) {
            pbag.putShort(i.toShort()) // genNdx
            pbag.putShort(0)           // modNdx
        }

        val pmod = ByteArray(10) // single terminal modulator
        val pgen = ByteBuffer.allocate(4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) {
            pgen.putShort(41)          // instrument generator op = 41
            pgen.putShort(i.toShort()) // inst index
        }
        pgen.putShort(0); pgen.putShort(0) // terminal pgen

        val inst = ByteBuffer.allocate(4 * 22).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) {
            putFixedAscii(inst, "Inst_$i", 20)
            inst.putShort(i.toShort()) // ibagNdx
        }
        putFixedAscii(inst, "EOI", 20)
        inst.putShort(3)

        val ibag = ByteBuffer.allocate(4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0..3) {
            ibag.putShort((i * 2).toShort()) // 2 generators per zone: sampleModes + sampleID
            ibag.putShort(0)
        }

        val imod = ByteArray(10)
        val igen = ByteBuffer.allocate((3 * 2 + 1) * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) {
            igen.putShort(54); igen.putShort(1)          // sampleModes = loop continuous
            igen.putShort(53); igen.putShort(i.toShort()) // sampleID = i
        }
        igen.putShort(0); igen.putShort(0)

        val shdr = ByteBuffer.allocate(4 * 46).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) {
            val start = i * framesPerSample
            val end = start + framesPerSample
            putFixedAscii(shdr, "Wave_$i", 20)
            shdr.putInt(start)
            shdr.putInt(end)
            shdr.putInt(start + 128)
            shdr.putInt(end - 128)
            shdr.putInt(sampleRate)
            shdr.put(60.toByte()) // originalPitch
            shdr.put(0.toByte())  // pitchCorrection
            shdr.putShort(0)      // sampleLink
            shdr.putShort(1)      // monoSample
        }
        putFixedAscii(shdr, "EOS", 20)
        shdr.put(ByteArray(26))

        val pdtaList = listChunk(
            "pdta",
            concat(
                chunk("phdr", phdr.array()),
                chunk("pbag", pbag.array()),
                chunk("pmod", pmod),
                chunk("pgen", pgen.array()),
                chunk("inst", inst.array()),
                chunk("ibag", ibag.array()),
                chunk("imod", imod),
                chunk("igen", igen.array()),
                chunk("shdr", shdr.array())
            )
        )

        val body = concat(infoList, sdtaList, pdtaList)
        val riff = ByteBuffer.allocate(12 + body.size).order(ByteOrder.LITTLE_ENDIAN)
        riff.put("RIFF".toByteArray(Charsets.US_ASCII))
        riff.putInt(4 + body.size)
        riff.put("sfbk".toByteArray(Charsets.US_ASCII))
        riff.put(body)
        outFile.writeBytes(riff.array())
    }

    private fun putFixedAscii(buf: ByteBuffer, text: String, len: Int) {
        val bytes = text.toByteArray(Charsets.US_ASCII)
        val count = minOf(bytes.size, len - 1)
        buf.put(bytes, 0, count)
        for (i in count until len) buf.put(0)
    }

    private fun chunk(id: String, payload: ByteArray): ByteArray {
        val pad = payload.size and 1
        val out = ByteBuffer.allocate(8 + payload.size + pad).order(ByteOrder.LITTLE_ENDIAN)
        out.put(id.toByteArray(Charsets.US_ASCII))
        out.putInt(payload.size)
        out.put(payload)
        if (pad == 1) out.put(0)
        return out.array()
    }

    private fun listChunk(type: String, inner: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(12 + inner.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("LIST".toByteArray(Charsets.US_ASCII))
        out.putInt(4 + inner.size)
        out.put(type.toByteArray(Charsets.US_ASCII))
        out.put(inner)
        return out.array()
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        for (a in arrays) baos.write(a)
        return baos.toByteArray()
    }
}
