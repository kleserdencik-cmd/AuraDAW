package com.example.plugins.chords

import com.example.plugins.AuraInstrumentInstance
import kotlin.math.floor
import kotlin.random.Random

/**
 * Baked MIDI note output from [AuraArpEngine] (ready for Piano Roll / MidiNoteEntity insertion).
 */
data class BakedMidiNote(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int
)

/**
 * Dual-purpose AuraChords Pattern Arpeggiator & Progression Baking Engine:
 * 1) Offline baking of chords / progressions with Voice Leading, Voicing, Strum, Humanize,
 *    16-step Arp pattern (Octave, Tie, Swing, Gate, ALL/RND, Velocity) and Bassline Generator.
 * 2) Pre-compiled flat primitive config + strictly ZERO-ALLOCATION RT-safe [AuraChordsMidiProcessor]
 *    for `AudioEngine`, `WavExporter`, and `ProjectExportEngine`.
 */
object AuraArpEngine {

    /**
     * Generates stepped arpeggio notes for a single voiced chord spanning [spanBeats] starting at [slotStartBeat].
     * Properly handles Swing (odd steps), Gate (15..100%), Octave (-1..+1), ALL, RND, Velocity, and Tie (extending
     * the previous sounding note smoothly across tied steps without retriggering!).
     */
    fun generateArpNotesForChord(
        voicedPitches: List<Int>,
        slotStartBeat: Double,
        spanBeats: Double,
        config: AuraChordsTrackConfig,
        bpm: Double = 120.0,
        random: Random = Random(1337)
    ): List<BakedMidiNote> {
        if (voicedPitches.isEmpty() || spanBeats <= 0.01) return emptyList()
        val sorted = voicedPitches.sorted()
        val stepBeats = config.arpRate.stepBeats.coerceAtLeast(1.0 / 12.0)
        val patLen = config.arpLength.coerceIn(4, 16)
        val steps = config.arpSteps
        val gate = config.arpGate.coerceIn(0.15f, 1.0f).toDouble()
        val swingAmt = config.arpSwing.coerceIn(0f, 0.60f).toDouble()
        val hum = config.humanize.coerceIn(0f, 1f)
        val strumBeats = (config.strumMs.coerceIn(0f, 45f) / 1000.0) * (bpm.coerceIn(40.0, 240.0) / 60.0) * 0.45

        val totalSteps = floor(spanBeats / stepBeats + 1e-6).toInt().coerceAtLeast(1)
        val output = mutableListOf<BakedMidiNote>()
        // Track indices in `output` of the most recently triggered step's notes so Tie can extend them!
        var lastTriggeredIndices = emptyList<Int>()
        var lastTriggeredPitches = emptyList<Int>()

        for (stepIdx in 0 until totalSteps) {
            val patIdx = stepIdx % patLen
            val spec = steps.getOrNull(patIdx) ?: ArpStepSpec()
            val swingOffset = if (stepIdx % 2 == 1) stepBeats * swingAmt * 0.48 else 0.0
            val rawStart = slotStartBeat + stepIdx * stepBeats + swingOffset
            if (rawStart >= slotStartBeat + spanBeats - 0.01) break

            if (!spec.enabled) {
                lastTriggeredIndices = emptyList()
                lastTriggeredPitches = emptyList()
                continue
            }

            val resolvedPitches = resolveStepPitches(sorted, spec.noteSelector, spec.octaveOffset, random)
            if (resolvedPitches.isEmpty()) continue

            // If this step has Tie enabled and we already have an active previous note (or same pitch),
            // extend previous note(s) smoothly across this step instead of re-striking!
            if (spec.tie && lastTriggeredIndices.isNotEmpty()) {
                val targetEnd = minOf(slotStartBeat + spanBeats, rawStart + stepBeats * gate)
                for (outIdx in lastTriggeredIndices) {
                    val prev = output[outIdx]
                    val newDur = (targetEnd - prev.startBeat).coerceAtLeast(prev.durationBeats)
                    output[outIdx] = prev.copy(durationBeats = newDur)
                }
                continue
            }

            val newIndices = ArrayList<Int>(resolvedPitches.size)
            resolvedPitches.forEachIndexed { idxInChord, pitch ->
                val strumShift = if (resolvedPitches.size > 1) idxInChord * strumBeats else 0.0
                val timingJitter = if (hum > 0.01f) ((random.nextDouble() * 2.0 - 1.0) * 0.022 * hum) else 0.0
                val noteStart = (rawStart + strumShift + timingJitter)
                    .coerceIn(slotStartBeat, (slotStartBeat + spanBeats - 0.04).coerceAtLeast(slotStartBeat))
                val maxDur = (slotStartBeat + spanBeats - noteStart).coerceAtLeast(0.05)
                val dur = (stepBeats * gate).coerceAtMost(maxDur).coerceAtLeast(0.05)
                val velJitter = if (hum > 0.01f) ((random.nextDouble() * 2.0 - 1.0) * 14.0 * hum).toInt() else 0
                val vel = (spec.velocity + velJitter).coerceIn(18, 127)
                newIndices.add(output.size)
                output.add(BakedMidiNote(pitch.coerceIn(24, 100), noteStart, dur, vel))
            }
            lastTriggeredIndices = newIndices
            lastTriggeredPitches = resolvedPitches
        }

        return output
    }

