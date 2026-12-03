package com.example.audio

import com.example.data.ChordItemEntity
import com.example.data.MidiNoteEntity
import com.example.data.PitchSourceMode
import com.example.data.StepAutomationMode
import com.example.data.StepConditionMode
import com.example.data.StepDisplayValuesMode
import com.example.data.StepEditMode
import com.example.data.StepPlaybackDirection
import com.example.data.StepRateOption
import com.example.data.StepSortType
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Full Logic Pro for iPad Step Sequencer data model & compiler
 * (Logic Pro Guide pp. 283-317):
 * - All 7 Playback Modes: Forward, Reverse, Ping-Pong, Pendulum, Wander, Shuffle, Random
 * - Step Conditions (Always, Recurrence m of n, First Loop, Last Loop)
 * - Note Repeat Velocity Ramp, Velocity Curve, and Distribution
 * - Legato, Swing Division (8th/16th), Pattern/Row/Step Inspector settings
 * - Transpose, Rotate Pattern/Row/Subrow, Increment/Decrement, Sort Rows, Delete Unused Rows
 * - Step Sequencer Automation Row compiler (Step/Latch vs Slide)
 */
data class StepCellData(
    val on: Boolean = false,
    val velocity: Int = 100,        // 1..127 (or automation value 0..127)
    val gate: Float = 0.80f,        // 0.05..1.0
    val noteOffset: Int = 0,        // semitones or scale degrees -12..+12
    val octaveOffset: Int = 0,      // -2..+2
    val tie: Boolean = false,
    val noteRepeat: Int = 1,        // 1..16
    val chance: Int = 100,          // 0..100%
    val startOffset: Float = 0f,    // -0.5..+0.5 of step
    val stepRateOverride: String = "", // "" = inherit row/pattern
    val skip: Boolean = false,
    // Guide pp. 314-317 Step Inspector fields
    val conditionMode: String = StepConditionMode.ALWAYS.name,
    val recurrencePass: Int = 1,    // m in "m of n"
    val recurrenceCycles: Int = 2,  // n in "m of n" (2..8)
    val midiChannel: Int = 0,       // 0 = inherit, 1..16
    val articulationId: Int = 0,    // 0..255
    val repeatVelocityRamp: Float = 0f,  // -1f..+1f
    val repeatVelocityCurve: Float = 0f, // -1f..+1f
    val repeatDistribution: Float = 0f   // -1f..+1f (rallentando / accelerando)
) {
    val conditionEnum: StepConditionMode get() = StepConditionMode.fromName(conditionMode)

    fun toJson(): JSONObject = JSONObject().apply {
        put("on", on)
        put("v", velocity)
        put("g", gate.toDouble())
        put("n", noteOffset)
        put("o", octaveOffset)
        put("t", tie)
        put("r", noteRepeat)
        put("c", chance)
        put("s", startOffset.toDouble())
        if (stepRateOverride.isNotEmpty()) put("sr", stepRateOverride)
        if (skip) put("sk", true)
        if (conditionMode != StepConditionMode.ALWAYS.name) {
            put("cm", conditionMode)
            put("rp", recurrencePass)
            put("rc", recurrenceCycles)
        }
        if (midiChannel > 0) put("mc", midiChannel)
        if (articulationId > 0) put("art", articulationId)
        if (abs(repeatVelocityRamp) > 0.001f) put("rvr", repeatVelocityRamp.toDouble())
        if (abs(repeatVelocityCurve) > 0.001f) put("rvc", repeatVelocityCurve.toDouble())
        if (abs(repeatDistribution) > 0.001f) put("rdist", repeatDistribution.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject): StepCellData = StepCellData(
            on = o.optBoolean("on", false),
            velocity = o.optInt("v", 100).coerceIn(1, 127),
            gate = o.optDouble("g", 0.80).toFloat().coerceIn(0.05f, 1.0f),
            noteOffset = o.optInt("n", 0).coerceIn(-24, 24),
            octaveOffset = o.optInt("o", 0).coerceIn(-3, 3),
            tie = o.optBoolean("t", false),
            noteRepeat = o.optInt("r", 1).coerceIn(1, 16),
            chance = o.optInt("c", 100).coerceIn(0, 100),
            startOffset = o.optDouble("s", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
            stepRateOverride = o.optString("sr", ""),
            skip = o.optBoolean("sk", false),
            conditionMode = o.optString("cm", StepConditionMode.ALWAYS.name),
            recurrencePass = o.optInt("rp", 1).coerceIn(1, 8),
            recurrenceCycles = o.optInt("rc", 2).coerceIn(2, 8),
            midiChannel = o.optInt("mc", 0).coerceIn(0, 16),
            articulationId = o.optInt("art", 0).coerceIn(0, 255),
            repeatVelocityRamp = o.optDouble("rvr", 0.0).toFloat().coerceIn(-1f, 1f),
            repeatVelocityCurve = o.optDouble("rvc", 0.0).toFloat().coerceIn(-1f, 1f),
            repeatDistribution = o.optDouble("rdist", 0.0).toFloat().coerceIn(-1f, 1f)
        )
    }
}

data class StepRowConfig(
    val id: String,
    val name: String,
    val isAutomation: Boolean = false,
    val automationParam: String = "",
    val basePitch: Int = 60,
    val isChordDegreeRow: Boolean = false,
    val chordDegreeIndex: Int = 0,
    val colorIndex: Int = 0,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    val stepRateOverride: String = "",
    val playbackDirection: String = StepPlaybackDirection.FORWARD.name,
    val loopStart: Int = 0,
    val loopEnd: Int = 15,
    val swingOffset: Int = 0,
    val subrows: List<String> = emptyList(),
    val steps: List<StepCellData> = List(16) { StepCellData() },
    // Guide pp. 312-314 Row Inspector fields
    val midiChannel: Int = 0, // 0 = inherit pattern
    val automationModeOverride: String = "" // "" = inherit, "STEP" / "SLIDE"
) {
    val directionEnum: StepPlaybackDirection get() = StepPlaybackDirection.fromName(playbackDirection)

    fun resizedTo(newLen: Int): StepRowConfig {
        val target = newLen.coerceIn(4, 64)
        val resized = if (steps.size >= target) {
            steps.take(target)
        } else {
            steps + List(target - steps.size) { i -> steps.getOrElse(i % steps.size.coerceAtLeast(1)) { StepCellData() } }
        }
        return copy(
            steps = resized,
            loopStart = loopStart.coerceIn(0, target - 1),
            loopEnd = loopEnd.coerceIn(loopStart.coerceIn(0, target - 1), target - 1)
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("auto", isAutomation)
        put("ap", automationParam)
        put("pitch", basePitch)
        put("cd", isChordDegreeRow)
        put("cdi", chordDegreeIndex)
        put("col", colorIndex)
        put("m", isMuted)
        put("s", isSolo)
        put("sr", stepRateOverride)
        put("dir", playbackDirection)
        put("ls", loopStart)
        put("le", loopEnd)
        put("sw", swingOffset)
        if (midiChannel > 0) put("mc", midiChannel)
        if (automationModeOverride.isNotEmpty()) put("amo", automationModeOverride)
        put("sub", JSONArray(subrows))
        put("steps", JSONArray().apply { steps.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): StepRowConfig {
            val subArr = o.optJSONArray("sub")
            val subs = if (subArr != null) List(subArr.length()) { subArr.optString(it) } else emptyList()
            val stArr = o.optJSONArray("steps")
            val stList = if (stArr != null && stArr.length() > 0) {
                List(stArr.length()) { i -> StepCellData.fromJson(stArr.optJSONObject(i) ?: JSONObject()) }
            } else {
                List(16) { StepCellData() }
            }
            return StepRowConfig(
                id = o.optString("id", "row_${System.nanoTime()}"),
                name = o.optString("name", "Row"),
                isAutomation = o.optBoolean("auto", false),
                automationParam = o.optString("ap", ""),
                basePitch = o.optInt("pitch", 60).coerceIn(0, 127),
                isChordDegreeRow = o.optBoolean("cd", false),
                chordDegreeIndex = o.optInt("cdi", 0),
                colorIndex = o.optInt("col", 0),
                isMuted = o.optBoolean("m", false),
                isSolo = o.optBoolean("s", false),
                stepRateOverride = o.optString("sr", ""),
                playbackDirection = o.optString("dir", StepPlaybackDirection.FORWARD.name),
                loopStart = o.optInt("ls", 0).coerceIn(0, stList.lastIndex),
                loopEnd = o.optInt("le", stList.lastIndex).coerceIn(0, stList.lastIndex),
                swingOffset = o.optInt("sw", 0),
                subrows = subs,
                steps = stList,
                midiChannel = o.optInt("mc", 0).coerceIn(0, 16),
                automationModeOverride = o.optString("amo", "")
            )
        }
    }
}

data class StepPatternConfig(
    val patternLengthSteps: Int = 16,
    val lengthBasis: Int = 4,
    val stepRate: String = StepRateOption.R_1_16.name,
    val swing: Int = 50,
    val monoMode: Boolean = false,
    val pitchSource: String = PitchSourceMode.OFF.name,
    val keyRoot: Int = 9,
    val scaleName: String = "Natural Minor (Aeolian)",
    val automationMode: String = StepAutomationMode.STEP.name,
    val activeEditMode: String = StepEditMode.STEP_ON_OFF.name,
    val activePage: Int = 0,
    val rows: List<StepRowConfig> = defaultDrumRows(),
    // Guide pp. 305-313 Pattern Inspector & View settings
    val playbackMode: String = StepPlaybackDirection.FORWARD.name,
    val legato: Boolean = false,
    val swingDivision: String = "1/16", // "1/16" or "1/8"
    val noTranspose: Boolean = false,
    val midiChannel: Int = 1,
    val patternLoopStart: Int = 0,
    val patternLoopEnd: Int = 15,
    val stepColorByRegion: Boolean = false,
    val displayValuesMode: String = StepDisplayValuesMode.ONLY_WHEN_EDITING.name,
    val notePreview: Boolean = true
) {
    val stepRateEnum: StepRateOption get() = StepRateOption.fromName(stepRate)
    val pitchSourceEnum: PitchSourceMode get() = PitchSourceMode.fromName(pitchSource)
    val automationModeEnum: StepAutomationMode get() = StepAutomationMode.fromName(automationMode)
    val editModeEnum: StepEditMode get() = StepEditMode.fromName(activeEditMode)
    val playbackModeEnum: StepPlaybackDirection get() = StepPlaybackDirection.fromName(playbackMode)
    val displayValuesEnum: StepDisplayValuesMode get() = StepDisplayValuesMode.fromName(displayValuesMode)
    val stepsPerPage: Int get() = when (lengthBasis) { 3 -> 12; 5 -> 15; 7 -> 14; else -> 16 }
    val pageCount: Int get() = ceil(patternLengthSteps.toDouble() / stepsPerPage).toInt().coerceIn(1, 4)

    fun toJson(): String = JSONObject().apply {
        put("len", patternLengthSteps)
        put("basis", lengthBasis)
        put("sr", stepRate)
        put("sw", swing)
        put("mono", monoMode)
        put("ps", pitchSource)
        put("kr", keyRoot)
        put("sc", scaleName)
        put("am", automationMode)
        put("em", activeEditMode)
        put("pg", activePage)
        put("pm", playbackMode)
        put("leg", legato)
        put("swd", swingDivision)
        put("nt", noTranspose)
        put("mc", midiChannel)
        put("pls", patternLoopStart)
        put("ple", patternLoopEnd)
        put("scbr", stepColorByRegion)
        put("dvm", displayValuesMode)
        put("np", notePreview)
        put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } })
    }.toString()

    companion object {
        fun fromJson(json: String?, isDrum: Boolean = false, keyRoot: Int = 9): StepPatternConfig {
            if (json.isNullOrBlank()) {
                return if (isDrum) defaultDrumPattern() else defaultMelodicPattern(keyRoot)
            }
            return try {
                val o = JSONObject(json)
                val rArr = o.optJSONArray("rows")
                val rows = if (rArr != null && rArr.length() > 0) {
                    List(rArr.length()) { StepRowConfig.fromJson(rArr.optJSONObject(it) ?: JSONObject()) }
                } else {
                    if (isDrum) defaultDrumRows() else defaultMelodicRows(keyRoot)
                }
                val len = o.optInt("len", 16).coerceIn(4, 64)
                StepPatternConfig(
                    patternLengthSteps = len,
                    lengthBasis = o.optInt("basis", 4),
                    stepRate = o.optString("sr", StepRateOption.R_1_16.name),
                    swing = o.optInt("sw", 50).coerceIn(50, 75),
                    monoMode = o.optBoolean("mono", false),
                    pitchSource = o.optString("ps", PitchSourceMode.OFF.name),
                    keyRoot = o.optInt("kr", keyRoot).coerceIn(0, 11),
                    scaleName = o.optString("sc", "Natural Minor (Aeolian)"),
                    automationMode = o.optString("am", StepAutomationMode.STEP.name),
                    activeEditMode = o.optString("em", StepEditMode.STEP_ON_OFF.name),
                    activePage = o.optInt("pg", 0).coerceIn(0, 3),
                    rows = rows,
                    playbackMode = o.optString("pm", StepPlaybackDirection.FORWARD.name),
                    legato = o.optBoolean("leg", false),
                    swingDivision = o.optString("swd", "1/16"),
                    noTranspose = o.optBoolean("nt", false),
                    midiChannel = o.optInt("mc", 1).coerceIn(1, 16),
                    patternLoopStart = o.optInt("pls", 0).coerceIn(0, len - 1),
                    patternLoopEnd = o.optInt("ple", len - 1).coerceIn(0, len - 1),
                    stepColorByRegion = o.optBoolean("scbr", false),
                    displayValuesMode = o.optString("dvm", StepDisplayValuesMode.ONLY_WHEN_EDITING.name),
                    notePreview = o.optBoolean("np", true)
                )
            } catch (_: Exception) {
                if (isDrum) defaultDrumPattern() else defaultMelodicPattern(keyRoot)
            }
        }

        fun defaultDrumRows(): List<StepRowConfig> = listOf(
            StepRowConfig(
                id = "kick", name = "Kick", basePitch = 36, colorIndex = 0,
                steps = List(16) { i -> StepCellData(on = i in listOf(0, 4, 8, 12), velocity = if (i % 8 == 0) 118 else 110) }
            ),
            StepRowConfig(
                id = "snare", name = "Snare", basePitch = 38, colorIndex = 1,
                steps = List(16) { i -> StepCellData(on = i in listOf(4, 12), velocity = 112) }
            ),
            StepRowConfig(
                id = "clap", name = "Clap", basePitch = 39, colorIndex = 2,
                steps = List(16) { i -> StepCellData(on = i == 12, velocity = 98) }
            ),
            StepRowConfig(
                id = "hihat", name = "Hi-Hat Closed", basePitch = 42, colorIndex = 3,
                steps = List(16) { i -> StepCellData(on = i % 2 == 0, velocity = if (i % 4 == 0) 94 else 76) }
            ),
            StepRowConfig(
                id = "openhat", name = "Hi-Hat Open", basePitch = 46, colorIndex = 4,
                steps = List(16) { i -> StepCellData(on = i == 14, velocity = 92) }
            )
        )

        fun defaultMelodicRows(keyRoot: Int = 9): List<StepRowConfig> {
            val scale = listOf(0, 2, 3, 5, 7, 10, 12)
            val names = listOf("I", "II", "III", "IV", "V", "VII", "VIII")
            return scale.reversed().mapIndexed { idx, semi ->
                val pitch = 48 + keyRoot + semi
                val degIdx = scale.size - 1 - idx
                StepRowConfig(
                    id = "mel_$degIdx",
                    name = "${ChordAnalyzer.midiPitchToName(pitch)} (${names[degIdx]})",
                    basePitch = pitch,
                    colorIndex = degIdx % 6,
                    steps = List(16) { s ->
                        val on = (degIdx == 0 && s in listOf(0, 8)) ||
                            (degIdx == 2 && s in listOf(3, 11)) ||
                            (degIdx == 4 && s in listOf(6, 14))
                        StepCellData(on = on, velocity = 98, gate = 0.8f)
                    }
                )
            }
        }

        fun defaultDrumPattern(): StepPatternConfig = StepPatternConfig(rows = defaultDrumRows())

        fun defaultMelodicPattern(keyRoot: Int = 9): StepPatternConfig = StepPatternConfig(
            monoMode = false,
            pitchSource = PitchSourceMode.KEY_SIGNATURE.name,
            keyRoot = keyRoot,
            rows = defaultMelodicRows(keyRoot)
        )
    }
}

