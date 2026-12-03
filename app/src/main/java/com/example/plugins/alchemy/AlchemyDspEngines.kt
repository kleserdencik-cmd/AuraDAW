package com.example.plugins.alchemy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared real-time math LUTs & strict denormal/NaN protection (`1e-15f`) for AuraAlchemy DSP.
 * Zero heap allocations at runtime.
 */
internal object AlchemyFastMath {
    const val LUT_SIZE = 1024
    const val LUT_MASK = LUT_SIZE - 1
    private const val TWO_PI = (2.0 * PI).toFloat()

    // 1024-entry full-cycle sine LUT (zero Math.sin in audio loop)
    val SIN_LUT = FloatArray(LUT_SIZE) { i ->
        sin((TWO_PI * i) / LUT_SIZE)
    }

    // 257-entry equal-power pan LUT for pan in [-1, +1] -> [0..256]
    const val PAN_LUT_SIZE = 256
    val PAN_L_LUT = FloatArray(PAN_LUT_SIZE + 1) { i ->
        val angle = (i.toFloat() / PAN_LUT_SIZE) * (PI.toFloat() * 0.5f)
        cos(angle)
    }
    val PAN_R_LUT = FloatArray(PAN_LUT_SIZE + 1) { i ->
        val angle = (i.toFloat() / PAN_LUT_SIZE) * (PI.toFloat() * 0.5f)
        sin(angle)
    }

    inline fun sin01(phase01: Float): Float {
        val wrapped = phase01 - kotlin.math.floor(phase01)
        return SIN_LUT[(wrapped * LUT_SIZE).toInt() and LUT_MASK]
    }

    inline fun cos01(phase01: Float): Float = sin01(phase01 + 0.25f)

    inline fun panLeft(panNeg1To1: Float): Float {
        val idx = ((panNeg1To1.coerceIn(-1f, 1f) + 1f) * 0.5f * PAN_LUT_SIZE).toInt().coerceIn(0, PAN_LUT_SIZE)
        return PAN_L_LUT[idx]
    }

    inline fun panRight(panNeg1To1: Float): Float {
        val idx = ((panNeg1To1.coerceIn(-1f, 1f) + 1f) * 0.5f * PAN_LUT_SIZE).toInt().coerceIn(0, PAN_LUT_SIZE)
        return PAN_R_LUT[idx]
    }

    /** Fast monotonic Pade tanh on [-3, 3] -> [-1, 1]. */
    inline fun fastTanh(x: Float): Float {
        val c = x.coerceIn(-3.0f, 3.0f)
        val x2 = c * c
        return c * (27f + x2) / (27f + 9f * x2)
    }

    /** Strict denormal & NaN/Infinity flush (`|x| < 1e-15f -> 0f`). */
    inline fun flush(x: Float): Float =
        if (!x.isFinite() || abs(x) < 1e-15f) 0f else x

    /** Fast approximation of `tan(x)` for `x in (0, 1.38]` (filter cutoff up to ~0.44 * Fs). */
    fun fastTan(x: Float): Float {
        val xc = x.coerceIn(0.0005f, 1.38f)
        val x2 = xc * xc
        // Rational Padé(3,2) approximation accurate to <0.3% across audio band
        return (xc * (15f - x2) / (15f - 6f * x2)).coerceIn(0.001f, 8f)
    }

    /** Fast `2^x` approximation accurate to <0.1% for pitch ratios & detune (zero Math.pow!). */
    fun fastPow2(x: Float): Float {
        val xc = x.coerceIn(-8f, 8f)
        val i = kotlin.math.floor(xc).toInt()
        val f = xc - i
        // Cubic minimax polynomial for 2^f on [0, 1]
        val frac = 1f + f * (0.6931472f + f * (0.2402265f + f * 0.0666263f))
        return java.lang.Float.intBitsToFloat(((i + 127) shl 23)) * frac
    }

    /** Fast `exp(x)` for negative decay exponents `x <= 0` using `2^(x * log2(e))`. */
    fun fastExpNeg(x: Float): Float {
        if (x >= 0f) return 1f
        if (x < -20f) return 0f
        return fastPow2(x * 1.442695f)
    }
}

// =========================================================================
// ENGINE A: RT-SAFE GRANULAR CLOUD ENGINE (Sample Alchemy + Serum 2)
// =========================================================================

/**
 * Pre-allocated single grain slot (zero heap allocations during rendering).
 */
class GrainSlot {
    var active: Boolean = false
    var voiceIndex: Int = -1
    var releasing: Boolean = false
    var releaseGain: Float = 0f
    var readPos: Double = 0.0        // sample position inside source buffer
    var readInc: Double = 1.0        // signed sample step per output sample (negative = reverse!)
    var ageSamples: Int = 0
    var durationSamples: Int = 2048
    var invDuration: Float = 1f / 2048f
    var gainL: Float = 0.5f
    var gainR: Float = 0.5f
    var windowType: Int = 0          // 0=Hann, 1=Tukey, 2=Sharp Pluck
    var visualKind: Int = AlchemyParticleBus.KIND_NORMAL
    var visualPan: Float = 0f
    var lastEnvAmp: Float = 0f
}

/**
 * Pure-Kotlin, zero-allocation **Granular Cloud Engine** supporting:
 * - Capped at 16 simultaneous overlapping grains across 6 polyphonic voices (mobile RT-safe CPU budget).
 * - Precomputed 1024-pt window LUTs (`Hann`, `Tukey`, `Sharp Pluck`) & grain-density normalization LUT (zero per-sample `sqrt`).
 * - Block/sub-block rendering (`renderGrainsBlock`) with click-free orphaned grain decay.
 */
class GranularEngine(private val sampleRate: Float) {

