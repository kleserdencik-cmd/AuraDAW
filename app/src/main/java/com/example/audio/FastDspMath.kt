package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Shared strictly zero-allocation fast DSP math utilities for all AuraDAW synthesizers,
 * effects, and the master audio engine.
 *
 * Eliminates expensive per-sample JNI/libm `sin`, `cos`, `tan`, `tanh`, `exp`, and `pow`
 * calls from real-time audio loops while maintaining musical accuracy.
 */
object FastDspMath {
    const val TWO_PI = (2.0 * PI).toFloat()
    const val INV_TWO_PI = (1.0 / (2.0 * PI)).toFloat()
    const val PI_F = PI.toFloat()
    const val DENORMAL_EPS = 1e-15f
    const val VOICE_KILL_EPS = 0.0005f

    private const val SIN_BITS = 12
    private const val SIN_SIZE = 1 shl SIN_BITS // 4096
    private const val SIN_MASK = SIN_SIZE - 1
    private val SIN_LUT = FloatArray(SIN_SIZE + 1) { i ->
        sin(2.0 * PI * i.toDouble() / SIN_SIZE.toDouble()).toFloat()
    }

    private const val MIDI_OFFSET = 24
    private const val MIDI_MAX = 148
    private const val MIDI_SIZE = MIDI_OFFSET + MIDI_MAX + 2
    private val MIDI_FREQ_LUT = FloatArray(MIDI_SIZE) { i ->
        (440.0 * 2.0.pow(((i - MIDI_OFFSET) - 69.0) / 12.0)).toFloat()
    }

    /** Linearly interpolated 4096-pt sine LUT for normalized phase in any range. */
    fun fastSin01(phase01: Float): Float {
        val scaled = phase01 * SIN_SIZE
        val idxFloor = floor(scaled).toInt()
        val frac = scaled - idxFloor
        val i0 = idxFloor and SIN_MASK
        val s0 = SIN_LUT[i0]
        return s0 + (SIN_LUT[i0 + 1] - s0) * frac
    }

    /** Fast sine for radian argument via 4096-pt LUT. */
    fun fastSinRad(rad: Float): Float = fastSin01(rad * INV_TWO_PI)

    /** Fast cosine for radian argument via 4096-pt LUT. */
    fun fastCosRad(rad: Float): Float = fastSin01(rad * INV_TWO_PI + 0.25f)

    /** Fast MIDI note (fractional) to Hz using LUT + 3rd-order Taylor for fractional semitone. */
    fun midiToFreqFast(midi: Float): Float {
        val clamped = midi.coerceIn(-20f, 144f)
        val shifted = clamped + MIDI_OFFSET
        val idx = shifted.toInt().coerceIn(0, MIDI_SIZE - 2)
        val frac = shifted - idx
        val u = frac * 0.057762265f // ln(2) / 12
        val mult = 1f + u * (1f + u * (0.5f + u * 0.16666667f))
        return MIDI_FREQ_LUT[idx] * mult
    }

    /**
     * Fast `2^x` approximation accurate to `< 0.015%` across audio range `[-20, 20]`.
     * Uses exact integer exponent via IEEE-754 float bits + 3rd-order minimax polynomial for `[0, 1)`.
     */
    fun fastPow2(x: Float): Float {
        val clamped = x.coerceIn(-24f, 24f)
        val intPart = floor(clamped).toInt()
        val frac = clamped - intPart
        // Minimax polynomial for 2^frac on [0, 1]: max error ~0.00014
        val poly = 1f + frac * (0.6930321f + frac * (0.24137976f + frac * 0.06558814f))
        val expBits = (intPart + 127) shl 23
        return Float.fromBits(expBits) * poly
    }

    /** Fast `e^x` via `2^(x * log2(e))`. */
    fun fastExp(x: Float): Float = fastPow2(x * 1.442695f)

    /** Strictly monotonic Padé `[3/2]` rational approximation of `tanh(x)`. */
    fun fastTanh(x: Float): Float {
        val c = x.coerceIn(-3f, 3f)
        val x2 = c * c
        return c * (27f + x2) / (27f + 9f * x2)
    }

    /**
     * Fast Padé `[5/4]` rational approximation of `tan(x)` for filter warping `x = PI * fc / sr`.
     * Accurate to `< 0.05%` across `[0, 1.38]` (up to ~0.44 * Nyquist).
     */
    fun fastTan(x: Float): Float {
        val c = x.coerceIn(0.0005f, 1.38f)
        val x2 = c * c
        val num = c * (945f - x2 * (105f - x2))
        val den = 945f - x2 * (420f - 15f * x2)
        return (num / den.coerceAtLeast(1e-4f)).coerceIn(0.0005f, 6.5f)
    }

    /**
     * Transparent soft-knee safety clipper:
     * - **100% linear (`y == x`)** for `|x| <= 0.85f` (zero harmonic coloration on clean mixes!)
     * - Smoothly compresses `(0.85f, ∞)` into `(0.85f, 0.995f)` with continuous 1st derivative.
     */
    fun softKneeLimit085(x: Float): Float {
        val ax = abs(x)
        if (ax <= 0.85f) return x
        val excess = (ax - 0.85f) * 6.896552f // 1 / 0.145
        val limited = 0.85f + 0.145f * fastTanh(excess)
        return if (x >= 0f) limited else -limited
    }

    fun flushDenormal(x: Float): Float = if (abs(x) < DENORMAL_EPS) 0f else x
}