object StepSequencerEngine {

    /**
     * Build play-order indices for all 7 Logic Pro Playback Modes (Guide p. 305).
     */
    private fun buildPlayOrder(
        activeIndices: List<Int>,
        mode: StepPlaybackDirection,
        rng: Random
    ): List<Int> {
        if (activeIndices.size <= 1) return activeIndices
        return when (mode) {
            StepPlaybackDirection.FORWARD -> activeIndices
            StepPlaybackDirection.REVERSE -> activeIndices.reversed()
            // Ping-Pong: 1,2,3,4,3,2 (doesn't repeat endpoints)
            StepPlaybackDirection.PING_PONG -> activeIndices + activeIndices.drop(1).dropLast(1).reversed()
            // Pendulum: 1,2,3,4,4,3,2,1 (repeats both endpoints)
            StepPlaybackDirection.PENDULUM -> activeIndices + activeIndices.reversed()
            // Wander: Brownian random walk (+1, 0, -1 step)
            StepPlaybackDirection.WANDER -> buildList {
                var cur = 0
                repeat(activeIndices.size * 2) {
                    add(activeIndices[cur])
                    val step = rng.nextInt(-1, 2)
                    cur = (cur + step).coerceIn(0, activeIndices.lastIndex)
                }
            }
            // Shuffle: every step plays once per cycle in random order
            StepPlaybackDirection.SHUFFLE -> activeIndices.shuffled(rng)
            // Random: completely random step selection
            StepPlaybackDirection.RANDOM -> List(activeIndices.size * 2) { activeIndices[rng.nextInt(activeIndices.size)] }
        }
    }

