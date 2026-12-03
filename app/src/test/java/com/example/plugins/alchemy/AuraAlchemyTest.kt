package com.example.plugins.alchemy

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Unit test suite for **AuraAlchemy** (`aura_alchemy`):
 * 1. Stability of all 5 physical materials in [ModalVoiceResonator] (`STRING`, `GLASS`, `MARIMBA`, `BELL`, `TUBE`)
 *    across all 3 exciters (`MALLET`, `BOW`, `GRAIN_FEED`) at maximum `Decay = 6.0s` — zero NaN/Inf/overload.
 * 2. Bounds safety & output verification of [GranularEngine] across all 4 play modes (`CLOUD`, `BOW`, `MORPH`, `ARP`)
 *    with reverse, `+12` Shimmer, `-12` Sub, extreme pitch ratios, and tiny buffers — zero `ArrayIndexOutOfBoundsException`.
 * 3. Full [AuraAlchemyInstance.renderStereo] test across factory presets, `Inspire` generator pitch preservation,
 *    and YIN Auto-Note pitch detection accuracy.
 */
class AuraAlchemyTest {

    @Test
    fun all5ModalMaterialsStayStableAtMaxDecayWithoutNanInfOrOverload() {
        val sr = 44100f
        val samplesToRender = 8192

        for (material in AlchemyModalMaterial.entries) {
            for (exciter in AlchemyModalExciter.entries) {
                val res = ModalVoiceResonator(sr)
                res.updateParameters(
                    freqHz = 261.63f,
                    material = material,
                    decaySec = 6.0f, // Maximum decay stress test!
                    brightness = 0.95f,
                    inharmonicity = 0.65f
                )
                res.trigger(velocity = 1.0f, brightness = 0.95f, material = material)

                var maxAbs = 0f
                var energy = 0.0
                val blockSize = 32
                val grainFeedBuf = FloatArray(blockSize)
                val blockL = FloatArray(blockSize)
                val blockR = FloatArray(blockSize)
                var pos = 0
                while (pos < samplesToRender) {
                    val n = minOf(blockSize, samplesToRender - pos)
                    for (j in 0 until n) {
                        grainFeedBuf[j] = sin(2.0 * PI * 261.63 * (pos + j) / sr).toFloat() * 0.8f
                    }
                    blockL.fill(0f, 0, n)
                    blockR.fill(0f, 0, n)
                    res.processBlockInto(
                        material = material,
                        exciter = exciter,
                        keyHeld = pos < samplesToRender / 2,
                        brightness = 0.95f,
                        grainMonoBuf = grainFeedBuf,
                        freqHz = 261.63f,
                        envStart = 1f,
                        envStep = 0f,
                        panL = 1f,
                        panR = 1f,
                        outL = blockL,
                        outR = blockR,
                        frames = n
                    )
                    for (j in 0 until n) {
                        val y = blockL[j]
                        assertFalse("Modal $material/$exciter produced NaN/Inf at ${pos + j}", !y.isFinite())
                        val a = abs(y)
                        if (a > maxAbs) maxAbs = a
                        energy += y * y
                    }
                    pos += n
                }

                assertTrue("Modal $material/$exciter overloaded ($maxAbs)", maxAbs <= 1.05f)
                assertTrue("Modal $material/$exciter produced silence ($energy)", energy > 1e-4)
            }
        }
    }

