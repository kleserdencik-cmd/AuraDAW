package com.example.plugins.effects.mastering

import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class AuraQFilterType(val index: Int, val shortLabel: String, val label: String) {
    BELL(0, "Bell", "Колокол"),
    LOW_SHELF(1, "LoShelf", "Ниж. полка"),
    HIGH_SHELF(2, "HiShelf", "Верх. полка"),
    LOW_CUT_12(3, "LC 12", "Срез НЧ 12"),
    LOW_CUT_24(4, "LC 24", "Срез НЧ 24"),
    HIGH_CUT_12(5, "HC 12", "Срез ВЧ 12"),
    HIGH_CUT_24(6, "HC 24", "Срез ВЧ 24"),
    NOTCH(7, "Notch", "Режектор");

    companion object {
        fun fromParam(value: Float): AuraQFilterType {
            val idx = value.roundToInt().coerceIn(0, entries.lastIndex)
            return entries[idx]
        }
    }
}

object AuraQParams {
    const val BAND_COUNT = 8
    const val SOLO_BAND = "solo_band" // -1 = Off, 0..7 = Band index

    fun enabled(band: Int) = "b${band}_en"
    fun type(band: Int) = "b${band}_type"
    fun freq(band: Int) = "b${band}_freq"
    fun gain(band: Int) = "b${band}_gain"
    fun q(band: Int) = "b${band}_q"
    fun dynRange(band: Int) = "b${band}_dyn"

    val defaultFreqs = floatArrayOf(40f, 110f, 260f, 700f, 1800f, 4200f, 9500f, 17500f)
    val defaultTypes = intArrayOf(
        AuraQFilterType.LOW_CUT_12.index,
        AuraQFilterType.LOW_SHELF.index,
        AuraQFilterType.BELL.index,
        AuraQFilterType.BELL.index,
        AuraQFilterType.BELL.index,
        AuraQFilterType.BELL.index,
        AuraQFilterType.HIGH_SHELF.index,
        AuraQFilterType.HIGH_CUT_12.index
    )
    val defaultEnabled = floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 1f, 0f)
}

/**
 * Lock-free audio telemetry ring buffer for AuraQ UI FFT analyzer & per-band dynamic gain shadows.
 * RT audio thread writes directly into pre-allocated arrays with ZERO heap allocations.
 */
object AuraQTelemetryBus {
    const val FFT_SIZE = 2048
    private const val MASK = FFT_SIZE - 1

    private val ringBuffer = FloatArray(FFT_SIZE)
    private val writeCursor = AtomicInteger(0)
    private val dynGainBits = IntArray(AuraQParams.BAND_COUNT)
    @Volatile
    var sampleRateHz: Float = 44100f

    fun pushSample(mono: Float) {
        val idx = writeCursor.getAndIncrement() and MASK
        ringBuffer[idx] = mono
    }

    fun setBandDynamicGain(band: Int, gainDb: Float) {
        if (band in 0 until AuraQParams.BAND_COUNT) {
            dynGainBits[band] = java.lang.Float.floatToRawIntBits(gainDb)
        }
    }

    fun readBandDynamicGains(out: FloatArray) {
        val n = min(out.size, AuraQParams.BAND_COUNT)
        for (i in 0 until n) {
            out[i] = java.lang.Float.intBitsToFloat(dynGainBits[i])
        }
    }

    fun snapshotSamples(out: FloatArray) {
        val cursor = writeCursor.get()
        val n = min(out.size, FFT_SIZE)
        val start = cursor - n
        for (i in 0 until n) {
            out[i] = ringBuffer[(start + i) and MASK]
        }
    }
}

/**
 * UI-side Radix-2 FFT + Hann window + logarithmic 20 Hz..20 kHz spectral smoother.
 * Runs exclusively on the UI thread (~30 FPS), never on the audio thread!
 */