    /**
     * Bakes a complete [progression] into MIDI notes relative to beat 0.0 (ready to drop into a clip),
     * applying Voice Leading, Voicing, Strum, Humanize, and active Arpeggiator pattern if `config.arpEnabled`.
     */
    fun bakeProgression(
        progression: List<ProgressionSlot>,
        config: AuraChordsTrackConfig,
        bpm: Double = 120.0,
        baseOctave: Int = 4,
        random: Random = Random(2026)
    ): List<BakedMidiNote> {
        if (progression.isEmpty()) return emptyList()
        val result = mutableListOf<BakedMidiNote>()
        var cursorBeat = 0.0
        var prevVoicing: List<Int>? = null

        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val strumStepBeats = (config.strumMs.coerceIn(0f, 45f) / 1000.0) * (safeBpm / 60.0)
        val hum = config.humanize.coerceIn(0f, 1f)

        for (slot in progression) {
            val len = slot.lengthBeats.coerceIn(0.5, 16.0)
            val voiced = VoiceLeadingEngine.voiceChord(
                chord = slot.chord,
                previousVoicing = prevVoicing,
                voiceLeadingMode = config.voiceLeading,
                voicingStyle = config.voicing,
                baseOctave = baseOctave
            )
            prevVoicing = voiced

            if (config.arpEnabled) {
                result.addAll(
                    generateArpNotesForChord(
                        voicedPitches = voiced,
                        slotStartBeat = cursorBeat,
                        spanBeats = len,
                        config = config,
                        bpm = safeBpm,
                        random = random
                    )
                )
            } else {
                voiced.forEachIndexed { idx, pitch ->
                    val strumShift = idx * strumStepBeats
                    val jitter = if (hum > 0.01f) (random.nextDouble() * 2.0 - 1.0) * 0.025 * hum else 0.0
                    val start = (cursorBeat + strumShift + jitter)
                        .coerceIn(cursorBeat, (cursorBeat + len - 0.125).coerceAtLeast(cursorBeat))
                    val dur = (cursorBeat + len - start - 0.04).coerceAtLeast(0.125)
                    val velJitter = if (hum > 0.01f) ((random.nextDouble() * 2.0 - 1.0) * 14.0 * hum).toInt() else 0
                    val baseVel = if (idx == 0) 104 else 94
                    result.add(
                        BakedMidiNote(
                            pitch = pitch.coerceIn(24, 100),
                            startBeat = start,
                            durationBeats = dur,
                            velocity = (baseVel + velJitter).coerceIn(24, 127)
                        )
                    )
                }
            }
            cursorBeat += len
        }
        return result.sortedWith(compareBy<BakedMidiNote> { it.startBeat }.thenBy { it.pitch })
    }