    @Test
    fun granularEngineAllModesReverseShimmerSubAreStrictlyBoundsSafe() {
        val sr = 44100f
        val engine = GranularEngine(sr)
        val outLR = FloatArray(2)
        val voiceGains = FloatArray(8) { 1f }

        // Test across normal AND tiny edge-case buffers to prove zero ArrayIndexOutOfBounds!
        val testBuffers = listOf(
            FloatArray(16) { i -> sin(2.0 * PI * i / 16.0).toFloat() },
            FloatArray(256) { i -> sin(2.0 * PI * 440.0 * i / sr).toFloat() },
            FloatArray(22050) { i -> sin(2.0 * PI * 261.63 * i / sr).toFloat() }
        )

        for (buf in testBuffers) {
            for (mode in AlchemyPlayMode.entries) {
                engine.reset()
                // Spawn 32 grains with extreme reverse + shimmer + sub + spray + pitch ratios
                for (g in 0 until GranularEngine.MAX_GRAINS) {
                    engine.advanceGlobalScan(128, 3.5f, 140.0, AlchemyArpRate.SIXTEENTH)
                    engine.spawnGrain(
                        voiceIndex = g % 8,
                        bufferLen = buf.size,
                        basePitchRatio = if (g % 2 == 0) 4.0f else 0.25f,
                        playMode = mode,
                        aX = 0.01f, aY = 0.95f,
                        bX = 0.99f, bY = 0.85f,
                        cX = 0.50f, cY = 0.90f,
                        grainSizeMs = 45f,
                        spray = 1.0f,
                        reverseChance = 0.75f,
                        pitchSpray = 1.0f,
                        shimmerUp = 0.45f,
                        subDown = 0.45f,
                        stereoSpread = 1.0f,
                        windowType = g % 3,
                        velocity = 1.0f
                    )
                }

                var maxAbs = 0f
                var energy = 0.0
                val voiceEnvStep = FloatArray(8) { 0f }
                val outL = FloatArray(2048)
                val outR = FloatArray(2048)
                engine.renderGrainsBlock(buf, voiceGains, voiceEnvStep, outL, outR, 2048)
                for (s in 0 until 2048) {
                    val l = outL[s]
                    val r = outR[s]
                    assertTrue("Granular $mode len=${buf.size} NaN/Inf", l.isFinite() && r.isFinite())
                    maxAbs = maxOf(maxAbs, abs(l), abs(r))
                    energy += (l * l + r * r)
                }

                assertTrue("Granular $mode len=${buf.size} silent", energy > 1e-4)
                assertTrue("Granular $mode len=${buf.size} extreme peak ($maxAbs)", maxAbs < 8.0f)
            }
        }
    }

    @Test
    fun auraAlchemyInstanceRendersPresetsCleanlyInspirePreservesTuningAndYinDetectsA4() {
        val desc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_ALCHEMY)
        assertNotNull("AuraAlchemy must be registered in AuraPluginRegistry", desc)
        assertEquals("AuraAlchemy", desc!!.name)
        assertEquals("ALCHEMY", desc.badge)
        assertTrue(desc.supportsExternalLibraries)
        assertEquals(listOf("wav", "mp3", "m4a", "ogg", "flac"), desc.supportedExtensions)
        assertEquals(20, AuraAlchemyPresets.allPresets.size)

        val frames = 2048
        val left = FloatArray(frames)
        val right = FloatArray(frames)

        // Render key diverse presets (Granular Morph, Modal Pure String, Rhythmic Arp, Cathedral Bells, Mic template)
        val targetIds = listOf(
            "alchemy_blade_runner_rain",
            "alchemy_fred_stutter_arp",
            "alchemy_pure_nylon",
            "alchemy_cathedral_bells",
            "alchemy_noir_flute",
            "alchemy_live_mic"
        )
        for (id in targetIds) {
            val preset = AuraAlchemyPresets.entryOf(id)!!.preset
            val inst = AuraPluginRegistry.createInstrument(AuraPluginIds.AURA_ALCHEMY, 44100f)
            preset.params.forEach { (k, v) -> inst.setParameter(k, v) }
            inst.setBpm(128.0)
            inst.noteOn(60, 0.92f)
            inst.noteOn(64, 0.85f)
            inst.noteOn(67, 0.88f)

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
            assertTrue("Preset ${preset.name} silent (energy=$energy)", energy > 1e-4)
            assertTrue("Preset ${preset.name} overloaded (peak=$peak)", peak <= 1.05f)
        }

        // Verify Inspire preserves RootNote & MasterGain
        val base = AuraAlchemyPresets.defaultPreset().params
        val inspired = AlchemyInspireGenerator.inspire(base, Random(2026))
        assertEquals(base[AlchemyParams.ROOT_NOTE], inspired[AlchemyParams.ROOT_NOTE])
        assertEquals(base[AlchemyParams.MASTER_GAIN], inspired[AlchemyParams.MASTER_GAIN])

        // Verify YIN Auto-Note accurately detects a 440 Hz (A4 = MIDI 69) signal
        val a4Sine = FloatArray(44100) { i -> sin(2.0 * PI * 440.0 * i / 44100.0).toFloat() * 0.8f }
        val detectedMidi = AlchemyAudioImporter.detectRootNoteMidi(a4Sine, 44100)
        assertEquals("YIN Auto-Note should detect A4 (MIDI 69)", 69, detectedMidi)
    }
}
