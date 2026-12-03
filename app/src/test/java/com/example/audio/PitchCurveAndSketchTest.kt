package com.example.audio

import com.example.plugins.analog.AuraDivaPlugin
import com.example.plugins.effects.vocal.VocalPitchAnalysisResult
import com.example.plugins.effects.vocal.VocalPitchBlob
import com.example.plugins.fm.AuraDxPlugin
import com.example.plugins.instruments.AuraInitSynthPlugin
import com.example.plugins.wavetable.AuraWavePlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class PitchCurveAndSketchTest {

    @Test
    fun compiledPitchCurve_evaluatesBezierCurvatureJsonRoundTripAndDelayedVibrato() {
        // Linear vs positive (ease-in) vs negative (ease-out) curvature
        val linear = NotePitchCurve(listOf(PitchPoint(0f, 0f, 0f), PitchPoint(1f, 12f, 0f)))
        val easeIn = NotePitchCurve(listOf(PitchPoint(0f, 0f, 0.7f), PitchPoint(1f, 12f, 0f)))
        val easeOut = NotePitchCurve(listOf(PitchPoint(0f, 0f, -0.7f), PitchPoint(1f, 12f, 0f)))

        val cLin = CompiledPitchCurve.compile(linear)!!
        val cIn = CompiledPitchCurve.compile(easeIn)!!
        val cOut = CompiledPitchCurve.compile(easeOut)!!

        assertEquals(6f, cLin.evaluateSemitones(0.5f, 0f), 0.05f)
        assertTrue("Ease-in curve should stay below linear midpoint", cIn.evaluateSemitones(0.5f, 0f) < 4.5f)
        assertTrue("Ease-out curve should rise above linear midpoint", cOut.evaluateSemitones(0.5f, 0f) > 7.5f)

        // Compact JSON round-trip + presets
        val slide808 = NotePitchCurve.preset808SlideUp12()
        val roundTripped = NotePitchCurve.fromJson(slide808.toJson())
        assertNotNull(roundTripped)
        val compiled808 = CompiledPitchCurve.compileJson(slide808.toJson())
        assertNotNull(compiled808)
        assertEquals(0f, compiled808!!.evaluateSemitones(0.1f, 0f), 0.05f)
        assertEquals(12f, compiled808.evaluateSemitones(0.98f, 0f), 0.05f)

        val drop12 = CompiledPitchCurve.compile(NotePitchCurve.presetBassDrop12())!!
        assertEquals(0f, drop12.evaluateSemitones(0f, 0f), 0.05f)
        assertEquals(-12f, drop12.evaluateSemitones(1f, 0f), 0.05f)

        val scoop = CompiledPitchCurve.compile(NotePitchCurve.presetNoirScoop())!!
        assertEquals(-2f, scoop.evaluateSemitones(0f, 0f), 0.05f)
        assertEquals(0f, scoop.evaluateSemitones(0.5f, 0f), 0.05f)

        // Delayed smooth ramp-in sine vibrato
        val vib = NotePitchCurve.presetVibrato(rateHz = 5f, depthSt = 0.6f, delaySec = 0.25f)
        val cVib = CompiledPitchCurve.compileJson(vib.toJson())!!
        assertEquals(0f, cVib.evaluateSemitones(0.2f, 0.10f), 1e-4f)
        assertEquals(0f, cVib.evaluateSemitones(0.2f, 0.25f), 1e-4f)
        var maxObserved = 0f
        var minObserved = 0f
        for (i in 0..80) {
            val sec = 0.45f + i * 0.005f
            val v = cVib.evaluateSemitones(0.6f, sec)
            if (v > maxObserved) maxObserved = v
            if (v < minObserved) minObserved = v
        }
        assertTrue("Vibrato should oscillate positively up to ~0.6 st, got $maxObserved", maxObserved > 0.5f && maxObserved <= 0.61f)
        assertTrue("Vibrato should oscillate negatively down to ~-0.6 st, got $minObserved", minObserved < -0.5f && minObserved >= -0.61f)
    }

    @Test
    fun sketchEngine_melodyScaleLockHarmonySlideRdpAndHumToMidi() {
        val minorScale = ScaleCatalog.ALL_SCALES.first { it.id == "natural_minor" }
        val rootD = 2 // D Natural Minor: D, E, F, G, A, Bb, C

        // 1) Melody brush: stroke rises across chromatic pitches -> every output note MUST belong to D minor
        val samples = (0..32).map { i ->
            RawStrokeSample(
                beat = i * 0.125,
                midiFloat = 62f + (i / 4f), // sweeps ~8 semitones over 4 beats
                timeMs = i * 35L
            )
        }
        val melody = PianoRollSketchEngine.convertStrokeToMelodyNotes(
            samples = samples,
            scaleRoot = rootD,
            scale = minorScale,
            gridStepBeats = 0.25,
            harmonyLayer = SketchHarmonyLayer.SINGLE
        )
        assertTrue("Melody brush must emit notes", melody.isNotEmpty())
        for (n in melody) {
            assertTrue(
                "Note pitch ${n.pitch} must be locked to D minor",
                ScaleCatalog.isPitchInScale(n.pitch, rootD, minorScale)
            )
            assertTrue(n.velocity in 60..124)
        }

        // Harmony: + Octave and + Scale Third
        val withOctave = PianoRollSketchEngine.convertStrokeToMelodyNotes(
            samples = samples,
            scaleRoot = rootD,
            scale = minorScale,
            gridStepBeats = 0.5,
            harmonyLayer = SketchHarmonyLayer.OCTAVE
        )
        assertEquals(
            PianoRollSketchEngine.convertStrokeToMelodyNotes(samples, rootD, minorScale, 0.5, SketchHarmonyLayer.SINGLE).size * 2,
            withOctave.size
        )

        val withThird = PianoRollSketchEngine.convertStrokeToMelodyNotes(
            samples = samples,
            scaleRoot = rootD,
            scale = minorScale,
            gridStepBeats = 0.5,
            harmonyLayer = SketchHarmonyLayer.SCALE_THIRD
        )
        for (n in withThird) {
            assertTrue(
                "Scale third harmony note ${n.pitch} must remain in D minor",
                ScaleCatalog.isPitchInScale(n.pitch, rootD, minorScale)
            )
        }

        // 2) Slide-line brush: dense 60-sample rising-and-falling contour -> 1 MPE note with RDP-simplified curve
        val slideSamples = (0..60).map { i ->
            val u = i / 60f
            val pitch = if (u < 0.5f) 50f + u * 24f else 62f - (u - 0.5f) * 14f
            RawStrokeSample(beat = 0.5 + u * 3.0, midiFloat = pitch, timeMs = i * 20L)
        }
        val slideDraft = PianoRollSketchEngine.convertStrokeToSlideNote(
            samples = slideSamples,
            scaleRoot = rootD,
            scale = minorScale,
            scaleLockEnabled = true,
            gridStepBeats = 0.25
        )
        assertNotNull(slideDraft)
        assertNotNull("Slide line should emit MPE pitchCurveJson", slideDraft!!.pitchCurveJson)
        val parsedSlide = NotePitchCurve.fromJson(slideDraft.pitchCurveJson)!!
        assertTrue("RDP should simplify points to <= 20, got ${parsedSlide.points.size}", parsedSlide.points.size in 3..20)
        assertTrue("Midpoint should peak near +12 st", parsedSlide.evaluateSemitones(0.5f, 0f) > 10.5f)

        // 3) Hum-to-MIDI conversion preserves scale lock + vocal contour inside pitchCurveJson
        val track = FloatArray(24) { idx ->
            val u = idx / 23f
            // Scoops up from -1.5 st into 62f with slight vibrato
            62f - 1.5f * (1f - u).coerceAtLeast(0f) + 0.35f * sin(u * 12f)
        }
        val blob = VocalPitchBlob(
            id = 1,
            startSample = 0,
            endSample = 22050, // 0.5 s = 1 beat at 120 BPM
            originalMidiFloat = 62.2f,
            targetMidiFloat = 62f,
            pitchTrack = track
        )
        val vocalResult = VocalPitchAnalysisResult(
            sampleRate = 44100,
            totalSamples = 44100,
            hopSamples = 256,
            blobs = listOf(blob),
            unvoicedRanges = emptyList(),
            waveformPeaks = FloatArray(16) { 0.5f }
        )
        val humNotes = PianoRollSketchEngine.convertVocalBlobsToMidiNotes(
            result = vocalResult,
            bpm = 120.0,
            scaleRoot = rootD,
            scale = minorScale,
            scaleLockEnabled = true
        )
        assertEquals(1, humNotes.size)
        assertEquals(62, humNotes[0].pitch)
        assertNotNull("Hum-to-MIDI should keep vocal pitch scoop in pitchCurveJson", humNotes[0].pitchCurveJson)
    }

    @Test
    fun instruments_truePerNoteMpePitchBendAndSubBlockDriver() {
        val sampleRate = 44100f
        val instruments = listOf(
            "AuraInitSynth" to AuraInitSynthPlugin.createInstance(sampleRate),
            "AuraWave" to AuraWavePlugin.createInstance(sampleRate),
            "AuraDiva" to AuraDivaPlugin.createInstance(sampleRate),
            "AuraDX" to AuraDxPlugin.createInstance(sampleRate)
        )

        val frames = 2048
        val outL = FloatArray(frames)
        val outR = FloatArray(frames)

        for ((name, inst) in instruments) {
            // Render unbent baseline for noteId = 101 at MIDI 57 (A3 = 220 Hz)
            inst.allNotesOff()
            inst.noteOn(101L, 57, 0.9f)
            inst.renderStereo(outL, outR, frames)
            val baseZcr = countZeroCrossings(outL, 512, frames)
            val basePeak = peakAbs(outL, frames)
            assertTrue("$name baseline should produce audible finite signal", basePeak > 1e-4f && basePeak.isFinite())

            // Now bend ONLY noteId = 101 by +12 semitones (A4 = 440 Hz)
            inst.allNotesOff()
            inst.noteOn(101L, 57, 0.9f)
            inst.setNotePitchBend(101L, 12f)
            inst.renderStereo(outL, outR, frames)
            val bentZcr = countZeroCrossings(outL, 512, frames)
            assertTrue(
                "$name +12 st bend should noticeably raise pitch/ZCR (base=$baseZcr, bent=$bentZcr)",
                bentZcr > (baseZcr * 1.35).toInt()
            )

            // True per-voice MPE isolation: trigger note 201 and note 202, bend ONLY 201 via TrackMpeDriver
            inst.allNotesOff()
            val driver = TrackMpeDriver()
            val slideCurve = CompiledPitchCurve.compile(NotePitchCurve.preset808SlideUp12())!!
            inst.noteOn(201L, 48, 0.85f)
            inst.noteOn(202L, 60, 0.85f)
            driver.registerCurvedNoteOn(201L, 48, 0.0, 2.0, slideCurve)

            val subL = FloatArray(512)
            val subR = FloatArray(512)
            var maxVal = 0f
            for (block in 0 until 8) {
                val b0 = block * 0.25
                val b1 = b0 + 0.25
                driver.renderStereoSubBlocked(inst, subL, subR, 512, b0, b1, 120.0)
                for (i in 0 until 512) {
                    assertFalse("$name produced NaN", subL[i].isNaN() || subR[i].isNaN())
                    assertFalse("$name produced Inf", subL[i].isInfinite() || subR[i].isInfinite())
                    val a = abs(subL[i])
                    if (a > maxVal) maxVal = a
                }
            }
            assertTrue("$name TrackMpeDriver rendered silence", maxVal > 1e-4f)
            driver.unregisterNote(201L)
            assertFalse(driver.hasActiveCurvedNotes())
        }
    }

    private fun countZeroCrossings(buf: FloatArray, start: Int, end: Int): Int {
        var count = 0
        for (i in (start + 1) until end) {
            if ((buf[i - 1] <= 0f && buf[i] > 0f) || (buf[i - 1] >= 0f && buf[i] < 0f)) {
                count++
            }
        }
        return count
    }

    private fun peakAbs(buf: FloatArray, length: Int): Float {
        var max = 0f
        for (i in 0 until length) {
            val a = abs(buf[i])
            if (a > max) max = a
        }
        return max
    }
}
