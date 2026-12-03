package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Clean, zero-allocation real-time stereo DSP processors for AuraDAW's Golden Ten + Noise Gate studio effects.
 * - Strictly ZERO per-block fallback config allocations (uses primitive reads when `extConfig == null`).
 * - Strict `1e-15f` denormal flush on all biquads, delay lines, allpass filters, and envelopes.
 * - Fast inline Pade `tanh` & parabolic `sin01` in hot per-sample loops + control-rate filter coeff updates.
 */

private class CoreStereoBiquad {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f
    private var a1 = 0f; private var a2 = 0f
    private var z1L = 0f; private var z2L = 0f
    private var z1R = 0f; private var z2R = 0f

    fun setBypass() { b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f }

    fun setLowPass(freqHz: Float, q: Float, sr: Int) {
        val w0 = 2.0 * PI * freqHz.coerceIn(25f, sr * 0.45f) / sr
        val alpha = sin(w0) / (2.0 * q.coerceIn(0.4f, 10f))
        val c = cos(w0); val a0 = 1.0 + alpha
        b0 = (((1.0 - c) * 0.5) / a0).toFloat()
        b1 = ((1.0 - c) / a0).toFloat()
        b2 = b0
        a1 = ((-2.0 * c) / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    fun setHighPass(freqHz: Float, q: Float, sr: Int) {
        val w0 = 2.0 * PI * freqHz.coerceIn(20f, sr * 0.45f) / sr
        val alpha = sin(w0) / (2.0 * q.coerceIn(0.4f, 10f))
        val c = cos(w0); val a0 = 1.0 + alpha
        b0 = (((1.0 + c) * 0.5) / a0).toFloat()
        b1 = (-(1.0 + c) / a0).toFloat()
        b2 = b0
        a1 = ((-2.0 * c) / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    fun setPeaking(freqHz: Float, q: Float, gainDb: Float, sr: Int) {
        if (abs(gainDb) < 0.05f) { setBypass(); return }
        val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(25f, sr * 0.45f) / sr
        val alpha = sin(w0) / (2.0 * q.coerceIn(0.25f, 14f))
        val c = cos(w0); val a0 = 1.0 + alpha / a
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * c) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * c) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
    }

    fun setLowShelf(freqHz: Float, q: Float, gainDb: Float, sr: Int) {
        if (abs(gainDb) < 0.05f) { setBypass(); return }
        val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(25f, sr * 0.45f) / sr
        val c = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceIn(0.3f, 4f))
        val sqA = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1.0) + (a - 1.0) * c + sqA
        b0 = ((a * ((a + 1.0) - (a - 1.0) * c + sqA)) / a0).toFloat()
        b1 = ((2.0 * a * ((a - 1.0) - (a + 1.0) * c)) / a0).toFloat()
        b2 = ((a * ((a + 1.0) - (a - 1.0) * c - sqA)) / a0).toFloat()
        a1 = ((-2.0 * ((a - 1.0) + (a + 1.0) * c)) / a0).toFloat()
        a2 = (((a + 1.0) + (a - 1.0) * c - sqA) / a0).toFloat()
    }

    fun setHighShelf(freqHz: Float, q: Float, gainDb: Float, sr: Int) {
        if (abs(gainDb) < 0.05f) { setBypass(); return }
        val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(25f, sr * 0.45f) / sr
        val c = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceIn(0.3f, 4f))
        val sqA = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1.0) - (a - 1.0) * c + sqA
        b0 = ((a * ((a + 1.0) + (a - 1.0) * c + sqA)) / a0).toFloat()
        b1 = ((-2.0 * a * ((a - 1.0) + (a + 1.0) * c)) / a0).toFloat()
        b2 = ((a * ((a + 1.0) + (a - 1.0) * c - sqA)) / a0).toFloat()
        a1 = ((2.0 * ((a - 1.0) - (a + 1.0) * c)) / a0).toFloat()
        a2 = (((a + 1.0) - (a - 1.0) * c - sqA) / a0).toFloat()
    }

    fun processL(x: Float): Float {
        val y = b0 * x + z1L
        z1L = fxFlush(b1 * x - a1 * y + z2L)
        z2L = fxFlush(b2 * x - a2 * y)
        return y
    }

    fun processR(x: Float): Float {
        val y = b0 * x + z1R
        z1R = fxFlush(b1 * x - a1 * y + z2R)
        z2R = fxFlush(b2 * x - a2 * y)
        return y
    }

    fun reset() { z1L = 0f; z2L = 0f; z1R = 0f; z2R = 0f }
}