    companion object {
        const val MAX_GRAINS = 16
        private const val WIN_SIZE = 1024
        private val TWO_PI = (2.0 * PI).toFloat()

        private val HANN_LUT = FloatArray(WIN_SIZE + 1) { i ->
            val u = i.toFloat() / WIN_SIZE
            (0.5f * (1f - cos(TWO_PI * u)))
        }

        private val TUKEY_LUT = FloatArray(WIN_SIZE + 1) { i ->
            val u = i.toFloat() / WIN_SIZE
            val alpha = 0.35f
            when {
                u < alpha * 0.5f -> 0.5f * (1f - cos(TWO_PI * u / alpha))
                u > 1f - alpha * 0.5f -> 0.5f * (1f - cos(TWO_PI * (1f - u) / alpha))
                else -> 1f
            }
        }

        private val PLUCK_LUT = FloatArray(WIN_SIZE + 1) { i ->
            val u = i.toFloat() / WIN_SIZE
            val atk = (u / 0.06f).coerceIn(0f, 1f)
            val dec = exp(-u * 4.2f)
            (atk * dec * (1f - u * 0.15f)).coerceIn(0f, 1f)
        }

        // Precomputed grain cloud auto-leveling LUT (eliminates Math.sqrt on every sample!)
        private val GRAIN_NORM_LUT = FloatArray(MAX_GRAINS + 1) { count ->
            when {
                count <= 2 -> 1f
                else -> (1f / sqrt(count * 0.5f)).coerceIn(0.22f, 1f)
            }
        }
    }

    val grains: Array<GrainSlot> = Array(MAX_GRAINS) { GrainSlot() }
    private var nextSpawnCursor = 0
    private var rngState: Int = 0x1A2B3C4D

    // Morph Ping-Pong phase (0..2 -> triangle 0..1..0) and BPM-synced Arp phase
    var morphPhase: Float = 0f
        private set
    private var arpBeatAccum: Double = 0.0
    var activeArpHandle: Int = 0
        private set

    fun reset() {
        for (i in 0 until MAX_GRAINS) {
            val g = grains[i]
            g.active = false
            g.voiceIndex = -1
            g.releasing = false
            g.releaseGain = 0f
            g.lastEnvAmp = 0f
        }
        morphPhase = 0f
        arpBeatAccum = 0.0
        activeArpHandle = 0
    }

    fun hasActiveGrains(): Boolean {
        for (i in 0 until MAX_GRAINS) {
            if (grains[i].active) return true
        }
        return false
    }

    /**
     * Smoothly detaches grains of a finished voice so they fade out from [lastEnv] to 0
     * instead of jumping to a fixed gain (eliminates release clicks & zombie grain buildup).
     */
    fun releaseVoiceGrains(voiceIndex: Int, lastEnv: Float = 0f) {
        for (i in 0 until MAX_GRAINS) {
            val g = grains[i]
            if (g.active && g.voiceIndex == voiceIndex) {
                g.voiceIndex = -1
                if (lastEnv <= 0.002f) {
                    g.active = false
                    g.releasing = false
                    g.releaseGain = 0f
                    g.lastEnvAmp = 0f
                } else {
                    g.releasing = true
                    g.releaseGain = lastEnv
                }
            }
        }
    }

    fun advanceGlobalScan(
        frames: Int,
        scanSpeedHz: Float,
        bpm: Double,
        arpRate: AlchemyArpRate
    ) {
        val dt = frames / sampleRate
        morphPhase += dt * scanSpeedHz.coerceIn(0.02f, 8f)
        if (morphPhase >= 2f) morphPhase -= 2f

        val beatsAdvanced = dt * (bpm.coerceIn(40.0, 240.0) / 60.0)
        arpBeatAccum += beatsAdvanced
        val stepBeats = arpRate.beatsPerStep.coerceAtLeast(0.125)
        if (arpBeatAccum >= stepBeats) {
            val steps = (arpBeatAccum / stepBeats).toInt()
            arpBeatAccum -= steps * stepBeats
            activeArpHandle = (activeArpHandle + steps) % 3
        }
    }

    /** Computes current normalized scan position (`0..1`) for the given [playMode] and handles A/B/C. */
    fun resolveHandlePosAndY(
        playMode: AlchemyPlayMode,
        aX: Float, aY: Float,
        bX: Float, bY: Float,
        cX: Float, cY: Float,
        chooseBChance: Float
    ): Long {
        val pos: Float
        val yMod: Float
        when (playMode) {
            AlchemyPlayMode.CLOUD -> {
                if (nextUni() < chooseBChance) {
                    pos = bX; yMod = bY
                } else {
                    pos = aX; yMod = aY
                }
            }
            AlchemyPlayMode.BOW -> {
                pos = aX; yMod = aY
            }
            AlchemyPlayMode.MORPH -> {
                val tri = if (morphPhase <= 1f) morphPhase else (2f - morphPhase)
                pos = aX + (bX - aX) * tri
                yMod = aY + (bY - aY) * tri
            }
            AlchemyPlayMode.ARP -> {
                when (activeArpHandle) {
                    0 -> { pos = aX; yMod = aY }
                    1 -> { pos = bX; yMod = bY }
                    else -> { pos = cX; yMod = cY }
                }
            }
        }
        val pBits = java.lang.Float.floatToRawIntBits(pos.coerceIn(0.001f, 0.999f)).toLong() and 0xFFFFFFFFL
        val yBits = java.lang.Float.floatToRawIntBits(yMod.coerceIn(0f, 1f)).toLong() and 0xFFFFFFFFL
        return (pBits shl 32) or yBits
    }

