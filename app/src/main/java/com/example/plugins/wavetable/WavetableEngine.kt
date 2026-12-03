package com.example.plugins.wavetable

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tanh

const val WT_FRAME_SIZE = 2048
const val WT_FRAME_MASK = WT_FRAME_SIZE - 1
const val WT_MAX_FRAMES = 64
const val WT_MIP_LEVELS = 8

/**
 * Octave mip-map harmonic limits (8 levels).
 * Level 0 holds up to 512 harmonics; each subsequent level halves the harmonic ceiling
 * so playback remains alias-free across the entire MIDI keyboard up to C8+.
 */
internal val WT_MIP_MAX_HARMONICS = intArrayOf(512, 256, 128, 64, 32, 16, 8, 4)

/**
 * Band-limited, mip-mapped wavetable stored in flat [FloatArray] buffers for
 * strict zero-allocation real-time audio rendering.
 *
 * `mipData[level]` has length `frameCount * WT_FRAME_SIZE`.
 */
class MipMappedWavetable(
    val id: String,
    val name: String,
    val frameCount: Int,
    val mipData: Array<FloatArray>
) {
    /**
     * Zero-allocation RT lookup with cubic Hermite sample interpolation and linear frame morphing.
     *
     * @param phaseInc Cycles per sample (`freqHz / sampleRate`). Used to pick the band-limited mip level.
     * @param framePosNorm Normalized wavetable position in `0f..1f`.
     * @param phase01 Normalized oscillator phase in `0f..1f`.
     */
    fun sample(phaseInc: Float, framePosNorm: Float, phase01: Float): Float {
        // Select band-limited mip level so top harmonic stays below Nyquist (0.5 / phaseInc)
        val absInc = if (phaseInc < 0f) -phaseInc else phaseInc
        val nyquistRatio = absInc * 1024f // 1.0 when max alias-free harmonic == 512
        val mipLevel = when {
            nyquistRatio <= 1f -> 0
            nyquistRatio <= 2f -> 1
            nyquistRatio <= 4f -> 2
            nyquistRatio <= 8f -> 3
            nyquistRatio <= 16f -> 4
            nyquistRatio <= 32f -> 5
            nyquistRatio <= 64f -> 6
            else -> 7
        }
        val table = mipData[mipLevel]

        val p = phase01 - floor(phase01)
        val posSamples = p * WT_FRAME_SIZE
        val i0 = posSamples.toInt() and WT_FRAME_MASK
        val frac = posSamples - floor(posSamples)

        if (frameCount <= 1) {
            return sampleFrameCubic(table, 0, i0, frac)
        }

        val fScaled = framePosNorm.coerceIn(0f, 1f) * (frameCount - 1)
        val f0 = fScaled.toInt().coerceIn(0, frameCount - 1)
        val f1 = (f0 + 1).coerceAtMost(frameCount - 1)
        val fFrac = fScaled - f0

        val s0 = sampleFrameCubic(table, f0 * WT_FRAME_SIZE, i0, frac)
        if (f0 == f1 || fFrac < 0.0001f) return s0
        val s1 = sampleFrameCubic(table, f1 * WT_FRAME_SIZE, i0, frac)
        return s0 + (s1 - s0) * fFrac
    }

    /**
     * Lightweight preview sampler for Compose 2D/3D Canvas visualization (mip 0).
     */
    fun previewSample(framePosNorm: Float, phase01: Float): Float {
        val table = mipData[0]
        val p = phase01 - floor(phase01)
        val idx = (p * WT_FRAME_SIZE).toInt() and WT_FRAME_MASK
        if (frameCount <= 1) return table[idx]
        val fScaled = framePosNorm.coerceIn(0f, 1f) * (frameCount - 1)
        val f0 = fScaled.toInt().coerceIn(0, frameCount - 1)
        val f1 = (f0 + 1).coerceAtMost(frameCount - 1)
        val frac = fScaled - f0
        val v0 = table[f0 * WT_FRAME_SIZE + idx]
        if (f0 == f1) return v0
        val v1 = table[f1 * WT_FRAME_SIZE + idx]
        return v0 + (v1 - v0) * frac
    }

    private fun sampleFrameCubic(buf: FloatArray, base: Int, i0: Int, t: Float): Float {
        val ym1 = buf[base + ((i0 - 1) and WT_FRAME_MASK)]
        val y0 = buf[base + i0]
        val y1 = buf[base + ((i0 + 1) and WT_FRAME_MASK)]
        val y2 = buf[base + ((i0 + 2) and WT_FRAME_MASK)]
        // 4-point Catmull-Rom / Hermite interpolation
        val c0 = y0
        val c1 = 0.5f * (y1 - ym1)
        val c2 = ym1 - 2.5f * y0 + 2f * y1 - 0.5f * y2
        val c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1)
        return ((c3 * t + c2) * t + c1) * t + c0
    }
}

