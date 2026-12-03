package com.example.audio

import com.example.data.ChordItemEntity
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.MidiNoteEntity

/**
 * Custom chord slot used by both Chord Strips and Guitar Strips Play Surfaces (Guide pp. 101-103).
 */
data class CustomChordSpec(
    val rootPitch: Int, // 0..11
    val quality: String = "Maj", // Maj, Min, Dim, Aug, Sus2, Sus4, 5
    val extension: String = "None", // None, 6, 7, maj7, 9, add9, 11, 13, b5, #9
    val bassPitch: Int? = null,
    val isEmpty: Boolean = false
) {
    val label: String
        get() {
            if (isEmpty) return "—"
            val root = MUSICAL_KEY_ROOTS[rootPitch.coerceIn(0, 11)]
            val q = when (quality) {
                "Maj" -> ""
                "Min" -> "m"
                else -> quality.lowercase()
            }
            val ext = if (extension == "None") "" else extension
            val bass = bassPitch?.let { "/${MUSICAL_KEY_ROOTS[it.coerceIn(0, 11)]}" } ?: ""
            return "$root$q$ext$bass"
        }
    val displaySymbol: String get() = label

    fun buildMidiNotes(baseOctaveMidi: Int = 60): List<Int> {
        if (isEmpty) return emptyList()
        val base = baseOctaveMidi + rootPitch.coerceIn(0, 11)
        val intervals = mutableListOf(0)
        when (quality) {
            "Maj" -> intervals.addAll(listOf(4, 7))
            "Min" -> intervals.addAll(listOf(3, 7))
            "Dim" -> intervals.addAll(listOf(3, 6))
            "Aug" -> intervals.addAll(listOf(4, 8))
            "Sus2" -> intervals.addAll(listOf(2, 7))
            "Sus4" -> intervals.addAll(listOf(5, 7))
            "5" -> intervals.add(7)
            else -> intervals.addAll(listOf(4, 7))
        }
        when (extension) {
            "6" -> intervals.add(9)
            "7" -> intervals.add(10)
            "maj7" -> intervals.add(11)
            "9" -> { intervals.add(10); intervals.add(14) }
            "add9" -> intervals.add(14)
            "11" -> { intervals.add(10); intervals.add(17) }
            "13" -> { intervals.add(10); intervals.add(21) }
            "b5" -> { intervals.remove(7); intervals.add(6) }
            "#9" -> { intervals.add(10); intervals.add(15) }
        }
        return intervals.distinct().sorted().map { (base + it).coerceIn(24, 108) }
    }

    fun bassMidiNote(octaveBase: Int = 36): Int {
        val pc = (bassPitch ?: rootPitch).coerceIn(0, 11)
        return (octaveBase + pc).coerceIn(24, 60)
    }
}

data class ChordProgressionPreset(
    val id: String,
    val label: String,
    val degrees: List<Pair<Int, String>> // semitone offset from tonic -> quality
)

/**
 * Music theory engine for Logic Pro Guide pp. 150-163:
 * - Chord symbol text parser ("C7(#9)", "Dm7/G", "Fsus4")
 * - MIDI chord detector ("Use MIDI Input" & Chord ID)
 * - Key signature analyzer from chord sequence
 * - Roman numeral chord progressions adapted to project key
 * - Session Player chord-following note generator
 */
object ChordAnalyzer {

    val CHORD_QUALITIES = listOf("Maj", "Min", "Sus2", "Sus4", "5", "Aug", "Dim")
    val CHORD_EXTENSIONS = listOf("b5", "#5", "6", "7", "maj7", "b9", "9", "#9", "11", "#11", "b13", "13")
    val CHORD_SCALES = listOf(
        "Auto",
        "Major (Ionian)",
        "Natural Minor (Aeolian)",
        "Dorian",
        "Mixolydian",
        "Lydian",
        "Mixolydian #9",
        "Pentatonic Minor"
    )

