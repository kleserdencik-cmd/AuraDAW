package com.example.plugins.slice

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Stereo/mono in-memory audio buffer for AuraSlice (capped up to 60 seconds).
 */
data class SliceAudioBuffer(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
    val displayName: String,
    val sourcePath: String? = null
) {
    val frameCount: Int get() = left.size
    val durationSec: Float get() = left.size.toFloat() / sampleRate.coerceAtLeast(8000)

    /** Downsampled min/max peak array (length = 2 * bins) for fast 60fps Compose Canvas rendering. */
    fun buildPeaks(bins: Int = 220): FloatArray {
        val count = bins.coerceIn(32, 480)
        val peaks = FloatArray(count)
        val n = left.size
        if (n <= 0) return peaks
        val samplesPerBin = n.toFloat() / count.toFloat()
        for (b in 0 until count) {
            val s0 = (b * samplesPerBin).toInt().coerceIn(0, n - 1)
            val s1 = ((b + 1) * samplesPerBin).toInt().coerceIn(s0 + 1, n)
            val step = ((s1 - s0) / 16).coerceAtLeast(1)
            var maxAbs = 0f
            var idx = s0
            while (idx < s1) {
                val a = maxOf(abs(left[idx]), abs(right[idx]))
                if (a > maxAbs) maxAbs = a
                idx += step
            }
            peaks[b] = maxAbs.coerceIn(0f, 1f)
        }
        return peaks
    }
}

/**
 * Generates the 8 built-in procedural starter loops (2 bars at 120 BPM = 4.0 sec @ 44.1 kHz)
 * purely in Kotlin and caches them in memory. Strictly runs off the real-time audio thread.
 */
object AuraSliceStarterLoops {
    const val SAMPLE_RATE = 44100
    private const val BPM = 120.0
    private const val LOOP_BARS = 2
    private const val LOOP_BEATS = LOOP_BARS * 4.0 // 8 beats
    private const val LOOP_SAMPLES = (SAMPLE_RATE * (LOOP_BEATS * 60.0 / BPM)).toInt() // 176,400 samples = 4.0s
    private const val STEP_16_SAMPLES = LOOP_SAMPLES / 32 // 32 sixteenth-notes in 2 bars

    private val cache = ConcurrentHashMap<AuraSliceStarterLoop, SliceAudioBuffer>()

    fun get(loop: AuraSliceStarterLoop): SliceAudioBuffer =
        cache.getOrPut(loop) { generate(loop) }

    private fun generate(loop: AuraSliceStarterLoop): SliceAudioBuffer {
        val l = FloatArray(LOOP_SAMPLES)
        val r = FloatArray(LOOP_SAMPLES)
        when (loop) {
            AuraSliceStarterLoop.CLASSIC_BREAKBEAT -> genClassicBreakbeat(l, r)
            AuraSliceStarterLoop.BOOMBAP_90S -> genBoomBap90s(l, r)
            AuraSliceStarterLoop.LOFI_RHODES -> genLofiRhodes(l, r)
            AuraSliceStarterLoop.NOIR_SOUL -> genNoirSoul(l, r)
            AuraSliceStarterLoop.PHONK_COWBELL -> genPhonkCowbell(l, r)
            AuraSliceStarterLoop.TRAP_PERC -> genTrapPerc(l, r)
            AuraSliceStarterLoop.ELECTRO_ACID -> genElectroAcid(l, r)
            AuraSliceStarterLoop.VOCAL_PAD -> genVocalPad(l, r)
        }
        normalizeStereo(l, r, 0.92f)
        return SliceAudioBuffer(l, r, SAMPLE_RATE, loop.displayName, sourcePath = null)
    }

