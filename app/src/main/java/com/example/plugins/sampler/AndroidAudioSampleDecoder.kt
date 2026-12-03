package com.example.plugins.sampler

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Android SDK (`MediaExtractor` + `MediaCodec` + custom [MediaDataSource]) audio decoder
 * for AuraSampler:
 * 1. Decodes `.flac` and `.ogg` samples inside SFZ v2 libraries:
 *    - Short samples (<= [DfdSampleSource.DEFAULT_PRELOAD_FRAMES]) stay directly in RAM.
 *    - Long samples stream decoded 16-bit PCM into a bounded WAV cache file in [SamplerDfdDiskCache]
 *      while retaining only the preload head in RAM, then bind to [DfdSampleSource] (zero OOM!).
 * 2. Decodes embedded Ogg Vorbis streams inside SoundFont 3.0 (`.sf3`) files directly from
 *    byte slice `[smplOffset + dwStart, smplOffset + dwEnd]` via [SliceMediaDataSource] with
 *    ZERO temporary files!
 *
 * Strictly closes all `MediaCodec`, `MediaExtractor`, `MediaDataSource`, and file handles in `finally`.
 */
object AndroidAudioSampleDecoder {

    /**
     * Decoded PCM result from an SF3 Ogg Vorbis slice or short compressed file.
     */
    class DecodedPcm(
        val dataL: ShortArray,
        val dataR: ShortArray?,
        val sampleRate: Int
    )

    /**
     * Optional test hook allowing pure-JVM unit tests (where Android `MediaCodec` is unavailable)
     * to verify `.sf3` RIFF/shdr slicing, 0-based loop math, stereo pairing, and LRU caching end-to-end.
     */
    @Volatile
    internal var testOggSliceDecoder: ((File, Long, Long, Int) -> DecodedPcm?)? = null

    /**
     * Custom [MediaDataSource] exposing a bounded byte slice `[sliceOffset, sliceOffset + sliceLength)`
     * of a `.sf3` file directly to Android's `MediaExtractor` without copying to a temp file.
     */
    private class SliceMediaDataSource(
        private val file: File,
        private val sliceOffset: Long,
        private val sliceLength: Long
    ) : MediaDataSource() {

        private var raf: RandomAccessFile? = RandomAccessFile(file, "r")
        private var closed = false

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (closed || position < 0L || position >= sliceLength) return -1
            val r = raf ?: return -1
            val remaining = sliceLength - position
            val toRead = minOf(size.toLong(), remaining).toInt()
            if (toRead <= 0) return -1
            r.seek(sliceOffset + position)
            return r.read(buffer, offset, toRead)
        }

        @Synchronized
        override fun getSize(): Long = sliceLength