    /**
     * Full 27 Logic Pro Scale Quantize & Step Sequencer scales (Logic Pro Guide pp. 246, 297).
     */
    val ALL_SCALES: LinkedHashMap<String, List<Int>> = linkedMapOf(
        "Chromatic" to listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
        "Major (Ionian)" to listOf(0, 2, 4, 5, 7, 9, 11),
        "Natural Minor (Aeolian)" to listOf(0, 2, 3, 5, 7, 8, 10),
        "Harmonic Minor" to listOf(0, 2, 3, 5, 7, 8, 11),
        "Melodic Minor" to listOf(0, 2, 3, 5, 7, 9, 11),
        "Dorian" to listOf(0, 2, 3, 5, 7, 9, 10),
        "Phrygian" to listOf(0, 1, 3, 5, 7, 8, 10),
        "Lydian" to listOf(0, 2, 4, 6, 7, 9, 11),
        "Mixolydian" to listOf(0, 2, 4, 5, 7, 9, 10),
        "Locrian" to listOf(0, 1, 3, 5, 6, 8, 10),
        "Major Pentatonic" to listOf(0, 2, 4, 7, 9),
        "Minor Pentatonic" to listOf(0, 3, 5, 7, 10),
        "Blues" to listOf(0, 3, 5, 6, 7, 10),
        "Major Blues" to listOf(0, 2, 3, 4, 7, 9),
        "Whole Tone" to listOf(0, 2, 4, 6, 8, 10),
        "Diminished (H-W)" to listOf(0, 1, 3, 4, 6, 7, 9, 10),
        "Diminished (W-H)" to listOf(0, 2, 3, 5, 6, 8, 9, 11),
        "Augmented" to listOf(0, 3, 4, 7, 8, 11),
        "Bebop Major" to listOf(0, 2, 4, 5, 7, 8, 9, 11),
        "Bebop Dominant" to listOf(0, 2, 4, 5, 7, 9, 10, 11),
        "Double Harmonic" to listOf(0, 1, 4, 5, 7, 8, 11),
        "Hungarian Minor" to listOf(0, 2, 3, 6, 7, 8, 11),
        "Neapolitan Minor" to listOf(0, 1, 3, 5, 7, 8, 11),
        "Spanish Phrygian" to listOf(0, 1, 4, 5, 7, 8, 10),
        "Hirajoshi" to listOf(0, 2, 3, 7, 8),
        "In Sen" to listOf(0, 1, 5, 7, 10),
        "Klezmer" to listOf(0, 1, 4, 5, 7, 8, 10)
    )

    fun quantizePitchToScale(pitch: Int, keyRoot: Int, scaleName: String): Int {
        val intervals = ALL_SCALES[scaleName] ?: ALL_SCALES["Major (Ionian)"]!!
        val allowedPcs = intervals.map { (keyRoot + it) % 12 }.toSet()
        if ((pitch % 12) in allowedPcs) return pitch.coerceIn(0, 127)
        for (delta in 1..6) {
            val down = pitch - delta
            if (down >= 0 && (down % 12) in allowedPcs) return down
            val up = pitch + delta
            if (up <= 127 && (up % 12) in allowedPcs) return up
        }
        return pitch.coerceIn(0, 127)
    }

    fun midiPitchToName(pitch: Int): String {
        val p = pitch.coerceIn(0, 127)
        val note = MUSICAL_KEY_ROOTS[p % 12]
        val oct = (p / 12) - 1
        return "$note$oct"
    }

    val PROGRESSIONS: List<ChordProgressionPreset> = listOf(
        ChordProgressionPreset("ii_V_I", "ii - V - I", listOf(2 to "Min", 7 to "Maj", 0 to "Maj", 0 to "Maj")),
        ChordProgressionPreset("I_V_vi_IV", "I - V - vi - IV", listOf(0 to "Maj", 7 to "Maj", 9 to "Min", 5 to "Maj")),
        ChordProgressionPreset("I_vi_IV_V", "I - vi - IV - V", listOf(0 to "Maj", 9 to "Min", 5 to "Maj", 7 to "Maj")),
        ChordProgressionPreset("ii_I_vi_V", "ii - I - vi - V", listOf(2 to "Min", 0 to "Maj", 9 to "Min", 7 to "Maj")),
        ChordProgressionPreset("IV_I_vi_V", "IV - I - vi - V", listOf(5 to "Maj", 0 to "Maj", 9 to "Min", 7 to "Maj")),
        ChordProgressionPreset("vi_IV_I_V", "vi - IV - I - V", listOf(9 to "Min", 5 to "Maj", 0 to "Maj", 7 to "Maj"))
    )

