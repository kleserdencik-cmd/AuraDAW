package com.example

import androidx.compose.ui.geometry.Offset
import com.example.audio.ChordStampCatalog
import com.example.audio.MidiHumanizeEngine
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleCategory
import com.example.data.MidiNoteEntity
import com.example.ui.components.RadialClipAction
import com.example.ui.components.hitTestRadialSector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ScaleAndRadialMenuTest {

    @Test
    fun scaleCatalog_containsAll24ScalesAcrossFourCategories() {
        assertEquals(24, ScaleCatalog.ALL_SCALES.size)
        assertEquals(7, ScaleCatalog.scalesByCategory(ScaleCategory.CLASSICAL).size)
        assertEquals(6, ScaleCatalog.scalesByCategory(ScaleCategory.NOIR_CINEMA).size)
        assertEquals(8, ScaleCatalog.scalesByCategory(ScaleCategory.JAZZ_BLUES).size)
        assertEquals(3, ScaleCatalog.scalesByCategory(ScaleCategory.ATMOSPHERE_ASIA).size)

        // Spot-check key intervals
        assertEquals(listOf(0, 2, 3, 6, 7, 8, 11), ScaleCatalog.findById("hungarian_minor").intervals)
        assertEquals(listOf(0, 2, 3, 7, 8), ScaleCatalog.findById("hirajoshi").intervals)
        assertEquals(listOf(0, 1, 5, 7, 10), ScaleCatalog.findById("in_sen").intervals)
        assertEquals(listOf(0, 2, 4, 6, 8, 10), ScaleCatalog.findById("whole_tone").intervals)
    }

    @Test
    fun scaleCatalog_snapPitchToScale_snapsChromaticIntoScale() {
        val cMajor = ScaleCatalog.findById("major")
        // C# (61) snaps to C (60) on tie
        assertEquals(60, ScaleCatalog.snapPitchToScale(61, root = 0, scale = cMajor))
        // D (62) stays D (62)
        assertEquals(62, ScaleCatalog.snapPitchToScale(62, root = 0, scale = cMajor))
        // In D Dorian (root = 2), F# (66) snaps into scale (F=65)
        val dorian = ScaleCatalog.findById("dorian")
        val snapped = ScaleCatalog.snapPitchToScale(66, root = 2, scale = dorian)
        assertTrue(ScaleCatalog.isPitchInScale(snapped, root = 2, scale = dorian))
    }

    @Test
    fun chordStampCatalog_resolvesNamedAndDiatonicChords() {
        assertEquals(13, ChordStampCatalog.NAMED_CHORDS.size)

        // Named m7b5 without Scale Lock
        val m7b5 = ChordStampCatalog.findById("m7b5")
        assertEquals(
            listOf(60, 63, 66, 70),
            ChordStampCatalog.resolvePitches(
                basePitch = 60,
                stamp = m7b5,
                scaleRoot = 0,
                scale = ScaleCatalog.CHROMATIC,
                scaleLockEnabled = false
            )
        )

        // Diatonic Triad & Seventh on D (62) in C Major -> D Minor (62, 65, 69) / Dm7 (62, 65, 69, 72)
        val cMajor = ScaleCatalog.findById("major")
        assertEquals(
            listOf(62, 65, 69),
            ChordStampCatalog.resolvePitches(
                basePitch = 62,
                stamp = ChordStampCatalog.DIATONIC_TRIAD,
                scaleRoot = 0,
                scale = cMajor,
                scaleLockEnabled = true
            )
        )
        assertEquals(
            listOf(62, 65, 69, 72),
            ChordStampCatalog.resolvePitches(
                basePitch = 62,
                stamp = ChordStampCatalog.DIATONIC_SEVENTH,
                scaleRoot = 0,
                scale = cMajor,
                scaleLockEnabled = true
            )
        )
    }

    @Test
    fun midiHumanizeEngine_strumizerOffsetsChordNotesUpAndDown() {
        val chord = listOf(
            MidiNoteEntity(id = 1, clipId = 10, pitch = 60, startBeat = 0.0, durationBeats = 2.0, velocity = 100),
            MidiNoteEntity(id = 2, clipId = 10, pitch = 64, startBeat = 0.0, durationBeats = 2.0, velocity = 100),
            MidiNoteEntity(id = 3, clipId = 10, pitch = 67, startBeat = 0.0, durationBeats = 2.0, velocity = 100)
        )

        // At 120 BPM, 20 ms = 0.04 beats
        val up = MidiHumanizeEngine.applyStrumizer(chord, bpm = 120.0, strumMs = 20f, strumUp = true, clipLengthBeats = 4.0)
        assertEquals(0.0, up[0].startBeat, 1e-6)
        assertEquals(0.04, up[1].startBeat, 1e-6)
        assertEquals(0.08, up[2].startBeat, 1e-6)

        val down = MidiHumanizeEngine.applyStrumizer(chord, bpm = 120.0, strumMs = 20f, strumUp = false, clipLengthBeats = 4.0)
        assertEquals(0.08, down[0].startBeat, 1e-6)
        assertEquals(0.04, down[1].startBeat, 1e-6)
        assertEquals(0.0, down[2].startBeat, 1e-6)
    }

    @Test
    fun midiHumanizeEngine_humanizerStaysWithinBounds() {
        val notes = List(12) { idx ->
            MidiNoteEntity(id = idx.toLong() + 1, clipId = 10, pitch = 60 + idx, startBeat = 1.0, durationBeats = 1.0, velocity = 100)
        }
        val out = MidiHumanizeEngine.applyHumanizer(
            notes = notes,
            velocityRange = 14,
            timingTicks = 10,
            clipLengthBeats = 4.0,
            random = Random(42)
        )
        assertEquals(notes.size, out.size)
        var changedCount = 0
        out.forEach { n ->
            assertTrue(n.velocity in 86..114)
            assertTrue(n.startBeat in (1.0 - 10.0 / 480.0 - 1e-6)..(1.0 + 10.0 / 480.0 + 1e-6))
            if (n.velocity != 100 || n.startBeat != 1.0) changedCount++
        }
        assertNotEquals(0, changedCount)
    }

    @Test
    fun hitTestRadialSector_respectsDeadzoneAndMapsAll6Sectors() {
        val deadzone = 36f
        assertNull(hitTestRadialSector(Offset(0f, 0f), deadzone))
        assertNull(hitTestRadialSector(Offset(18f, -18f), deadzone))

        val midiOrder = RadialClipAction.entries.filter { it != RadialClipAction.VOCAL_PITCH }
        midiOrder.forEachIndexed { idx, expectedAction ->
            val midAngleRad = (-90.0 + idx * 60.0) * PI / 180.0
            val probe = Offset(
                x = (cos(midAngleRad) * 90.0).toFloat(),
                y = (sin(midAngleRad) * 90.0).toFloat()
            )
            assertEquals(expectedAction, hitTestRadialSector(probe, deadzone, midiOrder))
        }

        val audioOrder = RadialClipAction.entries
        val audioSweep = 360.0 / audioOrder.size
        audioOrder.forEachIndexed { idx, expectedAction ->
            val midAngleRad = (-90.0 + idx * audioSweep) * PI / 180.0
            val probe = Offset(
                x = (cos(midAngleRad) * 90.0).toFloat(),
                y = (sin(midAngleRad) * 90.0).toFloat()
            )
            assertEquals(expectedAction, hitTestRadialSector(probe, deadzone, audioOrder))
        }
    }
}
