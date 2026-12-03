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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

object AuraOttParams {
    const val DEPTH = "depth"         // 0..1 (Mix)
    const val TIME = "time"           // 0.1..2.0x
    const val IN_GAIN = "in_gain"     // -12..+12 dB
    const val OUT_GAIN = "out_gain"   // -12..+12 dB
    const val UPWARD = "upward"       // 0..1.5 (0..150%)
    const val DOWNWARD = "downward"   // 0..1.5 (0..150%)
    const val LOW_GAIN = "low_gain"   // -12..+12 dB
    const val MID_GAIN = "mid_gain"   // -12..+12 dB
    const val HIGH_GAIN = "high_gain" // -12..+12 dB
}

/**
 * Lock-free live bidirectional compression meters (Low/Mid/High) for AuraOTT UI.
 * Positive deltaDb = Upward Boost (green), Negative deltaDb = Downward Cut (orange).
 */
object AuraOttTelemetryBus {
    @Volatile var lowLevelDb: Float = -60f
    @Volatile var midLevelDb: Float = -60f
    @Volatile var highLevelDb: Float = -60f
    @Volatile var lowGainDeltaDb: Float = 0f
    @Volatile var midGainDeltaDb: Float = 0f
    @Volatile var highGainDeltaDb: Float = 0f
}

/**
 * Phase-coherent 3-band Linkwitz-Riley 4th-Order (LR4) Crossover:
 * Low (< 120 Hz), Mid (120–2500 Hz), High (> 2500 Hz).
 * Includes matching 2nd-order allpass phase alignment on the Low band at 2500 Hz
 * so Low + Mid + High sums with flat 0.0 dB magnitude across the full audio band!
 */
internal class LinkwitzRiley3BandCrossover(sampleRate: Float) {
    private val split1Lp1 = ButterworthBiquadStereo()
    private val split1Lp2 = ButterworthBiquadStereo()
    private val split1Hp1 = ButterworthBiquadStereo()
    private val split1Hp2 = ButterworthBiquadStereo()

    private val split2Lp1 = ButterworthBiquadStereo()
    private val split2Lp2 = ButterworthBiquadStereo()
    private val split2Hp1 = ButterworthBiquadStereo()
    private val split2Hp2 = ButterworthBiquadStereo()

    private val lowPhaseMatchAp = ButterworthBiquadStereo()

    init {
        split1Lp1.setLowPass(120f, sampleRate)
        split1Lp2.setLowPass(120f, sampleRate)
        split1Hp1.setHighPass(120f, sampleRate)
        split1Hp2.setHighPass(120f, sampleRate)

        split2Lp1.setLowPass(2500f, sampleRate)
        split2Lp2.setLowPass(2500f, sampleRate)
        split2Hp1.setHighPass(2500f, sampleRate)
        split2Hp2.setHighPass(2500f, sampleRate)

        lowPhaseMatchAp.setAllPassLr4Match(2500f, sampleRate)
    }

    fun reset() {
        split1Lp1.reset(); split1Lp2.reset()
        split1Hp1.reset(); split1Hp2.reset()
        split2Lp1.reset(); split2Lp2.reset()
        split2Hp1.reset(); split2Hp2.reset()
        lowPhaseMatchAp.reset()
    }

    fun splitStereo(
        inL: Float,
        inR: Float,
        outBands: FloatArray // [lowL, lowR, midL, midR, highL, highR]
    ) {
        val loRawL = split1Lp2.processL(split1Lp1.processL(inL))
        val loRawR = split1Lp2.processR(split1Lp1.processR(inR))
        val midHiL = split1Hp2.processL(split1Hp1.processL(inL))
        val midHiR = split1Hp2.processR(split1Hp1.processR(inR))

        outBands[0] = lowPhaseMatchAp.processL(loRawL)
        outBands[1] = lowPhaseMatchAp.processR(loRawR)
        outBands[2] = split2Lp2.processL(split2Lp1.processL(midHiL))
        outBands[3] = split2Lp2.processR(split2Lp1.processR(midHiR))
        outBands[4] = split2Hp2.processL(split2Hp1.processL(midHiL))
        outBands[5] = split2Hp2.processR(split2Hp1.processR(midHiR))
    }
}