    private fun midiHz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun addKick(l: FloatArray, r: FloatArray, start: Int, vel: Float, punchHz: Float = 155f, baseHz: Float = 48f, decaySec: Float = 0.22f) {
        val len = (decaySec * SAMPLE_RATE).toInt()
        var ph = 0.0
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= l.size) break
            val t = i.toFloat() / SAMPLE_RATE
            val pitchEnv = exp((-t * 42f).toDouble()).toFloat()
            val freq = baseHz + punchHz * pitchEnv
            ph += 2.0 * PI * freq / SAMPLE_RATE
            val amp = exp((-t / (decaySec * 0.38f)).toDouble()).toFloat()
            val click = if (i < 110) sin(i * 0.65f) * (1f - i / 110f) * 0.45f else 0f
            val s = tanh(((sin(ph).toFloat() * 1.45f + click) * amp).toDouble()).toFloat() * vel
            l[idx] += s
            r[idx] += s
        }
    }

    private fun addSnare(l: FloatArray, r: FloatArray, start: Int, vel: Float, snappy: Float = 0.78f, seed: Int = 12345, pan: Float = 0f) {
        val len = (0.19f * SAMPLE_RATE).toInt()
        var rng = seed
        var ph = 0.0
        var hpPrev = 0f
        var hpOut = 0f
        val gL = (0.5f - pan * 0.35f).coerceIn(0.15f, 0.95f) * 1.35f
        val gR = (0.5f + pan * 0.35f).coerceIn(0.15f, 0.95f) * 1.35f
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= l.size) break
            val t = i.toFloat() / SAMPLE_RATE
            rng = rng * 1664525 + 1013904223
            val white = ((rng ushr 16) / 32768f) - 1f
            hpOut = 0.84f * (hpOut + white - hpPrev)
            hpPrev = white
            val freq = 185f + 160f * exp((-t * 55f).toDouble()).toFloat()
            ph += 2.0 * PI * freq / SAMPLE_RATE
            val body = sin(ph).toFloat() * exp((-t * 28f).toDouble()).toFloat() * 0.72f
            val noise = hpOut * exp((-t * 19f).toDouble()).toFloat() * snappy
            val s = tanh(((body + noise) * 1.35f).toDouble()).toFloat() * vel
            l[idx] += s * gL
            r[idx] += s * gR
        }
    }

    private fun addHat(l: FloatArray, r: FloatArray, start: Int, vel: Float, open: Boolean = false, pan: Float = 0.18f, seed: Int = 777) {
        val dur = if (open) 0.24f else 0.055f
        val len = (dur * SAMPLE_RATE).toInt()
        var rng = seed
        var hp1 = 0f
        var prev1 = 0f
        var hp2 = 0f
        var prev2 = 0f
        val gL = (0.5f - pan * 0.42f).coerceIn(0.1f, 0.95f) * 1.4f
        val gR = (0.5f + pan * 0.42f).coerceIn(0.1f, 0.95f) * 1.4f
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= l.size) break
            val t = i.toFloat() / SAMPLE_RATE
            rng = rng * 1664525 + 1013904223
            val white = ((rng ushr 16) / 32768f) - 1f
            // Metallic cluster + high-passed noise
            val metal = sin(t * 2.0 * PI * 3140.0).toFloat() * 0.25f +
                sin(t * 2.0 * PI * 4780.0).toFloat() * 0.22f +
                sin(t * 2.0 * PI * 6890.0).toFloat() * 0.20f
            val raw = white * 0.78f + metal * 0.45f
            hp1 = 0.72f * (hp1 + raw - prev1); prev1 = raw
            hp2 = 0.72f * (hp2 + hp1 - prev2); prev2 = hp1
            val env = exp((-t / (dur * 0.34f)).toDouble()).toFloat()
            val s = hp2 * env * vel
            l[idx] += s * gL
            r[idx] += s * gR
        }
    }

    private fun addClap(l: FloatArray, r: FloatArray, start: Int, vel: Float) {
        val offsets = intArrayOf(0, 460, 920, 1450)
        for ((k, off) in offsets.withIndex()) {
            val len = (if (k == 3) 0.16f else 0.025f) * SAMPLE_RATE
            var rng = 5501 + k * 911
            var bp = 0f
            var lp = 0f
            for (i in 0 until len.toInt()) {
                val idx = start + off + i
                if (idx >= l.size) break
                val t = i.toFloat() / SAMPLE_RATE
                rng = rng * 1664525 + 1013904223
                val w = ((rng ushr 16) / 32768f) - 1f
                lp += 0.28f * (w - lp)
                bp += 0.12f * (lp - bp)
                val band = lp - bp
                val env = exp((-t * (if (k == 3) 20f else 90f)).toDouble()).toFloat()
                val s = band * env * vel * 1.45f
                l[idx] += s * (if (k % 2 == 0) 1.05f else 0.85f)
                r[idx] += s * (if (k % 2 == 0) 0.85f else 1.05f)
            }
        }
    }

    private fun addVinylNoise(l: FloatArray, r: FloatArray, amount: Float, seed: Int = 9911) {
        var rng = seed
        var lp = 0f
        for (i in l.indices) {
            rng = rng * 1664525 + 1013904223
            val w = ((rng ushr 16) / 32768f) - 1f
            lp += 0.18f * (w - lp)
            val pop = if ((rng and 0x1FFFF) == 7) ((rng shr 18) and 7) * 0.032f else 0f
            val n = lp * amount + pop
            l[i] += n
            r[i] += n * 0.92f
        }
    }

    // 1. Classic Breakbeat (fast energetic Amen-style break with ghost snares)
    private fun genClassicBreakbeat(l: FloatArray, r: FloatArray) {
        val kickSteps = intArrayOf(0, 2, 10, 11, 16, 18, 26, 29)
        val snareSteps = intArrayOf(4, 12, 20, 28)
        val ghostSteps = intArrayOf(7, 9, 15, 23, 25, 30, 31)
        val openHatSteps = intArrayOf(6, 14, 22, 30)

        for (step in 0 until 32) {
            val pos = step * STEP_16_SAMPLES
            if (step in kickSteps) addKick(l, r, pos, if (step % 16 == 0) 0.95f else 0.82f, 175f, 52f, 0.19f)
            if (step in snareSteps) addSnare(l, r, pos, 0.92f, 0.88f, seed = 100 + step)
            if (step in ghostSteps) addSnare(l, r, pos, 0.34f, 0.62f, seed = 500 + step, pan = -0.15f)
            val isOpen = step in openHatSteps
            addHat(l, r, pos, if (step % 2 == 0) 0.48f else 0.30f, open = isOpen, pan = if (step % 2 == 0) 0.22f else -0.18f, seed = 900 + step)
        }
    }

    // 2. Boom-Bap 90s (dusty swung hip-hop groove with thick bass hits)
    private fun genBoomBap90s(l: FloatArray, r: FloatArray) {
        val kickSteps = intArrayOf(0, 7, 10, 16, 22, 26)
        val snareSteps = intArrayOf(4, 12, 20, 28)
        val swingOffset = (STEP_16_SAMPLES * 0.16f).toInt()
        for (step in 0 until 32) {
            val pos = step * STEP_16_SAMPLES + if (step % 2 == 1) swingOffset else 0
            if (step in kickSteps) addKick(l, r, pos, 0.96f, 130f, 44f, 0.28f)
            if (step in snareSteps) {
                addSnare(l, r, pos, 0.88f, 0.72f, seed = 200 + step)
                addClap(l, r, pos + 60, 0.38f)
            }
            if (step % 2 == 0) {
                addHat(l, r, pos, if (step % 4 == 0) 0.42f else 0.28f, open = (step == 14 || step == 30), pan = 0.20f, seed = 300 + step)
            }
        }
        // Subtle dusty upright bass notes
        val bassNotes = listOf(0 to 38, 10 to 36, 16 to 33, 26 to 36)
        for ((st, midi) in bassNotes) {
            val start = st * STEP_16_SAMPLES
            val len = STEP_16_SAMPLES * 5
            val f = midiHz(midi)
            var ph = 0.0
            for (i in 0 until len) {
                val idx = start + i
                if (idx >= l.size) break
                val t = i.toFloat() / SAMPLE_RATE
                ph += 2.0 * PI * f / SAMPLE_RATE
                val env = (1f - exp((-t * 80f).toDouble()).toFloat()) * exp((-t * 3.8f).toDouble()).toFloat()
                val s = (sin(ph).toFloat() * 0.85f + sin(ph * 2.0).toFloat() * 0.22f) * env * 0.48f
                l[idx] += s
                r[idx] += s
            }
        }
        addVinylNoise(l, r, 0.032f, seed = 404)
    }

    // 3. Lo-Fi Rhodes Chords (4 warm jazz chords + light vinyl)
    private fun genLofiRhodes(l: FloatArray, r: FloatArray) {
        val chords = listOf(
            intArrayOf(50, 57, 60, 64, 67), // Dm9
            intArrayOf(43, 55, 59, 64, 69), // G13
            intArrayOf(48, 55, 59, 62, 67), // Cmaj9
            intArrayOf(45, 55, 61, 64, 68)  // A7#5
        )
        val chordLen = LOOP_SAMPLES / 4
        for ((ci, notes) in chords.withIndex()) {
            val start = ci * chordLen
            for ((ni, midi) in notes.withIndex()) {
                val strum = ni * 420
                val freq = midiHz(midi)
                val pan = -0.35f + (ni / 4f) * 0.70f
                val gL = 0.5f - pan * 0.45f
                val gR = 0.5f + pan * 0.45f
                var ph = 0.0
                for (i in 0 until chordLen - strum) {
                    val idx = start + strum + i
                    if (idx >= l.size) break
                    val t = i.toFloat() / SAMPLE_RATE
                    val wow = 1.0 + 0.0022 * sin(2.0 * PI * 1.4 * t)
                    ph += 2.0 * PI * freq * wow / SAMPLE_RATE
                    val atk = (t / 0.009f).coerceAtMost(1f)
                    val rel = if (i > chordLen - strum - 1800) ((chordLen - strum - i) / 1800f).coerceIn(0f, 1f) else 1f
                    val bodyEnv = exp((-t * 1.9f).toDouble()).toFloat() * atk * rel
                    val tineEnv = exp((-t * 16f).toDouble()).toFloat() * atk
                    val trem = 0.86f + 0.14f * sin(2.0 * PI * 3.8 * t).toFloat()
                    val tone = sin(ph).toFloat() * 0.78f +
                        sin(ph * 2.0).toFloat() * 0.18f +
                        sin(ph * 7.0).toFloat() * 0.14f * tineEnv
                    val s = tanh((tone * bodyEnv * trem * 0.42f).toDouble()).toFloat()
                    l[idx] += s * gL
                    r[idx] += s * gR
                }
            }
        }
        addVinylNoise(l, r, 0.036f, seed = 808)
    }

    // 4. Noir Soul Loop (dark minor cinematic soul progression)
    private fun genNoirSoul(l: FloatArray, r: FloatArray) {
        val chords = listOf(
            intArrayOf(48, 55, 58, 62, 63), // Cm9
            intArrayOf(41, 53, 56, 60, 63), // Fm7
            intArrayOf(44, 51, 55, 58, 63), // Abmaj7
            intArrayOf(43, 53, 56, 59, 62)  // G7b9
        )
        val chordLen = LOOP_SAMPLES / 4
        var lpL = 0f
        var lpR = 0f
        for ((ci, notes) in chords.withIndex()) {
            val start = ci * chordLen
            for ((ni, midi) in notes.withIndex()) {
                val freq = midiHz(midi)
                var ph = 0.0
                val pan = -0.4f + ni * 0.2f
                val gL = 0.55f - pan * 0.35f
                val gR = 0.55f + pan * 0.35f
                for (i in 0 until chordLen) {
                    val idx = start + i
                    if (idx >= l.size) break
                    val t = i.toFloat() / SAMPLE_RATE
                    val vib = 1.0 + 0.003 * sin(2.0 * PI * 4.6 * t)
                    ph += 2.0 * PI * freq * vib / SAMPLE_RATE
                    val atk = (t / 0.035f).coerceAtMost(1f)
                    val rel = if (i > chordLen - 2200) ((chordLen - i) / 2200f).coerceIn(0f, 1f) else 1f
                    val env = atk * rel * (0.45f + 0.55f * exp((-t * 1.4f).toDouble()).toFloat())
                    val organ = sin(ph).toFloat() * 0.65f +
                        sin(ph * 2.0).toFloat() * 0.25f +
                        sin(ph * 3.0).toFloat() * 0.14f
                    val s = organ * env * 0.28f
                    l[idx] += s * gL
                    r[idx] += s * gR
                }
            }
        }
        // Dark tape low-pass coloration
        for (i in l.indices) {
            lpL += 0.22f * (l[i] - lpL)
            lpR += 0.22f * (r[i] - lpR)
            l[i] = tanh((lpL * 1.35f).toDouble()).toFloat()
            r[i] = tanh((lpR * 1.35f).toDouble()).toFloat()
        }
        addVinylNoise(l, r, 0.025f, seed = 666)
    }

    // 5. Phonk Cowbell Riff (classic overdriven 808 cowbell melody + punchy 808 hits)
    private fun genPhonkCowbell(l: FloatArray, r: FloatArray) {
        val melody = listOf(
            0 to 67, 2 to 67, 3 to 70, 6 to 67, 8 to 72, 10 to 70, 12 to 67, 14 to 65,
            16 to 67, 18 to 67, 19 to 70, 22 to 74, 24 to 72, 26 to 70, 28 to 67, 30 to 63
        )
        for ((step, midi) in melody) {
            val start = step * STEP_16_SAMPLES
            val len = (STEP_16_SAMPLES * 1.75f).toInt()
            val f1 = midiHz(midi)
            val f2 = f1 * 1.4815 // classic TR-808 cowbell metallic ratio (800/540)
            var ph1 = 0.0
            var ph2 = 0.0
            var bp = 0f
            var lp = 0f
            for (i in 0 until len) {
                val idx = start + i
                if (idx >= l.size) break
                val t = i.toFloat() / SAMPLE_RATE
                ph1 += 2.0 * PI * f1 / SAMPLE_RATE
                ph2 += 2.0 * PI * f2 / SAMPLE_RATE
                val sq1 = if (sin(ph1) >= 0.0) 1f else -1f
                val sq2 = if (sin(ph2) >= 0.0) 1f else -1f
                val raw = (sq1 + sq2) * 0.5f
                lp += 0.34f * (raw - lp)
                bp += 0.09f * (lp - bp)
                val band = lp - bp
                val env = (t / 0.002f).coerceAtMost(1f) * exp((-t * 11.5f).toDouble()).toFloat()
                val sat = tanh((band * env * 3.8f).toDouble()).toFloat() * 0.65f
                l[idx] += sat
                r[idx] += sat * 0.96f
            }
        }
        // Punchy Phonk 808 backing kicks
        for (kStep in intArrayOf(0, 6, 10, 16, 22, 26)) {
            addKick(l, r, kStep * STEP_16_SAMPLES, 0.85f, 160f, 45f, 0.25f)
        }
    }

    // 6. Trap Perc Groove (tight claps, rolling 32nd hats, rimshots, shakers)
    private fun genTrapPerc(l: FloatArray, r: FloatArray) {
        val clapSteps = intArrayOf(8, 24)
        val rimSteps = intArrayOf(3, 6, 14, 19, 22, 29)
        for (step in 0 until 32) {
            val pos = step * STEP_16_SAMPLES
            if (step in clapSteps) addClap(l, r, pos, 0.92f)
            if (step in rimSteps) {
                // Crisp woody rimshot
                val len = (0.045f * SAMPLE_RATE).toInt()
                var ph = 0.0
                for (i in 0 until len) {
                    val idx = pos + i
                    if (idx >= l.size) break
                    val t = i.toFloat() / SAMPLE_RATE
                    ph += 2.0 * PI * (1280.0 + 600.0 * exp(-t * 80.0)) / SAMPLE_RATE
                    val s = tanh((sin(ph) * 2.2).toDouble()).toFloat() * exp((-t * 55f).toDouble()).toFloat() * 0.58f
                    l[idx] += s * 0.72f
                    r[idx] += s * 1.15f
                }
            }
            // Rolling trap hi-hats & 32nd-note triplet bursts
            addHat(l, r, pos, if (step % 4 == 0) 0.56f else 0.36f, open = (step == 12 || step == 28), pan = -0.22f, seed = 1200 + step)
            if (step == 7 || step == 15 || step == 23 || step == 30 || step == 31) {
                addHat(l, r, pos + STEP_16_SAMPLES / 2, 0.32f, open = false, pan = 0.28f, seed = 2200 + step)
                if (step == 15 || step == 31) {
                    addHat(l, r, pos + STEP_16_SAMPLES / 3, 0.26f, open = false, pan = -0.32f, seed = 3200 + step)
                }
            }
        }
        addKick(l, r, 0, 0.85f, 165f, 46f, 0.20f)
        addKick(l, r, 10 * STEP_16_SAMPLES, 0.78f, 165f, 46f, 0.18f)
        addKick(l, r, 16 * STEP_16_SAMPLES, 0.88f, 165f, 46f, 0.20f)
    }

    // 7. Electro Acid Arp (TB-303 squelchy resonant synth arp)
    private fun genElectroAcid(l: FloatArray, r: FloatArray) {
        val pattern = intArrayOf(
            36, 48, 39, 43, 36, 46, 43, 39,
            36, 48, 51, 43, 41, 48, 43, 39,
            36, 48, 39, 43, 55, 48, 46, 43,
            41, 48, 43, 39, 34, 46, 43, 39
        )
        var ph = 0.0
        var ic1 = 0f
        var ic2 = 0f
        for (step in 0 until 32) {
            val start = step * STEP_16_SAMPLES
            val freq = midiHz(pattern[step])
            val accented = (step % 4 == 0 || step % 7 == 0)
            for (i in 0 until STEP_16_SAMPLES) {
                val idx = start + i
                if (idx >= l.size) break
                val t = i.toFloat() / SAMPLE_RATE
                val globalT = idx.toFloat() / LOOP_SAMPLES
                ph += freq / SAMPLE_RATE
                if (ph >= 1.0) ph -= 1.0
                val saw = (ph * 2.0 - 1.0).toFloat()
                val sq = if (ph < 0.5) 0.5f else -0.5f
                val osc = saw * 0.75f + sq * 0.25f

                // Resonant acid filter sweep
                val envF = exp((-t * (if (accented) 14f else 22f)).toDouble()).toFloat()
                val lfo = 0.5f + 0.5f * sin(2.0 * PI * globalT).toFloat()
                val cutoff = (260f + (1800f + lfo * 2400f) * envF + if (accented) 900f * envF else 0f)
                    .coerceIn(180f, 12000f)
                val g = tan(PI * cutoff / SAMPLE_RATE).toFloat().coerceIn(0.01f, 3.8f)
                val k = 0.42f // high 303 resonance
                val a1 = 1f / (1f + g * (g + k))
                val a2 = g * a1
                val a3 = g * a2
                val v3 = osc - ic2
                val v1 = a1 * ic1 + a2 * v3
                val v2 = ic2 + a2 * ic1 + a3 * v3
                ic1 = tanh((2f * v1 - ic1).toDouble()).toFloat()
                ic2 = (2f * v2 - ic2).coerceIn(-3f, 3f)

                val amp = (t / 0.003f).coerceAtMost(1f) * exp((-t * 8.5f).toDouble()).toFloat()
                val s = tanh((v2 * amp * (if (accented) 1.85f else 1.25f)).toDouble()).toFloat() * 0.72f
                val pan = sin(2.0 * PI * step / 8.0).toFloat() * 0.28f
                l[idx] += s * (1f - pan * 0.5f)
                r[idx] += s * (1f + pan * 0.5f)
            }
        }
    }

    // 8. Vocal Pad Texture (3-formant lush choir progression ready for soulful vocal chops)
    private fun genVocalPad(l: FloatArray, r: FloatArray) {
        val chords = listOf(
            intArrayOf(53, 60, 65, 69), // Fmaj
            intArrayOf(50, 57, 62, 65), // Dm
            intArrayOf(46, 53, 58, 62), // Bbmaj
            intArrayOf(48, 55, 60, 64)  // Cmaj
        )
        // Formant centers (Ah, Oh, Ee, Oo)
        val f1List = floatArrayOf(730f, 570f, 270f, 300f)
        val f2List = floatArrayOf(1090f, 840f, 2290f, 870f)
        val chordLen = LOOP_SAMPLES / 4

        for ((ci, notes) in chords.withIndex()) {
            val start = ci * chordLen
            val f1 = f1List[ci % f1List.size]
            val f2 = f2List[ci % f2List.size]
            for ((ni, midi) in notes.withIndex()) {
                val baseFreq = midiHz(midi)
                var ph = 0.0
                var bp1a = 0f; var bp1b = 0f
                var bp2a = 0f; var bp2b = 0f
                val g1 = tan(PI * f1 / SAMPLE_RATE).toFloat().coerceIn(0.01f, 2.5f)
                val g2 = tan(PI * f2 / SAMPLE_RATE).toFloat().coerceIn(0.01f, 2.5f)
                val k = 0.24f
                val a11 = 1f / (1f + g1 * (g1 + k)); val a12 = g1 * a11; val a13 = g1 * a12
                val a21 = 1f / (1f + g2 * (g2 + k)); val a22 = g2 * a21; val a23 = g2 * a22
                val pan = -0.45f + (ni / 3f) * 0.90f
                val gL = 0.55f - pan * 0.35f
                val gR = 0.55f + pan * 0.35f

                for (i in 0 until chordLen) {
                    val idx = start + i
                    if (idx >= l.size) break
                    val t = i.toFloat() / SAMPLE_RATE
                    val vib = 1.0 + 0.0045 * sin(2.0 * PI * (5.1 + ni * 0.25) * t)
                    ph += baseFreq * vib / SAMPLE_RATE
                    if (ph >= 1.0) ph -= 1.0
                    val glottal = (ph * 2.0 - 1.0).toFloat()

                    val v3a = glottal - bp1b
                    val v1a = a11 * bp1a + a12 * v3a
                    val v2a = bp1b + a12 * bp1a + a13 * v3a
                    bp1a = 2f * v1a - bp1a; bp1b = 2f * v2a - bp1b

                    val v3b = glottal - bp2b
                    val v1b = a21 * bp2a + a22 * v3b
                    val v2b = bp2b + a22 * bp2a + a23 * v3b
                    bp2a = 2f * v1b - bp2a; bp2b = 2f * v2b - bp2b

                    val atk = (t / 0.08f).coerceAtMost(1f)
                    val rel = if (i > chordLen - 3200) ((chordLen - i) / 3200f).coerceIn(0f, 1f) else 1f
                    val vocal = (v1a * 0.70f + v1b * 0.42f) * atk * rel * 0.34f
                    l[idx] += vocal * gL
                    r[idx] += vocal * gR
                }
            }
        }
    }

    private fun normalizeStereo(l: FloatArray, r: FloatArray, targetPeak: Float) {
        var peak = 0f
        for (i in l.indices) {
            val a = maxOf(abs(l[i]), abs(r[i]))
            if (a > peak) peak = a
        }
        if (peak < 1e-5f) return
        val g = targetPeak / peak
        for (i in l.indices) {
            l[i] *= g
            r[i] *= g
        }
    }
}

