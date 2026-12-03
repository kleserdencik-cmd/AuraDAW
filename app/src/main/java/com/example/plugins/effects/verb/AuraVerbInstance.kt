package com.example.plugins.effects.verb

import com.example.audio.FastDspMath
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import kotlin.math.PI
import kotlin.math.abs

/**
 * Lock-free live metering bus for [AuraVerbScreen] decay/tail visualizer (zero allocations).
 */
object AuraVerbMeterBus {
    @Volatile var inputLevel: Float = 0f
        private set
    @Volatile var tailLevel: Float = 0f
        private set

    fun publish(inPeak: Float, wetPeak: Float) {
        inputLevel = inputLevel * 0.72f + inPeak.coerceIn(0f, 1.2f) * 0.28f
        tailLevel = tailLevel * 0.80f + wetPeak.coerceIn(0f, 1.2f) * 0.20f
    }
}

/**
 * Flagship Studio Algorithmic Reverb Plugin (`aura_verb`) inspired by
 * Valhalla VintageVerb / Supermassive.
 */
object AuraVerbPlugin : AuraEffectPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_VERB,
        name = "AuraVerb",
        shortDescription = "Флагманский алгоритмический ревербератор (Dattorro Plate + Hadamard FDN, Eco 22k / 44k / HQ, Shimmer, Freeze)",
        kind = PluginKind.EFFECT,
        category = PluginCategory.SPACE,
        badge = "REVERB",
        accentColor = 0xFF06B6D4L,
        parameters = AuraVerbParams.allSpecs,
        quickTileParamIds = listOf(
            AuraVerbParams.MIX,
            AuraVerbParams.DECAY,
            AuraVerbParams.PREDELAY,
            AuraVerbParams.HIGH_CUT
        ),
        presets = AuraVerbPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance =
        AuraVerbInstance(sampleRate)
}

/**
 * RT-safe stereo algorithmic reverb instance:
 * - 3 Quality modes:
 *   * `Eco 22k` (default): 2× downsampled reverb tank (`sampleRate * 0.5f`) with 9.5 kHz anti-aliasing LP
 *     and linear upsampling; dry signal remains untouched at full `sampleRate` (~50% lower CPU!).
 *   * `Eco 44k`: full-rate 4×4 Hadamard FDN / Dattorro Plate.
 *   * `HQ 44k`: full-rate 8×8 Hadamard FDN / Dattorro Plate.
 * - Strictly zero heap allocations inside `processStereo()`, one-pole smoothing, and `1e-15f` denormal flush.
 */
class AuraVerbInstance(private val sampleRate: Float) : AuraEffectInstance {

    override val pluginId: String = AuraPluginIds.AURA_VERB

    companion object {
        private const val CONTROL_BLOCK = 64
        private const val HALF_CONTROL_BLOCK = CONTROL_BLOCK / 2 + 2
        private val TWO_PI = (2.0 * PI).toFloat()
    }

    private val halfRate: Float = sampleRate * 0.5f

    // Anti-aliasing 1-pole LP (~9.2 kHz @ 22.05kHz half-rate, combined with 2-sample boxcar average)
    private val aaLpCoeff: Float = (1f - verbFastExpNeg(-TWO_PI * 9200f / sampleRate)).coerceIn(0.35f, 0.92f)
    private var aaLpL = 0f
    private var aaLpR = 0f
    private var prevWetHalfL = 0f
    private var prevWetHalfR = 0f

    // Pre-allocated Power-of-Two PreDelay stereo ring buffers (Full-rate & Half-rate -> & mask, ZERO %)
    private val preDelayCap = nextPowerOfTwo((sampleRate * 0.30f).toInt().coerceAtLeast(4096))
    private val preDelayMask = preDelayCap - 1
    private val preDelayL = FloatArray(preDelayCap)
    private val preDelayR = FloatArray(preDelayCap)
    private var preWriteIdx = 0