class AuraQFftAnalyzer(private val binsCount: Int = 96) {
    private val n = AuraQTelemetryBus.FFT_SIZE
    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val hann = FloatArray(n) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (n - 1)))).toFloat()
    }
    private val smoothedDb = FloatArray(binsCount) { -72f }

    fun computeSpectrumDb(outDb: FloatArray) {
        AuraQTelemetryBus.snapshotSamples(re)
        var peak = 0f
        for (i in 0 until n) {
            val s = re[i]
            val a = abs(s)
            if (a > peak) peak = a
            re[i] = s * hann[i]
            im[i] = 0f
        }
        if (peak < 1e-6f) {
            for (b in 0 until binsCount) {
                smoothedDb[b] = smoothedDb[b] * 0.85f + (-72f) * 0.15f
                if (b < outDb.size) outDb[b] = smoothedDb[b]
            }
            return
        }

        // In-place Radix-2 Cooley-Tukey FFT
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = -2.0 * PI / len
            val wLenR = cos(ang).toFloat()
            val wLenI = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until half) {
                    val uR = re[i + k]
                    val uI = im[i + k]
                    val vR = re[i + k + half] * wR - im[i + k + half] * wI
                    val vI = re[i + k + half] * wI + im[i + k + half] * wR
                    re[i + k] = uR + vR
                    im[i + k] = uI + vI
                    re[i + k + half] = uR - vR
                    im[i + k + half] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }

        val sr = AuraQTelemetryBus.sampleRateHz.coerceIn(22050f, 96000f)
        val halfN = n / 2
        val norm = 2f / (n * 0.5f)
        val minLog = ln(20.0)
        val maxLog = ln(20000.0)

        for (b in 0 until binsCount) {
            val t0 = b.toDouble() / binsCount
            val t1 = (b + 1).toDouble() / binsCount
            val f0 = exp(minLog + (maxLog - minLog) * t0)
            val f1 = exp(minLog + (maxLog - minLog) * t1)
            val k0 = ((f0 * n) / sr).toInt().coerceIn(1, halfN - 1)
            val k1 = ((f1 * n) / sr).toInt().coerceIn(k0, halfN - 1)
            var maxMagSq = 0f
            for (k in k0..k1) {
                val m2 = re[k] * re[k] + im[k] * im[k]
                if (m2 > maxMagSq) maxMagSq = m2
            }
            val mag = sqrt(maxMagSq) * norm
            val db = (20f * log10(mag.coerceAtLeast(1e-5f))).coerceIn(-72f, 6f)
            val alpha = if (db > smoothedDb[b]) 0.48f else 0.16f
            smoothedDb[b] = smoothedDb[b] + (db - smoothedDb[b]) * alpha
            if (b < outDb.size) outDb[b] = smoothedDb[b]
        }
    }
}

/**
 * Unconditionally stable Cytomic TPT SVF (Zero-Delay Feedback) stage.
 * Zero allocations; immune to zipper clicks or blowups during rapid finger drags.
 */
internal class CytomicTptSvf {
    var a1 = 0f; var a2 = 0f; var a3 = 0f
    var m0 = 1f; var m1 = 0f; var m2 = 0f
    private var ic1L = 0f; private var ic2L = 0f
    private var ic1R = 0f; private var ic2R = 0f

    fun reset() {
        ic1L = 0f; ic2L = 0f
        ic1R = 0f; ic2R = 0f
    }

    fun setBandpassDetector(freqHz: Float, q: Float, sampleRate: Float) {
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val g = tan(PI * fc / sampleRate).toFloat()
        val k = 1f / q.coerceIn(0.35f, 12f)
        a1 = 1f / (1f + g * (g + k))
        a2 = g * a1
        a3 = g * a2
        m0 = 0f; m1 = k; m2 = 0f
    }

