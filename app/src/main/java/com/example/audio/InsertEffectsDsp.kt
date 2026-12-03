package com.example.audio

import com.example.data.EffectType
import kotlin.math.abs

/**
 * Stateful real-time stereo DSP Insert FX processors per effect slot.
 */
interface StereoEffectProcessor {
    fun process(
        left: FloatArray,
        right: FloatArray,
        frameCount: Int,
        spec: InsertFxSpec,
        bpm: Double
    )
    fun reset()
}

internal inline fun fxFlush(x: Float): Float =
    if (!x.isFinite() || abs(x) < 1e-15f) 0f else x

internal inline fun fxFastTanh(x: Float): Float {
    val c = x.coerceIn(-3.0f, 3.0f)
    val x2 = c * c
    return c * (27f + x2) / (27f + 9f * x2)
}

internal inline fun fxFastSin01(phase01: Float): Float {
    val x = phase01 * 2f - 1f
    val y = 4f * x * (1f - abs(x))
    return -(0.225f * (y * abs(y) - y) + y)
}

class ReverbProcessor : StereoEffectProcessor {
    // 4 parallel comb delays (Schroeder/Freeverb prime lengths at 44.1kHz)
    private val combL1 = FloatArray(1557); private var idx1 = 0; private var damp1 = 0f
    private val combL2 = FloatArray(1617); private var idx2 = 0; private var damp2 = 0f
    private val combR1 = FloatArray(1491); private var idx3 = 0; private var damp3 = 0f
    private val combR2 = FloatArray(1422); private var idx4 = 0; private var damp4 = 0f
    private val apL = FloatArray(556); private var apIdxL = 0
    private val apR = FloatArray(441); private var apIdxR = 0
    private var dcXL = 0f; private var dcYL = 0f
    private var dcXR = 0f; private var dcYR = 0f
    private var smoothWet = 0.25f
    private var smoothFeedback = 0.72f

    override fun process(
        left: FloatArray,
        right: FloatArray,
        frameCount: Int,
        spec: InsertFxSpec,
        bpm: Double
    ) {
        val targetFeedback = 0.50f + spec.param1.coerceIn(0f, 1f) * 0.35f // Strictly <= 0.85f
        val damp = 0.14f + spec.param2.coerceIn(0f, 1f) * 0.56f
        val dampInv = 1f - damp
        val targetWet = spec.param3.coerceIn(0f, 0.85f)

        for (i in 0 until frameCount) {
            smoothWet += (targetWet - smoothWet) * 0.005f
            smoothFeedback += (targetFeedback - smoothFeedback) * 0.005f
            val wet = smoothWet
            val dry = 1f - wet * 0.35f
            val fb = smoothFeedback

            val inL = if (left[i].isFinite()) left[i].coerceIn(-3f, 3f) else 0f
            val inR = if (right[i].isFinite()) right[i].coerceIn(-3f, 3f) else 0f
            val mono = fxFastTanh((inL + inR) * 0.34f)

            val o1 = combL1[idx1]
            damp1 = fxFlush(o1 * dampInv + damp1 * damp)
            combL1[idx1] = fxFlush(fxFastTanh((mono + damp1 * fb) * 0.88f) * 1.08f)
            idx1++; if (idx1 >= combL1.size) idx1 = 0

            val o2 = combL2[idx2]
            damp2 = fxFlush(o2 * dampInv + damp2 * damp)
            combL2[idx2] = fxFlush(fxFastTanh((mono + damp2 * fb) * 0.88f) * 1.08f)
            idx2++; if (idx2 >= combL2.size) idx2 = 0

            val o3 = combR1[idx3]
            damp3 = fxFlush(o3 * dampInv + damp3 * damp)
            combR1[idx3] = fxFlush(fxFastTanh((mono + damp3 * fb) * 0.88f) * 1.08f)
            idx3++; if (idx3 >= combR1.size) idx3 = 0

            val o4 = combR2[idx4]
            damp4 = fxFlush(o4 * dampInv + damp4 * damp)
            combR2[idx4] = fxFlush(fxFastTanh((mono + damp4 * fb) * 0.88f) * 1.08f)
            idx4++; if (idx4 >= combR2.size) idx4 = 0

            val sumL = (o1 + o2) * 0.44f
            val sumR = (o3 + o4) * 0.44f

            val apOutL = apL[apIdxL]
            val rawDiffL = fxFastTanh(-sumL + apOutL)
            apL[apIdxL] = fxFlush(fxFastTanh((sumL + apOutL * 0.5f) * 0.88f) * 1.08f)
            apIdxL++; if (apIdxL >= apL.size) apIdxL = 0

            val apOutR = apR[apIdxR]
            val rawDiffR = fxFastTanh(-sumR + apOutR)
            apR[apIdxR] = fxFlush(fxFastTanh((sumR + apOutR * 0.5f) * 0.88f) * 1.08f)
            apIdxR++; if (apIdxR >= apR.size) apIdxR = 0

            // Wet DC blocker prevents low-end buildup over repeated loops
            val diffL = rawDiffL - dcXL + 0.995f * dcYL
            dcXL = rawDiffL
            dcYL = fxFlush(diffL)

            val diffR = rawDiffR - dcXR + 0.995f * dcYR
            dcXR = rawDiffR
            dcYR = fxFlush(diffR)

            val outL = fxFastTanh((inL * dry + dcYL * wet) * 0.92f) * 0.98f
            val outR = fxFastTanh((inR * dry + dcYR * wet) * 0.92f) * 0.98f
            left[i] = if (outL.isFinite()) outL.coerceIn(-1f, 1f) else 0f
            right[i] = if (outR.isFinite()) outR.coerceIn(-1f, 1f) else 0f
        }
    }