    /**
     * Compile a StepPatternConfig into playable MIDI notes for a clip or Live Loops cell.
     */
    fun compilePatternToNotes(
        pattern: StepPatternConfig,
        clipId: Long,
        clipStartBeat: Double,
        clipLengthBeats: Double,
        chords: List<ChordItemEntity>,
        projectKeyRoot: Int,
        projectKeyIsMinor: Boolean
    ): List<MidiNoteEntity> {
        val out = mutableListOf<MidiNoteEntity>()
        val hasSolo = pattern.rows.any { !it.isAutomation && it.isSolo }
        val rng = Random(clipId.toInt() * 31 + pattern.patternLengthSteps)

        for (row in pattern.rows) {
            if (row.isAutomation) continue
            if (row.isMuted || (hasSolo && !row.isSolo)) continue

            val rowStepRate = if (row.stepRateOverride.isNotEmpty()) {
                StepRateOption.fromName(row.stepRateOverride)
            } else {
                pattern.stepRateEnum
            }
            val baseStepBeats = rowStepRate.beatsPerStep
            val swingPct = ((pattern.swing + row.swingOffset).coerceIn(50, 75) - 50) / 25.0
            val lStart = row.loopStart.coerceIn(0, row.steps.lastIndex.coerceAtLeast(0))
            val lEnd = row.loopEnd.coerceIn(lStart, row.steps.lastIndex.coerceAtLeast(0))
            val activeIndices = (lStart..lEnd).filter { idx -> !row.steps[idx].skip }
            if (activeIndices.isEmpty()) continue

            val effectiveDir = if (row.directionEnum != StepPlaybackDirection.FORWARD) row.directionEnum else pattern.playbackModeEnum
            val playOrder = buildPlayOrder(activeIndices, effectiveDir, rng)
            val cycleLen = playOrder.size.coerceAtLeast(1)
            val totalLoopsEst = ceil(clipLengthBeats / (cycleLen * baseStepBeats)).toInt().coerceAtLeast(1)

            var beatCursor = 0.0
            var orderPos = 0
            var guard = 0
            while (beatCursor < clipLengthBeats - 1e-4 && guard < 1024) {
                guard++
                val loopNumber = (orderPos / cycleLen) + 1 // 1-based loop counter
                val stepIdx = playOrder[orderPos % cycleLen]
                val cell = row.steps[stepIdx]
                val cellStepBeats = if (cell.stepRateOverride.isNotEmpty()) {
                    StepRateOption.fromName(cell.stepRateOverride).beatsPerStep
                } else {
                    baseStepBeats
                }

                // Evaluate Step Condition (Always / Recurrence m of n / First Loop / Last Loop)
                val conditionPasses = when (cell.conditionEnum) {
                    StepConditionMode.ALWAYS -> true
                    StepConditionMode.FIRST_LOOP -> loopNumber == 1
                    StepConditionMode.LAST_LOOP -> loopNumber >= totalLoopsEst
                    StepConditionMode.RECURRENCE -> {
                        val n = cell.recurrenceCycles.coerceIn(2, 8)
                        val m = cell.recurrencePass.coerceIn(1, n)
                        ((loopNumber - 1) % n) + 1 == m
                    }
                }

                if (cell.on && conditionPasses && (cell.chance >= 100 || rng.nextInt(100) < cell.chance)) {
                    val swingOdd = if (pattern.swingDivision == "1/8") ((orderPos / 2) % 2 == 1) else (orderPos % 2 == 1)
                    val swingShift = if (swingOdd) swingPct * cellStepBeats * 0.34 else 0.0
                    val startOff = cell.startOffset * cellStepBeats
                    val noteStart = (beatCursor + swingShift + startOff).coerceAtLeast(0.0)

                    // Count consecutive ties forward
                    var tieExtra = 0.0
                    var nextPos = orderPos + 1
                    var tieGuard = 0
                    while (cell.tie && tieGuard < 16) {
                        val nextIdx = playOrder[nextPos % cycleLen]
                        val nextCell = row.steps[nextIdx]
                        tieExtra += cellStepBeats
                        if (!nextCell.tie) break
                        nextPos++
                        tieGuard++
                    }

                    val rawPitch = resolveStepPitch(pattern, row, cell, clipStartBeat + noteStart, chords, projectKeyRoot, projectKeyIsMinor)
                    val repeats = cell.noteRepeat.coerceIn(1, 16)
                    val totalDur = (cellStepBeats * cell.gate + tieExtra).coerceAtLeast(0.05)
                    val effMidiCh = when {
                        cell.midiChannel > 0 -> cell.midiChannel
                        row.midiChannel > 0 -> row.midiChannel
                        else -> pattern.midiChannel
                    }

                    // Compute Note Repeat sub-note timings (Distribution) & velocities (Ramp + Curve)
                    for (r in 0 until repeats) {
                        val fracStart = distributeRepeatFraction(r.toFloat() / repeats, cell.repeatDistribution)
                        val fracEnd = distributeRepeatFraction((r + 1).toFloat() / repeats, cell.repeatDistribution)
                        val rStart = noteStart + fracStart * totalDur
                        val subDur = ((fracEnd - fracStart) * totalDur).coerceAtLeast(0.03)
                        if (rStart < clipLengthBeats) {
                            val velFrac = if (repeats > 1) r.toFloat() / (repeats - 1).toFloat() else 0f
                            val shapedVelFrac = AutomationEngine.shapeInterpolationT(velFrac, cell.repeatVelocityCurve, 0f)
                            val velScale = (1f + cell.repeatVelocityRamp * (shapedVelFrac - 0.5f) * 1.4f).coerceIn(0.15f, 1.8f)
                            val finalVel = (cell.velocity * velScale).roundToInt().coerceIn(1, 127)
                            val legatoBonus = if (pattern.legato) (1.0 / 480.0) else 0.0
                            out.add(
                                MidiNoteEntity(
                                    clipId = clipId,
                                    pitch = rawPitch.coerceIn(0, 127),
                                    startBeat = rStart,
                                    durationBeats = (subDur * 0.94 + legatoBonus).coerceIn(0.04, (clipLengthBeats - rStart).coerceAtLeast(0.04)),
                                    velocity = finalVel,
                                    midiChannel = effMidiCh
                                )
                            )
                        }
                    }
                }
                beatCursor += cellStepBeats
                orderPos++
            }
        }

        // Enforce Mono Mode if active
        val sorted = out.sortedWith(compareBy<MidiNoteEntity> { it.startBeat }.thenBy { it.pitch })
        if (!pattern.monoMode || sorted.size <= 1) return sorted

        val mono = ArrayList<MidiNoteEntity>(sorted.size)
        for (i in sorted.indices) {
            val cur = sorted[i]
            val next = sorted.getOrNull(i + 1)
            val dur = if (next != null && next.startBeat > cur.startBeat + 0.005 && cur.startBeat + cur.durationBeats > next.startBeat) {
                (next.startBeat - cur.startBeat - 0.01).coerceAtLeast(0.04)
            } else {
                cur.durationBeats
            }
            mono.add(cur.copy(durationBeats = dur))
        }
        return mono
    }

