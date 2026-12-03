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
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

object AuraMasterParams {
    // 1. Bus Glue Compressor (SSL G-Bus style)
    const val GLUE_ON = "glue_on"           // 0/1
    const val GLUE_THRESH = "glue_thresh"   // -30..0 dB
    const val GLUE_RATIO = "glue_ratio"     // 0 = 2:1, 1 = 4:1
    const val GLUE_MAKEUP = "glue_makeup"   // 0..12 dB

    // 2. Stereo Imager + Mono Bass
    const val MONO_BASS_FREQ = "mono_bass_freq" // 60..250 Hz
    const val STEREO_WIDTH = "stereo_width"     // 0..2.0 (0%..200%)

    // 3. Lookahead True-Peak Limiter
    const val DRIVE = "drive"               // 0..18 dB
    const val CEILING = "ceiling"           // -3.0..-0.1 dBTP
    const val RELEASE = "release"           // 20..300 ms

    // 4. Target LUFS selector for UI guide
    const val TARGET_LUFS = "target_lufs"   // 0 = -14 (Spotify/YT), 1 = -16 (Apple), 2 = -9 (TikTok/Club)
}

enum class StreamingLufsTarget(val index: Int, val label: String, val targetLufs: Float) {
    SPOTIFY_YT(0, "Spotify/YT -14", -14f),
    APPLE_MUSIC(1, "Apple -16", -16f),
    TIKTOK_CLUB(2, "TikTok/Club -9", -9f);

