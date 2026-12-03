package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

/**
 * Real-time microphone / line-in PCM16 Audio Recorder + 60-second Audio Flashback Capture
 * rolling buffer (Logic Pro Guide pp. 104-108, 123-124).
 */
class AudioRecorderEngine {

    private val isRecordingAudio = AtomicBoolean(false)
    private val isFlashbackListening = AtomicBoolean(false)

    private var recordThread: Thread? = null
    private var flashbackThread: Thread? = null

    private val recordedChunks = ArrayList<ShortArray>()
    private val recordLock = Any()

    // 60-second circular ring buffer for Audio Flashback Capture (44100 Hz mono PCM16)
    private val ringCapacity = SAMPLE_RATE * 60
    private val flashbackRing = ShortArray(ringCapacity)
    private var flashbackWritePos = 0
    private var flashbackSamplesCaptured = 0
    private var flashbackStartBeat = 0.0
    private val flashbackLock = Any()

    private val _inputPeak = MutableStateFlow(0f)
    val inputPeak: StateFlow<Float> = _inputPeak.asStateFlow()

    private val _hasAudioFlashback = MutableStateFlow(false)
    val hasAudioFlashback: StateFlow<Boolean> = _hasAudioFlashback.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (!isRecordingAudio.compareAndSet(false, true)) return true
        synchronized(recordLock) { recordedChunks.clear() }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (_: Exception) {
            isRecordingAudio.set(false)
            return false
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            isRecordingAudio.set(false)
            return false
        }

        recordThread = Thread({
            val buf = ShortArray(1024)
            try {
                recorder.startRecording()
                while (isRecordingAudio.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        var peak = 0f
                        val chunk = ShortArray(read)
                        for (i in 0 until read) {
                            chunk[i] = buf[i]
                            val a = abs(buf[i] / 32768f)
                            if (a > peak) peak = a
                        }
                        _inputPeak.value = peak
                        synchronized(recordLock) { recordedChunks.add(chunk) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder.stop()
                    recorder.release()
                } catch (_: Exception) {
                }
                _inputPeak.value = 0f
            }
        }, "AuraDAW-AudioRec").apply { start() }
        return true
    }

    fun stopRecordingAndDrainPcm(): ShortArray {
        isRecordingAudio.set(false)
        recordThread?.join(400)
        recordThread = null
        synchronized(recordLock) {
            val total = recordedChunks.sumOf { it.size }
            val result = ShortArray(total)
            var pos = 0
            for (c in recordedChunks) {
                System.arraycopy(c, 0, result, pos, c.size)
                pos += c.size
            }
            recordedChunks.clear()
            return result
        }
    }

    /**
     * Start rolling Audio Flashback Capture while playback is active on an Audio track (Guide p. 123).
     */
    @SuppressLint("MissingPermission")
    fun startFlashbackMonitor(playStartBeat: Double) {
        if (isRecordingAudio.get()) return
        if (!isFlashbackListening.compareAndSet(false, true)) return
        synchronized(flashbackLock) {
            flashbackWritePos = 0
            flashbackSamplesCaptured = 0
            flashbackStartBeat = playStartBeat
        }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (_: Exception) {
            isFlashbackListening.set(false)
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            isFlashbackListening.set(false)
            return
        }

        flashbackThread = Thread({
            val buf = ShortArray(1024)
            var heardSignal = false
            try {
                recorder.startRecording()
                while (isFlashbackListening.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        var peak = 0f
                        synchronized(flashbackLock) {
                            for (i in 0 until read) {
                                val s = buf[i]
                                flashbackRing[flashbackWritePos] = s
                                flashbackWritePos = (flashbackWritePos + 1) % ringCapacity
                                if (flashbackSamplesCaptured < ringCapacity) flashbackSamplesCaptured++
                                peak = max(peak, abs(s / 32768f))
                            }
                        }
                        if (peak > 0.025f) heardSignal = true
                        _inputPeak.value = peak
                        if (heardSignal && flashbackSamplesCaptured >= SAMPLE_RATE * 2) {
                            _hasAudioFlashback.value = true
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder.stop()
                    recorder.release()
                } catch (_: Exception) {
                }
                _inputPeak.value = 0f
            }
        }, "AuraDAW-FlashbackAudio").apply { start() }
    }

    fun stopFlashbackMonitor() {
        isFlashbackListening.set(false)
        flashbackThread?.join(300)
        flashbackThread = null
    }

    fun consumeFlashbackAudio(): Pair<Double, ShortArray>? {
        synchronized(flashbackLock) {
            if (flashbackSamplesCaptured < SAMPLE_RATE) return null
            val count = flashbackSamplesCaptured
            val out = ShortArray(count)
            val startIdx = (flashbackWritePos - count + ringCapacity) % ringCapacity
            for (i in 0 until count) {
                out[i] = flashbackRing[(startIdx + i) % ringCapacity]
            }
            val beat = flashbackStartBeat
            flashbackSamplesCaptured = 0
            flashbackWritePos = 0
            _hasAudioFlashback.value = false
            return beat to out
        }
    }

    fun release() {
        isRecordingAudio.set(false)
        isFlashbackListening.set(false)
        recordThread?.join(300)
        flashbackThread?.join(300)
    }
}