    private fun distributeRepeatFraction(t: Float, distribution: Float): Float {
        if (abs(distribution) < 0.01f) return t
        val exp = if (distribution > 0f) 1f + distribution * 2.2f else 1f / (1f + (-distribution) * 2.2f)
        return t.coerceIn(0f, 1f).pow(exp)
    }

    /**
     * Compile Step Sequencer Automation Rows into high-priority (priority = 2) CompiledAutomationCurves
     * so Step Sequencer automation modulates the track during real-time playback (Guide pp. 394-395).
     */
    fun compileAutomationRowsToCurves(
        pattern: StepPatternConfig,
        clipStartBeat: Double,
        clipLengthBeats: Double
    ): List<CompiledAutomationCurve> {
        val curves = mutableListOf<CompiledAutomationCurve>()
        for (row in pattern.rows) {
            if (!row.isAutomation || row.isMuted || row.automationParam.isBlank()) continue
            val rowStepRate = if (row.stepRateOverride.isNotEmpty()) StepRateOption.fromName(row.stepRateOverride) else pattern.stepRateEnum
            val stepBeats = rowStepRate.beatsPerStep
            val lStart = row.loopStart.coerceIn(0, row.steps.lastIndex.coerceAtLeast(0))
            val lEnd = row.loopEnd.coerceIn(lStart, row.steps.lastIndex.coerceAtLeast(0))
            val activeIndices = (lStart..lEnd).filter { !row.steps[it].skip }
            if (activeIndices.isEmpty()) continue
            val isStepped = when (row.automationModeOverride) {
                StepAutomationMode.SLIDE.name -> false
                StepAutomationMode.STEP.name -> true
                else -> pattern.automationModeEnum == StepAutomationMode.STEP
            }
            val pts = mutableListOf<AutomationPoint>()
            var cursor = 0.0
            var pos = 0
            var guard = 0
            while (cursor < clipLengthBeats && guard < 512) {
                guard++
                val cell = row.steps[activeIndices[pos % activeIndices.size]]
                if (cell.on) {
                    pts.add(
                        AutomationPoint(
                            id = "sa_${row.id}_$pos",
                            beat = clipStartBeat + cursor,
                            value = (cell.velocity / 127f).coerceIn(0f, 1f),
                            isStepped = isStepped
                        )
                    )
                }
                cursor += stepBeats
                pos++
            }
            if (pts.isNotEmpty()) {
                curves.add(
                    CompiledAutomationCurve(
                        parameterId = row.automationParam,
                        priority = 2, // Highest priority: Step Sequencer > Region > Track
                        startBeat = clipStartBeat,
                        endBeat = clipStartBeat + clipLengthBeats,
                        points = pts
                    )
                )
            }
        }
        return curves
    }

