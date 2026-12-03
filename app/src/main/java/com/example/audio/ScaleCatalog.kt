package com.example.audio

import com.example.data.MidiNoteEntity
import kotlin.math.abs
import kotlin.random.Random

enum class ScaleCategory(val titleRu: String) {
    CLASSICAL("Классика"),
    NOIR_CINEMA("Нуар и Кино"),
    JAZZ_BLUES("Джаз и Блюз"),
    ATMOSPHERE_ASIA("Атмосфера / Азия")
}

data class ScaleDefinition(
    val id: String,
    val name: String,
    val shortLabel: String,
    val category: ScaleCategory?,
    val intervals: List<Int>
) {
    val intervalSet: Set<Int> = intervals.map { ((it % 12) + 12) % 12 }.toSet()
}

data class ChordStampDefinition(
    val id: String,
    val label: String,
    val shortLabel: String,
    val semitoneOffsets: List<Int>,
    val isDiatonic: Boolean = false,
    val diatonicDegrees: List<Int> = emptyList()
)

object ScaleCatalog {
    val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    val CHROMATIC = ScaleDefinition(
        id = "chromatic",
        name = "Все ноты (Хроматика)",
        shortLabel = "Chrom",
        category = null,
        intervals = (0..11).toList()
    )

    val ALL_SCALES: List<ScaleDefinition> = listOf(
        // Классика
        ScaleDefinition("major", "Major", "Maj", ScaleCategory.CLASSICAL, listOf(0, 2, 4, 5, 7, 9, 11)),
        ScaleDefinition("natural_minor", "Natural Minor", "Min", ScaleCategory.CLASSICAL, listOf(0, 2, 3, 5, 7, 8, 10)),
        ScaleDefinition("dorian", "Dorian", "Dor", ScaleCategory.CLASSICAL, listOf(0, 2, 3, 5, 7, 9, 10)),
        ScaleDefinition("phrygian", "Phrygian", "Phr", ScaleCategory.CLASSICAL, listOf(0, 1, 3, 5, 7, 8, 10)),
        ScaleDefinition("lydian", "Lydian", "Lyd", ScaleCategory.CLASSICAL, listOf(0, 2, 4, 6, 7, 9, 11)),
        ScaleDefinition("mixolydian", "Mixolydian", "Mix", ScaleCategory.CLASSICAL, listOf(0, 2, 4, 5, 7, 9, 10)),
        ScaleDefinition("locrian", "Locrian", "Loc", ScaleCategory.CLASSICAL, listOf(0, 1, 3, 5, 6, 8, 10)),

        // Нуар и Кино
        ScaleDefinition("harmonic_minor", "Harmonic Minor", "HMin", ScaleCategory.NOIR_CINEMA, listOf(0, 2, 3, 5, 7, 8, 11)),
        ScaleDefinition("melodic_minor", "Melodic Minor (Jazz Minor)", "MMin", ScaleCategory.NOIR_CINEMA, listOf(0, 2, 3, 5, 7, 9, 11)),
        ScaleDefinition("diminished_hw", "Diminished H-W", "DimHW", ScaleCategory.NOIR_CINEMA, listOf(0, 1, 3, 4, 6, 7, 9, 10)),
        ScaleDefinition("diminished_wh", "Diminished W-H", "DimWH", ScaleCategory.NOIR_CINEMA, listOf(0, 2, 3, 5, 6, 8, 9, 11)),
        ScaleDefinition("hungarian_minor", "Hungarian Minor", "Hung", ScaleCategory.NOIR_CINEMA, listOf(0, 2, 3, 6, 7, 8, 11)),
        ScaleDefinition("phrygian_dominant", "Phrygian Dominant", "PhrD", ScaleCategory.NOIR_CINEMA, listOf(0, 1, 4, 5, 7, 8, 10)),

        // Джаз и Блюз
        ScaleDefinition("minor_blues", "Minor Blues", "mBlu", ScaleCategory.JAZZ_BLUES, listOf(0, 3, 5, 6, 7, 10)),
        ScaleDefinition("major_blues", "Major Blues", "MBlu", ScaleCategory.JAZZ_BLUES, listOf(0, 2, 3, 4, 7, 9)),
        ScaleDefinition("bebop_dominant", "Bebop Dominant", "BopD", ScaleCategory.JAZZ_BLUES, listOf(0, 2, 4, 5, 7, 9, 10, 11)),
        ScaleDefinition("bebop_major", "Bebop Major", "BopM", ScaleCategory.JAZZ_BLUES, listOf(0, 2, 4, 5, 7, 8, 9, 11)),
        ScaleDefinition("altered", "Altered (Super Locrian)", "Alt", ScaleCategory.JAZZ_BLUES, listOf(0, 1, 3, 4, 6, 8, 10)),
        ScaleDefinition("lydian_dominant", "Lydian Dominant", "LydD", ScaleCategory.JAZZ_BLUES, listOf(0, 2, 4, 6, 7, 9, 10)),
        ScaleDefinition("minor_pentatonic", "Minor Pentatonic", "mPent", ScaleCategory.JAZZ_BLUES, listOf(0, 3, 5, 7, 10)),
        ScaleDefinition("major_pentatonic", "Major Pentatonic", "MPent", ScaleCategory.JAZZ_BLUES, listOf(0, 2, 4, 7, 9)),

        // Атмосфера / Азия
        ScaleDefinition("hirajoshi", "Hirajoshi", "Hira", ScaleCategory.ATMOSPHERE_ASIA, listOf(0, 2, 3, 7, 8)),
        ScaleDefinition("in_sen", "In-Sen", "InSen", ScaleCategory.ATMOSPHERE_ASIA, listOf(0, 1, 5, 7, 10)),
        ScaleDefinition("whole_tone", "Whole Tone", "Whole", ScaleCategory.ATMOSPHERE_ASIA, listOf(0, 2, 4, 6, 8, 10))
    )