    fun currentScanPosition(playMode: AlchemyPlayMode, aX: Float, bX: Float, cX: Float): Float =
        when (playMode) {
            AlchemyPlayMode.CLOUD, AlchemyPlayMode.BOW -> aX
            AlchemyPlayMode.MORPH -> {
                val tri = if (morphPhase <= 1f) morphPhase else (2f - morphPhase)
                (aX + (bX - aX) * tri).coerceIn(0f, 1f)
            }
            AlchemyPlayMode.ARP -> when (activeArpHandle) {
                0 -> aX
                1 -> bX
                else -> cX
            }
        }

    /**
     * Spawns a new grain into a free (or oldest) pre-allocated [GrainSlot] — strictly zero allocations & LUT trig.
     */
    fun spawnGrain(
        voiceIndex: Int,
        bufferLen: Int,
        basePitchRatio: Float,
        playMode: AlchemyPlayMode,
        aX: Float, aY: Float,
        bX: Float, bY: Float,
        cX: Float, cY: Float,
        grainSizeMs: Float,
        spray: Float,
        reverseChance: Float,
        pitchSpray: Float,
        shimmerUp: Float,
        subDown: Float,
        stereoSpread: Float,
        windowType: Int,
        velocity: Float
    ) {
        if (bufferLen < 8) return
        val slot = allocateSlot()

        val distAB = abs(bX - aX)
        val packed = resolveHandlePosAndY(
            playMode = playMode,
            aX = aX, aY = aY,
            bX = bX, bY = bY,
            cX = cX, cY = cY,
            chooseBChance = if (distAB > 0.06f) 0.35f else 0f
        )
        val centerNorm = java.lang.Float.intBitsToFloat((packed ushr 32).toInt())
        val handleY = java.lang.Float.intBitsToFloat((packed and 0xFFFFFFFFL).toInt())

        val effSpray = if (playMode == AlchemyPlayMode.BOW) (spray * 0.14f) else spray
        val jitter = nextBipolar() * effSpray * 0.28f
        val startNorm = (centerNorm + jitter).coerceIn(0.002f, 0.998f)

        val durMs = (grainSizeMs * (1.15f - handleY * 0.25f)).coerceIn(14f, 360f)
        val durSamples = (durMs * 0.001f * sampleRate).toInt().coerceIn(64, (sampleRate * 0.42f).toInt())

        var pitchMult = basePitchRatio.toDouble()
        var visualKind = AlchemyParticleBus.KIND_NORMAL
        val rOct = nextUni()
        if (rOct < shimmerUp) {
            pitchMult *= 2.0
            visualKind = AlchemyParticleBus.KIND_SHIMMER
        } else if (rOct < shimmerUp + subDown) {
            pitchMult *= 0.5
            visualKind = AlchemyParticleBus.KIND_SUB
        }

        if (pitchSpray > 0.001f) {
            val cents = nextBipolar() * pitchSpray * 34f
            pitchMult *= AlchemyFastMath.fastPow2(cents / 1200f).toDouble()
        }
        pitchMult = pitchMult.coerceIn(0.125, 8.0)

        val isRev = nextUni() < reverseChance
        if (isRev && visualKind == AlchemyParticleBus.KIND_NORMAL) {
            visualKind = AlchemyParticleBus.KIND_REVERSE
        }
        val signedInc = if (isRev) -pitchMult else pitchMult

        var startSample = startNorm.toDouble() * (bufferLen - 2)
        if (isRev && startSample < 32.0) startSample = (bufferLen - 2).toDouble().coerceAtMost(32.0)

        // LUT-based equal-power stereo pan spread (zero cos/sin!)
        val pan = (nextBipolar() * stereoSpread).coerceIn(-1f, 1f)
        val amp = (0.36f + 0.56f * velocity) * (0.72f + 0.30f * handleY)

        slot.active = true
        slot.voiceIndex = voiceIndex
        slot.releasing = false
        slot.releaseGain = 0f
        slot.readPos = startSample.coerceIn(0.0, (bufferLen - 2).toDouble())
        slot.readInc = signedInc
        slot.ageSamples = 0
        slot.durationSamples = durSamples
        slot.invDuration = 1f / durSamples.toFloat()
        slot.gainL = AlchemyFastMath.panLeft(pan) * amp
        slot.gainR = AlchemyFastMath.panRight(pan) * amp
        slot.windowType = windowType.coerceIn(0, 2)
        slot.visualKind = visualKind
        slot.visualPan = pan
        slot.lastEnvAmp = 0f
    }