    // ==================== PATTERN & ROW EDITING OPERATIONS (pp. 305-311) ====================

    fun transposePattern(pattern: StepPatternConfig, semitones: Int): StepPatternConfig {
        if (pattern.noTranspose) return pattern
        return pattern.copy(
            rows = pattern.rows.map { r ->
                if (r.isAutomation || r.isChordDegreeRow) r
                else {
                    val np = (r.basePitch + semitones).coerceIn(12, 115)
                    r.copy(basePitch = np, name = ChordAnalyzer.midiPitchToName(np))
                }
            }
        )
    }

    fun rotatePattern(pattern: StepPatternConfig, right: Boolean): StepPatternConfig =
        pattern.copy(rows = pattern.rows.map { rotateRow(it, right) })

    fun rotateRow(row: StepRowConfig, right: Boolean): StepRowConfig {
        if (row.steps.size <= 1) return row
        val rotated = if (right) listOf(row.steps.last()) + row.steps.dropLast(1) else row.steps.drop(1) + row.steps.first()
        return row.copy(steps = rotated)
    }

    fun rotateSubrow(row: StepRowConfig, mode: StepEditMode, right: Boolean): StepRowConfig {
        val n = row.steps.size
        if (n <= 1) return row
        val src = row.steps
        val updated = List(n) { i ->
            val fromIdx = if (right) (i - 1 + n) % n else (i + 1) % n
            val cur = src[i]
            val donor = src[fromIdx]
            when (mode) {
                StepEditMode.VELOCITY -> cur.copy(velocity = donor.velocity)
                StepEditMode.GATE -> cur.copy(gate = donor.gate)
                StepEditMode.NOTE -> cur.copy(noteOffset = donor.noteOffset)
                StepEditMode.OCTAVE -> cur.copy(octaveOffset = donor.octaveOffset)
                StepEditMode.TIE -> cur.copy(tie = donor.tie)
                StepEditMode.NOTE_REPEAT -> cur.copy(noteRepeat = donor.noteRepeat)
                StepEditMode.CHANCE -> cur.copy(chance = donor.chance)
                StepEditMode.START_OFFSET -> cur.copy(startOffset = donor.startOffset)
                StepEditMode.STEP_RATE -> cur.copy(stepRateOverride = donor.stepRateOverride)
                StepEditMode.SKIP -> cur.copy(skip = donor.skip)
                else -> donor
            }
        }
        return row.copy(steps = updated)
    }