// ==================== 1. CHANNEL EQ (8-BAND, ZERO-ALLOC) ====================

class ChannelEqProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private val filters = Array(8) { CoreStereoBiquad() }
    private var lastCfgRef: ChannelEqConfig? = null
    private var lastP1 = Float.NaN; private var lastP2 = Float.NaN; private var lastP3 = Float.NaN
    private var activeBandCount = 3
    private var cachedChannelMode = EqChannelMode.STEREO
    private var cachedMasterG = 1f

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? ChannelEqConfig
        if (ext != null) {
            if (lastCfgRef !== ext) {
                lastCfgRef = ext
                val bands = ext.bands
                val n = minOf(bands.size, 8)
                activeBandCount = n
                cachedChannelMode = ext.channelMode
                cachedMasterG = 10f.pow(ext.masterGainDb.coerceIn(-24f, 24f) / 20f)
                for (idx in 0 until n) {
                    val b = bands[idx]
                    if (!b.enabled) { filters[idx].setBypass(); continue }
                    val q = if (ext.gainQCoupling) (b.q * (1f + abs(b.gainDb) * 0.045f)).coerceIn(0.3f, 12f) else b.q
                    when (b.kind) {
                        EqBandKind.HPF -> filters[idx].setHighPass(b.freqHz, q.coerceIn(0.5f, 4f), sampleRate)
                        EqBandKind.LOW_SHELF -> filters[idx].setLowShelf(b.freqHz, q, b.gainDb, sampleRate)
                        EqBandKind.HIGH_SHELF -> filters[idx].setHighShelf(b.freqHz, q, b.gainDb, sampleRate)
                        EqBandKind.LPF -> filters[idx].setLowPass(b.freqHz, q.coerceIn(0.5f, 4f), sampleRate)
                        else -> filters[idx].setPeaking(b.freqHz, q, b.gainDb, sampleRate)
                    }
                }
            }
        } else {
            if (lastCfgRef != null || lastP1 != spec.param1 || lastP2 != spec.param2 || lastP3 != spec.param3) {
                lastCfgRef = null
                lastP1 = spec.param1; lastP2 = spec.param2; lastP3 = spec.param3
                activeBandCount = 3
                cachedChannelMode = EqChannelMode.STEREO
                cachedMasterG = 1f
                filters[0].setLowShelf(120f, 0.7f, (spec.param1 - 0.5f) * 24f, sampleRate)
                filters[1].setPeaking(1000f, 0.9f, (spec.param2 - 0.5f) * 24f, sampleRate)
                filters[2].setHighShelf(6800f, 0.7f, (spec.param3 - 0.5f) * 24f, sampleRate)
            }
        }

        val nBands = activeBandCount
        val masterG = cachedMasterG
        for (i in 0 until frameCount) {
            var l = if (left[i].isFinite()) left[i] else 0f
            var r = if (right[i].isFinite()) right[i] else 0f
            when (cachedChannelMode) {
                EqChannelMode.STEREO -> {
                    for (b in 0 until nBands) {
                        l = filters[b].processL(l)
                        r = filters[b].processR(r)
                    }
                }
                EqChannelMode.MID -> {
                    var mid = (l + r) * 0.5f; val side = (l - r) * 0.5f
                    for (b in 0 until nBands) mid = filters[b].processL(mid)
                    l = mid + side; r = mid - side
                }
                EqChannelMode.SIDE -> {
                    val mid = (l + r) * 0.5f; var side = (l - r) * 0.5f
                    for (b in 0 until nBands) side = filters[b].processR(side)
                    l = mid + side; r = mid - side
                }
            }
            left[i] = l * masterG; right[i] = r * masterG
        }
    }

    override fun reset() {
        for (i in 0 until filters.size) filters[i].reset()
    }
}

// ==================== 2. COMPRESSOR (Clean / FET / Opto, ZERO-ALLOC) ====================

class ProCompressorProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private var env = 0f
    private var smoothGain = 1f

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? ProCompressorConfig
        val threshDb = (ext?.thresholdDb ?: (-40f + (1f - spec.param1) * 38f)).coerceIn(-50f, 0f)
        val ratio = (ext?.ratio ?: (1f + spec.param2 * 10f)).coerceIn(1f, 30f)
        val kneeDb = (ext?.knee ?: 0.25f).coerceIn(0f, 1f) * 12f
        val makeUpDb = (ext?.makeUpDb ?: (spec.param3 * 12f)).coerceIn(-12f, 24f)
        val autoGain = ext?.autoGain ?: false
        val circuit = ext?.circuit ?: CompressorCircuit.CLEAN
        val attackMs = ext?.attackMs ?: 12f
        val autoRelease = ext?.autoRelease ?: true
        val releaseMs = ext?.releaseMs ?: 120f
        val mix = (ext?.mix ?: 1f).coerceIn(0f, 1f)
        val limiterEnabled = ext?.limiterEnabled ?: false

        val makeUpG = 10f.pow(makeUpDb / 20f)
        val autoGainMult = if (autoGain) 10f.pow((-threshDb * (1f - 1f / ratio) * 0.35f) / 20f) else 1f
        val speedMult = when (circuit) {
            CompressorCircuit.CLEAN -> 1.0f
            CompressorCircuit.FET -> 0.50f
            CompressorCircuit.OPTO -> 2.4f
        }
        val atkA = (1f - exp(-1.0 / ((attackMs.coerceIn(0.2f, 200f) * speedMult) * 0.001 * sampleRate))).toFloat()
        val relMs = if (autoRelease) 120f else releaseMs.coerceIn(5f, 2000f)
        val relA = (1f - exp(-1.0 / ((relMs * speedMult) * 0.001 * sampleRate))).toFloat()
        val totalMakeUp = makeUpG * autoGainMult
        val isFet = circuit == CompressorCircuit.FET

        // Update log/pow gain reduction at 16-sample control rate with smooth interpolation!
        var curGrGain = smoothGain
        var stepGrGain = 0f
        var ctrlCount = 0

        for (i in 0 until frameCount) {
            val xL = if (left[i].isFinite()) left[i] else 0f
            val xR = if (right[i].isFinite()) right[i] else 0f
            val pk = maxOf(abs(xL), abs(xR))
            env = fxFlush(if (pk > env) env + atkA * (pk - env) else env + relA * (pk - env))

            if (ctrlCount == 0) {
                val envDb = 20f * log10(env.coerceAtLeast(1e-6f))
                val grDb = when {
                    kneeDb > 0.1f && envDb > threshDb - kneeDb * 0.5f && envDb < threshDb + kneeDb * 0.5f -> {
                        val d = envDb - threshDb + kneeDb * 0.5f
                        -((1f - 1f / ratio) * d * d) / (2f * kneeDb)
                    }
                    envDb > threshDb -> -((envDb - threshDb) * (1f - 1f / ratio))
                    else -> 0f
                }
                val targetG = 10f.pow(grDb / 20f) * totalMakeUp
                stepGrGain = (targetG - curGrGain) * (1f / 16f)
                ctrlCount = 16
            }
            ctrlCount--
            curGrGain += stepGrGain

            var yL = xL * curGrGain; var yR = xR * curGrGain
            if (isFet) {
                yL = fxFastTanh(yL * 1.12f)
                yR = fxFastTanh(yR * 1.12f)
            }
            if (limiterEnabled) {
                yL = yL.coerceIn(-0.98f, 0.98f); yR = yR.coerceIn(-0.98f, 0.98f)
            }
            left[i] = xL * (1f - mix) + yL * mix
            right[i] = xR * (1f - mix) + yR * mix
        }
        smoothGain = curGrGain
    }

    override fun reset() { env = 0f; smoothGain = 1f }
}

// ==================== 3. LIMITER ====================

class LimiterProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private var env = 0f

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val gainBoost = 10f.pow((spec.param1.coerceIn(0f, 1f) * 18f) / 20f)
        val ceiling = 10f.pow((-6f + spec.param2.coerceIn(0f, 1f) * 5.9f) / 20f).coerceIn(0.25f, 0.99f)
        val relMs = 15f + spec.param3.coerceIn(0f, 1f) * 380f
        val relA = (1f - exp(-1.0 / (relMs * 0.001 * sampleRate))).toFloat()

        for (i in 0 until frameCount) {
            val xL = (if (left[i].isFinite()) left[i] else 0f) * gainBoost
            val xR = (if (right[i].isFinite()) right[i] else 0f) * gainBoost
            val pk = maxOf(abs(xL), abs(xR))
            env = fxFlush(if (pk > env) pk else env + relA * (pk - env))
            val gain = if (env > ceiling && env > 1e-6f) (ceiling / env).coerceIn(0.05f, 1f) else 1f
            left[i] = (xL * gain).coerceIn(-ceiling, ceiling)
            right[i] = (xR * gain).coerceIn(-ceiling, ceiling)
        }
    }

    override fun reset() { env = 0f }
}

// ==================== 4. NOISE GATE ====================

class NoiseGateProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private var env = 0f
    private var gateGain = 0f

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val threshDb = -60f + spec.param1.coerceIn(0f, 1f) * 50f
        val thresh = 10f.pow(threshDb / 20f)
        val rangeFloor = 1f - spec.param2.coerceIn(0f, 1f) * 0.98f
        val relMs = 20f + spec.param3.coerceIn(0f, 1f) * 450f
        val atkA = (1f - exp(-1.0 / (0.003 * sampleRate))).toFloat()
        val relA = (1f - exp(-1.0 / (relMs * 0.001 * sampleRate))).toFloat()

        for (i in 0 until frameCount) {
            val pk = maxOf(abs(left[i]), abs(right[i]))
            env = fxFlush(if (pk > env) env + 0.15f * (pk - env) else env + 0.002f * (pk - env))
            val target = if (env >= thresh) 1f else rangeFloor
            gateGain += (if (target > gateGain) atkA else relA) * (target - gateGain)
            left[i] *= gateGain
            right[i] *= gateGain
        }
    }

    override fun reset() { env = 0f; gateGain = 0f }
}

// ==================== 5. STEREO / TAPE DELAY (ZERO-ALLOC + 1e-15f FLUSH) ====================

class TapeDelayProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private val maxSamples = sampleRate * 4
    private val bufL = FloatArray(maxSamples)
    private val bufR = FloatArray(maxSamples)
    private var writePos = 0
    private var smoothedDelay = 16000f
    private var wowPhase = 0f; private var fltPhase = 0f
    private var hpL = 0f; private var lpL = 0f; private var hpR = 0f; private var lpR = 0f

    private inline fun readInterp(buf: FloatArray, d: Float): Float {
        val p = (writePos - d.coerceIn(8f, (maxSamples - 8).toFloat()) + maxSamples) % maxSamples
        val i0 = p.toInt()
        val i1 = if (i0 + 1 >= maxSamples) 0 else i0 + 1
        return buf[i0] + (buf[i1] - buf[i0]) * (p - i0)
    }

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? TapeDelayConfig
        val sync = ext?.sync ?: true
        val noteGridBeats = ext?.noteGrid?.beats?.toFloat() ?: 0.5f
        val delayMs = ext?.delayMs ?: 375f
        val lowCutHz = (ext?.lowCutHz ?: 120f).coerceIn(30f, 5000f)
        val highCutHz = (ext?.highCutHz ?: 6500f).coerceIn(400f, 18000f)
        val spreadSmp = (ext?.stereoSpread ?: 0.35f).coerceIn(0f, 1f) * 320f
        val freeze = ext?.freeze ?: false
        val fb = if (freeze) 0.992f else (ext?.feedback ?: spec.param2).coerceIn(0f, 0.92f)
        val wowAmt = ext?.wowIntensity ?: 0.15f
        val fltAmt = ext?.flutterIntensity ?: 0.10f
        val pingPong = ext?.pingPong ?: false
        val dry = ext?.dry ?: 1f
        val wet = (ext?.wet ?: spec.param3).coerceIn(0f, 1f)

        val beatMs = (60_000.0 / bpm.coerceIn(40.0, 240.0)).toFloat()
        val rawMs = if (sync) beatMs * noteGridBeats else delayMs
        val targetSmp = (rawMs.coerceIn(10f, 3600f) / 1000f) * sampleRate
        val hpA = (1f - exp(-2.0 * PI * lowCutHz / sampleRate)).toFloat()
        val lpA = (1f - exp(-2.0 * PI * highCutHz / sampleRate)).toFloat()

        for (i in 0 until frameCount) {
            smoothedDelay += 0.002f * (targetSmp - smoothedDelay)
            wowPhase += 0.45f / sampleRate; if (wowPhase >= 1f) wowPhase -= 1f
            fltPhase += 2.6f / sampleRate; if (fltPhase >= 1f) fltPhase -= 1f
            val modSmp = fxFastSin01(wowPhase) * wowAmt * 110f + fxFastSin01(fltPhase) * fltAmt * 26f

            var dL = readInterp(bufL, smoothedDelay + modSmp)
            var dR = readInterp(bufR, smoothedDelay + modSmp + spreadSmp)

            hpL = fxFlush(hpL + hpA * (dL - hpL)); dL -= hpL
            lpL = fxFlush(lpL + lpA * (dL - lpL)); dL = lpL
            hpR = fxFlush(hpR + hpA * (dR - hpR)); dR -= hpR
            lpR = fxFlush(lpR + lpA * (dR - lpR)); dR = lpR

            val satL = fxFastTanh(dL * 1.15f)
            val satR = fxFastTanh(dR * 1.15f)
            val fbL = if (pingPong) satR * fb else satL * fb
            val fbR = if (pingPong) satL * fb else satR * fb
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            bufL[writePos] = fxFlush(((if (freeze) 0f else inL) + fbL).coerceIn(-2f, 2f))
            bufR[writePos] = fxFlush(((if (freeze) 0f else inR) + fbR).coerceIn(-2f, 2f))
            writePos = if (writePos + 1 >= maxSamples) 0 else writePos + 1

            left[i] = inL * dry + satL * wet
            right[i] = inR * dry + satR * wet
        }
    }

    override fun reset() { bufL.fill(0f); bufR.fill(0f); writePos = 0; hpL = 0f; lpL = 0f; hpR = 0f; lpR = 0f }
}

