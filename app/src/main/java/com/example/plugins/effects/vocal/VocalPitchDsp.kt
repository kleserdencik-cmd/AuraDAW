package com.example.plugins.effects.vocal

import com.example.audio.ScaleCatalog
import com.example.audio.ScaleDefinition
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lock-free bridge carrying the active project key/scale into RT [AuraTuneInstance]
 * when "Синхр. с ладом проекта" is enabled — zero changes to StudioUiState or AuraEffectInstance.
 */
object AuraTuneProjectScaleBus {
    private val projectRoot = AtomicInteger(0)
    private val projectScaleId = AtomicReference(ScaleCatalog.ALL_SCALES.first().id)

    fun update(root: Int, scaleId: String) {
        projectRoot.set(((root % 12) + 12) % 12)
        projectScaleId.set(scaleId)
    }

    fun currentRoot(): Int = projectRoot.get()
    fun currentScaleId(): String = projectScaleId.get()
}

/**
 * Lock-free real-time tuner telemetry published by [AuraTuneInstance] and polled at ~30 fps by [AuraTuneScreen].
 */
object AuraTuneMeterBus {
    @Volatile var inputHz: Float = 0f
    @Volatile var inputMidiFloat: Float = 69f
    @Volatile var targetMidiFloat: Float = 69f
    @Volatile var centsError: Float = 0f
    @Volatile var appliedCents: Float = 0f
    @Volatile var voicingConfidence: Float = 0f
    @Volatile var isVoiced: Boolean = false
    @Volatile var isConsonantBypass: Boolean = false
    @Volatile var inputLevel: Float = 0f

    // 64-point circular history of live correction in cents (-100..+100) for scrolling tuner graph
    const val HISTORY_SIZE = 64
    val errorHistory = FloatArray(HISTORY_SIZE)
    val correctedHistory = FloatArray(HISTORY_SIZE)
    @Volatile var historyWriteIdx: Int = 0

    fun pushHistory(errCents: Float, corrCents: Float) {
        val idx = historyWriteIdx and (HISTORY_SIZE - 1)
        errorHistory[idx] = errCents.coerceIn(-100f, 100f)
        correctedHistory[idx] = corrCents.coerceIn(-100f, 100f)
        historyWriteIdx = (idx + 1) and (HISTORY_SIZE - 1)
    }
}

/**
 * Pure-Kotlin helpers connecting frequency <-> MIDI float <-> ScaleCatalog (all 24 scales + Chromatic).
 */
object VocalScaleSnapper {
    val ALL_SCALE_OPTIONS: List<ScaleDefinition> = listOf(ScaleCatalog.CHROMATIC) + ScaleCatalog.ALL_SCALES

    private val NOTE_NAMES = ScaleCatalog.NOTE_NAMES
    private val INV_LN2 = 1.0 / ln(2.0)

    fun hzToMidiFloat(hz: Float): Float {
        if (!hz.isFinite() || hz <= 20f) return 0f
        return (69.0 + 12.0 * ln(hz / 440.0) * INV_LN2).toFloat()
    }

    fun midiFloatToHz(midi: Float): Float {
        if (!midi.isFinite()) return 440f
        return (440.0 * 2.0.pow(((midi - 69f) / 12f).toDouble())).toFloat()
    }

    fun scaleForIndex(index: Int): ScaleDefinition =
        ALL_SCALE_OPTIONS[index.coerceIn(0, ALL_SCALE_OPTIONS.lastIndex)]

    fun indexForScaleId(scaleId: String): Int {
        val idx = ALL_SCALE_OPTIONS.indexOfFirst { it.id == scaleId }
        return if (idx >= 0) idx else 0
    }

    fun formatNoteName(midiNote: Int): String {
        val clamped = midiNote.coerceIn(0, 127)
        val pc = ((clamped % 12) + 12) % 12
        val oct = (clamped / 12) - 1
        return "${NOTE_NAMES[pc]}$oct"
    }

