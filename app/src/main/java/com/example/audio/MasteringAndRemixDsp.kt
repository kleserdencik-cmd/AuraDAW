package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Logic Pro for iPad Mastering Assistant character profiles.
 */
enum class MasteringCharacter(
    val label: String,
    val description: String,
    val compRatio: Float,
    val compThresh: Float,
    val satAmount: Float,
    val airBoostDb: Float
) {
    CLEAN("Clean", "Прозрачный баланс и точная динамика", 2.0f, 0.52f, 0.08f, 0.4f),
    VALVE("Valve", "Тёплый ламповый окрас и мягкий верх", 2.4f, 0.46f, 0.34f, 0.9f),
    PUNCH("Punch", "Плотный панч для EDM, Pop и Hip-Hop", 3.2f, 0.40f, 0.22f, 0.6f),
    TRANSPARENT("Transparent", "Минимальное вмешательство, макс. headroom", 1.5f, 0.62f, 0.03f, 0.0f)
}

data class MasteringAssistantState(
    val enabled: Boolean = false,
    val analyzed: Boolean = false,
    val character: MasteringCharacter = MasteringCharacter.CLEAN,
    val eqScale: Float = 0.75f,        // 0..1 scales corrective EQ curve
    val loudnessDb: Float = 0.0f,      // -6..+6 dB output drive into limiter
    val excite: Float = 0.25f,         // 0..1 harmonic air/saturation exciter
    val width: Float = 0.50f,          // 0..1 (0 = mono, 0.5 = 100% stereo, 1.0 = 160% wide)
    val loudnessComp: Boolean = false, // matches perceived loudness when A/B comparing
    // Real analysis results from mixdown
    val measuredLufs: Float = -18.5f,
    val measuredPeakDb: Float = -2.4f,
    val measuredStereoWidth: Float = 0.55f,
    val lowCorrDb: Float = 0.0f,       // Computed correction for Low (<250 Hz)
    val midCorrDb: Float = 0.0f,       // Computed correction for Mid (250 Hz - 3.5 kHz)
    val highCorrDb: Float = 0.0f       // Computed correction for High (>3.5 kHz)
) {
    val estimatedOutputLufs: Float
        get() = (measuredLufs + loudnessDb + if (enabled) 1.2f else 0f).coerceIn(-40f, -5f)
}

/**
 * Real DSP Mixdown Analyzer for Logic Pro Mastering Assistant.
 * Measures integrated RMS/LUFS, True Peak dBFS, 3-band spectral tilt, and Stereo Width,
 * then computes musical corrective EQ & loudness targets.
 */
