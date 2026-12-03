package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.effects.StudioEffectAdapterInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class DecodedAudioBuffer(
    val filePath: String,
    val sampleRate: Int,
    val left: FloatArray,
    val right: FloatArray,
    val peaks: FloatArray // 64 normalized waveform peaks for UI rendering
) {
    val frameCount: Int get() = left.size
    val durationSeconds: Double get() = frameCount.toDouble() / sampleRate.coerceAtLeast(8000)
}

enum class NormalizeMode(val label: String) {
    OFF("Off"),
    ON("On (0 dB)"),
    PREVENT_OVERLOAD("Prevent Overload")
}

/**
 * Manages internal app-private PCM WAV audio clips (`filesDir/audio/`),
 * RT-safe decoded buffer cache, waveform peaks, nondestructive Peak/LUFS analysis,
 * and Bounce-in-Place offline rendering.
 */
class AudioClipStore(private val context: Context) {

    private val cache = ConcurrentHashMap<String, DecodedAudioBuffer>()

    val audioDir: File
        get() = File(context.filesDir, "audio").apply { if (!exists()) mkdirs() }

    val recordingsDir: File
        get() = File(context.filesDir, "recordings").apply { if (!exists()) mkdirs() }

    val tunedClipsDir: File
        get() = File(context.filesDir, "tuned_clips").apply { if (!exists()) mkdirs() }

    val frozenTracksDir: File
        get() = File(context.filesDir, "frozen_tracks").apply { if (!exists()) mkdirs() }

    fun getCached(filePath: String?): DecodedAudioBuffer? {
        if (filePath.isNullOrBlank()) return null
        return cache[filePath] ?: loadWavSync(filePath)?.also { cache[filePath] = it }
    }

    /**
     * Strictly zero disk I/O cache lookup for the real-time audio thread.
     * Returns null if not yet preloaded into RAM.
     */
    fun getCachedIfLoaded(filePath: String?): DecodedAudioBuffer? {
        if (filePath.isNullOrBlank()) return null
        return cache[filePath]
    }

    suspend fun preloadAsync(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        if (cache.containsKey(filePath)) return
        withContext(Dispatchers.IO) {
            getCached(filePath)
        }
    }

    fun deleteFrozenFile(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        cache.remove(filePath)
        runCatching {
            val f = File(filePath)
            if (f.exists()) f.delete()
        }
    }

    fun invalidateCache(filePath: String?) {
        if (!filePath.isNullOrBlank()) cache.remove(filePath)
    }

    fun getPeaks(filePath: String?): FloatArray? = getCached(filePath)?.peaks