class AuraOTTInstance(private val sampleRate: Float) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_OTT

    private val crossover = LinkwitzRiley3BandCrossover(sampleRate)
    private val bandsBuf = FloatArray(6)

    private var depth = 0.35f
    private var timeScale = 1.0f
    private var inGainDb = 0f
    private var outGainDb = 0f
    private var upwardAmount = 1.0f
    private var downwardAmount = 1.0f
    private var lowGainDb = 0f
    private var midGainDb = 0f
    private var highGainDb = 0f

    // Per-band envelope followers & smoothed gain (0=Low, 1=Mid, 2=High)
    private val env = FloatArray(3) { 0f }
    private val smoothedGainDb = FloatArray(3) { 0f }

    // Classic OTT thresholds (upper = downward, lower = upward, floor = -60 dB noise gate)
    private val upperThreshDb = floatArrayOf(-18f, -20f, -18f)
    private val lowerThreshDb = floatArrayOf(-34f, -36f, -34f)
    private val baseAttackSec = floatArrayOf(0.032f, 0.016f, 0.008f)
    private val baseReleaseSec = floatArrayOf(0.240f, 0.160f, 0.110f)
    private val noiseFloorDb = -60f

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraOttParams.DEPTH -> depth = value.coerceIn(0f, 1f)
            AuraOttParams.TIME -> timeScale = value.coerceIn(0.1f, 2.0f)
            AuraOttParams.IN_GAIN -> inGainDb = value.coerceIn(-12f, 12f)
            AuraOttParams.OUT_GAIN -> outGainDb = value.coerceIn(-12f, 12f)
            AuraOttParams.UPWARD -> upwardAmount = value.coerceIn(0f, 1.5f)
            AuraOttParams.DOWNWARD -> downwardAmount = value.coerceIn(0f, 1.5f)
            AuraOttParams.LOW_GAIN -> lowGainDb = value.coerceIn(-12f, 12f)
            AuraOttParams.MID_GAIN -> midGainDb = value.coerceIn(-12f, 12f)
            AuraOttParams.HIGH_GAIN -> highGainDb = value.coerceIn(-12f, 12f)
        }
    }

    override fun reset() {
        crossover.reset()
        for (b in 0..2) {
            env[b] = 0f
            smoothedGainDb[b] = 0f
        }
        AuraOttTelemetryBus.lowGainDeltaDb = 0f
        AuraOttTelemetryBus.midGainDeltaDb = 0f
        AuraOttTelemetryBus.highGainDeltaDb = 0f
    }

    private fun computeBandGainDb(bandIdx: Int, levelDb: Float): Float {
        if (levelDb <= noiseFloorDb) return 0f
        val upT = upperThreshDb[bandIdx]
        val loT = lowerThreshDb[bandIdx]

        // Downward compression above upper threshold
        if (levelDb > upT && downwardAmount > 0.001f) {
            val over = levelDb - upT
            val slope = (0.85f * downwardAmount).coerceIn(0f, 0.96f)
            return (-over * slope).coerceIn(-24f, 0f)
        }

        // Upward compression below lower threshold, smoothly faded out approaching -60 dB noise floor
        if (levelDb < loT && upwardAmount > 0.001f) {
            val under = loT - levelDb
            val floorFade = ((levelDb - noiseFloorDb) / 8f).coerceIn(0f, 1f)
            val slope = (0.62f * upwardAmount).coerceIn(0f, 0.92f)
            return (under * slope * floorFade).coerceIn(0f, 18f)
        }
        return 0f
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val inLin = 10.0.pow(inGainDb / 20.0).toFloat()
        val outLin = 10.0.pow(outGainDb / 20.0).toFloat()
        val bandMakeup0 = 10.0.pow(lowGainDb / 20.0).toFloat()
        val bandMakeup1 = 10.0.pow(midGainDb / 20.0).toFloat()
        val bandMakeup2 = 10.0.pow(highGainDb / 20.0).toFloat()

        val atk0 = (1.0 - exp(-1.0 / (baseAttackSec[0] * timeScale * sampleRate))).toFloat()
        val rel0 = (1.0 - exp(-1.0 / (baseReleaseSec[0] * timeScale * sampleRate))).toFloat()
        val atk1 = (1.0 - exp(-1.0 / (baseAttackSec[1] * timeScale * sampleRate))).toFloat()
        val rel1 = (1.0 - exp(-1.0 / (baseReleaseSec[1] * timeScale * sampleRate))).toFloat()
        val atk2 = (1.0 - exp(-1.0 / (baseAttackSec[2] * timeScale * sampleRate))).toFloat()
        val rel2 = (1.0 - exp(-1.0 / (baseReleaseSec[2] * timeScale * sampleRate))).toFloat()

        var lastDb0 = -60f; var lastDb1 = -60f; var lastDb2 = -60f

        for (i in 0 until frames) {
            val rawL = if (left[i].isFinite()) left[i] * inLin else 0f
            val rawR = if (right[i].isFinite()) right[i] * inLin else 0f

            crossover.splitStereo(rawL, rawR, bandsBuf)
            val lL = bandsBuf[0]; val lR = bandsBuf[1]
            val mL = bandsBuf[2]; val mR = bandsBuf[3]
            val hL = bandsBuf[4]; val hR = bandsBuf[5]

            // Band 0: Low
            val det0 = max(abs(lL), abs(lR))
            env[0] += (det0 - env[0]) * (if (det0 > env[0]) atk0 else rel0)
            lastDb0 = 20f * log10(env[0].coerceAtLeast(1e-5f))
            val tgt0 = computeBandGainDb(0, lastDb0)
            smoothedGainDb[0] += (tgt0 - smoothedGainDb[0]) * (if (tgt0 < smoothedGainDb[0]) atk0 else rel0)
            val g0 = 10.0.pow(smoothedGainDb[0] / 20.0).toFloat() * bandMakeup0

            // Band 1: Mid
            val det1 = max(abs(mL), abs(mR))
            env[1] += (det1 - env[1]) * (if (det1 > env[1]) atk1 else rel1)
            lastDb1 = 20f * log10(env[1].coerceAtLeast(1e-5f))
            val tgt1 = computeBandGainDb(1, lastDb1)
            smoothedGainDb[1] += (tgt1 - smoothedGainDb[1]) * (if (tgt1 < smoothedGainDb[1]) atk1 else rel1)
            val g1 = 10.0.pow(smoothedGainDb[1] / 20.0).toFloat() * bandMakeup1

            // Band 2: High
            val det2 = max(abs(hL), abs(hR))
            env[2] += (det2 - env[2]) * (if (det2 > env[2]) atk2 else rel2)
            lastDb2 = 20f * log10(env[2].coerceAtLeast(1e-5f))
            val tgt2 = computeBandGainDb(2, lastDb2)
            smoothedGainDb[2] += (tgt2 - smoothedGainDb[2]) * (if (tgt2 < smoothedGainDb[2]) atk2 else rel2)
            val g2 = 10.0.pow(smoothedGainDb[2] / 20.0).toFloat() * bandMakeup2

            val wetL = lL * g0 + mL * g1 + hL * g2
            val wetR = lR * g0 + mR * g1 + hR * g2
            val dryL = lL + mL + hL // Phase-aligned dry sum from LR4 so dry/wet blend has zero comb filtering!
            val dryR = lR + mR + hR

            val mixL = (dryL * (1f - depth) + wetL * depth) * outLin
            val mixR = (dryR * (1f - depth) + wetR * depth) * outLin
            left[i] = if (mixL.isFinite()) mixL else 0f
            right[i] = if (mixR.isFinite()) mixR else 0f
        }

        AuraOttTelemetryBus.lowLevelDb = lastDb0
        AuraOttTelemetryBus.midLevelDb = lastDb1
        AuraOttTelemetryBus.highLevelDb = lastDb2
        AuraOttTelemetryBus.lowGainDeltaDb = smoothedGainDb[0] * depth
        AuraOttTelemetryBus.midGainDeltaDb = smoothedGainDb[1] * depth
        AuraOttTelemetryBus.highGainDeltaDb = smoothedGainDb[2] * depth
    }
}

object AuraOTTPlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_OTT,
        name = "AuraOTT",
        shortDescription = "3-полосный LR4 Upward/Downward компрессор в духе Xfer OTT",
        kind = PluginKind.EFFECT,
        category = PluginCategory.DYNAMICS,
        badge = "OTT",
        accentColor = 0xFFA855F7L,
        parameters = listOf(
            PluginParamSpec(AuraOttParams.DEPTH, "Depth", 0f, 1f, 0.35f, "%"),
            PluginParamSpec(AuraOttParams.TIME, "Time", 0.1f, 2.0f, 1.0f, "x", formatter = { String.format(Locale.US, "%.2fx", it) }),
            PluginParamSpec(AuraOttParams.UPWARD, "Upward", 0f, 1.5f, 1.0f, formatter = { "${(it * 100f).roundToInt()}%" }),
            PluginParamSpec(AuraOttParams.DOWNWARD, "Downward", 0f, 1.5f, 1.0f, formatter = { "${(it * 100f).roundToInt()}%" }),
            PluginParamSpec(AuraOttParams.IN_GAIN, "In Gain", -12f, 12f, 0f, "dB", formatter = { String.format(Locale.US, "%+.1f dB", it) }),
            PluginParamSpec(AuraOttParams.OUT_GAIN, "Out Gain", -12f, 12f, 0f, "dB", formatter = { String.format(Locale.US, "%+.1f dB", it) }),
            PluginParamSpec(AuraOttParams.LOW_GAIN, "Low Gain", -12f, 12f, 0f, "dB", formatter = { String.format(Locale.US, "%+.1f dB", it) }),
            PluginParamSpec(AuraOttParams.MID_GAIN, "Mid Gain", -12f, 12f, 0f, "dB", formatter = { String.format(Locale.US, "%+.1f dB", it) }),
            PluginParamSpec(AuraOttParams.HIGH_GAIN, "High Gain", -12f, 12f, 0f, "dB", formatter = { String.format(Locale.US, "%+.1f dB", it) })
        ),
        quickTileParamIds = listOf(AuraOttParams.DEPTH, AuraOttParams.TIME, AuraOttParams.UPWARD, AuraOttParams.OUT_GAIN),
        presets = listOf(
            AuraPluginPreset(
                id = "classic_ott_35",
                name = "Classic OTT 35%",
                params = mapOf(
                    AuraOttParams.DEPTH to 0.35f, AuraOttParams.TIME to 1.0f,
                    AuraOttParams.IN_GAIN to 0f, AuraOttParams.OUT_GAIN to 1.5f,
                    AuraOttParams.UPWARD to 1.0f, AuraOttParams.DOWNWARD to 1.0f,
                    AuraOttParams.LOW_GAIN to 0f, AuraOttParams.MID_GAIN to 0f, AuraOttParams.HIGH_GAIN to 1.2f
                )
            ),
            AuraPluginPreset(
                id = "drums_punch",
                name = "Drums Punch",
                params = mapOf(
                    AuraOttParams.DEPTH to 0.45f, AuraOttParams.TIME to 1.45f,
                    AuraOttParams.IN_GAIN to 1.5f, AuraOttParams.OUT_GAIN to 1.0f,
                    AuraOttParams.UPWARD to 0.75f, AuraOttParams.DOWNWARD to 1.25f,
                    AuraOttParams.LOW_GAIN to 1.8f, AuraOttParams.MID_GAIN to 0.5f, AuraOttParams.HIGH_GAIN to 2.2f
                )
            ),
            AuraPluginPreset(
                id = "synth_hyper_shine",
                name = "Synth Hyper Shine",
                params = mapOf(
                    AuraOttParams.DEPTH to 0.68f, AuraOttParams.TIME to 0.75f,
                    AuraOttParams.IN_GAIN to 0f, AuraOttParams.OUT_GAIN to 0.5f,
                    AuraOttParams.UPWARD to 1.35f, AuraOttParams.DOWNWARD to 1.15f,
                    AuraOttParams.LOW_GAIN to -0.5f, AuraOttParams.MID_GAIN to 0.8f, AuraOttParams.HIGH_GAIN to 3.2f
                )
            ),
            AuraPluginPreset(
                id = "gentle_multiband_glue",
                name = "Gentle Multiband Glue",
                params = mapOf(
                    AuraOttParams.DEPTH to 0.20f, AuraOttParams.TIME to 1.6f,
                    AuraOttParams.IN_GAIN to 0f, AuraOttParams.OUT_GAIN to 0.8f,
                    AuraOttParams.UPWARD to 0.50f, AuraOttParams.DOWNWARD to 0.65f,
                    AuraOttParams.LOW_GAIN to 0.4f, AuraOttParams.MID_GAIN to 0f, AuraOttParams.HIGH_GAIN to 0.6f
                )
            )
        )
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraOTTInstance(sampleRate)
}
