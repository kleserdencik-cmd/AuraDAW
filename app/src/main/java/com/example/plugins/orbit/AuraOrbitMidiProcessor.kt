package com.example.plugins.orbit

import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.chords.AuraChordsMidiProcessor
import kotlin.math.abs
import kotlin.math.floor

/**
 * Sample-accurate, ZERO-ALLOCATION generative & polyrhythmic MIDI processor for AuraOrbit.
 *
 * Strictly driven by the DAW audio thread's sample-derived transport beats `[blockStartBeat, blockEndBeat)`.
 * Uses ONLY pre-allocated primitive arrays and an inline XorShift32 PRNG — ZERO allocations,
 * ZERO boxing, ZERO timers/handlers/coroutines inside the real-time audio loop.
 */
class AuraOrbitMidiProcessor {

    private var config: CompiledAuraOrbitConfig = CompiledAuraOrbitConfig.DISABLED

    // Pending scheduled MIDI event pool (fixed primitive ring/array, zero allocations)
    private val evActive = BooleanArray(MAX_PENDING_EVENTS)
    private val evBeat = DoubleArray(MAX_PENDING_EVENTS)
    private val evPitch = IntArray(MAX_PENDING_EVENTS)
    private val evVel = FloatArray(MAX_PENDING_EVENTS)
    private val evIsOn = BooleanArray(MAX_PENDING_EVENTS)
    private val evSourceIdx = IntArray(MAX_PENDING_EVENTS) // 0..3 ring or playhead index for UI flash

    // Active sounding MIDI pitch reference counts (0..127) to prevent any stuck/hanging notes!
    private val activeNoteCounts = IntArray(128)
    private var totalActiveNotes = 0

    // Transport continuity & per-lane step cursors
    private var wasActivePlaying = false
    private var lastBlockEndBeat = -1.0
    private val lastRingStepIndex = LongArray(4) { Long.MIN_VALUE }
    private val lastFugueTickIndex = LongArray(4) { Long.MIN_VALUE }

    // Lock-free telemetry for 60fps UI visualizer (written on RT thread, read on UI thread)
    val liveRingStep = IntArray(4) { -1 }
    val liveRingHitNanos = LongArray(4)
    val liveFugueStep = IntArray(4) { -1 }
    val liveFugueHitNanos = LongArray(4)

    // Inline XorShift32 PRNG state (no java.util.Random / kotlin.random.Random allocation!)
    private var prngState: Int = 0x5A17C3E9

    private fun nextRand01(salt: Int): Float {
        var x = prngState xor (salt * 0x45D9F3B)
        if (x == 0) x = 0x27D4EB2D
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        prngState = x
        return ((x ushr 8) and 0x00FFFFFF) * (1f / 16777216f)
    }

    fun updateConfig(
        newConfig: CompiledAuraOrbitConfig,
        inst: AuraInstrumentInstance?,
        downstreamChords: AuraChordsMidiProcessor? = null
    ) {
        val prev = config
        if (prev === newConfig) return
        val modeChanged = prev.modeOrdinal != newConfig.modeOrdinal
        val disabledNow = !newConfig.enabled
        config = newConfig
        if (disabledNow || modeChanged) {
            releaseAllActiveNotes(inst, downstreamChords)
            clearPendingQueue()
            resetStepCursors()
        }
    }

    fun reset(inst: AuraInstrumentInstance?, downstreamChords: AuraChordsMidiProcessor? = null) {
        releaseAllActiveNotes(inst, downstreamChords)
        clearPendingQueue()
        resetStepCursors()
        wasActivePlaying = false
        lastBlockEndBeat = -1.0
        for (i in 0 until 4) {
            liveRingStep[i] = -1
            liveFugueStep[i] = -1
        }
    }

    private fun resetStepCursors() {
        for (i in 0 until 4) {
            lastRingStepIndex[i] = Long.MIN_VALUE
            lastFugueTickIndex[i] = Long.MIN_VALUE
        }
    }

    private fun clearPendingQueue() {
        for (i in 0 until MAX_PENDING_EVENTS) {
            evActive[i] = false
        }
    }

