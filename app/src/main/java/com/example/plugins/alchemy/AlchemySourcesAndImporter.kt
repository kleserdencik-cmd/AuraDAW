package com.example.plugins.alchemy

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import com.example.plugins.effects.vocal.VocalScaleSnapper
import com.example.plugins.effects.vocal.YinPitchDetector
import com.example.plugins.sampler.WavSampleDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Decoded, 44.1 kHz peak-normalized mono audio buffer ready for RT-safe granular synthesis.
 * Always capped at `MAX_WINDOW_SAMPLES` (20 sec = 882,000 samples ≈ 3.5 MB) to protect RAM.
 */
data class AlchemyAudioBuffer(
    val samples: FloatArray,
    val sampleRate: Int = 44100,
    val displayName: String,
    val cacheWavPath: String? = null,
    val rawSourcePath: String? = null,
    val totalSourceDurationSec: Float = samples.size / 44100f,
    val windowStartSec: Float = 0f,
    val detectedRootMidi: Int = 60,
    val waveformPeaks: FloatArray = computeWaveformPeaks(samples, 160)
) {
    val durationSec: Float get() = samples.size.toFloat() / sampleRate.coerceAtLeast(1)
    val hasLongSource: Boolean get() = rawSourcePath != null && totalSourceDurationSec > AlchemyAudioImporter.MAX_WINDOW_SECONDS + 0.5f

    companion object {
        fun computeWaveformPeaks(samples: FloatArray, bins: Int = 160): FloatArray {
            val out = FloatArray(bins)
            if (samples.isEmpty()) return out
            val step = samples.size.toFloat() / bins.toFloat()
            for (b in 0 until bins) {
                val s0 = (b * step).toInt().coerceIn(0, samples.lastIndex)
                val s1 = ((b + 1) * step).toInt().coerceIn(s0 + 1, samples.size)
                var peak = 0f
                val stride = ((s1 - s0) / 64).coerceAtLeast(1)
                var i = s0
                while (i < s1) {
                    val a = abs(samples[i])
                    if (a > peak) peak = a
                    i += stride
                }
                out[b] = peak.coerceIn(0f, 1f)
            }
            return out
        }
    }
}

/**
 * 12 built-in procedurally synthesized sound sources (0 MB in APK!).
 * Each source (~2.5 seconds @ 44.1 kHz) is generated lazily on first request and cached in RAM.
 */
object AlchemyBuiltInSources {
    private const val SR = 44100
    private const val LEN = 110250 // 2.5 seconds
    private val cache = ConcurrentHashMap<AlchemySourceId, AlchemyAudioBuffer>()

    fun get(source: AlchemySourceId): AlchemyAudioBuffer {
        cache[source]?.let { return it }
        val built = synthesize(source)
        cache[source] = built
        return built
    }

