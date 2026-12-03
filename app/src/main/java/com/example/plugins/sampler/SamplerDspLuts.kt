package com.example.plugins.sampler

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pre-computed Zero-Allocation DSP Lookup Tables (LUTs) & math helpers for the Universal Sampler Core.
 *
 * All tables are allocated ONCE at class initialization and read via lock-free, branch-light
 * linear interpolation inside the real-time audio callback (zero heap allocations, zero libm
 * `sin`/`cos`/`exp`/`pow` calls per sample).
 */
object SamplerDspLuts {

    // -------------------------------------------------------------------------
    // 1. Equal-Power Crossfade LUT (1025 points over [0.0, 1.0])
    //    in(t) = sin(t * PI/2), out(t) = cos(t * PI/2) => in(t)^2 + out(t)^2 == 1.0
    // -------------------------------------------------------------------------
    private const val XFADE_SIZE = 1024
    private val EQUAL_POWER_IN = FloatArray(XFADE_SIZE + 1) { i ->
        sin((i.toDouble() / XFADE_SIZE) * (PI * 0.5)).toFloat()
    }
    private val EQUAL_POWER_OUT = FloatArray(XFADE_SIZE + 1) { i ->
        cos((i.toDouble() / XFADE_SIZE) * (PI * 0.5)).toFloat()
    }

    /** Equal-power fade-in gain for t in [0f, 1f]: 0 -> 0.0, 0.5 -> 0.7071 (-3 dB), 1 -> 1.0. */
    fun equalPowerIn(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        val scaled = t * XFADE_SIZE
        val idx = scaled.toInt()
        val frac = scaled - idx
        val a = EQUAL_POWER_IN[idx]
        return a + (EQUAL_POWER_IN[idx + 1] - a) * frac
    }

    /** Equal-power fade-out gain for t in [0f, 1f]: 0 -> 1.0, 0.5 -> 0.7071 (-3 dB), 1 -> 0.0. */
    fun equalPowerOut(t: Float): Float {
        if (t <= 0f) return 1f
        if (t >= 1f) return 0f
        val scaled = t * XFADE_SIZE
        val idx = scaled.toInt()
        val frac = scaled - idx
        val a = EQUAL_POWER_OUT[idx]
        return a + (EQUAL_POWER_OUT[idx + 1] - a) * frac
    }

    /**
     * Evaluates a trapezoidal fade-in / fade-out crossfade window for [value] (e.g. velocity, key, CC).
     * Returns a multiplier in [0f, 1f]. Disabled bounds (< 0) contribute gain 1.0.
     */
    fun evaluateCrossfadeWindow(
        value: Float,
        inLo: Int,
        inHi: Int,
        outLo: Int,
        outHi: Int,
        equalPower: Boolean
    ): Float {
        var gain = 1.0f
        if (inLo >= 0 && inHi > inLo) {
            if (value <= inLo.toFloat()) return 0f
            if (value < inHi.toFloat()) {
                val t = (value - inLo.toFloat()) / (inHi - inLo).toFloat()
                gain *= if (equalPower) equalPowerIn(t) else t
            }
        }
        if (outLo >= 0 && outHi > outLo) {
            if (value >= outHi.toFloat()) return 0f
            if (value > outLo.toFloat()) {
                val t = (value - outLo.toFloat()) / (outHi - outLo).toFloat()
                gain *= if (equalPower) equalPowerOut(t) else (1.0f - t)
            }
        }
        return gain
    }

    // -------------------------------------------------------------------------
    // 2. -3 dB Constant-Power Pan Law LUT (1025 points over pan in [-1.0, +1.0])
    //    pan = -1.0 -> (1.0, 0.0)
    //    pan =  0.0 -> (0.70710678, 0.70710678)  [exact -3.01 dB center law]
    //    pan = +1.0 -> (0.0, 1.0)
    // -------------------------------------------------------------------------
    private const val PAN_SIZE = 1024
    private val PAN_L_LUT = FloatArray(PAN_SIZE + 1) { i ->
        val norm = i.toDouble() / PAN_SIZE // 0..1
        cos(norm * (PI * 0.5)).toFloat()
    }
    private val PAN_R_LUT = FloatArray(PAN_SIZE + 1) { i ->
        val norm = i.toDouble() / PAN_SIZE // 0..1
        sin(norm * (PI * 0.5)).toFloat()
    }