// ==================== 6. MODULATION FX (Chorus / Flanger / Phaser / Tremolo, ZERO-ALLOC) ====================

class ModulationFxProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private val maxD = 8192
    private val maskD = maxD - 1
    private val bufL = FloatArray(maxD)
    private val bufR = FloatArray(maxD)
    private var wp = 0
    private var lfo = 0f
    private val apL = FloatArray(4)
    private val apR = FloatArray(4)

    private inline fun rd(b: FloatArray, d: Float): Float {
        val pos = wp - d.coerceIn(4f, 4000f)
        var i0 = pos.toInt()
        if (pos < i0) i0 -= 1
        val frac = pos - i0
        val a = b[i0 and maskD]
        val bVal = b[(i0 + 1) and maskD]
        return a + (bVal - a) * frac
    }

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? ModulationFxConfig
        val mode = ext?.mode ?: ModulationMode.CHORUS
        val rateHz = (ext?.rateHz ?: (0.2f + spec.param1 * 5.0f)).coerceIn(0.08f, 12f)
        val depth = (ext?.depth ?: spec.param2).coerceIn(0f, 1f)
        val fb = (ext?.feedback ?: 0.25f).coerceIn(0f, 0.82f)
        val mix = (ext?.mix ?: spec.param3).coerceIn(0f, 1f)
        val lfoInc = rateHz / sampleRate

        when (mode) {
            ModulationMode.TREMOLO -> {
                for (i in 0 until frameCount) {
                    val mL = 1f - depth * (0.5f + 0.5f * fxFastSin01(lfo))
                    var pR = lfo + 0.25f; if (pR >= 1f) pR -= 1f
                    val mR = 1f - depth * (0.5f + 0.5f * fxFastSin01(pR))
                    lfo += lfoInc; if (lfo >= 1f) lfo -= 1f
                    left[i] = left[i] * (1f - mix) + (left[i] * mL) * mix
                    right[i] = right[i] * (1f - mix) + (right[i] * mR) * mix
                }
            }
            ModulationMode.PHASER -> {
                for (i in 0 until frameCount) {
                    val sweep = 0.15f + (0.5f + 0.5f * fxFastSin01(lfo)) * depth * 0.72f
                    lfo += lfoInc; if (lfo >= 1f) lfo -= 1f
                    val a = (1f - sweep) / (1f + sweep)
                    var sL = left[i] + apL[3] * fb * 0.6f
                    var sR = right[i] + apR[3] * fb * 0.6f
                    for (stage in 0 until 4) {
                        val yL = -sL * a + apL[stage]; apL[stage] = fxFlush(sL + yL * a); sL = yL
                        val yR = -sR * a + apR[stage]; apR[stage] = fxFlush(sR + yR * a); sR = yR
                    }
                    left[i] = (left[i] * (1f - mix * 0.5f) + sL * mix * 0.7f).coerceIn(-1.6f, 1.6f)
                    right[i] = (right[i] * (1f - mix * 0.5f) + sR * mix * 0.7f).coerceIn(-1.6f, 1.6f)
                }
            }
            ModulationMode.CHORUS, ModulationMode.FLANGER -> {
                val isFlange = mode == ModulationMode.FLANGER
                val baseSmp = if (isFlange) 36f else 440f
                val depthSmp = if (isFlange) 14f + depth * 120f else 36f + depth * 240f
                val feedback = if (isFlange) fb else fb * 0.35f
                for (i in 0 until frameCount) {
                    val mL = fxFastSin01(lfo)
                    var pR = lfo + 0.25f; if (pR >= 1f) pR -= 1f
                    val mR = fxFastSin01(pR)
                    lfo += lfoInc; if (lfo >= 1f) lfo -= 1f
                    val wL = rd(bufL, baseSmp + mL * depthSmp)
                    val wR = rd(bufR, baseSmp + mR * depthSmp)
                    bufL[wp] = fxFlush((left[i] + wL * feedback).coerceIn(-2f, 2f))
                    bufR[wp] = fxFlush((right[i] + wR * feedback).coerceIn(-2f, 2f))
                    wp = (wp + 1) and maskD
                    left[i] = left[i] * (1f - mix * 0.4f) + wL * mix
                    right[i] = right[i] * (1f - mix * 0.4f) + wR * mix
                }
            }
        }
    }

    override fun reset() {
        bufL.fill(0f); bufR.fill(0f); wp = 0; lfo = 0f; apL.fill(0f); apR.fill(0f)
    }
}