    companion object {
        fun fromParam(v: Float): StreamingLufsTarget =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Lock-free atomic mastering telemetry shared between RT AuraMasterInstance and Compose UI.
 */
object AuraMasterTelemetryBus {
    @Volatile var momentaryLufs: Float = -70f
    @Volatile var shortTermLufs: Float = -70f
    @Volatile var integratedLufs: Float = -70f
    @Volatile var truePeakDbTp: Float = -70f
    @Volatile var glueGrDb: Float = 0f
    @Volatile var limiterGrDb: Float = 0f

    private val resetCounter = AtomicInteger(0)

    fun requestMeterReset() {
        resetCounter.incrementAndGet()
    }

    internal fun currentResetGeneration(): Int = resetCounter.get()
}

/**
 * ITU-R BS.1770-4 K-Weighting Filter (Stage 1 High-Shelf +4 dB @ 1681.97 Hz + Stage 2 RLB High-Pass @ 38.14 Hz)
 * + Momentary (400 ms), Short-Term (3 s), Integrated gated LUFS (zero-allocation histogram), and True Peak (dBTP).
 */
internal class Bs1770LufsMeter(private val sampleRate: Float) {
    // Stage 1: BS.1770-4 High-Shelf pre-filter
    private val s1b0: Double; private val s1b1: Double; private val s1b2: Double
    private val s1a1: Double; private val s1a2: Double

    // Stage 2: BS.1770-4 RLB High-Pass filter
    private val s2b0: Double; private val s2b1: Double; private val s2b2: Double
    private val s2a1: Double; private val s2a2: Double

    private var s1z1L = 0.0; private var s1z2L = 0.0
    private var s1z1R = 0.0; private var s1z2R = 0.0
    private var s2z1L = 0.0; private var s2z2L = 0.0
    private var s2z1R = 0.0; private var s2z2R = 0.0

    // 100 ms gating blocks (4 blocks = 400 ms Momentary, 30 blocks = 3.0 s Short-Term)
    private val blockSamples = (sampleRate * 0.100f).roundToInt().coerceAtLeast(1)
    private val ringEnergy = DoubleArray(30)
    private var ringIdx = 0
    private var ringCount = 0
    private var accumEnergy = 0.0
    private var accumCount = 0

    // Zero-allocation Integrated LUFS histogram: -70.0..+30.0 LUFS in 0.1 LU steps (1000 bins)
    private val histCounts = IntArray(1000)
    private val histEnergySum = DoubleArray(1000)
    private var totalGatedBlocks = 0
    private var totalGatedEnergy = 0.0

    // 4x Catmull-Rom True Peak estimator history
    private var tpPrev1L = 0f; private var tpPrev2L = 0f; private var tpPrev3L = 0f
    private var tpPrev1R = 0f; private var tpPrev2R = 0f; private var tpPrev3R = 0f
    private var maxTruePeakLin = 0f

    var momentaryLufs: Float = -70f
        private set
    var shortTermLufs: Float = -70f
        private set
    var integratedLufs: Float = -70f
        private set
    var truePeakDbTp: Float = -70f
        private set

    init {
        val fs = sampleRate.toDouble()
        // Exact BS.1770-4 Stage 1 (Shelf) bilinear transform
        val f1 = 1681.974450955533
        val gDb = 3.999843853973347
        val q1 = 0.7071752369554196
        val k1 = tan(PI * f1 / fs)
        val vh = 10.0.pow(gDb / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val d1 = 1.0 + k1 / q1 + k1 * k1
        s1b0 = (vh + vb * k1 / q1 + k1 * k1) / d1
        s1b1 = 2.0 * (k1 * k1 - vh) / d1
        s1b2 = (vh - vb * k1 / q1 + k1 * k1) / d1
        s1a1 = 2.0 * (k1 * k1 - 1.0) / d1
        s1a2 = (1.0 - k1 / q1 + k1 * k1) / d1

        // Exact BS.1770-4 Stage 2 (RLB HPF) bilinear transform
        val f2 = 38.13547087602444
        val q2 = 0.5003270373238773
        val k2 = tan(PI * f2 / fs)
        val d2 = 1.0 + k2 / q2 + k2 * k2
        s2b0 = 1.0 / d2
        s2b1 = -2.0 / d2
        s2b2 = 1.0 / d2
        s2a1 = 2.0 * (k2 * k2 - 1.0) / d2
        s2a2 = (1.0 - k2 / q2 + k2 * k2) / d2
    }

    fun reset() {
        s1z1L = 0.0; s1z2L = 0.0; s1z1R = 0.0; s1z2R = 0.0
        s2z1L = 0.0; s2z2L = 0.0; s2z1R = 0.0; s2z2R = 0.0
        ringEnergy.fill(0.0)
        ringIdx = 0
        ringCount = 0
        accumEnergy = 0.0
        accumCount = 0
        histCounts.fill(0)
        histEnergySum.fill(0.0)
        totalGatedBlocks = 0
        totalGatedEnergy = 0.0
        tpPrev1L = 0f; tpPrev2L = 0f; tpPrev3L = 0f
        tpPrev1R = 0f; tpPrev2R = 0f; tpPrev3R = 0f
        maxTruePeakLin = 0f
        momentaryLufs = -70f
        shortTermLufs = -70f
        integratedLufs = -70f
        truePeakDbTp = -70f
    }

    fun processSample(inL: Float, inR: Float) {
        // 1. Inter-sample True Peak (4-point Catmull-Rom midpoint evaluation)
        val midL = (-tpPrev3L + 9f * tpPrev2L + 9f * tpPrev1L - inL) * 0.0625f
        val midR = (-tpPrev3R + 9f * tpPrev2R + 9f * tpPrev1R - inR) * 0.0625f
        val tp = max(max(abs(inL), abs(inR)), max(abs(midL), abs(midR)))
        if (tp > maxTruePeakLin) {
            maxTruePeakLin = tp
            truePeakDbTp = (20f * log10(maxTruePeakLin.coerceAtLeast(1e-5f))).coerceIn(-70f, 12f)
        }
        tpPrev3L = tpPrev2L; tpPrev2L = tpPrev1L; tpPrev1L = inL
        tpPrev3R = tpPrev2R; tpPrev2R = tpPrev1R; tpPrev1R = inR

        // 2. K-Weighting Stage 1 + Stage 2
        val xL = inL.toDouble()
        val y1L = s1b0 * xL + s1z1L
        s1z1L = s1b1 * xL - s1a1 * y1L + s1z2L
        s1z2L = s1b2 * xL - s1a2 * y1L
        val kL = s2b0 * y1L + s2z1L
        s2z1L = s2b1 * y1L - s2a1 * kL + s2z2L
        s2z2L = s2b2 * y1L - s2a2 * kL

        val xR = inR.toDouble()
        val y1R = s1b0 * xR + s1z1R
        s1z1R = s1b1 * xR - s1a1 * y1R + s1z2R
        s1z2R = s1b2 * xR - s1a2 * y1R
        val kR = s2b0 * y1R + s2z1R
        s2z1R = s2b1 * y1R - s2a1 * kR + s2z2R
        s2z2R = s2b2 * y1R - s2a2 * kR

        accumEnergy += (kL * kL + kR * kR)
        accumCount++

        if (accumCount >= blockSamples) {
            val blockMeanPower = accumEnergy / accumCount.toDouble()
            accumEnergy = 0.0
            accumCount = 0

            ringEnergy[ringIdx] = blockMeanPower
            ringIdx = (ringIdx + 1) % 30
            if (ringCount < 30) ringCount++

            // Momentary (400 ms = 4 overlapping 100 ms blocks)
            val mBlocks = min(4, ringCount)
            var mSum = 0.0
            for (k in 0 until mBlocks) {
                val idx = (ringIdx - 1 - k + 30) % 30
                mSum += ringEnergy[idx]
            }
            val mPower = mSum / mBlocks.toDouble()
            momentaryLufs = powerToLufs(mPower)

            // Short-Term (3.0 s = 30 blocks)
            var stSum = 0.0
            for (k in 0 until ringCount) {
                val idx = (ringIdx - 1 - k + 30) % 30
                stSum += ringEnergy[idx]
            }
            val stPower = stSum / ringCount.toDouble()
            shortTermLufs = powerToLufs(stPower)

            // Integrated LUFS: push 400 ms block once >= 400 ms accumulated, apply -70 LUFS absolute & -10 LU relative gates
            if (ringCount >= 4 && momentaryLufs > -70f) {
                val bin = ((momentaryLufs + 70f) * 10f).toInt().coerceIn(0, 999)
                histCounts[bin]++
                histEnergySum[bin] += mPower
                totalGatedBlocks++
                totalGatedEnergy += mPower

                val absGatedMean = totalGatedEnergy / totalGatedBlocks.toDouble()
                val relGateLufs = powerToLufs(absGatedMean) - 10f
                val startBin = ((relGateLufs + 70f) * 10f).toInt().coerceIn(0, 999)
                var relCount = 0
                var relEnergy = 0.0
                for (b in startBin until 1000) {
                    relCount += histCounts[b]
                    relEnergy += histEnergySum[b]
                }
                if (relCount > 0) {
                    integratedLufs = powerToLufs(relEnergy / relCount.toDouble())
                }
            }
        }
    }

    private fun powerToLufs(power: Double): Float {
        if (power <= 1e-12) return -70f
        return (-0.691 + 10.0 * log10(power)).toFloat().coerceIn(-70f, 12f)
    }
}

class AuraMasterInstance(private val sampleRate: Float) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_MASTER

    // 1. Bus Glue params & state
    private var glueOn = true
    private var glueThreshDb = -14f
    private var glueRatio = 2.0f
    private var glueMakeupDb = 1.5f
    private val glueScHpf = ButterworthBiquadStereo()
    private var glueEnv = 0f
    private var glueGrDb = 0f
    private val glueAtk = (1.0 - exp(-1.0 / (0.010 * sampleRate))).toFloat()
    private val glueRel = (1.0 - exp(-1.0 / (0.120 * sampleRate))).toFloat()

    // 2. Stereo Imager + Mono Bass params & LR4 crossover
    private var monoBassFreq = 120f
    private var appliedMonoBassFreq = 120f
    private var stereoWidth = 1.0f
    private val monoLp1 = ButterworthBiquadStereo()
    private val monoLp2 = ButterworthBiquadStereo()
    private val monoHp1 = ButterworthBiquadStereo()
    private val monoHp2 = ButterworthBiquadStereo()

    // 3. Lookahead True-Peak Limiter (3 ms lookahead ring buffer + sliding peak window)
    private var driveDb = 2.0f
    private var ceilingDbTp = -1.0f
    private var releaseMs = 80f
    private val lookaheadSamples = (sampleRate * 0.003f).roundToInt().coerceIn(32, 256)
    private val delayL = FloatArray(lookaheadSamples)
    private val delayR = FloatArray(lookaheadSamples)
    private val peakRing = FloatArray(lookaheadSamples)
    private var delayCursor = 0
    private var limPrevL = 0f
    private var limPrevR = 0f
    private var limGainLin = 1f
    private var limGrDb = 0f

    // 4. ITU-R BS.1770-4 K-Weighted LUFS Meter
    private val lufsMeter = Bs1770LufsMeter(sampleRate)
    private var lastResetGen = AuraMasterTelemetryBus.currentResetGeneration()

    init {
        glueScHpf.setHighPass(90f, sampleRate)
        updateMonoCrossover(monoBassFreq)
    }

    private fun updateMonoCrossover(freq: Float) {
        appliedMonoBassFreq = freq
        monoLp1.setLowPass(freq, sampleRate)
        monoLp2.setLowPass(freq, sampleRate)
        monoHp1.setHighPass(freq, sampleRate)
        monoHp2.setHighPass(freq, sampleRate)
    }

    fun getMomentaryLufs(): Float = lufsMeter.momentaryLufs
    fun getShortTermLufs(): Float = lufsMeter.shortTermLufs
    fun getIntegratedLufs(): Float = lufsMeter.integratedLufs
    fun getTruePeakDbTp(): Float = lufsMeter.truePeakDbTp

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraMasterParams.GLUE_ON -> glueOn = value >= 0.5f
            AuraMasterParams.GLUE_THRESH -> glueThreshDb = value.coerceIn(-30f, 0f)
            AuraMasterParams.GLUE_RATIO -> glueRatio = if (value >= 0.5f) 4.0f else 2.0f
            AuraMasterParams.GLUE_MAKEUP -> glueMakeupDb = value.coerceIn(0f, 12f)
            AuraMasterParams.MONO_BASS_FREQ -> monoBassFreq = value.coerceIn(60f, 250f)
            AuraMasterParams.STEREO_WIDTH -> stereoWidth = value.coerceIn(0f, 2.0f)
            AuraMasterParams.DRIVE -> driveDb = value.coerceIn(0f, 18f)
            AuraMasterParams.CEILING -> ceilingDbTp = value.coerceIn(-3.0f, -0.1f)
            AuraMasterParams.RELEASE -> releaseMs = value.coerceIn(20f, 300f)
        }
    }