    fun defaultCustomChordStrips(keyRoot: Int, keyIsMinor: Boolean): List<CustomChordSpec> {
        val degrees = if (keyIsMinor) {
            listOf(
                0 to "Min", 2 to "Dim", 3 to "Maj", 5 to "Min",
                7 to "Min", 8 to "Maj", 10 to "Maj", 7 to "Maj"
            )
        } else {
            listOf(
                4 to "Min", 9 to "Min", 2 to "Min", 7 to "Maj",
                0 to "Maj", 5 to "Maj", 10 to "Maj", 11 to "Dim"
            )
        }
        return degrees.map { (offset, quality) ->
            CustomChordSpec(rootPitch = (keyRoot + offset) % 12, quality = quality)
        }
    }

    fun specToVoicing(spec: CustomChordSpec, baseOctaveMidi: Int = 54): List<Int> =
        spec.buildMidiNotes(baseOctaveMidi)

    fun specToBassMidi(spec: CustomChordSpec): Int = spec.bassMidiNote(36)

    fun specToGuitarVoicing(spec: CustomChordSpec): List<Int> {
        if (spec.isEmpty) return emptyList()
        val bass = spec.bassMidiNote(40)
        val upper = spec.buildMidiNotes(52)
        val combined = (listOf(bass, bass + 7) + upper + upper.map { it + 12 })
            .map { it.coerceIn(40, 79) }
            .distinct()
            .sorted()
        return if (combined.size >= 6) combined.take(6) else combined
    }

    fun recognizeChordFromMidiPitches(pitches: Collection<Int>): ChordItemEntity? =
        detectChordFromMidiPitches(pitches)

    /**
     * Parse user text chord symbol like "C7(#9)", "Am7/G", "F#m", "Bbsus4", "G5".
     */
    fun parseChordSymbol(text: String): ChordItemEntity? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val slashParts = trimmed.split("/")
        val mainPart = slashParts[0].trim()
        val bassPart = slashParts.getOrNull(1)?.trim()

        val (rootPitch, rootLen) = parseNoteNamePrefix(mainPart) ?: return null
        var rest = mainPart.substring(rootLen).trim()
        val bassPitch = bassPart?.let { parseNoteNamePrefix(it)?.first }

        var quality = "Maj"
        when {
            rest.startsWith("maj", ignoreCase = true) && !rest.startsWith("maj7", ignoreCase = true) -> {
                quality = "Maj"; rest = rest.drop(3)
            }
            rest.startsWith("min", ignoreCase = true) -> {
                quality = "Min"; rest = rest.drop(3)
            }
            rest.startsWith("m") && !rest.startsWith("maj", ignoreCase = true) -> {
                quality = "Min"; rest = rest.drop(1)
            }
            rest.startsWith("dim", ignoreCase = true) -> {
                quality = "Dim"; rest = rest.drop(3)
            }
            rest.startsWith("aug", ignoreCase = true) -> {
                quality = "Aug"; rest = rest.drop(3)
            }
            rest.startsWith("sus2", ignoreCase = true) -> {
                quality = "Sus2"; rest = rest.drop(4)
            }
            rest.startsWith("sus4", ignoreCase = true) -> {
                quality = "Sus4"; rest = rest.drop(4)
            }
            rest.startsWith("sus", ignoreCase = true) -> {
                quality = "Sus4"; rest = rest.drop(3)
            }
            rest == "5" -> {
                quality = "5"; rest = ""
            }
        }