    private val byId: Map<String, ScaleDefinition> = (listOf(CHROMATIC) + ALL_SCALES).associateBy { it.id }

    fun findById(id: String): ScaleDefinition = byId[id] ?: CHROMATIC

    fun scalesByCategory(category: ScaleCategory): List<ScaleDefinition> =
        ALL_SCALES.filter { it.category == category }

    fun rootName(root: Int): String = NOTE_NAMES[((root % 12) + 12) % 12]

    fun isPitchInScale(pitch: Int, root: Int, scale: ScaleDefinition): Boolean {
        if (scale.id == CHROMATIC.id) return true
        val rel = (((pitch - root) % 12) + 12) % 12
        return rel in scale.intervalSet
    }

    fun isTonic(pitch: Int, root: Int): Boolean =
        (((pitch - root) % 12) + 12) % 12 == 0

    /**
     * Snaps any MIDI pitch to the closest pitch belonging to [scale] rooted at [root].
     * Ties favor the lower pitch for predictable downward resolution.
     */
    fun snapPitchToScale(pitch: Int, root: Int, scale: ScaleDefinition, minPitch: Int = 24, maxPitch: Int = 96): Int {
        val clamped = pitch.coerceIn(minPitch, maxPitch)
        if (scale.id == CHROMATIC.id || isPitchInScale(clamped, root, scale)) return clamped
        for (delta in 1..11) {
            val down = clamped - delta
            if (down >= minPitch && isPitchInScale(down, root, scale)) return down
            val up = clamped + delta
            if (up <= maxPitch && isPitchInScale(up, root, scale)) return up
        }
        return clamped
    }