// ==================== 7. AUTOFILTER (CONTROL-RATE COEFFS + 1e-15f FLUSH) ====================

class AutoFilterProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private var svfLowL = 0f; private var svfBandL = 0f; private var svfLow2L = 0f
    private var svfLowR = 0f; private var svfBandR = 0f; private var svfLow2R = 0f
    private var env = 0f; private var lfoPhase = 0f
    private var smoothF = 0.25f

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? AutoFilterConfig
        val cutoff = (ext?.cutoff ?: spec.param1).coerceIn(0f, 1f)
        val resonance = (ext?.resonance ?: spec.param2).coerceIn(0f, 0.92f)
        val lfoCutoffMod = ext?.lfoCutoffMod ?: spec.param3
        val envCutoffMod = ext?.envCutoffMod ?: 0.35f
        val dryAmt = (ext?.drySignal ?: 0f).coerceIn(0f, 1f)
        val envOn = ext?.envOn ?: true
        val lfoOn = ext?.lfoOn ?: true
        val lfoWave = ext?.lfoWave ?: FilterLfoWave.SINE
        val filterMode = ext?.filterMode ?: AutoFilterMode.LP_24
        val driveAmt = (ext?.drive ?: 0.15f).coerceIn(0f, 1f)

        val atkA = (1f - exp(-1.0 / ((ext?.envAttackMs ?: 18f).coerceIn(1f, 400f) * 0.001 * sampleRate))).toFloat()
        val relA = (1f - exp(-1.0 / ((ext?.envReleaseMs ?: 160f).coerceIn(10f, 1500f) * 0.001 * sampleRate))).toFloat()
        val lfoHz = if (ext?.lfoSync == true) {
            (bpm.coerceIn(40.0, 240.0) / (60.0 * ext.lfoNoteGrid.beats)).toFloat()
        } else {
            (ext?.lfoRateHz ?: 1.2f).coerceIn(0.1f, 20f)
        }
        val lfoInc = lfoHz / sampleRate
        val q = (1f - resonance * 0.90f)
        val distDrive = 1f + driveAmt * 6f

        // Update filter cutoff every 32 samples (control rate) with smooth interpolation
        var fCur = smoothF
        var fStep = 0f
        var ctrl = 0

        for (i in 0 until frameCount) {
            val dryL = if (left[i].isFinite()) left[i] else 0f
            val dryR = if (right[i].isFinite()) right[i] else 0f
            var xL = if (driveAmt > 0.02f) fxFastTanh(dryL * distDrive) else dryL
            var xR = if (driveAmt > 0.02f) fxFastTanh(dryR * distDrive) else dryR

            if (envOn) {
                val pk = maxOf(abs(dryL), abs(dryR))
                val target = (pk * 3.0f).coerceIn(0f, 1f)
                env = fxFlush(env + (if (target > env) atkA else relA) * (target - env))
            } else {
                env = 0f
            }

            if (ctrl == 0) {
                lfoPhase += lfoInc * 32f
                if (lfoPhase >= 1f) lfoPhase -= kotlin.math.floor(lfoPhase)
                val lfo = if (lfoOn) when (lfoWave) {
                    FilterLfoWave.SINE -> fxFastSin01(lfoPhase)
                    FilterLfoWave.TRIANGLE -> 1f - 4f * abs(lfoPhase - 0.5f)
                    FilterLfoWave.SAW_DOWN -> 1f - 2f * lfoPhase
                    FilterLfoWave.PULSE -> if (lfoPhase < 0.5f) 1f else -1f
                } else 0f

                val cut = (cutoff + env * envCutoffMod * 0.65f + lfo * lfoCutoffMod * 0.45f).coerceIn(0.03f, 0.97f)
                val freq = 35f * 2f.pow(cut * 8.8f)
                val targetF = (2f * sin(PI * freq.coerceIn(30f, 16000f) / sampleRate)).toFloat().coerceIn(0.005f, 0.86f)
                fStep = (targetF - fCur) * (1f / 32f)
                ctrl = 32
            }
            ctrl--
            fCur += fStep

            svfLowL = fxFlush(svfLowL + fCur * svfBandL)
            val hiL = xL - svfLowL - q * svfBandL
            svfBandL = fxFlush(svfBandL + fCur * hiL)
            svfLow2L = fxFlush(svfLow2L + fCur * (svfLowL - svfLow2L))

            svfLowR = fxFlush(svfLowR + fCur * svfBandR)
            val hiR = xR - svfLowR - q * svfBandR
            svfBandR = fxFlush(svfBandR + fCur * hiR)
            svfLow2R = fxFlush(svfLow2R + fCur * (svfLowR - svfLow2R))

            xL = when (filterMode) {
                AutoFilterMode.LP_24 -> svfLow2L
                AutoFilterMode.LP_12 -> svfLowL
                AutoFilterMode.BP -> svfBandL
                AutoFilterMode.HP -> hiL
            }
            xR = when (filterMode) {
                AutoFilterMode.LP_24 -> svfLow2R
                AutoFilterMode.LP_12 -> svfLowR
                AutoFilterMode.BP -> svfBandR
                AutoFilterMode.HP -> hiR
            }
            left[i] = (dryL * dryAmt + xL * (1f - dryAmt * 0.45f)).coerceIn(-1.6f, 1.6f)
            right[i] = (dryR * dryAmt + xR * (1f - dryAmt * 0.45f)).coerceIn(-1.6f, 1.6f)
        }
        smoothF = fCur
    }

    override fun reset() { svfLowL = 0f; svfBandL = 0f; svfLow2L = 0f; svfLowR = 0f; svfBandR = 0f; svfLow2R = 0f; env = 0f; lfoPhase = 0f }
}