object MasteringAnalyzer {
    fun analyzeMix(
        left: FloatArray,
        right: FloatArray,
        current: MasteringAssistantState
    ): MasteringAssistantState {
        val frames = minOf(left.size, right.size)
        if (frames < 256) {
            return current.copy(analyzed = true, enabled = true)
        }

        var sumSq = 0.0
        var peak = 1e-6f
        var lowSq = 0.0
        var midSq = 0.0
        var highSq = 0.0
        var midChSq = 0.0
        var sideChSq = 0.0

        var lpLowL = 0f; var lpLowR = 0f
        var lpHighL = 0f; var lpHighR = 0f
        val aLow = 0.036f   // ~250 Hz
        val aHigh = 0.36f   // ~3.5 kHz

        for (i in 0 until frames) {
            val l = left[i]
            val r = right[i]
            val absMax = max(abs(l), abs(r))
            if (absMax > peak) peak = absMax

            val mono = 0.5f * (l + r)
            val side = 0.5f * (l - r)
            sumSq += (l * l + r * r) * 0.5
            midChSq += mono * mono
            sideChSq += side * side

            lpLowL += aLow * (l - lpLowL)
            lpLowR += aLow * (r - lpLowR)
            lpHighL += aHigh * (l - lpHighL)
            lpHighR += aHigh * (r - lpHighR)

            val lowM = 0.5f * (lpLowL + lpLowR)
            val midM = 0.5f * ((lpHighL - lpLowL) + (lpHighR - lpLowR))
            val hiM = 0.5f * ((l - lpHighL) + (r - lpHighR))

            lowSq += lowM * lowM
            midSq += midM * midM
            highSq += hiM * hiM
        }

        val rms = sqrt(sumSq / frames).coerceAtLeast(1e-6)
        val lufs = (20.0 * log10(rms) - 0.691).toFloat().coerceIn(-48f, -1f)
        val peakDb = (20.0 * log10(peak.toDouble())).toFloat().coerceIn(-60f, 3f)

        val lowDb = (10.0 * log10((lowSq / frames).coerceAtLeast(1e-9))).toFloat()
        val midDb = (10.0 * log10((midSq / frames).coerceAtLeast(1e-9))).toFloat()
        val hiDb = (10.0 * log10((highSq / frames).coerceAtLeast(1e-9))).toFloat()
        val avgBandDb = (lowDb + midDb + hiDb) / 3f

        // Target modern commercial spectral curve: warm low (+1.5), clear mid (0), crisp air (-1.0 rel to avg)
        val lowCorr = ((avgBandDb + 1.2f - lowDb) * 0.42f).coerceIn(-5.5f, 5.5f)
        val midCorr = ((avgBandDb - 0.3f - midDb) * 0.35f).coerceIn(-4.5f, 4.5f)
        val hiCorr = ((avgBandDb - 0.8f - hiDb) * 0.45f).coerceIn(-5.0f, 5.5f)

        val widthRatio = (sqrt(sideChSq / (midChSq + sideChSq + 1e-9))).toFloat().coerceIn(0f, 1f)
        // Target streaming loudness -14 LUFS
        val targetGainDb = (-14.0f - lufs).coerceIn(-4.0f, 5.5f)

        return current.copy(
            enabled = true,
            analyzed = true,
            measuredLufs = lufs,
            measuredPeakDb = peakDb,
            measuredStereoWidth = widthRatio,
            lowCorrDb = lowCorr,
            midCorrDb = midCorr,
            highCorrDb = hiCorr,
            loudnessDb = targetGainDb,
            width = if (widthRatio < 0.25f) 0.62f else 0.52f
        )
    }
}

/**
 * Real-time Stereo Mastering Bus Processor (runs at 44.1 kHz on Stereo Out & offline WAV export).
 */
class MasteringBusProcessor {
    private var lowL = 0f; private var lowR = 0f
    private var highLpL = 0f; private var highLpR = 0f
    private var excHpL = 0f; private var excHpR = 0f
    private var compEnv = 0f
    private var limGain = 1f

    fun reset() {
        lowL = 0f; lowR = 0f
        highLpL = 0f; highLpR = 0f
        excHpL = 0f; excHpR = 0f
        compEnv = 0f
        limGain = 1f
    }

