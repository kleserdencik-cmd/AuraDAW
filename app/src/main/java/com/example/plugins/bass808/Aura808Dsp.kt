package com.example.plugins.bass808

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Lock-free, strictly zero-allocation telemetry & triggered oscilloscope bus
 * shared between [Aura808Instance] (audio thread) and [Aura808OscilloscopeCanvas] (Compose UI).
 */
object Aura808ScopeBus {
    const val SCOPE_POINTS = 128
    private val buffer = FloatArray(SCOPE_POINTS)
    private val revision = AtomicInteger(0)

    @Volatile var peakLevel: Float = 0f
        private set
    @Volatile var clipIntensity: Float = 0f
        private set
    @Volatile var liveFreqHz: Float = 0f
        private set
    @Volatile var pitchEnvActive: Float = 0f
        private set
    @Volatile var ampEnvLevel: Float = 0f
        private set

    fun pushFromBlock(
        monoBlock: FloatArray,
        frames: Int,
        freqHz: Float,
        pitchEnvNorm: Float,
        ampEnv: Float,
        clipAmt: Float
    ) {
        if (frames <= 0) return
        // Rising zero-crossing trigger for stable sub-bass waveform display
        var start = 0
        val searchLimit = (frames - SCOPE_POINTS).coerceAtLeast(0)
        for (i in 1 until searchLimit) {
            if (monoBlock[i - 1] <= 0f && monoBlock[i] > 0f) {
                start = i
                break
            }
        }
        var peak = 0f
        val step = if (frames - start >= SCOPE_POINTS * 2) 2 else 1
        for (i in 0 until SCOPE_POINTS) {
            val idx = (start + i * step).coerceAtMost(frames - 1)
            val s = monoBlock[idx]
            val clean = if (s.isFinite()) s.coerceIn(-1.2f, 1.2f) else 0f
            buffer[i] = clean
            val a = abs(clean)
            if (a > peak) peak = a
        }
        peakLevel = peakLevel * 0.65f + peak * 0.35f
        clipIntensity = (clipIntensity * 0.72f + clipAmt.coerceIn(0f, 1f) * 0.28f)
        liveFreqHz = freqHz
        pitchEnvActive = pitchEnvNorm
        ampEnvLevel = ampEnv
        revision.incrementAndGet()
    }

    fun readInto(dst: FloatArray): Int {
        val n = minOf(dst.size, SCOPE_POINTS)
        for (i in 0 until n) {
            dst[i] = buffer[i]
        }
        return revision.get()
    }
}

/**
 * Pure zero-allocation DSP math for Aura808 Sub waveforms, Transient Click,
 * Split-Band 7-mode Distortion, ZDF SVF Filter, 65Hz Punch EQ, and Output Clipper.
 */
object Aura808Math {
    const val TWO_PI = (2.0 * PI).toFloat()
    const val TWO_PI_D = 2.0 * PI

    /**
     * Phase-accurate 808 Sub waveform evaluator (`phase` in `[0.0, 1.0)`).
     * Guarantees exact zero crossing at phase = 0.0 so retriggered kicks hit identically.
     */
    fun evalSubWave(wave: Aura808Wave, phase: Double): Float {
        val p = (phase - floor(phase)).toFloat()
        return when (wave) {
            Aura808Wave.SINE -> com.example.audio.FastDspMath.fastSin01(p)
            Aura808Wave.TRIANGLE -> {
                when {
                    p < 0.25f -> p * 4f
                    p < 0.75f -> 2f - p * 4f
                    else -> p * 4f - 4f
                }
            }
            Aura808Wave.SAT_SINE -> {
                val s = com.example.audio.FastDspMath.fastSin01(p)
                val s3 = com.example.audio.FastDspMath.fastSin01(p * 3f) * 0.14f
                com.example.audio.FastDspMath.fastTanh(s * 1.45f + s3) * 1.08f
            }
            Aura808Wave.SQUARE_SUB -> {
                val s = com.example.audio.FastDspMath.fastSin01(p)
                val softSq = com.example.audio.FastDspMath.fastTanh(s * 3.8f)
                s * 0.62f + softSq * 0.42f
            }
        }
    }