/**
 * Off-audio-thread slicing algorithms for **AuraSlice**:
 * 1. Transients (Auto): 5ms short energy vs 80ms moving average background, 60ms min spacing, top 16 onsets.
 * 2. Grid: exact 4, 8, or 16 equal divisions.
 * 3. Lazy Chop helper: drops markers dynamically at live playhead.
 * 4. Random Chop: up to 16 random start points biased toward non-silent audio regions.
 */
object AuraSliceChopper {

    /**
     * Mode 1: Transients (Auto) — short window (~5ms) vs background (~80ms), min spacing 60ms, up to 16 strongest.
     */
    fun sliceByTransients(
        buffer: SliceAudioBuffer,
        sensitivity: Float,
        existingSlices: List<SliceData> = emptyList()
    ): List<SliceData> {
        val n = buffer.frameCount
        if (n < 512) return sliceByGrid(n, 4, existingSlices)
        val sr = buffer.sampleRate.coerceAtLeast(8000)

        val shortWin = (sr * 0.005f).toInt().coerceAtLeast(32) // ~5 ms
        val hop = (shortWin / 2).coerceAtLeast(16)
        val bgFrames = ((sr * 0.080f) / hop).toInt().coerceAtLeast(6) // ~80 ms background window
        val minSpacingFrames = ((sr * 0.060f) / hop).toInt().coerceAtLeast(4) // 60 ms min spacing

        val numFrames = (n - shortWin) / hop + 1
        if (numFrames <= 2) return sliceByGrid(n, 4, existingSlices)

        val energies = FloatArray(numFrames)
        var maxEnergy = 0f
        for (f in 0 until numFrames) {
            val s0 = f * hop
            var sumSq = 0f
            for (k in 0 until shortWin) {
                val m = (buffer.left[s0 + k] + buffer.right[s0 + k]) * 0.5f
                sumSq += m * m
            }
            val rms = sqrt(sumSq / shortWin)
            energies[f] = rms
            if (rms > maxEnergy) maxEnergy = rms
        }

        if (maxEnergy < 0.005f) return sliceByGrid(n, 8, existingSlices)

        // Sensitivity 0..1 maps to onset ratio threshold 2.6 down to 1.25
        val sens = sensitivity.coerceIn(0f, 1f)
        val ratioThresh = 2.65f - sens * 1.40f
        val absFloor = maxEnergy * (0.14f - sens * 0.10f).coerceAtLeast(0.025f)

        data class Candidate(val samplePos: Int, val strength: Float)
        val candidates = ArrayList<Candidate>(64)

        var lastAcceptedFrame = -minSpacingFrames
        for (f in 1 until numFrames - 1) {
            val e = energies[f]
            if (e < absFloor) continue
            // Local peak check
            if (e < energies[f - 1] || e < energies[f + 1]) continue

            val bgStart = (f - bgFrames).coerceAtLeast(0)
            var bgSum = 0f
            val bgCount = (f - bgStart).coerceAtLeast(1)
            for (b in bgStart until f) bgSum += energies[b]
            val bgAvg = bgSum / bgCount

            val ratio = e / (bgAvg + absFloor * 0.5f)
            val jump = e - energies[f - 1]
            if (ratio >= ratioThresh && jump > 0f) {
                if (f - lastAcceptedFrame >= minSpacingFrames) {
                    val samplePos = (f * hop).coerceIn(0, n - 64)
                    candidates.add(Candidate(samplePos, ratio * e))
                    lastAcceptedFrame = f
                } else if (candidates.isNotEmpty() && ratio * e > candidates.last().strength) {
                    // Replace weaker candidate within the same 60ms window
                    candidates[candidates.lastIndex] = Candidate((f * hop).coerceIn(0, n - 64), ratio * e)
                    lastAcceptedFrame = f
                }
            }
        }

        // Ensure first non-silent onset near beginning is included
        var firstAudible = 0
        val startFloor = maxEnergy * 0.08f
        for (f in 0 until minOf(numFrames, 40)) {
            if (energies[f] >= startFloor) {
                firstAudible = (f * hop).coerceAtLeast(0)
                break
            }
        }
        val minSpacingSamples = (sr * 0.060f).toInt()
        if (candidates.none { abs(it.samplePos - firstAudible) < minSpacingSamples }) {
            candidates.add(Candidate(firstAudible, maxEnergy * 10f))
        }

        // Pick top 16 strongest transients and sort chronologically
        val selectedStarts = candidates
            .sortedByDescending { it.strength }
            .take(AuraSliceParams.SLICE_COUNT)
            .map { it.samplePos }
            .sorted()

        if (selectedStarts.isEmpty()) return sliceByGrid(n, 8, existingSlices)
        return buildSlicesFromStarts(selectedStarts, n, existingSlices)
    }