    fun setCoefficients(type: AuraQFilterType, freqHz: Float, gainDb: Float, q: Float, sampleRate: Float) {
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val clampedQ = q.coerceIn(0.25f, 12f)
        val g0 = tan(PI * fc / sampleRate).toFloat()

        when (type) {
            AuraQFilterType.BELL -> {
                val aAmp = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0).toFloat()
                val k = 1f / (clampedQ * aAmp).coerceAtLeast(0.05f)
                a1 = 1f / (1f + g0 * (g0 + k))
                a2 = g0 * a1
                a3 = g0 * a2
                m0 = 1f
                m1 = k * (aAmp * aAmp - 1f)
                m2 = 0f
            }
            AuraQFilterType.LOW_SHELF -> {
                val aAmp = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0).toFloat()
                val g = g0 / sqrt(aAmp).coerceAtLeast(0.05f)
                val k = 1f / clampedQ
                a1 = 1f / (1f + g * (g + k))
                a2 = g * a1
                a3 = g * a2
                m0 = 1f
                m1 = k * (aAmp - 1f)
                m2 = aAmp * aAmp - 1f
            }
            AuraQFilterType.HIGH_SHELF -> {
                val aAmp = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0).toFloat()
                val g = g0 * sqrt(aAmp)
                val k = 1f / clampedQ
                a1 = 1f / (1f + g * (g + k))
                a2 = g * a1
                a3 = g * a2
                m0 = aAmp * aAmp
                m1 = k * (1f - aAmp) * aAmp
                m2 = 1f - aAmp * aAmp
            }
            AuraQFilterType.LOW_CUT_12, AuraQFilterType.LOW_CUT_24 -> {
                val k = 1f / clampedQ
                a1 = 1f / (1f + g0 * (g0 + k))
                a2 = g0 * a1
                a3 = g0 * a2
                m0 = 1f
                m1 = -k
                m2 = -1f
            }
            AuraQFilterType.HIGH_CUT_12, AuraQFilterType.HIGH_CUT_24 -> {
                val k = 1f / clampedQ
                a1 = 1f / (1f + g0 * (g0 + k))
                a2 = g0 * a1
                a3 = g0 * a2
                m0 = 0f
                m1 = 0f
                m2 = 1f
            }
            AuraQFilterType.NOTCH -> {
                val k = 1f / clampedQ
                a1 = 1f / (1f + g0 * (g0 + k))
                a2 = g0 * a1
                a3 = g0 * a2
                m0 = 1f
                m1 = -k
                m2 = 0f
            }
        }
    }

    fun processL(v0: Float): Float {
        val v3 = v0 - ic2L
        val v1 = a1 * ic1L + a2 * v3
        val v2 = ic2L + a2 * ic1L + a3 * v3
        ic1L = 2f * v1 - ic1L
        ic2L = 2f * v2 - ic2L
        return m0 * v0 + m1 * v1 + m2 * v2
    }

    fun processR(v0: Float): Float {
        val v3 = v0 - ic2R
        val v1 = a1 * ic1R + a2 * v3
        val v2 = ic2R + a2 * ic1R + a3 * v3
        ic1R = 2f * v1 - ic1R
        ic2R = 2f * v2 - ic2R
        return m0 * v0 + m1 * v1 + m2 * v2
    }

    companion object {
        fun bandMagnitudeDb(
            type: AuraQFilterType,
            freqHz: Float,
            gainDb: Float,
            q: Float,
            evalFreqHz: Float,
            sampleRate: Float = 44100f
        ): Float {
            val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
            val clampedQ = q.coerceIn(0.25f, 12f)
            val g0 = tan(PI * fc / sampleRate)
            val wEval = tan(PI * evalFreqHz.coerceIn(10f, sampleRate * 0.47f) / sampleRate)

            fun singleStageMagSq(gEff: Double, k: Double, m0: Double, m1: Double, m2: Double): Double {
                val w = wEval / gEff.coerceAtLeast(1e-9)
                val oneMinusW2 = 1.0 - w * w
                val numRe = m0 * oneMinusW2 + m2
                val numIm = (m0 * k + m1) * w
                val denRe = oneMinusW2
                val denIm = k * w
                val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
                return (numRe * numRe + numIm * numIm) / denSq
            }

            val magSq = when (type) {
                AuraQFilterType.BELL -> {
                    val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
                    val k = 1.0 / (clampedQ * a).coerceAtLeast(0.05)
                    singleStageMagSq(g0, k, 1.0, k * (a * a - 1.0), 0.0)
                }
                AuraQFilterType.LOW_SHELF -> {
                    val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
                    val k = 1.0 / clampedQ
                    singleStageMagSq(g0 / sqrt(a), k, 1.0, k * (a - 1.0), a * a - 1.0)
                }
                AuraQFilterType.HIGH_SHELF -> {
                    val a = 10.0.pow(gainDb.coerceIn(-24f, 24f) / 40.0)
                    val k = 1.0 / clampedQ
                    singleStageMagSq(g0 * sqrt(a), k, a * a, k * (1.0 - a) * a, 1.0 - a * a)
                }
                AuraQFilterType.LOW_CUT_12 -> {
                    val k = 1.0 / clampedQ
                    singleStageMagSq(g0, k, 1.0, -k, -1.0)
                }
                AuraQFilterType.LOW_CUT_24 -> {
                    val k1 = 1.0 / 0.5411961
                    val k2 = 1.0 / (clampedQ * 1.306563 / 0.70710678).coerceIn(0.3, 12.0)
                    singleStageMagSq(g0, k1, 1.0, -k1, -1.0) * singleStageMagSq(g0, k2, 1.0, -k2, -1.0)
                }
                AuraQFilterType.HIGH_CUT_12 -> {
                    val k = 1.0 / clampedQ
                    singleStageMagSq(g0, k, 0.0, 0.0, 1.0)
                }
                AuraQFilterType.HIGH_CUT_24 -> {
                    val k1 = 1.0 / 0.5411961
                    val k2 = 1.0 / (clampedQ * 1.306563 / 0.70710678).coerceIn(0.3, 12.0)
                    singleStageMagSq(g0, k1, 0.0, 0.0, 1.0) * singleStageMagSq(g0, k2, 0.0, 0.0, 1.0)
                }
                AuraQFilterType.NOTCH -> {
                    val k = 1.0 / clampedQ
                    singleStageMagSq(g0, k, 1.0, -k, 0.0)
                }
            }
            return (10.0 * log10(magSq.coerceAtLeast(1e-9))).toFloat().coerceIn(-48f, 30f)
        }
    }
}