    /**
     * Zero-allocation nearest scale-note snap for a continuous [midiFloat].
     * Uses pre-built boolean table per scale when called from RT thread.
     */
    fun snapMidiFloatToScale(midiFloat: Float, root: Int, scale: ScaleDefinition): Float {
        val nearestInt = kotlin.math.round(midiFloat).toInt().coerceIn(24, 108)
        if (scale.id == ScaleCatalog.CHROMATIC.id) return nearestInt.toFloat()

        var bestNote = nearestInt
        var bestDist = 999f
        val low = (nearestInt - 6).coerceAtLeast(24)
        val high = (nearestInt + 6).coerceAtMost(108)
        for (n in low..high) {
            if (ScaleCatalog.isPitchInScale(n, root, scale)) {
                val dist = abs(midiFloat - n.toFloat())
                if (dist < bestDist) {
                    bestDist = dist
                    bestNote = n
                }
            }
        }
        return bestNote.toFloat()
    }

    /**
     * Zero-allocation RT snap using a precomputed 12-element pitch-class mask.
     */
    fun snapMidiFloatToMask(midiFloat: Float, scaleMask: BooleanArray): Float {
        val nearestInt = kotlin.math.round(midiFloat).toInt().coerceIn(24, 108)
        var bestNote = nearestInt
        var bestDist = 999f
        val low = (nearestInt - 6).coerceAtLeast(24)
        val high = (nearestInt + 6).coerceAtMost(108)
        for (n in low..high) {
            val pc = ((n % 12) + 12) % 12
            if (scaleMask[pc]) {
                val dist = abs(midiFloat - n.toFloat())
                if (dist < bestDist) {
                    bestDist = dist
                    bestNote = n
                }
            }
        }
        return bestNote.toFloat()
    }

    fun fillScaleMask(root: Int, scale: ScaleDefinition, outMask: BooleanArray) {
        val r = ((root % 12) + 12) % 12
        if (scale.id == ScaleCatalog.CHROMATIC.id) {
            for (i in 0 until 12) outMask[i] = true
            return
        }
        for (i in 0 until 12) outMask[i] = false
        for (interval in scale.intervals) {
            val pc = ((r + interval) % 12 + 12) % 12
            outMask[pc] = true
        }
    }
}

/**
 * Simple zero-allocation biquad filter (HP / LP / Peaking) used across Vocal Suite DSP.
 */
internal class VocalBiquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f

    fun reset() {
        z1 = 0f
        z2 = 0f
    }

    fun setLowPass(freqHz: Float, q: Float, sampleRate: Float) {
        val f = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * f / sampleRate).toFloat()
        val cw = cos(w0.toDouble()).toFloat()
        val sw = sin(w0.toDouble()).toFloat()
        val alpha = sw / (2f * q.coerceAtLeast(0.1f))
        val a0Inv = 1f / (1f + alpha)
        b0 = ((1f - cw) * 0.5f) * a0Inv
        b1 = (1f - cw) * a0Inv
        b2 = b0
        a1 = (-2f * cw) * a0Inv
        a2 = (1f - alpha) * a0Inv
    }

    fun setHighPass(freqHz: Float, q: Float, sampleRate: Float) {
        val f = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * f / sampleRate).toFloat()
        val cw = cos(w0.toDouble()).toFloat()
        val sw = sin(w0.toDouble()).toFloat()
        val alpha = sw / (2f * q.coerceAtLeast(0.1f))
        val a0Inv = 1f / (1f + alpha)
        b0 = ((1f + cw) * 0.5f) * a0Inv
        b1 = -(1f + cw) * a0Inv
        b2 = b0
        a1 = (-2f * cw) * a0Inv
        a2 = (1f - alpha) * a0Inv
    }

    fun setBandPass(freqHz: Float, q: Float, sampleRate: Float) {
        val f = freqHz.coerceIn(40f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * f / sampleRate).toFloat()
        val cw = cos(w0.toDouble()).toFloat()
        val sw = sin(w0.toDouble()).toFloat()
        val alpha = sw / (2f * q.coerceAtLeast(0.2f))
        val a0Inv = 1f / (1f + alpha)
        b0 = alpha * a0Inv
        b1 = 0f
        b2 = -alpha * a0Inv
        a1 = (-2f * cw) * a0Inv
        a2 = (1f - alpha) * a0Inv
    }

    fun setPeaking(freqHz: Float, q: Float, gainDb: Float, sampleRate: Float) {
        val f = freqHz.coerceIn(40f, sampleRate * 0.45f)
        val a = 10.0.pow((gainDb / 40.0)).toFloat()
        val w0 = (2.0 * PI * f / sampleRate).toFloat()
        val cw = cos(w0.toDouble()).toFloat()
        val sw = sin(w0.toDouble()).toFloat()
        val alpha = sw / (2f * q.coerceAtLeast(0.2f))
        val a0Inv = 1f / (1f + alpha / a)
        b0 = (1f + alpha * a) * a0Inv
        b1 = (-2f * cw) * a0Inv
        b2 = (1f - alpha * a) * a0Inv
        a1 = b1
        a2 = (1f - alpha / a) * a0Inv
    }

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        if (!z1.isFinite()) z1 = 0f
        if (!z2.isFinite()) z2 = 0f
        return if (y.isFinite()) y else 0f
    }
}