    private fun synthesize(source: AlchemySourceId): AlchemyAudioBuffer {
        val buf = FloatArray(LEN)
        val invSr = 1f / SR
        var rng = (source.index * 7919 + 1337) xor 0x5A3C91

        fun nextWhite(): Float {
            rng = rng * 1664525 + 1013904223
            return ((rng ushr 8) * (1f / 8388608f)) - 1f
        }

        val twoPi = (2.0 * PI).toFloat()
        val f0 = VocalScaleSnapper.midiFloatToHz(source.defaultRootMidi.toFloat()) // C4=261.63 or C3=130.81

        when (source) {
            AlchemySourceId.ANGELIC_CHOIR -> {
                // Lush formant-shaped choir chord (Root + 5th + Octave) with gentle vibrato
                val freqs = floatArrayOf(f0, f0 * 1.498f, f0 * 2.0f, f0 * 0.5f)
                val amps = floatArrayOf(0.45f, 0.32f, 0.28f, 0.25f)
                val phases = FloatArray(freqs.size)
                var lp = 0f
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val env = smoothLoopEnv(t, 2.5f)
                    val vib = 1f + 0.0045f * sin(twoPi * 5.2f * t)
                    var sum = 0f
                    for (k in freqs.indices) {
                        phases[k] += freqs[k] * vib * invSr
                        val p = phases[k] * twoPi
                        // Warm vowel "Ah/Ooh" harmonic recipe
                        sum += amps[k] * (
                            sin(p) +
                                0.55f * sin(2f * p) +
                                0.38f * sin(3f * p) +
                                0.22f * sin(4f * p) +
                                0.14f * sin(5f * p)
                            )
                    }
                    // Airy breath layer
                    lp += 0.08f * (nextWhite() * 0.14f - lp)
                    buf[i] = (sum + lp) * env
                }
            }

            AlchemySourceId.NOIR_RAIN_PIANO -> {
                // Soft warm rain texture + distant melancholic Cm9 piano strikes
                var pink0 = 0f; var pink1 = 0f; var pink2 = 0f
                val chord = floatArrayOf(f0, f0 * 1.1892f, f0 * 1.4983f, f0 * 1.7818f, f0 * 2.2449f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val w = nextWhite()
                    pink0 = 0.992f * pink0 + w * 0.045f
                    pink1 = 0.96f * pink1 + w * 0.07f
                    pink2 = 0.85f * pink2 + w * 0.05f
                    val rain = (pink0 + pink1 + pink2) * 0.28f
                    var piano = 0f
                    for (k in chord.indices) {
                        val onset = k * 0.18f
                        if (t >= onset) {
                            val dt = t - onset
                            val dec = exp(-dt * (1.25f + k * 0.22f))
                            val f = chord[k]
                            piano += (sin(twoPi * f * dt) + 0.35f * sin(twoPi * 2f * f * dt) * exp(-dt * 2.4f) +
                                0.12f * sin(twoPi * 3f * f * dt) * exp(-dt * 4f)) * dec * 0.30f
                        }
                    }
                    buf[i] = (rain + piano) * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.BOWED_GLASS_CELLO -> {
                // Rich bowed string timbre with evolving upper harmonics
                var ph1 = 0f; var ph2 = 0f
                var lp = 0f
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val vib = 1f + 0.0055f * sin(twoPi * 4.8f * t) * (t / 2.5f).coerceIn(0.2f, 1f)
                    ph1 = (ph1 + f0 * vib * invSr) % 1f
                    ph2 = (ph2 + f0 * 1.003f * vib * invSr) % 1f
                    val saw1 = 2f * ph1 - 1f
                    val saw2 = 2f * ph2 - 1f
                    val raw = (saw1 + saw2) * 0.45f + 0.22f * sin(twoPi * f0 * 2.998f * t)
                    val cut = 0.06f + 0.10f * (0.5f + 0.5f * sin(twoPi * 0.45f * t))
                    lp += cut * (raw - lp)
                    buf[i] = lp * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.CRYSTAL_SINGING_BOWL -> {
                // Authentic beating Tibetan quartz bowl partials
                val ratios = floatArrayOf(1.0f, 1.0028f, 2.756f, 2.762f, 5.404f, 8.93f)
                val amps = floatArrayOf(0.55f, 0.50f, 0.28f, 0.22f, 0.14f, 0.07f)
                val decs = floatArrayOf(0.32f, 0.34f, 0.65f, 0.68f, 1.1f, 1.8f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    var sum = 0f
                    for (k in ratios.indices) {
                        val swell = (1f - exp(-t * 9f)) * exp(-t * decs[k])
                        sum += amps[k] * sin(twoPi * f0 * ratios[k] * t) * swell
                    }
                    buf[i] = sum * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.MIDNIGHT_RHODES_WASH -> {
                // Warm bell-tine Rhodes electric piano chord wash
                val notes = floatArrayOf(f0, f0 * 1.2599f, f0 * 1.4983f, f0 * 1.8877f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val trem = 0.84f + 0.16f * sin(twoPi * 3.8f * t)
                    var sum = 0f
                    for (k in notes.indices) {
                        val f = notes[k]
                        val tine = sin(twoPi * f * 14f * t) * exp(-t * 8.5f) * 0.45f
                        val body = sin(twoPi * f * t + tine) * exp(-t * 0.85f)
                        sum += body * 0.32f
                    }
                    buf[i] = sum * trem * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.DARK_BRASS_SWELL -> {
                // Cinematic Blade Runner / Dune thick detuned brass fifths
                val freqs = floatArrayOf(f0, f0 * 1.0045f, f0 * 0.9958f, f0 * 1.4983f, f0 * 1.503f)
                val ph = FloatArray(freqs.size)
                var lp1 = 0f; var lp2 = 0f
                for (i in 0 until LEN) {
                    val t = i * invSr
                    var raw = 0f
                    for (k in freqs.indices) {
                        ph[k] = (ph[k] + freqs[k] * invSr) % 1f
                        raw += (2f * ph[k] - 1f) * 0.22f
                    }
                    val swell = 0.04f + 0.14f * sin((t / 2.5f) * PI.toFloat()).coerceAtLeast(0f)
                    lp1 += swell * (raw - lp1)
                    lp2 += swell * (lp1 - lp2)
                    buf[i] = lp2 * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.KALIMBA_WOOD -> {
                // Organic kalimba plucks across 3 gentle strokes
                val strikes = floatArrayOf(0.02f, 0.72f, 1.42f)
                val mults = floatArrayOf(1.0f, 1.4983f, 2.0f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    var sum = 0f
                    for (sIdx in strikes.indices) {
                        val dt = t - strikes[sIdx]
                        if (dt >= 0f) {
                            val f = f0 * mults[sIdx]
                            val body = sin(twoPi * f * dt) * exp(-dt * 2.8f)
                            val wood = sin(twoPi * f * 2.94f * dt) * exp(-dt * 12f) * 0.42f
                            val click = sin(twoPi * f * 6.2f * dt) * exp(-dt * 38f) * 0.25f
                            sum += (body + wood + click) * 0.45f
                        }
                    }
                    buf[i] = sum * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.METALLIC_CATHEDRAL -> {
                // Shimmering FM bell overtones with long ethereal shimmer
                val ratios = floatArrayOf(1.0f, 2.0f, 2.756f, 4.07f, 5.404f, 6.76f)
                val amps = floatArrayOf(0.42f, 0.34f, 0.26f, 0.20f, 0.14f, 0.10f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val mod = sin(twoPi * f0 * 3.5f * t) * exp(-t * 1.8f) * 1.1f
                    var sum = 0f
                    for (k in ratios.indices) {
                        sum += amps[k] * sin(twoPi * f0 * ratios[k] * t + mod * (k * 0.15f)) * exp(-t * (0.45f + k * 0.22f))
                    }
                    buf[i] = sum * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.VOCAL_BREATH -> {
                // Airy whispered formant cloud + subtle vocal hum
                var bp1 = 0f; var lp1 = 0f
                var bp2 = 0f; var lp2 = 0f
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val n = nextWhite()
                    val f1 = (720f + 160f * sin(twoPi * 0.6f * t)) * twoPi * invSr
                    val f2 = (1480f + 280f * cos(twoPi * 0.45f * t)) * twoPi * invSr
                    val hp1 = n - lp1 - 0.18f * bp1
                    bp1 += f1 * hp1
                    lp1 += f1 * bp1
                    val hp2 = n - lp2 - 0.16f * bp2
                    bp2 += f2 * hp2
                    lp2 += f2 * bp2
                    val hum = (sin(twoPi * f0 * t) + 0.32f * sin(twoPi * 2f * f0 * t)) * 0.28f
                    buf[i] = ((bp1 * 0.55f + bp2 * 0.38f) + hum) * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.ANALOG_TAPE_DRONE -> {
                // Warm drifting tape drone with subtle wow & flutter
                var ph1 = 0f; var ph2 = 0f; var ph3 = 0f
                var lp = 0f
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val wow = 1f + 0.004f * sin(twoPi * 0.65f * t) + 0.0015f * sin(twoPi * 5.7f * t)
                    ph1 = (ph1 + f0 * wow * invSr) % 1f
                    ph2 = (ph2 + f0 * 1.4983f * wow * invSr) % 1f
                    ph3 = (ph3 + f0 * 2.004f * wow * invSr) % 1f
                    val tri1 = 1f - 4f * abs(ph1 - 0.5f)
                    val saw2 = 2f * ph2 - 1f
                    val tri3 = 1f - 4f * abs(ph3 - 0.5f)
                    val raw = tri1 * 0.50f + saw2 * 0.25f + tri3 * 0.25f + nextWhite() * 0.015f
                    lp += 0.11f * (raw - lp)
                    buf[i] = lp * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.HARP_SHIMMER -> {
                // Cascading shimmering harp arpeggio (C4 - G4 - D5 - E5 - B5)
                val ratios = floatArrayOf(1.0f, 1.4983f, 2.0f, 2.2449f, 2.5198f, 3.0f)
                for (i in 0 until LEN) {
                    val t = i * invSr
                    var sum = 0f
                    for (k in ratios.indices) {
                        val onset = k * 0.26f
                        val dt = t - onset
                        if (dt >= 0f) {
                            val f = f0 * ratios[k]
                            val env = (1f - exp(-dt * 120f)) * exp(-dt * (1.4f + k * 0.15f))
                            sum += (sin(twoPi * f * dt) + 0.45f * sin(twoPi * 2f * f * dt) * exp(-dt * 2.5f) +
                                0.18f * sin(twoPi * 3f * f * dt) * exp(-dt * 4.5f)) * env * 0.28f
                        }
                    }
                    buf[i] = sum * smoothLoopEnv(t, 2.5f)
                }
            }

            AlchemySourceId.CYBER_GLITCH_SPARKS -> {
                // Digital crystalline FM sparks & harmonic chirps
                for (i in 0 until LEN) {
                    val t = i * invSr
                    val seg = ((t * 6f).toInt()) % 6
                    val localT = (t * 6f) - (t * 6f).toInt()
                    val ratio = when (seg) {
                        0 -> 1.0f
                        1 -> 1.5f
                        2 -> 2.0f
                        3 -> 3.0f
                        4 -> 1.25f
                        else -> 4.0f
                    }
                    val f = f0 * ratio
                    val mod = sin(twoPi * f * 2.41f * t) * (2.6f * exp(-localT * 6f))
                    val carrier = sin(twoPi * f * t + mod) * exp(-localT * 4.5f)
                    val bed = sin(twoPi * f0 * t) * 0.22f
                    buf[i] = (carrier * 0.55f + bed) * smoothLoopEnv(t, 2.5f)
                }
            }
        }

        normalizeInPlace(buf, 0.92f)
        return AlchemyAudioBuffer(
            samples = buf,
            sampleRate = SR,
            displayName = source.label,
            detectedRootMidi = source.defaultRootMidi
        )
    }

    private fun smoothLoopEnv(t: Float, dur: Float): Float {
        val fadeIn = (t / 0.025f).coerceIn(0f, 1f)
        val fadeOut = ((dur - t) / 0.045f).coerceIn(0f, 1f)
        return fadeIn * fadeOut
    }

    internal fun normalizeInPlace(samples: FloatArray, targetPeak: Float = 0.94f) {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak > 1e-5f) {
            val g = targetPeak / peak
            for (i in samples.indices) {
                samples[i] = (samples[i] * g).coerceIn(-1f, 1f)
            }
        }
    }
}

/**
 * Universal audio importer, 20-second window slicer, mic recorder, and YIN Auto-Note detector
 * for **AuraAlchemy** (`filesDir/aura_libraries/alchemy/`).
 *
 * All decoding & disk I/O runs strictly on `Dispatchers.IO`.
 */
object AlchemyAudioImporter {
    const val TARGET_SAMPLE_RATE = 44100
    const val MAX_WINDOW_SECONDS = 20f
    const val MAX_WINDOW_SAMPLES = 44100 * 20 // 882,000 samples ≈ 3.5 MB RAM cap
    private const val ROOT_DIR = "aura_libraries"
    private const val ALCHEMY_DIR = "alchemy"
    private const val RAW_SUBDIR = "raw"

    private val bufferCache = ConcurrentHashMap<String, AlchemyAudioBuffer>()

    fun alchemyDir(context: Context): File =
        File(File(context.filesDir, ROOT_DIR), ALCHEMY_DIR).apply { mkdirs() }

    private fun rawDir(context: Context): File =
        File(alchemyDir(context), RAW_SUBDIR).apply { mkdirs() }

    fun getCachedOrLoadSync(wavPath: String?, maxWindowSec: Float = 60f): AlchemyAudioBuffer? {
        if (wavPath.isNullOrBlank()) return null
        bufferCache[wavPath]?.let { return it }
        val file = File(wavPath)
        if (!file.exists() || !file.isFile) return null
        val decoded = decodeWavToMono44k(file, 0f, maxWindowSec) ?: return null
        val meta = readSidecarMeta(file)
        val finalBuf = AlchemyAudioBuffer(
            samples = decoded.first,
            sampleRate = TARGET_SAMPLE_RATE,
            displayName = meta?.displayName ?: file.nameWithoutExtension,
            cacheWavPath = file.absolutePath,
            rawSourcePath = meta?.rawSourcePath?.takeIf { File(it).exists() },
            totalSourceDurationSec = meta?.totalDurationSec ?: (decoded.first.size / TARGET_SAMPLE_RATE.toFloat()),
            windowStartSec = meta?.windowStartSec ?: 0f,
            detectedRootMidi = meta?.rootMidi ?: 60
        )
        if (bufferCache.size > 8) bufferCache.clear()
        bufferCache[wavPath] = finalBuf
        return finalBuf
    }

    /**
     * Imports any `.wav`, `.mp3`, `.m4a`, `.ogg`, or `.flac` URI via SAF `OpenDocument` on `Dispatchers.IO`.
     * Caps active granular RAM buffer to 20 seconds and saves a lightweight cached WAV in `filesDir/aura_libraries/alchemy/`.
     */
    suspend fun importAudioUri(
        context: Context,
        uri: Uri,
        windowStartSec: Float = 0f,
        maxWindowSec: Float = MAX_WINDOW_SECONDS
    ): Result<AlchemyAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(context, uri) ?: "alchemy_sample.wav"
            val ext = displayName.substringAfterLast('.', "wav").lowercase()
            val cleanBase = displayName
                .substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9А-Яа-я._\\- ]"), "_")
                .trim()
                .ifBlank { "AlchemySample" }
            val stamp = System.currentTimeMillis() % 100000L
            val rawFile = File(rawDir(context), "${cleanBase}_$stamp.$ext")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(rawFile).use { output -> input.copyTo(output) }
            } ?: error("Не удалось прочитать аудиофайл")

            val result = extractWindowAndCache(
                context = context,
                rawFile = rawFile,
                displayName = cleanBase,
                windowStartSec = windowStartSec,
                cacheWavFile = File(alchemyDir(context), "${cleanBase}_$stamp.wav"),
                maxWindowSec = maxWindowSec
            )
            // If short file (<= 20s), remove duplicate raw copy to save disk space
            if (!result.hasLongSource && rawFile.exists()) {
                rawFile.delete()
            }
            result
        }
    }

    /**
     * Re-slices an already-imported long MP3/WAV file starting at [newStartSec] (20s window).
     */
    suspend fun resliceWindow(
        context: Context,
        current: AlchemyAudioBuffer,
        newStartSec: Float
    ): Result<AlchemyAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val rawPath = current.rawSourcePath ?: error("Исходный длинный файл недоступен")
            val cachePath = current.cacheWavPath ?: error("Кэш-файл недоступен")
            val rawFile = File(rawPath)
            if (!rawFile.exists()) error("Исходный файл не найден")
            extractWindowAndCache(
                context = context,
                rawFile = rawFile,
                displayName = current.displayName,
                windowStartSec = newStartSec.coerceAtLeast(0f),
                cacheWavFile = File(cachePath)
            )
        }
    }

    private fun extractWindowAndCache(
        context: Context,
        rawFile: File,
        displayName: String,
        windowStartSec: Float,
        cacheWavFile: File,
        maxWindowSec: Float = MAX_WINDOW_SECONDS
    ): AlchemyAudioBuffer {
        val isWav = rawFile.extension.equals("wav", ignoreCase = true)
        val decoded = if (isWav) {
            decodeWavToMono44k(rawFile, windowStartSec, maxWindowSec)
                ?: decodeWithMediaCodecToMono44k(rawFile, windowStartSec, maxWindowSec)
        } else {
            decodeWithMediaCodecToMono44k(rawFile, windowStartSec, maxWindowSec)
                ?: decodeWavToMono44k(rawFile, windowStartSec, maxWindowSec)
        } ?: error("Не удалось декодировать аудиофайл (${rawFile.extension})")

        val mono44k = decoded.first
        val totalDurationSec = decoded.second
        if (mono44k.size < 256) error("Аудиофайл слишком короткий или пустой")

        AlchemyBuiltInSources.normalizeInPlace(mono44k, 0.94f)
        val rootMidi = detectRootNoteMidi(mono44k)
        writeMonoWav16(cacheWavFile, mono44k, TARGET_SAMPLE_RATE)

        val isLong = totalDurationSec > maxWindowSec + 0.5f
        val safeStart = windowStartSec.coerceIn(0f, (totalDurationSec - 1f).coerceAtLeast(0f))
        writeSidecarMeta(
            wavFile = cacheWavFile,
            meta = SidecarMeta(
                displayName = displayName,
                rawSourcePath = if (isLong) rawFile.absolutePath else null,
                totalDurationSec = totalDurationSec,
                windowStartSec = safeStart,
                rootMidi = rootMidi
            )
        )

        val buf = AlchemyAudioBuffer(
            samples = mono44k,
            sampleRate = TARGET_SAMPLE_RATE,
            displayName = displayName,
            cacheWavPath = cacheWavFile.absolutePath,
            rawSourcePath = if (isLong) rawFile.absolutePath else null,
            totalSourceDurationSec = totalDurationSec,
            windowStartSec = safeStart,
            detectedRootMidi = rootMidi
        )
        bufferCache[cacheWavFile.absolutePath] = buf
        return buf
    }

    /**
     * Captures live audio from the device microphone (up to [maxDurationSec] = 8s),
     * auto-trims leading/trailing silence, normalizes peaks, detects RootNote via YIN,
     * and persists a lightweight cached WAV in `filesDir/aura_libraries/alchemy/`.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordFromMic(
        context: Context,
        maxDurationSec: Float = 8f,
        shouldStop: () -> Boolean,
        onProgress: (elapsedSec: Float, level: Float) -> Unit
    ): Result<AlchemyAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val sr = TARGET_SAMPLE_RATE
            val minBuf = AudioRecord.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                error("Микрофон недоступен")
            }

            val maxSamples = (sr * maxDurationSec.coerceIn(1f, 60f)).toInt()
            val captured = FloatArray(maxSamples)
            val readChunk = ShortArray(2048)
            var written = 0

            try {
                recorder.startRecording()
                while (coroutineContext.isActive && !shouldStop() && written < maxSamples) {
                    val toRead = minOf(readChunk.size, maxSamples - written)
                    val got = recorder.read(readChunk, 0, toRead)
                    if (got > 0) {
                        var sumSq = 0f
                        for (i in 0 until got) {
                            val v = readChunk[i] / 32768f
                            captured[written + i] = v
                            sumSq += v * v
                        }
                        written += got
                        val rms = sqrt(sumSq / got).coerceIn(0f, 1f)
                        onProgress(written.toFloat() / sr, (rms * 3.5f).coerceIn(0f, 1f))
                    } else if (got < 0) {
                        break
                    }
                }
            } finally {
                try { recorder.stop() } catch (_: Exception) {}
                try { recorder.release() } catch (_: Exception) {}
            }

            if (written < sr / 10) error("Запись слишком короткая")
            val trimmed = trimSilence(captured, written)
            AlchemyBuiltInSources.normalizeInPlace(trimmed, 0.94f)
            val rootMidi = detectRootNoteMidi(trimmed)

            val stamp = System.currentTimeMillis() % 100000L
            val name = "Mic_$stamp"
            val outFile = File(alchemyDir(context), "$name.wav")
            writeMonoWav16(outFile, trimmed, sr)
            writeSidecarMeta(
                outFile,
                SidecarMeta(
                    displayName = "🎙️ $name",
                    rawSourcePath = null,
                    totalDurationSec = trimmed.size / sr.toFloat(),
                    windowStartSec = 0f,
                    rootMidi = rootMidi
                )
            )
            val buf = AlchemyAudioBuffer(
                samples = trimmed,
                sampleRate = sr,
                displayName = "🎙️ $name",
                cacheWavPath = outFile.absolutePath,
                rawSourcePath = null,
                totalSourceDurationSec = trimmed.size / sr.toFloat(),
                windowStartSec = 0f,
                detectedRootMidi = rootMidi
            )
            bufferCache[outFile.absolutePath] = buf
            buf
        }
    }

    /**
     * Runs our pure-Kotlin YIN pitch detector across multiple windows of [samples] and returns
     * the median voiced MIDI note (`36..84`, fallback `60 = C4`) so any sample plays in tune!
     */
    fun detectRootNoteMidi(samples: FloatArray, sampleRate: Int = TARGET_SAMPLE_RATE): Int {
        val detector = YinPitchDetector(
            sampleRate = sampleRate.toFloat(),
            windowSize = 1024,
            minFreqHz = 65f,
            maxFreqHz = 1100f,
            yinThreshold = 0.18f
        )
        val req = detector.requiredSamples
        if (samples.size < req) return 60

        val detectedMidis = ArrayList<Float>(32)
        val numWindows = 24
        val usable = samples.size - req
        val step = (usable / numWindows.coerceAtLeast(1)).coerceAtLeast(512)

        var off = 0
        while (off + req <= samples.size && detectedMidis.size < 40) {
            detector.analyzeBlock(samples, off)
            if (detector.isVoiced && !detector.isConsonant && detector.detectedHz in 65f..1100f) {
                val midi = VocalScaleSnapper.hzToMidiFloat(detector.detectedHz)
                if (midi in 30f..90f) {
                    detectedMidis.add(midi)
                }
            }
            off += step
        }

        if (detectedMidis.isEmpty()) return 60
        detectedMidis.sort()
        val median = detectedMidis[detectedMidis.size / 2]
        return median.roundToInt().coerceIn(36, 84)
    }

    /** Direct WAV decode (16/24/32-bit PCM & 32-bit Float) + linear resampling to 44.1 kHz, capped at 20s window. */
    private fun decodeWavToMono44k(file: File, windowStartSec: Float, maxWindowSec: Float = MAX_WINDOW_SECONDS): Pair<FloatArray, Float>? {
        val sb = WavSampleDecoder.decodeFile(file) ?: return null
        val srcRate = sb.sampleRate.coerceAtLeast(8000)
        val totalFrames = sb.dataL.size
        if (totalFrames <= 0) return null
        val totalDurationSec = totalFrames.toFloat() / srcRate

        val startFrame = (windowStartSec * srcRate).toInt().coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        val maxSrcFrames = (maxWindowSec.coerceIn(1f, 60f) * srcRate).toInt().coerceAtLeast(1)
        val sliceFrames = (totalFrames - startFrame).coerceIn(1, maxSrcFrames)

        val monoSrc = FloatArray(sliceFrames)
        val rArr = sb.dataR
        if (rArr != null && rArr.size >= startFrame + sliceFrames) {
            for (i in 0 until sliceFrames) {
                monoSrc[i] = ((sb.dataL[startFrame + i] + rArr[startFrame + i]) * 0.5f) / 32768f
            }
        } else {
            for (i in 0 until sliceFrames) {
                monoSrc[i] = sb.dataL[startFrame + i] / 32768f
            }
        }

        val maxDstSamples = (maxWindowSec.coerceIn(1f, 60f) * TARGET_SAMPLE_RATE).toInt()
        val resampled = if (srcRate == TARGET_SAMPLE_RATE) {
            monoSrc
        } else {
            resampleLinear(monoSrc, srcRate, TARGET_SAMPLE_RATE, maxDstSamples)
        }
        return resampled to totalDurationSec
    }

    /**
     * Native Android `MediaExtractor` + `MediaCodec` decoder for `.mp3`, `.m4a`, `.ogg`, `.flac`.
     * Strictly releases `MediaCodec` and `MediaExtractor` in `try/finally` blocks!
     */
    private fun decodeWithMediaCodecToMono44k(file: File, windowStartSec: Float, maxWindowSec: Float = MAX_WINDOW_SECONDS): Pair<FloatArray, Float>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = f
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) return null

            extractor.selectTrack(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val totalDurationSec = (durationUs / 1_000_000f).coerceAtLeast(0f)

            if (windowStartSec > 0.05f) {
                extractor.seekTo((windowStartSec * 1_000_000L).toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val maxSrcFrames = (maxWindowSec.coerceIn(1f, 60f) * srcRate.coerceAtLeast(8000)).toInt()
            val outChunks = ArrayList<FloatArray>(64)
            var collectedFrames = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var loopGuard = 0

            while (!outputEos && collectedFrames < maxSrcFrames && loopGuard < 60000) {
                loopGuard++
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(8000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortCount = bufferInfo.size / 2
                            val frameCount = (shortCount / channels).coerceAtMost(maxSrcFrames - collectedFrames)
                            if (frameCount > 0) {
                                val chunk = FloatArray(frameCount)
                                val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val invCh = 1f / (channels * 32768f)
                                for (f in 0 until frameCount) {
                                    var sum = 0f
                                    for (c in 0 until channels) {
                                        sum += sb.get()
                                    }
                                    chunk[f] = sum * invCh
                                }
                                outChunks.add(chunk)
                                collectedFrames += frameCount
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEos = true
                        }
                    }
                }
            }

            if (collectedFrames <= 0) return null
            val merged = FloatArray(collectedFrames)
            var pos = 0
            for (c in outChunks) {
                System.arraycopy(c, 0, merged, pos, c.size)
                pos += c.size
            }
            val maxDstSamples = (maxWindowSec.coerceIn(1f, 60f) * TARGET_SAMPLE_RATE).toInt()
            val resampled = if (srcRate == TARGET_SAMPLE_RATE) {
                merged
            } else {
                resampleLinear(merged, srcRate, TARGET_SAMPLE_RATE, maxDstSamples)
            }
            val finalTotalSec = maxOf(totalDurationSec, resampled.size / TARGET_SAMPLE_RATE.toFloat())
            return resampled to finalTotalSec
        } catch (_: Exception) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun resampleLinear(
        src: FloatArray,
        srcRate: Int,
        dstRate: Int,
        maxDstSamples: Int = MAX_WINDOW_SAMPLES
    ): FloatArray {
        if (src.size < 2 || srcRate == dstRate) return src
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstLen = ((src.size / ratio).toInt()).coerceIn(1, maxDstSamples)
        val out = FloatArray(dstLen)
        for (i in 0 until dstLen) {
            val p = i * ratio
            val i0 = p.toInt().coerceIn(0, src.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(src.lastIndex)
            val frac = (p - i0).toFloat()
            out[i] = src[i0] + (src[i1] - src[i0]) * frac
        }
        return out
    }

    private fun trimSilence(samples: FloatArray, count: Int): FloatArray {
        val len = count.coerceIn(0, samples.size)
        var peak = 0f
        for (i in 0 until len) {
            val a = abs(samples[i])
            if (a > peak) peak = a
        }
        val thresh = (peak * 0.035f).coerceAtLeast(0.006f)
        var start = 0
        while (start < len - 1 && abs(samples[start]) < thresh) start++
        var end = len - 1
        while (end > start && abs(samples[end]) < thresh) end--
        start = (start - 440).coerceAtLeast(0)
        end = (end + 1200).coerceAtMost(len - 1)
        val outLen = (end - start + 1).coerceAtLeast(minOf(len, 1024))
        val out = FloatArray(outLen)
        System.arraycopy(samples, start, out, 0, outLen)
        // 8 ms click-free edge fades
        val fade = minOf(350, outLen / 4)
        for (i in 0 until fade) {
            val g = i.toFloat() / fade
            out[i] *= g
            out[outLen - 1 - i] *= g
        }
        return out
    }

    private fun writeMonoWav16(file: File, samples: FloatArray, sampleRate: Int) {
        val dataBytes = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()

        BufferedOutputStream(FileOutputStream(file), 16384).use { out ->
            out.write(header)
            val chunk = ByteArray(4096)
            var idx = 0
            while (idx < samples.size) {
                var bytePos = 0
                while (idx < samples.size && bytePos < chunk.size) {
                    val s = (samples[idx].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
                    chunk[bytePos++] = (s and 0xFF).toByte()
                    chunk[bytePos++] = ((s ushr 8) and 0xFF).toByte()
                    idx++
                }
                out.write(chunk, 0, bytePos)
            }
        }
    }

    private data class SidecarMeta(
        val displayName: String,
        val rawSourcePath: String?,
        val totalDurationSec: Float,
        val windowStartSec: Float,
        val rootMidi: Int
    )

    private fun sidecarFile(wavFile: File): File = File(wavFile.parentFile, "${wavFile.name}.meta")

    private fun writeSidecarMeta(wavFile: File, meta: SidecarMeta) {
        try {
            sidecarFile(wavFile).writeText(
                buildString {
                    appendLine("name=${meta.displayName}")
                    appendLine("raw=${meta.rawSourcePath ?: ""}")
                    appendLine("total=${meta.totalDurationSec}")
                    appendLine("start=${meta.windowStartSec}")
                    appendLine("root=${meta.rootMidi}")
                }
            )
        } catch (_: Exception) {
        }
    }

    private fun readSidecarMeta(wavFile: File): SidecarMeta? {
        val f = sidecarFile(wavFile)
        if (!f.exists()) return null
        return try {
            val map = HashMap<String, String>()
            f.readLines().forEach { line ->
                val eq = line.indexOf('=')
                if (eq > 0) map[line.substring(0, eq)] = line.substring(eq + 1)
            }
            SidecarMeta(
                displayName = map["name"].orEmpty().ifBlank { wavFile.nameWithoutExtension },
                rawSourcePath = map["raw"]?.takeIf { it.isNotBlank() },
                totalDurationSec = map["total"]?.toFloatOrNull() ?: 0f,
                windowStartSec = map["start"]?.toFloatOrNull() ?: 0f,
                rootMidi = map["root"]?.toIntOrNull()?.coerceIn(24, 96) ?: 60
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/')
        }
    }
}