class AuraQInstance(private val sampleRate: Float) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_Q

    private val enabled = BooleanArray(AuraQParams.BAND_COUNT) { AuraQParams.defaultEnabled[it] > 0.5f }
    private val types = Array(AuraQParams.BAND_COUNT) { AuraQFilterType.entries[AuraQParams.defaultTypes[it]] }
    private val targetFreq = FloatArray(AuraQParams.BAND_COUNT) { AuraQParams.defaultFreqs[it] }
    private val smoothFreq = FloatArray(AuraQParams.BAND_COUNT) { AuraQParams.defaultFreqs[it] }
    private val targetGain = FloatArray(AuraQParams.BAND_COUNT) { 0f }
    private val smoothGain = FloatArray(AuraQParams.BAND_COUNT) { 0f }
    private val targetQ = FloatArray(AuraQParams.BAND_COUNT) { 0.75f }
    private val dynRange = FloatArray(AuraQParams.BAND_COUNT) { 0f }

    private val stage1 = Array(AuraQParams.BAND_COUNT) { CytomicTptSvf() }
    private val stage2 = Array(AuraQParams.BAND_COUNT) { CytomicTptSvf() }
    private val dynDetector = Array(AuraQParams.BAND_COUNT) { CytomicTptSvf() }
    private val dynEnv = FloatArray(AuraQParams.BAND_COUNT) { 0f }
    private val dynGainOffset = FloatArray(AuraQParams.BAND_COUNT) { 0f }

    private val soloFilter = CytomicTptSvf()
    @Volatile
    private var soloBand: Int = -1

    private val envAtk = (1.0 - exp(-1.0 / (0.008 * sampleRate))).toFloat()
    private val envRel = (1.0 - exp(-1.0 / (0.090 * sampleRate))).toFloat()
    private var coeffCountdown = 0

    init {
        AuraQTelemetryBus.sampleRateHz = sampleRate
        updateAllCoeffs()
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        if (paramId == AuraQParams.SOLO_BAND) {
            soloBand = value.roundToInt().coerceIn(-1, AuraQParams.BAND_COUNT - 1)
            return
        }
        if (paramId.length < 4 || paramId[0] != 'b') return
        val band = paramId[1] - '0'
        if (band !in 0 until AuraQParams.BAND_COUNT) return
        when (paramId.substring(3)) {
            "en" -> enabled[band] = value >= 0.5f
            "type" -> types[band] = AuraQFilterType.fromParam(value)
            "freq" -> targetFreq[band] = value.coerceIn(20f, 20000f)
            "gain" -> targetGain[band] = value.coerceIn(-18f, 18f)
            "q" -> targetQ[band] = value.coerceIn(0.25f, 12f)
            "dyn" -> dynRange[band] = value.coerceIn(-12f, 12f)
        }
    }

    override fun reset() {
        for (b in 0 until AuraQParams.BAND_COUNT) {
            stage1[b].reset()
            stage2[b].reset()
            dynDetector[b].reset()
            dynEnv[b] = 0f
            dynGainOffset[b] = 0f
            AuraQTelemetryBus.setBandDynamicGain(b, 0f)
        }
        soloFilter.reset()
    }

    private fun updateAllCoeffs() {
        val sb = soloBand
        for (b in 0 until AuraQParams.BAND_COUNT) {
            smoothFreq[b] += (targetFreq[b] - smoothFreq[b]) * 0.25f
            smoothGain[b] += (targetGain[b] - smoothGain[b]) * 0.25f
            val t = types[b]
            val effGain = (smoothGain[b] + dynGainOffset[b]).coerceIn(-24f, 24f)
            val qVal = targetQ[b]
            if (t == AuraQFilterType.LOW_CUT_24 || t == AuraQFilterType.HIGH_CUT_24) {
                stage1[b].setCoefficients(t, smoothFreq[b], 0f, 0.5411961f, sampleRate)
                val q2 = (qVal * 1.306563f / 0.70710678f).coerceIn(0.3f, 12f)
                stage2[b].setCoefficients(t, smoothFreq[b], 0f, q2, sampleRate)
            } else {
                stage1[b].setCoefficients(t, smoothFreq[b], effGain, qVal, sampleRate)
            }
            if (abs(dynRange[b]) > 0.05f) {
                dynDetector[b].setBandpassDetector(smoothFreq[b], qVal.coerceIn(0.5f, 8f), sampleRate)
            }
        }
        if (sb in 0 until AuraQParams.BAND_COUNT) {
            soloFilter.setBandpassDetector(smoothFreq[sb], targetQ[sb].coerceIn(0.7f, 10f), sampleRate)
        }
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val sb = soloBand
        for (i in 0 until frames) {
            if (coeffCountdown <= 0) {
                updateAllCoeffs()
                coeffCountdown = 16
            }
            coeffCountdown--

            var sL = left[i]
            var sR = right[i]
            if (!sL.isFinite()) sL = 0f
            if (!sR.isFinite()) sR = 0f

            if (sb in 0 until AuraQParams.BAND_COUNT) {
                // Band Solo listening mode: audition only the frequency region of the soloed band
                sL = soloFilter.processL(sL)
                sR = soloFilter.processR(sR)
            } else {
                for (b in 0 until AuraQParams.BAND_COUNT) {
                    if (!enabled[b]) continue
                    val dr = dynRange[b]
                    if (abs(dr) > 0.05f) {
                        val detL = dynDetector[b].processL(sL)
                        val detR = dynDetector[b].processR(sR)
                        val level = max(abs(detL), abs(detR))
                        val prevEnv = dynEnv[b]
                        val env = if (level > prevEnv) {
                            prevEnv + (level - prevEnv) * envAtk
                        } else {
                            prevEnv + (level - prevEnv) * envRel
                        }
                        dynEnv[b] = env
                        // Threshold around -24 dBFS (0.063 linear), smooth compression/expansion factor 0..1
                        val envDb = 20f * log10(env.coerceAtLeast(1e-5f))
                        val overNorm = ((envDb - (-24f)) / 24f).coerceIn(0f, 1f)
                        dynGainOffset[b] = dr * overNorm
                    } else {
                        dynGainOffset[b] = 0f
                    }

                    val t = types[b]
                    sL = stage1[b].processL(sL)
                    sR = stage1[b].processR(sR)
                    if (t == AuraQFilterType.LOW_CUT_24 || t == AuraQFilterType.HIGH_CUT_24) {
                        sL = stage2[b].processL(sL)
                        sR = stage2[b].processR(sR)
                    }
                }
            }

            if (!sL.isFinite()) sL = 0f
            if (!sR.isFinite()) sR = 0f
            left[i] = sL
            right[i] = sR

            // Feed lock-free FFT ring buffer (post-EQ signal)
            AuraQTelemetryBus.pushSample((sL + sR) * 0.5f)
        }
        for (b in 0 until AuraQParams.BAND_COUNT) {
            AuraQTelemetryBus.setBandDynamicGain(b, if (enabled[b]) dynGainOffset[b] else 0f)
        }
    }
}

