package com.example.plugins.chords

import com.example.audio.ScaleCatalog
import com.example.audio.ScaleDefinition
import kotlin.math.abs

/**
 * Smart "Live Pianist" Voice Leading, Voicing Stylizer & Scaler 3 Chord Suggestion Engine.
 */
object VoiceLeadingEngine {

    /**
     * Converts a [ChordPadSpec] into concrete MIDI pitches (sorted low -> high) applying
     * [VoiceLeadingMode] relative to [previousVoicing] and [VoicingStyle].
     */
    fun voiceChord(
        chord: ChordPadSpec,
        previousVoicing: List<Int>?,
        voiceLeadingMode: VoiceLeadingMode,
        voicingStyle: VoicingStyle,
        baseOctave: Int = 4
    ): List<Int> {
        val baseRootMidi = ((baseOctave + 1) * 12 + chord.rootPitchClass).coerceIn(36, 72)
        val raw = chord.intervals.map { (baseRootMidi + it).coerceIn(24, 96) }.distinct().sorted()
        if (raw.isEmpty()) return listOf(baseRootMidi)

        // 1. Apply Voice Leading (inversions minimizing total voice movement)
        val voiceLed = when {
            voiceLeadingMode == VoiceLeadingMode.OFF || previousVoicing.isNullOrEmpty() -> raw
            voiceLeadingMode == VoiceLeadingMode.TIGHT -> solveTightVoiceLeading(raw, previousVoicing)
            else -> solveSmoothVoiceLeading(raw, previousVoicing)
        }

        // 2. Apply Voicing Style (Normal / Open / Drop 2 / Drop 3 / Octave Bass)
        val styled = applyVoicingStyle(voiceLed, voicingStyle, chord.rootPitchClass)

        // 3. Honor optional explicit slash bass if present and distinct
        val finalPitches = if (chord.bassPitchClass != null &&
            ((chord.bassPitchClass - chord.rootPitchClass + 12) % 12) != 0 &&
            voicingStyle != VoicingStyle.OCTAVE_BASS
        ) {
            val lowest = styled.firstOrNull() ?: 48
            var bassMidi = ((lowest / 12) * 12) + chord.bassPitchClass
            while (bassMidi >= lowest && bassMidi - 12 >= 28) bassMidi -= 12
            if (bassMidi < 28) bassMidi += 12
            (listOf(bassMidi.coerceIn(28, 60)) + styled).distinct().sorted()
        } else {
            styled
        }

        return finalPitches.map { it.coerceIn(24, 100) }.distinct().sorted()
    }

    /**
     * Evaluates inversions and octave placements to minimize total L1 transition distance
     * from [previousVoicing], producing smooth pianist hand motion.
     */
    private fun solveSmoothVoiceLeading(raw: List<Int>, previousVoicing: List<Int>): List<Int> {
        val n = raw.size
        val targetCenter = previousVoicing.average()
        var bestCandidate = raw
        var bestCost = Double.MAX_VALUE

        // Generate all cyclic inversions across 3 octave transpositions (-12, 0, +12)
        for (inv in 0 until n) {
            val inverted = List(n) { i ->
                val src = raw[(i + inv) % n]
                if (i + inv >= n) src + 12 else src
            }.sorted()

            for (octShift in intArrayOf(-12, 0, 12)) {
                val cand = inverted.map { it + octShift }
                if (cand.first() < 36 || cand.last() > 88) continue
                val cost = voiceMovementCost(previousVoicing, cand, targetCenter)
                if (cost < bestCost) {
                    bestCost = cost
                    bestCandidate = cand
                }
            }
        }
        return bestCandidate
    }

    /**
     * Tight voice leading: maps every chord pitch class to its closest octave neighbor
     * around the centroid of [previousVoicing], minimizing total semitone travel.
     */
    private fun solveTightVoiceLeading(raw: List<Int>, previousVoicing: List<Int>): List<Int> {
        val targetCenter = previousVoicing.average()
        val pitchClasses = raw.map { ((it % 12) + 12) % 12 }.distinct()
        val placed = pitchClasses.map { pc ->
            // Choose octave placement minimizing distance to nearest note in previousVoicing & center
            var bestMidi = 48 + pc
            var bestScore = Double.MAX_VALUE
            for (oct in 3..6) {
                val midi = (oct + 1) * 12 + pc
                if (midi !in 42..80) continue
                val nearestPrev = previousVoicing.minOf { abs(it - midi) }.toDouble()
                val centerDist = abs(midi - targetCenter) * 0.45
                val score = nearestPrev + centerDist
                if (score < bestScore) {
                    bestScore = score
                    bestMidi = midi
                }
            }
            bestMidi
        }.distinct().sorted()
        return placed.ifEmpty { raw }
    }