    /** Left channel gain under strict -3 dB constant-power pan law for pan in [-1f, +1f]. */
    fun panGainL(pan: Float): Float {
        val norm = (pan.coerceIn(-1f, 1f) + 1f) * 0.5f
        val scaled = norm * PAN_SIZE
        val idx = scaled.toInt().coerceIn(0, PAN_SIZE - 1)
        val frac = scaled - idx
        val a = PAN_L_LUT[idx]
        return a + (PAN_L_LUT[idx + 1] - a) * frac
    }

    /** Right channel gain under strict -3 dB constant-power pan law for pan in [-1f, +1f]. */
    fun panGainR(pan: Float): Float {
        val norm = (pan.coerceIn(-1f, 1f) + 1f) * 0.5f
        val scaled = norm * PAN_SIZE
        val idx = scaled.toInt().coerceIn(0, PAN_SIZE - 1)
        val frac = scaled - idx
        val a = PAN_R_LUT[idx]
        return a + (PAN_R_LUT[idx + 1] - a) * frac
    }

    // -------------------------------------------------------------------------
    // 3. Exponential Envelope Shaping LUTs (1025 points over [0.0, 1.0])
    //    - EXP_DECAY_LUT: natural concave analog decay from 1.0 -> 0.0 (-60 dB curve)
    //    - EXP_ATTACK_LUT: natural convex snappy attack from 0.0 -> 1.0
    // -------------------------------------------------------------------------
    private const val ENV_SIZE = 1024
    private val EXP_DECAY_LUT = FloatArray(ENV_SIZE + 1) { i ->
        if (i >= ENV_SIZE) 0f
        else {
            val t = i.toDouble() / ENV_SIZE
            // Normalized e^(-6.907755 * t) mapped cleanly so f(0)=1, f(1)=0
            val raw = kotlin.math.exp(-6.907755278982137 * t)
            ((raw - 0.001) / 0.999).coerceIn(0.0, 1.0).toFloat()
        }
    }
    private val EXP_ATTACK_LUT = FloatArray(ENV_SIZE + 1) { i ->
        if (i <= 0) 0f
        else if (i >= ENV_SIZE) 1f
        else {
            val t = i.toDouble() / ENV_SIZE
            // Snappy convex rise: (1 - e^(-4.2 * t)) / (1 - e^(-4.2))
            val denom = 1.0 - kotlin.math.exp(-4.2)
            ((1.0 - kotlin.math.exp(-4.2 * t)) / denom).coerceIn(0.0, 1.0).toFloat()
        }
    }

    /** Evaluates pre-computed exponential decay curve (1.0 at t=0 -> 0.0 at t=1). */
    fun expDecayCurve(t: Float): Float {
        if (t <= 0f) return 1f
        if (t >= 1f) return 0f
        val scaled = t * ENV_SIZE
        val idx = scaled.toInt()
        val frac = scaled - idx
        val a = EXP_DECAY_LUT[idx]
        return a + (EXP_DECAY_LUT[idx + 1] - a) * frac
    }

    /** Evaluates pre-computed convex attack curve (0.0 at t=0 -> 1.0 at t=1). */
    fun expAttackCurve(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        val scaled = t * ENV_SIZE
        val idx = scaled.toInt()
        val frac = scaled - idx
        val a = EXP_ATTACK_LUT[idx]
        return a + (EXP_ATTACK_LUT[idx + 1] - a) * frac
    }

    // -------------------------------------------------------------------------
    // 4. dB-to-Linear LUT (-96.0 dB .. +24.0 dB, 0.05 dB step -> 2401 entries)
    // -------------------------------------------------------------------------
    private const val DB_MIN = -96.0f
    private const val DB_MAX = 24.0f
    private const val DB_STEP_INV = 20.0f // 1 / 0.05 dB
    private const val DB_SIZE = 2400
    private val DB_TO_LIN_LUT = FloatArray(DB_SIZE + 1) { i ->
        val db = DB_MIN + i * 0.05
        10.0.pow(db / 20.0).toFloat()
    }

    /** Zero-allocation LUT dB-to-linear conversion accurate to < 0.02%. */
    fun dbToLinearFast(db: Float): Float {
        if (db <= DB_MIN) return 0f
        if (db >= DB_MAX) return DB_TO_LIN_LUT[DB_SIZE]
        val scaled = (db - DB_MIN) * DB_STEP_INV
        val idx = scaled.toInt().coerceIn(0, DB_SIZE - 1)
        val frac = scaled - idx
        val a = DB_TO_LIN_LUT[idx]
        return a + (DB_TO_LIN_LUT[idx + 1] - a) * frac
    }