object AuraQPlugin : AuraEffectPlugin {

    private fun buildParameters(): List<PluginParamSpec> = buildList {
        for (b in 0 until AuraQParams.BAND_COUNT) {
            add(
                PluginParamSpec(
                    id = AuraQParams.enabled(b),
                    name = "Полоса ${b + 1}",
                    min = 0f,
                    max = 1f,
                    defaultValue = AuraQParams.defaultEnabled[b],
                    valueLabels = listOf("Выкл", "Вкл")
                )
            )
            add(
                PluginParamSpec(
                    id = AuraQParams.type(b),
                    name = "Тип ${b + 1}",
                    min = 0f,
                    max = (AuraQFilterType.entries.size - 1).toFloat(),
                    defaultValue = AuraQParams.defaultTypes[b].toFloat(),
                    valueLabels = AuraQFilterType.entries.map { it.shortLabel }
                )
            )
            add(
                PluginParamSpec(
                    id = AuraQParams.freq(b),
                    name = when (b) {
                        0 -> "LowCut"
                        1 -> "LowFreq"
                        3 -> "MidFreq"
                        6 -> "HighFreq"
                        else -> "Freq ${b + 1}"
                    },
                    min = 20f,
                    max = 20000f,
                    defaultValue = AuraQParams.defaultFreqs[b],
                    unit = "Hz",
                    formatter = { f ->
                        if (f >= 1000f) String.format(Locale.US, "%.2f kHz", f / 1000f)
                        else "${f.roundToInt()} Hz"
                    }
                )
            )
            add(
                PluginParamSpec(
                    id = AuraQParams.gain(b),
                    name = when (b) {
                        1 -> "LowGain"
                        3 -> "MidGain"
                        6 -> "HighGain"
                        else -> "Gain ${b + 1}"
                    },
                    min = -18f,
                    max = 18f,
                    defaultValue = 0f,
                    unit = "dB",
                    formatter = { g -> String.format(Locale.US, "%+.1f dB", g) }
                )
            )
            add(
                PluginParamSpec(
                    id = AuraQParams.q(b),
                    name = "Q ${b + 1}",
                    min = 0.25f,
                    max = 12f,
                    defaultValue = 0.75f,
                    formatter = { q -> String.format(Locale.US, "%.2f", q) }
                )
            )
            add(
                PluginParamSpec(
                    id = AuraQParams.dynRange(b),
                    name = "Dyn ${b + 1}",
                    min = -12f,
                    max = 12f,
                    defaultValue = 0f,
                    unit = "dB",
                    formatter = { d -> String.format(Locale.US, "%+.1f dB", d) }
                )
            )
        }
        add(
            PluginParamSpec(
                id = AuraQParams.SOLO_BAND,
                name = "Band Solo",
                min = -1f,
                max = 7f,
                defaultValue = -1f
            )
        )
    }