    /**
     * Total L1 voice-transition cost between two voicings (used in both solver and tests).
     */
    fun totalVoiceMovement(from: List<Int>, to: List<Int>): Int {
        if (from.isEmpty() || to.isEmpty()) return 0
        val a = from.sorted()
        val b = to.sorted()
        val maxLen = maxOf(a.size, b.size)
        var sum = 0
        for (i in 0 until maxLen) {
            val pA = a[i.coerceAtMost(a.lastIndex)]
            val pB = b[i.coerceAtMost(b.lastIndex)]
            sum += abs(pA - pB)
        }
        return sum
    }

    private fun voiceMovementCost(prev: List<Int>, cand: List<Int>, targetCenter: Double): Double {
        val l1 = totalVoiceMovement(prev, cand).toDouble()
        val nearestSum = cand.sumOf { c -> prev.minOf { p -> abs(p - c) } }.toDouble()
        val centerPenalty = abs(cand.average() - targetCenter) * 0.65
        return l1 * 0.65 + nearestSum * 0.35 + centerPenalty
    }

    /**
     * Applies classical & jazz voicing transformations to a sorted chord pitch list.
     */
    fun applyVoicingStyle(
        sortedPitches: List<Int>,
        style: VoicingStyle,
        rootPitchClass: Int
    ): List<Int> {
        if (sortedPitches.isEmpty()) return sortedPitches
        val list = sortedPitches.sorted().toMutableList()
        return when (style) {
            VoicingStyle.NORMAL -> list

            VoicingStyle.OPEN -> {
                // Raise every odd inner voice by an octave for lush cinematic spread
                val out = list.mapIndexed { idx, p ->
                    if (idx % 2 == 1 && p + 12 <= 96) p + 12 else p
                }
                out.distinct().sorted()
            }

            VoicingStyle.DROP_2 -> {
                // Classic Jazz Drop 2: drop the 2nd highest voice down one octave
                if (list.size >= 3) {
                    val idx = list.size - 2
                    list[idx] = (list[idx] - 12).coerceAtLeast(28)
                }
                list.distinct().sorted()
            }

            VoicingStyle.DROP_3 -> {
                // Classic Jazz Drop 3: drop the 3rd highest voice down one octave
                if (list.size >= 4) {
                    val idx = list.size - 3
                    list[idx] = (list[idx] - 12).coerceAtLeast(28)
                } else if (list.size == 3) {
                    list[0] = (list[0] - 12).coerceAtLeast(28)
                }
                list.distinct().sorted()
            }

            VoicingStyle.OCTAVE_BASS -> {
                // Add a deep root note one octave below the lowest chord tone
                val lowest = list.first()
                var bass = ((lowest / 12) * 12) + ((rootPitchClass % 12 + 12) % 12)
                while (bass >= lowest) bass -= 12
                if (lowest - bass < 7 && bass - 12 >= 28) bass -= 12
                val clampedBass = bass.coerceIn(28, 52)
                (listOf(clampedBass) + list).distinct().sorted()
            }
        }
    }

    // ==================== SCALER 3 SUGGEST ENGINE ====================

    data class ChordSuggestionGroups(
        val diatonic: List<ChordPadSpec>,
        val noirCinema: List<ChordPadSpec>,
        val jazzSubstitutions: List<ChordPadSpec>
    )