    fun process(left: FloatArray, right: FloatArray, frameCount: Int, state: MasteringAssistantState) {
        if (!state.enabled) return

        val eqAmt = state.eqScale.coerceIn(0f, 1f)
        val lowGain = 10f.pow((state.lowCorrDb * eqAmt) / 20f)
        val midGain = 10f.pow((state.midCorrDb * eqAmt) / 20f)
        val highGain = 10f.pow(((state.highCorrDb * eqAmt) + state.character.airBoostDb * eqAmt) / 20f)

        val driveGain = 10f.pow(state.loudnessDb.coerceIn(-6f, 6f) / 20f)
        val compNorm = if (state.loudnessComp) (1f / driveGain).coerceIn(0.45f, 1.5f) else 1f

        val cThresh = state.character.compThresh
        val cRatio = state.character.compRatio
        val satAmt = (state.character.satAmount + state.excite * 0.45f).coerceIn(0f, 0.9f)
        val widthMult = (state.width.coerceIn(0f, 1f) * 2.0f).coerceIn(0f, 1.8f) // 0.5 -> 1.0x natural

        val aLow = 0.036f
        val aHigh = 0.36f
        val aExc = 0.48f

        for (i in 0 until frameCount) {
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f

            // 1. Corrective 3-band Mastering EQ (1e-15f denormal flush)
            lowL = fxFlush(lowL + aLow * (inL - lowL))
            lowR = fxFlush(lowR + aLow * (inR - lowR))
            highLpL = fxFlush(highLpL + aHigh * (inL - highLpL))
            highLpR = fxFlush(highLpR + aHigh * (inR - highLpR))

            val midL = highLpL - lowL
            val midR = highLpR - lowR
            val hiL = inL - highLpL
            val hiR = inR - highLpR

            var yL = lowL * lowGain + midL * midGain + hiL * highGain
            var yR = lowR * lowGain + midR * midGain + hiR * highGain

            // 2. Character Bus Glue Compressor
            val peak = max(abs(yL), abs(yR))
            val coeff = if (peak > compEnv) 0.015f else 0.0008f
            compEnv = fxFlush(compEnv + coeff * (peak - compEnv))
            if (compEnv > cThresh && compEnv > 1e-5f) {
                val target = cThresh + (compEnv - cThresh) / cRatio
                val g = (target / compEnv).coerceIn(0.35f, 1f)
                yL *= g
                yR *= g
            }

            // 3. Harmonic Excite & Valve/Tape Character Saturation (fast Pade tanh — zero Math.tanh!)
            if (satAmt > 0.01f) {
                excHpL = fxFlush(excHpL + aExc * (yL - excHpL))
                excHpR = fxFlush(excHpR + aExc * (yR - excHpR))
                val airL = yL - excHpL
                val airR = yR - excHpR
                val drive = 1f + satAmt * 1.6f
                yL = (yL * (1f - satAmt * 0.35f) + fxFastTanh(yL * drive) * (satAmt * 0.35f)) +
                    fxFastTanh(airL * 2.2f) * (state.excite * 0.16f)
                yR = (yR * (1f - satAmt * 0.35f) + fxFastTanh(yR * drive) * (satAmt * 0.35f)) +
                    fxFastTanh(airR * 2.2f) * (state.excite * 0.16f)
            }

            // 4. Mid/Side Stereo Spread
            val mid = 0.5f * (yL + yR)
            val side = 0.5f * (yL - yR) * widthMult
            yL = (mid + side) * driveGain
            yR = (mid - side) * driveGain

            // 5. True-Peak Limiter (-0.3 dBFS ceiling = 0.966)
            val pOut = max(abs(yL), abs(yR))
            val desiredLim = if (pOut > 0.95f) 0.95f / pOut else 1f
            val limCoeff = if (desiredLim < limGain) 0.35f else 0.0025f
            limGain += limCoeff * (desiredLim - limGain)

            left[i] = (yL * limGain * compNorm).coerceIn(-1.1f, 1.1f)
            right[i] = (yR * limGain * compNorm).coerceIn(-1.1f, 1.1f)
        }
    }
}

/**
 * Logic Pro for iPad Remix FX real-time multi-touch performance state.
 */
data class RemixFxState(
    val bypass: Boolean = false,
    // Left XY Pad: Filter (X: 0=LPF 160Hz, 0.5=Flat, 1=HPF 6.5kHz; Y: Resonance)
    val filterX: Float = 0.5f,
    val filterY: Float = 0.25f,
    val filterActive: Boolean = false,
    val filterLocked: Boolean = false,
    // Right XY Pad: Beat Repeater / Stutter (X: 1/2 .. 1/32 division; Y: Wet mix)
    val repeatX: Float = 0.5f,
    val repeatY: Float = 0.85f,
    val repeatActive: Boolean = false,
    val repeatLocked: Boolean = false,
    // Performance FX Buttons
    val tapeStopActive: Boolean = false,
    val reverseActive: Boolean = false,
    val gateActive: Boolean = false,
    val downsamplerActive: Boolean = false
) {
    val isAnyFxEngaged: Boolean
        get() = !bypass && (
            filterActive || filterLocked ||
                repeatActive || repeatLocked ||
                tapeStopActive || reverseActive || gateActive || downsamplerActive
            )

    val repeatDivisionLabel: String
        get() = when {
            repeatX < 0.20f -> "1/2"
            repeatX < 0.40f -> "1/4"
            repeatX < 0.60f -> "1/8"
            repeatX < 0.80f -> "1/16"
            else -> "1/32"
        }
}

/**
 * Real-time 44.1 kHz Stereo Remix FX Processor (Filter XY, Repeater XY, Tape Stop, Reverse, Gate, Downsampler).
 */