/**
 * Pure-Kotlin in-place Radix-2 Cooley-Tukey FFT for N = 2048 wavetable band-limiting.
 */
object Radix2Fft2048 {
    private const val N = WT_FRAME_SIZE
    private const val LOG_N = 11 // 2^11 = 2048

    private val bitRev = IntArray(N) { i ->
        var x = i
        var rev = 0
        for (b in 0 until LOG_N) {
            rev = (rev shl 1) or (x and 1)
            x = x ushr 1
        }
        rev
    }

    private val cosTable = DoubleArray(N / 2) { k -> cos(-2.0 * PI * k / N) }
    private val sinTable = DoubleArray(N / 2) { k -> sin(-2.0 * PI * k / N) }

    fun transform(real: DoubleArray, imag: DoubleArray, inverse: Boolean) {
        // Bit-reversal permutation
        for (i in 0 until N) {
            val j = bitRev[i]
            if (j > i) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        val sinSign = if (inverse) -1.0 else 1.0
        var size = 2
        while (size <= N) {
            val half = size ushr 1
            val step = N / size
            var i = 0
            while (i < N) {
                var tableIdx = 0
                for (j in 0 until half) {
                    val wr = cosTable[tableIdx]
                    val wi = sinTable[tableIdx] * sinSign
                    val k = i + j
                    val l = k + half
                    val tr = wr * real[l] - wi * imag[l]
                    val ti = wr * imag[l] + wi * real[l]
                    real[l] = real[k] - tr
                    imag[l] = imag[k] - ti
                    real[k] += tr
                    imag[k] += ti
                    tableIdx += step
                }
                i += size
            }
            size = size shl 1
        }

        if (inverse) {
            val invN = 1.0 / N
            for (i in 0 until N) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }
}

/**
 * Builds band-limited 8-level mip-mapped wavetables from arbitrary raw frame arrays using Radix-2 FFT.
 */
object WavetableBuilder {

    fun build(id: String, name: String, rawFrames: List<FloatArray>): MipMappedWavetable {
        val frames = if (rawFrames.isEmpty()) {
            listOf(FloatArray(WT_FRAME_SIZE) { i -> sin(2.0 * PI * i / WT_FRAME_SIZE).toFloat() })
        } else {
            rawFrames.take(WT_MAX_FRAMES)
        }
        val frameCount = frames.size
        val mipData = Array(WT_MIP_LEVELS) { FloatArray(frameCount * WT_FRAME_SIZE) }

        val specRe = DoubleArray(WT_FRAME_SIZE)
        val specIm = DoubleArray(WT_FRAME_SIZE)
        val workRe = DoubleArray(WT_FRAME_SIZE)
        val workIm = DoubleArray(WT_FRAME_SIZE)

        for (fIdx in 0 until frameCount) {
            val src = frames[fIdx]
            // Resample if needed + DC removal
            var mean = 0.0
            for (i in 0 until WT_FRAME_SIZE) {
                val sample = if (src.size == WT_FRAME_SIZE) {
                    src[i].let { if (it.isFinite()) it.toDouble() else 0.0 }
                } else if (src.isNotEmpty()) {
                    val pos = i.toDouble() * src.size / WT_FRAME_SIZE
                    val s0 = pos.toInt().coerceIn(0, src.lastIndex)
                    val s1 = (s0 + 1) % src.size
                    val frac = pos - floor(pos)
                    val v0 = src[s0].let { if (it.isFinite()) it.toDouble() else 0.0 }
                    val v1 = src[s1].let { if (it.isFinite()) it.toDouble() else 0.0 }
                    v0 + (v1 - v0) * frac
                } else 0.0
                specRe[i] = sample
                specIm[i] = 0.0
                mean += sample
            }
            mean /= WT_FRAME_SIZE
            var peak = 0.0
            for (i in 0 until WT_FRAME_SIZE) {
                val v = specRe[i] - mean
                specRe[i] = v
                val av = abs(v)
                if (av > peak) peak = av
            }
            val normScale = if (peak > 1e-6) 0.96 / peak else 1.0
            for (i in 0 until WT_FRAME_SIZE) {
                specRe[i] *= normScale
            }

            // Forward FFT of normalized base frame
            Radix2Fft2048.transform(specRe, specIm, inverse = false)
            // Zero DC bin
            specRe[0] = 0.0
            specIm[0] = 0.0

            val baseOffset = fIdx * WT_FRAME_SIZE
            for (mip in 0 until WT_MIP_LEVELS) {
                val maxH = WT_MIP_MAX_HARMONICS[mip]
                workRe.fill(0.0)
                workIm.fill(0.0)
                // Copy harmonics 1..maxH and conjugate symmetric mirror bins
                val lim = maxH.coerceAtMost(WT_FRAME_SIZE / 2 - 1)
                for (h in 1..lim) {
                    workRe[h] = specRe[h]
                    workIm[h] = specIm[h]
                    val mirror = WT_FRAME_SIZE - h
                    workRe[mirror] = specRe[mirror]
                    workIm[mirror] = specIm[mirror]
                }
                Radix2Fft2048.transform(workRe, workIm, inverse = true)

                // Softly guard peak to avoid Gibbs overshoot clipping
                var mipPeak = 0.0
                for (i in 0 until WT_FRAME_SIZE) {
                    val av = abs(workRe[i])
                    if (av > mipPeak) mipPeak = av
                }
                val mipGain = if (mipPeak > 1.0) 0.98 / mipPeak else 1.0
                val dest = mipData[mip]
                for (i in 0 until WT_FRAME_SIZE) {
                    dest[baseOffset + i] = (workRe[i] * mipGain).toFloat()
                }
            }
        }

        return MipMappedWavetable(
            id = id,
            name = name,
            frameCount = frameCount,
            mipData = mipData
        )
    }
}

/**
 * Built-in library of 16 rich, studio-grade multi-frame band-limited wavetables
 * + runtime cache for user-imported `.vital` and `.wav` custom wavetables.
 */
object AuraWavetableBank {

    const val WT_BASIC_SHAPES = 0
    const val WT_ANALOG_SAW = 1
    const val WT_PURE_SQUARE = 2
    const val WT_TRIANGLE = 3
    const val WT_SINE = 4
    const val WT_ACID = 5
    const val WT_VOCAL_FORMANT = 6
    const val WT_DIGITAL_FM = 7
    const val WT_METALLIC_BELL = 8
    const val WT_HOLLOW_PAD = 9
    const val WT_ORGAN_HARMONICS = 10
    const val WT_HARSH_BASS = 11
    const val WT_GLASS_BELL = 12
    const val WT_REESE_MORPH = 13
    const val WT_CYBER_GROWL = 14
    const val WT_SPECTRAL_CHOIR = 15

    val BUILTIN_NAMES: List<String> = listOf(
        "Basic Shapes",
        "Analog Saw",
        "Pure Square",
        "Triangle",
        "Sine",
        "Acid",
        "Vocal Formant",
        "Digital FM",
        "Metallic Bell",
        "Hollow Pad",
        "Organ Harmonics",
        "Harsh Bass",
        "Glass Bell",
        "Reese Morph",
        "Cyber Growl",
        "Spectral Choir"
    )

    val BUILTIN_COUNT: Int = BUILTIN_NAMES.size

    private val builtinCache = arrayOfNulls<MipMappedWavetable>(BUILTIN_NAMES.size)

    // Custom imported tables keyed by "<filePath>#osc1" or "<filePath>#osc2" or "<filePath>"
    private val customTables = ConcurrentHashMap<String, MipMappedWavetable>()

    fun getBuiltin(index: Int): MipMappedWavetable {
        val idx = index.coerceIn(0, BUILTIN_NAMES.lastIndex)
        builtinCache[idx]?.let { return it }
        synchronized(builtinCache) {
            builtinCache[idx]?.let { return it }
            val built = generateBuiltin(idx)
            builtinCache[idx] = built
            return built
        }
    }

    fun putCustom(key: String, table: MipMappedWavetable) {
        customTables[key] = table
    }

    fun getCustom(key: String?): MipMappedWavetable? =
        if (key.isNullOrBlank()) null else customTables[key]

    fun clearCustomCache() {
        customTables.clear()
    }

    private fun generateBuiltin(index: Int): MipMappedWavetable {
        val name = BUILTIN_NAMES[index]
        val frames = when (index) {
            WT_BASIC_SHAPES -> genBasicShapes()
            WT_ANALOG_SAW -> genAnalogSaw()
            WT_PURE_SQUARE -> genPureSquare()
            WT_TRIANGLE -> genTriangle()
            WT_SINE -> genSine()
            WT_ACID -> genAcid303()
            WT_VOCAL_FORMANT -> genVocalFormant()
            WT_DIGITAL_FM -> genDigitalFm()
            WT_METALLIC_BELL -> genMetallicBell()
            WT_HOLLOW_PAD -> genHollowPad()
            WT_ORGAN_HARMONICS -> genOrganHarmonics()
            WT_HARSH_BASS -> genHarshBass()
            WT_GLASS_BELL -> genGlassBell()
            WT_REESE_MORPH -> genReeseMorph()
            WT_CYBER_GROWL -> genCyberGrowl()
            else -> genSpectralChoir()
        }
        return WavetableBuilder.build("builtin_$index", name, frames)
    }

    private fun makeFrames(count: Int, gen: (frameNorm: Float, phase: Double) -> Double): List<FloatArray> {
        return List(count) { f ->
            val fn = if (count <= 1) 0f else f.toFloat() / (count - 1)
            FloatArray(WT_FRAME_SIZE) { i ->
                val ph = i.toDouble() / WT_FRAME_SIZE
                gen(fn, ph).toFloat()
            }
        }
    }

    // 0. Basic Shapes: Sine -> Triangle -> Saw -> Square -> Narrow Pulse
    private fun genBasicShapes(): List<FloatArray> = makeFrames(17) { fn, p ->
        val seg = fn * 4f
        val sine = sin(2.0 * PI * p)
        val tri = 1.0 - 4.0 * abs(p - 0.5)
        val saw = 1.0 - 2.0 * p
        val sq = if (p < 0.5) 1.0 else -1.0
        val pulse = if (p < 0.18) 1.0 else -1.0
        when {
            seg < 1f -> sine * (1f - seg) + tri * seg
            seg < 2f -> tri * (2f - seg) + saw * (seg - 1f)
            seg < 3f -> saw * (3f - seg) + sq * (seg - 2f)
            else -> sq * (4f - seg) + pulse * (seg - 3f)
        }
    }

    // 1. Analog Saw: Classic Juno/Moog/CS-80 warm drifted sawtooth morphing into subtle double-saw saturation
    private fun genAnalogSaw(): List<FloatArray> = makeFrames(16) { fn, p ->
        val rawSaw = 1.0 - 2.0 * p
        val warmCurve = tanh(rawSaw * (1.15 + fn * 0.65))
        val secondSaw = 1.0 - 2.0 * ((p + 0.08 * fn) % 1.0)
        warmCurve * (1.0 - 0.25 * fn) + secondSaw * (0.25 * fn) + 0.08 * sin(2.0 * PI * p)
    }

    // 2. Pure Square: Clean 50% square morphing across analog PWM duty cycle
    private fun genPureSquare(): List<FloatArray> = makeFrames(16) { fn, p ->
        val pw = 0.50 - fn * 0.36
        val sq = if (p < pw) 1.0 else -1.0
        val edgeWarmth = 0.06 * sin(2.0 * PI * p)
        tanh((sq + edgeWarmth) * 1.15)
    }

    // 3. Triangle: Pure vintage triangle morphing into warm rounded fold
    private fun genTriangle(): List<FloatArray> = makeFrames(16) { fn, p ->
        val tri = 1.0 - 4.0 * abs(p - 0.5)
        val warm = tanh(tri * (1.0 + fn * 1.8))
        tri * (1.0 - fn * 0.5) + warm * (fn * 0.5) + 0.06 * fn * sin(6.0 * PI * p)
    }

    // 4. Sine: Ultra-pure fundamental sine morphing into warm sub-harmonic saturation
    private fun genSine(): List<FloatArray> = makeFrames(16) { fn, p ->
        val s1 = sin(2.0 * PI * p)
        val s2 = sin(4.0 * PI * p) * (0.18 * fn)
        val s3 = sin(6.0 * PI * p) * (0.12 * fn * fn)
        tanh((s1 + s2 + s3) * (1.0 + fn * 0.45))
    }

    // 5. Acid: Classic TB-303 diode-saturated saw/square hybrid with resonant overtone bump
    private fun genAcid303(): List<FloatArray> = makeFrames(16) { fn, p ->
        val sq = if (p < 0.48) 0.9 else -0.9
        val saw = 1.0 - 2.0 * p
        val base = saw * (1.0 - fn * 0.65) + sq * (fn * 0.65)
        val resHarm = 3.0 + fn * 14.0
        val squelch = sin(2.0 * PI * p * resHarm) * (1.0 - p) * (0.25 + fn * 0.55)
        tanh((base + squelch) * 1.6)
    }

    // 6. Vocal Formant: Morphs smoothly across A -> E -> I -> O -> U vocal spectra
    private fun genVocalFormant(): List<FloatArray> {
        val formants = arrayOf(
            doubleArrayOf(5.0, 9.0, 18.0),   // A
            doubleArrayOf(3.5, 14.0, 20.0),  // E
            doubleArrayOf(2.5, 17.0, 24.0),  // I
            doubleArrayOf(4.0, 7.0, 16.0),   // O
            doubleArrayOf(2.5, 5.5, 15.0)    // U
        )
        return makeFrames(17) { fn, p ->
            val pos = fn * (formants.size - 1)
            val i0 = pos.toInt().coerceIn(0, formants.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(formants.lastIndex)
            val t = pos - i0
            val f1 = formants[i0][0] * (1 - t) + formants[i1][0] * t
            val f2 = formants[i0][1] * (1 - t) + formants[i1][1] * t
            val f3 = formants[i0][2] * (1 - t) + formants[i1][2] * t
            var sum = 0.0
            for (h in 1..28) {
                val d1 = (h - f1) / 1.8
                val d2 = (h - f2) / 2.4
                val d3 = (h - f3) / 3.2
                val amp = kotlin.math.exp(-d1 * d1) + 0.75 * kotlin.math.exp(-d2 * d2) + 0.4 * kotlin.math.exp(-d3 * d3)
                sum += (amp + 0.12 / h) * sin(2.0 * PI * p * h)
            }
            sum
        }
    }

    // 7. Digital FM: Clean sine sweeping into intense 2-op FM sidebands
    private fun genDigitalFm(): List<FloatArray> = makeFrames(16) { fn, p ->
        val modRatio = 2.0 + floor(fn * 3.0)
        val index = 0.35 + fn * 6.0
        val mod = sin(2.0 * PI * p * modRatio)
        sin(2.0 * PI * p + index * mod) * 0.8 + 0.2 * sin(2.0 * PI * p * 3.0 + index * 0.5 * mod)
    }

    // 8. Metallic Bell: High-order FM/additive glassy metallic partials (808 Cowbell / FM bells)
    private fun genMetallicBell(): List<FloatArray> = makeFrames(16) { fn, p ->
        val idx = 0.45 + fn * 4.5
        val a = sin(2.0 * PI * p + idx * sin(2.0 * PI * p * 5.0))
        val b = sin(2.0 * PI * p * 2.0 + idx * 0.6 * sin(2.0 * PI * p * 7.0))
        val c = sin(2.0 * PI * p * 9.0) * (0.2 + 0.5 * fn)
        a * 0.6 + b * 0.4 + c * 0.35
    }

    // 9. Hollow Pad: Odd harmonics with sweeping spectral notch
    private fun genHollowPad(): List<FloatArray> = makeFrames(16) { fn, p ->
        val notchCenter = 3.0 + fn * 14.0
        var sum = 0.0
        for (h in 1..25 step 2) {
            val dist = abs(h - notchCenter)
            val notch = (dist / 4.0).coerceIn(0.15, 1.0)
            sum += notch * sin(2.0 * PI * p * h) / (h * 0.9)
        }
        sum
    }

    // 10. Organ Harmonics: Classic M1 / drawbar combinations morphing from percussive house to full cathedral
    private fun genOrganHarmonics(): List<FloatArray> {
        val drawbars = intArrayOf(1, 2, 3, 4, 6, 8, 10, 12, 16)
        return makeFrames(16) { fn, p ->
            var sum = 0.0
            for (d in drawbars.indices) {
                val h = drawbars[d]
                val w = when {
                    d == 0 -> 1.0
                    d == 1 -> 0.55 + 0.45 * fn
                    d == 2 -> 0.48 + 0.35 * fn
                    else -> ((fn * 1.4 - d * 0.1).coerceIn(0.0, 1.0)) * (0.85 / (1.0 + d * 0.22))
                }
                sum += w * sin(2.0 * PI * p * h)
            }
            sum
        }
    }

    // 11. Harsh Bass: Aggressive Chebyshev wavefolder + sub anchor (Opium Rage / Jump Up Frog)
    private fun genHarshBass(): List<FloatArray> = makeFrames(16) { fn, p ->
        val drive = 1.2 + fn * 7.5
        val core = sin(2.0 * PI * p) + 0.55 * (1.0 - 2.0 * p)
        val folded = sin(core * drive)
        val sub = sin(2.0 * PI * p) * 0.55
        tanh((folded * 0.85 + sub) * 1.55)
    }

    // 12. Glass Bell: Pure fundamental + shimmering high crystal bell overtones (PluggnB / Noir Glass)
    private fun genGlassBell(): List<FloatArray> = makeFrames(16) { fn, p ->
        val shimmer = 0.22 + fn * 0.78
        sin(2.0 * PI * p) * 0.90 +
            sin(2.0 * PI * p * 3.0) * 0.25 * shimmer +
            sin(2.0 * PI * p * 5.0) * 0.26 * shimmer +
            sin(2.0 * PI * p * 7.0) * 0.22 * shimmer +
            sin(2.0 * PI * p * 11.0) * 0.18 * shimmer +
            sin(2.0 * PI * p * 16.0) * 0.14 * fn
    }

    // 13. Reese Morph: Rich beating multi-harmonic detuned cluster
    private fun genReeseMorph(): List<FloatArray> = makeFrames(16) { fn, p ->
        val shift = fn * 2.0 * PI
        var sum = 0.0
        for (h in 1..18) {
            val ph1 = 2.0 * PI * p * h
            val ph2 = ph1 + shift * (h * 0.37)
            val ph3 = ph1 - shift * (h * 0.23)
            sum += (sin(ph1) + 0.8 * sin(ph2) + 0.7 * sin(ph3)) / (h * 0.85)
        }
        tanh(sum * 0.75)
    }

    // 14. Cyber Growl: Comb-like neuro/dubstep harmonic sweep
    private fun genCyberGrowl(): List<FloatArray> = makeFrames(16) { fn, p ->
        val peak1 = 4.0 + fn * 10.0
        val peak2 = 16.0 - fn * 7.0
        var sum = 0.0
        for (h in 1..30) {
            val g1 = kotlin.math.exp(-((h - peak1) * (h - peak1)) / 5.0)
            val g2 = kotlin.math.exp(-((h - peak2) * (h - peak2)) / 8.0)
            val amp = (g1 + 0.8 * g2) * (if (h % 2 == 1) 1.0 else 0.65)
            sum += amp * sin(2.0 * PI * p * h + fn * h * 0.3)
        }
        tanh(sum * 1.15)
    }

    // 15. Spectral Choir: Airy multi-formant choral pad
    private fun genSpectralChoir(): List<FloatArray> = makeFrames(16) { fn, p ->
        val c1 = 3.0 + fn * 3.5
        val c2 = 9.0 + fn * 6.0
        var sum = 0.0
        for (h in 1..26) {
            val env = kotlin.math.exp(-((h - c1) * (h - c1)) / 4.5) +
                0.65 * kotlin.math.exp(-((h - c2) * (h - c2)) / 9.0) +
                0.35 / h
            sum += env * sin(2.0 * PI * p * h + sin(h * 1.7) * 0.5)
        }
        sum
    }
}

/**
 * Helper to compute octave-level spectral energy for unit tests and visualizers.
 */
internal fun computeHarmonicEnergyAbove(frame: FloatArray, minBin: Int): Double {
    val re = DoubleArray(WT_FRAME_SIZE) { i -> frame.getOrElse(i) { 0f }.toDouble() }
    val im = DoubleArray(WT_FRAME_SIZE)
    Radix2Fft2048.transform(re, im, inverse = false)
    var energy = 0.0
    val start = minBin.coerceIn(1, WT_FRAME_SIZE / 2 - 1)
    for (k in start until WT_FRAME_SIZE / 2) {
        energy += re[k] * re[k] + im[k] * im[k]
    }
    return energy / WT_FRAME_SIZE
}

internal fun log2Safe(x: Double): Double = ln(x.coerceAtLeast(1e-12)) / ln(2.0)
