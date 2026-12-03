package com.example.audio

import com.example.data.PitchSourceMode
import com.example.data.StepConditionMode
import com.example.data.StepPlaybackDirection
import com.example.data.StepRateOption

/**
 * Premade Patterns & Templates Browser Library for Step Sequencer (Logic Pro Guide pp. 304-305).
 * Categories: Drums, Bass, Chords, Melodic, Experimental, Templates.
 */
data class StepPatternPreset(
    val id: String,
    val name: String,
    val category: String, // Drums, Bass, Chords, Melodic, Experimental, Templates
    val description: String,
    val build: (keyRoot: Int) -> StepPatternConfig
)

object StepPatternsLibrary {

    val CATEGORIES = listOf("All", "Drums", "Bass", "Chords", "Melodic", "Experimental", "Templates")

    private fun makeSteps(len: Int, onIndices: Set<Int>, accentIndices: Set<Int> = emptySet(), vel: Int = 96): List<StepCellData> =
        List(len) { i ->
            StepCellData(
                on = i in onIndices,
                velocity = if (i in accentIndices) 122 else vel,
                gate = 0.80f
            )
        }

    val PRESETS: List<StepPatternPreset> = listOf(
        // DRUMS
        StepPatternPreset(
            id = "pat_house_4floor",
            name = "Deep House 4-on-Floor",
            category = "Drums",
            description = "Classic 16-step house groove with offbeat open hats & syncopated clap",
            build = {
                StepPatternConfig(
                    patternLengthSteps = 16,
                    swing = 56,
                    rows = listOf(
                        StepRowConfig("kick", "Kick", basePitch = 36, colorIndex = 0, steps = makeSteps(16, setOf(0, 4, 8, 12), setOf(0, 8), 116)),
                        StepRowConfig("clap", "Clap", basePitch = 39, colorIndex = 1, steps = makeSteps(16, setOf(4, 12), setOf(12), 108)),
                        StepRowConfig("chh", "Hi-Hat Closed", basePitch = 42, colorIndex = 2, steps = makeSteps(16, setOf(0, 2, 4, 6, 8, 10, 12, 14), setOf(2, 6, 10, 14), 80)),
                        StepRowConfig("ohh", "Hi-Hat Open", basePitch = 46, colorIndex = 3, steps = makeSteps(16, setOf(2, 10, 14), setOf(14), 94)),
                        StepRowConfig("perc", "Rimshot", basePitch = 40, colorIndex = 4, steps = makeSteps(16, setOf(3, 11, 15), emptySet(), 76))
                    )
                )
            }
        ),
        StepPatternPreset(
            id = "pat_trap_808",
            name = "Modern Trap & Hat Rolls",
            category = "Drums",
            description = "Syncopated 808 kicks with 3x/4x hi-hat note repeats and chance variations",
            build = {
                val hatSteps = List(16) { i ->
                    StepCellData(
                        on = true,
                        velocity = if (i % 4 == 0) 104 else 78,
                        noteRepeat = when (i) { 7 -> 3; 14 -> 4; 15 -> 2; else -> 1 },
                        repeatVelocityRamp = if (i == 14) 0.5f else 0f
                    )
                }
                StepPatternConfig(
                    patternLengthSteps = 16,
                    swing = 52,
                    rows = listOf(
                        StepRowConfig("kick", "Kick 808", basePitch = 36, colorIndex = 0, steps = makeSteps(16, setOf(0, 3, 6, 10), setOf(0, 10), 120)),
                        StepRowConfig("snare", "Trap Snare", basePitch = 38, colorIndex = 1, steps = makeSteps(16, setOf(8), setOf(8), 124)),
                        StepRowConfig("chh", "Hi-Hat Rolls", basePitch = 42, colorIndex = 2, steps = hatSteps),
                        StepRowConfig("clap", "Accent Clap", basePitch = 39, colorIndex = 3, steps = makeSteps(16, setOf(8, 15), emptySet(), 96))
                    )
                )
            }
        ),
        StepPatternPreset(
            id = "pat_breakbeat",
            name = "UK Breakbeat Funk",
            category = "Drums",
            description = "Ghost snares with Recurrence conditions and funky kick syncopation",
            build = {
                val snareSteps = List(16) { i ->
                    when (i) {
                        4, 12 -> StepCellData(on = true, velocity = 118)
                        7, 9, 15 -> StepCellData(on = true, velocity = 62, chance = 80, conditionMode = StepConditionMode.RECURRENCE.name, recurrencePass = 2, recurrenceCycles = 2)
                        else -> StepCellData()
                    }
                }
                StepPatternConfig(
                    patternLengthSteps = 16,
                    swing = 58,
                    rows = listOf(
                        StepRowConfig("kick", "Kick", basePitch = 36, colorIndex = 0, steps = makeSteps(16, setOf(0, 2, 10, 11), setOf(0, 10), 114)),
                        StepRowConfig("snare", "Snare", basePitch = 38, colorIndex = 1, steps = snareSteps),
                        StepRowConfig("chh", "Hi-Hat", basePitch = 42, colorIndex = 2, steps = makeSteps(16, setOf(0, 2, 4, 6, 8, 10, 12, 14), setOf(0, 8), 88)),
                        StepRowConfig("ohh", "Open Hat", basePitch = 46, colorIndex = 3, steps = makeSteps(16, setOf(6, 14), emptySet(), 92))
                    )
                )
            }
        ),

        // BASS
        StepPatternPreset(
            id = "pat_acid_bass",
            name = "Acid 303 Mono Bass",
            category = "Bass",
            description = "Mono tied 16th-note acid line with cutoff automation row",
            build = { keyRoot ->
                val root = 36 + keyRoot
                val offsets = listOf(0, 0, 12, 0, 3, 0, 7, 10, 0, 0, 12, 7, 5, 3, 0, -2)
                val ons = setOf(0, 2, 3, 4, 6, 8, 10, 11, 13, 14)
                val ties = setOf(3, 10)
                val autoVals = listOf(45, 52, 95, 88, 64, 58, 105, 112, 50, 62, 118, 92, 78, 70, 60, 85)
                StepPatternConfig(
                    patternLengthSteps = 16,
                    monoMode = true,
                    legato = true,
                    pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
                    keyRoot = keyRoot,
                    rows = listOf(
                        StepRowConfig(
                            id = "acid_mel", name = "303 Line", basePitch = root, colorIndex = 4,
                            steps = List(16) { i ->
                                StepCellData(
                                    on = i in ons,
                                    velocity = if (i in setOf(2, 6, 10)) 120 else 92,
                                    gate = if (i in ties) 1.0f else 0.65f,
                                    noteOffset = offsets[i],
                                    tie = i in ties
                                )
                            }
                        ),
                        StepRowConfig(
                            id = "acid_cut", name = "Auto: Cutoff", isAutomation = true, automationParam = "Cutoff", colorIndex = 5,
                            steps = List(16) { i -> StepCellData(on = true, velocity = autoVals[i]) }
                        )
                    )
                )
            }
        ),
        StepPatternPreset(
            id = "pat_octave_bass",
            name = "Synthwave Octave Pulse",
            category = "Bass",
            description = "Driving 16th-note octave bassline locked to Project Key",
            build = { keyRoot ->
                val root = 36 + keyRoot
                StepPatternConfig(
                    patternLengthSteps = 16,
                    monoMode = true,
                    pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
                    keyRoot = keyRoot,
                    rows = listOf(
                        StepRowConfig(
                            id = "oct_bass", name = "Octave Bass", basePitch = root, colorIndex = 3,
                            steps = List(16) { i ->
                                StepCellData(
                                    on = true,
                                    velocity = if (i % 2 == 0) 114 else 94,
                                    gate = 0.72f,
                                    octaveOffset = if (i % 2 == 1) 1 else 0
                                )
                            }
                        )
                    )
                )
            }
        ),

        // CHORDS
        StepPatternPreset(
            id = "pat_chord_stabs",
            name = "Deep Chord Track Stabs",
            category = "Chords",
            description = "4-voice chord-degree rows following Global Chord Track rhythmically",
            build = { keyRoot ->
                val stabSteps = setOf(0, 3, 6, 10, 14)
                StepPatternConfig(
                    patternLengthSteps = 16,
                    pitchSource = PitchSourceMode.CHORD_TRACK.name,
                    keyRoot = keyRoot,
                    rows = listOf("Root", "3rd", "5th", "7th").mapIndexed { idx, nm ->
                        StepRowConfig(
                            id = "cd_$idx",
                            name = "Chord $nm",
                            isChordDegreeRow = true,
                            chordDegreeIndex = idx,
                            basePitch = 48 + keyRoot + idx * 3,
                            colorIndex = idx % 6,
                            steps = makeSteps(16, stabSteps, setOf(0, 6), 92)
                        )
                    }
                )
            }
        ),

        // MELODIC
        StepPatternPreset(
            id = "pat_arp_pendulum",
            name = "Pendulum Arp Sequence",
            category = "Melodic",
            description = "Melodic arpeggio using Pendulum playback mode and scale quantization",
            build = { keyRoot ->
                val base = 60 + keyRoot
                val degs = listOf(0, 3, 5, 7, 10, 12, 15, 12)
                StepPatternConfig(
                    patternLengthSteps = 16,
                    pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
                    keyRoot = keyRoot,
                    playbackMode = StepPlaybackDirection.PENDULUM.name,
                    rows = listOf(
                        StepRowConfig(
                            id = "arp_row", name = "Pendulum Arp", basePitch = base, colorIndex = 0,
                            playbackDirection = StepPlaybackDirection.PENDULUM.name,
                            steps = List(16) { i ->
                                StepCellData(on = i % 2 == 0 || i in setOf(3, 11, 15), velocity = 98, gate = 0.75f, noteOffset = degs[i % degs.size])
                            }
                        )
                    )
                )
            }
        ),

        // EXPERIMENTAL
        StepPatternPreset(
            id = "pat_polyrhythm",
            name = "Polyrhythmic Wander (5 vs 7)",
            category = "Experimental",
            description = "Independent row loop lengths (5, 7, 11 steps) with Wander & Shuffle modes",
            build = { keyRoot ->
                val base = 60 + keyRoot
                StepPatternConfig(
                    patternLengthSteps = 16,
                    pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
                    keyRoot = keyRoot,
                    rows = listOf(
                        StepRowConfig("poly_5", "Pulse 5 (Wander)", basePitch = base, colorIndex = 0, loopStart = 0, loopEnd = 4, playbackDirection = StepPlaybackDirection.WANDER.name, steps = makeSteps(16, setOf(0, 2, 4), setOf(0), 104)),
                        StepRowConfig("poly_7", "Pulse 7 (Shuffle)", basePitch = base + 7, colorIndex = 2, loopStart = 0, loopEnd = 6, playbackDirection = StepPlaybackDirection.SHUFFLE.name, steps = makeSteps(16, setOf(0, 1, 3, 5), setOf(3), 92)),
                        StepRowConfig("poly_11", "Pulse 11 (Ping-Pong)", basePitch = base + 12, colorIndex = 4, loopStart = 0, loopEnd = 10, playbackDirection = StepPlaybackDirection.PING_PONG.name, steps = makeSteps(16, setOf(0, 4, 7, 10), emptySet(), 86))
                    )
                )
            }
        ),

        // TEMPLATES
        StepPatternPreset(
            id = "tpl_empty_drums",
            name = "Empty 8-Piece Drum Kit",
            category = "Templates",
            description = "Clean 16-step drum template ready for programming or Live Record",
            build = {
                val pieces = listOf(36 to "Kick", 38 to "Snare", 39 to "Clap", 42 to "Hi-Hat Closed", 46 to "Hi-Hat Open", 43 to "Low Tom", 45 to "Mid Tom", 49 to "Crash")
                StepPatternConfig(
                    patternLengthSteps = 16,
                    rows = pieces.mapIndexed { idx, (p, nm) ->
                        StepRowConfig("tpl_d_$idx", nm, basePitch = p, colorIndex = idx % 6, steps = List(16) { StepCellData() })
                    }
                )
            }
        ),
        StepPatternPreset(
            id = "tpl_empty_melodic",
            name = "Empty Scale Grid (1 Octave)",
            category = "Templates",
            description = "Blank 8-note scale rows locked to Project Key",
            build = { keyRoot ->
                val scale = listOf(0, 2, 3, 5, 7, 8, 10, 12).reversed()
                StepPatternConfig(
                    patternLengthSteps = 16,
                    pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
                    keyRoot = keyRoot,
                    rows = scale.mapIndexed { idx, semi ->
                        val p = 48 + keyRoot + semi
                        StepRowConfig("tpl_m_$idx", ChordAnalyzer.midiPitchToName(p), basePitch = p, colorIndex = idx % 6, steps = List(16) { StepCellData() })
                    }
                )
            }
        )
    )
}