    private val preDelayHalfCap = nextPowerOfTwo((halfRate * 0.30f).toInt().coerceAtLeast(2048))
    private val preDelayHalfMask = preDelayHalfCap - 1
    private val preDelayHalfL = FloatArray(preDelayHalfCap)
    private val preDelayHalfR = FloatArray(preDelayHalfCap)
    private var preWriteHalfIdx = 0

    // Full-rate (44.1k) & Half-rate (22.05k) studio reverb cores (pre-allocated once, ZERO RT allocs)
    private val plateEngineFull = DattorroPlateEngine(sampleRate)
    private val fdnEngineFull = HadamardFdnEngine(sampleRate)
    private val plateEngineHalf = DattorroPlateEngine(halfRate)
    private val fdnEngineHalf = HadamardFdnEngine(halfRate)

    // Pre-allocated control-block scratch buffers (ZERO RT allocations!)
    private val subPreL = FloatArray(CONTROL_BLOCK)
    private val subPreR = FloatArray(CONTROL_BLOCK)
    private val subWetL = FloatArray(CONTROL_BLOCK)
    private val subWetR = FloatArray(CONTROL_BLOCK)

    private val halfInL = FloatArray(HALF_CONTROL_BLOCK)
    private val halfInR = FloatArray(HALF_CONTROL_BLOCK)
    private val halfPreL = FloatArray(HALF_CONTROL_BLOCK)
    private val halfPreR = FloatArray(HALF_CONTROL_BLOCK)
    private val halfWetL = FloatArray(HALF_CONTROL_BLOCK)
    private val halfWetR = FloatArray(HALF_CONTROL_BLOCK)

    // Output tone filters (LowCut HPF & HighCut LPF) + DC guard
    private var wetHpL = 0f
    private var wetHpR = 0f
    private var wetLpL = 0f
    private var wetLpR = 0f

    // Volatile parameter cache (lock-free UI -> Audio)
    @Volatile private var pMode = AuraVerbMode.HALL
    @Volatile private var pMix = 0.34f
    @Volatile private var pDecay = 2.8f
    @Volatile private var pPreDelayMs = 24f
    @Volatile private var pSize = 1.0f
    @Volatile private var pModDepth = 0.32f
    @Volatile private var pModRate = 0.65f
    @Volatile private var pLowCut = AuraVerbParams.hzToLowCutNorm(110f)
    @Volatile private var pHighCut = AuraVerbParams.hzToHighCutNorm(9500f)
    @Volatile private var pDamping = 0.38f
    @Volatile private var pShimmerAmt = 0.42f
    @Volatile private var pFreeze = false
    @Volatile private var pQuality = AuraVerbQuality.ECO_22K

    private var lastQuality = AuraVerbQuality.ECO_22K