    private fun presetMap(block: MutableMap<String, Float>.() -> Unit): Map<String, Float> {
        val m = LinkedHashMap<String, Float>()
        for (b in 0 until AuraQParams.BAND_COUNT) {
            m[AuraQParams.enabled(b)] = 0f
            m[AuraQParams.type(b)] = AuraQParams.defaultTypes[b].toFloat()
            m[AuraQParams.freq(b)] = AuraQParams.defaultFreqs[b]
            m[AuraQParams.gain(b)] = 0f
            m[AuraQParams.q(b)] = 0.75f
            m[AuraQParams.dynRange(b)] = 0f
        }
        m[AuraQParams.SOLO_BAND] = -1f
        m.block()
        return m
    }

    private fun MutableMap<String, Float>.band(
        idx: Int,
        type: AuraQFilterType,
        freq: Float,
        gain: Float = 0f,
        q: Float = 0.8f,
        dyn: Float = 0f
    ) {
        this[AuraQParams.enabled(idx)] = 1f
        this[AuraQParams.type(idx)] = type.index.toFloat()
        this[AuraQParams.freq(idx)] = freq
        this[AuraQParams.gain(idx)] = gain
        this[AuraQParams.q(idx)] = q
        this[AuraQParams.dynRange(idx)] = dyn
    }

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_Q,
        name = "AuraQ",
        shortDescription = "8-полосный динамический EQ на Cytomic SVF с живым FFT и Band Solo",
        kind = PluginKind.EFFECT,
        category = PluginCategory.EQ,
        badge = "EQ",
        accentColor = 0xFFFACC15L,
        parameters = buildParameters(),
        quickTileParamIds = listOf(
            AuraQParams.freq(0),
            AuraQParams.gain(1),
            AuraQParams.gain(3),
            AuraQParams.gain(6)
        ),
        presets = listOf(
            AuraPluginPreset(
                id = "vocal_clean",
                name = "Vocal Clean",
                params = presetMap {
                    band(0, AuraQFilterType.LOW_CUT_24, 90f, 0f, 0.71f)
                    band(1, AuraQFilterType.BELL, 260f, -2.5f, 1.4f, dyn = -3.0f)
                    band(3, AuraQFilterType.BELL, 3200f, 2.2f, 1.1f)
                    band(5, AuraQFilterType.BELL, 6800f, -1.5f, 3.0f, dyn = -4.0f)
                    band(6, AuraQFilterType.HIGH_SHELF, 11000f, 2.8f, 0.7f)
                }
            ),
            AuraPluginPreset(
                id = "bass_tight",
                name = "Bass Tight",
                params = presetMap {
                    band(0, AuraQFilterType.LOW_CUT_24, 34f, 0f, 0.71f)
                    band(1, AuraQFilterType.BELL, 65f, 3.0f, 1.0f)
                    band(2, AuraQFilterType.BELL, 220f, -3.2f, 1.5f, dyn = -2.5f)
                    band(4, AuraQFilterType.BELL, 950f, 2.0f, 1.2f)
                    band(7, AuraQFilterType.HIGH_CUT_12, 4200f, 0f, 0.7f)
                }
            ),
            AuraPluginPreset(
                id = "noir_warm_tilt",
                name = "Noir Warm Tilt",
                params = presetMap {
                    band(0, AuraQFilterType.LOW_CUT_12, 32f, 0f, 0.71f)
                    band(1, AuraQFilterType.LOW_SHELF, 180f, 2.6f, 0.65f)
                    band(3, AuraQFilterType.BELL, 2400f, -1.8f, 0.9f, dyn = -2.0f)
                    band(6, AuraQFilterType.HIGH_SHELF, 7500f, -3.2f, 0.65f)
                }
            ),
            AuraPluginPreset(
                id = "master_smile",
                name = "Master Smile",
                params = presetMap {
                    band(0, AuraQFilterType.LOW_CUT_24, 28f, 0f, 0.71f)
                    band(1, AuraQFilterType.LOW_SHELF, 95f, 1.8f, 0.7f)
                    band(3, AuraQFilterType.BELL, 480f, -1.0f, 0.9f, dyn = -1.5f)
                    band(6, AuraQFilterType.HIGH_SHELF, 10500f, 2.2f, 0.7f)
                }
            ),
            AuraPluginPreset(
                id = "telephone_radio",
                name = "Telephone Radio",
                params = presetMap {
                    band(0, AuraQFilterType.LOW_CUT_24, 480f, 0f, 0.8f)
                    band(3, AuraQFilterType.BELL, 1450f, 5.5f, 1.8f)
                    band(7, AuraQFilterType.HIGH_CUT_24, 3100f, 0f, 0.8f)
                }
            ),
            AuraPluginPreset(
                id = "flat",
                name = "Flat",
                params = presetMap {
                    band(1, AuraQFilterType.LOW_SHELF, 110f, 0f, 0.75f)
                    band(3, AuraQFilterType.BELL, 700f, 0f, 0.75f)
                    band(6, AuraQFilterType.HIGH_SHELF, 9500f, 0f, 0.75f)
                }
            )
        )
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraQInstance(sampleRate)
}