class RemixFxProcessor(private val sampleRate: Int = SAMPLE_RATE) {
    private val bufSize = sampleRate * 2 // 2 seconds circular ring buffer
    private val ringL = FloatArray(bufSize)
    private val ringR = FloatArray(bufSize)
    private var writePos = 0

    // State-variable filter state
    private var lpL = 0f; private var bpL = 0f
    private var lpR = 0f; private var bpR = 0f

    // Beat repeater state
    private var wasRepeatActive = false
    private var repeatCaptureEnd = 0
    private var repeatReadOffset = 0

    // Tape stop vinyl brake state
    private var tapeSpeed = 1.0
    private var tapeReadPos = 0.0
    private var wasTapeStop = false

    // Reverse state
    private var reverseReadPos = 0
    private var wasReverse = false

    // Tempo-synced gate phase
    private var gatePhaseSamples = 0L

    // Downsampler state
    private var holdCounter = 0
    private var holdL = 0f
    private var holdR = 0f

    fun reset() {
        ringL.fill(0f)
        ringR.fill(0f)
        writePos = 0
        lpL = 0f; bpL = 0f; lpR = 0f; bpR = 0f
        wasRepeatActive = false
        tapeSpeed = 1.0
        wasTapeStop = false
        wasReverse = false
        gatePhaseSamples = 0L
        holdCounter = 0
        holdL = 0f; holdR = 0f
    }