    /**
     * Mode 2: Grid — exact 4, 8, or 16 equal slices.
     */
    fun sliceByGrid(
        sampleCount: Int,
        divisions: Int,
        existingSlices: List<SliceData> = emptyList()
    ): List<SliceData> {
        val count = divisions.coerceIn(1, AuraSliceParams.SLICE_COUNT)
        val n = sampleCount.coerceAtLeast(64)
        val starts = List(count) { i -> ((i.toLong() * n) / count).toInt() }
        return buildSlicesFromStarts(starts, n, existingSlices)
    }

    /**
     * Mode 4: Random Chop — up to 16 random start positions biased strictly toward non-silent regions.
     */
    fun sliceRandom(
        buffer: SliceAudioBuffer,
        sliceCount: Int = 16,
        existingSlices: List<SliceData> = emptyList()
    ): List<SliceData> {
        val n = buffer.frameCount
        if (n < 1024) return sliceByGrid(n, 4, existingSlices)
        val sr = buffer.sampleRate.coerceAtLeast(8000)
        val win = (sr * 0.025f).toInt().coerceAtLeast(128) // 25 ms blocks
        val numBlocks = (n / win).coerceAtLeast(1)
        val blockRms = FloatArray(numBlocks)
        var peakRms = 0f
        for (b in 0 until numBlocks) {
            val s0 = b * win
            val s1 = minOf(s0 + win, n)
            var sumSq = 0f
            for (i in s0 until s1) {
                val m = (buffer.left[i] + buffer.right[i]) * 0.5f
                sumSq += m * m
            }
            val rms = sqrt(sumSq / (s1 - s0).coerceAtLeast(1))
            blockRms[b] = rms
            if (rms > peakRms) peakRms = rms
        }

        val silenceThresh = (peakRms * 0.12f).coerceAtLeast(0.008f)
        val audibleStarts = ArrayList<Int>(numBlocks)
        for (b in 0 until numBlocks) {
            if (blockRms[b] >= silenceThresh) {
                audibleStarts.add(b * win)
            }
        }
        if (audibleStarts.isEmpty()) return sliceByGrid(n, 8, existingSlices)

        val rng = Random(System.nanoTime())
        val minSpacing = (sr * 0.065f).toInt()
        val chosen = ArrayList<Int>(sliceCount)
        val shuffled = audibleStarts.shuffled(rng)
        for (pos in shuffled) {
            if (chosen.size >= sliceCount) break
            if (chosen.all { abs(it - pos) >= minSpacing }) {
                chosen.add(pos)
            }
        }
        if (chosen.isEmpty()) return sliceByGrid(n, 8, existingSlices)
        chosen.sort()
        return buildSlicesFromStarts(chosen, n, existingSlices)
    }

