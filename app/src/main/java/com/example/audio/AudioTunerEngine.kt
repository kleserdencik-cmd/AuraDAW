package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class TunerReading(
    val isListening: Boolean = false,
    val hasSignal: Boolean = false,
    val frequencyHz: Float = 0f,
    val noteName: String = "—",
    val octave: Int = 4,
    val centsOffset: Float = 0f, // -50 .. +50
    val isInTune: Boolean = false,
    val referenceA4Hz: Float = 440f,
    val isPlayingReferenceTone: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Real-time Chromatic Audio Tuner modeled after Logic Pro for iPad's built-in Tuner.
 * Uses Android AudioRecord PCM capture + normalized autocorrelation pitch detection (60 Hz .. 1200 Hz)
 * plus a built-in reference tone oscillator (default A4 = 440 Hz).
 */
class AudioTunerEngine {
    companion object {
        private const val TUNER_SAMPLE_RATE = 44100
        private const val ANALYSIS_WINDOW = 2048
        private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    }

    private val running = AtomicBoolean(false)
    private val refToneRunning = AtomicBoolean(false)
    private var captureThread: Thread? = null
    private var refToneThread: Thread? = null

    private val _reading = MutableStateFlow(TunerReading())
    val reading: StateFlow<TunerReading> = _reading.asStateFlow()

    @Volatile
    private var referenceA4: Float = 440f

    fun setReferenceA4(hz: Float) {
        referenceA4 = hz.coerceIn(430f, 450f)
        _reading.value = _reading.value.copy(referenceA4Hz = referenceA4)
    }

    @SuppressLint("MissingPermission")
    fun startListening() {
        if (!running.compareAndSet(false, true)) return
        _reading.value = _reading.value.copy(isListening = true, errorMessage = null)
        captureThread = Thread({
            val minBuf = AudioRecord.getMinBufferSize(
                TUNER_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(ANALYSIS_WINDOW * 2)

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    TUNER_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } catch (sec: SecurityException) {
                _reading.value = _reading.value.copy(
                    isListening = false,
                    errorMessage = "Нет разрешения на микрофон"
                )
                running.set(false)
                return@Thread
            } catch (_: Exception) {
                _reading.value = _reading.value.copy(
                    isListening = false,
                    errorMessage = "Микрофон недоступен на этом устройстве"
                )
                running.set(false)
                return@Thread
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _reading.value = _reading.value.copy(
                    isListening = false,
                    errorMessage = "Не удалось инициализировать аудиовход"
                )
                running.set(false)
                return@Thread
            }

            val pcm = ShortArray(ANALYSIS_WINDOW)
            val floats = FloatArray(ANALYSIS_WINDOW)
            var smoothedCents = 0f

            try {
                recorder.startRecording()
                while (running.get()) {
                    val read = recorder.read(pcm, 0, ANALYSIS_WINDOW)
                    if (read < ANALYSIS_WINDOW / 2) continue

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = pcm[i] / 32768f
                        floats[i] = s
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    if (rms < 0.012f) {
                        _reading.value = _reading.value.copy(hasSignal = false, isInTune = false)
                        continue
                    }

                    val freq = detectPitchAutocorrelation(floats, read)
                    if (freq in 55f..1400f) {
                        val midiExact = 69.0 + 12.0 * (ln(freq.toDouble() / referenceA4) / ln(2.0))
                        val nearestMidi = midiExact.roundToInt()
                        val targetFreq = referenceA4 * 2.0.pow((nearestMidi - 69) / 12.0)
                        val cents = (1200.0 * (ln(freq.toDouble() / targetFreq) / ln(2.0))).toFloat().coerceIn(-50f, 50f)
                        smoothedCents = smoothedCents * 0.55f + cents * 0.45f
                        val noteIdx = ((nearestMidi % 12) + 12) % 12
                        val octave = (nearestMidi / 12) - 1
                        _reading.value = _reading.value.copy(
                            isListening = true,
                            hasSignal = true,
                            frequencyHz = freq,
                            noteName = NOTE_NAMES[noteIdx],
                            octave = octave,
                            centsOffset = smoothedCents,
                            isInTune = abs(smoothedCents) <= 5f
                        )
                    }
                }
            } catch (_: Exception) {
                // Stop gracefully
            } finally {
                try {
                    recorder.stop()
                    recorder.release()
                } catch (_: Exception) {
                }
                _reading.value = _reading.value.copy(isListening = false, hasSignal = false)
            }
        }, "AuraDAW-Tuner").apply { start() }
    }

    fun toggleReferenceTone() {
        if (refToneRunning.get()) {
            stopReferenceTone()
        } else {
            startReferenceTone()
        }
    }

    private fun startReferenceTone() {
        if (!refToneRunning.compareAndSet(false, true)) return
        _reading.value = _reading.value.copy(isPlayingReferenceTone = true)
        refToneThread = Thread({
            val bufFrames = 512
            val pcm = ShortArray(bufFrames)
            val track = try {
                val minBuf = AudioTrack.getMinBufferSize(
                    TUNER_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(bufFrames * 2)
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(TUNER_SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Exception) {
                null
            }
            var phase = 0.0
            try {
                track?.play()
                while (refToneRunning.get()) {
                    val inc = referenceA4.toDouble() / TUNER_SAMPLE_RATE
                    for (i in 0 until bufFrames) {
                        pcm[i] = (sin(phase * 2.0 * PI) * 0.28 * 32767.0).toInt().toShort()
                        phase += inc
                        if (phase >= 1.0) phase -= 1.0
                    }
                    track?.write(pcm, 0, bufFrames, AudioTrack.WRITE_BLOCKING) ?: Thread.sleep(12)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                }
                _reading.value = _reading.value.copy(isPlayingReferenceTone = false)
            }
        }, "AuraDAW-RefTone").apply { start() }
    }

    fun stopReferenceTone() {
        refToneRunning.set(false)
        refToneThread?.join(250)
        refToneThread = null
        _reading.value = _reading.value.copy(isPlayingReferenceTone = false)
    }

    fun stop() {
        running.set(false)
        captureThread?.join(300)
        captureThread = null
        stopReferenceTone()
    }

    private fun detectPitchAutocorrelation(buffer: FloatArray, size: Int): Float {
        val minLag = TUNER_SAMPLE_RATE / 1200 // ~36
        val maxLag = (TUNER_SAMPLE_RATE / 60).coerceAtMost(size / 2) // ~735
        var bestLag = -1
        var bestCorr = 0f

        for (lag in minLag..maxLag) {
            var corr = 0f
            var normA = 0f
            var normB = 0f
            val limit = size - lag
            var i = 0
            while (i < limit) {
                val a = buffer[i]
                val b = buffer[i + lag]
                corr += a * b
                normA += a * a
                normB += b * b
                i += 2 // stride 2 keeps RT CPU minimal
            }
            val denom = sqrt((normA * normB).toDouble()).toFloat()
            val normalized = if (denom > 1e-6f) corr / denom else 0f
            if (normalized > bestCorr) {
                bestCorr = normalized
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr > 0.62f) {
            TUNER_SAMPLE_RATE.toFloat() / bestLag
        } else 0f
    }
}