        @Synchronized
        override fun close() {
            if (!closed) {
                closed = true
                try {
                    raf?.close()
                } catch (_: Throwable) {
                } finally {
                    raf = null
                }
            }
        }
    }

    /**
     * Decodes an embedded Ogg Vorbis slice inside an `.sf3` file using [SliceMediaDataSource]
     * + `MediaExtractor` + `MediaCodec`.
     */
    fun decodeOggVorbisSlice(
        sf3File: File,
        sliceOffsetBytes: Long,
        sliceLengthBytes: Long,
        fallbackSampleRate: Int = 44100,
        maxFrames: Int = 768_000
    ): DecodedPcm? {
        if (sliceLengthBytes <= 4L || sliceOffsetBytes < 0L) return null
        testOggSliceDecoder?.let { hook ->
            return hook(sf3File, sliceOffsetBytes, sliceLengthBytes, fallbackSampleRate)
        }
        val dataSource = SliceMediaDataSource(sf3File, sliceOffsetBytes, sliceLengthBytes)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(dataSource)
            val trackIdx = selectFirstAudioTrack(extractor)
            if (trackIdx < 0) return null
            extractor.selectTrack(trackIdx)
            val format = extractor.getTrackFormat(trackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val initChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else {
                1
            }
            val initSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                fallbackSampleRate.coerceAtLeast(8000)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            return drainDecoderToRam(
                extractor = extractor,
                codec = codec,
                initialChannels = initChannels,
                initialSampleRate = initSampleRate,
                maxFrames = maxFrames
            )
        } catch (_: Throwable) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
            try { dataSource.close() } catch (_: Throwable) {}
        }
    }

    /**
     * Decodes a `.flac` or `.ogg` file for SFZ v2 playback:
     * - If already cached in [SamplerDfdDiskCache], immediately opens it via [WavSampleDecoder.decodeForSampler].
     * - If short (<= [preloadFrames]), returns compact RAM [SampleBuffer].
     * - If long (> [preloadFrames]), writes decoded 16-bit PCM into [SamplerDfdDiskCache] and returns
     *   a DFD-backed [SampleBuffer] (head in RAM + disk streaming) to prevent OOM!
     */
    fun decodeCompressedFileForSampler(
        file: File,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!file.exists() || !file.isFile || file.length() < 16L) return null

        // 1. Check disk cache first (instant reload of previously decoded long FLAC/OGG!)
        val cachedWav = SamplerDfdDiskCache.cacheWavFileFor(file)
        if (cachedWav.exists() && cachedWav.length() > 44L) {
            SamplerDfdDiskCache.touchAndEnforceBudget(cachedWav)
            WavSampleDecoder.decodeForSampler(cachedWav, preloadFrames)?.let { return it }
            // Corrupted cache entry -> delete and re-decode
            try { cachedWav.delete() } catch (_: Throwable) {}
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val trackIdx = selectFirstAudioTrack(extractor)
            if (trackIdx < 0) return null
            extractor.selectTrack(trackIdx)
            val format = extractor.getTrackFormat(trackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val initChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else {
                1
            }
            val initSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else {
                44100
            }
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val estFrames = if (durationUs > 0L) ((durationUs * initSampleRate) / 1_000_000L) else 0L

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            // Fast path: known short sample -> decode straight into RAM without touching disk cache
            if (estFrames in 1L..preloadFrames.toLong()) {
                val pcm = drainDecoderToRam(
                    extractor = extractor,
                    codec = codec,
                    initialChannels = initChannels,
                    initialSampleRate = initSampleRate,
                    maxFrames = preloadFrames * 2
                ) ?: return null
                return SampleBuffer(pcm.dataL, pcm.dataR, pcm.sampleRate)
            }

            // Streaming decode path: capture first `preloadFrames` in RAM; if audio exceeds `preloadFrames`,
            // spill seamlessly to a 16-bit WAV in `SamplerDfdDiskCache` for zero-OOM DFD streaming!
            return drainDecoderWithDfdSpill(
                extractor = extractor,
                codec = codec,
                initialChannels = initChannels,
                initialSampleRate = initSampleRate,
                preloadFrames = preloadFrames,
                targetCacheWav = cachedWav
            )
        } catch (_: Throwable) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    private fun selectFirstAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    private fun drainDecoderToRam(
        extractor: MediaExtractor,
        codec: MediaCodec,
        initialChannels: Int,
        initialSampleRate: Int,
        maxFrames: Int
    ): DecodedPcm? {
        var channels = initialChannels
        var sampleRate = initialSampleRate
        var cap = 16384.coerceAtMost(maxFrames)
        var outL = ShortArray(cap)
        var outR: ShortArray? = if (channels >= 2) ShortArray(cap) else null
        var framePos = 0

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var idleRounds = 0

        while (!outputDone && framePos < maxFrames && idleRounds < 200) {
            if (!inputDone) {
                val inIdx = codec.dequeueInputBuffer(5000L)
                if (inIdx >= 0) {
                    val inBuf = codec.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }
            }

            val outIdx = codec.dequeueOutputBuffer(info, 5000L)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val of = codec.outputFormat
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                        if (channels >= 2 && outR == null) {
                            outR = ShortArray(outL.size)
                        }
                    }
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                    }
                }

                outIdx >= 0 -> {
                    idleRounds = 0
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        val framesInBuf = totalShorts / channels.coerceAtLeast(1)
                        val framesToCopy = minOf(framesInBuf, maxFrames - framePos)
                        if (framePos + framesToCopy > cap) {
                            val newCap = maxOf(cap * 2, framePos + framesToCopy).coerceAtMost(maxFrames)
                            outL = outL.copyOf(newCap)
                            outR = outR?.copyOf(newCap)
                            cap = newCap
                        }
                        if (channels >= 2) {
                            val rArr = outR ?: ShortArray(cap).also { outR = it }
                            for (f in 0 until framesToCopy) {
                                outL[framePos + f] = shortBuf.get()
                                rArr[framePos + f] = shortBuf.get()
                            }
                        } else {
                            shortBuf.get(outL, framePos, framesToCopy)
                        }
                        framePos += framesToCopy
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }

                else -> idleRounds++
            }
        }

        if (framePos <= 0) return null
        val finalL = if (framePos == outL.size) outL else outL.copyOf(framePos)
        val finalR = outR?.let { if (framePos == it.size) it else it.copyOf(framePos) }
        return DecodedPcm(finalL, finalR, sampleRate)
    }

    private fun drainDecoderWithDfdSpill(
        extractor: MediaExtractor,
        codec: MediaCodec,
        initialChannels: Int,
        initialSampleRate: Int,
        preloadFrames: Int,
        targetCacheWav: File
    ): SampleBuffer? {
        var channels = initialChannels
        var sampleRate = initialSampleRate
        val headL = ShortArray(preloadFrames)
        var headR: ShortArray? = if (channels >= 2) ShortArray(preloadFrames) else null
        var totalFrames = 0

        val tmpFile = File(targetCacheWav.parentFile, "${targetCacheWav.name}.tmp")
        var bos: BufferedOutputStream? = null
        var spilledToDisk = false
        val ioChunk = ByteArray(16384)
        val maxTotalFrames = 48000 * 60 // 60s safety cap per single sample

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var idleRounds = 0

        try {
            while (!outputDone && totalFrames < maxTotalFrames && idleRounds < 200) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                            if (channels >= 2 && headR == null) {
                                headR = ShortArray(preloadFrames)
                            }
                        }
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                    }

                    outIdx >= 0 -> {
                        idleRounds = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val framesInBuf = (shortBuf.remaining() / channels.coerceAtLeast(1))
                                .coerceAtMost(maxTotalFrames - totalFrames)

                            // If this chunk crosses `preloadFrames`, open disk cache WAV & flush preload head first
                            if (!spilledToDisk && totalFrames + framesInBuf > preloadFrames) {
                                spilledToDisk = true
                                tmpFile.parentFile?.mkdirs()
                                bos = BufferedOutputStream(FileOutputStream(tmpFile), 32768)
                                // Write 44-byte placeholder WAV header (patched cleanly after close)
                                bos.write(ByteArray(44))
                                writeShortsAsPcm16(bos, headL, headR, totalFrames, channels, ioChunk)
                            }

                            var bPos = 0
                            for (f in 0 until framesInBuf) {
                                val sL = shortBuf.get()
                                val sR = if (channels >= 2) shortBuf.get() else sL
                                val idx = totalFrames + f
                                if (idx < preloadFrames) {
                                    headL[idx] = sL
                                    headR?.set(idx, sR)
                                }
                                if (spilledToDisk && bos != null) {
                                    ioChunk[bPos++] = (sL.toInt() and 0xFF).toByte()
                                    ioChunk[bPos++] = ((sL.toInt() shr 8) and 0xFF).toByte()
                                    if (channels >= 2) {
                                        ioChunk[bPos++] = (sR.toInt() and 0xFF).toByte()
                                        ioChunk[bPos++] = ((sR.toInt() shr 8) and 0xFF).toByte()
                                    }
                                    if (bPos >= ioChunk.size - 8) {
                                        bos.write(ioChunk, 0, bPos)
                                        bPos = 0
                                    }
                                }
                            }
                            if (spilledToDisk && bos != null && bPos > 0) {
                                bos.write(ioChunk, 0, bPos)
                            }
                            totalFrames += framesInBuf
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }

                    else -> idleRounds++
                }
            }

            if (totalFrames <= 0) {
                try { bos?.close() } catch (_: Throwable) {}
                try { tmpFile.delete() } catch (_: Throwable) {}
                return null
            }

            if (!spilledToDisk) {
                val finalL = if (totalFrames == headL.size) headL else headL.copyOf(totalFrames)
                val finalR = headR?.let { if (totalFrames == it.size) it else it.copyOf(totalFrames) }
                return SampleBuffer(finalL, finalR, sampleRate)
            }

            bos?.flush()
            bos?.close()
            bos = null

            // Patch exact WAV header in place & atomically rename into cache
            patchWavHeader(tmpFile, totalFrames, channels, sampleRate)
            if (targetCacheWav.exists()) targetCacheWav.delete()
            val finalFile = if (tmpFile.renameTo(targetCacheWav)) targetCacheWav else tmpFile
            SamplerDfdDiskCache.touchAndEnforceBudget(finalFile)

            val dfd = DfdSampleSource(
                sourceFile = finalFile,
                dataOffsetBytes = 44L,
                totalFrames = totalFrames,
                numChannels = channels,
                bitsPerSample = 16,
                isFloat = false,
                preloadFrames = preloadFrames
            )
            return SampleBuffer(
                dataL = headL,
                dataR = headR,
                sampleRate = sampleRate,
                dfdSource = dfd
            )
        } catch (_: Throwable) {
            try { bos?.close() } catch (_: Throwable) {}
            try { tmpFile.delete() } catch (_: Throwable) {}
            return null
        } finally {
            try { bos?.close() } catch (_: Throwable) {}
        }
    }

    private fun writeShortsAsPcm16(
        bos: BufferedOutputStream,
        dataL: ShortArray,
        dataR: ShortArray?,
        count: Int,
        channels: Int,
        scratch: ByteArray
    ) {
        var bPos = 0
        for (i in 0 until count) {
            val l = dataL[i].toInt()
            scratch[bPos++] = (l and 0xFF).toByte()
            scratch[bPos++] = ((l shr 8) and 0xFF).toByte()
            if (channels >= 2) {
                val r = (dataR?.get(i) ?: dataL[i]).toInt()
                scratch[bPos++] = (r and 0xFF).toByte()
                scratch[bPos++] = ((r shr 8) and 0xFF).toByte()
            }
            if (bPos >= scratch.size - 8) {
                bos.write(scratch, 0, bPos)
                bPos = 0
            }
        }
        if (bPos > 0) bos.write(scratch, 0, bPos)
    }

    private fun patchWavHeader(file: File, totalFrames: Int, channels: Int, sampleRate: Int) {
        val dataBytes = totalFrames * channels * 2
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * channels * 2)
        bb.putShort((channels * 2).toShort())
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            raf.write(bb.array())
        }
    }
}