    /**
     * Mode 3: Lazy Chop live marker drop — inserts/appends a new slice at [playheadSample]
     * and automatically pulls the previous slice's endSample right up to it!
     */
    fun dropLazyChopMarker(
        currentSlices: List<SliceData>,
        playheadSample: Int,
        totalSamples: Int
    ): Pair<List<SliceData>, Int> {
        val n = totalSamples.coerceAtLeast(64)
        val pos = playheadSample.coerceIn(0, n - 64)
        val active = currentSlices.filter { it.isActive }.sortedBy { it.startSample }.toMutableList()
        if (active.size >= AuraSliceParams.SLICE_COUNT) {
            return currentSlices to (active.lastIndex)
        }
        // Avoid dropping duplicate marker closer than 40ms
        val minGap = (SAMPLE_RATE_FALLBACK * 0.040f).toInt()
        if (active.any { abs(it.startSample - pos) < minGap }) {
            return currentSlices to (active.lastIndex.coerceAtLeast(0))
        }

        val starts = (active.map { it.startSample } + pos).sorted()
        val rebuilt = buildSlicesFromStarts(starts, n, currentSlices)
        val insertedIdx = starts.indexOf(pos).coerceIn(0, AuraSliceParams.SLICE_COUNT - 1)
        return rebuilt to insertedIdx
    }