    // Control-rate smoothed parameters (eliminates zipper noise during finger drags)
    private var smoothMix = pMix
    private var smoothPreDelayMs = pPreDelayMs
    private var smoothDecay = pDecay
    private var smoothLowCut = pLowCut
    private var smoothHighCut = pHighCut
    private var smoothDamping = pDamping
    private var smoothShimmer = pShimmerAmt
    private var silentFrames = 16384

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraVerbParams.MODE -> pMode = AuraVerbMode.fromParam(value)
            AuraVerbParams.MIX -> pMix = value.coerceIn(0f, 1f)
            AuraVerbParams.DECAY -> pDecay = value.coerceIn(0.2f, 20.0f)
            AuraVerbParams.PREDELAY -> pPreDelayMs = value.coerceIn(0f, 250f)
            AuraVerbParams.SIZE -> pSize = value.coerceIn(0.4f, 1.5f)
            AuraVerbParams.MOD_DEPTH -> pModDepth = value.coerceIn(0f, 1f)
            AuraVerbParams.MOD_RATE -> pModRate = value.coerceIn(0.05f, 4.0f)
            AuraVerbParams.LOW_CUT -> pLowCut = value.coerceIn(0f, 1f)
            AuraVerbParams.HIGH_CUT -> pHighCut = value.coerceIn(0f, 1f)
            AuraVerbParams.DAMPING -> pDamping = value.coerceIn(0f, 1f)
            AuraVerbParams.SHIMMER_AMT -> pShimmerAmt = value.coerceIn(0f, 1f)
            AuraVerbParams.FREEZE -> pFreeze = value >= 0.5f
            AuraVerbParams.QUALITY -> pQuality = AuraVerbQuality.fromParam(value)
            "param1" -> pMix = value.coerceIn(0f, 1f)
            "param2" -> pDecay = 0.2f + value.coerceIn(0f, 1f) * 19.8f
            "param3" -> pPreDelayMs = value.coerceIn(0f, 1f) * 250f
        }
    }

    override fun reset() {
        preDelayL.fill(0f)
        preDelayR.fill(0f)
        preWriteIdx = 0
        preDelayHalfL.fill(0f)
        preDelayHalfR.fill(0f)
        preWriteHalfIdx = 0
        aaLpL = 0f; aaLpR = 0f
        prevWetHalfL = 0f; prevWetHalfR = 0f
        wetHpL = 0f; wetHpR = 0f
        wetLpL = 0f; wetLpR = 0f
        plateEngineFull.reset()
        fdnEngineFull.reset()
        plateEngineHalf.reset()
        fdnEngineHalf.reset()
        silentFrames = 16384
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        val n = minOf(frames, left.size, right.size)

        val mode = pMode
        val targetMix = pMix
        val targetDecay = pDecay
        val targetPreMs = pPreDelayMs
        val size = pSize
        val modDepth = pModDepth
        val modRate = pModRate
        val targetLowCut = pLowCut
        val targetHighCut = pHighCut
        val targetDamping = pDamping
        val targetShimmer = pShimmerAmt
        val freeze = pFreeze
        val quality = pQuality

        // Clean transition when toggling between 22kHz half-rate and 44kHz full-rate
        if (quality != lastQuality) {
            val wasHalf = lastQuality == AuraVerbQuality.ECO_22K
            val nowHalf = quality == AuraVerbQuality.ECO_22K
            if (wasHalf != nowHalf) {
                aaLpL = 0f; aaLpR = 0f
                prevWetHalfL = 0f; prevWetHalfR = 0f
                if (nowHalf) {
                    preDelayHalfL.fill(0f); preDelayHalfR.fill(0f)
                    plateEngineHalf.reset(); fdnEngineHalf.reset()
                } else {
                    preDelayL.fill(0f); preDelayR.fill(0f)
                    plateEngineFull.reset(); fdnEngineFull.reset()
                }
            }
            lastQuality = quality
        }

        // Fast-bypass when both input block and reverb tail have fully decayed to silence
        if (!freeze && silentFrames >= 16384) {
            var blockPeakCheck = 0f
            for (i in 0 until n) {
                val aL = abs(left[i])
                val aR = abs(right[i])
                if (aL > blockPeakCheck) blockPeakCheck = aL
                if (aR > blockPeakCheck) blockPeakCheck = aR
            }
            if (blockPeakCheck < 1e-5f) {
                AuraVerbMeterBus.publish(0f, 0f)
                return
            }
            silentFrames = 0
        }

        val isHalfRate = quality == AuraVerbQuality.ECO_22K
        val hqMode = quality == AuraVerbQuality.HQ_44K
        val isPlate = mode == AuraVerbMode.PLATE
        val ctrlSmooth = 0.16f

        var hpLState = wetHpL
        var hpRState = wetHpR
        var lpLState = wetLpL
        var lpRState = wetLpR

        var inPeak = 0f
        var wetPeak = 0f
        var offset = 0

        if (isHalfRate) {
            // ==================== ECO 22k: 2× DOWNSAMPLED REVERB TANK (DRY STAYS FULL-RATE!) ====================
            val preL = preDelayHalfL
            val preR = preDelayHalfR
            val preMask = preDelayHalfMask
            var wPre = preWriteHalfIdx
            val hInL = halfInL
            val hInR = halfInR
            val hPreL = halfPreL
            val hPreR = halfPreR
            val hWetL = halfWetL
            val hWetR = halfWetR
            val sWetL = subWetL
            val sWetR = subWetR
            val aaC = aaLpCoeff
            var aaL = aaLpL
            var aaR = aaLpR
            var prevWL = prevWetHalfL
            var prevWR = prevWetHalfR
            val maxPreHalf = (preDelayHalfCap - 4).toFloat()

            while (offset < n) {
                val subLen = minOf(CONTROL_BLOCK, n - offset)
                val invSub = 1f / subLen.toFloat()

                val prevMix = smoothMix
                val prevPreMs = smoothPreDelayMs

                smoothMix += (targetMix - smoothMix) * ctrlSmooth
                smoothPreDelayMs += (targetPreMs - smoothPreDelayMs) * 0.10f
                smoothDecay += (targetDecay - smoothDecay) * ctrlSmooth
                smoothLowCut += (targetLowCut - smoothLowCut) * ctrlSmooth
                smoothHighCut += (targetHighCut - smoothHighCut) * ctrlSmooth
                smoothDamping += (targetDamping - smoothDamping) * ctrlSmooth
                smoothShimmer += (targetShimmer - smoothShimmer) * ctrlSmooth

                val lowCutHz = (20f * verbFastPow2(smoothLowCut * 5.321928f)).coerceIn(25f, 800f)
                val highCutHz = (1500f * verbFastPow2(smoothHighCut * 3.5849625f)).coerceIn(1500f, 18000f)
                val effHighCut = minOf(if (mode == AuraVerbMode.NOIR_DARK) minOf(highCutHz, 3500f) else highCutHz, 10200f)

                val hpCoeff = (1f - verbFastExpNeg(-TWO_PI * lowCutHz / sampleRate)).coerceIn(0.002f, 0.35f)
                val lpCoeff = (1f - verbFastExpNeg(-TWO_PI * effHighCut / sampleRate)).coerceIn(0.03f, 0.99f)

                if (isPlate) {
                    plateEngineHalf.prepareSubBlock(
                        decaySec = smoothDecay,
                        size = size,
                        damping = smoothDamping,
                        modDepth = modDepth,
                        modRateHz = modRate
                    )
                } else {
                    fdnEngineHalf.prepareSubBlock(
                        mode = mode,
                        decaySec = smoothDecay,
                        size = size,
                        damping = smoothDamping,
                        lowCutHz = lowCutHz,
                        highCutHz = effHighCut,
                        modDepth = modDepth,
                        modRateHz = modRate,
                        shimmerAmt = smoothShimmer,
                        hqMode = false
                    )
                }

                // 1. 2× Downsampling with Anti-Aliasing LP (~9.2 kHz + 2-tap boxcar zero at Nyquist)
                val pairCount = subLen ushr 1
                val hasOddTail = (subLen and 1) != 0
                for (k in 0 until pairCount) {
                    val idx0 = offset + (k shl 1)
                    val idx1 = idx0 + 1
                    val xL0 = left[idx0].coerceIn(-3f, 3f)
                    val xR0 = right[idx0].coerceIn(-3f, 3f)
                    val xL1 = left[idx1].coerceIn(-3f, 3f)
                    val xR1 = right[idx1].coerceIn(-3f, 3f)

                    val p0 = maxOf(abs(xL0), abs(xR0))
                    val p1 = maxOf(abs(xL1), abs(xR1))
                    if (p0 > inPeak) inPeak = p0
                    if (p1 > inPeak) inPeak = p1

                    aaL += aaC * (xL0 - aaL)
                    aaL += aaC * (xL1 - aaL)
                    aaR += aaC * (xR0 - aaR)
                    aaR += aaC * (xR1 - aaR)

                    hInL[k] = (aaL + (xL0 + xL1) * 0.5f) * 0.5f
                    hInR[k] = (aaR + (xR0 + xR1) * 0.5f) * 0.5f
                }
                var halfLen = pairCount
                if (hasOddTail) {
                    val idxLast = offset + subLen - 1
                    val xL = left[idxLast].coerceIn(-3f, 3f)
                    val xR = right[idxLast].coerceIn(-3f, 3f)
                    val pLast = maxOf(abs(xL), abs(xR))
                    if (pLast > inPeak) inPeak = pLast
                    aaL += aaC * (xL - aaL)
                    aaR += aaC * (xR - aaR)
                    hInL[halfLen] = aaL
                    hInR[halfLen] = aaR
                    halfLen++
                }

                // 2. Half-rate Pre-delay stage
                val prevPreSamples = (prevPreMs * 0.001f * halfRate).coerceIn(0f, maxPreHalf)
                val endPreSamples = (smoothPreDelayMs * 0.001f * halfRate).coerceIn(0f, maxPreHalf)
                val skipPre = targetPreMs < 0.1f && prevPreSamples < 1f && endPreSamples < 1f
                if (skipPre) {
                    for (k in 0 until halfLen) {
                        hPreL[k] = hInL[k]
                        hPreR[k] = hInR[k]
                    }
                } else {
                    var curPre = prevPreSamples
                    val preStep = (endPreSamples - prevPreSamples) / halfLen.coerceAtLeast(1).toFloat()
                    for (k in 0 until halfLen) {
                        val dL = hInL[k]
                        val dR = hInR[k]
                        preL[wPre] = dL
                        preR[wPre] = dR
                        if (curPre < 1f) {
                            hPreL[k] = dL
                            hPreR[k] = dR
                        } else {
                            val pos = wPre - curPre
                            var i0 = pos.toInt(); if (pos < i0) i0 -= 1
                            val frac = pos - i0
                            val idx0 = i0 and preMask
                            val idx1 = (i0 + 1) and preMask
                            val l0 = preL[idx0]; hPreL[k] = l0 + (preL[idx1] - l0) * frac
                            val r0 = preR[idx0]; hPreR[k] = r0 + (preR[idx1] - r0) * frac
                        }
                        wPre = (wPre + 1) and preMask
                        curPre += preStep
                    }
                }

                // 3. Process half-rate reverb tank (1× per 2 samples!)
                if (isPlate) {
                    plateEngineHalf.processSubBlock(hPreL, hPreR, hWetL, hWetR, halfLen, freeze)
                } else {
                    fdnEngineHalf.processSubBlock(hPreL, hPreR, hWetL, hWetR, halfLen, freeze, hqMode = false)
                }

                // 4. Linear Upsampling back to full-rate (pair -> [avg(prev, cur), cur])
                for (k in 0 until pairCount) {
                    val wL = hWetL[k]
                    val wR = hWetR[k]
                    val out0 = k shl 1
                    sWetL[out0] = (prevWL + wL) * 0.5f
                    sWetR[out0] = (prevWR + wR) * 0.5f
                    sWetL[out0 + 1] = wL
                    sWetR[out0 + 1] = wR
                    prevWL = wL
                    prevWR = wR
                }
                if (hasOddTail) {
                    val wL = hWetL[pairCount]
                    val wR = hWetR[pairCount]
                    sWetL[subLen - 1] = (prevWL + wL) * 0.5f
                    sWetR[subLen - 1] = (prevWR + wR) * 0.5f
                    prevWL = wL
                    prevWR = wR
                }

                // 5. Full-rate Wet tone-shaping + mix with UNTOUCHED full-rate Dry signal
                var curMix = prevMix
                val mixStep = (smoothMix - prevMix) * invSub
                for (s in 0 until subLen) {
                    val idx = offset + s
                    val dryL = left[idx]
                    val dryR = right[idx]

                    val rawWL = sWetL[s]
                    val rawWR = sWetR[s]

                    hpLState += hpCoeff * (rawWL - hpLState)
                    hpRState += hpCoeff * (rawWR - hpRState)
                    val hpL = rawWL - hpLState
                    val hpR = rawWR - hpRState

                    lpLState += lpCoeff * (hpL - lpLState)
                    lpRState += lpCoeff * (hpR - lpRState)

                    val wL = verbSoftClipHot(lpLState * 0.90f)
                    val wR = verbSoftClipHot(lpRState * 0.90f)
                    val wAbs = maxOf(abs(wL), abs(wR))
                    if (wAbs > wetPeak) wetPeak = wAbs

                    val m = curMix
                    val dryGain = 1f - m * m * 0.85f
                    val wetGain = m * (1.24f - 0.28f * m)

                    val outL = FastDspMath.softKneeLimit085((dryL * dryGain + wL * wetGain) * 0.92f)
                    val outR = FastDspMath.softKneeLimit085((dryR * dryGain + wR * wetGain) * 0.92f)
                    left[idx] = if (outL.isFinite()) outL else 0f
                    right[idx] = if (outR.isFinite()) outR else 0f
                    curMix += mixStep
                }

                offset += subLen
            }

            preWriteHalfIdx = wPre
            aaLpL = verbFlush(aaL); aaLpR = verbFlush(aaR)
            prevWetHalfL = verbFlush(prevWL); prevWetHalfR = verbFlush(prevWR)
        } else {
            // ==================== ECO 44k (4×4) & HQ 44k (8×8): FULL-RATE PATH ====================
            val preL = preDelayL
            val preR = preDelayR
            val preMask = preDelayMask
            var wPre = preWriteIdx
            val sPreL = subPreL
            val sPreR = subPreR
            val sWetL = subWetL
            val sWetR = subWetR
            val maxPreFull = (preDelayCap - 4).toFloat()

            while (offset < n) {
                val subLen = minOf(CONTROL_BLOCK, n - offset)
                val invSub = 1f / subLen.toFloat()

                val prevMix = smoothMix
                val prevPreMs = smoothPreDelayMs

                smoothMix += (targetMix - smoothMix) * ctrlSmooth
                smoothPreDelayMs += (targetPreMs - smoothPreDelayMs) * 0.10f
                smoothDecay += (targetDecay - smoothDecay) * ctrlSmooth
                smoothLowCut += (targetLowCut - smoothLowCut) * ctrlSmooth
                smoothHighCut += (targetHighCut - smoothHighCut) * ctrlSmooth
                smoothDamping += (targetDamping - smoothDamping) * ctrlSmooth
                smoothShimmer += (targetShimmer - smoothShimmer) * ctrlSmooth

                val lowCutHz = (20f * verbFastPow2(smoothLowCut * 5.321928f)).coerceIn(25f, 800f)
                val highCutHz = (1500f * verbFastPow2(smoothHighCut * 3.5849625f)).coerceIn(1500f, 18000f)
                val effHighCut = if (mode == AuraVerbMode.NOIR_DARK) minOf(highCutHz, 3500f) else highCutHz

                val hpCoeff = (1f - verbFastExpNeg(-TWO_PI * lowCutHz / sampleRate)).coerceIn(0.002f, 0.35f)
                val lpCoeff = (1f - verbFastExpNeg(-TWO_PI * effHighCut / sampleRate)).coerceIn(0.03f, 0.99f)

                if (isPlate) {
                    plateEngineFull.prepareSubBlock(
                        decaySec = smoothDecay,
                        size = size,
                        damping = smoothDamping,
                        modDepth = modDepth,
                        modRateHz = modRate
                    )
                } else {
                    fdnEngineFull.prepareSubBlock(
                        mode = mode,
                        decaySec = smoothDecay,
                        size = size,
                        damping = smoothDamping,
                        lowCutHz = lowCutHz,
                        highCutHz = highCutHz,
                        modDepth = modDepth,
                        modRateHz = modRate,
                        shimmerAmt = smoothShimmer,
                        hqMode = hqMode
                    )
                }

                val prevPreSamples = (prevPreMs * 0.001f * sampleRate).coerceIn(0f, maxPreFull)
                val endPreSamples = (smoothPreDelayMs * 0.001f * sampleRate).coerceIn(0f, maxPreFull)
                val skipPreDelay = targetPreMs < 0.05f && prevPreSamples < 1f && endPreSamples < 1f
                if (skipPreDelay) {
                    for (s in 0 until subLen) {
                        val idx = offset + s
                        val dryL = left[idx].coerceIn(-3f, 3f)
                        val dryR = right[idx].coerceIn(-3f, 3f)
                        val dryAbs = maxOf(abs(dryL), abs(dryR))
                        if (dryAbs > inPeak) inPeak = dryAbs
                        sPreL[s] = dryL
                        sPreR[s] = dryR
                    }
                } else {
                    var curPre = prevPreSamples
                    val preStep = (endPreSamples - prevPreSamples) * invSub
                    for (s in 0 until subLen) {
                        val idx = offset + s
                        val dryL = left[idx].coerceIn(-3f, 3f)
                        val dryR = right[idx].coerceIn(-3f, 3f)
                        val dryAbs = maxOf(abs(dryL), abs(dryR))
                        if (dryAbs > inPeak) inPeak = dryAbs

                        preL[wPre] = dryL
                        preR[wPre] = dryR

                        if (curPre < 1f) {
                            sPreL[s] = dryL
                            sPreR[s] = dryR
                        } else {
                            val pos = wPre - curPre
                            var i0 = pos.toInt(); if (pos < i0) i0 -= 1
                            val frac = pos - i0
                            val idx0 = i0 and preMask
                            val idx1 = (i0 + 1) and preMask
                            val l0 = preL[idx0]; sPreL[s] = l0 + (preL[idx1] - l0) * frac
                            val r0 = preR[idx0]; sPreR[s] = r0 + (preR[idx1] - r0) * frac
                        }

                        wPre = (wPre + 1) and preMask
                        curPre += preStep
                    }
                }

                if (isPlate) {
                    plateEngineFull.processSubBlock(sPreL, sPreR, sWetL, sWetR, subLen, freeze)
                } else {
                    fdnEngineFull.processSubBlock(sPreL, sPreR, sWetL, sWetR, subLen, freeze, hqMode)
                }

                var curMix = prevMix
                val mixStep = (smoothMix - prevMix) * invSub
                for (s in 0 until subLen) {
                    val idx = offset + s
                    val dryL = left[idx]
                    val dryR = right[idx]

                    val rawWL = sWetL[s]
                    val rawWR = sWetR[s]

                    hpLState += hpCoeff * (rawWL - hpLState)
                    hpRState += hpCoeff * (rawWR - hpRState)
                    val hpL = rawWL - hpLState
                    val hpR = rawWR - hpRState

                    lpLState += lpCoeff * (hpL - lpLState)
                    lpRState += lpCoeff * (hpR - lpRState)

                    val wL = verbSoftClipHot(lpLState * 0.90f)
                    val wR = verbSoftClipHot(lpRState * 0.90f)
                    val wAbs = maxOf(abs(wL), abs(wR))
                    if (wAbs > wetPeak) wetPeak = wAbs

                    val m = curMix
                    val dryGain = 1f - m * m * 0.85f
                    val wetGain = m * (1.24f - 0.28f * m)

                    val outL = FastDspMath.softKneeLimit085((dryL * dryGain + wL * wetGain) * 0.92f)
                    val outR = FastDspMath.softKneeLimit085((dryR * dryGain + wR * wetGain) * 0.92f)
                    left[idx] = if (outL.isFinite()) outL else 0f
                    right[idx] = if (outR.isFinite()) outR else 0f
                    curMix += mixStep
                }

                offset += subLen
            }

            preWriteIdx = wPre
        }

        wetHpL = verbFlush(hpLState); wetHpR = verbFlush(hpRState)
        wetLpL = verbFlush(lpLState); wetLpR = verbFlush(lpRState)

        if (freeze || inPeak > 1e-5f || wetPeak > 1e-5f) {
            silentFrames = 0
        } else {
            silentFrames = (silentFrames + n).coerceAtMost(16384)
        }

        AuraVerbMeterBus.publish(inPeak, wetPeak)
    }
}