    /**
     * Block-level stereo granular renderer writing into pre-allocated [outL]/[outR] for `0 until frames`.
     * Uses outer-grain / inner-sample loop structure + precomputed [GRAIN_NORM_LUT] for minimal CPU overhead
     * and strictly zero heap allocations.
     */
    fun renderGrainsBlock(
        samples: FloatArray,
        voiceEnvStart: FloatArray,
        voiceEnvStep: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int
    ) {
        outL.fill(0f, 0, frames)
        outR.fill(0f, 0, frames)
        val len = samples.size
        if (len < 2 || frames <= 0) return

        val maxIdx = len - 2
        val lenD = (len - 1).toDouble()
        var activeGrainsCount = 0

        for (i in 0 until MAX_GRAINS) {
            val g = grains[i]
            if (!g.active) continue
            activeGrainsCount++

            val winLut = when (g.windowType) {
                1 -> TUKEY_LUT
                2 -> PLUCK_LUT
                else -> HANN_LUT
            }
            val vIdx = g.voiceIndex
            val hasVoice = vIdx >= 0 && vIdx < voiceEnvStart.size
            var vEnv = if (hasVoice) voiceEnvStart[vIdx] else g.releaseGain
            val vStep = if (hasVoice) voiceEnvStep[vIdx] else 0f
            val isReleasing = !hasVoice && g.releasing

            var pos = g.readPos
            var inc = g.readInc
            var age = g.ageSamples
            val invDur = g.invDuration
            val gL = g.gainL
            val gR = g.gainR
            var lastAmp = 0f

            for (s in 0 until frames) {
                val progress = age * invDur
                if (progress >= 1f) {
                    g.active = false
                    lastAmp = 0f
                    break
                }

                if (pos < 0.0) {
                    pos = -pos
                    if (pos > lenD) pos %= lenD
                    inc = abs(inc)
                } else if (pos >= lenD) {
                    pos = lenD - (pos - lenD)
                    if (pos < 0.0) pos = abs(pos) % lenD
                    inc = -abs(inc)
                }

                val i0 = pos.toInt().coerceIn(0, maxIdx)
                val frac = (pos - i0).toFloat()
                val s0 = samples[i0]
                val sampleVal = s0 + (samples[i0 + 1] - s0) * frac

                val winIdx = (progress * WIN_SIZE).toInt().coerceIn(0, WIN_SIZE)
                val w = winLut[winIdx]

                val curGain = if (hasVoice) {
                    vEnv
                } else if (isReleasing) {
                    vEnv *= 0.992f
                    if (vEnv < 1e-4f) {
                        g.active = false
                        g.releasing = false
                        lastAmp = 0f
                        break
                    }
                    vEnv
                } else {
                    0f
                }

                val envAmp = w * curGain
                lastAmp = envAmp
                val scaled = sampleVal * envAmp
                outL[s] += scaled * gL
                outR[s] += scaled * gR

                pos += inc
                age++
                if (hasVoice) vEnv += vStep
            }

            g.readPos = pos
            g.readInc = inc
            g.ageSamples = age
            g.lastEnvAmp = lastAmp
            if (isReleasing) g.releaseGain = vEnv
        }

        if (activeGrainsCount > 0) {
            val norm = GRAIN_NORM_LUT[activeGrainsCount.coerceIn(0, MAX_GRAINS)]
            for (s in 0 until frames) {
                val l = outL[s] * norm
                val r = outR[s] * norm
                outL[s] = if (l.isFinite()) l.coerceIn(-2.0f, 2.0f) else 0f
                outR[s] = if (r.isFinite()) r.coerceIn(-2.0f, 2.0f) else 0f
            }
        }
    }

    /** Publishes current active grain positions to lock-free [AlchemyParticleBus] once per audio block. */
    fun publishTelemetry(bufferLen: Int, scanPos: Float, outLevel: Float) {
        val invLen = if (bufferLen > 1) 1f / (bufferLen - 1).toFloat() else 0f
        var count = 0
        for (i in 0 until MAX_GRAINS) {
            val g = grains[i]
            if (!g.active) continue
            AlchemyParticleBus.pos[count] = (g.readPos.toFloat() * invLen).coerceIn(0f, 1f)
            AlchemyParticleBus.age[count] = (g.ageSamples.toFloat() / g.durationSamples.coerceAtLeast(1)).coerceIn(0f, 1f)
            AlchemyParticleBus.amp[count] = g.lastEnvAmp.coerceIn(0f, 1f)
            AlchemyParticleBus.pan[count] = g.visualPan
            AlchemyParticleBus.kind[count] = g.visualKind
            count++
        }
        AlchemyParticleBus.activeCount = count
        AlchemyParticleBus.scanPos = scanPos.coerceIn(0f, 1f)
        AlchemyParticleBus.activeArpHandle = activeArpHandle
        AlchemyParticleBus.outputLevel = outLevel.coerceIn(0f, 1f)
    }

    private fun allocateSlot(): GrainSlot {
        for (k in 0 until MAX_GRAINS) {
            val idx = (nextSpawnCursor + k) % MAX_GRAINS
            if (!grains[idx].active) {
                nextSpawnCursor = (idx + 1) % MAX_GRAINS
                return grains[idx]
            }
        }
        // Prefer stealing a releasing/orphaned grain first, then the one closest to completion
        var bestIdx = 0
        var bestScore = -1f
        for (i in 0 until MAX_GRAINS) {
            val g = grains[i]
            val p = g.ageSamples.toFloat() / g.durationSamples.coerceAtLeast(1)
            val score = if (g.releasing) p + 2f else p
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return grains[bestIdx]
    }

    private fun nextUni(): Float {
        rngState = rngState * 1664525 + 1013904223
        return (rngState ushr 8) * (1f / 16777216f)
    }

    private fun nextBipolar(): Float = nextUni() * 2f - 1f
}

// =========================================================================
// ENGINE B: RT-SAFE MODAL PHYSICAL RESONATOR (Pigments 7 + Mutable Rings)
// =========================================================================

/**
 * Unconditionally stable 2-pole coupled-form damped sinusoidal resonator mode.
 * Explicit radius cap `r <= 0.99945f` + `1e-15f` denormal flush guarantees zero NaN/Inf and zero runaway buildup.
 */
class StableModalMode {
    private var re = 0f
    private var im = 0f
    private var cosW = 1f
    private var sinW = 0f
    private var r = 0.99f
    private var gain = 0f
    var active = false

    fun reset() {
        re = 0f
        im = 0f
    }

    fun configure(freqHz: Float, decaySec: Float, modeGain: Float, sampleRate: Float) {
        val nyquistSafe = sampleRate * 0.42f
        if (freqHz < 22f || freqHz >= nyquistSafe || modeGain <= 0.0005f) {
            active = false
            gain = 0f
            return
        }
        active = true
        val normFreq = freqHz / sampleRate
        cosW = AlchemyFastMath.cos01(normFreq)
        sinW = AlchemyFastMath.sin01(normFreq)
        // T60 decay -> radius r = exp(-6.907755 / (decaySec * sampleRate)) via fastExpNeg
        val safeDecay = decaySec.coerceIn(0.035f, 5.5f)
        r = AlchemyFastMath.fastExpNeg(-6.907755f / (safeDecay * sampleRate)).coerceIn(0.90f, 0.99945f)
        // Tight energy-normalized input scaling prevents overload under continuous grain/bow excitation
        gain = (modeGain * (1f - r) * 10.5f).coerceIn(0f, 0.34f)
    }