    private const val SAMPLE_RATE_FALLBACK = 44100

    private fun buildSlicesFromStarts(
        sortedStarts: List<Int>,
        totalSamples: Int,
        existingSlices: List<SliceData>
    ): List<SliceData> {
        val n = totalSamples.coerceAtLeast(64)
        val count = sortedStarts.size.coerceAtMost(AuraSliceParams.SLICE_COUNT)
        return List(AuraSliceParams.SLICE_COUNT) { idx ->
            val prev = existingSlices.getOrNull(idx)
            if (idx < count) {
                val st = sortedStarts[idx].coerceIn(0, n - 32)
                val en = if (idx + 1 < count) {
                    sortedStarts[idx + 1].coerceIn(st + 32, n)
                } else {
                    n
                }
                SliceData(
                    index = idx,
                    isActive = true,
                    startSample = st,
                    endSample = en,
                    colorIndex = prev?.colorIndex ?: idx,
                    pitchSemitones = prev?.pitchSemitones ?: 0f,
                    reverse = prev?.reverse ?: false,
                    gain = prev?.gain ?: 1f,
                    pan = prev?.pan ?: 0f,
                    djFilter = prev?.djFilter ?: 0f,
                    attackMs = prev?.attackMs ?: 3f,
                    releaseMs = prev?.releaseMs ?: 15f
                )
            } else {
                SliceData(
                    index = idx,
                    isActive = false,
                    startSample = 0,
                    endSample = 0,
                    colorIndex = prev?.colorIndex ?: idx
                )
            }
        }
    }
}