    fun incrementDecrementSteps(pattern: StepPatternConfig, rowId: String?, editMode: StepEditMode, deltaSign: Int): StepPatternConfig {
        return pattern.copy(
            rows = pattern.rows.map { r ->
                if (rowId != null && r.id != rowId) return@map r
                r.copy(
                    steps = r.steps.map { c ->
                        if (!c.on && editMode != StepEditMode.STEP_ON_OFF) return@map c
                        when (editMode) {
                            StepEditMode.VELOCITY -> c.copy(velocity = (c.velocity + deltaSign * 8).coerceIn(1, 127))
                            StepEditMode.GATE -> c.copy(gate = (c.gate + deltaSign * 0.1f).coerceIn(0.05f, 1f))
                            StepEditMode.NOTE -> c.copy(noteOffset = (c.noteOffset + deltaSign).coerceIn(-12, 12))
                            StepEditMode.OCTAVE -> c.copy(octaveOffset = (c.octaveOffset + deltaSign).coerceIn(-2, 2))
                            StepEditMode.NOTE_REPEAT -> c.copy(noteRepeat = (c.noteRepeat + deltaSign).coerceIn(1, 16))
                            StepEditMode.CHANCE -> c.copy(chance = (c.chance + deltaSign * 10).coerceIn(0, 100))
                            StepEditMode.START_OFFSET -> c.copy(startOffset = (c.startOffset + deltaSign * 0.08f).coerceIn(-0.5f, 0.5f))
                            else -> c
                        }
                    }
                )
            }
        )
    }