    fun process(left: FloatArray, right: FloatArray, frameCount: Int, state: RemixFxState, bpm: Double) {
        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val beatSamples = (sampleRate * 60.0 / safeBpm).toInt().coerceIn(4096, bufSize / 2)

        val filterOn = !state.bypass && (state.filterActive || state.filterLocked)
        val repeatOn = !state.bypass && (state.repeatActive || state.repeatLocked)
        val tapeOn = !state.bypass && state.tapeStopActive
        val revOn = !state.bypass && state.reverseActive
        val gateOn = !state.bypass && state.gateActive
        val crushOn = !state.bypass && state.downsamplerActive

        // Precompute Filter SVF coefficients
        val fx = state.filterX.coerceIn(0f, 1f)
        val fy = state.filterY.coerceIn(0f, 1f)
        val isLpf = fx < 0.48f
        val isHpf = fx > 0.52f
        val cutoffHz = when {
            isLpf -> 160f * (90f).pow((fx / 0.48f).coerceIn(0f, 1f))
            isHpf -> 80f * (85f).pow(((fx - 0.52f) / 0.48f).coerceIn(0f, 1f))
            else -> 12000f
        }
        val fCoeff = (2.0 * sin(PI * (cutoffHz / sampleRate.toFloat()).coerceIn(0.002f, 0.42f).toDouble())).toFloat()
        val qDamp = (1.15f - fy * 0.92f).coerceIn(0.18f, 1.15f)

        // Precompute Repeater loop length
        val repeatDiv = when {
            state.repeatX < 0.20f -> 2.0
            state.repeatX < 0.40f -> 1.0
            state.repeatX < 0.60f -> 0.5
            state.repeatX < 0.80f -> 0.25
            else -> 0.125
        }
        val repeatLen = (beatSamples * repeatDiv).toInt().coerceIn(512, bufSize - 2)
        val repeatWet = state.repeatY.coerceIn(0f, 1f)

        // Gate step length = 1/16 beat
        val gateStepSamples = (beatSamples / 4).coerceAtLeast(512)

        for (i in 0 until frameCount) {
            val inL = left[i]
            val inR = right[i]

            // Always record input into ring buffer so Tape Stop / Reverse / Repeater have instant audio
            ringL[writePos] = inL
            ringR[writePos] = inR

            var outL = inL
            var outR = inR

            // 1. Beat Repeater / Stutter
            if (repeatOn) {
                if (!wasRepeatActive) {
                    repeatCaptureEnd = writePos
                    repeatReadOffset = 0
                    wasRepeatActive = true
                }
                val startIdx = (repeatCaptureEnd - repeatLen + bufSize) % bufSize
                val readIdx = (startIdx + (repeatReadOffset % repeatLen)) % bufSize
                // Tiny 32-sample crossfade at loop edge to avoid clicks
                val posInLoop = repeatReadOffset % repeatLen
                val env = when {
                    posInLoop < 32 -> posInLoop / 32f
                    posInLoop > repeatLen - 32 -> (repeatLen - posInLoop) / 32f
                    else -> 1f
                }
                val repL = ringL[readIdx] * env
                val repR = ringR[readIdx] * env
                outL = outL * (1f - repeatWet) + repL * repeatWet
                outR = outR * (1f - repeatWet) + repR * repeatWet
                repeatReadOffset++
            } else {
                wasRepeatActive = false
            }

            // 2. Reverse playback
            if (revOn) {
                if (!wasReverse) {
                    reverseReadPos = writePos
                    wasReverse = true
                }
                reverseReadPos--
                if (reverseReadPos < 0) reverseReadPos = bufSize - 1
                outL = ringL[reverseReadPos]
                outR = ringR[reverseReadPos]
            } else {
                wasReverse = false
            }

            // 3. Vinyl Tape Stop (decelerates smoothly to standstill, spins up when released)
            if (tapeOn) {
                if (!wasTapeStop) {
                    tapeReadPos = writePos.toDouble()
                    wasTapeStop = true
                }
                tapeSpeed = (tapeSpeed - 1.0 / (sampleRate * 0.42)).coerceAtLeast(0.0)
                tapeReadPos += tapeSpeed
                if (tapeReadPos >= bufSize) tapeReadPos -= bufSize
                val idx0 = floor(tapeReadPos).toInt().coerceIn(0, bufSize - 1)
                val idx1 = (idx0 + 1) % bufSize
                val frac = (tapeReadPos - idx0).toFloat()
                val fadeOut = (tapeSpeed * 4.0).coerceIn(0.0, 1.0).toFloat()
                outL = (ringL[idx0] + (ringL[idx1] - ringL[idx0]) * frac) * fadeOut
                outR = (ringR[idx0] + (ringR[idx1] - ringR[idx0]) * frac) * fadeOut
            } else {
                wasTapeStop = false
                if (tapeSpeed < 1.0) {
                    tapeSpeed = (tapeSpeed + 1.0 / (sampleRate * 0.14)).coerceAtMost(1.0)
                    outL *= tapeSpeed.toFloat()
                    outR *= tapeSpeed.toFloat()
                }
            }

            // 4. Downsampler / Bitcrusher
            if (crushOn) {
                holdCounter++
                if (holdCounter >= 10) { // ~4.4 kHz crunch
                    holdCounter = 0
                    val levels = 24f
                    holdL = floor(outL * levels) / levels
                    holdR = floor(outR * levels) / levels
                }
                outL = holdL
                outR = holdR
            }

            // 5. Tempo-Synced Rhythmic Gate
            if (gateOn) {
                val pos = (gatePhaseSamples % gateStepSamples).toFloat() / gateStepSamples.toFloat()
                val gateGain = when {
                    pos < 0.04f -> pos / 0.04f
                    pos < 0.52f -> 1f
                    pos < 0.58f -> 1f - (pos - 0.52f) / 0.06f
                    else -> 0.05f
                }
                outL *= gateGain
                outR *= gateGain
            }
            gatePhaseSamples++

            // 6. XY Filter (SVF LPF / HPF with 1e-15f denormal flush)
            if (filterOn && (isLpf || isHpf)) {
                val hpL = outL - lpL - qDamp * bpL
                bpL = fxFlush(bpL + fCoeff * hpL)
                lpL = fxFlush(lpL + fCoeff * bpL)

                val hpR = outR - lpR - qDamp * bpR
                bpR = fxFlush(bpR + fCoeff * hpR)
                lpR = fxFlush(lpR + fCoeff * bpR)

                if (isLpf) {
                    outL = lpL.coerceIn(-2.2f, 2.2f)
                    outR = lpR.coerceIn(-2.2f, 2.2f)
                } else {
                    outL = hpL.coerceIn(-2.2f, 2.2f)
                    outR = hpR.coerceIn(-2.2f, 2.2f)
                }
            }

            left[i] = outL
            right[i] = outR

            writePos++
            if (writePos >= bufSize) writePos = 0
        }
    }
}
