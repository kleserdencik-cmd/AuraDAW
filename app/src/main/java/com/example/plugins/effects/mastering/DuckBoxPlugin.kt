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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class DuckBoxRate(val index: Int, val label: String, val cycleBeats: Double) {
    QUARTER(0, "1/4", 1.0),
    EIGHTH(1, "1/8", 0.5),
    HALF(2, "1/2", 2.0),
    WHOLE(3, "1/1", 4.0),
    QUARTER_TRIPLET(4, "1/4T", 2.0 / 3.0);

    companion object {
        fun fromParam(value: Float): DuckBoxRate {
            val idx = value.roundToInt().coerceIn(0, entries.lastIndex)
            return entries[idx]
        }
    }
}

object DuckBoxParams {
    const val CURVE_POINTS = 32
    const val MIX = "mix"
    const val RATE = "rate"
    const val SMOOTH_MS = "smooth_ms"
    const val PHASE_OFFSET = "phase_offset" // -0.5..+0.5 (-50%..+50%)
    const val LOW_ONLY_SPLIT = "low_only_split" // 0 = Full, 1 = Low < 200 Hz

    fun pt(index: Int) = "pt$index"

    fun classicPumpCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        when {
            x < 0.08f -> 0.02f
            x < 0.55f -> {
                val t = (x - 0.08f) / 0.47f
                (0.02f + 0.98f * t.pow(1.45f)).coerceIn(0f, 1f)
            }
            else -> 1f
        }
    }

    fun tightSubDuckCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        when {
            x < 0.14f -> 0.0f
            x < 0.34f -> ((x - 0.14f) / 0.20f).pow(1.2f)
            else -> 1f
        }
    }

    fun deepHouseBounceCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        when {
            x < 0.12f -> 0.05f
            x < 0.48f -> (0.05f + 0.95f * sin(((x - 0.12f) / 0.36f) * PI * 0.5).toFloat())
            x < 0.78f -> 1f - 0.22f * sin(((x - 0.48f) / 0.30f) * PI).toFloat()
            else -> 0.95f - 0.25f * ((x - 0.78f) / 0.22f)
        }.coerceIn(0f, 1f)
    }

    fun tranceGateCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        // 4 pulses per cycle (1/16 steps in 1/4 cycle)
        val sub = (i % 8)
        if (sub in 0..4) 1f else 0.06f
    }

    fun halfTimeSwellCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        when {
            x < 0.72f -> (x / 0.72f).pow(2.1f)
            else -> 1f - ((x - 0.72f) / 0.28f).pow(1.4f) * 0.85f
        }.coerceIn(0f, 1f)
    }

    fun swingGrooveCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        when {
            x < 0.10f -> 0.04f
            x < 0.40f -> 0.04f + 0.96f * ((x - 0.10f) / 0.30f)
            x < 0.62f -> 0.85f
            x < 0.74f -> 0.28f
            else -> 0.28f + 0.72f * ((x - 0.74f) / 0.26f)
        }.coerceIn(0f, 1f)
    }

    fun softVocalPocketCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val x = i.toFloat() / (CURVE_POINTS - 1)
        (0.45f + 0.55f * (1f - cos(x * PI).toFloat()) * 0.5f).coerceIn(0f, 1f)
    }

    fun stutterChopCurve(): FloatArray = FloatArray(CURVE_POINTS) { i ->
        val step = i / 4 // 8 steps
        when (step) {
            0, 2, 3, 5, 6 -> 1f
            else -> 0.03f
        }
    }
}

/**
 * Lock-free phase & waveform history telemetry for DuckBox UI Canvas.
 */
object DuckBoxTelemetryBus {
    const val WAVE_BINS = 64
    private val wavePeaks = FloatArray(WAVE_BINS)
    private val waveCursor = AtomicInteger(0)
    @Volatile
    var currentPhase: Float = 0f
    @Volatile
    var currentGain: Float = 1f