    /**
     * Analyzes [lastChord] and the active key ([keyRoot] + [scale]) and returns 3 musical
     * continuation groups: Diatonic, Noir/Cinema modal interchange, and Jazz substitutions.
     */
    fun suggestNextChords(
        lastChord: ChordPadSpec?,
        keyRoot: Int,
        scale: ScaleDefinition
    ): ChordSuggestionGroups {
        val root = ((keyRoot % 12) + 12) % 12
        val lastRoot = lastChord?.rootPitchClass ?: root
        val intervals = if (scale.intervals.size >= 5 && scale.id != ScaleCatalog.CHROMATIC.id) {
            scale.intervals.sorted()
        } else {
            listOf(0, 2, 3, 5, 7, 8, 10) // Natural minor fallback
        }

        // 1. Calm Diatonic progressions built directly from scale degrees
        val diatonic = mutableListOf<ChordPadSpec>()
        val scaleLen = intervals.size
        // Prefer functional strong-motion degrees (IV, V, VI, ii, III, i)
        val preferredOrder = listOf(3, 4, 5, 1, 2, 0, 6).filter { it < scaleLen }
        for (deg in preferredOrder) {
            val chordRoot = (root + intervals[deg]) % 12
            if (chordRoot == lastRoot && diatonic.size < 3) continue
            val deg3 = intervals[(deg + 2) % scaleLen] + if (deg + 2 >= scaleLen) 12 else 0
            val deg5 = intervals[(deg + 4) % scaleLen] + if (deg + 4 >= scaleLen) 12 else 0
            val deg7 = intervals[(deg + 6) % scaleLen] + if (deg + 6 >= scaleLen) 12 else 0
            val i3 = (deg3 - intervals[deg] + 12) % 12
            val i5 = (deg5 - intervals[deg] + 12) % 12
            val i7 = (deg7 - intervals[deg] + 12) % 12
            val (qTag, ivs) = classifySeventh(i3, i5, i7)
            diatonic.add(
                ChordPadSpec(
                    id = "sug_dia_$deg",
                    label = ChordPadSpec.buildChordSymbol(chordRoot, qTag),
                    rootPitchClass = chordRoot,
                    intervals = ivs,
                    qualityTag = qTag
                )
            )
            if (diatonic.size >= 4) break
        }

        // 2. Noir / Cinema (Modal interchange: iv m9, ii m7b5, bVI maj7#11, bVII9, vii°7)
        val noirCandidates = listOf(
            Triple((root + 5) % 12, "m9", listOf(0, 3, 7, 10, 14)),       // iv m9 (minor subdominant)
            Triple((root + 8) % 12, "maj7#11", listOf(0, 4, 7, 11, 18)),  // bVI maj7#11
            Triple((root + 2) % 12, "m7b5", listOf(0, 3, 6, 10)),         // ii half-diminished
            Triple((root + 10) % 12, "9", listOf(0, 4, 7, 10, 14)),       // bVII9
            Triple((root + 11) % 12, "dim7", listOf(0, 3, 6, 9)),         // vii°7
            Triple(root, "m(maj7)", listOf(0, 3, 7, 11))                  // i(maj7) detective chord
        ).filter { it.first != lastRoot || it.second != lastChord?.qualityTag }
            .take(4)
            .mapIndexed { idx, (r, q, ivs) ->
                ChordPadSpec(
                    id = "sug_noir_$idx",
                    label = ChordPadSpec.buildChordSymbol(r, q),
                    rootPitchClass = r,
                    intervals = ivs,
                    qualityTag = q
                )
            }

        // 3. Jazz (Secondary dominants V7/ii, V7/V, Tritone sub bII13, Altered V7alt)
        val fifthUpFromLast = (lastRoot + 7) % 12
        val tritoneSubOfV = (root + 1) % 12
        val domV = (root + 7) % 12
        val secDomOfii = (root + 9) % 12
        val secDomOfV = (root + 2) % 12
        val jazzCandidates = listOf(
            Triple(domV, "7alt", listOf(0, 4, 8, 10, 15)),                // V7alt
            Triple(tritoneSubOfV, "13", listOf(0, 4, 10, 14, 21)),        // bII13 tritone sub
            Triple(secDomOfii, "7#9", listOf(0, 4, 7, 10, 15)),           // V7/ii secondary dom
            Triple(secDomOfV, "13", listOf(0, 4, 10, 14, 21)),            // V7/V secondary dom
            Triple(fifthUpFromLast, "7alt", listOf(0, 4, 8, 10, 15))      // Backcycle dominant
        ).distinctBy { it.first to it.second }
            .filter { it.first != lastRoot || it.second != lastChord?.qualityTag }
            .take(4)
            .mapIndexed { idx, (r, q, ivs) ->
                ChordPadSpec(
                    id = "sug_jazz_$idx",
                    label = ChordPadSpec.buildChordSymbol(r, q),
                    rootPitchClass = r,
                    intervals = ivs,
                    qualityTag = q
                )
            }

        return ChordSuggestionGroups(
            diatonic = diatonic,
            noirCinema = noirCandidates,
            jazzSubstitutions = jazzCandidates
        )
    }

    private fun classifySeventh(i3: Int, i5: Int, i7: Int): Pair<String, List<Int>> = when {
        i3 == 3 && i5 == 6 && i7 == 10 -> "m7b5" to listOf(0, 3, 6, 10)
        i3 == 3 && i5 == 6 && i7 == 9 -> "dim7" to listOf(0, 3, 6, 9)
        i3 == 3 && i5 == 7 && i7 == 11 -> "m(maj7)" to listOf(0, 3, 7, 11)
        i3 == 3 && i5 == 7 -> "m9" to listOf(0, 3, 7, 10, 14)
        i3 == 4 && i5 == 7 && i7 == 11 -> "maj9" to listOf(0, 4, 7, 11, 14)
        i3 == 4 && i5 == 7 && i7 == 10 -> "9" to listOf(0, 4, 7, 10, 14)
        else -> "add9" to listOf(0, i3, i5, 14)
    }
}