    /**
     * Transparent soft-knee limiter: 100% linear below 0.85, smooth safety knee above 0.85.
     */
    fun softLimit(x: Float): Float = com.example.audio.FastDspMath.softKneeLimit085(x)
}

/**
 * Procedural zero-allocation transient/click generator for Kick 3 / SubLab XL style punch.
 */
class Aura808ClickEngine(private val sampleRate: Float) {
    private val invSr = 1f / sampleRate.coerceAtLeast(8000f)
    private var active = false
    private var env = 0f
    private var decayMul = 0.99f
    private var phase = 0.0
    private var sweepFreq = 2400f
    private var endFreq = 320f
    private var sweepDecayMul = 0.98f
    private var rngState: Int = 0x5A17C391

    // Simple 1-pole HPF & 2-pole SVF bandpass/lowpass for transient tone shaping
    private var hpPrevIn = 0f
    private var hpPrevOut = 0f
    private var svfIc1 = 0f
    private var svfIc2 = 0f
    private var cachedToneNorm = -1f
    private var cachedClickTypeOrd = -1
    private var svfA1 = 0.5f
    private var svfA2 = 0.1f
    private var svfA3 = 0.02f

    fun trigger(type: Aura808ClickType, decayMs: Float, pitchSt: Float) {
        if (type == Aura808ClickType.OFF) {
            active = false
            env = 0f
            return
        }
        active = true
        env = 1f
        phase = 0.0
        hpPrevIn = 0f
        hpPrevOut = 0f
        svfIc1 = 0f
        svfIc2 = 0f
        // Deterministic seed per trigger for repeatable kick punch!
        rngState = 0x5A17C391

        val pitchRatio = 2.0.pow(pitchSt / 12.0).toFloat()
        val decSec = (decayMs.coerceIn(2f, 80f) * 0.001f)
        // Reach -60 dB at decSec
        decayMul = exp(-6.907755f / (decSec * sampleRate).coerceAtLeast(8f))

        when (type) {
            Aura808ClickType.TAPE_TICK -> {
                sweepFreq = 3200f * pitchRatio
                endFreq = 420f * pitchRatio
                sweepDecayMul = exp(-6.0f / (0.0045f * sampleRate).coerceAtLeast(4f))
            }
            Aura808ClickType.ANALOG_SNAP -> {
                sweepFreq = 4600f * pitchRatio
                endFreq = 260f * pitchRatio
                sweepDecayMul = exp(-6.0f / (0.006f * sampleRate).coerceAtLeast(4f))
            }
            Aura808ClickType.WOOD_KNOCK -> {
                sweepFreq = 1650f * pitchRatio
                endFreq = 520f * pitchRatio
                sweepDecayMul = exp(-5.0f / (0.011f * sampleRate).coerceAtLeast(6f))
            }
            Aura808ClickType.LASER_ZAP -> {
                sweepFreq = 8200f * pitchRatio
                endFreq = 190f * pitchRatio
                sweepDecayMul = exp(-4.8f / ((decSec * 0.85f) * sampleRate).coerceAtLeast(8f))
            }
            Aura808ClickType.PHONK_CRUNCH -> {
                sweepFreq = 2600f * pitchRatio
                endFreq = 340f * pitchRatio
                sweepDecayMul = exp(-5.5f / (0.008f * sampleRate).coerceAtLeast(5f))
            }
            Aura808ClickType.NOISE_BURST -> {
                sweepFreq = 3600f * pitchRatio
                endFreq = 1200f * pitchRatio
                sweepDecayMul = exp(-4.0f / (0.007f * sampleRate).coerceAtLeast(5f))
            }
            Aura808ClickType.OFF -> {
                active = false
            }
        }
    }