    fun saveStereoFloatWav(
        baseName: String,
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int = SAMPLE_RATE,
        normalizeMode: NormalizeMode = NormalizeMode.OFF
    ): String {
        val frames = minOf(left.size, right.size)
        val outL = left.copyOf(frames)
        val outR = right.copyOf(frames)

        if (normalizeMode != NormalizeMode.OFF && frames > 0) {
            var maxAbs = 0f
            for (i in 0 until frames) {
                val a = max(abs(outL[i]), abs(outR[i]))
                if (a > maxAbs) maxAbs = a
            }
            val shouldScale = when (normalizeMode) {
                NormalizeMode.ON -> maxAbs > 1e-5f
                NormalizeMode.PREVENT_OVERLOAD -> maxAbs > 0.99f
                NormalizeMode.OFF -> false
            }
            if (shouldScale) {
                val scale = 0.98f / maxAbs
                for (i in 0 until frames) {
                    outL[i] *= scale
                    outR[i] *= scale
                }
            }
        }

        val sanitized = baseName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "clip" }
        val file = File(audioDir, "${sanitized}_${System.currentTimeMillis()}.wav")
        writeStereoWavFile(file, outL, outR, sampleRate)
        val peaks = computePeaks(outL, outR, 64)
        cache[file.absolutePath] = DecodedAudioBuffer(file.absolutePath, sampleRate, outL, outR, peaks)
        return file.absolutePath
    }

    fun savePcm16MonoAsStereoWav(
        baseName: String,
        pcmMono: ShortArray,
        sampleRate: Int = SAMPLE_RATE
    ): String {
        val left = FloatArray(pcmMono.size) { i -> (pcmMono[i] / 32768f).coerceIn(-1f, 1f) }
        val right = left.copyOf()
        return saveStereoFloatWav(baseName, left, right, sampleRate)
    }

    /**
     * Saves microphone recording into dedicated `filesDir/recordings/` as 44.1 kHz stereo WAV.
     */
    fun saveRecordingPcm16Wav(
        baseName: String,
        pcmMono: ShortArray,
        sampleRate: Int = SAMPLE_RATE
    ): String {
        val left = FloatArray(pcmMono.size) { i -> (pcmMono[i] / 32768f).coerceIn(-1f, 1f) }
        val right = left.copyOf()
        val sanitized = baseName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "rec" }
        val file = File(recordingsDir, "${sanitized}_${System.currentTimeMillis()}.wav")
        writeStereoWavFile(file, left, right, sampleRate)
        val peaks = computePeaks(left, right, 64)
        cache[file.absolutePath] = DecodedAudioBuffer(file.absolutePath, sampleRate, left, right, peaks)
        return file.absolutePath
    }

    /**
     * Saves nondestructively pitch-corrected vocal audio into `filesDir/tuned_clips/clip_<clipId>.wav`
     * without ever modifying the original recording.
     */
    fun saveTunedClipWav(
        clipId: Long,
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int = SAMPLE_RATE
    ): String {
        val frames = minOf(left.size, right.size)
        val outL = left.copyOf(frames)
        val outR = right.copyOf(frames)
        val file = File(tunedClipsDir, "clip_${clipId}.wav")
        writeStereoWavFile(file, outL, outR, sampleRate)
        val peaks = computePeaks(outL, outR, 64)
        cache[file.absolutePath] = DecodedAudioBuffer(file.absolutePath, sampleRate, outL, outR, peaks)
        return file.absolutePath
    }

    fun loadWavSync(filePath: String): DecodedAudioBuffer? {
        val file = File(filePath)
        if (!file.exists() || file.length() < 44) return null
        return try {
            val bytes = FileInputStream(file).use { it.readBytes() }
            if (bytes.size < 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null

            var audioFormat = 1
            var channels = 2
            var sampleRate = SAMPLE_RATE
            var bits = 16
            var dataStart = 44
            var dataSize = bytes.size - 44

            var offset = 12
            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = bb.getInt(offset + 4)
                val chunkEnd = offset + 8 + max(0, size)
                if (id == "fmt " && offset + 24 <= bytes.size) {
                    audioFormat = bb.getShort(offset + 8).toInt() and 0xFFFF
                    channels = bb.getShort(offset + 10).toInt().coerceIn(1, 2)
                    sampleRate = bb.getInt(offset + 12).coerceIn(8000, 96000)
                    bits = bb.getShort(offset + 22).toInt().coerceAtLeast(8)
                } else if (id == "data") {
                    dataStart = offset + 8
                    dataSize = minOf(max(0, size), bytes.size - dataStart)
                    break
                }
                offset = chunkEnd + (size and 1)
            }

            val bytesPerSample = bits / 8
            if (bytesPerSample !in listOf(2, 3, 4)) return null
            val bytesPerFrame = channels * bytesPerSample
            val frameCount = (dataSize / bytesPerFrame).coerceAtLeast(1)
            val left = FloatArray(frameCount)
            val right = FloatArray(frameCount)

            fun readSample(pos: Int): Float = when {
                audioFormat == 3 && bits == 32 -> bb.getFloat(pos).let { if (it.isFinite()) it.coerceIn(-4f, 4f) else 0f }
                bits == 16 -> bb.getShort(pos) / 32768f
                bits == 24 -> {
                    val b0 = bytes[pos].toInt() and 0xFF
                    val b1 = bytes[pos + 1].toInt() and 0xFF
                    val b2 = bytes[pos + 2].toInt()
                    ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                }
                bits == 32 -> bb.getInt(pos) / 2147483648f
                else -> 0f
            }

            for (i in 0 until frameCount) {
                val p = dataStart + i * bytesPerFrame
                if (p + bytesPerFrame > bytes.size) break
                val l = readSample(p)
                val r = if (channels == 2) readSample(p + bytesPerSample) else l
                left[i] = l
                right[i] = r
            }
            DecodedAudioBuffer(filePath, sampleRate, left, right, computePeaks(left, right, 64))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Imports any user-selected audio file from a zero-permission Android SAF Uri (WAV, MP3, M4A, FLAC, OGG)
     * into app-private 16-bit stereo WAV storage for Quick Sampler, Sample Alchemy, or Audio Regions.
     * Returns (savedFilePath, displayName) or null on failure.
     */
    suspend fun importAudioUriAsWav(uri: Uri): Pair<String, String>? = withContext(Dispatchers.IO) {
        val displayName = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) { null } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Imported Sample"
        val cleanName = displayName.substringBeforeLast('.').ifBlank { "Sample" }

        // Fast path: check if it's a standard 16-bit PCM WAV file directly
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (rawBytes != null && rawBytes.size > 44 && String(rawBytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
                val tmp = File(audioDir, "imp_${System.currentTimeMillis()}.wav")
                FileOutputStream(tmp).use { it.write(rawBytes) }
                val decoded = loadWavSync(tmp.absolutePath)
                if (decoded != null) {
                    cache[tmp.absolutePath] = decoded
                    return@withContext tmp.absolutePath to cleanName
                } else {
                    tmp.delete()
                }
            }
        } catch (_: Exception) {
        }

        // General path: decode MP3 / AAC / M4A / OGG / FLAC via Android MediaExtractor + MediaCodec
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            extractor = MediaExtractor().apply { setDataSource(context, uri, null) }
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i; format = f; break
                }
            }
            if (trackIndex < 0 || format == null) return@withContext null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2) else 2
            val sr = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000) else SAMPLE_RATE

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            val maxBytes = sr * channels * 2 * 180 // cap at 3 minutes for full vocal takes

            while (!sawOutputEos && pcmOut.size() < maxBytes) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val chunk = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true
                    }
                }
            }

            val bytes = pcmOut.toByteArray()
            val bytesPerFrame = channels * 2
            val frameCount = bytes.size / bytesPerFrame
            if (frameCount < 16) return@withContext null

            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val left = FloatArray(frameCount)
            val right = FloatArray(frameCount)
            for (i in 0 until frameCount) {
                val p = i * bytesPerFrame
                val l = bb.getShort(p) / 32768f
                val r = if (channels == 2) bb.getShort(p + 2) / 32768f else l
                left[i] = l
                right[i] = r
            }
            val savedPath = saveStereoFloatWav(cleanName, left, right, sr, NormalizeMode.PREVENT_OVERLOAD)
            savedPath to cleanName
        } catch (_: Exception) {
            null
        } finally {
            try { codec?.stop(); codec?.release() } catch (_: Exception) {}
            try { extractor?.release() } catch (_: Exception) {}
        }
    }

    /**
     * Nondestructive Peak (dBFS) and integrated Loudness (approx LUFS) analysis (Guide p. 147).
     */
    fun computeNormalizationGainDb(
        filePath: String,
        useLoudness: Boolean,
        targetLevel: Float
    ): Float {
        val buf = getCached(filePath) ?: return 0f
        if (buf.frameCount == 0) return 0f
        return if (!useLoudness) {
            var peak = 1e-6f
            for (i in 0 until buf.frameCount) {
                val a = max(abs(buf.left[i]), abs(buf.right[i]))
                if (a > peak) peak = a
            }
            val currentPeakDb = 20f * log10(peak)
            (targetLevel - currentPeakDb).coerceIn(-30f, 30f)
        } else {
            var sumSq = 0.0
            for (i in 0 until buf.frameCount) {
                val m = 0.5 * (buf.left[i] + buf.right[i])
                sumSq += m * m
            }
            val rms = sqrt(sumSq / buf.frameCount).coerceAtLeast(1e-6)
            val approxLufs = (20.0 * log10(rms) - 0.691).toFloat()
            (targetLevel - approxLufs).coerceIn(-30f, 30f)
        }
    }

    /**
     * Offline Bounce-in-Place DSP renderer for a single TrackGraphSpec range (Guide pp. 145-146).
     */
    suspend fun bounceTrackRangeToWav(
        baseName: String,
        trackSpec: TrackGraphSpec,
        bpm: Double,
        startBeat: Double,
        lengthBeats: Double,
        includeEffects: Boolean,
        includeTail: Boolean,
        normalizeMode: NormalizeMode
    ): String = withContext(Dispatchers.IO) {
        val durationSec = (lengthBeats * 60.0 / bpm.coerceIn(40.0, 240.0)) + if (includeTail) 1.2 else 0.0
        val totalFrames = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE / 4)
        val outL = FloatArray(totalFrames)
        val outR = FloatArray(totalFrames)

        val inst = buildConfiguredInstrument(trackSpec)
        val fxChain = if (includeEffects) {
            trackSpec.effects.filter { it.isEnabled }.map { it to buildConfiguredEffect(it, bpm) }
        } else emptyList()

        val blockFrames = 512
        val bufL = FloatArray(blockFrames)
        val bufR = FloatArray(blockFrames)
        val beatsPerSample = bpm / (60.0 * SAMPLE_RATE)

        var rendered = 0
        var curBeat = startBeat
        while (rendered < totalFrames) {
            val frames = minOf(blockFrames, totalFrames - rendered)
            val nextBeat = curBeat + beatsPerSample * frames
            for (note in trackSpec.notes) {
                if (note.startBeat >= curBeat && note.startBeat < nextBeat) {
                    inst.noteOn(note.pitch, note.velocity)
                }
                if (note.endBeat >= curBeat && note.endBeat < nextBeat) {
                    inst.noteOff(note.pitch)
                }
            }
            inst.renderStereo(bufL, bufR, frames)
            // Mix any overlapping audio clips on this track as well
            mixAudioRegionsIntoBlock(trackSpec.audioRegions, curBeat, beatsPerSample, frames, bufL, bufR, this@AudioClipStore)
            fxChain.forEach { (_, proc) -> proc.processStereo(bufL, bufR, frames) }
            for (i in 0 until frames) {
                outL[rendered + i] = tanh(bufL[i].toDouble()).toFloat()
                outR[rendered + i] = tanh(bufR[i].toDouble()).toFloat()
            }
            rendered += frames
            curBeat = nextBeat
        }

        saveStereoFloatWav(baseName, outL, outR, SAMPLE_RATE, normalizeMode)
    }

    /**
     * Offline Pre-Fader Track Freeze Renderer (1024-frame blocks + automatic up to 4s reverb/release tail capture).
     * Renders ONLY this track (MIDI clips + AuraChords MIDI FX + MPE bends + Instrument + Audio clips + Insert FX)
     * BEFORE track volume/pan/mute/solo/sends into a 32-bit float stereo WAV cached in `filesDir/frozen_tracks/`.
     */
    suspend fun renderFrozenTrackWav(
        trackSpec: TrackGraphSpec,
        graph: AudioGraphSnapshot,
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.Default) {
        try {
            val bpm = graph.bpm.coerceIn(40.0, 240.0)
            val beatsPerSample = bpm / (60.0 * SAMPLE_RATE)

            val maxNoteEnd = trackSpec.notes.maxOfOrNull { it.endBeat } ?: 0.0
            val maxAudioEnd = trackSpec.audioRegions.maxOfOrNull { it.endBeat } ?: 0.0
            val orbitFallbackEnd = if (trackSpec.orbitConfig.enabled) graph.arrangementEndBeat.coerceAtLeast(16.0) else 4.0
            val contentEndBeat = maxOf(maxNoteEnd, maxAudioEnd, orbitFallbackEnd)
            val contentFrames = ((contentEndBeat * 60.0 / bpm) * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE / 2)
            val maxTailFrames = SAMPLE_RATE * 4 // Up to 4 seconds tail capture
            val maxTotalFrames = contentFrames + maxTailFrames

            val blockFrames = 1024
            val tailSilenceThreshold = 0.000316f // -70 dBFS
            val tailQuietRequiredFrames = (SAMPLE_RATE * 0.20f).toInt() // 200 ms continuous silence ends tail early

            val inst = buildConfiguredInstrument(trackSpec, graph.tuningConfig, bpm)
            inst.allNotesOff()
            val midiProc = if (trackSpec.auraChordsConfig.enabled) {
                com.example.plugins.chords.AuraChordsMidiProcessor().apply {
                    updateConfig(trackSpec.auraChordsConfig, null)
                    reset(null)
                }
            } else null
            val orbitProc = if (trackSpec.orbitConfig.enabled) {
                com.example.plugins.orbit.AuraOrbitMidiProcessor().apply {
                    updateConfig(trackSpec.orbitConfig, null)
                    reset(null)
                }
            } else null
            val mpeDriver = TrackMpeDriver()
            val fxChain = trackSpec.effects.filter { it.isEnabled }.map { fx ->
                fx to buildConfiguredEffect(fx, bpm).apply { reset() }
            }

            // Pre-allocate stereo accumulation arrays sized to maxTotalFrames, trimmed to actual renderedFrames at the end
            val outL = FloatArray(maxTotalFrames)
            val outR = FloatArray(maxTotalFrames)
            val bufL = FloatArray(blockFrames)
            val bufR = FloatArray(blockFrames)

            var rendered = 0
            var curBeat = 0.0
            var silentTailFrames = 0
            var lastReportedPct = -1

            while (rendered < maxTotalFrames) {
                val frames = minOf(blockFrames, maxTotalFrames - rendered)
                val nextBeat = curBeat + beatsPerSample * frames

                // Dispatch MIDI events within [curBeat, nextBeat)
                val notes = trackSpec.notes
                for (ni in 0 until notes.size) {
                    val note = notes[ni]
                    if (note.startBeat >= curBeat && note.startBeat < nextBeat) {
                        if (midiProc != null) {
                            midiProc.onNoteOn(note.pitch, note.velocity, inst)
                        } else {
                            inst.noteOn(note.noteId, note.pitch, note.velocity)
                            val curve = note.pitchCurve
                            if (curve != null) {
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
                            mpeDriver.unregisterNote(note.noteId)
                        }
                    }
                }
                orbitProc?.processBlock(
                    blockStartBeat = curBeat,
                    blockEndBeat = nextBeat,
                    bpm = bpm,
                    isPlaying = rendered < contentFrames,
                    inst = inst,
                    downstreamChords = midiProc
                )
                midiProc?.processBlock(curBeat, nextBeat, inst)

                bufL.fill(0f, 0, frames)
                bufR.fill(0f, 0, frames)

                if (mpeDriver.hasActiveCurvedNotes()) {
                    mpeDriver.renderStereoSubBlocked(inst, bufL, bufR, frames, curBeat, nextBeat, bpm)
                } else {
                    inst.renderStereo(bufL, bufR, frames)
                }

                if (trackSpec.audioRegions.isNotEmpty()) {
                    mixAudioRegionsIntoBlock(
                        regions = trackSpec.audioRegions,
                        blockStartBeat = curBeat,
                        beatsPerSample = beatsPerSample,
                        frames = frames,
                        outL = bufL,
                        outR = bufR,
                        clipStore = this@AudioClipStore
                    )
                }

                // Apply track channel format
                when (trackSpec.audioChannelFormat) {
                    com.example.data.AudioChannelFormat.MONO -> {
                        for (i in 0 until frames) {
                            val m = (bufL[i] + bufR[i]) * 0.5f
                            bufL[i] = m; bufR[i] = m
                        }
                    }
                    com.example.data.AudioChannelFormat.LEFT -> {
                        for (i in 0 until frames) bufR[i] = bufL[i]
                    }
                    com.example.data.AudioChannelFormat.RIGHT -> {
                        for (i in 0 until frames) bufL[i] = bufR[i]
                    }
                    com.example.data.AudioChannelFormat.STEREO -> Unit
                }

                // Run ordered insert FX chain (PRE-FADER!)
                for (fi in 0 until fxChain.size) {
                    val proc = fxChain[fi].second
                    proc.setTransport(bpm, curBeat, true)
                    proc.processStereo(bufL, bufR, frames)
                }

                var blockPeak = 0f
                for (i in 0 until frames) {
                    val l = if (bufL[i].isFinite()) bufL[i] else 0f
                    val r = if (bufR[i].isFinite()) bufR[i] else 0f
                    outL[rendered + i] = l
                    outR[rendered + i] = r
                    val a = max(abs(l), abs(r))
                    if (a > blockPeak) blockPeak = a
                }

                rendered += frames
                curBeat = nextBeat

                val pct = ((rendered.toFloat() / maxTotalFrames.toFloat()) * 100f).toInt().coerceIn(0, 99)
                if (pct != lastReportedPct) {
                    lastReportedPct = pct
                    onProgress(pct / 100f)
                }

                // Automatic Tail Capture early termination after content end
                if (rendered >= contentFrames) {
                    if (blockPeak < tailSilenceThreshold) {
                        silentTailFrames += frames
                        if (silentTailFrames >= tailQuietRequiredFrames) {
                            break
                        }
                    } else {
                        silentTailFrames = 0
                    }
                }
            }

            val finalFrames = rendered.coerceAtLeast(SAMPLE_RATE / 4)
            val trimmedL = if (finalFrames == outL.size) outL else outL.copyOf(finalFrames)
            val trimmedR = if (finalFrames == outR.size) outR else outR.copyOf(finalFrames)

            val file = File(frozenTracksDir, "freeze_track_${trackSpec.trackId}_${System.currentTimeMillis()}.wav")
            withContext(Dispatchers.IO) {
                writeStereoFloat32WavFile(file, trimmedL, trimmedR, SAMPLE_RATE)
            }
            val peaks = computePeaks(trimmedL, trimmedR, 64)
            cache[file.absolutePath] = DecodedAudioBuffer(file.absolutePath, SAMPLE_RATE, trimmedL, trimmedR, peaks)
            onProgress(1f)
            Result.success(file.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeStereoFloat32WavFile(file: File, left: FloatArray, right: FloatArray, sampleRate: Int) {
        val frames = minOf(left.size, right.size)
        val dataSize = frames * 8 // 2 channels * 4 bytes (IEEE 754 float32)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(dataSize + 36)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(3) // WAVE_FORMAT_IEEE_FLOAT
            putShort(2) // Stereo
            putInt(sampleRate)
            putInt(sampleRate * 8)
            putShort(8) // Block align
            putShort(32) // 32-bit float
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        FileOutputStream(file).use { fos ->
            fos.write(header)
            val chunkFrames = 2048
            val bb = ByteBuffer.allocate(chunkFrames * 8).order(ByteOrder.LITTLE_ENDIAN)
            var offset = 0
            while (offset < frames) {
                val n = minOf(chunkFrames, frames - offset)
                bb.clear()
                for (i in 0 until n) {
                    bb.putFloat(left[offset + i])
                    bb.putFloat(right[offset + i])
                }
                fos.write(bb.array(), 0, n * 8)
                offset += n
            }
            fos.flush()
        }
    }

    private fun computePeaks(left: FloatArray, right: FloatArray, buckets: Int): FloatArray {
        val peaks = FloatArray(buckets)
        val n = minOf(left.size, right.size)
        if (n == 0) return peaks
        val step = max(1, n / buckets)
        for (b in 0 until buckets) {
            val start = b * step
            val end = minOf(n, start + step)
            var m = 0f
            for (i in start until end) {
                val a = max(abs(left[i]), abs(right[i]))
                if (a > m) m = a
            }
            peaks[b] = m.coerceIn(0f, 1f)
        }
        return peaks
    }

    private fun writeStereoWavFile(file: File, left: FloatArray, right: FloatArray, sampleRate: Int) {
        val frames = minOf(left.size, right.size)
        val dataSize = frames * 4
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(dataSize + 36)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(2)
            putInt(sampleRate)
            putInt(sampleRate * 4)
            putShort(4)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        val pcmBytes = ByteArray(dataSize)
        for (i in 0 until frames) {
            val sL = (left[i].coerceIn(-1f, 1f) * 32767f).toInt()
            val sR = (right[i].coerceIn(-1f, 1f) * 32767f).toInt()
            val base = i * 4
            pcmBytes[base] = (sL and 0xFF).toByte()
            pcmBytes[base + 1] = ((sL shr 8) and 0xFF).toByte()
            pcmBytes[base + 2] = (sR and 0xFF).toByte()
            pcmBytes[base + 3] = ((sR shr 8) and 0xFF).toByte()
        }

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmBytes)
        }
    }
}

/**
 * Shared audio-region PCM mixer used by both real-time AudioEngine and offline Bounce-in-Place.
 */
internal fun mixAudioRegionsIntoBlock(
    regions: List<ScheduledAudioRegion>,
    blockStartBeat: Double,
    beatsPerSample: Double,
    frames: Int,
    outL: FloatArray,
    outR: FloatArray,
    clipStore: AudioClipStore
) {
    if (regions.isEmpty()) return
    val blockEndBeat = blockStartBeat + beatsPerSample * frames
    val secPerBeat = 1.0 / (beatsPerSample * SAMPLE_RATE).coerceAtLeast(1e-6)

    for (reg in regions) {
        if (reg.isMuted || blockEndBeat <= reg.startBeat || blockStartBeat >= reg.endBeat) continue
        val buf = clipStore.getCached(reg.filePath) ?: continue
        if (buf.frameCount == 0) continue

        val linearGain = 10.0.pow(reg.gainDb / 20.0).toFloat().coerceIn(0f, 4f)
        val pitchRatio = 2.0.pow((reg.transpose + reg.fineTuneCents / 100.0) / 12.0) * reg.playbackSpeed.toDouble()
        val regionDurSec = ((reg.endBeat - reg.startBeat) * secPerBeat).coerceAtLeast(0.01)
        val fadeInSec = (reg.fadeInMs / 1000.0).coerceIn(0.0, regionDurSec * 0.5)
        val fadeOutSec = (reg.fadeOutMs / 1000.0).coerceIn(0.0, regionDurSec * 0.5)

        for (i in 0 until frames) {
            val beatNow = blockStartBeat + i * beatsPerSample
            if (beatNow < reg.startBeat || beatNow >= reg.endBeat) continue

            val localBeat = (beatNow - reg.startBeat) % reg.loopLengthBeats.coerceAtLeast(0.25)
            val localSec = localBeat * secPerBeat
            val totalElapsedSec = (beatNow - reg.startBeat) * secPerBeat

            var samplePos = (localSec * buf.sampleRate * pitchRatio)
            if (reg.isReversed) {
                samplePos = (buf.frameCount - 1) - samplePos
            }
            val idx = samplePos.toInt()
            if (idx !in 0 until buf.frameCount) continue

            var env = linearGain
            if (fadeInSec > 0.001 && totalElapsedSec < fadeInSec) {
                val t = (totalElapsedSec / fadeInSec).toFloat().coerceIn(0f, 1f)
                env *= applyFadeCurve(t, reg.fadeInCurve)
            }
            val remainingSec = regionDurSec - totalElapsedSec
            if (fadeOutSec > 0.001 && remainingSec < fadeOutSec) {
                val t = (remainingSec / fadeOutSec).toFloat().coerceIn(0f, 1f)
                env *= applyFadeCurve(t, reg.fadeOutCurve)
            }

            outL[i] += buf.left[idx] * env
            outR[i] += buf.right[idx] * env
        }
    }
}

private fun applyFadeCurve(t: Float, curve: Int): Float {
    val c = (curve / 100f).coerceIn(-1f, 1f)
    return when {
        c > 0.05f -> t.pow(1f + c * 2f)
        c < -0.05f -> 1f - (1f - t).pow(1f - c * 2f)
        else -> t
    }
}

internal fun buildConfiguredInstrument(
    track: TrackGraphSpec,
    tuningConfig: ProjectTuningConfig = ProjectTuningConfig(),
    bpm: Double = 120.0
): AuraInstrumentInstance {
    val inst = AuraPluginRegistry.createInstrument(track.instrumentPluginId, SAMPLE_RATE.toFloat())
    inst.setBpm(bpm)
    if (!track.instrumentLibraryPath.isNullOrBlank()) {
        val (bank, preset) = com.example.plugins.sampler.SamplerPresetRef.parseBankPreset(track.instrumentPresetId)
        inst.loadLibraryAssetSync(track.instrumentLibraryPath, bank, preset)
    }
    for ((pId, pVal) in track.instrumentParams) {
        inst.setParameter(pId, pVal)
    }
    inst.setTuningOffsetCents(tuningConfig.tuneCents.toFloat())
    return inst
}

internal fun buildConfiguredEffect(fx: InsertFxSpec, bpm: Double): AuraEffectInstance {
    val proc = AuraPluginRegistry.createEffect(fx.pluginId, SAMPLE_RATE.toFloat())
    proc.setBpm(bpm)
    if (fx.params.isNotEmpty()) {
        for ((pId, pVal) in fx.params) {
            proc.setParameter(pId, pVal)
        }
    } else {
        proc.setParameter("param1", fx.param1)
        proc.setParameter("param2", fx.param2)
        proc.setParameter("param3", fx.param3)
    }
    if (proc is StudioEffectAdapterInstance) {
        proc.setExtendedConfig(fx.extConfig)
    }
    return proc
}
