package com.example.plugins.effects

import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.PluginParamsJson
import com.example.plugins.effects.lofi.NoirDistortType
import com.example.plugins.effects.lofi.NoirNoiseType
import com.example.plugins.effects.lofi.NoirTapeInstance
import com.example.plugins.effects.lofi.NoirTapeParams
import com.example.plugins.effects.lofi.NoirTapePlugin
import com.example.plugins.effects.lofi.NoirTapePresets
import com.example.plugins.effects.verb.AuraVerbInstance
import com.example.plugins.effects.verb.AuraVerbMode
import com.example.plugins.effects.verb.AuraVerbParams
import com.example.plugins.effects.verb.AuraVerbPlugin
import com.example.plugins.effects.verb.AuraVerbPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class FlagshipEffectsTest {

    @Test
    fun flagshipEffects_registeredAlongsideLegacyStudioEffects() {
        val verbDesc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_VERB)
        val noirDesc = AuraPluginRegistry.getDescriptor(AuraPluginIds.AURA_NOIR_TAPE)
        assertNotNull("AuraVerb must be registered", verbDesc)
        assertNotNull("NoirTape must be registered", noirDesc)

        verbDesc!!
        noirDesc!!

        assertEquals("AuraVerb", verbDesc.name)
        assertEquals(PluginCategory.SPACE, verbDesc.category)
        assertEquals("REVERB", verbDesc.badge)
        assertEquals(0xFF06B6D4L, verbDesc.accentColor)
        assertEquals(12, verbDesc.presets.size)
        assertEquals(
            listOf(AuraVerbParams.MIX, AuraVerbParams.DECAY, AuraVerbParams.PREDELAY, AuraVerbParams.HIGH_CUT),
            verbDesc.quickTileParamIds
        )

        assertEquals("NoirTape", noirDesc.name)
        assertEquals(PluginCategory.SATURATION_LOFI, noirDesc.category)
        assertEquals("RETRO", noirDesc.badge)
        assertEquals(0xFFF97316L, noirDesc.accentColor)
        assertEquals(10, noirDesc.presets.size)
        assertEquals(
            listOf(NoirTapeParams.MAGNITUDE, NoirTapeParams.WOBBLE_AMT, NoirTapeParams.NOISE_AMT, NoirTapeParams.DISTORT_AMT),
            noirDesc.quickTileParamIds
        )

        // Ensure legacy built-in studio effects remain registered for old projects
        assertNotNull(AuraPluginRegistry.getDescriptor(AuraPluginIds.STUDIO_REVERB))
        assertNotNull(AuraPluginRegistry.getDescriptor(AuraPluginIds.CHROMA_GLOW))
        assertNotNull(AuraPluginRegistry.getDescriptor(AuraPluginIds.BITCRUSHER))

        // Persistence round-trip check
        val verbJson = PluginParamsJson.serialize(verbDesc.presets.first().params)
        val verbRestored = PluginParamsJson.mergedWithDefaults(verbDesc, verbJson)
        assertEquals(
            verbDesc.presets.first().params[AuraVerbParams.DECAY] ?: 0f,
            verbRestored[AuraVerbParams.DECAY] ?: -1f,
            0.01f
        )

        val noirJson = PluginParamsJson.serialize(noirDesc.presets.first().params)
        val noirRestored = PluginParamsJson.mergedWithDefaults(noirDesc, noirJson)
        assertEquals(
            noirDesc.presets.first().params[NoirTapeParams.MAGNITUDE] ?: 0f,
            noirRestored[NoirTapeParams.MAGNITUDE] ?: -1f,
            0.01f
        )
    }

    @Test
    fun auraVerb_allFiveModesStableUnderExtremeDecayAndShimmer() {
        val sampleRate = 44100f
        val block = 512
        val left = FloatArray(block)
        val right = FloatArray(block)

        for (mode in AuraVerbMode.entries) {
            val verb = AuraVerbInstance(sampleRate)
            verb.setParameter(AuraVerbParams.MODE, mode.index.toFloat())
            verb.setParameter(AuraVerbParams.MIX, 1.0f)
            verb.setParameter(AuraVerbParams.DECAY, 20.0f)
            verb.setParameter(AuraVerbParams.PREDELAY, 30f)
            verb.setParameter(AuraVerbParams.SIZE, 1.5f)
            verb.setParameter(AuraVerbParams.MOD_DEPTH, 1.0f)
            verb.setParameter(AuraVerbParams.MOD_RATE, 2.5f)
            verb.setParameter(AuraVerbParams.DAMPING, 0.1f)
            verb.setParameter(AuraVerbParams.SHIMMER_AMT, 1.0f)

            var tailSq = 0.0
            var tailCount = 0
            // Feed 4 blocks of rich signal, then 60 blocks (~0.7s) of silence to verify wet tail stability
            for (b in 0 until 64) {
                for (i in 0 until block) {
                    if (b < 4) {
                        val t = (b * block + i).toDouble() / sampleRate
                        val sig = (0.5 * sin(2.0 * PI * 220.0 * t) + 0.3 * sin(2.0 * PI * 554.37 * t)).toFloat()
                        left[i] = sig
                        right[i] = sig * 0.9f
                    } else {
                        left[i] = 0f
                        right[i] = 0f
                    }
                }
                verb.processStereo(left, right, block)
                for (i in 0 until block) {
                    val l = left[i]
                    val r = right[i]
                    assertTrue("AuraVerb $mode L finite", l.isFinite())
                    assertTrue("AuraVerb $mode R finite", r.isFinite())
                    assertTrue("AuraVerb $mode L bounded ($l)", abs(l) <= 2.5f)
                    assertTrue("AuraVerb $mode R bounded ($r)", abs(r) <= 2.5f)
                    if (b >= 8) {
                        tailSq += l * l + r * r
                        tailCount += 2
                    }
                }
            }
            val tailRms = sqrt(tailSq / tailCount)
            assertTrue("AuraVerb $mode must produce audible reverb tail (rms=$tailRms)", tailRms > 0.005)
        }
    }

    @Test
    fun auraVerb_freezeSustainsInfiniteStableDroneWithoutBlowup() {
        val sampleRate = 44100f
        val block = 512
        val left = FloatArray(block)
        val right = FloatArray(block)

        for (mode in listOf(AuraVerbMode.PLATE, AuraVerbMode.HALL, AuraVerbMode.SHIMMER)) {
            val verb = AuraVerbInstance(sampleRate)
            verb.setParameter(AuraVerbParams.MODE, mode.index.toFloat())
            verb.setParameter(AuraVerbParams.MIX, 1.0f)
            verb.setParameter(AuraVerbParams.DECAY, 4.0f)
            verb.setParameter(AuraVerbParams.PREDELAY, 0f)
            verb.setParameter(AuraVerbParams.SHIMMER_AMT, 0.5f)

            // 1. Exciting burst (~180 ms)
            for (b in 0 until 16) {
                for (i in 0 until block) {
                    val t = (b * block + i).toDouble() / sampleRate
                    val s = (0.45 * sin(2.0 * PI * 261.63 * t) + 0.35 * sin(2.0 * PI * 392.0 * t)).toFloat()
                    left[i] = s; right[i] = s
                }
                verb.processStereo(left, right, block)
            }

            // 2. Engage FREEZE and run 180 blocks (~2.1 seconds) of silence!
            verb.setParameter(AuraVerbParams.FREEZE, 1f)
            var lateSq = 0.0
            var lateN = 0
            for (b in 0 until 180) {
                left.fill(0f); right.fill(0f)
                verb.processStereo(left, right, block)
                for (i in 0 until block) {
                    assertTrue("Freeze $mode L finite", left[i].isFinite())
                    assertTrue("Freeze $mode R finite", right[i].isFinite())
                    assertTrue("Freeze $mode L bounded (${left[i]})", abs(left[i]) <= 2.5f)
                    assertTrue("Freeze $mode R bounded (${right[i]})", abs(right[i]) <= 2.5f)
                    if (b >= 150) {
                        lateSq += left[i] * left[i] + right[i] * right[i]
                        lateN += 2
                    }
                }
            }
            val lateRms = sqrt(lateSq / lateN)
            assertTrue("Freeze $mode must sustain drone after 2s (rms=$lateRms)", lateRms > 0.01)
            assertTrue("Freeze $mode must not run away (rms=$lateRms)", lateRms < 1.2)
        }
    }

    @Test
    fun auraVerb_allTwelvePresetsRenderCleanly() {
        val sampleRate = 44100f
        val left = FloatArray(512)
        val right = FloatArray(512)
        assertEquals(12, AuraVerbPresets.allPresets.size)

        for (preset in AuraVerbPresets.allPresets) {
            val verb = AuraVerbPlugin.createInstance(sampleRate)
            for ((k, v) in preset.params) verb.setParameter(k, v)
            var sumSq = 0.0
            for (b in 0 until 12) {
                for (i in 0 until 512) {
                    val sig = if (b < 2) (0.5 * sin(2.0 * PI * 330.0 * (b * 512 + i) / sampleRate)).toFloat() else 0f
                    left[i] = sig; right[i] = sig
                }
                verb.processStereo(left, right, 512)
                for (i in 0 until 512) {
                    assertTrue("${preset.name} finite", left[i].isFinite() && right[i].isFinite())
                    sumSq += left[i] * left[i] + right[i] * right[i]
                }
            }
            assertTrue("${preset.name} produces audio", sqrt(sumSq / (12 * 1024)) > 0.005)
        }
    }

    @Test
    fun noirTape_magnitudeZeroIsCleanBypassAndMagnitudeOneColorsAllSixModules() {
        val sampleRate = 44100f
        val n = 1024
        val origL = FloatArray(n) { i -> (0.45 * sin(2.0 * PI * 440.0 * i / sampleRate)).toFloat() }
        val origR = FloatArray(n) { i -> (0.45 * sin(2.0 * PI * 440.0 * i / sampleRate)).toFloat() }

        // 1. Magnitude = 0.0 -> Clean pass-through
        val bypassInst = NoirTapeInstance(sampleRate)
        bypassInst.setParameter(NoirTapeParams.MAGNITUDE, 0f)
        bypassInst.setParameter(NoirTapeParams.NOISE_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.NOISE_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.WOBBLE_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.WOBBLE_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.DISTORT_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.DISTORT_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.DIGITAL_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.DIGITAL_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.SPACE_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.SPACE_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.MAGNETIC_ON, 1f)
        bypassInst.setParameter(NoirTapeParams.MAGNETIC_AMT, 1f)
        bypassInst.setParameter(NoirTapeParams.OUTPUT_GAIN, 1f)

        // Settle magnitude smoothing (2 blocks) then verify clean bypass
        val warmL = FloatArray(n); val warmR = FloatArray(n)
        repeat(4) { bypassInst.processStereo(warmL, warmR, n) }

        val testL = origL.copyOf(); val testR = origR.copyOf()
        bypassInst.processStereo(testL, testR, n)
        var maxDiff = 0f
        for (i in 0 until n) {
            maxDiff = maxOf(maxDiff, abs(testL[i] - origL[i]), abs(testR[i] - origR[i]))
        }
        assertTrue("Magnitude=0 must be clean bypass (maxDiff=$maxDiff)", maxDiff < 0.001f)

        // 2. Magnitude = 1.0 across all 6 modules, all noise types & distortion types
        for (noiseType in NoirNoiseType.entries) {
            for (distType in NoirDistortType.entries) {
                val inst = NoirTapeInstance(sampleRate)
                inst.setParameter(NoirTapeParams.MAGNITUDE, 1.0f)
                inst.setParameter(NoirTapeParams.NOISE_ON, 1f)
                inst.setParameter(NoirTapeParams.NOISE_AMT, 0.55f)
                inst.setParameter(NoirTapeParams.NOISE_TYPE, noiseType.index.toFloat())
                inst.setParameter(NoirTapeParams.NOISE_FOLLOW, 0f)
                inst.setParameter(NoirTapeParams.WOBBLE_ON, 1f)
                inst.setParameter(NoirTapeParams.WOBBLE_AMT, 0.70f)
                inst.setParameter(NoirTapeParams.DISTORT_ON, 1f)
                inst.setParameter(NoirTapeParams.DISTORT_AMT, 0.65f)
                inst.setParameter(NoirTapeParams.DISTORT_TYPE, distType.index.toFloat())
                inst.setParameter(NoirTapeParams.DIGITAL_ON, 1f)
                inst.setParameter(NoirTapeParams.DIGITAL_AMT, 0.50f)
                inst.setParameter(NoirTapeParams.SPACE_ON, 1f)
                inst.setParameter(NoirTapeParams.SPACE_AMT, 0.45f)
                inst.setParameter(NoirTapeParams.MAGNETIC_ON, 1f)
                inst.setParameter(NoirTapeParams.MAGNETIC_AMT, 0.60f)
                inst.setParameter(NoirTapeParams.MAGNETIC_WEAR, 0.75f)
                inst.setParameter(NoirTapeParams.TONE_LOW_CUT, NoirTapeParams.hzToLowCutNorm(220f))
                inst.setParameter(NoirTapeParams.TONE_HIGH_CUT, NoirTapeParams.hzToHighCutNorm(4200f))

                val bufL = origL.copyOf(); val bufR = origR.copyOf()
                inst.processStereo(bufL, bufR, n)
                var sumSq = 0.0
                var diffSq = 0.0
                for (i in 0 until n) {
                    assertTrue("NoirTape ($noiseType/$distType) L finite", bufL[i].isFinite())
                    assertTrue("NoirTape ($noiseType/$distType) R finite", bufR[i].isFinite())
                    assertTrue("NoirTape bounded", abs(bufL[i]) <= 1.2f && abs(bufR[i]) <= 1.2f)
                    sumSq += bufL[i] * bufL[i] + bufR[i] * bufR[i]
                    val dl = bufL[i] - origL[i]
                    diffSq += dl * dl
                }
                assertTrue("NoirTape ($noiseType/$distType) produces output", sqrt(sumSq / (2 * n)) > 0.04)
                assertTrue("NoirTape ($noiseType/$distType) colors signal", sqrt(diffSq / n) > 0.02)
            }
        }
    }

    @Test
    fun noirTape_noiseFollowGatesNoiseInSilence() {
        val sampleRate = 44100f
        val inst = NoirTapeInstance(sampleRate)
        inst.setParameter(NoirTapeParams.MAGNITUDE, 1.0f)
        inst.setParameter(NoirTapeParams.NOISE_ON, 1f)
        inst.setParameter(NoirTapeParams.NOISE_AMT, 0.90f)
        inst.setParameter(NoirTapeParams.NOISE_TYPE, NoirNoiseType.TAPE_HISS.index.toFloat())
        inst.setParameter(NoirTapeParams.NOISE_FOLLOW, 1f)
        inst.setParameter(NoirTapeParams.WOBBLE_ON, 0f)
        inst.setParameter(NoirTapeParams.DISTORT_ON, 0f)
        inst.setParameter(NoirTapeParams.DIGITAL_ON, 0f)
        inst.setParameter(NoirTapeParams.SPACE_ON, 0f)
        inst.setParameter(NoirTapeParams.MAGNETIC_ON, 0f)

        val l = FloatArray(1024)
        val r = FloatArray(1024)
        inst.processStereo(l, r, 1024)
        var silentPeak = 0f
        for (i in 0 until 1024) silentPeak = maxOf(silentPeak, abs(l[i]), abs(r[i]))
        assertTrue("Noise Follow must remain silent when input is silent (peak=$silentPeak)", silentPeak < 0.001f)
    }

    @Test
    fun noirTape_allTenPresetsRenderCleanly() {
        val sampleRate = 44100f
        val left = FloatArray(512)
        val right = FloatArray(512)
        assertEquals(10, NoirTapePresets.allPresets.size)

        for (preset in NoirTapePresets.allPresets) {
            val fx = NoirTapePlugin.createInstance(sampleRate)
            for ((k, v) in preset.params) fx.setParameter(k, v)
            var sumSq = 0.0
            for (b in 0 until 8) {
                for (i in 0 until 512) {
                    val sig = (0.4 * sin(2.0 * PI * 330.0 * (b * 512 + i) / sampleRate)).toFloat()
                    left[i] = sig; right[i] = sig
                }
                fx.processStereo(left, right, 512)
                for (i in 0 until 512) {
                    assertTrue("${preset.name} finite", left[i].isFinite() && right[i].isFinite())
                    assertTrue("${preset.name} bounded", abs(left[i]) <= 1.5f && abs(right[i]) <= 1.5f)
                    sumSq += left[i] * left[i] + right[i] * right[i]
                }
            }
            assertTrue("${preset.name} produces audio", sqrt(sumSq / (8 * 1024)) > 0.02)
        }
    }
}
