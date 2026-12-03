package com.example.plugins.analog

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.PluginParamsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class AuraDivaTest {

    @Test
    fun pluginRegistration_matchesSpecification() {
        val descriptor = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_DIVA)
        assertNotNull("AuraDiva must be registered in AuraPluginRegistry", descriptor)
        descriptor!!
        assertEquals("AuraDiva", descriptor.name)
        assertEquals(PluginCategory.SYNTH, descriptor.category)
        assertEquals("ANALOG", descriptor.badge)
        assertFalse(descriptor.supportsExternalLibraries)
        assertEquals(0xFFF59E0BL, descriptor.accentColor)
        assertEquals(20, descriptor.presets.size)
        assertEquals(
            listOf(
                AuraDivaParams.CUTOFF,
                AuraDivaParams.RESONANCE,
                AuraDivaParams.VINTAGE,
                AuraDivaParams.CHORUS_MODE
            ),
            descriptor.quickTileParamIds
        )

        // Round-trip persistence check for TrackEntity.instrumentParamsJson
        val firstPreset = descriptor.presets.first()
        val json = PluginParamsJson.serialize(firstPreset.params)
        val restored = PluginParamsJson.mergedWithDefaults(descriptor, json)
        assertEquals(
            firstPreset.params[AuraDivaParams.CUTOFF] ?: 0f,
            restored[AuraDivaParams.CUTOFF] ?: -1f,
            0.001f
        )
    }

    @Test
    fun polyBlepOscillators_produceFiniteBoundedWaveforms() {
        val sampleRate = 44100f
        val freqs = floatArrayOf(55f, 440f, 3520f, 9500f)
        val pws = floatArrayOf(0.10f, 0.50f, 0.85f)

        for (wave in DivaOscWave.entries) {
            for (freq in freqs) {
                val dt = freq / sampleRate
                for (pw in pws) {
                    var phase = 0f
                    var sumSq = 0.0
                    val samples = 1024
                    for (i in 0 until samples) {
                        val y = PolyBlepMath.renderWave(wave, phase, dt, pw)
                        assertTrue("PolyBLEP $wave at ${freq}Hz must be finite", y.isFinite())
                        assertTrue("PolyBLEP $wave amplitude bounded ($y)", abs(y) <= 1.25f)
                        sumSq += y * y
                        phase += dt
                        if (phase >= 1f) phase -= 1f
                    }
                    val rms = sqrt(sumSq / samples)
                    assertTrue("PolyBLEP $wave at ${freq}Hz must produce signal (rms=$rms)", rms > 0.15)
                }
            }
        }
    }

    @Test
    fun allFiveFilterModels_remainStableUnderExtremeResonanceAndDrive() {
        val sampleRate = 44100f
        val cutoffs = floatArrayOf(0.05f, 0.30f, 0.65f, 0.92f)
        val extremeRes = 0.95f
        val extremeDrive = 1.0f

        for (model in DivaFilterModel.entries) {
            for (cutoff in cutoffs) {
                val filter = DivaFilterCore(sampleRate)
                var phase = 0f
                val dt = 130.81f / sampleRate // C3 saw wave rich in harmonics
                var maxAbs = 0f
                var sumSq = 0.0
                val n = 2048

                for (i in 0 until n) {
                    val input = PolyBlepMath.saw(phase, dt)
                    phase += dt
                    if (phase >= 1f) phase -= 1f

                    val out = filter.process(
                        input = input,
                        model = model,
                        cutoffNorm = cutoff,
                        resonance = extremeRes,
                        drive = extremeDrive,
                        junoHpf = i % 4,
                        junoSlope12 = (cutoff > 0.5f)
                    )
                    assertTrue(
                        "Filter $model at cutoff=$cutoff produced non-finite value $out",
                        out.isFinite()
                    )
                    val a = abs(out)
                    assertTrue(
                        "Filter $model at cutoff=$cutoff blew up ($out)",
                        a <= 4.01f
                    )
                    if (a > maxAbs) maxAbs = a
                    sumSq += out * out
                }
                val rms = sqrt(sumSq / n)
                assertTrue("Filter $model at cutoff=$cutoff must pass energy (rms=$rms)", rms > 0.005)
            }
        }
    }

    @Test
    fun formantFilter_morphsDistinctlyBetweenVowels() {
        val sampleRate = 44100f
        fun renderVowelRms(vowelPos: Float): Pair<Double, Double> {
            val filter = DivaFilterCore(sampleRate)
            var phase = 0f
            val dt = 110f / sampleRate
            var energy = 0.0
            var diffEnergy = 0.0
            var prev = 0f
            for (i in 0 until 2048) {
                val x = PolyBlepMath.saw(phase, dt)
                phase += dt; if (phase >= 1f) phase -= 1f
                val y = filter.process(x, DivaFilterModel.FORMANT, vowelPos, 0.60f, 0.30f)
                energy += y * y
                val d = y - prev
                diffEnergy += d * d
                prev = y
            }
            // Approximate spectral centroid proxy = diffEnergy / energy
            return Pair(sqrt(energy / 2048), diffEnergy / energy.coerceAtLeast(1e-9))
        }

        val (rmsA, centroidA) = renderVowelRms(0.0f) // A
        val (rmsI, centroidI) = renderVowelRms(0.5f) // I
        val (rmsU, centroidU) = renderVowelRms(1.0f) // U

        assertTrue("Vowel A audible ($rmsA)", rmsA > 0.05)
        assertTrue("Vowel I audible ($rmsI)", rmsI > 0.05)
        assertTrue("Vowel U audible ($rmsU)", rmsU > 0.05)
        assertTrue(
            "Formant spectral balance must differ between bright I ($centroidI) and dark U ($centroidU)",
            centroidI > centroidU * 1.15
        )
    }

    @Test
    fun allTwentyFactoryPresets_renderCleanFiniteStereoAudio() {
        val sampleRate = 44100f
        val blockSize = 512
        val left = FloatArray(blockSize)
        val right = FloatArray(blockSize)

        assertEquals(20, AuraDivaPresets.allPresets.size)

        for (preset in AuraDivaPresets.allPresets) {
            val synth = AuraDivaPlugin.createInstance(sampleRate)
            synth.setBpm(120.0)
            for ((k, v) in preset.params) {
                synth.setParameter(k, v)
            }

            // Trigger a chord/note and render ~0.46 seconds (40 blocks) so slow pads also bloom
            synth.noteOn(48, 0.9f)
            synth.noteOn(55, 0.85f)

            var totalSq = 0.0
            var totalSamples = 0
            for (b in 0 until 40) {
                if (b == 30) {
                    synth.noteOff(48)
                    synth.noteOff(55)
                }
                synth.renderStereo(left, right, blockSize)
                for (i in 0 until blockSize) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("Preset ${preset.name} L must be finite", l.isFinite())
                    assertTrue("Preset ${preset.name} R must be finite", r.isFinite())
                    assertTrue("Preset ${preset.name} L bounded ($l)", abs(l) <= 1.05f)
                    assertTrue("Preset ${preset.name} R bounded ($r)", abs(r) <= 1.05f)
                    totalSq += l * l + r * r
                    totalSamples += 2
                }
            }
            val rms = sqrt(totalSq / totalSamples)
            assertTrue("Preset ${preset.name} must produce audible output (rms=$rms)", rms > 0.01)
        }
    }

    @Test
    fun renderStereo_supportsHardSyncFmChorusAndVoiceModes() {
        val synth = AuraDivaInstance(44100f)
        synth.setBpm(128.0)
        synth.setParameter(AuraDivaParams.HARD_SYNC, 1f)
        synth.setParameter(AuraDivaParams.FM_PITCH, 0.45f)
        synth.setParameter(AuraDivaParams.FM_FILTER, 0.35f)
        synth.setParameter(AuraDivaParams.OSC3_LEVEL, 0.4f)
        synth.setParameter(AuraDivaParams.NOISE_LEVEL, 0.15f)
        synth.setParameter(AuraDivaParams.VINTAGE, 0.85f)
        synth.setParameter(AuraDivaParams.WARMTH, 0.65f)
        synth.setParameter(AuraDivaParams.DELAY_MIX, 0.40f)
        synth.setParameter(AuraDivaParams.GLIDE_MS, 80f)

        val left = FloatArray(256)
        val right = FloatArray(256)

        for (mode in DivaVoiceMode.entries) {
            synth.setParameter(AuraDivaParams.VOICE_MODE, mode.index.toFloat())
            for (chorus in DivaChorusMode.entries) {
                synth.setParameter(AuraDivaParams.CHORUS_MODE, chorus.index.toFloat())
                synth.noteOn(60, 0.9f)
                synth.noteOn(64, 0.85f)
                synth.renderStereo(left, right, 256)
                synth.noteOff(60)
                synth.renderStereo(left, right, 256)
                synth.noteOff(64)

                var peak = 0f
                for (i in 0 until 256) {
                    assertTrue(left[i].isFinite() && right[i].isFinite())
                    peak = maxOf(peak, abs(left[i]), abs(right[i]))
                }
                assertTrue("Mode $mode + Chorus $chorus must produce audio", peak > 0.01f)
            }
            synth.allNotesOff()
            assertEquals(0, synth.getActiveVoiceCount())
        }
    }
}