    fun reset() {
        active = false
        env = 0f
        svfIc1 = 0f
        svfIc2 = 0f
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x.toFloat() / 2147483648f)
    }

    fun nextSample(type: Aura808ClickType, toneNorm: Float): Float {
        if (!active || type == Aura808ClickType.OFF) return 0f
        val curEnv = env
        env *= decayMul
        if (env < com.example.audio.FastDspMath.VOICE_KILL_EPS) {
            active = false
            env = 0f
            return 0f
        }

        // Exponential frequency drop for click body
        sweepFreq = endFreq + (sweepFreq - endFreq) * sweepDecayMul
        val freqClamped = sweepFreq.coerceIn(60f, sampleRate * 0.44f)
        phase += freqClamped * invSr
        if (phase >= 1.0) phase -= floor(phase)
        val pF = phase.toFloat()
        val osc = com.example.audio.FastDspMath.fastSin01(pF)
        val n = nextNoise()

        val raw = when (type) {
            Aura808ClickType.TAPE_TICK -> {
                val impulse = if (curEnv > 0.72f) (curEnv - 0.72f) * 3.2f else 0f
                (osc * 0.65f + n * 0.35f + impulse * 0.55f) * curEnv
            }
            Aura808ClickType.ANALOG_SNAP -> {
                val snap = com.example.audio.FastDspMath.fastTanh(osc * 2.4f + n * 0.65f)
                snap * curEnv
            }
            Aura808ClickType.WOOD_KNOCK -> {
                val harm = com.example.audio.FastDspMath.fastSin01(pF * 2.71f) * 0.38f
                (osc * 0.78f + harm + n * 0.16f) * curEnv
            }
            Aura808ClickType.LASER_ZAP -> {
                val zap = com.example.audio.FastDspMath.fastTanh(osc * 2.1f)
                zap * curEnv
            }
            Aura808ClickType.PHONK_CRUNCH -> {
                val mixed = (osc * 0.65f + n * 0.85f) * 3.4f
                mixed.coerceIn(-1f, 1f) * curEnv * 0.85f
            }
            Aura808ClickType.NOISE_BURST -> {
                (n * 0.85f + osc * 0.25f) * curEnv
            }
            Aura808ClickType.OFF -> 0f
        }

        // Remove sub rumble from click so it never muddies the 808 fundamental (HPF ~240 Hz)
        val hpOut = 0.965f * (hpPrevOut + raw - hpPrevIn)
        hpPrevIn = raw
        hpPrevOut = hpOut

        // Tone SVF low-pass/bandpass coloration (cached coeffs — zero per-sample tan!)
        if (abs(toneNorm - cachedToneNorm) > 0.002f || type.ordinal != cachedClickTypeOrd) {
            cachedToneNorm = toneNorm
            cachedClickTypeOrd = type.ordinal
            val cutoffHz = Aura808Params.clickToneNormToHz(toneNorm).coerceIn(260f, sampleRate * 0.44f)
            val g = com.example.audio.FastDspMath.fastTan(com.example.audio.FastDspMath.PI_F * cutoffHz * invSr).coerceIn(0.01f, 4.5f)
            val k = if (type == Aura808ClickType.WOOD_KNOCK) 0.55f else 1.25f
            svfA1 = 1f / (1f + g * (g + k))
            svfA2 = g * svfA1
            svfA3 = g * svfA2
        }
        val v3 = hpOut - svfIc2
        val v1 = svfA1 * svfIc1 + svfA2 * v3
        val v2 = svfIc2 + svfA2 * svfIc1 + svfA3 * v3
        svfIc1 = com.example.audio.FastDspMath.flushDenormal(2f * v1 - svfIc1)
        svfIc2 = com.example.audio.FastDspMath.flushDenormal(2f * v2 - svfIc2)

        return if (type == Aura808ClickType.WOOD_KNOCK || type == Aura808ClickType.NOISE_BURST) {
            (v2 * 0.65f + v1 * 0.45f)
        } else {
            v2
        }
    }
}

/**
 * Zero-allocation Split-Band 7-mode Distortion & Saturation stage.
 * Splits below [subProtectHz] to keep fundamental bass solid and mono-punchy while saturating
 * upper harmonics, OR processes full spectrum when Sub Protect is OFF (for Blown Out of Mix!).
 */