    /**
     * Generates a musical Bassline strictly following the root (or slash bass) notes of [progression].
     */
    fun generateBassLine(
        progression: List<ProgressionSlot>,
        style: BassLineStyle,
        random: Random = Random(777)
    ): List<BakedMidiNote> {
        if (progression.isEmpty()) return emptyList()
        val notes = mutableListOf<BakedMidiNote>()
        var cursor = 0.0

        progression.forEachIndexed { slotIdx, slot ->
            val len = slot.lengthBeats.coerceIn(0.5, 16.0)
            val rootPc = slot.chord.bassPitchClass ?: slot.chord.rootPitchClass
            val bassMidi = (36 + rootPc).let { if (it > 46) it - 12 else it }.coerceIn(28, 48)
            val nextSlot = progression[(slotIdx + 1) % progression.size]
            val nextPc = nextSlot.chord.bassPitchClass ?: nextSlot.chord.rootPitchClass
            val nextBass = (36 + nextPc).let { if (it > 46) it - 12 else it }.coerceIn(28, 48)

            when (style) {
                BassLineStyle.LONG_SUB -> {
                    notes.add(BakedMidiNote(bassMidi, cursor, (len - 0.05).coerceAtLeast(0.25), 112))
                }

                BassLineStyle.PULSE_8 -> {
                    val steps = (len / 0.5).toInt().coerceAtLeast(1)
                    for (s in 0 until steps) {
                        val accent = if (s % 2 == 0) 110 else 86
                        val p = if (s == steps - 1 && steps >= 4) bassMidi + 7 else bassMidi
                        notes.add(
                            BakedMidiNote(
                                pitch = p.coerceIn(28, 60),
                                startBeat = cursor + s * 0.5,
                                durationBeats = 0.40,
                                velocity = (accent + random.nextInt(-5, 6)).coerceIn(40, 125)
                            )
                        )
                    }
                }

                BassLineStyle.WALKING_JAZZ -> {
                    val beats = len.toInt().coerceAtLeast(1)
                    val thirdOffset = if (3 in slot.chord.intervals) 3 else 4
                    val fifthOffset = if (6 in slot.chord.intervals) 6 else 7
                    for (b in 0 until beats) {
                        val pitch = when {
                            b == 0 -> bassMidi
                            b == beats - 1 -> {
                                // Chromatic approach half-step below/above next bass root
                                if (nextBass >= bassMidi) (nextBass - 1).coerceIn(28, 55)
                                else (nextBass + 1).coerceIn(28, 55)
                            }
                            b % 3 == 1 -> (bassMidi + thirdOffset).coerceIn(28, 56)
                            else -> (bassMidi + fifthOffset).coerceIn(28, 58)
                        }
                        notes.add(
                            BakedMidiNote(
                                pitch = pitch,
                                startBeat = cursor + b.toDouble(),
                                durationBeats = 0.88,
                                velocity = (if (b == 0) 108 else 92) + random.nextInt(-6, 7)
                            )
                        )
                    }
                }

                BassLineStyle.HOUSE_BOUNCE -> {
                    // Classic syncopated deep-house / UKG bounce pattern per 2-beat cell
                    val pattern = listOf(
                        Triple(0.0, 0.35, 0 to 114),
                        Triple(0.75, 0.35, 12 to 98),
                        Triple(1.5, 0.35, 7 to 104)
                    )
                    var local = 0.0
                    while (local < len - 0.1) {
                        for ((off, dur, semiVel) in pattern) {
                            val st = local + off
                            if (st >= len - 0.05) break
                            val actualDur = dur.coerceAtMost(len - st - 0.02).coerceAtLeast(0.12)
                            notes.add(
                                BakedMidiNote(
                                    pitch = (bassMidi + semiVel.first).coerceIn(28, 60),
                                    startBeat = cursor + st,
                                    durationBeats = actualDur,
                                    velocity = semiVel.second
                                )
                            )
                        }
                        local += 2.0
                    }
                }
            }
            cursor += len
        }
        return notes
    }

    fun resolveStepPitches(
        sortedVoiced: List<Int>,
        selector: ArpNoteSelector,
        octaveOffset: Int,
        random: Random
    ): List<Int> {
        if (sortedVoiced.isEmpty()) return emptyList()
        val octShift = octaveOffset.coerceIn(-1, 1) * 12
        return when (selector) {
            ArpNoteSelector.ALL -> sortedVoiced.map { (it + octShift).coerceIn(24, 104) }
            ArpNoteSelector.RND -> {
                val chosen = sortedVoiced[random.nextInt(sortedVoiced.size)]
                listOf((chosen + octShift).coerceIn(24, 104))
            }
            else -> {
                val idx = selector.index.coerceIn(0, sortedVoiced.lastIndex)
                listOf((sortedVoiced[idx] + octShift).coerceIn(24, 104))
            }
        }
    }
}

