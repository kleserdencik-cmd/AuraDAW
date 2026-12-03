package com.example

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.PluginParamsJson
import com.example.plugins.wavetable.AuraWaveInstance
import com.example.plugins.wavetable.AuraWaveMutator
import com.example.plugins.wavetable.AuraWaveParams
import com.example.plugins.wavetable.AuraWavePresetCategory
import com.example.plugins.wavetable.AuraWavePresets
import com.example.plugins.wavetable.AuraWavetableBank
import com.example.plugins.wavetable.VitalPresetImporter
import com.example.plugins.wavetable.WT_FRAME_SIZE
import com.example.plugins.wavetable.WT_MIP_LEVELS
import com.example.plugins.wavetable.WavetableBuilder
import com.example.plugins.wavetable.computeHarmonicEnergyAbove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuraWaveTest {

    @Test
    fun registryContainsAuraWaveWith30PresetsAndQuickTileParams() {
        val desc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_WAVE)
        assertNotNull(desc)
        desc!!
        assertEquals("AuraWave", desc.name)
        assertEquals(PluginCategory.SYNTH, desc.category)
        assertEquals("WAVETABLE", desc.badge)
        assertTrue(desc.supportsExternalLibraries)
        assertEquals(listOf("vital", "wav"), desc.supportedExtensions)
        assertEquals(
            listOf(AuraWaveParams.OSC1_POS, AuraWaveParams.CUTOFF, AuraWaveParams.LFO1_MOD, AuraWaveParams.ENV1_REL),
            desc.quickTileParamIds
        )
        assertEquals(30, desc.presets.size)
        assertEquals(30, desc.presets.map { it.id }.toSet().size)
        assertEquals(10, AuraWavePresets.filterByCategory(AuraWavePresetCategory.CLASSICS).size)
        assertEquals(20, AuraWavePresets.filterByCategory(AuraWavePresetCategory.TIKTOK).size)
        for (cat in AuraWavePresetCategory.entries) {
            assertTrue("Category ${cat.label} must contain presets", AuraWavePresets.filterByCategory(cat).isNotEmpty())
        }
        val requiredTables = listOf(
            "Analog Saw", "Pure Square", "Triangle", "Sine", "Acid",
            "Vocal Formant", "Metallic Bell", "Organ Harmonics", "Glass Bell",
            "Hollow Pad", "Digital FM", "Harsh Bass"
        )
        for (name in requiredTables) {
            assertTrue("Missing required wavetable: $name", name in AuraWavetableBank.BUILTIN_NAMES)
        }
    }

    @Test
    fun mipMapGenerationSuppressesHighHarmonicsToPreventAliasing() {
        // Generate an un-bandlimited geometric sawtooth (rich in high harmonics up to bin 1023)
        val saw = FloatArray(WT_FRAME_SIZE) { i -> 2f * (i.toFloat() / WT_FRAME_SIZE) - 1f }
        val wt = WavetableBuilder.build("test_saw", "Test Saw", listOf(saw))

        assertEquals(1, wt.frameCount)
        assertEquals(WT_MIP_LEVELS, wt.mipData.size)
        for (mip in 0 until WT_MIP_LEVELS) {
            assertEquals(WT_FRAME_SIZE, wt.mipData[mip].size)
            for (s in wt.mipData[mip]) {
                assertTrue("Sample in mip $mip must be finite", s.isFinite())
                assertTrue("Sample in mip $mip out of range", abs(s) <= 1.25f)
            }
        }

        val energyMip0 = computeHarmonicEnergyAbove(wt.mipData[0], 16)
        val energyMip7 = computeHarmonicEnergyAbove(wt.mipData[7], 16)
        assertTrue("Mip 0 should retain rich upper harmonics ($energyMip0)", energyMip0 > 1.0)
        assertTrue(
            "Mip 7 (max 4 harmonics) must strongly suppress energy above bin 16 (mip0=$energyMip0, mip7=$energyMip7)",
            energyMip7 < energyMip0 * 0.001
        )
    }

    @Test
    fun builtinWavetableBankProvides16Tables() {
        assertEquals(16, AuraWavetableBank.BUILTIN_COUNT)
        for (i in 0 until AuraWavetableBank.BUILTIN_COUNT) {
            val wt = AuraWavetableBank.getBuiltin(i)
            assertTrue("Built-in table $i should have >= 1 frame", wt.frameCount >= 1)
            assertEquals(WT_MIP_LEVELS, wt.mipData.size)
            val s = wt.sample(0.01f, 0.5f, 0.25f)
            assertTrue("Built-in table $i sample must be finite", s.isFinite())
        }
    }

    @Test
    fun vitalJsonParserExtractsSettingsModulationsLfoAndWaveData() {
        // Create Base64 little-endian Float32[2048] sine+3rd harmonic wave_data
        val bb = ByteBuffer.allocate(WT_FRAME_SIZE * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until WT_FRAME_SIZE) {
            val p = 2.0 * PI * i / WT_FRAME_SIZE
            bb.putFloat((0.75 * sin(p) + 0.25 * sin(3.0 * p)).toFloat())
        }
        val waveB64 = Base64.getEncoder().encodeToString(bb.array())

        val vitalJson = """
            {
              "preset_name": "Cyber Vital Lead",
              "settings": {
                "osc_1_on": 1.0,
                "osc_1_wave_frame": 128.0,
                "osc_1_unison_voices": 5.0,
                "osc_1_unison_detune": 4.0,
                "osc_1_distortion_type": 4,
                "osc_1_distortion_amount": 0.6,
                "osc_2_on": 1.0,
                "osc_2_transpose": 12.0,
                "filter_1_on": 1.0,
                "filter_1_cutoff": 72.0,
                "filter_1_resonance": 0.45,
                "filter_1_drive": 8.0,
                "chorus_on": 1.0,
                "chorus_dry_wet": 0.42,
                "distortion_on": 1.0,
                "distortion_type": 2,
                "distortion_mix": 0.55,
                "polyphony": 1.0,
                "portamento_time": -4.0,
                "modulation_1_amount": 0.65,
                "modulation_2_amount": 0.50,
                "modulations": [
                  { "source": "lfo_1", "destination": "filter_1_cutoff" },
                  { "source": "env_2", "destination": "filter_1_cutoff" },
                  { "source": "unsupported_mod_xyz", "destination": "unknown_dest" }
                ],
                "lfos": [
                  { "points": [0.0, 1.0, 0.5, 0.0, 1.0, 1.0] }
                ],
                "wavetables": [
                  {
                    "name": "Custom Vital Wave",
                    "groups": [
                      {
                        "components": [
                          {
                            "keyframes": [
                              { "wave_data": "$waveB64" }
                            ]
                          }
                        ]
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val res = VitalPresetImporter.parseVitalJson(vitalJson, "Fallback")
        assertNotNull(res)
        res!!
        assertEquals("Cyber Vital Lead", res.name)
        assertEquals(0.5f, res.params[AuraWaveParams.OSC1_POS]!!, 0.01f)
        assertEquals(5f, res.params[AuraWaveParams.OSC1_UNI]!!, 0.01f)
        assertEquals(1f, res.params[AuraWaveParams.OSC1_WARP_MODE]!!, 0.01f) // Bend
        assertEquals(1f, res.params[AuraWaveParams.MONO_MODE]!!, 0.01f)
        assertEquals(0.50f, res.params[AuraWaveParams.FLT_ENV2]!!, 0.01f)
        assertEquals(1f, res.params[AuraWaveParams.modSrcKey(1)]!!, 0.01f) // LFO 1
        assertEquals(3f, res.params[AuraWaveParams.modDstKey(1)]!!, 0.01f) // Cutoff
        assertEquals(6f, res.params[AuraWaveParams.LFO1_SHAPE]!!, 0.01f) // Custom LFO curve
        assertNotNull(res.params["lfo1_p32"])
        assertNotNull(res.osc1Table)
        val table = res.osc1Table!!
        assertEquals(1, table.frameCount)
        assertEquals(WT_MIP_LEVELS, table.mipData.size)

        // Corrupt input returns null safely without throwing
        assertNull(VitalPresetImporter.parseVitalJson("not valid json {{{"))
    }

    @Test
    fun wavWavetableImporterDecodesPcm16AndFloat32MultiFrameTables() {
        val pcmBytes = buildSyntheticWavPcm16(framesCount = 4)
        val pcmWt = VitalPresetImporter.loadWavetableFromWavBytes(pcmBytes, "pcm_wt", "PCM WT")
        assertNotNull(pcmWt)
        assertEquals(4, pcmWt!!.frameCount)
        assertEquals(WT_MIP_LEVELS, pcmWt.mipData.size)
        assertTrue(pcmWt.sample(0.01f, 0.5f, 0.25f).isFinite())

        val floatBytes = buildSyntheticWavFloat32(framesCount = 3)
        val floatWt = VitalPresetImporter.loadWavetableFromWavBytes(floatBytes, "flt_wt", "Float WT")
        assertNotNull(floatWt)
        assertEquals(3, floatWt!!.frameCount)
        assertEquals(WT_MIP_LEVELS, floatWt.mipData.size)
        assertTrue(floatWt.sample(0.01f, 0.7f, 0.33f).isFinite())
    }

    @Test
    fun renderStereoProducesCleanFiniteAudioAcrossAllFeatures() {
        val inst = AuraWaveInstance(44100f)
        inst.setBpm(128.0)

        // Test heavy preset: Unison 7, FM warp, LP24 + Drive, LFO wobble mod matrix, Hyper + Wavefold
        val jumpUpFrog = AuraWavePresets.allPresets.first { it.id == "aw_tiktok_jumpup_frog" }
        for ((k, v) in jumpUpFrog.params) {
            inst.setParameter(k, v)
        }
        inst.setParameter(AuraWaveParams.MONO_MODE, 0f)
        inst.setParameter(AuraWaveParams.OSC1_UNI, 7f)
        inst.setParameter(AuraWaveParams.HYPER_MIX, 0.5f)
        inst.setParameter(AuraWaveParams.HYPER_DIM, 0.5f)
        inst.setParameter(AuraWaveParams.DIST_TYPE, 2f) // Wavefold
        inst.setParameter(AuraWaveParams.DIST_MIX, 0.5f)

        val block = 512
        val left = FloatArray(block)
        val right = FloatArray(block)

        // Play polyphonic chord across all 5 filter types
        inst.noteOn(48, 0.9f)
        inst.noteOn(55, 0.85f)
        inst.noteOn(60, 0.8f)

        var sumSq = 0.0
        var totalSamples = 0

        for (flt in 0..4) {
            inst.setParameter(AuraWaveParams.FLT_TYPE, flt.toFloat())
            for (b in 0 until 6) {
                inst.renderStereo(left, right, block)
                for (i in 0 until block) {
                    val l = left[i]
                    val r = right[i]
                    assertFalse("Left sample NaN at filter $flt", l.isNaN())
                    assertFalse("Right sample NaN at filter $flt", r.isNaN())
                    assertTrue("Left sample Infinite at filter $flt", l.isFinite())
                    assertTrue("Right sample Infinite at filter $flt", r.isFinite())
                    assertTrue("Left sample out of safe ceiling", abs(l) <= 1.05f)
                    assertTrue("Right sample out of safe ceiling", abs(r) <= 1.05f)
                    sumSq += l * l + r * r
                    totalSamples += 2
                }
            }
        }

        val rms = sqrt(sumSq / totalSamples)
        assertTrue("Rendered audio should be non-silent (rms=$rms)", rms > 0.005)

        // Test Mono Legato + Glide transition
        inst.allNotesOff()
        inst.setParameter(AuraWaveParams.MONO_MODE, 1f)
        inst.setParameter(AuraWaveParams.GLIDE, 0.45f)
        inst.noteOn(45, 0.9f)
        inst.renderStereo(left, right, block)
        inst.noteOn(57, 0.9f)
        inst.renderStereo(left, right, block)
        inst.noteOff(57)
        inst.renderStereo(left, right, block)
        for (i in 0 until block) {
            assertTrue(left[i].isFinite() && right[i].isFinite())
        }
    }

    @Test
    fun env2ToPitchPunchAndLfo1ToLevelStutterWorkAudibly() {
        val block = 512
        val left = FloatArray(block)
        val right = FloatArray(block)

        // 1. Env 2 -> Pitch punch on Amapiano Log Drum & Montagem Funk Sub
        for (id in listOf("aw_tiktok_amapiano_logdrum", "aw_tiktok_montagem_sub")) {
            val preset = AuraWavePresets.allPresets.first { it.id == id }
            val inst = AuraWaveInstance(44100f)
            inst.setBpm(128.0)
            preset.params.forEach { (k, v) -> inst.setParameter(k, v) }
            inst.noteOn(48, 0.9f)
            var peak = 0f
            var sumSq = 0.0
            repeat(24) {
                inst.renderStereo(left, right, block)
                for (i in 0 until block) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("$id sample must be finite", l.isFinite() && r.isFinite())
                    val a = maxOf(abs(l), abs(r))
                    if (a > peak) peak = a
                    sumSq += l * l + r * r
                }
            }
            val rms = sqrt(sumSq / (24 * block * 2))
            assertTrue("$id must produce punchy attack (peak=$peak, rms=$rms)", peak > 0.15f && rms > 0.04)
        }

        // 2. LFO 1 -> Level rhythmic stutter gate on Stutter House Pad (1/16 @ 128 BPM)
        val stutter = AuraWavePresets.allPresets.first { it.id == "aw_tiktok_stutter_house" }
        val inst = AuraWaveInstance(44100f)
        inst.setBpm(128.0)
        stutter.params.forEach { (k, v) -> inst.setParameter(k, v) }
        inst.noteOn(60, 0.85f)
        inst.noteOn(64, 0.85f)
        inst.noteOn(67, 0.85f)

        // Let attack settle, then measure block RMS across ~0.7s of 1/16 stutter pulses
        val blockRms = mutableListOf<Double>()
        var peak = 0f
        repeat(60) { idx ->
            inst.renderStereo(left, right, block)
            var sq = 0.0
            for (i in 0 until block) {
                val l = left[i]
                val r = right[i]
                assertTrue("Stutter House sample must be finite", l.isFinite() && r.isFinite())
                peak = maxOf(peak, abs(l), abs(r))
                sq += l * l + r * r
            }
            if (idx >= 8) {
                blockRms.add(sqrt(sq / (block * 2)))
            }
        }
        val maxRms = blockRms.maxOrNull() ?: 0.0
        val minRms = blockRms.minOrNull() ?: 0.0
        assertTrue("Stutter House must not hard-clip (peak=$peak)", peak <= 0.995f)
        assertTrue(
            "LFO 1 -> Level must create strong rhythmic gating contrast (max=$maxRms, min=$minRms)",
            maxRms > 0.08 && minRms < maxRms * 0.55
        )
    }

    @Test
    fun all30PresetsAreLoudnessCalibratedWithoutClipping() {
        val sr = 44100f
        val block = 512
        val left = FloatArray(block)
        val right = FloatArray(block)
        val totalBlocks = 96 // ~1.11s at 44.1kHz
        val releaseBlock = 64 // ~0.74s note hold

        val outOfRange = mutableListOf<String>()
        for (entry in AuraWavePresets.categorizedPresets) {
            val preset = entry.preset
            val inst = AuraWaveInstance(sr)
            inst.setBpm(128.0)
            preset.params.forEach { (k, v) -> inst.setParameter(k, v) }

            val isMono = (preset.params[AuraWaveParams.MONO_MODE] ?: 0f) >= 0.5f
            val isBass = entry.primaryType == AuraWavePresetCategory.BASS
            val notes = when {
                isBass -> intArrayOf(48)
                isMono -> intArrayOf(60)
                else -> intArrayOf(60, 64, 67)
            }
            for (n in notes) inst.noteOn(n, 0.85f)

            var peak = 0f
            var activeSumSq = 0.0
            var activeCount = 0

            for (b in 0 until totalBlocks) {
                if (b == releaseBlock) {
                    for (n in notes) inst.noteOff(n)
                }
                inst.renderStereo(left, right, block)
                var blockSq = 0.0
                for (i in 0 until block) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("${preset.id} produced NaN/Inf", l.isFinite() && r.isFinite())
                    peak = maxOf(peak, abs(l), abs(r))
                    blockSq += l * l + r * r
                }
                val bRms = sqrt(blockSq / (block * 2))
                if (bRms > 0.015) {
                    activeSumSq += blockSq
                    activeCount += block * 2
                }
            }

            val activeRms = if (activeCount > 0) sqrt(activeSumSq / activeCount) else 0.0
            println(String.format(
                "PRESET_CAL %-32s gain=%.2f peak=%.3f rms=%.3f",
                preset.id,
                preset.params[AuraWaveParams.MASTER_GAIN] ?: 0.65f,
                peak,
                activeRms
            ))

            if (peak > 0.995f || activeRms < 0.08 || activeRms > 0.40) {
                outOfRange.add("${preset.id} (peak=${"%.3f".format(peak)}, rms=${"%.3f".format(activeRms)})")
            }
        }
        assertTrue("Presets outside calibrated loudness/headroom window: $outOfRange", outOfRange.isEmpty())
    }

    @Test
    fun mutatorAndParamsJsonRoundTripStayValid() {
        val rng = Random(42)
        var params = AuraWaveParams.defaultParams()
        repeat(10) {
            params = AuraWaveMutator.mutate(params, rng)
            for ((k, v) in params) {
                assertTrue("Mutated param $k must be finite", v.isFinite())
            }
            val json = PluginParamsJson.serialize(params)
            val parsed = PluginParamsJson.parse(json)
            assertEquals(params.size, parsed.size)
        }
    }

    private fun buildSyntheticWavPcm16(framesCount: Int): ByteArray {
        val sampleCount = framesCount * WT_FRAME_SIZE
        val dataSize = sampleCount * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
        hdr.putInt(36 + dataSize)
        hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
        hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
        hdr.putInt(16)
        hdr.putShort(1) // PCM
        hdr.putShort(1) // Mono
        hdr.putInt(44100)
        hdr.putInt(44100 * 2)
        hdr.putShort(2)
        hdr.putShort(16)
        hdr.put("data".toByteArray(Charsets.US_ASCII))
        hdr.putInt(dataSize)
        out.write(hdr.array())

        val samples = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until framesCount) {
            val harm = f + 1
            for (i in 0 until WT_FRAME_SIZE) {
                val v = sin(2.0 * PI * harm * i / WT_FRAME_SIZE) * 0.8
                samples.putShort((v * 32767.0).toInt().toShort())
            }
        }
        out.write(samples.array())
        return out.toByteArray()
    }

    private fun buildSyntheticWavFloat32(framesCount: Int): ByteArray {
        val sampleCount = framesCount * WT_FRAME_SIZE
        val dataSize = sampleCount * 4
        val out = ByteArrayOutputStream(44 + dataSize)
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
        hdr.putInt(36 + dataSize)
        hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
        hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
        hdr.putInt(16)
        hdr.putShort(3) // IEEE Float
        hdr.putShort(1) // Mono
        hdr.putInt(44100)
        hdr.putInt(44100 * 4)
        hdr.putShort(4)
        hdr.putShort(32)
        hdr.put("data".toByteArray(Charsets.US_ASCII))
        hdr.putInt(dataSize)
        out.write(hdr.array())

        val samples = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until framesCount) {
            for (i in 0 until WT_FRAME_SIZE) {
                val p = 2.0 * PI * i / WT_FRAME_SIZE
                samples.putFloat((sin(p) * 0.6 + sin(p * (f + 2)) * 0.3).toFloat())
            }
        }
        out.write(samples.array())
        return out.toByteArray()
    }
}