// ==================== 8. BITCRUSHER ====================

class BitcrusherProcessor : StereoEffectProcessor {
    private var holdL = 0f
    private var holdR = 0f
    private var counter = 0

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val bits = (16f - spec.param1.coerceIn(0f, 1f) * 13f).coerceIn(2.5f, 16f)
        val levels = 2f.pow(bits - 1f)
        val downsample = (1 + (spec.param2.coerceIn(0f, 1f) * 28f).toInt()).coerceIn(1, 32)
        val wet = spec.param3.coerceIn(0f, 1f)
        val dry = 1f - wet

        for (i in 0 until frameCount) {
            if (counter == 0) {
                holdL = (round(left[i] * levels) / levels).coerceIn(-1f, 1f)
                holdR = (round(right[i] * levels) / levels).coerceIn(-1f, 1f)
            }
            counter = (counter + 1) % downsample
            left[i] = left[i] * dry + holdL * wet
            right[i] = right[i] * dry + holdR * wet
        }
    }

    override fun reset() { holdL = 0f; holdR = 0f; counter = 0 }
}

// ==================== 9. COMPACT AMP SIM (ZERO-ALLOC + 1e-15f FLUSH) ====================

class CompactAmpSimProcessor(private val sampleRate: Int = SAMPLE_RATE) : StereoEffectProcessor {
    private val bassEq = CoreStereoBiquad()
    private val midEq = CoreStereoBiquad()
    private val trebEq = CoreStereoBiquad()
    private val cabLpf = CoreStereoBiquad()
    private val spring1 = FloatArray(1153); private var spIdx1 = 0
    private val spring2 = FloatArray(1511); private var spIdx2 = 0