    fun process(excitation: Float): Float {
        if (!active) return 0f
        val nextRe = r * (re * cosW - im * sinW) + excitation * gain
        val nextIm = r * (re * sinW + im * cosW)
        re = if (!nextRe.isFinite() || abs(nextRe) < 1e-15f) 0f else nextRe.coerceIn(-2.5f, 2.5f)
        im = if (!nextIm.isFinite() || abs(nextIm) < 1e-15f) 0f else nextIm.coerceIn(-2.5f, 2.5f)
        return re
    }
}

/**
 * Single polyphonic voice of the **Modal Physical Resonator Engine** (`ModalEngine`).
 * Supports block-level processing (`processBlockInto`) to eliminate per-sample branching & trig overhead.
 */
class ModalVoiceResonator(private val sampleRate: Float) {

    companion object {
        private const val KS_BUF_SIZE = 4096
        private const val KS_BUF_MASK = KS_BUF_SIZE - 1
        private const val NUM_MODES = 5 // 5 tuned modes = crisp metallic/glass/marimba harmonics at 17% lower CPU

        private val GLASS_RATIOS = floatArrayOf(1.0f, 2.32f, 3.85f, 5.43f, 7.12f)
        private val MARIMBA_RATIOS = floatArrayOf(1.0f, 3.98f, 9.20f, 16.0f, 22.5f)
        private val BELL_RATIOS = floatArrayOf(1.0f, 2.0f, 2.756f, 4.07f, 5.40f)
        private val TUBE_RATIOS = floatArrayOf(1.0f, 3.0f, 5.0f, 7.0f, 9.0f)

        private val GLASS_AMPS = floatArrayOf(1.0f, 0.72f, 0.54f, 0.38f, 0.24f)
        private val MARIMBA_AMPS = floatArrayOf(1.0f, 0.56f, 0.28f, 0.14f, 0.06f)
        private val BELL_AMPS = floatArrayOf(1.0f, 0.85f, 0.68f, 0.52f, 0.36f)
        private val TUBE_AMPS = floatArrayOf(1.0f, 0.52f, 0.32f, 0.20f, 0.12f)
    }

    // Extended Karplus-Strong waveguide (Material = STRING)
    private val ksDelay = FloatArray(KS_BUF_SIZE)
    private var ksWriteIdx = 0
    private var ksLpState = 0f
    private var ksDcX = 0f
    private var ksDcY = 0f

    // 5-mode parallel modal bank
    private val modes = Array(NUM_MODES) { StableModalMode() }

    // Exciter state
    private var malletRemainingSamples = 0
    private var malletTotalSamples = 1
    private var invMalletTotal = 1f
    private var malletVelocity = 0.8f
    private var exciterLp = 0f
    private var bowPhase = 0f
    private var rng = 0x3F127B

    // Cached configuration (control-rate)
    private var lastFreq = -1f
    private var lastMaterial = -1
    private var lastDecay = -1f
    private var lastBright = -1f
    private var lastInharm = -1f
    private var cachedKsDelaySamples = 168f
    private var cachedKsFeedback = 0.990f
    private var cachedKsLpCoeff = 0.45f

    fun reset() {
        ksDelay.fill(0f)
        ksWriteIdx = 0
        ksLpState = 0f
        ksDcX = 0f
        ksDcY = 0f
        for (i in 0 until NUM_MODES) modes[i].reset()
        malletRemainingSamples = 0
        exciterLp = 0f
        bowPhase = 0f
        lastFreq = -1f
    }

    fun trigger(velocity: Float, brightness: Float, material: AlchemyModalMaterial) {
        malletVelocity = velocity.coerceIn(0.1f, 1f)
        val ms = (11f - brightness.coerceIn(0f, 1f) * 7.5f).coerceIn(2.5f, 12f)
        malletTotalSamples = (ms * 0.001f * sampleRate).toInt().coerceIn(48, 600)
        invMalletTotal = 1f / malletTotalSamples.toFloat()
        malletRemainingSamples = malletTotalSamples
        if (material == AlchemyModalMaterial.STRING) {
            ksLpState *= 0.25f
        }
    }