    override fun reset() {
        glueScHpf.reset()
        glueEnv = 0f; glueGrDb = 0f
        monoLp1.reset(); monoLp2.reset()
        monoHp1.reset(); monoHp2.reset()
        delayL.fill(0f); delayR.fill(0f); peakRing.fill(0f)
        delayCursor = 0
        limPrevL = 0f; limPrevR = 0f
        limGainLin = 1f; limGrDb = 0f
        lufsMeter.reset()
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val gen = AuraMasterTelemetryBus.currentResetGeneration()
        if (gen != lastResetGen) {
            lastResetGen = gen
            lufsMeter.reset()
        }

        if (abs(monoBassFreq - appliedMonoBassFreq) > 0.5f) {
            updateMonoCrossover(monoBassFreq)
        }

        val glueMakeupLin = 10.0.pow(glueMakeupDb / 20.0).toFloat()
        val driveLin = 10.0.pow(driveDb / 20.0).toFloat()
        val ceilingLin = 10.0.pow(ceilingDbTp / 20.0).toFloat()
        // Smooth lookahead attack over ~3 ms window so gain settles cleanly before peak exits delay line
        val limAtk = (1.0 - exp(-2.8 / lookaheadSamples.toDouble())).toFloat()
        val limRel = (1.0 - exp(-1.0 / ((releaseMs * 0.001) * sampleRate))).toFloat()

        var maxBlockGlueGr = 0f
        var maxBlockLimGr = 0f

        for (i in 0 until frames) {
            var sL = if (left[i].isFinite()) left[i] else 0f
            var sR = if (right[i].isFinite()) right[i] else 0f

            // Stage 1: SSL G-Bus style Glue Compressor with 90 Hz sidechain HPF
            if (glueOn) {
                val scL = glueScHpf.processL(sL)
                val scR = glueScHpf.processR(sR)
                val scLevel = max(abs(scL), abs(scR))
                glueEnv += (scLevel - glueEnv) * (if (scLevel > glueEnv) glueAtk else glueRel)
                val envDb = 20f * log10(glueEnv.coerceAtLeast(1e-5f))
                val knee = 4f
                val diff = envDb - glueThreshDb
                val grDb = when {
                    diff <= -knee * 0.5f -> 0f
                    diff >= knee * 0.5f -> diff * (1f - 1f / glueRatio)
                    else -> {
                        val x = diff + knee * 0.5f
                        (x * x / (2f * knee)) * (1f - 1f / glueRatio)
                    }
                }
                glueGrDb = grDb
                if (grDb > maxBlockGlueGr) maxBlockGlueGr = grDb
                val glueGain = 10.0.pow(-grDb / 20.0).toFloat() * glueMakeupLin
                sL *= glueGain
                sR *= glueGain
            } else {
                glueGrDb = 0f
            }

            // Stage 2: Stereo Imager + LR4 Mono Bass (< monoBassFreq forced strictly to mono)
            val loL = monoLp2.processL(monoLp1.processL(sL))
            val loR = monoLp2.processR(monoLp1.processR(sR))
            val hiL = monoHp2.processL(monoHp1.processL(sL))
            val hiR = monoHp2.processR(monoHp1.processR(sR))

            val loMono = (loL + loR) * 0.5f
            val hiMid = (hiL + hiR) * 0.5f
            val hiSide = (hiL - hiR) * 0.5f * stereoWidth
            sL = loMono + hiMid + hiSide
            sR = loMono + hiMid - hiSide

            // Stage 3: Lookahead True-Peak Limiter (3 ms delay + 2x inter-sample peak estimation)
            val drvL = sL * driveLin
            val drvR = sR * driveLin
            val midL = (drvL + limPrevL) * 0.5f * 1.06f // conservative 2x inter-sample peak headroom
            val midR = (drvR + limPrevR) * 0.5f * 1.06f
            val instPeak = max(max(abs(drvL), abs(drvR)), max(abs(midL), abs(midR)))
            limPrevL = drvL
            limPrevR = drvR

            val delayedL = delayL[delayCursor]
            val delayedR = delayR[delayCursor]
            delayL[delayCursor] = drvL
            delayR[delayCursor] = drvR
            peakRing[delayCursor] = instPeak
            delayCursor++
            if (delayCursor >= lookaheadSamples) delayCursor = 0

            // Find max peak across lookahead window (small pre-allocated array, zero allocs)
            var winPeak = instPeak
            for (k in 0 until lookaheadSamples) {
                val p = peakRing[k]
                if (p > winPeak) winPeak = p
            }

            val reqGain = if (winPeak > ceilingLin) ceilingLin / winPeak else 1f
            limGainLin = if (reqGain < limGainLin) {
                limGainLin + (reqGain - limGainLin) * limAtk
            } else {
                limGainLin + (reqGain - limGainLin) * limRel
            }

            var outL = delayedL * limGainLin
            var outR = delayedR * limGainLin
            // Safety brickwall clamp strictly enforcing ceiling dBTP
            val postPeak = max(abs(outL), abs(outR))
            if (postPeak > ceilingLin && postPeak > 1e-9f) {
                val trim = ceilingLin / postPeak
                outL *= trim
                outR *= trim
            }
            val currentGr = (-20f * log10(min(limGainLin, if (postPeak > ceilingLin) ceilingLin / postPeak else 1f).coerceAtLeast(1e-4f))).coerceAtLeast(0f)
            limGrDb = currentGr
            if (currentGr > maxBlockLimGr) maxBlockLimGr = currentGr

            if (!outL.isFinite()) outL = 0f
            if (!outR.isFinite()) outR = 0f
            left[i] = outL
            right[i] = outR

            // Stage 4: ITU-R BS.1770-4 K-Weighted LUFS & True Peak Metering
            lufsMeter.processSample(outL, outR)
        }

        AuraMasterTelemetryBus.momentaryLufs = lufsMeter.momentaryLufs
        AuraMasterTelemetryBus.shortTermLufs = lufsMeter.shortTermLufs
        AuraMasterTelemetryBus.integratedLufs = lufsMeter.integratedLufs
        AuraMasterTelemetryBus.truePeakDbTp = lufsMeter.truePeakDbTp
        AuraMasterTelemetryBus.glueGrDb = maxBlockGlueGr
        AuraMasterTelemetryBus.limiterGrDb = maxBlockLimGr
    }
}

object AuraMasterPlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_MASTER,
        name = "AuraMaster",
        shortDescription = "Мастеринг-комбайн: Glue Bus + Mono Bass/Stereo + True-Peak Limiter + LUFS",
        kind = PluginKind.EFFECT,
        category = PluginCategory.MASTERING,
        badge = "MASTER",
        accentColor = 0xFF22C55EL,
        parameters = listOf(
            PluginParamSpec(AuraMasterParams.GLUE_ON, "Glue Bus", 0f, 1f, 1f, valueLabels = listOf("Выкл", "Вкл")),
            PluginParamSpec(AuraMasterParams.GLUE_THRESH, "Glue", -30f, 0f, -14f, "dB", formatter = { String.format(Locale.US, "%.1f dB", it) }),
            PluginParamSpec(AuraMasterParams.GLUE_RATIO, "Ratio", 0f, 1f, 0f, valueLabels = listOf("2:1", "4:1")),
            PluginParamSpec(AuraMasterParams.GLUE_MAKEUP, "Makeup", 0f, 12f, 1.5f, "dB", formatter = { String.format(Locale.US, "+%.1f dB", it) }),
            PluginParamSpec(AuraMasterParams.MONO_BASS_FREQ, "Mono Bass", 60f, 250f, 120f, "Hz", formatter = { "${it.roundToInt()} Hz" }),
            PluginParamSpec(AuraMasterParams.STEREO_WIDTH, "Width", 0f, 2.0f, 1.05f, formatter = { "${(it * 100f).roundToInt()}%" }),
            PluginParamSpec(AuraMasterParams.DRIVE, "Drive", 0f, 18f, 3.0f, "dB", formatter = { String.format(Locale.US, "+%.1f dB", it) }),
            PluginParamSpec(AuraMasterParams.CEILING, "Ceiling", -3.0f, -0.1f, -1.0f, "dBTP", formatter = { String.format(Locale.US, "%.1f dBTP", it) }),
            PluginParamSpec(AuraMasterParams.RELEASE, "Release", 20f, 300f, 90f, "ms", formatter = { "${it.roundToInt()} ms" }),
            PluginParamSpec(AuraMasterParams.TARGET_LUFS, "Цель LUFS", 0f, 2f, 0f, valueLabels = StreamingLufsTarget.entries.map { it.label })
        ),
        quickTileParamIds = listOf(
            AuraMasterParams.DRIVE,
            AuraMasterParams.GLUE_THRESH,
            AuraMasterParams.STEREO_WIDTH,
            AuraMasterParams.CEILING
        ),
        presets = listOf(
            AuraPluginPreset(
                id = "streaming_balanced",
                name = "Streaming Balanced (-14 LUFS)",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -14f, AuraMasterParams.GLUE_RATIO to 0f, AuraMasterParams.GLUE_MAKEUP to 1.5f,
                    AuraMasterParams.MONO_BASS_FREQ to 120f, AuraMasterParams.STEREO_WIDTH to 1.08f,
                    AuraMasterParams.DRIVE to 3.0f, AuraMasterParams.CEILING to -1.0f, AuraMasterParams.RELEASE to 90f, AuraMasterParams.TARGET_LUFS to 0f
                )
            ),
            AuraPluginPreset(
                id = "tiktok_club_loud",
                name = "TikTok / Club Loud (-9 LUFS)",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -18f, AuraMasterParams.GLUE_RATIO to 1f, AuraMasterParams.GLUE_MAKEUP to 3.0f,
                    AuraMasterParams.MONO_BASS_FREQ to 140f, AuraMasterParams.STEREO_WIDTH to 1.18f,
                    AuraMasterParams.DRIVE to 8.5f, AuraMasterParams.CEILING to -0.3f, AuraMasterParams.RELEASE to 55f, AuraMasterParams.TARGET_LUFS to 2f
                )
            ),
            AuraPluginPreset(
                id = "noir_jazz_warm_glue",
                name = "Noir Jazz Warm Glue",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -16f, AuraMasterParams.GLUE_RATIO to 0f, AuraMasterParams.GLUE_MAKEUP to 2.0f,
                    AuraMasterParams.MONO_BASS_FREQ to 95f, AuraMasterParams.STEREO_WIDTH to 1.02f,
                    AuraMasterParams.DRIVE to 1.5f, AuraMasterParams.CEILING to -1.2f, AuraMasterParams.RELEASE to 160f, AuraMasterParams.TARGET_LUFS to 1f
                )
            ),
            AuraPluginPreset(
                id = "hiphop_punchy",
                name = "Hip-Hop Punchy",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -15f, AuraMasterParams.GLUE_RATIO to 1f, AuraMasterParams.GLUE_MAKEUP to 2.5f,
                    AuraMasterParams.MONO_BASS_FREQ to 150f, AuraMasterParams.STEREO_WIDTH to 1.12f,
                    AuraMasterParams.DRIVE to 6.5f, AuraMasterParams.CEILING to -0.5f, AuraMasterParams.RELEASE to 65f, AuraMasterParams.TARGET_LUFS to 2f
                )
            ),
            AuraPluginPreset(
                id = "transparent_limiter",
                name = "Transparent Limiter Only",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 0f, AuraMasterParams.GLUE_THRESH to -12f, AuraMasterParams.GLUE_RATIO to 0f, AuraMasterParams.GLUE_MAKEUP to 0f,
                    AuraMasterParams.MONO_BASS_FREQ to 80f, AuraMasterParams.STEREO_WIDTH to 1.0f,
                    AuraMasterParams.DRIVE to 2.0f, AuraMasterParams.CEILING to -1.0f, AuraMasterParams.RELEASE to 120f, AuraMasterParams.TARGET_LUFS to 0f
                )
            ),
            AuraPluginPreset(
                id = "wide_electronic",
                name = "Wide Electronic",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -17f, AuraMasterParams.GLUE_RATIO to 1f, AuraMasterParams.GLUE_MAKEUP to 2.8f,
                    AuraMasterParams.MONO_BASS_FREQ to 135f, AuraMasterParams.STEREO_WIDTH to 1.38f,
                    AuraMasterParams.DRIVE to 7.0f, AuraMasterParams.CEILING to -0.5f, AuraMasterParams.RELEASE to 60f, AuraMasterParams.TARGET_LUFS to 2f
                )
            ),
            AuraPluginPreset(
                id = "lofi_warm_master",
                name = "Lo-Fi Warm Master",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -18f, AuraMasterParams.GLUE_RATIO to 0f, AuraMasterParams.GLUE_MAKEUP to 2.5f,
                    AuraMasterParams.MONO_BASS_FREQ to 160f, AuraMasterParams.STEREO_WIDTH to 0.92f,
                    AuraMasterParams.DRIVE to 3.5f, AuraMasterParams.CEILING to -1.0f, AuraMasterParams.RELEASE to 180f, AuraMasterParams.TARGET_LUFS to 0f
                )
            ),
            AuraPluginPreset(
                id = "vocal_podcast_clean",
                name = "Vocal / Podcast Clean",
                params = mapOf(
                    AuraMasterParams.GLUE_ON to 1f, AuraMasterParams.GLUE_THRESH to -16f, AuraMasterParams.GLUE_RATIO to 0f, AuraMasterParams.GLUE_MAKEUP to 2.0f,
                    AuraMasterParams.MONO_BASS_FREQ to 180f, AuraMasterParams.STEREO_WIDTH to 1.0f,
                    AuraMasterParams.DRIVE to 4.0f, AuraMasterParams.CEILING to -1.0f, AuraMasterParams.RELEASE to 110f, AuraMasterParams.TARGET_LUFS to 1f
                )
            )
        )
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraMasterInstance(sampleRate)
}