        val cleanedExts = rest.replace("(", ",").replace(")", ",")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return ChordItemEntity(
            projectId = 0L,
            startBeat = 0.0,
            lengthBeats = 4.0,
            rootPitch = rootPitch,
            quality = quality,
            extensions = cleanedExts.joinToString(","),
            bassPitch = bassPitch
        )
    }

    private fun parseNoteNamePrefix(s: String): Pair<Int, Int>? {
        if (s.isEmpty()) return null
        val base = when (s[0].uppercaseChar()) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            'B' -> 11
            else -> return null
        }
        return if (s.length >= 2 && (s[1] == '#' || s[1] == '♯')) {
            ((base + 1) % 12) to 2
        } else if (s.length >= 2 && (s[1] == 'b' || s[1] == '♭')) {
            ((base + 11) % 12) to 2
        } else {
            base to 1
        }
    }

    /**
     * Detect chord root, quality & extension from a set of MIDI pitches (Use MIDI Input & Chord ID).
     */
    fun detectChordFromMidiPitches(pitches: Collection<Int>): ChordItemEntity? {
        if (pitches.isEmpty()) return null
        val sorted = pitches.distinct().sorted()
        val bassPc = sorted.first() % 12
        val pcs = sorted.map { it % 12 }.distinct()
        if (pcs.size == 1) {
            return ChordItemEntity(projectId = 0L, startBeat = 0.0, rootPitch = pcs[0], quality = "Maj")
        }

        data class Template(val quality: String, val ext: String, val intervals: Set<Int>)
        val templates = listOf(
            Template("Maj", "", setOf(0, 4, 7)),
            Template("Min", "", setOf(0, 3, 7)),
            Template("Maj", "7", setOf(0, 4, 7, 10)),
            Template("Maj", "maj7", setOf(0, 4, 7, 11)),
            Template("Min", "7", setOf(0, 3, 7, 10)),
            Template("Dim", "", setOf(0, 3, 6)),
            Template("Aug", "", setOf(0, 4, 8)),
            Template("Sus4", "", setOf(0, 5, 7)),
            Template("Sus2", "", setOf(0, 2, 7)),
            Template("5", "", setOf(0, 7))
        )

        var bestScore = -100
        var bestRoot = bassPc
        var bestTemplate = templates[0]

        for (root in pcs) {
            val rel = pcs.map { (it - root + 12) % 12 }.toSet()
            for (tpl in templates) {
                val matches = rel.intersect(tpl.intervals).size
                val missing = tpl.intervals.size - matches
                val extra = rel.size - matches
                val bassBonus = if (root == bassPc) 2 else 0
                val score = matches * 4 - missing * 3 - extra * 2 + bassBonus
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestTemplate = tpl
                }
            }
        }

        return ChordItemEntity(
            projectId = 0L,
            startBeat = 0.0,
            lengthBeats = 4.0,
            rootPitch = bestRoot,
            quality = bestTemplate.quality,
            extensions = bestTemplate.ext,
            bassPitch = if (bassPc != bestRoot && pcs.size >= 3) bassPc else null
        )
    }

    /**
     * Chord ID: Analyze MIDI notes in a region per bar and return detected chords.
     */
    fun analyzeChordsFromMidiNotes(
        projectId: Long,
        regionStartBeat: Double,
        regionLengthBeats: Double,
        notes: List<MidiNoteEntity>,
        beatsPerBar: Int = 4
    ): List<ChordItemEntity> {
        if (notes.isEmpty()) return emptyList()
        val barLen = beatsPerBar.coerceIn(2, 12).toDouble()
        val numBars = kotlin.math.ceil(regionLengthBeats / barLen).toInt().coerceAtLeast(1)
        val groupId = System.currentTimeMillis()
        val result = mutableListOf<ChordItemEntity>()
        for (bar in 0 until numBars) {
            val bStart = bar * barLen
            val bEnd = bStart + barLen
            val barNotes = notes.filter { it.startBeat < bEnd && (it.startBeat + it.durationBeats) > bStart }
            val detected = detectChordFromMidiPitches(barNotes.map { it.pitch }) ?: continue
            result.add(
                detected.copy(
                    projectId = projectId,
                    startBeat = regionStartBeat + bStart,
                    lengthBeats = barLen,
                    groupId = groupId
                )
            )
        }
        return result
    }

    /**
     * Analyze a range of chords to determine best matching Key Signature (root 0..11, isMinor).
     */
    fun analyzeKeySignature(chords: List<ChordItemEntity>): Pair<Int, Boolean> {
        if (chords.isEmpty()) return 0 to false
        val majorScale = setOf(0, 2, 4, 5, 7, 9, 11)
        val minorScale = setOf(0, 2, 3, 5, 7, 8, 10)
        var bestKey = 0
        var bestMinor = false
        var bestScore = Int.MIN_VALUE

        for (root in 0..11) {
            for (isMinor in listOf(false, true)) {
                val scale = if (isMinor) minorScale else majorScale
                var score = 0
                chords.forEachIndexed { idx, chord ->
                    val chordPcs = chordToPitchClasses(chord)
                    val inScale = chordPcs.count { ((it - root + 12) % 12) in scale }
                    val outScale = chordPcs.size - inScale
                    score += inScale * 3 - outScale * 4
                    // Tonic bonus for first/last chord
                    val relRoot = (chord.rootPitch - root + 12) % 12
                    if (relRoot == 0) {
                        val matchesMode = (isMinor && chord.quality == "Min") || (!isMinor && chord.quality == "Maj")
                        if (matchesMode) score += if (idx == 0 || idx == chords.lastIndex) 8 else 4
                    }
                    if (relRoot == 7) score += 2 // Dominant
                }
                if (score > bestScore) {
                    bestScore = score
                    bestKey = root
                    bestMinor = isMinor
                }
            }
        }
        return bestKey to bestMinor
    }

    fun chordToPitchClasses(chord: ChordItemEntity): List<Int> {
        val spec = CustomChordSpec(
            rootPitch = chord.rootPitch,
            quality = chord.quality,
            extension = chord.extensions.split(",").firstOrNull()?.trim().orEmpty().ifEmpty { "None" },
            bassPitch = chord.bassPitch
        )
        return spec.buildMidiNotes(48).map { it % 12 }.distinct()
    }

    fun chordToMidiVoicing(chord: ChordItemEntity, octaveBase: Int = 48): List<Int> {
        val spec = CustomChordSpec(
            rootPitch = chord.rootPitch,
            quality = chord.quality,
            extension = chord.extensions.split(",").firstOrNull()?.trim().orEmpty().ifEmpty { "None" },
            bassPitch = chord.bassPitch
        )
        val notes = spec.buildMidiNotes(octaveBase).toMutableList()
        chord.bassPitch?.let { bp ->
            val bassNote = (octaveBase - 12 + bp).coerceIn(28, 52)
            if (bassNote !in notes) notes.add(0, bassNote)
        }
        return notes
    }

    /**
     * Build a chord progression adapted to the given key signature.
     */
    fun buildProgression(
        projectId: Long,
        preset: ChordProgressionPreset,
        startBeat: Double,
        barLengthBeats: Double,
        keyRoot: Int,
        keyIsMinor: Boolean
    ): List<ChordItemEntity> {
        val groupId = System.currentTimeMillis()
        return preset.degrees.mapIndexed { idx, (degOffset, rawQuality) ->
            val adjustedOffset = if (keyIsMinor) {
                when (degOffset) {
                    4 -> 3
                    9 -> 8
                    11 -> 10
                    else -> degOffset
                }
            } else degOffset
            val quality = if (keyIsMinor && degOffset == 0) "Min" else rawQuality
            ChordItemEntity(
                projectId = projectId,
                startBeat = startBeat + idx * barLengthBeats,
                lengthBeats = barLengthBeats,
                rootPitch = (keyRoot + adjustedOffset) % 12,
                quality = quality,
                groupId = groupId
            )
        }
    }

    /**
     * Generate musical accompaniment MIDI notes for a Session Player region following chords.
     */
    fun generateSessionPlayerNotes(
        clipId: Long,
        clipStartBeat: Double,
        clipLengthBeats: Double,
        chords: List<ChordItemEntity>,
        isBassInstrument: Boolean,
        isDrumInstrument: Boolean
    ): List<MidiNoteEntity> {
        val out = mutableListOf<MidiNoteEntity>()
        if (isDrumInstrument) {
            val bars = kotlin.math.ceil(clipLengthBeats / 4.0).toInt().coerceAtLeast(1)
            for (bar in 0 until bars) {
                val b = bar * 4.0
                if (b >= clipLengthBeats) break
                out.add(MidiNoteEntity(clipId = clipId, pitch = 36, startBeat = b, durationBeats = 0.25, velocity = 114))
                out.add(MidiNoteEntity(clipId = clipId, pitch = 38, startBeat = b + 1.0, durationBeats = 0.25, velocity = 104))
                out.add(MidiNoteEntity(clipId = clipId, pitch = 36, startBeat = b + 2.0, durationBeats = 0.25, velocity = 112))
                out.add(MidiNoteEntity(clipId = clipId, pitch = 38, startBeat = b + 3.0, durationBeats = 0.25, velocity = 108))
                for (s in 0 until 8) {
                    val t = b + s * 0.5
                    if (t < clipLengthBeats) {
                        out.add(MidiNoteEntity(clipId = clipId, pitch = if (s == 7 && bar == bars - 1) 46 else 42, startBeat = t, durationBeats = 0.2, velocity = if (s % 2 == 0) 92 else 74))
                    }
                }
            }
            return out.filter { it.startBeat < clipLengthBeats }
        }

        val activeChords = chords.ifEmpty {
            listOf(ChordItemEntity(projectId = 0L, startBeat = clipStartBeat, lengthBeats = clipLengthBeats, rootPitch = 0, quality = "Maj"))
        }

        var cursor = 0.0
        while (cursor < clipLengthBeats) {
            val globalBeat = clipStartBeat + cursor
            val chord = activeChords.firstOrNull { globalBeat >= it.startBeat && globalBeat < it.startBeat + it.lengthBeats }
                ?: activeChords.lastOrNull { it.startBeat <= globalBeat }
                ?: activeChords.first()
            val stepLen = minOf(2.0, clipLengthBeats - cursor)
            if (isBassInstrument) {
                val root = 36 + (chord.bassPitch ?: chord.rootPitch)
                val fifth = root + 7
                out.add(MidiNoteEntity(clipId = clipId, pitch = root, startBeat = cursor, durationBeats = 0.9, velocity = 108))
                if (cursor + 1.0 < clipLengthBeats) {
                    out.add(MidiNoteEntity(clipId = clipId, pitch = fifth, startBeat = cursor + 1.0, durationBeats = 0.45, velocity = 92))
                }
                if (cursor + 1.5 < clipLengthBeats) {
                    out.add(MidiNoteEntity(clipId = clipId, pitch = root, startBeat = cursor + 1.5, durationBeats = 0.45, velocity = 98))
                }
            } else {
                val voicing = chordToMidiVoicing(chord, octaveBase = 54)
                voicing.forEachIndexed { idx, p ->
                    out.add(
                        MidiNoteEntity(
                            clipId = clipId,
                            pitch = p,
                            startBeat = cursor + idx * 0.03,
                            durationBeats = (stepLen - 0.1).coerceAtLeast(0.4),
                            velocity = (94 - idx * 4).coerceIn(60, 115)
                        )
                    )
                }
            }
            cursor += 2.0
        }
        return out
    }

    fun serializeRegionChords(chords: List<ChordItemEntity>): String =
        chords.joinToString(";") { c ->
            "${c.startBeat}|${c.lengthBeats}|${c.rootPitch}|${c.quality}|${c.extensions}|${c.bassPitch ?: -1}"
        }

    fun parseRegionChords(json: String, projectId: Long): List<ChordItemEntity> {
        if (json.isBlank()) return emptyList()
        return json.split(";").mapNotNull { entry ->
            val p = entry.split("|")
            if (p.size < 4) return@mapNotNull null
            ChordItemEntity(
                projectId = projectId,
                startBeat = p[0].toDoubleOrNull() ?: 0.0,
                lengthBeats = (p[1].toDoubleOrNull() ?: 4.0).coerceAtLeast(0.5),
                rootPitch = (p[2].toIntOrNull() ?: 0).coerceIn(0, 11),
                quality = p[3].ifBlank { "Maj" },
                extensions = p.getOrNull(4).orEmpty(),
                bassPitch = p.getOrNull(5)?.toIntOrNull()?.takeIf { it in 0..11 }
            )
        }
    }
}