    override fun process(left: FloatArray, right: FloatArray, frameCount: Int, spec: InsertFxSpec, bpm: Double) {
        val ext = spec.extConfig as? CompactAmpSimConfig
        val model = ext?.model ?: CompactAmpModel.CRUNCH
        val gainParam = ext?.gain ?: spec.param1
        val trebleParam = ext?.treble ?: spec.param2
        val masterParam = ext?.master ?: spec.param3
        val bassParam = ext?.bass ?: 0.5f
        val midParam = ext?.mid ?: 0.5f
        val revWet = (ext?.reverb ?: 0f).coerceIn(0f, 0.7f)

        val driveMult: Float
        val cabHz: Float
        val bassHz: Float
        val midHz: Float
        when (model) {
            CompactAmpModel.CLEAN -> { driveMult = 2.6f; cabHz = 5400f; bassHz = 110f; midHz = 750f }
            CompactAmpModel.CRUNCH -> { driveMult = 8.5f; cabHz = 4400f; bassHz = 120f; midHz = 880f }
            CompactAmpModel.HIGH_GAIN -> { driveMult = 22.0f; cabHz = 3900f; bassHz = 115f; midHz = 1100f }
            CompactAmpModel.BASS -> { driveMult = 4.2f; cabHz = 2600f; bassHz = 75f; midHz = 420f }
        }
        val drive = 1.0f + gainParam.coerceIn(0f, 1f) * driveMult
        val master = 0.25f + masterParam.coerceIn(0f, 1f) * 1.15f

        bassEq.setLowShelf(bassHz, 0.7f, (bassParam - 0.5f) * 18f, sampleRate)
        midEq.setPeaking(midHz, 1.1f, (midParam - 0.5f) * 16f, sampleRate)
        trebEq.setHighShelf(3400f, 0.7f, (trebleParam - 0.5f) * 18f, sampleRate)
        cabLpf.setLowPass(cabHz, 0.75f, sampleRate)

        for (i in 0 until frameCount) {
            var sL = fxFastTanh(left[i] * drive + 0.04f)
            var sR = fxFastTanh(right[i] * drive + 0.04f)
            sL = cabLpf.processL(trebEq.processL(midEq.processL(bassEq.processL(sL))))
            sR = cabLpf.processR(trebEq.processR(midEq.processR(bassEq.processR(sR))))

            if (revWet > 0.01f) {
                val r1 = spring1[spIdx1]; val r2 = spring2[spIdx2]
                spring1[spIdx1] = fxFlush((sL + r2 * 0.55f).coerceIn(-2f, 2f))
                spring2[spIdx2] = fxFlush((sR + r1 * 0.55f).coerceIn(-2f, 2f))
                spIdx1 = if (spIdx1 + 1 >= spring1.size) 0 else spIdx1 + 1
                spIdx2 = if (spIdx2 + 1 >= spring2.size) 0 else spIdx2 + 1
                sL += r1 * revWet
                sR += r2 * revWet
            }
            left[i] = (sL * master).coerceIn(-1.5f, 1.5f)
            right[i] = (sR * master).coerceIn(-1.5f, 1.5f)
        }
    }

    override fun reset() {
        bassEq.reset(); midEq.reset(); trebEq.reset(); cabLpf.reset()
        spring1.fill(0f); spring2.fill(0f); spIdx1 = 0; spIdx2 = 0
    }
}