class Aura808DistortionStage(private val sampleRate: Float) {
    private val invSr = 1f / sampleRate.coerceAtLeast(8000f)
    private var subLpState = 0f
    private var toneLpState = 0f
    private var dcPrevIn = 0f
    private var dcPrevOut = 0f
    private var crushCounter = 0f
    private var crushHold = 0f

    // Cached crossover & tone LP alphas (zero per-sample exp!)
    private var cachedSubProtectNorm = -1f
    private var cachedSubAlpha = 0f
    private var cachedSubEnabled = false
    private var cachedToneNorm = -1f
    private var cachedToneAlpha = 0.5f

    fun reset() {
        subLpState = 0f
        toneLpState = 0f
        dcPrevIn = 0f
        dcPrevOut = 0f
        crushCounter = 0f
        crushHold = 0f
    }

    fun process(
        input: Float,
        mode: Aura808DriveMode,
        drive: Float,
        toneNorm: Float,
        mix: Float,
        subProtectNorm: Float
    ): Float {
        if (drive <= 0.001f || mix <= 0.001f) return input

        if (abs(subProtectNorm - cachedSubProtectNorm) > 0.002f) {
            cachedSubProtectNorm = subProtectNorm
            val splitHz = Aura808Params.subProtectNormToHz(subProtectNorm)
            cachedSubEnabled = splitHz > 0f
            cachedSubAlpha = if (cachedSubEnabled) {
                (1f - com.example.audio.FastDspMath.fastExp(-Aura808Math.TWO_PI * splitHz * invSr)).coerceIn(0.0005f, 0.9f)
            } else {
                0f
            }
        }

        val cleanSub: Float
        val toDistort: Float
        if (cachedSubEnabled) {
            subLpState = com.example.audio.FastDspMath.flushDenormal(subLpState + cachedSubAlpha * (input - subLpState))
            cleanSub = subLpState
            toDistort = input - cleanSub
        } else {
            cleanSub = 0f
            toDistort = input
        }

        val d = drive.coerceIn(0f, 1f)
        val shaped: Float = when (mode) {
            Aura808DriveMode.TUBE_WARM -> {
                val g = 1f + d * 8.5f
                val bias = 0.14f * d
                val y = com.example.audio.FastDspMath.fastTanh(toDistort * g + bias) - com.example.audio.FastDspMath.fastTanh(bias)
                y * (1f / (1f + d * 0.25f))
            }
            Aura808DriveMode.SOFT_CLIP -> {
                val g = 1f + d * 12f
                val x = toDistort * g
                (x / (1f + abs(x))) * 1.18f
            }
            Aura808DriveMode.HARD_CLIP -> {
                val g = 1f + d * 18f
                val x = toDistort * g
                x.coerceIn(-0.92f, 0.92f) * 0.96f
            }
            Aura808DriveMode.OVERDRIVE -> {
                val g = 1f + d * 24f
                val x = toDistort * g
                val pos = if (x >= 0f) com.example.audio.FastDspMath.fastTanh(x * 1.35f) else (x / (1f + abs(x) * 0.72f)).coerceIn(-0.88f, 0.88f)
                pos * 1.05f
            }
            Aura808DriveMode.WAVEFOLD -> {
                val g = 1f + d * 7.5f
                val x = toDistort * g
                val folded = com.example.audio.FastDspMath.fastSinRad(x * 1.5707964f)
                folded * 0.72f + com.example.audio.FastDspMath.fastTanh(x) * 0.35f
            }
            Aura808DriveMode.BIT_CRUSH -> {
                val step = 1f + d * 15f
                crushCounter += 1f
                if (crushCounter >= step) {
                    crushCounter -= step
                    val levels = (36f - d * 30f).coerceAtLeast(4f)
                    val pre = com.example.audio.FastDspMath.fastTanh(toDistort * (1f + d * 5f))
                    crushHold = (floor(pre * levels + 0.5f) / levels)
                }
                crushHold * 1.05f
            }
            Aura808DriveMode.BLOWN_OUT -> {
                val g = 1.6f + d * 38f
                val x = toDistort * g + 0.22f * d
                val hard = x.coerceIn(-1.15f, 1.05f)
                val rectified = com.example.audio.FastDspMath.fastTanh(hard * 2.1f)
                val grit = com.example.audio.FastDspMath.fastSinRad(hard * 2.3f) * 0.22f * d
                (rectified + grit).coerceIn(-1.05f, 1.05f)
            }
        }

        // Remove any DC offset introduced by asymmetric saturation
        val dcOut = com.example.audio.FastDspMath.flushDenormal(shaped - dcPrevIn + 0.9965f * dcPrevOut)
        dcPrevIn = shaped
        dcPrevOut = dcOut

        // Post-drive tone lowpass filter (cached alpha — zero per-sample exp!)
        if (abs(toneNorm - cachedToneNorm) > 0.002f) {
            cachedToneNorm = toneNorm
            val toneHz = Aura808Params.driveToneNormToHz(toneNorm).coerceIn(180f, sampleRate * 0.44f)
            cachedToneAlpha = (1f - com.example.audio.FastDspMath.fastExp(-Aura808Math.TWO_PI * toneHz * invSr)).coerceIn(0.001f, 0.98f)
        }
        toneLpState = com.example.audio.FastDspMath.flushDenormal(toneLpState + cachedToneAlpha * (dcOut - toneLpState))

        val wet = cleanSub + toneLpState
        return input * (1f - mix) + wet * mix
    }
}