    fun sortRows(pattern: StepPatternConfig, sortType: StepSortType, ascending: Boolean = true): StepPatternConfig {
        val comparator: Comparator<StepRowConfig> = when (sortType) {
            StepSortType.BY_TYPE -> compareBy { if (it.isAutomation) 1 else 0 }
            StepSortType.BY_TYPE_AND_NOTE, StepSortType.BY_TYPE_AND_DMD ->
                compareBy<StepRowConfig> { if (it.isAutomation) 1 else 0 }.thenBy { it.basePitch }
            StepSortType.BY_TYPE_AND_NAME ->
                compareBy<StepRowConfig> { if (it.isAutomation) 1 else 0 }.thenBy { it.name.lowercase() }
        }
        val sorted = pattern.rows.sortedWith(if (ascending) comparator else comparator.reversed())
        return pattern.copy(rows = sorted)
    }

    fun deleteUnusedRows(pattern: StepPatternConfig): StepPatternConfig {
        val kept = pattern.rows.filter { r -> r.steps.any { it.on } }
        return if (kept.isEmpty()) pattern else pattern.copy(rows = kept)
    }

    private fun resolveStepPitch(
        pattern: StepPatternConfig,
        row: StepRowConfig,
        cell: StepCellData,
        globalBeat: Double,
        chords: List<ChordItemEntity>,
        projectKeyRoot: Int,
        projectKeyIsMinor: Boolean
    ): Int {
        val base = if (row.isChordDegreeRow) {
            val chord = chords.firstOrNull { globalBeat >= it.startBeat && globalBeat < it.startBeat + it.lengthBeats }
                ?: chords.lastOrNull { it.startBeat <= globalBeat }
            if (chord != null) {
                val voicing = ChordAnalyzer.chordToMidiVoicing(chord, octaveBase = 48)
                voicing.getOrElse(row.chordDegreeIndex % voicing.size.coerceAtLeast(1)) { row.basePitch }
            } else row.basePitch
        } else {
            row.basePitch
        }
        val raw = base + cell.noteOffset + cell.octaveOffset * 12
        return when (pattern.pitchSourceEnum) {
            PitchSourceMode.KEY_SIGNATURE -> ChordAnalyzer.quantizePitchToScale(raw, projectKeyRoot, if (projectKeyIsMinor) "Natural Minor (Aeolian)" else "Major (Ionian)")
            PitchSourceMode.CHORD_TRACK, PitchSourceMode.REGION_CHORDS -> {
                val chord = chords.firstOrNull { globalBeat >= it.startBeat && globalBeat < it.startBeat + it.lengthBeats }
                    ?: chords.lastOrNull { it.startBeat <= globalBeat }
                if (chord != null) {
                    val pcs = ChordAnalyzer.chordToPitchClasses(chord)
                    snapPitchToPitchClasses(raw, pcs)
                } else {
                    ChordAnalyzer.quantizePitchToScale(raw, pattern.keyRoot, pattern.scaleName)
                }
            }
            PitchSourceMode.OFF -> raw
        }
    }

    private fun snapPitchToPitchClasses(pitch: Int, pcs: List<Int>): Int {
        if (pcs.isEmpty()) return pitch
        var best = pitch
        var bestDist = 99
        for (delta in -6..6) {
            val cand = (pitch + delta).coerceIn(0, 127)
            if ((cand % 12) in pcs && abs(delta) < bestDist) {
                bestDist = abs(delta)
                best = cand
            }
        }
        return best
    }