/**
 * Pre-compiled flat primitive snapshot of [AuraChordsTrackConfig] built off the audio thread
 * so [AuraChordsMidiProcessor] performs strictly ZERO heap allocations in RT audio callbacks.
 */
class CompiledAuraChordsConfig(
    val configHash: Int,
    val enabled: Boolean,
    val chordTriggerEnabled: Boolean,
    val arpEnabled: Boolean,
    val latchEnabled: Boolean,
    val rootPitchClass: Int,
    val padCount: Int,
    val padNotes: IntArray,      // 12 * 8 flat matrix
    val padNoteCounts: IntArray, // 12 entries
    val arpLength: Int,
    val arpStepBeats: Double,
    val arpSwing: Double,
    val arpGate: Double,
    val stepEnabled: BooleanArray,   // 16
    val stepSelector: IntArray,      // 16 (0..4 = N1..N5, -1 = ALL, -2 = RND)
    val stepOctave: IntArray,        // 16 (-1..+1)
    val stepTie: BooleanArray,       // 16
    val stepVelocity: FloatArray     // 16 (0..1)
) {
    companion object {
        const val MAX_PADS = 12
        const val MAX_NOTES_PER_PAD = 8

        val DISABLED = CompiledAuraChordsConfig(
            configHash = 0,
            enabled = false,
            chordTriggerEnabled = false,
            arpEnabled = false,
            latchEnabled = false,
            rootPitchClass = 0,
            padCount = 0,
            padNotes = IntArray(MAX_PADS * MAX_NOTES_PER_PAD),
            padNoteCounts = IntArray(MAX_PADS),
            arpLength = 8,
            arpStepBeats = 0.25,
            arpSwing = 0.0,
            arpGate = 0.72,
            stepEnabled = BooleanArray(16),
            stepSelector = IntArray(16),
            stepOctave = IntArray(16),
            stepTie = BooleanArray(16),
            stepVelocity = FloatArray(16) { 0.8f }
        )

        fun compile(configJson: String?): CompiledAuraChordsConfig {
            if (configJson.isNullOrBlank()) return DISABLED
            val cfg = AuraChordsTrackConfig.fromJson(configJson)
            if (!cfg.enabled || (!cfg.chordTriggerEnabled && !cfg.arpEnabled)) return DISABLED

            val pads = cfg.resolvedPads().take(MAX_PADS)
            val padNotes = IntArray(MAX_PADS * MAX_NOTES_PER_PAD)
            val padCounts = IntArray(MAX_PADS)
            var prevVoicing: List<Int>? = null

            pads.forEachIndexed { idx, pad ->
                val voiced = VoiceLeadingEngine.voiceChord(
                    chord = pad,
                    previousVoicing = prevVoicing,
                    voiceLeadingMode = cfg.voiceLeading,
                    voicingStyle = cfg.voicing,
                    baseOctave = 4
                ).take(MAX_NOTES_PER_PAD)
                prevVoicing = voiced
                padCounts[idx] = voiced.size
                val base = idx * MAX_NOTES_PER_PAD
                for (n in voiced.indices) {
                    padNotes[base + n] = voiced[n]
                }
            }

            val stEn = BooleanArray(16)
            val stSel = IntArray(16)
            val stOct = IntArray(16)
            val stTie = BooleanArray(16)
            val stVel = FloatArray(16)
            for (i in 0 until 16) {
                val st = cfg.arpSteps.getOrNull(i) ?: ArpStepSpec()
                stEn[i] = st.enabled
                stSel[i] = st.noteSelector.index
                stOct[i] = st.octaveOffset.coerceIn(-1, 1)
                stTie[i] = st.tie
                stVel[i] = (st.velocity.coerceIn(1, 127) / 127f)
            }

            return CompiledAuraChordsConfig(
                configHash = configJson.hashCode(),
                enabled = cfg.enabled,
                chordTriggerEnabled = cfg.chordTriggerEnabled,
                arpEnabled = cfg.arpEnabled,
                latchEnabled = cfg.latchEnabled,
                rootPitchClass = cfg.transposeRoot.coerceIn(0, 11),
                padCount = pads.size,
                padNotes = padNotes,
                padNoteCounts = padCounts,
                arpLength = cfg.arpLength.coerceIn(4, 16),
                arpStepBeats = cfg.arpRate.stepBeats.coerceAtLeast(1.0 / 12.0),
                arpSwing = cfg.arpSwing.coerceIn(0f, 0.60f).toDouble(),
                arpGate = cfg.arpGate.coerceIn(0.15f, 1.0f).toDouble(),
                stepEnabled = stEn,
                stepSelector = stSel,
                stepOctave = stOct,
                stepTie = stTie,
                stepVelocity = stVel
            )
        }
    }
}