    private fun releaseAllActiveNotes(inst: AuraInstrumentInstance?, downstreamChords: AuraChordsMidiProcessor?) {
        if (totalActiveNotes <= 0) return
        for (p in 0 until 128) {
            val cnt = activeNoteCounts[p]
            if (cnt > 0) {
                activeNoteCounts[p] = 0
                if (inst != null) {
                    if (downstreamChords != null) downstreamChords.onNoteOff(p, inst)
                    else inst.noteOff(p)
                }
            }
        }
        totalActiveNotes = 0
    }

    private fun scheduleEvent(
        beat: Double,
        pitch: Int,
        vel: Float,
        isOn: Boolean,
        sourceIdx: Int
    ) {
        // Find free slot in fixed-size pool
        var freeSlot = -1
        for (i in 0 until MAX_PENDING_EVENTS) {
            if (!evActive[i]) {
                freeSlot = i
                break
            }
        }
        if (freeSlot < 0) return
        evActive[freeSlot] = true
        evBeat[freeSlot] = beat
        evPitch[freeSlot] = pitch
        evVel[freeSlot] = vel
        evIsOn[freeSlot] = isOn
        evSourceIdx[freeSlot] = sourceIdx
    }

    /**
     * Advance AuraOrbit across `[blockStartBeat, blockEndBeat)` in strict sample-derived DAW clock time.
     */
    fun processBlock(
        blockStartBeat: Double,
        blockEndBeat: Double,
        bpm: Double,
        isPlaying: Boolean,
        inst: AuraInstrumentInstance?,
        downstreamChords: AuraChordsMidiProcessor? = null,
        deterministicSeed: Int = 0,
        noteSink: ((pitch: Int, startBeat: Double, durationBeats: Double, vel: Float) -> Unit)? = null
    ) {
        val cfg = config
        if (!cfg.enabled || !isPlaying || blockEndBeat <= blockStartBeat) {
            if (wasActivePlaying) {
                releaseAllActiveNotes(inst, downstreamChords)
                clearPendingQueue()
                resetStepCursors()
                wasActivePlaying = false
                lastBlockEndBeat = -1.0
                for (i in 0 until 4) {
                    liveRingStep[i] = -1
                    liveFugueStep[i] = -1
                }
            }
            return
        }

        // Detect seek, loop wrap, or jump -> flush active notes cleanly so nothing hangs!
        val jumped = !wasActivePlaying ||
            lastBlockEndBeat < 0.0 ||
            blockStartBeat < lastBlockEndBeat - 0.002 ||
            abs(blockStartBeat - lastBlockEndBeat) > 0.50

        if (jumped) {
            releaseAllActiveNotes(inst, downstreamChords)
            clearPendingQueue()
            resetStepCursors()
            if (deterministicSeed != 0) {
                prngState = deterministicSeed
            }
        }

        wasActivePlaying = true
        lastBlockEndBeat = blockEndBeat

        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val humanizeMaxBeats = (cfg.humanizeMs.toDouble() / 1000.0) * (safeBpm / 60.0)

        // 1. Generate step triggers whose base grid beat falls inside [blockStartBeat, blockEndBeat)
        if (cfg.modeOrdinal == 0) {
            generateRingsForBlock(cfg, blockStartBeat, blockEndBeat, humanizeMaxBeats, noteSink)
        } else {
            generateFugueForBlock(cfg, blockStartBeat, blockEndBeat, humanizeMaxBeats, noteSink)
        }

        // 2. Dispatch any queued NoteOff / NoteOn events due within [blockStartBeat, blockEndBeat)
        // Fire NoteOff before NoteOn for same-pitch retrigger safety
        val nowNs = if (noteSink == null) System.nanoTime() else 0L
        for (pass in 0 until 2) {
            val wantOn = (pass == 1)
            for (i in 0 until MAX_PENDING_EVENTS) {
                if (!evActive[i] || evIsOn[i] != wantOn) continue
                val b = evBeat[i]
                if (b < blockEndBeat) {
                    evActive[i] = false
                    val p = evPitch[i]
                    if (p in 0..127) {
                        if (wantOn) {
                            // If pitch is already sounding, retrigger cleanly with noteOff first
                            if (activeNoteCounts[p] > 0 && inst != null) {
                                if (downstreamChords != null) downstreamChords.onNoteOff(p, inst)
                                else inst.noteOff(p)
                            } else {
                                activeNoteCounts[p] = 1
                                totalActiveNotes++
                            }
                            if (inst != null) {
                                if (downstreamChords != null) downstreamChords.onNoteOn(p, evVel[i], inst)
                                else inst.noteOn(p, evVel[i])
                            }
                            if (nowNs != 0L) {
                                val src = evSourceIdx[i]
                                if (src in 0..3) {
                                    if (cfg.modeOrdinal == 0) liveRingHitNanos[src] = nowNs
                                    else liveFugueHitNanos[src] = nowNs
                                }
                            }
                        } else {
                            if (activeNoteCounts[p] > 0) {
                                activeNoteCounts[p] = 0
                                totalActiveNotes = (totalActiveNotes - 1).coerceAtLeast(0)
                                if (inst != null) {
                                    if (downstreamChords != null) downstreamChords.onNoteOff(p, inst)
                                    else inst.noteOff(p)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun generateRingsForBlock(
        cfg: CompiledAuraOrbitConfig,
        blockStartBeat: Double,
        blockEndBeat: Double,
        humanizeMaxBeats: Double,
        noteSink: ((pitch: Int, startBeat: Double, durationBeats: Double, vel: Float) -> Unit)?
    ) {
        val swingAmt = cfg.swing.toDouble()
        for (r in 0 until 4) {
            val stepBeats = cfg.ringStepBeats[r]
            if (stepBeats <= 1e-6) continue
            val steps = cfg.ringSteps[r]
            val curStepLong = floor(blockStartBeat / stepBeats).toLong()
            val ringPos = (((curStepLong % steps.toLong()) + steps.toLong()) % steps.toLong()).toInt()
            liveRingStep[r] = ringPos

            if (!cfg.ringEnabled[r]) continue

            val firstIdx = floor(blockStartBeat / stepBeats).toLong()
            val lastIdx = floor((blockEndBeat - 1e-9) / stepBeats).toLong()
            val prevProcessed = lastRingStepIndex[r]

            var stepIdx = firstIdx
            while (stepIdx <= lastIdx) {
                val baseBeat = stepIdx.toDouble() * stepBeats
                if (baseBeat >= blockStartBeat && baseBeat < blockEndBeat && stepIdx != prevProcessed) {
                    lastRingStepIndex[r] = stepIdx
                    val localStep = (((stepIdx % steps.toLong()) + steps.toLong()) % steps.toLong()).toInt()
                    liveRingStep[r] = localStep

                    if (OrbitRingConfig.computeEuclideanHit(
                            step = localStep,
                            steps = steps,
                            hits = cfg.ringHits[r],
                            rotate = cfg.ringRotate[r],
                            manualToggleMask = cfg.ringManualMask[r]
                        )
                    ) {
                        val saltBase = (r shl 20) xor (stepIdx.toInt() * 7919)
                        val prob = cfg.ringProb[r]
                        if (prob >= 0.999f || nextRand01(saltBase) <= prob) {
                            val isOdd = (stepIdx and 1L) != 0L
                            val swingOffset = if (isOdd && swingAmt > 0.0) swingAmt * 0.5 * stepBeats else 0.0
                            val humOffset = if (humanizeMaxBeats > 0.0) {
                                nextRand01(saltBase + 13).toDouble() * humanizeMaxBeats
                            } else 0.0

                            val pitch = resolveRingPitch(cfg, r, localStep)
                            val velMin = cfg.ringVelMin[r]
                            val velMax = cfg.ringVelMax[r]
                            val velSpan = (velMax - velMin).coerceAtLeast(0f)
                            val gate = cfg.ringGate[r].toDouble()

                            val rChance = cfg.ringRatchetChance[r]
                            val doRatchet = rChance > 0.001f && nextRand01(saltBase + 29) < rChance
                            val subHits = if (doRatchet) cfg.ringRatchetCount[r] else 1
                            val subStepBeats = stepBeats / subHits.toDouble()

                            for (k in 0 until subHits) {
                                val startB = baseBeat + swingOffset + humOffset + k.toDouble() * subStepBeats
                                val durB = (subStepBeats * gate).coerceAtLeast(0.02)
                                val randVel = velMin + nextRand01(saltBase + 41 + k * 7) * velSpan
                                // Gentle dynamic taper on ratchet rolls for natural feel
                                val rollScale = if (subHits > 1) (0.72f + 0.28f * (k.toFloat() / (subHits - 1).toFloat())) else 1f
                                val vel = (randVel * rollScale).coerceIn(0.08f, 1.0f)

                                if (noteSink != null) {
                                    noteSink(pitch, startB, durB, vel)
                                } else {
                                    scheduleEvent(startB, pitch, vel, isOn = true, sourceIdx = r)
                                    scheduleEvent(startB + durB, pitch, 0f, isOn = false, sourceIdx = r)
                                }
                            }
                        }
                    }
                }
                stepIdx++
            }
        }
    }

    private fun resolveRingPitch(cfg: CompiledAuraOrbitConfig, ringIdx: Int, localStep: Int): Int {
        if (!cfg.ringMelodic[ringIdx]) {
            return cfg.ringMidiNote[ringIdx]
        }
        // Deterministic musical scale pitch per step + ring index + octave offset
        val scaleLen = cfg.scaleSize
        val melodicDegree = (localStep * 2 + ringIdx * 2) % (scaleLen * 2)
        val octAdd = melodicDegree / scaleLen
        val degInOct = melodicDegree % scaleLen
        val interval = cfg.scaleIntervals[degInOct]
        val baseC3 = 48 + cfg.rootNote + (cfg.ringOctaveOffset[ringIdx] * 12)
        return (baseC3 + octAdd * 12 + interval).coerceIn(24, 108)
    }

    private fun generateFugueForBlock(
        cfg: CompiledAuraOrbitConfig,
        blockStartBeat: Double,
        blockEndBeat: Double,
        humanizeMaxBeats: Double,
        noteSink: ((pitch: Int, startBeat: Double, durationBeats: Double, vel: Float) -> Unit)?
    ) {
        val swingAmt = cfg.swing.toDouble()
        for (h in 0 until 4) {
            val speedMult = cfg.phSpeedMult[h]
            if (speedMult <= 1e-6) continue
            // Base grid for 1.0x is 1/16 note (0.25 beats)
            val stepBeats = 0.25 / speedMult
            val curTick = floor(blockStartBeat / stepBeats).toLong()
            val curCol = mapFugueColumn(curTick, cfg.phStartStep[h], cfg.phDirOrdinal[h])
            liveFugueStep[h] = curCol

            if (!cfg.phEnabled[h]) continue

            val firstIdx = floor(blockStartBeat / stepBeats).toLong()
            val lastIdx = floor((blockEndBeat - 1e-9) / stepBeats).toLong()
            val prevProcessed = lastFugueTickIndex[h]

            var tickIdx = firstIdx
            while (tickIdx <= lastIdx) {
                val baseBeat = tickIdx.toDouble() * stepBeats
                if (baseBeat >= blockStartBeat && baseBeat < blockEndBeat && tickIdx != prevProcessed) {
                    lastFugueTickIndex[h] = tickIdx
                    val col = mapFugueColumn(tickIdx, cfg.phStartStep[h], cfg.phDirOrdinal[h])
                    liveFugueStep[h] = col

                    val mask = cfg.fugueGrid[col]
                    if (mask != 0) {
                        val saltBase = (h shl 20) xor (tickIdx.toInt() * 6151)
                        val prob = cfg.phProb[h]
                        if (prob >= 0.999f || nextRand01(saltBase) <= prob) {
                            val isOdd = (tickIdx and 1L) != 0L
                            val swingOffset = if (isOdd && swingAmt > 0.0) swingAmt * 0.5 * stepBeats else 0.0
                            val humOffset = if (humanizeMaxBeats > 0.0) {
                                nextRand01(saltBase + 19).toDouble() * humanizeMaxBeats
                            } else 0.0

                            val startB = baseBeat + swingOffset + humOffset
                            val durB = (stepBeats * 0.82).coerceAtLeast(0.03)
                            val pitchShift = cfg.phPitchOffset[h]
                            val baseVel = cfg.phVel[h]

                            for (row in 0 until 12) {
                                if (((mask ushr row) and 1) != 0) {
                                    val pitch = (cfg.fugueRowPitches[row] + pitchShift).coerceIn(24, 108)
                                    val velJitter = (nextRand01(saltBase + 31 + row) - 0.5f) * 0.08f
                                    val vel = (baseVel + velJitter).coerceIn(0.15f, 1.0f)

                                    if (noteSink != null) {
                                        noteSink(pitch, startB, durB, vel)
                                    } else {
                                        scheduleEvent(startB, pitch, vel, isOn = true, sourceIdx = h)
                                        scheduleEvent(startB + durB, pitch, 0f, isOn = false, sourceIdx = h)
                                    }
                                }
                            }
                        }
                    }
                }
                tickIdx++
            }
        }
    }

    private fun mapFugueColumn(tick: Long, startStep: Int, dirOrdinal: Int): Int {
        return when (dirOrdinal) {
            0 -> { // FORWARD: 0..15
                val v = (startStep.toLong() + tick) % 16L
                ((v + 16L) % 16L).toInt()
            }
            1 -> { // REVERSE: 15..0
                val v = (startStep.toLong() - tick) % 16L
                ((v + 16L) % 16L).toInt()
            }
            else -> { // PENDULUM: 0..15..1 (period 30)
                val period = 30L
                val raw = ((startStep.toLong() + tick) % period + period) % period
                if (raw <= 15L) raw.toInt() else (30L - raw).toInt()
            }
        }
    }

    companion object {
        private const val MAX_PENDING_EVENTS = 160

        /**
         * Deterministic offline simulation over [bars] bars (2 or 4 bars) for "Dump MIDI".
         * Captures exact polymetric shifts, swing, humanize, ratchets, probabilities, and all 4 Fugue playheads.
         */
        fun bakeToMidiNotes(
            config: AuraOrbitTrackConfig,
            bars: Int,
            bpm: Double,
            seed: Int = 0x13579BDF
        ): List<BakedOrbitNote> {
            val totalBeats = (bars.coerceIn(1, 8) * 4).toDouble()
            val compiled = CompiledAuraOrbitConfig.compile(config.copy(enabled = true))
            val proc = AuraOrbitMidiProcessor()
            proc.updateConfig(compiled, null)

            val out = ArrayList<BakedOrbitNote>(128)
            val safeBpm = bpm.coerceIn(40.0, 240.0)
            // 128-sample resolution matching real-time AudioEngine clock
            val blockBeats = (safeBpm / (60.0 * 44100.0)) * 128.0
            var curBeat = 0.0
            while (curBeat < totalBeats - 1e-6) {
                val nextBeat = (curBeat + blockBeats).coerceAtMost(totalBeats)
                proc.processBlock(
                    blockStartBeat = curBeat,
                    blockEndBeat = nextBeat,
                    bpm = safeBpm,
                    isPlaying = true,
                    inst = null,
                    deterministicSeed = seed,
                    noteSink = { pitch, startBeat, durBeats, vel ->
                        if (startBeat < totalBeats - 0.005) {
                            val clampedDur = durBeats.coerceAtMost((totalBeats - startBeat).coerceAtLeast(0.02))
                            out.add(
                                BakedOrbitNote(
                                    pitch = pitch.coerceIn(24, 108),
                                    startBeat = startBeat.coerceAtLeast(0.0),
                                    durationBeats = clampedDur,
                                    velocity = (vel * 127f).toInt().coerceIn(20, 127)
                                )
                            )
                        }
                    }
                )
                curBeat = nextBeat
            }
            return out.sortedWith(compareBy<BakedOrbitNote> { it.startBeat }.thenBy { it.pitch })
        }
    }
}