    fun pushWaveBin(phase: Float, peak: Float, gain: Float) {
        currentPhase = phase
        currentGain = gain
        val idx = (phase * WAVE_BINS).toInt().coerceIn(0, WAVE_BINS - 1)
        wavePeaks[idx] = peak.coerceIn(0f, 1.2f)
        waveCursor.set(idx)
    }

    fun copyWaveform(out: FloatArray) {
        val n = min(out.size, WAVE_BINS)
        for (i in 0 until n) out[i] = wavePeaks[i]
    }
}

/**
 * 2nd-order Butterworth stereo filter stage (used in cascade to form Linkwitz-Riley 4th-Order crossover).
 */
internal class ButterworthBiquadStereo {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f
    private var a1 = 0f; private var a2 = 0f
    private var z1L = 0f; private var z2L = 0f
    private var z1R = 0f; private var z2R = 0f

    fun reset() {
        z1L = 0f; z2L = 0f; z1R = 0f; z2R = 0f
    }

    fun setLowPass(freqHz: Float, sampleRate: Float, q: Float = 0.70710678f) {
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = ((1.0 - cosW) * 0.5 / a0).toFloat()
        b1 = ((1.0 - cosW) / a0).toFloat()
        b2 = b0
        a1 = (-2.0 * cosW / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    fun setHighPass(freqHz: Float, sampleRate: Float, q: Float = 0.70710678f) {
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = ((1.0 + cosW) * 0.5 / a0).toFloat()
        b1 = (-(1.0 + cosW) / a0).toFloat()
        b2 = b0
        a1 = (-2.0 * cosW / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    /**
     * Exact 2nd-order allpass filter matching the phase response of LR4(LP) + LR4(HP) at [freqHz].
     */
    fun setAllPassLr4Match(freqHz: Float, sampleRate: Float) {
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * 0.70710678)
        val a0 = 1.0 + alpha
        b0 = ((1.0 - alpha) / a0).toFloat()
        b1 = (-2.0 * cosW / a0).toFloat()
        b2 = 1f
        a1 = (-2.0 * cosW / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    fun processL(x: Float): Float {
        val y = b0 * x + z1L
        z1L = b1 * x - a1 * y + z2L
        z2L = b2 * x - a2 * y
        return y
    }

    fun processR(x: Float): Float {
        val y = b0 * x + z1R
        z1R = b1 * x - a1 * y + z2R
        z2R = b2 * x - a2 * y
        return y
    }
}

class DuckBoxInstance(private val sampleRate: Float) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_DUCK_BOX

    private val curve = DuckBoxParams.classicPumpCurve()
    private var mix = 0.85f
    private var rate = DuckBoxRate.QUARTER
    private var smoothMs = 4.0f
    private var phaseOffset = 0.0f
    private var lowOnlySplit = false

    private var bpm = 120.0
    private var transportBeat = 0.0
    private var transportPlaying = false
    private var freeBeat = 0.0

    private var smoothedEnv = 1f
    private var lastReportedPhase = 0f

    // Phase-clean LR4 crossover @ 200 Hz for Low-Only Sub Duck mode
    private val lp1 = ButterworthBiquadStereo()
    private val lp2 = ButterworthBiquadStereo()
    private val hp1 = ButterworthBiquadStereo()
    private val hp2 = ButterworthBiquadStereo()

    init {
        lp1.setLowPass(200f, sampleRate)
        lp2.setLowPass(200f, sampleRate)
        hp1.setHighPass(200f, sampleRate)
        hp2.setHighPass(200f, sampleRate)
    }

    fun currentNormalizedPhase(): Float = lastReportedPhase

    override fun setBpm(bpm: Double) {
        this.bpm = bpm.coerceIn(40.0, 240.0)
    }

    override fun setTransport(bpm: Double, playheadBeat: Double, isPlaying: Boolean) {
        this.bpm = bpm.coerceIn(40.0, 240.0)
        this.transportBeat = playheadBeat.coerceAtLeast(0.0)
        this.transportPlaying = isPlaying
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when {
            paramId == DuckBoxParams.MIX -> mix = value.coerceIn(0f, 1f)
            paramId == DuckBoxParams.RATE -> rate = DuckBoxRate.fromParam(value)
            paramId == DuckBoxParams.SMOOTH_MS -> smoothMs = value.coerceIn(1f, 15f)
            paramId == DuckBoxParams.PHASE_OFFSET -> phaseOffset = value.coerceIn(-0.5f, 0.5f)
            paramId == DuckBoxParams.LOW_ONLY_SPLIT -> lowOnlySplit = value >= 0.5f
            paramId.startsWith("pt") -> {
                val idx = paramId.substring(2).toIntOrNull()
                if (idx != null && idx in 0 until DuckBoxParams.CURVE_POINTS) {
                    curve[idx] = value.coerceIn(0f, 1f)
                }
            }
        }
    }

    override fun reset() {
        smoothedEnv = 1f
        freeBeat = 0.0
        lp1.reset(); lp2.reset()
        hp1.reset(); hp2.reset()
    }

    private fun sampleCurve(phase01: Float): Float {
        val pos = phase01.coerceIn(0f, 0.99999f) * (DuckBoxParams.CURVE_POINTS - 1)
        val i0 = pos.toInt().coerceIn(0, DuckBoxParams.CURVE_POINTS - 2)
        val frac = pos - i0
        return curve[i0] + (curve[i0 + 1] - curve[i0]) * frac
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val beatsPerSample = bpm / (60.0 * sampleRate)
        val cycleBeats = rate.cycleBeats
        val smoothCoeff = (1.0 - exp(-1.0 / ((smoothMs.coerceIn(1f, 15f) * 0.001) * sampleRate))).toFloat()
        val baseBeat = if (transportPlaying) transportBeat else freeBeat
        var blockPeak = 0f

        for (i in 0 until frames) {
            val beatNow = baseBeat + i * beatsPerSample
            val rawCycles = beatNow / cycleBeats + phaseOffset.toDouble()
            val phase = (rawCycles - floor(rawCycles)).toFloat().coerceIn(0f, 0.99999f)
            val targetEnv = sampleCurve(phase)
            smoothedEnv += (targetEnv - smoothedEnv) * smoothCoeff
            val effGain = 1f - mix + mix * smoothedEnv

            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            val a = maxOf(abs(inL), abs(inR))
            if (a > blockPeak) blockPeak = a

            if (lowOnlySplit) {
                val loL = lp2.processL(lp1.processL(inL))
                val loR = lp2.processR(lp1.processR(inR))
                val hiL = hp2.processL(hp1.processL(inL))
                val hiR = hp2.processR(hp1.processR(inR))
                left[i] = loL * effGain + hiL
                right[i] = loR * effGain + hiR
            } else {
                left[i] = inL * effGain
                right[i] = inR * effGain
            }

            lastReportedPhase = phase
            if ((i and 63) == 63 || i == frames - 1) {
                DuckBoxTelemetryBus.pushWaveBin(phase, blockPeak, effGain)
                blockPeak = 0f
            }
        }

        if (!transportPlaying) {
            freeBeat += frames * beatsPerSample
        }
    }
}

object DuckBoxPlugin : AuraEffectPlugin {

    private fun presetParams(
        curve: FloatArray,
        mix: Float = 0.88f,
        rate: DuckBoxRate = DuckBoxRate.QUARTER,
        smoothMs: Float = 4.0f,
        phaseOffset: Float = 0f,
        lowOnlySplit: Float = 0f
    ): Map<String, Float> = buildMap {
        put(DuckBoxParams.MIX, mix)
        put(DuckBoxParams.RATE, rate.index.toFloat())
        put(DuckBoxParams.SMOOTH_MS, smoothMs)
        put(DuckBoxParams.PHASE_OFFSET, phaseOffset)
        put(DuckBoxParams.LOW_ONLY_SPLIT, lowOnlySplit)
        for (i in 0 until DuckBoxParams.CURVE_POINTS) {
            put(DuckBoxParams.pt(i), curve[i].coerceIn(0f, 1f))
        }
    }

    private fun buildParameters(): List<PluginParamSpec> = buildList {
        add(PluginParamSpec(DuckBoxParams.MIX, "Mix", 0f, 1f, 0.88f, "%"))
        add(
            PluginParamSpec(
                id = DuckBoxParams.RATE,
                name = "Rate",
                min = 0f,
                max = (DuckBoxRate.entries.size - 1).toFloat(),
                defaultValue = DuckBoxRate.QUARTER.index.toFloat(),
                valueLabels = DuckBoxRate.entries.map { it.label }
            )
        )
        add(
            PluginParamSpec(
                id = DuckBoxParams.SMOOTH_MS,
                name = "Smooth",
                min = 1f,
                max = 15f,
                defaultValue = 4.0f,
                unit = "ms",
                formatter = { String.format(Locale.US, "%.1f ms", it) }
            )
        )
        add(
            PluginParamSpec(
                id = DuckBoxParams.PHASE_OFFSET,
                name = "Phase",
                min = -0.5f,
                max = 0.5f,
                defaultValue = 0f,
                formatter = { String.format(Locale.US, "%+d%%", (it * 100f).roundToInt()) }
            )
        )
        add(
            PluginParamSpec(
                id = DuckBoxParams.LOW_ONLY_SPLIT,
                name = "Band Split",
                min = 0f,
                max = 1f,
                defaultValue = 0f,
                valueLabels = listOf("Full", "Low <200Hz")
            )
        )
        val defCurve = DuckBoxParams.classicPumpCurve()
        for (i in 0 until DuckBoxParams.CURVE_POINTS) {
            add(PluginParamSpec(DuckBoxParams.pt(i), "Точка $i", 0f, 1f, defCurve[i]))
        }
    }

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_DUCK_BOX,
        name = "DuckBox",
        shortDescription = "Сайдчейн-кач и шейпер огибающей с синхронизацией BPM и Band Split",
        kind = PluginKind.EFFECT,
        category = PluginCategory.DYNAMICS,
        badge = "PUMP",
        accentColor = 0xFF38BDF8L,
        parameters = buildParameters(),
        quickTileParamIds = listOf(DuckBoxParams.MIX, DuckBoxParams.RATE, DuckBoxParams.SMOOTH_MS),
        presets = listOf(
            AuraPluginPreset("classic_4x4", "Classic 4x4 Pump", presetParams(DuckBoxParams.classicPumpCurve(), 0.90f, DuckBoxRate.QUARTER, 4.0f)),
            AuraPluginPreset("tight_sub_duck", "Tight Sub Duck", presetParams(DuckBoxParams.tightSubDuckCurve(), 1.0f, DuckBoxRate.QUARTER, 3.0f, lowOnlySplit = 1f)),
            AuraPluginPreset("deep_house_bounce", "Deep House Bounce", presetParams(DuckBoxParams.deepHouseBounceCurve(), 0.85f, DuckBoxRate.QUARTER, 5.0f)),
            AuraPluginPreset("trance_gate_16", "Trance Gate 1/16", presetParams(DuckBoxParams.tranceGateCurve(), 0.92f, DuckBoxRate.QUARTER, 2.5f)),
            AuraPluginPreset("half_time_swell", "Half-Time Swell", presetParams(DuckBoxParams.halfTimeSwellCurve(), 0.85f, DuckBoxRate.HALF, 6.0f)),
            AuraPluginPreset("swing_groove", "Swing Groove", presetParams(DuckBoxParams.swingGrooveCurve(), 0.80f, DuckBoxRate.HALF, 4.5f)),
            AuraPluginPreset("soft_vocal_pocket", "Soft Vocal Pocket", presetParams(DuckBoxParams.softVocalPocketCurve(), 0.65f, DuckBoxRate.QUARTER, 8.0f)),
            AuraPluginPreset("stutter_chop", "Stutter Chop", presetParams(DuckBoxParams.stutterChopCurve(), 0.95f, DuckBoxRate.HALF, 2.0f))
        )
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = DuckBoxInstance(sampleRate)
}