/**
 * Strictly ZERO-ALLOCATION RT-safe MIDI FX processor for `AudioEngine`, `WavExporter`,
 * and `ProjectExportEngine`. Pre-allocates all buffers up to 16 simultaneous notes.
 */
class AuraChordsMidiProcessor {
    companion object {
        private const val MAX_NOTES = 16
        private const val MAX_DIRECT_TRIGGERS = 64
    }

    private var activeConfig: CompiledAuraChordsConfig = CompiledAuraChordsConfig.DISABLED

    // Held physical/sequencer input notes
    private val heldInputPitches = IntArray(MAX_NOTES)
    private val heldInputVels = FloatArray(MAX_NOTES)
    private var heldInputCount = 0

    // Expanded active chord notes (sorted low -> high)
    private val chordPitches = IntArray(MAX_NOTES)
    private var chordCount = 0
    private var chordVelocity = 0.8f

    // Currently sounding notes triggered by this processor (for clean NoteOff & Gate/Tie!)
    private val soundingPitches = IntArray(MAX_NOTES)
    private val soundingOffBeat = DoubleArray(MAX_NOTES)
    private val soundingActive = BooleanArray(MAX_NOTES)

    // For non-arp chord trigger: map input pitch -> expanded notes (up to 64 active mapped voices)
    private val directTriggerOwners = IntArray(MAX_DIRECT_TRIGGERS)
    private val directTriggerNotes = IntArray(MAX_DIRECT_TRIGGERS)
    private var directTriggerCount = 0

    // Arp transport tracking
    private var lastProcessedStepIndex = Long.MIN_VALUE
    private var rngState = 0x12345678

    fun updateConfig(cfg: CompiledAuraChordsConfig, inst: AuraInstrumentInstance?) {
        if (cfg.configHash != activeConfig.configHash) {
            if (activeConfig.enabled && !cfg.enabled && inst != null) {
                releaseAllSounding(inst)
                heldInputCount = 0
                chordCount = 0
            }
            activeConfig = cfg
        }
    }

    fun reset(inst: AuraInstrumentInstance? = null) {
        if (inst != null) {
            releaseAllSounding(inst)
        } else {
            for (i in 0 until MAX_NOTES) soundingActive[i] = false
        }
        heldInputCount = 0
        chordCount = 0
        directTriggerCount = 0
        lastProcessedStepIndex = Long.MIN_VALUE
    }

    /**
     * Handles an incoming NoteOn from either the clip sequencer or live keyboard.
     * Strictly zero allocations!
     */
    fun onNoteOn(pitch: Int, velocity: Float, inst: AuraInstrumentInstance) {
        val cfg = activeConfig
        if (!cfg.enabled || (!cfg.chordTriggerEnabled && !cfg.arpEnabled)) {
            inst.noteOn(pitch, velocity)
            return
        }

        // Track held input note
        var found = false
        for (i in 0 until heldInputCount) {
            if (heldInputPitches[i] == pitch) {
                heldInputVels[i] = velocity
                found = true
                break
            }
        }
        if (!found && heldInputCount < MAX_NOTES) {
            heldInputPitches[heldInputCount] = pitch
            heldInputVels[heldInputCount] = velocity
            heldInputCount++
        }

        if (cfg.arpEnabled) {
            rebuildActiveChordBuffer(cfg, pitch, velocity)
            // Arp triggers notes on beat grid inside processBlock()
        } else if (cfg.chordTriggerEnabled) {
            // Single-Key Chord Trigger without Arp: trigger mapped chord immediately
            triggerMappedChordDirect(cfg, pitch, velocity, inst)
        } else {
            inst.noteOn(pitch, velocity)
        }
    }