    // -------------------------------------------------------------------------
    // 5. Cents-to-Frequency-Ratio LUT (1201 entries over [0, 1200] cents + exact octave shift)
    // -------------------------------------------------------------------------
    private const val CENTS_OCTAVE_SIZE = 1200
    private val CENTS_OCTAVE_LUT = FloatArray(CENTS_OCTAVE_SIZE + 1) { i ->
        2.0.pow(i.toDouble() / 1200.0).toFloat()
    }

    /** Zero-allocation pitch ratio for any offset in cents (e.g., -7200..+7200 cents). */
    fun centsToRatioFast(cents: Float): Float {
        if (abs(cents) < 1e-4f) return 1.0f
        val clamped = cents.coerceIn(-9600f, 9600f)
        val octaves = floor((clamped / 1200.0f).toDouble()).toInt()
        val remCents = clamped - octaves * 1200.0f // in [0, 1200)
        val idx = remCents.toInt().coerceIn(0, CENTS_OCTAVE_SIZE - 1)
        val frac = remCents - idx
        val a = CENTS_OCTAVE_LUT[idx]
        val ratioInOctave = a + (CENTS_OCTAVE_LUT[idx + 1] - a) * frac
        // Exact IEEE-754 power-of-two exponent multiplication
        val octScale = Float.fromBits((octaves + 127) shl 23)
        return ratioInOctave * octScale
    }

    // -------------------------------------------------------------------------
    // 6. Velocity Curve LUTs (128 entries for MIDI velocity 0..127)
    // -------------------------------------------------------------------------
    private val VEL_SOFT_LUT = FloatArray(128) { v ->
        (v / 127.0).coerceAtLeast(0.01).pow(0.65).toFloat()
    }
    private val VEL_LIN_LUT = FloatArray(128) { v ->
        (v / 127.0).coerceAtLeast(0.01).toFloat()
    }
    private val VEL_HARD_LUT = FloatArray(128) { v ->
        (v / 127.0).coerceAtLeast(0.01).pow(1.65).toFloat()
    }

    /** Fast LUT lookup for MIDI velocity (0..127) with curveIndex 0=Soft, 1=Linear, 2=Hard. */
    fun velocityCurveFast(vel127: Int, curveIndex: Int): Float {
        val v = vel127.coerceIn(0, 127)
        return when (curveIndex) {
            0 -> VEL_SOFT_LUT[v]
            2 -> VEL_HARD_LUT[v]
            else -> VEL_LIN_LUT[v]
        }
    }

    // -------------------------------------------------------------------------
    // 7. Cutoff Normalized-to-Hz LUT (257 entries over [0.0, 1.0] -> 40 Hz .. 20,000 Hz)
    // -------------------------------------------------------------------------
    private const val CUTOFF_SIZE = 256
    private val CUTOFF_LUT = FloatArray(CUTOFF_SIZE + 1) { i ->
        val norm = i.toDouble() / CUTOFF_SIZE
        (80.0 * 250.0.pow(norm)).toFloat()
    }

    fun normalizedToCutoffHzFast(norm: Float): Float {
        val c = norm.coerceIn(0f, 1f)
        val scaled = c * CUTOFF_SIZE
        val idx = scaled.toInt().coerceIn(0, CUTOFF_SIZE - 1)
        val frac = scaled - idx
        val a = CUTOFF_LUT[idx]
        return a + (CUTOFF_LUT[idx + 1] - a) * frac
    }
}

/**
 * Allocation-free XorShift32 PRNG for Round-Robin randomization, `lorand`/`hirand`,
 * `pitch_random`, `amp_random`, and `offset_random` inside the RT audio thread.
 */
class FastXorShift32(seed: Int = 0x5A17C3E9) {
    private var state: Int = if (seed == 0) 0x5A17C3E9 else seed

    fun nextIntRaw(): Int {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return x
    }

    /** Uniform float in [0.0f, 1.0f). */
    fun nextFloat01(): Float = ((nextIntRaw() ushr 8) * (1.0f / 16777216.0f))

    /** Uniform float in [-1.0f, +1.0f). */
    fun nextSigned(): Float = nextFloat01() * 2.0f - 1.0f

    /** Uniform integer in [0, bound). */
    fun nextInt(bound: Int): Int {
        if (bound <= 1) return 0
        return (nextIntRaw() and 0x7FFFFFFF) % bound
    }
}