    override fun reset() {
        combL1.fill(0f); combL2.fill(0f); combR1.fill(0f); combR2.fill(0f)
        apL.fill(0f); apR.fill(0f)
        damp1 = 0f; damp2 = 0f; damp3 = 0f; damp4 = 0f
        dcXL = 0f; dcYL = 0f; dcXR = 0f; dcYR = 0f
    }
}

/**
 * ChromaGlow / Overdrive: 3 analog saturation modes (Tube, Tape, Drive) with fast tanh & 1e-15f denormal flush.
 */
class ChromaGlowProcessor : StereoEffectProcessor {
    private var lpL = 0f; private var lpR = 0f
    private var smoothWet = 0.35f

    override fun process(
        left: FloatArray,
        right: FloatArray,
        frameCount: Int,
        spec: InsertFxSpec,
        bpm: Double
    ) {
        val mode = (spec.param1.coerceIn(0f, 0.999f) * 3f).toInt().coerceIn(0, 2)
        val driveAmt = spec.param2.coerceIn(0f, 1f)
        val drive = 1f + driveAmt * 7.5f
        val targetWet = spec.param3.coerceIn(0f, 1f)
        val biasOffset = fxFastTanh(0.12f * driveAmt)

        for (i in 0 until frameCount) {
            smoothWet += (targetWet - smoothWet) * 0.005f
            val wet = smoothWet
            val dry = 1f - wet
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            var sL: Float
            var sR: Float

            when (mode) {
                0 -> {
                    sL = fxFastTanh(inL * drive + 0.12f * driveAmt) - biasOffset
                    sR = fxFastTanh(inR * drive + 0.12f * driveAmt) - biasOffset
                    lpL = fxFlush(lpL + 0.42f * (sL - lpL))
                    lpR = fxFlush(lpR + 0.42f * (sR - lpR))
                    sL = lpL; sR = lpR
                }
                1 -> {
                    val tL = inL * (1f + driveAmt * 4.2f)
                    val tR = inR * (1f + driveAmt * 4.2f)
                    sL = tL / (1f + abs(tL) * 0.85f)
                    sR = tR / (1f + abs(tR) * 0.85f)
                    lpL = fxFlush(lpL + 0.30f * (sL - lpL))
                    lpR = fxFlush(lpR + 0.30f * (sR - lpR))
                    sL = sL * 0.72f + lpL * 0.38f
                    sR = sR * 0.72f + lpR * 0.38f
                }
                else -> {
                    sL = fxFastTanh(inL * drive * 1.25f)
                    sR = fxFastTanh(inR * drive * 1.25f)
                }
            }

            left[i] = (inL * dry + sL * wet).coerceIn(-1.5f, 1.5f)
            right[i] = (inR * dry + sR * wet).coerceIn(-1.5f, 1.5f)
        }
    }

    override fun reset() {
        lpL = 0f; lpR = 0f
    }
}

fun createEffectProcessor(type: EffectType): StereoEffectProcessor = when (type) {
    EffectType.EQ_3BAND -> ChannelEqProcessor()
    EffectType.COMPRESSOR -> ProCompressorProcessor()
    EffectType.LIMITER -> LimiterProcessor()
    EffectType.NOISE_GATE -> NoiseGateProcessor()
    EffectType.REVERB -> ReverbProcessor()
    EffectType.TAPE_DELAY -> TapeDelayProcessor()
    EffectType.MODULATION -> ModulationFxProcessor()
    EffectType.AUTO_FILTER -> AutoFilterProcessor()
    EffectType.CHROMA_GLOW -> ChromaGlowProcessor()
    EffectType.BITCRUSHER -> BitcrusherProcessor()
    EffectType.AMP_SIM -> CompactAmpSimProcessor()
}