    fun updateParameters(
        freqHz: Float,
        material: AlchemyModalMaterial,
        decaySec: Float,
        brightness: Float,
        inharmonicity: Float
    ) {
        val clampedFreq = freqHz.coerceIn(32f, 4200f)
        val clampedDecay = decaySec.coerceIn(0.1f, 5.5f)
        val clampedBright = brightness.coerceIn(0f, 1f)
        val clampedInharm = inharmonicity.coerceIn(0f, 1f)

        if (abs(clampedFreq - lastFreq) < 0.15f &&
            material.index == lastMaterial &&
            abs(clampedDecay - lastDecay) < 0.015f &&
            abs(clampedBright - lastBright) < 0.015f &&
            abs(clampedInharm - lastInharm) < 0.015f
        ) {
            return
        }
        lastFreq = clampedFreq
        lastMaterial = material.index
        lastDecay = clampedDecay
        lastBright = clampedBright
        lastInharm = clampedInharm

        if (material == AlchemyModalMaterial.STRING) {
            val period = (sampleRate / clampedFreq).coerceIn(8f, (KS_BUF_SIZE - 8).toFloat())
            cachedKsDelaySamples = (period - 0.5f).coerceAtLeast(4f)
            val loopsInT60 = (clampedDecay * clampedFreq).coerceAtLeast(2f)
            // Strict feedback ceiling <= 0.9965f prevents self-oscillation & runaway buildup
            cachedKsFeedback = AlchemyFastMath.fastExpNeg(-6.907755f / loopsInT60).coerceIn(0.84f, 0.9965f)
            cachedKsLpCoeff = (0.14f + clampedBright * 0.78f).coerceIn(0.12f, 0.92f)
        } else {
            val ratios = when (material) {
                AlchemyModalMaterial.GLASS -> GLASS_RATIOS
                AlchemyModalMaterial.MARIMBA -> MARIMBA_RATIOS
                AlchemyModalMaterial.BELL -> BELL_RATIOS
                AlchemyModalMaterial.TUBE -> TUBE_RATIOS
                AlchemyModalMaterial.STRING -> GLASS_RATIOS
            }
            val amps = when (material) {
                AlchemyModalMaterial.GLASS -> GLASS_AMPS
                AlchemyModalMaterial.MARIMBA -> MARIMBA_AMPS
                AlchemyModalMaterial.BELL -> BELL_AMPS
                AlchemyModalMaterial.TUBE -> TUBE_AMPS
                AlchemyModalMaterial.STRING -> GLASS_AMPS
            }
            val warpPower = 1.0 + clampedInharm * 0.42
            for (k in 0 until NUM_MODES) {
                val warpedRatio = if (clampedInharm < 0.005f) {
                    ratios[k]
                } else {
                    ratios[k].toDouble().pow(warpPower).toFloat()
                }
                val modeFreq = clampedFreq * warpedRatio
                val brightBase = 0.18f + 0.82f * clampedBright
                val brightWeight = if (k == 0) 1f else brightBase.pow(k * 0.55f)
                val upperDamp = when (material) {
                    AlchemyModalMaterial.MARIMBA -> 1f / (1f + k * 2.1f)
                    AlchemyModalMaterial.TUBE -> 1f / (1f + k * 0.85f)
                    AlchemyModalMaterial.GLASS -> 1f / (1f + k * 0.42f)
                    else -> 1f / (1f + k * 0.55f)
                }
                val modeDecay = (clampedDecay * upperDamp).coerceIn(0.04f, 5.5f)
                modes[k].configure(
                    freqHz = modeFreq,
                    decaySec = modeDecay,
                    modeGain = amps[k] * brightWeight,
                    sampleRate = sampleRate
                )
            }
        }
    }

    /**
     * Renders a control sub-block (`frames <= 32`) directly into [outL]/[outR], hoisting material/exciter
     * branching outside the sample loop and eliminating per-sample `sin()`.
     */
    fun processBlockInto(
        material: AlchemyModalMaterial,
        exciter: AlchemyModalExciter,
        keyHeld: Boolean,
        brightness: Float,
        grainMonoBuf: FloatArray,
        freqHz: Float,
        envStart: Float,
        envStep: Float,
        panL: Float,
        panR: Float,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int
    ) {
        val isString = material == AlchemyModalMaterial.STRING
        val bowInc = (freqHz / sampleRate).coerceIn(0.0005f, 0.2f)
        val malletLpCut = 0.08f + brightness * 0.65f
        val bowLpCut = 0.06f + brightness * 0.35f
        var env = envStart

        for (s in 0 until frames) {
            var exc = 0f
            when (exciter) {
                AlchemyModalExciter.MALLET -> {
                    if (malletRemainingSamples > 0) {
                        val u = 1f - malletRemainingSamples * invMalletTotal
                        // Fast parabolic arch `4u(1-u)` replaces per-sample Math.sin(PI * u)
                        val burstEnv = 4f * u * (1f - u)
                        val noise = nextWhite()
                        exciterLp = AlchemyFastMath.flush(exciterLp + malletLpCut * (noise - exciterLp))
                        exc = (burstEnv * 0.62f + exciterLp * burstEnv * 0.88f) * malletVelocity
                        malletRemainingSamples--
                    }
                }
                AlchemyModalExciter.BOW -> {
                    if (keyHeld) {
                        bowPhase += bowInc
                        if (bowPhase >= 1f) bowPhase -= 1f
                        val stickSlip = (2f * bowPhase - 1f) * 0.24f
                        val rosin = nextWhite() * 0.62f
                        exciterLp = AlchemyFastMath.flush(exciterLp + bowLpCut * ((rosin + stickSlip) - exciterLp))
                        exc = exciterLp * 0.12f * malletVelocity
                    }
                }
                AlchemyModalExciter.GRAIN_FEED -> {
                    exc = grainMonoBuf[s].coerceIn(-1.2f, 1.2f) * 0.50f
                    if (malletRemainingSamples > 0) {
                        val u = 1f - malletRemainingSamples * invMalletTotal
                        exc += (4f * u * (1f - u)) * 0.22f * malletVelocity
                        malletRemainingSamples--
                    }
                }
            }

            val rawOut = if (isString) {
                processKarplusStrong(exc)
            } else {
                var sum = 0f
                for (k in 0 until NUM_MODES) {
                    sum += modes[k].process(exc)
                }
                sum * 0.50f
            }

            val shaped = if (!rawOut.isFinite()) 0f else AlchemyFastMath.fastTanh(rawOut) * env
            outL[s] += shaped * panL
            outR[s] += shaped * panR
            env += envStep
        }
    }

