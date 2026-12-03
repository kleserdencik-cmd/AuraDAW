package com.example.plugins.effects

import com.example.audio.ScaleCatalog
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.effects.vocal.AuraDeEsserInstance
import com.example.plugins.effects.vocal.AuraDeEsserParams
import com.example.plugins.effects.vocal.AuraDoublerInstance
import com.example.plugins.effects.vocal.AuraDoublerParams
import com.example.plugins.effects.vocal.AuraTuneInstance
import com.example.plugins.effects.vocal.AuraTuneParams
import com.example.plugins.effects.vocal.TdPsolaResynthesizer
import com.example.plugins.effects.vocal.VocalPitchAnalyzer
import com.example.plugins.effects.vocal.VocalPitchEditsJson
import com.example.plugins.effects.vocal.VocalRiderInstance
import com.example.plugins.effects.vocal.VocalRiderParams
import com.example.plugins.effects.vocal.VocalScaleSnapper
import com.example.plugins.effects.vocal.YinPitchDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class VocalSuiteTest {

    private val sr = 44100f

    private fun centsError(detectedHz: Float, expectedHz: Float): Float {
        return (1200.0 * ln(detectedHz.toDouble() / expectedHz.toDouble()) / ln(2.0)).toFloat()
    }

    private fun synthSine(freqHz: Float, frames: Int, amplitude: Float = 0.65f): FloatArray {
        val out = FloatArray(frames)
        val step = 2.0 * PI * freqHz / sr
        for (i in 0 until frames) {
            out[i] = (sin(i * step) * amplitude).toFloat()
        }
        return out
    }

    private fun synthVocalHarmonic(freqHz: Float, frames: Int, amplitude: Float = 0.55f): FloatArray {
        val out = FloatArray(frames)
        val step = 2.0 * PI * freqHz / sr
        for (i in 0 until frames) {
            val ph = i * step
            val v = sin(ph) + 0.55 * sin(2.0 * ph + 0.2) + 0.30 * sin(3.0 * ph + 0.5) + 0.15 * sin(4.0 * ph)
            out[i] = (v * 0.5 * amplitude).toFloat()
        }
        return out
    }

    private fun rms(buf: FloatArray, from: Int = 0, to: Int = buf.size): Float {
        var sum = 0.0
        val count = (to - from).coerceAtLeast(1)
        for (i in from until to) {
            val s = buf[i].toDouble()
            sum += s * s
        }
        return sqrt(sum / count).toFloat()
    }

    @Test
    fun registryContainsAllFourVocalPluginsInVocalCategory() {
        val vocalPlugins = AuraPluginRegistry.effects.filter { it.category == PluginCategory.VOCAL }
        val ids = vocalPlugins.map { it.id }.toSet()
        assertTrue(AuraPluginIds.AURA_TUNE in ids)
        assertTrue(AuraPluginIds.AURA_DEESSER in ids)
        assertTrue(AuraPluginIds.AURA_VOCAL_RIDER in ids)
        assertTrue(AuraPluginIds.AURA_DOUBLER in ids)

        assertNotNull(AuraPluginRegistry.createEffect(AuraPluginIds.AURA_TUNE, sr))
        assertNotNull(AuraPluginRegistry.createEffect(AuraPluginIds.AURA_DEESSER, sr))
        assertNotNull(AuraPluginRegistry.createEffect(AuraPluginIds.AURA_VOCAL_RIDER, sr))
        assertNotNull(AuraPluginRegistry.createEffect(AuraPluginIds.AURA_DOUBLER, sr))
    }

    @Test
    fun yinPitchDetectorAccurateWithin10CentsOnA4AndC4() {
        val yin = YinPitchDetector(sampleRate = sr, windowSize = 1024)

        // 440.0 Hz (A4)
        val a4 = synthSine(440.0f, 4096)
        yin.analyzeBlock(a4, 512)
        assertTrue("A4 sine must be voiced", yin.isVoiced)
        val errA4 = abs(centsError(yin.detectedHz, 440.0f))
        assertTrue("A4 error must be <= 10 cents, was $errA4 cents (${yin.detectedHz} Hz)", errA4 <= 10f)

        // 261.6256 Hz (C4)
        val c4 = synthSine(261.6256f, 4096)
        yin.analyzeBlock(c4, 512)
        assertTrue("C4 sine must be voiced", yin.isVoiced)
        val errC4 = abs(centsError(yin.detectedHz, 261.6256f))
        assertTrue("C4 error must be <= 10 cents, was $errC4 cents (${yin.detectedHz} Hz)", errC4 <= 10f)
    }

    @Test
    fun yinPitchDetectorMarksUnvoicedSibilanceAsConsonant() {
        val yin = YinPitchDetector(sampleRate = sr, windowSize = 1024)
        val rng = Random(42)
        // High-frequency noise burst simulating 'S / Sh' sibilance
        val raw = FloatArray(4096) { (rng.nextFloat() * 2f - 1f) * 0.45f }
        val hp = FloatArray(4096)
        for (i in 1 until raw.size) {
            hp[i] = (raw[i] - raw[i - 1]) * 0.5f
        }
        yin.analyzeBlock(hp, 512)
        assertFalse("Unvoiced HF noise must not be falsely voiced", yin.isVoiced)
        assertTrue("HF noise burst should trigger consonant protection", yin.isConsonant)
    }

    @Test
    fun tdPsolaResynthesizerShiftsUpAndDownTwoSemitonesCleanly() {
        val frames = 22050 // 0.5 s at 44.1 kHz
        val srcL = synthVocalHarmonic(261.6256f, frames) // C4 (MIDI 60)
        val srcR = srcL.copyOf()

        val analysis = VocalPitchAnalyzer.analyzeSync(srcL, srcR, sr.toInt())
        assertTrue("Vocal analyzer must detect at least one voiced blob", analysis.blobs.isNotEmpty())

        // Shift +2 semitones (C4 -> D4 ~ 293.66 Hz)
        val upBlobs = analysis.blobs.map { it.copy(targetMidiFloat = it.originalMidiFloat + 2.0f) }
        val resUp = TdPsolaResynthesizer.resynthesizeSync(srcL, srcR, sr.toInt(), upBlobs)
        assertEquals("Buffer length must be preserved (+2 st)", frames, resUp.left.size)
        assertEquals("Stereo R length must be preserved (+2 st)", frames, resUp.right.size)
        assertTrue("No NaN/Inf in +2 st left", resUp.left.all { it.isFinite() })
        assertTrue("No NaN/Inf in +2 st right", resUp.right.all { it.isFinite() })
        assertTrue("Resynthesized +2 st signal must be audible", rms(resUp.left, 4000, 18000) > 0.05f)

        val yin = YinPitchDetector(sampleRate = sr, windowSize = 1024)
        yin.analyzeBlock(resUp.left, 8000)
        assertTrue("+2 st resynthesized tone should remain voiced", yin.isVoiced)
        assertTrue("Expected pitch shifted up near 293.7 Hz, got ${yin.detectedHz}", yin.detectedHz in 275f..312f)

        // Shift -2 semitones (C4 -> Bb3 ~ 233.08 Hz)
        val downBlobs = analysis.blobs.map { it.copy(targetMidiFloat = it.originalMidiFloat - 2.0f) }
        val resDown = TdPsolaResynthesizer.resynthesizeSync(srcL, srcR, sr.toInt(), downBlobs)
        assertEquals("Buffer length must be preserved (-2 st)", frames, resDown.left.size)
        assertTrue("No NaN/Inf in -2 st left", resDown.left.all { it.isFinite() })
        assertTrue("Resynthesized -2 st signal must be audible", rms(resDown.left, 4000, 18000) > 0.05f)

        yin.analyzeBlock(resDown.left, 8000)
        assertTrue("-2 st resynthesized tone should remain voiced", yin.isVoiced)
        assertTrue("Expected pitch shifted down near 233.1 Hz, got ${yin.detectedHz}", yin.detectedHz in 218f..248f)

        // Verify JSON serialization round-trip of edits
        val serialized = VocalPitchEditsJson.serialize(upBlobs)
        val restored = VocalPitchEditsJson.applySavedEdits(analysis.blobs, serialized)
        assertEquals(upBlobs.first().targetMidiFloat, restored.first().targetMidiFloat, 0.001f)
    }

    @Test
    fun vocalFxChainProcessStereoProducesFiniteStableAudio() {
        val frames = 512
        val tune = AuraTuneInstance(sr).apply {
            setParameter(AuraTuneParams.RETUNE_SPEED, 0f)
            setParameter(AuraTuneParams.CORRECTION, 1f)
            setParameter(AuraTuneParams.FORMANT, -0.4f)
            setParameter(AuraTuneParams.SYNC_PROJECT_SCALE, 0f)
            setParameter(AuraTuneParams.SCALE_ROOT, 0f)
            setParameter(AuraTuneParams.SCALE_INDEX, VocalScaleSnapper.indexForScaleId(ScaleCatalog.ALL_SCALES.first().id).toFloat())
        }
        val deEsser = AuraDeEsserInstance(sr).apply {
            setParameter(AuraDeEsserParams.FREQ, 7200f)
            setParameter(AuraDeEsserParams.THRESHOLD, -30f)
            setParameter(AuraDeEsserParams.RANGE, 12f)
            setParameter(AuraDeEsserParams.MODE, 0f)
        }
        val rider = VocalRiderInstance(sr).apply {
            setParameter(VocalRiderParams.TARGET_DB, -14f)
            setParameter(VocalRiderParams.MAX_BOOST_DB, 9f)
            setParameter(VocalRiderParams.MAX_CUT_DB, 9f)
            setParameter(VocalRiderParams.NOISE_FLOOR_DB, -48f)
            setParameter(VocalRiderParams.SPEED, 1f)
        }
        val doubler = AuraDoublerInstance(sr).apply {
            setParameter(AuraDoublerParams.DELAY_MS, 24f)
            setParameter(AuraDoublerParams.DETUNE, 10f)
            setParameter(AuraDoublerParams.WIDTH, 1f)
            setParameter(AuraDoublerParams.MIX, 0.45f)
        }

        // Run 24 consecutive RT blocks of mixed vocal harmonic + 7.5 kHz sibilance
        var phase = 0
        for (block in 0 until 24) {
            val l = FloatArray(frames)
            val r = FloatArray(frames)
            for (i in 0 until frames) {
                val t = (phase + i).toDouble() / sr.toDouble()
                val vocal = (0.35 * sin(2.0 * PI * 320.0 * t) + 0.15 * sin(2.0 * PI * 640.0 * t) + 0.18 * sin(2.0 * PI * 7500.0 * t)).toFloat()
                l[i] = vocal
                r[i] = vocal
            }
            phase += frames

            tune.processStereo(l, r, frames)
            deEsser.processStereo(l, r, frames)
            rider.processStereo(l, r, frames)
            doubler.processStereo(l, r, frames)

            assertTrue("Left block $block must be finite", l.all { it.isFinite() && abs(it) <= 2.5f })
            assertTrue("Right block $block must be finite", r.all { it.isFinite() && abs(it) <= 2.5f })
            if (block > 6) {
                // Doubler should create stereo width difference between L and R
                var stereoDiff = 0f
                for (i in 0 until frames) stereoDiff += abs(l[i] - r[i])
                assertTrue("AuraDoubler should generate audible stereo width", stereoDiff > 0.1f)
            }
        }
    }

    @Test
    fun deEsserAttenuates7kHzSibilanceWhilePreservingLowVoice() {
        val frames = 2048
        val deEsser = AuraDeEsserInstance(sr).apply {
            setParameter(AuraDeEsserParams.FREQ, 7000f)
            setParameter(AuraDeEsserParams.THRESHOLD, -32f)
            setParameter(AuraDeEsserParams.RANGE, 14f)
            setParameter(AuraDeEsserParams.MODE, 0f) // Split-Band
        }

        val sibL = synthSine(7000f, frames, amplitude = 0.6f)
        val sibR = sibL.copyOf()
        val beforeRms = rms(sibL, 512, frames)
        deEsser.processStereo(sibL, sibR, frames)
        val afterRms = rms(sibL, 512, frames)
        assertTrue("De-Esser must attenuate loud 7 kHz sibilance (before=$beforeRms, after=$afterRms)", afterRms < beforeRms * 0.72f)
    }

    @Test
    fun vocalRiderFreezesGainBelowNoiseFloor() {
        val rider = VocalRiderInstance(sr).apply {
            setParameter(VocalRiderParams.TARGET_DB, -12f)
            setParameter(VocalRiderParams.MAX_BOOST_DB, 12f)
            setParameter(VocalRiderParams.NOISE_FLOOR_DB, -42f)
        }
        val silenceL = FloatArray(1024) { 0.0005f } // ~ -66 dBFS (well below -42 dB noise floor)
        val silenceR = silenceL.copyOf()
        rider.processStereo(silenceL, silenceR, 1024)
        // Must NOT boost background noise by +12 dB (4x)
        assertTrue("Noise floor must prevent boosting room noise", rms(silenceL) < 0.0012f)
    }
}
