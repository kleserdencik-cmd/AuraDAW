package com.example.audio

import com.example.plugins.alchemy.AuraAlchemyInstance
import com.example.plugins.effects.verb.AuraVerbInstance
import com.example.plugins.effects.verb.AuraVerbParams
import com.example.plugins.effects.vocal.AuraTuneInstance
import com.example.plugins.effects.vocal.AuraTuneMeterBus
import com.example.plugins.effects.vocal.AuraTuneParams
import com.example.plugins.effects.vocal.YinPitchDetector
import com.example.ui.components.PIANO_ROLL_MAX_PITCH
import com.example.ui.components.PIANO_ROLL_MIN_PITCH
import com.example.ui.components.pitchToLabel
import com.example.ui.theme.StudioUiPrefsStore
import com.example.viewmodel.ControlBarConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioHeadroomAndRegressionTest {

    @Test
    fun auraAlchemyOverwritesDirtyBufferAndStaysCleanThroughAuraVerb() {
        val alchemy = AuraAlchemyInstance(44100f)
        val verb = AuraVerbInstance(44100f)
        verb.setParameter(AuraVerbParams.MIX, 0.55f)
        verb.setParameter(AuraVerbParams.DECAY, 6.0f)

        // Trigger a dense 4-note chord on AuraAlchemy
        alchemy.noteOn(1L, 60, 0.95f)
        alchemy.noteOn(2L, 64, 0.95f)
        alchemy.noteOn(3L, 67, 0.95f)
        alchemy.noteOn(4L, 71, 0.95f)

        val bufL = FloatArray(512)
        val bufR = FloatArray(512)
        var maxAlchemyAbs = 0f
        var maxVerbAbs = 0f

        repeat(40) {
            // Simulate dirty leftover buffer from previous track/reverb block
            bufL.fill(0.95f)
            bufR.fill(-0.95f)

            alchemy.renderStereo(bufL, bufR, 512)
            for (i in 0 until 512) {
                assertTrue("Alchemy sample must be finite", bufL[i].isFinite() && bufR[i].isFinite())
                maxAlchemyAbs = maxOf(maxAlchemyAbs, abs(bufL[i]), abs(bufR[i]))
            }
            assertTrue("Alchemy must overwrite buffer & stay <= 1.0 (was $maxAlchemyAbs)", maxAlchemyAbs <= 1.001f)

            verb.processStereo(bufL, bufR, 512)
            for (i in 0 until 512) {
                assertTrue("AuraVerb sample must be finite", bufL[i].isFinite() && bufR[i].isFinite())
                maxVerbAbs = maxOf(maxVerbAbs, abs(bufL[i]), abs(bufR[i]))
            }
            assertTrue("AuraVerb output must stay <= 1.0 without overshoot (was $maxVerbAbs)", maxVerbAbs <= 1.001f)
        }

        // Verify audio was actually generated
        assertTrue("Expected audible AuraAlchemy signal (peak=$maxAlchemyAbs)", maxAlchemyAbs > 0.01f)
        assertTrue("Expected audible AuraVerb signal (peak=$maxVerbAbs)", maxVerbAbs > 0.01f)

        // Verify idle AuraAlchemy zeroes a dirty buffer cleanly
        val idleAlchemy = AuraAlchemyInstance(44100f)
        bufL.fill(0.8f)
        bufR.fill(-0.8f)
        idleAlchemy.renderStereo(bufL, bufR, 512)
        for (i in 0 until 512) {
            assertTrue("Idle Alchemy must zero dirty buffer", abs(bufL[i]) < 1e-6f && abs(bufR[i]) < 1e-6f)
        }
    }

    @Test
    fun auraTuneCorrectsFlatPitchAndAppliesManualTranspose() {
        val sr = 44100f
        val tune = AuraTuneInstance(sr)
        tune.setParameter(AuraTuneParams.SYNC_PROJECT_SCALE, 0f)
        tune.setParameter(AuraTuneParams.SCALE_ROOT, 0f) // C
        tune.setParameter(AuraTuneParams.SCALE_INDEX, 1f) // Major (contains A4 = 440Hz)
        tune.setParameter(AuraTuneParams.RETUNE_SPEED, 0f) // Hard instant snap
        tune.setParameter(AuraTuneParams.CORRECTION, 1.0f)
        tune.setParameter(AuraTuneParams.HUMANIZE, 0.0f)
        tune.setParameter(AuraTuneParams.TRANSPOSE, 0f)
        tune.setParameter(AuraTuneParams.MIX, 1.0f)

        // Feed a flat 425 Hz vocal-like harmonic tone (halfway between G#4 and A4 -> snaps to A4 = 440 Hz!)
        val totalSamples = 16384
        val outMono = FloatArray(totalSamples)
        val blockL = FloatArray(256)
        val blockR = FloatArray(256)
        var phase = 0.0
        val fIn = 425.0
        var offset = 0
        while (offset < totalSamples) {
            for (i in 0 until 256) {
                val s = (0.45 * sin(phase) + 0.20 * sin(2.0 * phase) + 0.10 * sin(3.0 * phase)).toFloat()
                blockL[i] = s
                blockR[i] = s
                phase += 2.0 * PI * fIn / sr
            }
            tune.processStereo(blockL, blockR, 256)
            for (i in 0 until 256) {
                outMono[offset + i] = blockL[i]
            }
            offset += 256
        }

        val detector = YinPitchDetector(sampleRate = sr, windowSize = 1024, minFreqHz = 55f, maxFreqHz = 1500f)
        detector.analyzeBlock(outMono, totalSamples - detector.requiredSamples - 512)
        assertTrue("AuraTune output must be voiced", detector.isVoiced)
        assertTrue(
            "AuraTune must pull 425 Hz close to A4 (440 Hz), got ${detector.detectedHz} Hz",
            abs(detector.detectedHz - 440f) < 6f
        )
        assertTrue("AuraTuneMeterBus should report voiced input", AuraTuneMeterBus.isVoiced)

        // Now verify +7 semitone manual transpose shifts 440 Hz -> ~659.25 Hz (E5)
        tune.reset()
        tune.setParameter(AuraTuneParams.CORRECTION, 0f)
        tune.setParameter(AuraTuneParams.TRANSPOSE, 7f)
        val outTrans = FloatArray(totalSamples)
        phase = 0.0
        offset = 0
        while (offset < totalSamples) {
            for (i in 0 until 256) {
                val s = (0.45 * sin(phase) + 0.15 * sin(2.0 * phase)).toFloat()
                blockL[i] = s
                blockR[i] = s
                phase += 2.0 * PI * 440.0 / sr
            }
            tune.processStereo(blockL, blockR, 256)
            for (i in 0 until 256) {
                outTrans[offset + i] = blockL[i]
            }
            offset += 256
        }
        detector.analyzeBlock(outTrans, totalSamples - detector.requiredSamples - 512)
        assertTrue("Transposed AuraTune output must be voiced", detector.isVoiced)
        assertTrue(
            "AuraTune +7 st transpose must shift 440 Hz near 659.25 Hz, got ${detector.detectedHz} Hz",
            abs(detector.detectedHz - 659.25f) < 12f
        )
    }

    @Test
    fun pianoRollRangeRedoDefaultAndPluginPinning() {
        assertEquals(0, PIANO_ROLL_MIN_PITCH)
        assertEquals(96, PIANO_ROLL_MAX_PITCH)
        assertEquals("C-1", pitchToLabel(PIANO_ROLL_MIN_PITCH, isDrum = false))
        assertEquals("C7", pitchToLabel(PIANO_ROLL_MAX_PITCH, isDrum = false))

        assertTrue("Redo button must be visible next to Undo by default", ControlBarConfig().showSeparateRedo)

        val store = StudioUiPrefsStore(null)
        assertFalse("aura_wave" in store.state.value.pinnedPluginIds)
        store.togglePinnedPlugin("aura_wave")
        assertTrue("aura_wave" in store.state.value.pinnedPluginIds)
        store.togglePinnedPlugin("aura_wave")
        assertFalse("aura_wave" in store.state.value.pinnedPluginIds)
    }
}
