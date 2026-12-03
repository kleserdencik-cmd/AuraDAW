package com.example.audio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.ProjectSnapshot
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Complete Logic Pro for iPad Export & Share Engine (Guide pp. 409-416):
 * - Uncompressed WAV (16-bit, 24-bit, 32-bit Float) & AIFF (16-bit, 24-bit big-endian)
 * - Compressed M4A (AAC) via Android MediaCodec + MediaMuxer (64..320 kbps)
 * - Standard MIDI File Type 1 (.mid) (All MIDI tracks or Selected Track)
 * - Individual Track Stems (.zip archive containing one WAV per audible track)
 * - Processing Details: Audio Tail, Mastering Assistant, Normalize (Off / On / Overload Protection),
 *   Master FX, Volume/Pan Automation, Bounce 2nd Cycle Pass, Song Metadata, and Android Share Sheet.
 */

enum class ExportFileFormat(val label: String, val extension: String, val mimeType: String) {
    WAV("WAV (PCM)", "wav", "audio/wav"),
    MP3("MP3", "mp3", "audio/mpeg"),
    M4A_AAC("M4A (AAC)", "m4a", "audio/mp4"),
    MIDI("MIDI (.mid)", "mid", "audio/midi"),
    STEMS_ZIP("Стемы (.zip)", "zip", "application/zip")
}

enum class ExportBitDepth(val label: String, val bits: Int) {
    BIT_16("16-bit", 16),
    BIT_24("24-bit", 24),
    FLOAT_32("32-bit Float", 32)
}

enum class ExportNormalizeMode(val label: String) {
    OFF("Выкл"),
    ON("Вкл (Нормализация)"),
    OVERLOAD_PROTECTION("Только защита от клиппинга")
}

data class ExportRequestConfig(
    val fileName: String = "AuraDAW_Mix",
    val format: ExportFileFormat = ExportFileFormat.WAV,
    val bitDepth: ExportBitDepth = ExportBitDepth.BIT_24,
    val mp3BitRateKbps: Int = 320,
    val aacBitRateKbps: Int = 256,
    val entireProjectLength: Boolean = true,
    val startBar: Int = 1,
    val endBar: Int = 9,
    val includeAudioTail: Boolean = true,
    val includeMasteringAssistant: Boolean = true,
    val includeMasterFx: Boolean = true,
    val includeVolumePanAutomation: Boolean = true,
    val bounceSecondCyclePass: Boolean = false,
    val normalizeMode: ExportNormalizeMode = ExportNormalizeMode.OVERLOAD_PROTECTION,
    val selectedTracksOnly: Boolean = false,
    val songTitle: String = "",
    val songArtist: String = "",
    val songComposer: String = "",
    val songIsrc: String = ""
)

data class ExportCompletedResult(
    val file: File,
    val displayLocation: String,
    val format: ExportFileFormat,
    val sizeBytes: Long
)