/**
 * Zero-allocation YIN fundamental frequency detector (75..1100 Hz) with consonant/sibilance protection.
 *
 * Pre-allocates all working arrays in constructor so [analyzeFromRing] and [analyzeBlock]
 * perform ZERO heap allocations and can be called safely from the real-time audio thread
 * as well as from offline background analysis.
 */
class YinPitchDetector(
    private val sampleRate: Float = 44100f,
    private val windowSize: Int = 1024,
    minFreqHz: Float = 75f,
    maxFreqHz: Float = 1100f,
    private val yinThreshold: Float = 0.16f
) {
    private val minLag = (sampleRate / maxFreqHz).toInt().coerceAtLeast(16)
    private val maxLag = (sampleRate / minFreqHz).toInt().coerceIn(minLag + 8, 768)
    val requiredSamples: Int = windowSize + maxLag

    private val workBuf = FloatArray(requiredSamples)
    private val diffBuf = FloatArray(maxLag + 1)
    private val cmndfBuf = FloatArray(maxLag + 1)

    // Analysis-only 75..1100 Hz band-pass pre-filter (never touches dry/wet audio path!)
    private val analysisHp = VocalBiquad().apply { setHighPass(75f, 0.707f, sampleRate) }
    private val analysisLp = VocalBiquad().apply { setLowPass(1100f, 0.707f, sampleRate) }

    // Outputs updated in-place to avoid allocating result objects in RT thread
    var detectedHz: Float = 0f
        private set
    var voicingConfidence: Float = 0f
        private set
    var hfSibilanceRatio: Float = 0f
        private set
    var rmsLevel: Float = 0f
        private set
    var isVoiced: Boolean = false
        private set
    var isConsonant: Boolean = false
        private set

    fun reset() {
        analysisHp.reset()
        analysisLp.reset()
        detectedHz = 0f
        voicingConfidence = 0f
        hfSibilanceRatio = 0f
        rmsLevel = 0f
        isVoiced = false
        isConsonant = false
    }

    /**
     * Analyzes the most recent [requiredSamples] from a power-of-2 circular ring buffer.
     * Both [rawRing] (for HF consonant/sibilance detection) and [bpRing] (already 75..1100 Hz filtered
     * sample-by-sample in RT) are read with zero allocations.
     */
    fun analyzeFromRing(rawRing: FloatArray, bpRing: FloatArray, writePos: Int, mask: Int) {
        val start = (writePos - requiredSamples) and mask
        var sumSqRaw = 0f
        var sumDiffSq = 0f
        var prevRaw = rawRing[start]
        for (i in 0 until requiredSamples) {
            val idx = (start + i) and mask
            val r = rawRing[idx]
            sumSqRaw += r * r
            val d = r - prevRaw
            sumDiffSq += d * d
            prevRaw = r
            workBuf[i] = bpRing[idx]
        }
        evaluateWorkBuffer(sumSqRaw, sumDiffSq)
    }

    /**
     * Analyzes a contiguous slice `[offset, offset + requiredSamples)` of a mono signal.
     * Applies a clean local 75..1100 Hz band-pass copy for YIN while evaluating sibilance on raw audio.
     */
    fun analyzeBlock(samples: FloatArray, offset: Int) {
        if (offset < 0 || offset + requiredSamples > samples.size) {
            detectedHz = 0f
            voicingConfidence = 0f
            isVoiced = false
            isConsonant = false
            return
        }
        analysisHp.reset()
        analysisLp.reset()
        var sumSqRaw = 0f
        var sumDiffSq = 0f
        var prevRaw = samples[offset]
        // Warm up pre-filter briefly on preceding 64 samples if available to minimize step transient
        val warmStart = (offset - 64).coerceAtLeast(0)
        for (w in warmStart until offset) {
            analysisLp.process(analysisHp.process(samples[w]))
        }
        for (i in 0 until requiredSamples) {
            val r = samples[offset + i]
            sumSqRaw += r * r
            val d = r - prevRaw
            sumDiffSq += d * d
            prevRaw = r
            workBuf[i] = analysisLp.process(analysisHp.process(r))
        }
        evaluateWorkBuffer(sumSqRaw, sumDiffSq)
    }

    private fun evaluateWorkBuffer(sumSqRaw: Float, sumDiffSq: Float) {
        val meanSq = sumSqRaw / requiredSamples.toFloat()
        rmsLevel = sqrt(meanSq)
        // High-frequency ratio via first-difference energy (high on S/Sh/F/T/breath)
        hfSibilanceRatio = if (sumSqRaw > 1e-9f) {
            (sumDiffSq / (4f * sumSqRaw)).coerceIn(0f, 1f)
        } else 0f

        if (rmsLevel < 0.002f) {
            detectedHz = 0f
            voicingConfidence = 0f
            isVoiced = false
            isConsonant = false
            return
        }

        // Step 1 & 2: YIN Difference Function + Cumulative Mean Normalized Difference
        cmndfBuf[0] = 1f
        var runningSum = 0f
        val w = windowSize
        for (tau in 1..maxLag) {
            var sum = 0f
            var j = 0
            while (j < w) {
                val delta = workBuf[j] - workBuf[j + tau]
                sum += delta * delta
                j++
            }
            diffBuf[tau] = sum
            runningSum += sum
            cmndfBuf[tau] = if (runningSum > 1e-12f) sum * tau / runningSum else 1f
        }

        // Step 3: Absolute threshold search for first dip below yinThreshold
        var tauEstimate = -1
        var tau = minLag
        while (tau < maxLag) {
            if (cmndfBuf[tau] < yinThreshold) {
                while (tau + 1 < maxLag && cmndfBuf[tau + 1] < cmndfBuf[tau]) {
                    tau++
                }
                tauEstimate = tau
                break
            }
            tau++
        }

        // Fallback to global minimum inside vocal pitch lag range
        if (tauEstimate == -1) {
            var minVal = 1f
            var bestTau = minLag
            for (t in minLag until maxLag) {
                val v = cmndfBuf[t]
                if (v < minVal) {
                    minVal = v
                    bestTau = t
                }
            }
            tauEstimate = bestTau
        }

        val bestCmndf = cmndfBuf[tauEstimate].coerceIn(0f, 1f)
        val confidence = (1f - bestCmndf).coerceIn(0f, 1f)

        // Step 4: Parabolic interpolation around tauEstimate for sub-sample precision (< 1 cent)
        val refinedTau = if (tauEstimate > 1 && tauEstimate < maxLag) {
            val s0 = cmndfBuf[tauEstimate - 1]
            val s1 = cmndfBuf[tauEstimate]
            val s2 = cmndfBuf[tauEstimate + 1]
            val denom = 2f * (2f * s1 - s2 - s0)
            val delta = if (abs(denom) > 1e-9f) ((s0 - s2) / denom).coerceIn(-0.5f, 0.5f) else 0f
            tauEstimate + delta
        } else {
            tauEstimate.toFloat()
        }

        val freq = if (refinedTau > 1f) sampleRate / refinedTau else 0f
        voicingConfidence = confidence

        // Consonant / sibilance protection: only bypass genuinely noisy unvoiced sibilants (S/Sh/F/breath)
        // without rejecting bright vocals or harmonic synth timbres.
        val consonant = hfSibilanceRatio > 0.56f || (hfSibilanceRatio > 0.44f && confidence < 0.52f) || confidence < 0.38f
        isConsonant = consonant && rmsLevel >= 0.004f
        isVoiced = !consonant && freq in 55f..1500f
        detectedHz = if (isVoiced) freq else 0f
    }
}