    /**
     * Builds a diatonic chord starting at [basePitch] stepping by scale degrees (e.g. [0, 2, 4] for triad, [0, 2, 4, 6] for 7th).
     */
    fun buildDiatonicChord(
        basePitch: Int,
        root: Int,
        scale: ScaleDefinition,
        degrees: List<Int>,
        minPitch: Int = 24,
        maxPitch: Int = 96
    ): List<Int> {
        val snappedBase = snapPitchToScale(basePitch, root, scale, minPitch, maxPitch)
        val intervals = scale.intervals.sorted()
        if (intervals.isEmpty() || scale.id == CHROMATIC.id) {
            return listOf(snappedBase)
        }
        val relBase = (((snappedBase - root) % 12) + 12) % 12
        val baseDegreeIdx = intervals.indexOf(relBase).coerceAtLeast(0)
        val scaleLen = intervals.size

        return degrees.map { degOffset ->
            val totalDeg = baseDegreeIdx + degOffset
            val octaveAdd = totalDeg / scaleLen
            val targetInterval = intervals[totalDeg % scaleLen]
            val semitoneDiff = (targetInterval - relBase) + octaveAdd * 12
            (snappedBase + semitoneDiff).coerceIn(minPitch, maxPitch)
        }.distinct().sorted()
    }
}

object ChordStampCatalog {
    val SINGLE_NOTE = ChordStampDefinition("single_note", "Нота", "Нота", listOf(0))

    val DIATONIC_TRIAD = ChordStampDefinition(
        id = "diatonic_triad",
        label = "Диат. трезвучие",
        shortLabel = "Диат.3",
        semitoneOffsets = emptyList(),
        isDiatonic = true,
        diatonicDegrees = listOf(0, 2, 4)
    )

    val DIATONIC_SEVENTH = ChordStampDefinition(
        id = "diatonic_seventh",
        label = "Диат. септаккорд",
        shortLabel = "Диат.7",
        semitoneOffsets = emptyList(),
        isDiatonic = true,
        diatonicDegrees = listOf(0, 2, 4, 6)
    )

    val NAMED_CHORDS: List<ChordStampDefinition> = listOf(
        ChordStampDefinition("major", "Major", "Maj", listOf(0, 4, 7)),
        ChordStampDefinition("minor", "Minor", "Min", listOf(0, 3, 7)),
        ChordStampDefinition("maj7", "maj7", "maj7", listOf(0, 4, 7, 11)),
        ChordStampDefinition("min7", "min7", "min7", listOf(0, 3, 7, 10)),
        ChordStampDefinition("dom7", "dom7", "7", listOf(0, 4, 7, 10)),
        ChordStampDefinition("m7b5", "m7b5 (Noir)", "m7b5", listOf(0, 3, 6, 10)),
        ChordStampDefinition("dim7", "dim7 (Suspense)", "dim7", listOf(0, 3, 6, 9)),
        ChordStampDefinition("min9", "min9", "m9", listOf(0, 3, 7, 10, 14)),
        ChordStampDefinition("maj9", "maj9", "M9", listOf(0, 4, 7, 11, 14)),
        ChordStampDefinition("min11", "min11", "m11", listOf(0, 3, 7, 10, 14, 17)),
        ChordStampDefinition("7alt", "7alt (Jazz)", "7alt", listOf(0, 4, 8, 10, 15)),
        ChordStampDefinition("sus2", "sus2", "sus2", listOf(0, 2, 7)),
        ChordStampDefinition("sus4", "sus4", "sus4", listOf(0, 5, 7))
    )

    private val byId: Map<String, ChordStampDefinition> =
        (listOf(SINGLE_NOTE, DIATONIC_TRIAD, DIATONIC_SEVENTH) + NAMED_CHORDS).associateBy { it.id }

    fun findById(id: String): ChordStampDefinition = byId[id] ?: SINGLE_NOTE

    fun resolvePitches(
        basePitch: Int,
        stamp: ChordStampDefinition,
        scaleRoot: Int,
        scale: ScaleDefinition,
        scaleLockEnabled: Boolean,
        minPitch: Int = 24,
        maxPitch: Int = 96
    ): List<Int> {
        val anchor = if (scaleLockEnabled) {
            ScaleCatalog.snapPitchToScale(basePitch, scaleRoot, scale, minPitch, maxPitch)
        } else {
            basePitch.coerceIn(minPitch, maxPitch)
        }
        if (stamp.id == SINGLE_NOTE.id) return listOf(anchor)
        if (stamp.isDiatonic) {
            return ScaleCatalog.buildDiatonicChord(anchor, scaleRoot, scale, stamp.diatonicDegrees, minPitch, maxPitch)
        }
        return stamp.semitoneOffsets.map { offset ->
            val raw = (anchor + offset).coerceIn(minPitch, maxPitch)
            if (scaleLockEnabled && scale.id != ScaleCatalog.CHROMATIC.id) {
                ScaleCatalog.snapPitchToScale(raw, scaleRoot, scale, minPitch, maxPitch)
            } else {
                raw
            }
        }.distinct().sorted()
    }
}