    /**
     * Handles an incoming NoteOff from either the clip sequencer or live keyboard.
     * Strictly zero allocations!
     */
    fun onNoteOff(pitch: Int, inst: AuraInstrumentInstance) {
        val cfg = activeConfig
        if (!cfg.enabled || (!cfg.chordTriggerEnabled && !cfg.arpEnabled)) {
            inst.noteOff(pitch)
            return
        }

        // Remove from held input notes
        for (i in 0 until heldInputCount) {
            if (heldInputPitches[i] == pitch) {
                for (j in i until heldInputCount - 1) {
                    heldInputPitches[j] = heldInputPitches[j + 1]
                    heldInputVels[j] = heldInputVels[j + 1]
                }
                heldInputCount--
                break
            }
        }

        if (cfg.arpEnabled) {
            if (heldInputCount == 0 && !cfg.latchEnabled) {
                chordCount = 0
                releaseAllSounding(inst)
                lastProcessedStepIndex = Long.MIN_VALUE
            } else if (heldInputCount > 0) {
                rebuildActiveChordBuffer(cfg, heldInputPitches[heldInputCount - 1], heldInputVels[heldInputCount - 1])
            }
        } else if (cfg.chordTriggerEnabled) {
            // Release all chord pitches owned by this input pitch
            var write = 0
            for (i in 0 until directTriggerCount) {
                if (directTriggerOwners[i] == pitch) {
                    inst.noteOff(directTriggerNotes[i])
                } else {
                    directTriggerOwners[write] = directTriggerOwners[i]
                    directTriggerNotes[write] = directTriggerNotes[i]
                    write++
                }
            }
            directTriggerCount = write
        } else {
            inst.noteOff(pitch)
        }
    }

    /**
     * Advances the RT arpeggiator clock for the block `[blockStartBeat, blockEndBeat)`.
     * Strictly zero allocations!
     */
    fun processBlock(blockStartBeat: Double, blockEndBeat: Double, inst: AuraInstrumentInstance) {
        val cfg = activeConfig
        if (!cfg.enabled || !cfg.arpEnabled) return

        // 1. Release any sounding notes whose gate expired inside this block
        for (i in 0 until MAX_NOTES) {
            if (soundingActive[i] && blockEndBeat >= soundingOffBeat[i]) {
                inst.noteOff(soundingPitches[i])
                soundingActive[i] = false
            }
        }

        if (chordCount <= 0 || blockEndBeat <= blockStartBeat) return

        val stepBeats = cfg.arpStepBeats
        val patLen = cfg.arpLength
        val swing = cfg.arpSwing
        val gate = cfg.arpGate

        // Check step index covering this block
        val firstIdx = floor(blockStartBeat / stepBeats).toLong()
        val lastIdx = floor(blockEndBeat / stepBeats).toLong()

        var sIdx = firstIdx
        while (sIdx <= lastIdx) {
            val swingOff = if ((sIdx and 1L) != 0L) stepBeats * swing * 0.48 else 0.0
            val triggerBeat = sIdx * stepBeats + swingOff
            if (triggerBeat >= blockStartBeat && triggerBeat < blockEndBeat && sIdx != lastProcessedStepIndex) {
                lastProcessedStepIndex = sIdx
                val patPos = (((sIdx % patLen) + patLen) % patLen).toInt()
                val enabled = cfg.stepEnabled[patPos]
                if (enabled) {
                    val isTie = cfg.stepTie[patPos]
                    val gateEndBeat = triggerBeat + stepBeats * gate
                    if (isTie && hasAnySounding()) {
                        // Extend all currently sounding notes cleanly across the tied step!
                        for (i in 0 until MAX_NOTES) {
                            if (soundingActive[i]) {
                                soundingOffBeat[i] = gateEndBeat
                            }
                        }
                    } else {
                        // Release previous step's notes cleanly before triggering new step
                        releaseAllSounding(inst)
                        val sel = cfg.stepSelector[patPos]
                        val octShift = cfg.stepOctave[patPos] * 12
                        val vel = (cfg.stepVelocity[patPos] * chordVelocity).coerceIn(0.08f, 1.0f)

                        if (sel == -1) { // ALL
                            for (c in 0 until chordCount) {
                                val p = (chordPitches[c] + octShift).coerceIn(24, 104)
                                startSounding(p, vel, gateEndBeat, inst)
                            }
                        } else if (sel == -2) { // RND
                            val rIdx = nextRandomIndex(chordCount)
                            val p = (chordPitches[rIdx] + octShift).coerceIn(24, 104)
                            startSounding(p, vel, gateEndBeat, inst)
                        } else {
                            val cIdx = if (sel < chordCount) sel else chordCount - 1
                            val p = (chordPitches[cIdx] + octShift).coerceIn(24, 104)
                            startSounding(p, vel, gateEndBeat, inst)
                        }
                    }
                }
            }
            sIdx++
        }
    }