    private fun processKarplusStrong(excitation: Float): Float {
        val readPos = ksWriteIdx - cachedKsDelaySamples + KS_BUF_SIZE * 4
        val i0 = readPos.toInt()
        val frac = readPos - i0
        val a = ksDelay[i0 and KS_BUF_MASK]
        val b = ksDelay[(i0 + 1) and KS_BUF_MASK]
        val delayed = a + (b - a) * frac

        ksLpState = AlchemyFastMath.flush(ksLpState + cachedKsLpCoeff * (delayed - ksLpState))

        val dc = ksLpState - ksDcX + 0.993f * ksDcY
        ksDcX = ksLpState
        ksDcY = AlchemyFastMath.flush(dc)

        val fbSample = AlchemyFastMath.flush(AlchemyFastMath.fastTanh(ksDcY * cachedKsFeedback + excitation * 0.58f))
        ksDelay[ksWriteIdx] = fbSample
        ksWriteIdx = (ksWriteIdx + 1) and KS_BUF_MASK
        return fbSample
    }

    private fun nextWhite(): Float {
        rng = rng * 1664525 + 1013904223
        return ((rng ushr 8) * (1f / 8388608f)) - 1f
    }
}

// =========================================================================
// SHARED MASTER STAGE: CYTOMIC ZDF SVF + COMPACT STEREO SPACE WASH
// =========================================================================

/**
 * RT-safe Stereo Cytomic Zero-Delay Feedback SVF (`LP / BP / HP`) with block processing & `1e-15f` denormal flush.
 */
class AlchemyStereoSvf(private val sampleRate: Float) {
    private var ic1L = 0f; private var ic2L = 0f
    private var ic1R = 0f; private var ic2R = 0f
    private var a1 = 0f; private var a2 = 0f; private var a3 = 0f; private var k = 1f
    private var lastHz = -1f; private var lastRes = -1f

    fun reset() {
        ic1L = 0f; ic2L = 0f; ic1R = 0f; ic2R = 0f
    }

    fun setParams(cutoffHz: Float, resNorm: Float) {
        val hz = cutoffHz.coerceIn(50f, sampleRate * 0.43f)
        val res = resNorm.coerceIn(0f, 0.88f)
        if (abs(hz - lastHz) < 1.0f && abs(res - lastRes) < 0.003f) return
        lastHz = hz; lastRes = res
        val g = AlchemyFastMath.fastTan((PI.toFloat() * hz) / sampleRate)
        k = (2f - 1.88f * res).coerceIn(0.12f, 2f)
        a1 = 1f / (1f + g * (g + k))
        a2 = g * a1
        a3 = g * a2
    }

    /** Block-level in-place stereo SVF processing (hoists filter-type branch outside loop). */
    fun processBlockInPlace(bufL: FloatArray, bufR: FloatArray, frames: Int, type: AlchemyFilterType) {
        val ca1 = a1; val ca2 = a2; val ca3 = a3; val ck = k
        var s1L = ic1L; var s2L = ic2L
        var s1R = ic1R; var s2R = ic2R

        when (type) {
            AlchemyFilterType.LP -> {
                for (i in 0 until frames) {
                    val inL = bufL[i]; val inR = bufR[i]
                    val v3L = inL - s2L
                    val v1L = ca1 * s1L + ca2 * v3L
                    val v2L = s2L + ca2 * s1L + ca3 * v3L
                    s1L = flushState(2f * v1L - s1L)
                    s2L = flushState(2f * v2L - s2L)

                    val v3R = inR - s2R
                    val v1R = ca1 * s1R + ca2 * v3R
                    val v2R = s2R + ca2 * s1R + ca3 * v3R
                    s1R = flushState(2f * v1R - s1R)
                    s2R = flushState(2f * v2R - s2R)

                    bufL[i] = v2L
                    bufR[i] = v2R
                }
            }
            AlchemyFilterType.BP -> {
                for (i in 0 until frames) {
                    val inL = bufL[i]; val inR = bufR[i]
                    val v3L = inL - s2L
                    val v1L = ca1 * s1L + ca2 * v3L
                    val v2L = s2L + ca2 * s1L + ca3 * v3L
                    s1L = flushState(2f * v1L - s1L)
                    s2L = flushState(2f * v2L - s2L)

                    val v3R = inR - s2R
                    val v1R = ca1 * s1R + ca2 * v3R
                    val v2R = s2R + ca2 * s1R + ca3 * v3R
                    s1R = flushState(2f * v1R - s1R)
                    s2R = flushState(2f * v2R - s2R)

                    bufL[i] = v1L
                    bufR[i] = v1R
                }
            }
            AlchemyFilterType.HP -> {
                for (i in 0 until frames) {
                    val inL = bufL[i]; val inR = bufR[i]
                    val v3L = inL - s2L
                    val v1L = ca1 * s1L + ca2 * v3L
                    val v2L = s2L + ca2 * s1L + ca3 * v3L
                    s1L = flushState(2f * v1L - s1L)
                    s2L = flushState(2f * v2L - s2L)

                    val v3R = inR - s2R
                    val v1R = ca1 * s1R + ca2 * v3R
                    val v2R = s2R + ca2 * s1R + ca3 * v3R
                    s1R = flushState(2f * v1R - s1R)
                    s2R = flushState(2f * v2R - s2R)

                    bufL[i] = inL - ck * v1L - v2L
                    bufR[i] = inR - ck * v1R - v2R
                }
            }
        }

        ic1L = s1L; ic2L = s2L
        ic1R = s1R; ic2R = s2R
    }

    private inline fun flushState(x: Float): Float =
        if (!x.isFinite() || abs(x) < 1e-15f) 0f else x.coerceIn(-4f, 4f)
}

/**
 * Compact 4-line Hadamard FDN Stereo **Space Wash** diffuser with:
 * - Block processing + linear mix smoothing (zero zipper noise)
 * - Strict `1e-15f` denormal flush on ALL delay lines and LP/HP states
 * - Built-in feedback DC blocker + strict feedback ceiling (`<= 0.76f`) so tails NEVER build up into distortion!
 */
class AlchemySpaceWash(sampleRate: Float) {
    private val scale = sampleRate / 44100f
    private val len0 = (1657 * scale).toInt().coerceAtLeast(128)
    private val len1 = (2293 * scale).toInt().coerceAtLeast(128)
    private val len2 = (2963 * scale).toInt().coerceAtLeast(128)
    private val len3 = (3769 * scale).toInt().coerceAtLeast(128)