/**
 * Zero-allocation ZDF State-Variable Lowpass Filter with cached coefficients & internal resonance stabilization.
 */
class Aura808ZdfLowpass(private val sampleRate: Float) {
    private val invSr = 1f / sampleRate.coerceAtLeast(8000f)
    private var ic1eq = 0f
    private var ic2eq = 0f
    private var cachedCutoffHz = -1f
    private var cachedRes = -1f
    private var a1 = 0.5f
    private var a2 = 0.1f
    private var a3 = 0.02f

    fun reset() {
        ic1eq = 0f
        ic2eq = 0f
    }

    fun process(input: Float, cutoffHz: Float, resonance: Float): Float {
        if (abs(cutoffHz - cachedCutoffHz) > 0.5f || abs(resonance - cachedRes) > 0.002f) {
            cachedCutoffHz = cutoffHz
            cachedRes = resonance
            val fc = cutoffHz.coerceIn(55f, sampleRate * 0.44f)
            val g = com.example.audio.FastDspMath.fastTan(com.example.audio.FastDspMath.PI_F * fc * invSr).coerceIn(0.002f, 4.5f)
            val k = (2f - 1.92f * resonance.coerceIn(0f, 0.88f)).coerceAtLeast(0.12f)
            a1 = 1f / (1f + g * (g + k))
            a2 = g * a1
            a3 = g * a2
        }

        val v3 = input - ic2eq
        val v1 = a1 * ic1eq + a2 * v3
        val v2 = ic2eq + a2 * ic1eq + a3 * v3

        ic1eq = com.example.audio.FastDspMath.flushDenormal(com.example.audio.FastDspMath.fastTanh(2f * v1 - ic1eq) * 1.02f)
        ic2eq = com.example.audio.FastDspMath.flushDenormal((2f * v2 - ic2eq).coerceIn(-4f, 4f))
        return v2
    }
}

/**
 * Zero-allocation 65 Hz chest-punch bell + slight 210 Hz mud control peaking filter.
 */
class Aura808PunchEq(private val sampleRate: Float) {
    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f
    private var lastAmount = -1f

    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f

    fun reset() {
        x1 = 0f
        x2 = 0f
        y1 = 0f
        y2 = 0f
    }

    private fun updateCoeffs(amount: Float) {
        lastAmount = amount
        val gainDb = amount * 6.5f // up to +6.5 dB punch at 64 Hz
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * 64.0 / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * 1.15) // musical Q=1.15

        val a0 = 1.0 + alpha / a
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * cosW0) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * cosW0) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
    }

    fun process(input: Float, amount: Float): Float {
        if (amount <= 0.005f) return input
        if (abs(amount - lastAmount) > 0.004f) {
            updateCoeffs(amount)
        }
        val out = b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = input
        y2 = y1
        y1 = out
        return out
    }
}