/**
 * Pure MIDI Strumizer & Humanizer transforms for Piano Roll notes (Undo-friendly).
 */
object MidiHumanizeEngine {
    const val TICKS_PER_BEAT = 480.0

    /**
     * Groups simultaneous chord notes (within 0.06 beats) and offsets them by [strumMs]
     * sequentially either upward (low->high) or downward (high->low).
     */
    fun applyStrumizer(
        notes: List<MidiNoteEntity>,
        bpm: Double,
        strumMs: Float,
        strumUp: Boolean,
        clipLengthBeats: Double
    ): List<MidiNoteEntity> {
        if (notes.size < 2 || strumMs <= 0.1f) return notes
        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val stepBeats = (strumMs.coerceIn(0f, 40f).toDouble() / 1000.0) * (safeBpm / 60.0)
        val sortedByTime = notes.sortedBy { it.startBeat }

        val groups = mutableListOf<MutableList<MidiNoteEntity>>()
        for (note in sortedByTime) {
            val lastGroup = groups.lastOrNull()
            if (lastGroup != null && abs(note.startBeat - lastGroup.first().startBeat) <= 0.06) {
                lastGroup.add(note)
            } else {
                groups.add(mutableListOf(note))
            }
        }

        val updatedById = HashMap<Long, MidiNoteEntity>(notes.size)
        for (group in groups) {
            if (group.size <= 1) {
                updatedById[group[0].id] = group[0]
                continue
            }
            val ordered = if (strumUp) group.sortedBy { it.pitch } else group.sortedByDescending { it.pitch }
            ordered.forEachIndexed { idx, note ->
                val shift = idx * stepBeats
                val maxStart = (clipLengthBeats - 0.0625).coerceAtLeast(0.0)
                val newStart = (note.startBeat + shift).coerceIn(0.0, maxStart)
                val actualShift = (newStart - note.startBeat).coerceAtLeast(0.0)
                val newDur = (note.durationBeats - actualShift).coerceAtLeast(0.0625)
                    .coerceAtMost((clipLengthBeats - newStart).coerceAtLeast(0.0625))
                updatedById[note.id] = note.copy(startBeat = newStart, durationBeats = newDur)
            }
        }
        return notes.map { updatedById[it.id] ?: it }
    }

    /**
     * Adds natural random Velocity (±[velocityRange]) and timing micro-offsets (±[timingTicks] at 480 PPQ).
     */
    fun applyHumanizer(
        notes: List<MidiNoteEntity>,
        velocityRange: Int,
        timingTicks: Int,
        clipLengthBeats: Double,
        random: Random = Random.Default
    ): List<MidiNoteEntity> {
        if (notes.isEmpty()) return notes
        val velR = velocityRange.coerceIn(0, 20)
        val tickR = timingTicks.coerceIn(0, 15)
        if (velR == 0 && tickR == 0) return notes

        return notes.map { note ->
            val velDelta = if (velR > 0) random.nextInt(-velR, velR + 1) else 0
            val tickDelta = if (tickR > 0) random.nextInt(-tickR, tickR + 1) else 0
            val beatDelta = tickDelta / TICKS_PER_BEAT
            val maxStart = (clipLengthBeats - 0.0625).coerceAtLeast(0.0)
            val newStart = (note.startBeat + beatDelta).coerceIn(0.0, maxStart)
            val newDur = note.durationBeats.coerceAtMost((clipLengthBeats - newStart).coerceAtLeast(0.0625))
            note.copy(
                startBeat = newStart,
                durationBeats = newDur,
                velocity = (note.velocity + velDelta).coerceIn(1, 127)
            )
        }
    }
}