    fun randomizePattern(
        pattern: StepPatternConfig,
        editMode: StepEditMode,
        targetRowId: String?,
        randMode: String = "RANGE",
        probabilityPct: Int = 45,
        offsetPct: Int = 35,
        minNorm: Float = 0.25f,
        maxNorm: Float = 0.95f,
        onlyActiveSteps: Boolean = true
    ): StepPatternConfig {
        val rng = Random(System.nanoTime())
        val updatedRows = pattern.rows.map { row ->
            if (targetRowId != null && row.id != targetRowId) return@map row
            val newSteps = row.steps.map { cell ->
                if (editMode != StepEditMode.STEP_ON_OFF && onlyActiveSteps && !cell.on) return@map cell
                when (editMode) {
                    StepEditMode.STEP_ON_OFF -> cell.copy(on = rng.nextInt(100) < probabilityPct)
                    StepEditMode.VELOCITY -> {
                        val v = if (randMode == "OFFSET") {
                            (cell.velocity + ((rng.nextFloat() * 2f - 1f) * offsetPct * 1.27f).roundToInt()).coerceIn(20, 127)
                        } else {
                            val lo = (minNorm * 127).roundToInt().coerceIn(1, 126)
                            val hi = (maxNorm * 127).roundToInt().coerceIn(lo + 1, 127)
                            rng.nextInt(lo, hi + 1)
                        }
                        cell.copy(velocity = v)
                    }
                    StepEditMode.GATE -> {
                        val g = if (randMode == "OFFSET") {
                            (cell.gate + (rng.nextFloat() * 2f - 1f) * (offsetPct / 100f)).coerceIn(0.1f, 1.0f)
                        } else {
                            (minNorm + rng.nextFloat() * (maxNorm - minNorm).coerceAtLeast(0.05f)).coerceIn(0.1f, 1.0f)
                        }
                        cell.copy(gate = g)
                    }
                    StepEditMode.NOTE -> cell.copy(noteOffset = rng.nextInt(-5, 8))
                    StepEditMode.OCTAVE -> cell.copy(octaveOffset = rng.nextInt(-1, 2))
                    StepEditMode.TIE -> cell.copy(tie = rng.nextInt(100) < probabilityPct)
                    StepEditMode.NOTE_REPEAT -> cell.copy(noteRepeat = if (rng.nextInt(100) < probabilityPct) rng.nextInt(2, 5) else 1)
                    StepEditMode.CHANCE -> cell.copy(chance = rng.nextInt((minNorm * 100).roundToInt().coerceIn(10, 90), 101))
                    StepEditMode.START_OFFSET -> cell.copy(startOffset = (rng.nextFloat() - 0.5f) * (offsetPct / 100f))
                    StepEditMode.SKIP -> cell.copy(skip = rng.nextInt(100) < (probabilityPct / 3))
                    else -> cell
                }
            }
            row.copy(steps = newSteps)
        }
        return pattern.copy(rows = updatedRows)
    }

    fun convertMidiNotesToPattern(
        notes: List<MidiNoteEntity>,
        isDrum: Boolean,
        lengthBeats: Double
    ): StepPatternConfig {
        val stepsCount = (ceil(lengthBeats / 0.25).toInt()).coerceIn(16, 64)
        val alignedLen = when {
            stepsCount <= 16 -> 16
            stepsCount <= 32 -> 32
            stepsCount <= 48 -> 48
            else -> 64
        }
        val pitches = notes.map { it.pitch }.distinct().sortedDescending().ifEmpty {
            if (isDrum) listOf(36, 38, 42, 46) else listOf(60, 64, 67, 72)
        }
        val rows = pitches.mapIndexed { idx, p ->
            val rowSteps = MutableList(alignedLen) { StepCellData() }
            notes.filter { it.pitch == p }.forEach { n ->
                val sIdx = floor(n.startBeat / 0.25).toInt()
                if (sIdx in 0 until alignedLen) {
                    rowSteps[sIdx] = StepCellData(
                        on = true,
                        velocity = n.velocity.coerceIn(1, 127),
                        gate = (n.durationBeats / 0.25).toFloat().coerceIn(0.15f, 1.0f)
                    )
                }
            }
            val label = if (isDrum) drumPieceName(p) else ChordAnalyzer.midiPitchToName(p)
            StepRowConfig(
                id = "conv_${p}_$idx",
                name = label,
                basePitch = p,
                colorIndex = idx % 6,
                loopStart = 0,
                loopEnd = alignedLen - 1,
                steps = rowSteps
            )
        }
        return StepPatternConfig(
            patternLengthSteps = alignedLen,
            stepRate = StepRateOption.R_1_16.name,
            rows = rows
        )
    }

    fun drumPieceName(pitch: Int): String = when (pitch) {
        36 -> "Kick"
        37 -> "Sidestick"
        38 -> "Snare"
        39 -> "Clap"
        40 -> "Rimshot"
        42 -> "Hi-Hat Closed"
        43 -> "Low Tom"
        45 -> "Mid Tom"
        46 -> "Hi-Hat Open"
        47 -> "High-Mid Tom"
        49 -> "Crash"
        50 -> "High Tom"
        51 -> "Ride"
        54 -> "Tambourine"
        56 -> "Cowbell"
        else -> "Drum ${ChordAnalyzer.midiPitchToName(pitch)}"
    }
}
