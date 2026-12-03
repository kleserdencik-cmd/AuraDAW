package com.example.audio

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.effects.StudioEffectAdapterInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Offline WAV Mixdown Renderer (modeled after uapmd-apply).
 * Renders the exact AudioGraphSnapshot into a 44.1 kHz 16-bit Stereo PCM .wav file
 * saved cleanly via MediaStore (API 29+) or app external Music directory (API 24-28).
 */
class WavExporter(
    private val context: Context,
    private val clipStore: AudioClipStore? = null
) {

    /**
     * Renders up to 4 bars of the current project mixdown into stereo float buffers
     * for real-time DSP spectral/loudness analysis by Mastering Assistant.
     */
    suspend fun renderMixForAnalysis(
        graph: AudioGraphSnapshot,
        maxBeats: Double = 16.0
    ): Pair<FloatArray, FloatArray> = withContext(Dispatchers.Default) {
        val analyzeBeats = minOf(graph.arrangementEndBeat.coerceAtLeast(4.0), maxBeats)
        val durationSec = (analyzeBeats * 60.0 / graph.bpm.coerceIn(40.0, 240.0)).coerceIn(1.0, 12.0)
        val totalFrames = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)
        val outL = FloatArray(totalFrames)
        val outR = FloatArray(totalFrames)

        val instrumentNodes = graph.tracks.associate { track ->
            track.trackId to buildConfiguredInstrument(track, graph.tuningConfig, graph.bpm)
        }
        val midiProcessors = graph.tracks.associate { track ->
            track.trackId to com.example.plugins.chords.AuraChordsMidiProcessor().apply {
                updateConfig(track.auraChordsConfig, null)
            }
        }
        val mpeDrivers = graph.tracks.associate { track -> track.trackId to TrackMpeDriver() }
        val fxChains = graph.tracks.associate { track ->
            track.trackId to track.effects.map { fx -> fx to buildConfiguredEffect(fx, graph.bpm) }
        }
        val outputFxChain = graph.outputEffects.map { fx -> fx to buildConfiguredEffect(fx, graph.bpm) }
        val anySolo = graph.tracks.any { it.isSolo }
        val blockFrames = 512
        val trackBufL = FloatArray(blockFrames)
        val trackBufR = FloatArray(blockFrames)
        val mixBufL = FloatArray(blockFrames)
        val mixBufR = FloatArray(blockFrames)

        var rendered = 0
        var curBeat = 0.0
        val beatsPerSample = graph.bpm / (60.0 * SAMPLE_RATE)

        while (rendered < totalFrames) {
            val frames = minOf(blockFrames, totalFrames - rendered)
            val nextBeat = curBeat + beatsPerSample * frames
            mixBufL.fill(0f, 0, frames)
            mixBufR.fill(0f, 0, frames)

            for (track in graph.tracks) {
                if (!track.isEnabled || track.isStackMaster) continue
                val inst = instrumentNodes[track.trackId] ?: continue
                val midiProc = if (track.auraChordsConfig.enabled) midiProcessors[track.trackId] else null
                val mpeDriver = mpeDrivers[track.trackId]
                for (note in track.notes) {
                    if (note.startBeat >= curBeat && note.startBeat < nextBeat) {
                        if (midiProc != null) {
                            midiProc.onNoteOn(note.pitch, note.velocity, inst)
                        } else {
                            inst.noteOn(note.noteId, note.pitch, note.velocity)
                            val curve = note.pitchCurve
                            if (curve != null && mpeDriver != null) {
                                mpeDriver.registerCurvedNoteOn(note.noteId, note.pitch, note.startBeat, note.endBeat, curve)
                                inst.setNotePitchBend(note.noteId, curve.evaluateSemitones(0f, 0f))
                            }
                        }
                    }
                    if (note.endBeat >= curBeat && note.endBeat < nextBeat) {
                        if (midiProc != null) {
                            midiProc.onNoteOff(note.pitch, inst)
                        } else {
                            inst.noteOff(note.noteId, note.pitch)
                            mpeDriver?.unregisterNote(note.noteId)
                        }
                    }
                }
                midiProc?.processBlock(curBeat, nextBeat, inst)
                trackBufL.fill(0f, 0, frames)
                trackBufR.fill(0f, 0, frames)
                if (mpeDriver != null && mpeDriver.hasActiveCurvedNotes()) {
                    mpeDriver.renderStereoSubBlocked(inst, trackBufL, trackBufR, frames, curBeat, nextBeat, graph.bpm)
                } else {
                    inst.renderStereo(trackBufL, trackBufR, frames)
                }
                if (clipStore != null && track.audioRegions.isNotEmpty()) {
                    mixAudioRegionsIntoBlock(track.audioRegions, curBeat, beatsPerSample, frames, trackBufL, trackBufR, clipStore)
                }
                fxChains[track.trackId].orEmpty().forEach { (fxSpec, proc) ->
                    if (fxSpec.isEnabled) {
                        proc.setTransport(graph.bpm, curBeat, true)
                        proc.processStereo(trackBufL, trackBufR, frames)
                    }
                }
                val audible = if (anySolo) track.isSolo && !track.isMuted else !track.isMuted
                val gain = if (audible) track.volume else 0f
                val panAngle = ((track.pan.coerceIn(-1f, 1f) + 1f) * 0.25 * PI)
                val panL = cos(panAngle).toFloat() * 1.414f * gain
                val panR = sin(panAngle).toFloat() * 1.414f * gain
                for (i in 0 until frames) {
                    mixBufL[i] += trackBufL[i] * panL
                    mixBufR[i] += trackBufR[i] * panR
                }
            }
            outputFxChain.forEach { (fxSpec, proc) ->
                if (fxSpec.isEnabled) {
                    proc.setTransport(graph.bpm, curBeat, true)
                    proc.processStereo(mixBufL, mixBufR, frames)
                }
            }
            val mg = graph.masterVolume
            for (i in 0 until frames) {
                outL[rendered + i] = mixBufL[i] * mg
                outR[rendered + i] = mixBufR[i] * mg
            }
            rendered += frames
            curBeat = nextBeat
        }
        outL to outR
    }

    suspend fun exportToWav(
        projectName: String,
        graph: AudioGraphSnapshot,
        masteringState: MasteringAssistantState = MasteringAssistantState(),
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val endBeat = graph.arrangementEndBeat.coerceAtLeast(4.0)
            val durationSec = (endBeat * 60.0 / graph.bpm) + 1.5 // +1.5s reverb/delay tail
            val totalFrames = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)
            val blockFrames = 512
            val dataByteSize = totalFrames * 4 // 2 channels * 2 bytes

            val sanitized = projectName.replace(Regex("[^a-zA-Z0-9А-Яа-я_\\-]"), "_").ifBlank { "AuraDAW_Mix" }
            val fileName = "${sanitized}_${System.currentTimeMillis() / 1000}.wav"

            val instrumentNodes = graph.tracks.associate { track ->
                track.trackId to buildConfiguredInstrument(track, graph.tuningConfig, graph.bpm)
            }
            val midiProcessors = graph.tracks.associate { track ->
                track.trackId to com.example.plugins.chords.AuraChordsMidiProcessor().apply {
                    updateConfig(track.auraChordsConfig, null)
                }
            }
            val orbitProcessors = graph.tracks.associate { track ->
                track.trackId to com.example.plugins.orbit.AuraOrbitMidiProcessor().apply {
                    updateConfig(track.orbitConfig, null)
                }
            }
            val mpeDrivers = graph.tracks.associate { track -> track.trackId to TrackMpeDriver() }
            val fxChains = graph.tracks.associate { track ->
                track.trackId to track.effects.map { fx -> fx to buildConfiguredEffect(fx, graph.bpm) }
            }

            val anySolo = graph.tracks.any { it.isSolo }
            val trackBufL = FloatArray(blockFrames)
            val trackBufR = FloatArray(blockFrames)
            val mixBufL = FloatArray(blockFrames)
            val mixBufR = FloatArray(blockFrames)
            val byteChunk = ByteArray(blockFrames * 4)

            val masteringProcessor = MasteringBusProcessor()
            val outputFxChain = graph.outputEffects.map { fx -> fx to buildConfiguredEffect(fx, graph.bpm) }

            val outputTarget = openWavOutputStream(fileName)
            outputTarget.first.use { rawOut ->
                val out = BufferedOutputStream(rawOut, 32768)
                out.write(buildWavHeader(dataByteSize))

                var renderedFrames = 0
                var currentBeat = 0.0
                val beatsPerSample = graph.bpm / (60.0 * SAMPLE_RATE)

                while (renderedFrames < totalFrames) {
                    val frames = minOf(blockFrames, totalFrames - renderedFrames)
                    val nextBeat = currentBeat + beatsPerSample * frames
                    mixBufL.fill(0f, 0, frames)
                    mixBufR.fill(0f, 0, frames)

                    for (track in graph.tracks) {
                        if (!track.isEnabled || track.isStackMaster) continue
                        val inst = instrumentNodes[track.trackId] ?: continue
                        val midiProc = if (track.auraChordsConfig.enabled) midiProcessors[track.trackId] else null
                        val mpeDriver = mpeDrivers[track.trackId]
                        for (note in track.notes) {
                            if (note.startBeat >= currentBeat && note.startBeat < nextBeat) {
                                if (midiProc != null) {
                                    midiProc.onNoteOn(note.pitch, note.velocity, inst)
                                } else {
                                    inst.noteOn(note.noteId, note.pitch, note.velocity)
                                    val curve = note.pitchCurve
                                    if (curve != null && mpeDriver != null) {
                                        mpeDriver.registerCurvedNoteOn(note.noteId, note.pitch, note.startBeat, note.endBeat, curve)
                                        inst.setNotePitchBend(note.noteId, curve.evaluateSemitones(0f, 0f))
                                    }
                                }
                            }
                            if (note.endBeat >= currentBeat && note.endBeat < nextBeat) {
                                if (midiProc != null) {
                                    midiProc.onNoteOff(note.pitch, inst)
                                } else {
                                    inst.noteOff(note.noteId, note.pitch)
                                    mpeDriver?.unregisterNote(note.noteId)
                                }
                            }
                        }
                        val orbitProc = if (track.orbitConfig.enabled) orbitProcessors[track.trackId] else null
                        orbitProc?.processBlock(
                            blockStartBeat = currentBeat,
                            blockEndBeat = nextBeat,
                            bpm = graph.bpm,
                            isPlaying = currentBeat < endBeat,
                            inst = inst,
                            downstreamChords = midiProc
                        )
                        midiProc?.processBlock(currentBeat, nextBeat, inst)
                        trackBufL.fill(0f, 0, frames)
                        trackBufR.fill(0f, 0, frames)
                        if (mpeDriver != null && mpeDriver.hasActiveCurvedNotes()) {
                            mpeDriver.renderStereoSubBlocked(inst, trackBufL, trackBufR, frames, currentBeat, nextBeat, graph.bpm)
                        } else {
                            inst.renderStereo(trackBufL, trackBufR, frames)
                        }
                        if (clipStore != null && track.audioRegions.isNotEmpty()) {
                            mixAudioRegionsIntoBlock(track.audioRegions, currentBeat, beatsPerSample, frames, trackBufL, trackBufR, clipStore)
                        }
                        fxChains[track.trackId].orEmpty().forEach { (fxSpec, proc) ->
                            if (fxSpec.isEnabled) {
                                proc.setTransport(graph.bpm, currentBeat, true)
                                proc.processStereo(trackBufL, trackBufR, frames)
                            }
                        }

                        val audible = if (anySolo) track.isSolo && !track.isMuted else !track.isMuted
                        val gain = if (audible) track.volume else 0f
                        val panAngle = ((track.pan.coerceIn(-1f, 1f) + 1f) * 0.25 * PI)
                        val panL = cos(panAngle).toFloat() * 1.414f * gain
                        val panR = sin(panAngle).toFloat() * 1.414f * gain

                        for (i in 0 until frames) {
                            mixBufL[i] += trackBufL[i] * panL
                            mixBufR[i] += trackBufR[i] * panR
                        }
                    }

                    outputFxChain.forEach { (fxSpec, proc) ->
                        if (fxSpec.isEnabled) {
                            proc.setTransport(graph.bpm, currentBeat, true)
                            proc.processStereo(mixBufL, mixBufR, frames)
                        }
                    }
                    masteringProcessor.process(mixBufL, mixBufR, frames, masteringState)

                    val masterGain = graph.masterVolume
                    for (i in 0 until frames) {
                        val sL = (tanh((mixBufL[i] * masterGain).toDouble()).toFloat().coerceIn(-1f, 1f) * 32767f).toInt()
                        val sR = (tanh((mixBufR[i] * masterGain).toDouble()).toFloat().coerceIn(-1f, 1f) * 32767f).toInt()
                        val base = i * 4
                        byteChunk[base] = (sL and 0xFF).toByte()
                        byteChunk[base + 1] = ((sL shr 8) and 0xFF).toByte()
                        byteChunk[base + 2] = (sR and 0xFF).toByte()
                        byteChunk[base + 3] = ((sR shr 8) and 0xFF).toByte()
                    }
                    out.write(byteChunk, 0, frames * 4)

                    renderedFrames += frames
                    currentBeat = nextBeat
                    onProgress((renderedFrames.toFloat() / totalFrames).coerceIn(0f, 1f))
                }
                out.flush()
            }

            Result.success(outputTarget.second)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun openWavOutputStream(fileName: String): Pair<OutputStream, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/AuraDAW")
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                val stream = context.contentResolver.openOutputStream(uri)
                if (stream != null) {
                    return stream to "Music/AuraDAW/$fileName"
                }
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, "AuraDAW")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        return FileOutputStream(file) to file.name
    }

    private fun buildWavHeader(dataSize: Int): ByteArray {
        val totalDataLen = dataSize + 36
        val byteRate = SAMPLE_RATE * 2 * 16 / 8
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalDataLen)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // PCM chunk size
        buf.putShort(1) // PCM format
        buf.putShort(2) // Stereo
        buf.putInt(SAMPLE_RATE)
        buf.putInt(byteRate)
        buf.putShort(4) // Block align
        buf.putShort(16) // Bits per sample
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        return buf.array()
    }
}