    private fun triggerMappedChordDirect(
        cfg: CompiledAuraChordsConfig,
        inputPitch: Int,
        velocity: Float,
        inst: AuraInstrumentInstance
    ) {
        if (cfg.padCount <= 0) {
            inst.noteOn(inputPitch, velocity)
            return
        }
        val padIdx = (((inputPitch - cfg.rootPitchClass) % cfg.padCount) + cfg.padCount) % cfg.padCount
        val count = cfg.padNoteCounts[padIdx]
        val base = padIdx * CompiledAuraChordsConfig.MAX_NOTES_PER_PAD
        val octaveShift = ((inputPitch / 12) - 5).coerceIn(-2, 2) * 12
        for (i in 0 until count) {
            val outPitch = (cfg.padNotes[base + i] + octaveShift).coerceIn(24, 104)
            var alreadyOwned = false
            for (k in 0 until directTriggerCount) {
                if (directTriggerOwners[k] == inputPitch && directTriggerNotes[k] == outPitch) {
                    alreadyOwned = true
                    break
                }
            }
            if (!alreadyOwned && directTriggerCount < MAX_DIRECT_TRIGGERS) {
                inst.noteOn(outPitch, velocity)
                directTriggerOwners[directTriggerCount] = inputPitch
                directTriggerNotes[directTriggerCount] = outPitch
                directTriggerCount++
            }
        }
    }

    private fun rebuildActiveChordBuffer(cfg: CompiledAuraChordsConfig, latestPitch: Int, latestVel: Float) {
        chordVelocity = latestVel.coerceIn(0.1f, 1f)
        if (cfg.chordTriggerEnabled && cfg.padCount > 0) {
            val padIdx = (((latestPitch - cfg.rootPitchClass) % cfg.padCount) + cfg.padCount) % cfg.padCount
            val count = cfg.padNoteCounts[padIdx].coerceAtMost(MAX_NOTES)
            val base = padIdx * CompiledAuraChordsConfig.MAX_NOTES_PER_PAD
            val octaveShift = ((latestPitch / 12) - 5).coerceIn(-2, 2) * 12
            chordCount = count
            for (i in 0 until count) {
                chordPitches[i] = (cfg.padNotes[base + i] + octaveShift).coerceIn(24, 104)
            }
        } else {
            // Use the actual held input pitches (sorted ascending via zero-alloc insertion sort)
            chordCount = heldInputCount.coerceAtMost(MAX_NOTES)
            for (i in 0 until chordCount) {
                chordPitches[i] = heldInputPitches[i]
            }
            for (i in 1 until chordCount) {
                val key = chordPitches[i]
                var j = i - 1
                while (j >= 0 && chordPitches[j] > key) {
                    chordPitches[j + 1] = chordPitches[j]
                    j--
                }
                chordPitches[j + 1] = key
            }
        }
    }

    private fun startSounding(pitch: Int, velocity: Float, offBeat: Double, inst: AuraInstrumentInstance) {
        inst.noteOn(pitch, velocity)
        for (i in 0 until MAX_NOTES) {
            if (!soundingActive[i]) {
                soundingActive[i] = true
                soundingPitches[i] = pitch
                soundingOffBeat[i] = offBeat
                return
            }
        }
    }

    private fun hasAnySounding(): Boolean {
        for (i in 0 until MAX_NOTES) if (soundingActive[i]) return true
        return false
    }

    private fun releaseAllSounding(inst: AuraInstrumentInstance) {
        for (i in 0 until MAX_NOTES) {
            if (soundingActive[i]) {
                inst.noteOff(soundingPitches[i])
                soundingActive[i] = false
            }
        }
        for (i in 0 until directTriggerCount) {
            inst.noteOff(directTriggerNotes[i])
        }
        directTriggerCount = 0
    }

    private fun nextRandomIndex(bound: Int): Int {
        if (bound <= 1) return 0
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = if (x == 0) 0x27D4EB2D else x
        return ((x and 0x7FFFFFFF) % bound)
    }
}