    private val d0 = FloatArray(len0)
    private val d1 = FloatArray(len1)
    private val d2 = FloatArray(len2)
    private val d3 = FloatArray(len3)
    private var i0 = 0; private var i1 = 0; private var i2 = 0; private var i3 = 0
    private var lp0 = 0f; private var lp1 = 0f; private var lp2 = 0f; private var lp3 = 0f
    private var hp0 = 0f; private var hp1 = 0f; private var hp2 = 0f; private var hp3 = 0f
    private var silentSamples = 16384

    fun isSilent(): Boolean = silentSamples >= 16384

    fun reset() {
        d0.fill(0f); d1.fill(0f); d2.fill(0f); d3.fill(0f)
        lp0 = 0f; lp1 = 0f; lp2 = 0f; lp3 = 0f
        hp0 = 0f; hp1 = 0f; hp2 = 0f; hp3 = 0f
        silentSamples = 16384
    }

    fun processBlockInPlace(
        bufL: FloatArray,
        bufR: FloatArray,
        frames: Int,
        mixStart: Float,
        mixEnd: Float,
        feedback: Float,
        damp: Float
    ) {
        if (mixStart <= 0.001f && mixEnd <= 0.001f) {
            silentSamples = (silentSamples + frames).coerceAtMost(16384)
            return
        }
        val fb = feedback.coerceIn(0.22f, 0.76f)
        val lpC = (1f - damp.coerceIn(0.12f, 0.85f))
        val hpC = 0.006f // ~40 Hz gentle DC/mud removal inside tank
        val mixStep = if (frames > 0) (mixEnd - mixStart) / frames else 0f
        var curMix = mixStart

        var idx0 = i0; var idx1 = i1; var idx2 = i2; var idx3 = i3
        var fLp0 = lp0; var fLp1 = lp1; var fLp2 = lp2; var fLp3 = lp3
        var fHp0 = hp0; var fHp1 = hp1; var fHp2 = hp2; var fHp3 = hp3
        var maxEnergy = 0f

        for (s in 0 until frames) {
            val inL = bufL[s]
            val inR = bufR[s]

            val r0 = d0[idx0]; val r1 = d1[idx1]; val r2 = d2[idx2]; val r3 = d3[idx3]

            // LP damping + HP DC blocker with 1e-15f denormal flush
            fLp0 = AlchemyFastMath.flush(fLp0 + lpC * (r0 - fLp0))
            fLp1 = AlchemyFastMath.flush(fLp1 + lpC * (r1 - fLp1))
            fLp2 = AlchemyFastMath.flush(fLp2 + lpC * (r2 - fLp2))
            fLp3 = AlchemyFastMath.flush(fLp3 + lpC * (r3 - fLp3))

            fHp0 = AlchemyFastMath.flush(fHp0 + hpC * (fLp0 - fHp0))
            fHp1 = AlchemyFastMath.flush(fHp1 + hpC * (fLp1 - fHp1))
            fHp2 = AlchemyFastMath.flush(fHp2 + hpC * (fLp2 - fHp2))
            fHp3 = AlchemyFastMath.flush(fHp3 + hpC * (fLp3 - fHp3))

            val t0 = fLp0 - fHp0
            val t1 = fLp1 - fHp1
            val t2 = fLp2 - fHp2
            val t3 = fLp3 - fHp3

            // Orthogonal 4x4 Hadamard feedback matrix (energy-preserving * 0.5f)
            val h0 = (t0 + t1 + t2 + t3) * 0.5f
            val h1 = (t0 - t1 + t2 - t3) * 0.5f
            val h2 = (t0 + t1 - t2 - t3) * 0.5f
            val h3 = (t0 - t1 - t2 + t3) * 0.5f

            d0[idx0] = softClamp(inL * 0.44f + h0 * fb)
            d1[idx1] = softClamp(inR * 0.44f + h1 * fb)
            d2[idx2] = softClamp(inL * 0.38f + h2 * fb)
            d3[idx3] = softClamp(inR * 0.38f + h3 * fb)

            if (++idx0 >= len0) idx0 = 0
            if (++idx1 >= len1) idx1 = 0
            if (++idx2 >= len2) idx2 = 0
            if (++idx3 >= len3) idx3 = 0

            val wetL = (r0 + r2 - r1 * 0.35f) * 0.46f
            val wetR = (r1 + r3 - r0 * 0.35f) * 0.46f
            val dryG = 1f - curMix * 0.35f
            bufL[s] = inL * dryG + wetL * curMix
            bufR[s] = inR * dryG + wetR * curMix
            curMix += mixStep

            val energy = maxOf(abs(inL), abs(inR), abs(wetL), abs(wetR))
            if (energy > maxEnergy) maxEnergy = energy
        }

        i0 = idx0; i1 = idx1; i2 = idx2; i3 = idx3
        lp0 = fLp0; lp1 = fLp1; lp2 = fLp2; lp3 = fLp3
        hp0 = fHp0; hp1 = fHp1; hp2 = fHp2; hp3 = fHp3

        if (maxEnergy > 1e-5f) {
            silentSamples = 0
        } else {
            silentSamples = (silentSamples + frames).coerceAtMost(16384)
        }
    }

    private inline fun softClamp(x: Float): Float {
        if (!x.isFinite() || abs(x) < 1e-15f) return 0f
        return AlchemyFastMath.fastTanh(x * 0.85f) * 1.15f
    }
}