class ProjectExportEngine(
    private val context: Context,
    private val clipStore: AudioClipStore? = null
) {

    suspend fun export(
        config: ExportRequestConfig,
        snapshot: ProjectSnapshot,
        graph: AudioGraphSnapshot,
        masteringState: MasteringAssistantState,
        selectedTrackIds: Set<Long>,
        onProgress: (Float) -> Unit
    ): Result<ExportCompletedResult> = withContext(Dispatchers.IO) {
        try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = config.fileName.replace(Regex("[^a-zA-Z0-9А-Яа-я_\\-]"), "_").ifBlank { "AuraDAW_Mix" }
            val outFile = File(exportDir, "${safeName}.${config.format.extension}")

            when (config.format) {
                ExportFileFormat.MIDI -> {
                    onProgress(0.25f)
                    val midiBytes = buildStandardMidiFile(snapshot, config.selectedTracksOnly, selectedTrackIds)
                    outFile.writeBytes(midiBytes)
                    onProgress(1.0f)
                    Result.success(
                        ExportCompletedResult(
                            file = outFile,
                            displayLocation = outFile.name,
                            format = config.format,
                            sizeBytes = outFile.length()
                        )
                    )
                }

                ExportFileFormat.STEMS_ZIP -> {
                    val tracksToRender = graph.tracks.filter {
                        it.isEnabled && !it.isStackMaster && !it.isMuted &&
                            (!config.selectedTracksOnly || selectedTrackIds.isEmpty() || it.trackId in selectedTrackIds)
                    }
                    if (tracksToRender.isEmpty()) {
                        return@withContext Result.failure(IllegalStateException("Нет активных дорожек для экспорта стемов"))
                    }
                    val namesById = snapshot.tracks.associate { it.track.id to it.track.name }
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
                        tracksToRender.forEachIndexed { idx, track ->
                            val singleGraph = graph.copy(tracks = listOf(track))
                            val (bufL, bufR) = renderFloatMix(
                                graph = singleGraph,
                                config = config,
                                masteringState = masteringState
                            ) { p ->
                                onProgress((idx + p) / tracksToRender.size.toFloat())
                            }
                            val trName = (namesById[track.trackId] ?: "Track_${idx + 1}")
                                .replace(Regex("[^a-zA-Z0-9А-Яа-я_\\-]"), "_")
                            val entryName = "${String.format("%02d", idx + 1)}_${trName}.wav"
                            zip.putNextEntry(ZipEntry(entryName))
                            writeWavToStream(bufL, bufR, config.bitDepth, zip)
                            zip.closeEntry()
                        }
                    }
                    val displayPath = copyToPublicStorageIfAudio(outFile, config.format)
                    onProgress(1f)
                    Result.success(ExportCompletedResult(outFile, displayPath, config.format, outFile.length()))
                }

                ExportFileFormat.WAV -> {
                    val (bufL, bufR) = renderFloatMix(graph, config, masteringState) { p -> onProgress(p * 0.85f) }
                    BufferedOutputStream(FileOutputStream(outFile), 32768).use { bos ->
                        writeWavToStream(bufL, bufR, config.bitDepth, bos)
                    }
                    val displayPath = copyToPublicStorageIfAudio(outFile, config.format)
                    onProgress(1f)
                    Result.success(ExportCompletedResult(outFile, displayPath, config.format, outFile.length()))
                }

                ExportFileFormat.MP3 -> {
                    val (bufL, bufR) = renderFloatMix(graph, config, masteringState) { p -> onProgress(p * 0.60f) }
                    encodeMp3(
                        left = bufL,
                        right = bufR,
                        outFile = outFile,
                        bitRateKbps = config.mp3BitRateKbps.coerceIn(128, 320),
                        songTitle = config.songTitle.ifBlank { safeName },
                        songArtist = config.songArtist,
                        songComposer = config.songComposer
                    ) { encP ->
                        onProgress(0.60f + encP * 0.40f)
                    }
                    val displayPath = copyToPublicStorageIfAudio(outFile, config.format)
                    onProgress(1f)
                    Result.success(ExportCompletedResult(outFile, displayPath, config.format, outFile.length()))
                }

                ExportFileFormat.M4A_AAC -> {
                    val (bufL, bufR) = renderFloatMix(graph, config, masteringState) { p -> onProgress(p * 0.65f) }
                    encodeM4aAac(bufL, bufR, outFile, config.aacBitRateKbps.coerceIn(64, 320)) { encP ->
                        onProgress(0.65f + encP * 0.35f)
                    }
                    val displayPath = copyToPublicStorageIfAudio(outFile, config.format)
                    onProgress(1f)
                    Result.success(ExportCompletedResult(outFile, displayPath, config.format, outFile.length()))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildShareIntent(result: ExportCompletedResult): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            result.file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = result.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, result.file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun renderFloatMix(
        graph: AudioGraphSnapshot,
        config: ExportRequestConfig,
        masteringState: MasteringAssistantState,
        onProgress: (Float) -> Unit
    ): Pair<FloatArray, FloatArray> {
        val beatsPerBar = graph.timeSigNumerator.coerceIn(2, 12)
        val startBeat = if (config.entireProjectLength) 0.0 else ((config.startBar - 1).coerceAtLeast(0) * beatsPerBar).toDouble()
        val endBeat = if (config.entireProjectLength) {
            graph.arrangementEndBeat.coerceAtLeast(4.0)
        } else {
            (config.endBar.coerceAtLeast(config.startBar + 1) * beatsPerBar).toDouble()
        }
        val spanBeats = (endBeat - startBeat).coerceAtLeast(1.0)
        val tailSec = if (config.includeAudioTail) 1.5 else 0.05
        val durationSec = ((spanBeats * 60.0 / graph.bpm.coerceIn(40.0, 240.0)) + tailSec).coerceIn(0.5, 420.0)
        val totalFrames = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE / 2)

        val outL = FloatArray(totalFrames)
        val outR = FloatArray(totalFrames)
        val blockFrames = 512
        val trackBufL = FloatArray(blockFrames)
        val trackBufR = FloatArray(blockFrames)
        val mixBufL = FloatArray(blockFrames)
        val mixBufR = FloatArray(blockFrames)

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
        val outputFxChain = if (config.includeMasterFx) {
            graph.outputEffects.map { fx -> fx to buildConfiguredEffect(fx, graph.bpm) }
        } else emptyList()
        val masteringProc = MasteringBusProcessor()
        val anySolo = graph.tracks.any { it.isSolo }

        // Optional 2nd Cycle Pass warm-up (pre-fills reverb/delay tails before capturing!)
        val passes = if (config.bounceSecondCyclePass) 2 else 1

        for (pass in 0 until passes) {
            val captureThisPass = (pass == passes - 1)
            var rendered = 0
            var curBeat = startBeat
            val beatsPerSample = graph.bpm.coerceIn(40.0, 240.0) / (60.0 * SAMPLE_RATE)

            mpeDrivers.values.forEach { it.reset() }
            midiProcessors.values.forEach { it.reset(null) }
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
                    if (curBeat <= endBeat) {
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
                    }
                    trackBufL.fill(0f, 0, frames)
                    trackBufR.fill(0f, 0, frames)
                    if (mpeDriver != null && mpeDriver.hasActiveCurvedNotes()) {
                        mpeDriver.renderStereoSubBlocked(inst, trackBufL, trackBufR, frames, curBeat, nextBeat, graph.bpm)
                    } else {
                        inst.renderStereo(trackBufL, trackBufR, frames)
                    }
                    if (clipStore != null && track.audioRegions.isNotEmpty() && curBeat <= endBeat) {
                        mixAudioRegionsIntoBlock(track.audioRegions, curBeat, beatsPerSample, frames, trackBufL, trackBufR, clipStore)
                    }
                    fxChains[track.trackId].orEmpty().forEach { (fxSpec, proc) ->
                        if (fxSpec.isEnabled) {
                            proc.setTransport(graph.bpm, curBeat, true)
                            proc.processStereo(trackBufL, trackBufR, frames)
                        }
                    }
                    val audible = if (anySolo) (track.isSolo || track.isSoloSafe) && !track.isMuted else !track.isMuted
                    val effVol = if (config.includeVolumePanAutomation && track.automationCurves.isNotEmpty()) {
                        AutomationEngine.evaluateTrackCurves(
                            track.automationCurves,
                            com.example.data.AutomationParams.VOLUME,
                            curBeat,
                            (track.volume / 1.25f).coerceIn(0f, 1f)
                        ) * 1.25f
                    } else track.volume
                    val effPan = if (config.includeVolumePanAutomation && track.automationCurves.isNotEmpty()) {
                        AutomationEngine.evaluateTrackCurves(
                            track.automationCurves,
                            com.example.data.AutomationParams.PAN,
                            curBeat,
                            (track.pan + 1f) * 0.5f
                        ) * 2f - 1f
                    } else track.pan

                    val gain = if (audible) effVol else 0f
                    val panAngle = ((effPan.coerceIn(-1f, 1f) + 1f) * 0.25 * PI)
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
                if (config.includeMasteringAssistant) {
                    masteringProc.process(mixBufL, mixBufR, frames, masteringState)
                }

                if (captureThisPass) {
                    val mg = graph.masterVolume
                    for (i in 0 until frames) {
                        outL[rendered + i] = mixBufL[i] * mg
                        outR[rendered + i] = mixBufR[i] * mg
                    }
                }
                rendered += frames
                curBeat = nextBeat
                val baseP = (pass.toFloat() + rendered.toFloat() / totalFrames) / passes.toFloat()
                onProgress(baseP.coerceIn(0f, 1f))
            }
        }

        // Apply Normalize Mode (Off / On / Overload Protection Only)
        var maxPeak = 0.0001f
        for (i in 0 until totalFrames) {
            val a = maxOf(abs(outL[i]), abs(outR[i]))
            if (a > maxPeak) maxPeak = a
        }
        val normScale = when (config.normalizeMode) {
            ExportNormalizeMode.OFF -> 1f
            ExportNormalizeMode.ON -> (0.985f / maxPeak).coerceAtMost(8f)
            ExportNormalizeMode.OVERLOAD_PROTECTION -> if (maxPeak > 0.985f) 0.985f / maxPeak else 1f
        }
        for (i in 0 until totalFrames) {
            outL[i] = tanh((outL[i] * normScale).toDouble()).toFloat().coerceIn(-1f, 1f)
            outR[i] = tanh((outR[i] * normScale).toDouble()).toFloat().coerceIn(-1f, 1f)
        }
        return outL to outR
    }

    private fun writeWavToStream(
        left: FloatArray,
        right: FloatArray,
        bitDepth: ExportBitDepth,
        out: java.io.OutputStream
    ) {
        val frames = left.size
        val bytesPerSample = bitDepth.bits / 8
        val blockAlign = bytesPerSample * 2
        val dataSize = frames * blockAlign
        val audioFormat: Short = if (bitDepth == ExportBitDepth.FLOAT_32) 3 else 1

        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(dataSize + 36)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(audioFormat)
            putShort(2)
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * blockAlign)
            putShort(blockAlign.toShort())
            putShort(bitDepth.bits.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        out.write(hdr.array())

        val chunk = ByteArray(blockAlign * 512)
        var pos = 0
        while (pos < frames) {
            val n = minOf(512, frames - pos)
            val bb = ByteBuffer.wrap(chunk, 0, n * blockAlign).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until n) {
                val l = left[pos + i].coerceIn(-1f, 1f)
                val r = right[pos + i].coerceIn(-1f, 1f)
                when (bitDepth) {
                    ExportBitDepth.BIT_16 -> {
                        bb.putShort((l * 32767f).toInt().toShort())
                        bb.putShort((r * 32767f).toInt().toShort())
                    }
                    ExportBitDepth.BIT_24 -> {
                        val il = (l * 8388607f).toInt()
                        val ir = (r * 8388607f).toInt()
                        bb.put((il and 0xFF).toByte()); bb.put(((il shr 8) and 0xFF).toByte()); bb.put(((il shr 16) and 0xFF).toByte())
                        bb.put((ir and 0xFF).toByte()); bb.put(((ir shr 8) and 0xFF).toByte()); bb.put(((ir shr 16) and 0xFF).toByte())
                    }
                    ExportBitDepth.FLOAT_32 -> {
                        bb.putFloat(l)
                        bb.putFloat(r)
                    }
                }
            }
            out.write(chunk, 0, n * blockAlign)
            pos += n
        }
        out.flush()
    }



    private fun encodeM4aAac(
        left: FloatArray,
        right: FloatArray,
        outFile: File,
        bitRateKbps: Int,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRateKbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var audioTrackIdx = -1

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val totalFrames = left.size
            var framePos = 0
            var inputDone = false
            var outputDone = false
            val bufferInfo = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val maxFrames = (inBuf.capacity() / 4).coerceAtMost(1024)
                            val count = minOf(maxFrames, totalFrames - framePos)
                            if (count <= 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, (framePos * 1_000_000L) / SAMPLE_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                for (i in 0 until count) {
                                    inBuf.putShort((left[framePos + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                    inBuf.putShort((right[framePos + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                }
                                val ptsUs = (framePos * 1_000_000L) / SAMPLE_RATE
                                codec.queueInputBuffer(inIdx, 0, count * 4, ptsUs, 0)
                                framePos += count
                                onProgress((framePos.toFloat() / totalFrames.coerceAtLeast(1)).coerceIn(0f, 1f))
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            audioTrackIdx = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && muxerStarted &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(audioTrackIdx, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            try { codec.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer.stop() } catch (_: Exception) {}
            try { muxer.release() } catch (_: Exception) {}
        }
    }

    /**
     * Real Standard MIDI File Type 1 (.mid) serializer (480 PPQ, tempo track + per-track MTrk chunks).
     */
    private fun buildStandardMidiFile(
        snapshot: ProjectSnapshot,
        selectedOnly: Boolean,
        selectedTrackIds: Set<Long>
    ): ByteArray {
        val ppq = 480
        val tracksToExport = snapshot.tracks.filter { tw ->
            (!selectedOnly || selectedTrackIds.isEmpty() || tw.track.id in selectedTrackIds) &&
                tw.clips.any { it.notes.isNotEmpty() }
        }
        val out = ByteArrayOutputStream()
        val numTracks = 1 + tracksToExport.size // Track 0 = Tempo & Time Signature meta track

        // MThd header
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        out.write(intTo4Be(6))
        out.write(shortTo2Be(1)) // Format 1 (multi-track)
        out.write(shortTo2Be(numTracks))
        out.write(shortTo2Be(ppq))

        // Track 0: Tempo & Time Signature
        val metaTrack = ByteArrayOutputStream()
        val usPerQuarter = (60_000_000.0 / snapshot.project.bpm.coerceIn(40.0, 240.0)).toInt()
        writeVarLen(metaTrack, 0)
        metaTrack.write(byteArrayOf(0xFF.toByte(), 0x51, 0x03, ((usPerQuarter shr 16) and 0xFF).toByte(), ((usPerQuarter shr 8) and 0xFF).toByte(), (usPerQuarter and 0xFF).toByte()))
        // Time Sig
        val denPow = when (snapshot.project.timeSigDenominator) { 2 -> 1; 8 -> 3; 16 -> 4; else -> 2 }
        writeVarLen(metaTrack, 0)
        metaTrack.write(byteArrayOf(0xFF.toByte(), 0x58, 0x04, snapshot.project.timeSigNumerator.toByte(), denPow.toByte(), 24, 8))
        // End of Track
        writeVarLen(metaTrack, 0)
        metaTrack.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        writeMTrk(out, metaTrack.toByteArray())

        // Musical Tracks
        tracksToExport.forEachIndexed { idx, tw ->
            val ch = if (tw.track.isDrumTrack) 9 else (idx % 15).let { if (it >= 9) it + 1 else it }
            data class RawEv(val tick: Long, val b0: Int, val b1: Int, val b2: Int)
            val events = mutableListOf<RawEv>()
            tw.clips.filterNot { it.clip.isMuted }.forEach { cw ->
                cw.notes.filterNot { it.isMuted }.forEach { n ->
                    val tStart = ((cw.clip.startBeat + n.startBeat) * ppq).toLong().coerceAtLeast(0L)
                    val tEnd = ((cw.clip.startBeat + n.startBeat + n.durationBeats) * ppq).toLong().coerceAtLeast(tStart + 10L)
                    events.add(RawEv(tStart, 0x90 or ch, n.pitch.coerceIn(0, 127), n.velocity.coerceIn(1, 127)))
                    events.add(RawEv(tEnd, 0x80 or ch, n.pitch.coerceIn(0, 127), 0))
                }
            }
            events.sortBy { it.tick }

            val trk = ByteArrayOutputStream()
            val nameBytes = tw.track.name.take(40).toByteArray(Charsets.UTF_8)
            writeVarLen(trk, 0)
            trk.write(0xFF); trk.write(0x03); writeVarLen(trk, nameBytes.size); trk.write(nameBytes)

            var lastTick = 0L
            for (ev in events) {
                val delta = (ev.tick - lastTick).coerceAtLeast(0L).toInt()
                lastTick = ev.tick
                writeVarLen(trk, delta)
                trk.write(ev.b0); trk.write(ev.b1); trk.write(ev.b2)
            }
            writeVarLen(trk, 0)
            trk.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
            writeMTrk(out, trk.toByteArray())
        }
        return out.toByteArray()
    }

    private fun writeMTrk(out: ByteArrayOutputStream, data: ByteArray) {
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        out.write(intTo4Be(data.size))
        out.write(data)
    }

    private fun intTo4Be(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte()
    )

    private fun shortTo2Be(v: Int): ByteArray = byteArrayOf(
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte()
    )

    private fun writeVarLen(out: ByteArrayOutputStream, value: Int) {
        var v = value.coerceAtLeast(0)
        var buffer = v and 0x7F
        while (true) {
            v = v ushr 7
            if (v <= 0) break
            buffer = (buffer shl 8) or ((v and 0x7F) or 0x80)
        }
        while (true) {
            out.write(buffer and 0xFF)
            if ((buffer and 0x80) != 0) buffer = buffer ushr 8 else break
        }
    }

    private fun copyToPublicStorageIfAudio(file: File, format: ExportFileFormat): String {
        if (format == ExportFileFormat.WAV || format == ExportFileFormat.MP3 || format == ExportFileFormat.M4A_AAC) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                        put(MediaStore.Audio.Media.MIME_TYPE, format.mimeType)
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/AuraDAW")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        context.contentResolver.openOutputStream(uri)?.use { dst ->
                            file.inputStream().use { src -> src.copyTo(dst) }
                        }
                        return "Music/AuraDAW/${file.name}"
                    }
                } catch (_: Exception) {
                }
            }
        }
        return file.name
    }

    companion object {
        internal fun encodeMp3(
            left: FloatArray,
            right: FloatArray,
            outFile: File,
            bitRateKbps: Int,
            songTitle: String = "",
            songArtist: String = "",
            songComposer: String = "",
            onProgress: (Float) -> Unit = {}
        ) {
            val lame = de.sciss.jump3r.mp3.Lame()
            val ga = de.sciss.jump3r.mp3.GainAnalysis()
            val bs = de.sciss.jump3r.mp3.BitStream()
            val p = de.sciss.jump3r.mp3.Presets()
            val qupvt = de.sciss.jump3r.mp3.QuantizePVT()
            val qu = de.sciss.jump3r.mp3.Quantize()
            val vbr = de.sciss.jump3r.mp3.VBRTag()
            val ver = de.sciss.jump3r.mp3.Version()
            val id3 = de.sciss.jump3r.mp3.ID3Tag()
            val rv = de.sciss.jump3r.mp3.Reservoir()
            val tak = de.sciss.jump3r.mp3.Takehiro()
            val mpg = de.sciss.jump3r.mpg.MPGLib()
            val intf = de.sciss.jump3r.mpg.Interface()
            val common = de.sciss.jump3r.mpg.Common()

            lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
            bs.setModules(ga, mpg, ver, vbr)
            id3.setModules(bs, ver)
            p.setModules(lame)
            qu.setModules(bs, rv, qupvt, tak)
            qupvt.setModules(tak, rv, lame.enc.psy)
            rv.setModules(bs)
            tak.setModules(qupvt)
            vbr.setModules(lame, bs, ver)
            mpg.setModules(intf, common)
            intf.setModules(vbr, common)

            val gfp = lame.lame_init()
            gfp.num_channels = 2
            gfp.in_samplerate = SAMPLE_RATE
            gfp.out_samplerate = SAMPLE_RATE
            gfp.brate = bitRateKbps.coerceIn(128, 320)
            gfp.quality = 2
            gfp.mode = de.sciss.jump3r.mp3.MPEGMode.JOINT_STEREO
            gfp.VBR = de.sciss.jump3r.mp3.VbrMode.vbr_off
            gfp.write_id3tag_automatic = true

            id3.id3tag_init(gfp)
            id3.id3tag_add_v2(gfp)
            if (songTitle.isNotBlank()) id3.id3tag_set_title(gfp, songTitle)
            if (songArtist.isNotBlank()) id3.id3tag_set_artist(gfp, songArtist)
            if (songComposer.isNotBlank()) id3.id3tag_set_comment(gfp, "Composer: $songComposer")

            val initRes = lame.lame_init_params(gfp)
            require(initRes >= 0) { "Ошибка инициализации MP3-кодера ($initRes)" }

            val chunkFrames = 1152
            val leftChunk = IntArray(chunkFrames)
            val rightChunk = IntArray(chunkFrames)
            val mp3Buffer = ByteArray(16384)
            val totalFrames = minOf(left.size, right.size)

            try {
                BufferedOutputStream(FileOutputStream(outFile), 32768).use { out ->
                    var pos = 0
                    while (pos < totalFrames) {
                        val count = minOf(chunkFrames, totalFrames - pos)
                        for (i in 0 until count) {
                            // LAME's lame_encode_buffer_int scales int32 by 1/65536 to [-32768..+32767]
                            leftChunk[i] = (left[pos + i].coerceIn(-1f, 1f) * 2147483647.0).toInt()
                            rightChunk[i] = (right[pos + i].coerceIn(-1f, 1f) * 2147483647.0).toInt()
                        }
                        val encoded = lame.lame_encode_buffer_int(
                            gfp, leftChunk, rightChunk, count, mp3Buffer, 0, mp3Buffer.size
                        )
                        if (encoded > 0) {
                            out.write(mp3Buffer, 0, encoded)
                        }
                        pos += count
                        onProgress((pos.toFloat() / totalFrames.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                    val flushed = lame.lame_encode_flush(gfp, mp3Buffer, 0, mp3Buffer.size)
                    if (flushed > 0) {
                        out.write(mp3Buffer, 0, flushed)
                    }
                    out.flush()
                }
            } finally {
                lame.lame_close(gfp)
            }
        }
    }
}
