package com.example.plugins.sampler.kontakt

import android.content.Context
import android.net.Uri
import com.example.plugins.sampler.DfdSampleSource
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SamplerDfdDiskCache
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Native Instruments Compressed Wave (`.ncw`) decoder built strictly per `KONTAKT_SPEC.md`.
 *
 * Supports:
 * - Standalone [File], [InputStream], Android SAF [Uri], [ByteArray], and [FileChannel] / file slices
 *   (`(containerFile, sliceOffset, sliceLength)`) for zero-copy monolith reading.
 * - Kontakt 4 (`0x0130`) and Kontakt 5+ (`0x0131`) headers, 1–2 channels, 8/16/24/32-bit integer PCM
 *   and 32-bit IEEE 754 float (`FLAG_IEEE_FLOAT`), plus Mid/Side stereo (`FLAG_MID_SIDE`).
 * - All 3 block modes: delta (`bits > 0`), truncated (`bits < 0`), and raw PCM (`bits == 0`).
 * - Strict bounds checking on every header, offset table entry, and block so corrupted files never crash.
 * - OOM-proof DFD integration: short samples decode directly in RAM; long samples stream one 512-frame
 *   block at a time into a hashed WAV cache file in [SamplerDfdDiskCache] and return a DFD [SampleBuffer].
 */
object NcwDecoder {

    const val FILE_MAGIC: Int = 0xD69EA801.toInt()
    const val BLOCK_MAGIC: Int = 0x3E9A0C16
    const val HEADER_SIZE: Int = 120 // 0x78
    const val BLOCK_FRAMES: Int = 512
    const val FLAG_MID_SIDE: Int = 0x01
    const val FLAG_IEEE_FLOAT: Int = 0x02

    private const val MAX_SAMPLE_FRAMES: Int = 48000 * 120 // 2 minutes @ 48 kHz safety cap
    private const val MAX_BLOCK_BYTES: Int = 4 * 1024 * 1024

    data class NcwHeader(
        val version: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val sampleRate: Int,
        val numberOfSamples: Int,
        val offsetBlockAddress: Int,
        val offsetBlockData: Int,
        val totalBlocksSize: Int
    ) {
        val offsetTableCount: Int
            get() = ((offsetBlockData - offsetBlockAddress) / 4).coerceAtLeast(0)
        val blockCount: Int
            get() = (offsetTableCount - 1).coerceAtLeast(0)
    }

    data class DecodedFloatAudio(
        val left: FloatArray,
        val right: FloatArray?,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val totalFrames: Int
    )

    private interface RandomSliceReader : AutoCloseable {
        val length: Long
        fun readAt(offset: Long, dst: ByteArray, dstOffset: Int = 0, len: Int = dst.size): Int
    }

    private class ByteArraySliceReader(
        private val data: ByteArray,
        private val baseOffset: Int,
        private val sliceLength: Int
    ) : RandomSliceReader {
        override val length: Long get() = sliceLength.toLong()
        override fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, len: Int): Int {
            if (offset < 0L || offset >= sliceLength) return 0
            val avail = minOf(len.toLong(), sliceLength - offset).toInt()
            if (avail <= 0) return 0
            System.arraycopy(data, baseOffset + offset.toInt(), dst, dstOffset, avail)
            return avail
        }
        override fun close() = Unit
    }

    private class FileChannelSliceReader(
        private val raf: RandomAccessFile?,
        private val channel: FileChannel,
        private val baseOffset: Long,
        private val sliceLength: Long,
        private val closeChannel: Boolean
    ) : RandomSliceReader {
        override val length: Long get() = sliceLength
        override fun readAt(offset: Long, dst: ByteArray, dstOffset: Int, len: Int): Int {
            if (offset < 0L || offset >= sliceLength) return 0
            val toRead = minOf(len.toLong(), sliceLength - offset).toInt()
            if (toRead <= 0) return 0
            val bb = ByteBuffer.wrap(dst, dstOffset, toRead)
            var pos = baseOffset + offset
            var total = 0
            while (total < toRead) {
                val r = channel.read(bb, pos)
                if (r <= 0) break
                total += r
                pos += r
            }
            return total
        }
        override fun close() {
            if (closeChannel) {
                try { channel.close() } catch (_: Throwable) {}
                try { raf?.close() } catch (_: Throwable) {}
            }
        }
    }

    /** Quick magic-byte check on raw bytes or file header. */
    fun isNcwHeader(bytes: ByteArray, offset: Int = 0): Boolean {
        if (bytes.size - offset < 4) return false
        return readInt32LE(bytes, offset) == FILE_MAGIC
    }

    /** Decodes a standalone `.ncw` file into a DFD-aware [SampleBuffer]. */
    fun decodeForSampler(
        file: File,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!file.isFile || file.length() < HEADER_SIZE) return null
        val cacheKey = "ncw_file|${file.absolutePath}|${file.lastModified()}|${file.length()}"
        return try {
            val raf = RandomAccessFile(file, "r")
            FileChannelSliceReader(raf, raf.channel, 0L, file.length(), closeChannel = true).use { reader ->
                decodeReaderForSampler(reader, cacheKey, preloadFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes an `.ncw` byte slice inside a monolith container file without reading the whole monolith into RAM. */
    fun decodeSliceForSampler(
        containerFile: File,
        sliceOffset: Long,
        sliceLength: Long,
        cacheTag: String = "",
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!containerFile.isFile || sliceOffset < 0L || sliceLength < HEADER_SIZE) return null
        val safeLen = minOf(sliceLength, (containerFile.length() - sliceOffset).coerceAtLeast(0L))
        if (safeLen < HEADER_SIZE) return null
        val cacheKey = "ncw_slice|${containerFile.absolutePath}|${containerFile.lastModified()}|$sliceOffset|$safeLen|$cacheTag"
        return try {
            val raf = RandomAccessFile(containerFile, "r")
            FileChannelSliceReader(raf, raf.channel, sliceOffset, safeLen, closeChannel = true).use { reader ->
                decodeReaderForSampler(reader, cacheKey, preloadFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes an `.ncw` directly from a caller-owned [FileChannel] slice (does not close [channel]). */
    fun decodeChannelSliceForSampler(
        channel: FileChannel,
        sliceOffset: Long,
        sliceLength: Long,
        cacheKey: String,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (sliceOffset < 0L || sliceLength < HEADER_SIZE) return null
        return try {
            FileChannelSliceReader(null, channel, sliceOffset, sliceLength, closeChannel = false).use { reader ->
                decodeReaderForSampler(reader, cacheKey, preloadFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes an `.ncw` from Android SAF [Uri] (closes stream safely). */
    fun decodeUriForSampler(
        context: Context,
        uri: Uri,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                decodeStreamForSampler(input, "ncw_uri|$uri", preloadFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes an `.ncw` from an [InputStream] into a [SampleBuffer]. */
    fun decodeStreamForSampler(
        input: InputStream,
        cacheKey: String,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        return try {
            val bytes = input.readBytes()
            decodeBytesForSampler(bytes, 0, bytes.size, cacheKey, preloadFrames)
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes an `.ncw` from a [ByteArray] slice into a [SampleBuffer]. */
    fun decodeBytesForSampler(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
        cacheKey: String = "",
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (offset < 0 || length < HEADER_SIZE || offset + length > bytes.size) return null
        return try {
            val effectiveKey = cacheKey.ifBlank { "ncw_mem|${bytes.size}|$offset|$length|${readInt32LE(bytes, offset + 16)}" }
            ByteArraySliceReader(bytes, offset, length).use { reader ->
                decodeReaderForSampler(reader, effectiveKey, preloadFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Decodes a short `.ncw` into normalized `-1f..+1f` [FloatArray] channels in RAM.
     */
    fun decodeToFloatArrays(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset
    ): DecodedFloatAudio? {
        if (offset < 0 || length < HEADER_SIZE || offset + length > bytes.size) return null
        return try {
            ByteArraySliceReader(bytes, offset, length).use { reader ->
                val header = parseHeader(reader) ?: return null
                val offsets = readBlockOffsets(reader, header) ?: return null
                val totalFrames = header.numberOfSamples.coerceIn(0, MAX_SAMPLE_FRAMES)
                if (totalFrames <= 0) return null

                val outL = FloatArray(totalFrames)
                val outR = if (header.channels == 2) FloatArray(totalFrames) else null
                val blockScratch = BlockScratch(header.channels)
                val scaleToFloat = pcmScaleToFloat(header.bitsPerSample)

                val numBlocks = offsets.size - 1
                var decodedBlocks = 0
                for (b in 0 until numBlocks) {
                    val frameStart = b * BLOCK_FRAMES
                    if (frameStart >= totalFrames) break
                    val validFrames = minOf(BLOCK_FRAMES, totalFrames - frameStart)
                    val relStart = offsets[b]
                    val relEnd = offsets[b + 1]
                    val blockSize = (relEnd - relStart).toInt()
                    val decoded = decodeBlock(
                        reader = reader,
                        blockAbsOffset = header.offsetBlockData.toLong() + relStart,
                        blockSize = blockSize,
                        header = header,
                        scratch = blockScratch
                    )
                    if (!decoded) {
                        // Corrupt block -> leave zeroed safely and continue
                        continue
                    }
                    decodedBlocks++
                    if (blockScratch.isFloatBlock) {
                        for (i in 0 until validFrames) {
                            outL[frameStart + i] = blockScratch.floatCh[0][i].coerceIn(-4f, 4f)
                            if (outR != null) {
                                outR[frameStart + i] = blockScratch.floatCh[1][i].coerceIn(-4f, 4f)
                            }
                        }
                    } else {
                        for (i in 0 until validFrames) {
                            outL[frameStart + i] = (blockScratch.intCh[0][i] * scaleToFloat).coerceIn(-1f, 1f)
                            if (outR != null) {
                                outR[frameStart + i] = (blockScratch.intCh[1][i] * scaleToFloat).coerceIn(-1f, 1f)
                            }
                        }
                    }
                }
                if (decodedBlocks == 0) return null
                DecodedFloatAudio(outL, outR, header.sampleRate, header.bitsPerSample, totalFrames)
            }
        } catch (_: Throwable) {
            null
        }
    }

    // =========================================================================
    // STREAMING DFD DECODER CORE
    // =========================================================================

    private fun decodeReaderForSampler(
        reader: RandomSliceReader,
        cacheKey: String,
        preloadFrames: Int
    ): SampleBuffer? {
        val header = parseHeader(reader) ?: return null
        val totalFrames = header.numberOfSamples.coerceIn(0, MAX_SAMPLE_FRAMES)
        if (totalFrames <= 0) return null

        val useDfd = preloadFrames > 0 && totalFrames > preloadFrames
        if (useDfd) {
            // Reuse cached decoded WAV if already present on disk!
            val cachedWav = cacheWavFileForKey(cacheKey)
            if (cachedWav.isFile && cachedWav.length() >= 44L + totalFrames.toLong() * header.channels * 2L) {
                SamplerDfdDiskCache.touchAndEnforceBudget(cachedWav)
                val preload = readWavPreloadShorts(cachedWav, header.channels, preloadFrames)
                if (preload != null) {
                    val dfd = DfdSampleSource(
                        sourceFile = cachedWav,
                        dataOffsetBytes = 44L,
                        totalFrames = totalFrames,
                        numChannels = header.channels,
                        bitsPerSample = 16,
                        isFloat = false,
                        preloadFrames = preload.first.size
                    )
                    return SampleBuffer(
                        dataL = preload.first,
                        dataR = preload.second,
                        sampleRate = header.sampleRate,
                        dfdSource = dfd
                    )
                }
            }
            return streamDecodeToCachedWavAndDfd(reader, header, totalFrames, preloadFrames, cachedWav)
        }

        // Short sample -> decode directly into RAM SampleBuffer
        val offsets = readBlockOffsets(reader, header) ?: return null
        val outL = ShortArray(totalFrames)
        val outR = if (header.channels == 2) ShortArray(totalFrames) else null
        val scratch = BlockScratch(header.channels)
        val numBlocks = offsets.size - 1

        for (b in 0 until numBlocks) {
            val frameStart = b * BLOCK_FRAMES
            if (frameStart >= totalFrames) break
            val validFrames = minOf(BLOCK_FRAMES, totalFrames - frameStart)
            val blockSize = (offsets[b + 1] - offsets[b]).toInt()
            if (!decodeBlock(reader, header.offsetBlockData.toLong() + offsets[b], blockSize, header, scratch)) {
                continue
            }
            writeBlockToShorts(scratch, header.bitsPerSample, validFrames, outL, outR, frameStart)
        }

        return SampleBuffer(
            dataL = outL,
            dataR = outR,
            sampleRate = header.sampleRate
        )
    }

    /**
     * Streams NCW blocks ONE 512-frame block at a time directly into a 16-bit PCM WAV cache file
     * while capturing the first [preloadFrames] in RAM for zero-latency attack. Peak RAM is tiny!
     */
    private fun streamDecodeToCachedWavAndDfd(
        reader: RandomSliceReader,
        header: NcwHeader,
        totalFrames: Int,
        preloadFrames: Int,
        targetWav: File
    ): SampleBuffer? {
        val offsets = readBlockOffsets(reader, header) ?: return null
        targetWav.parentFile?.mkdirs()
        val tmpWav = File(targetWav.parentFile, "${targetWav.name}.tmp")

        val channels = header.channels
        val preloadL = ShortArray(preloadFrames)
        val preloadR = if (channels == 2) ShortArray(preloadFrames) else null
        val blockL = ShortArray(BLOCK_FRAMES)
        val blockR = if (channels == 2) ShortArray(BLOCK_FRAMES) else null
        val pcmChunkBytes = ByteArray(BLOCK_FRAMES * channels * 2)
        val scratch = BlockScratch(channels)

        val dataByteCount = totalFrames.toLong() * channels * 2L
        var framesWritten = 0

        try {
            BufferedOutputStream(FileOutputStream(tmpWav), 32768).use { bos ->
                bos.write(buildPcm16WavHeader(header.sampleRate, channels, dataByteCount.toInt()))

                val numBlocks = offsets.size - 1
                for (b in 0 until numBlocks) {
                    val frameStart = b * BLOCK_FRAMES
                    if (frameStart >= totalFrames) break
                    val validFrames = minOf(BLOCK_FRAMES, totalFrames - frameStart)
                    val blockSize = (offsets[b + 1] - offsets[b]).toInt()

                    val ok = decodeBlock(
                        reader = reader,
                        blockAbsOffset = header.offsetBlockData.toLong() + offsets[b],
                        blockSize = blockSize,
                        header = header,
                        scratch = scratch
                    )
                    if (ok) {
                        writeBlockToShorts(scratch, header.bitsPerSample, validFrames, blockL, blockR, 0)
                    } else {
                        blockL.fill(0, 0, validFrames)
                        blockR?.fill(0, 0, validFrames)
                    }

                    // Copy into RAM preload window if within [0, preloadFrames)
                    if (frameStart < preloadFrames) {
                        val copyCount = minOf(validFrames, preloadFrames - frameStart)
                        System.arraycopy(blockL, 0, preloadL, frameStart, copyCount)
                        if (preloadR != null && blockR != null) {
                            System.arraycopy(blockR, 0, preloadR, frameStart, copyCount)
                        }
                    }

                    // Serialize interleaved 16-bit LE PCM to disk
                    var p = 0
                    for (i in 0 until validFrames) {
                        val sL = blockL[i].toInt()
                        pcmChunkBytes[p++] = (sL and 0xFF).toByte()
                        pcmChunkBytes[p++] = ((sL ushr 8) and 0xFF).toByte()
                        if (blockR != null) {
                            val sR = blockR[i].toInt()
                            pcmChunkBytes[p++] = (sR and 0xFF).toByte()
                            pcmChunkBytes[p++] = ((sR ushr 8) and 0xFF).toByte()
                        }
                    }
                    bos.write(pcmChunkBytes, 0, p)
                    framesWritten += validFrames
                }

                // Pad any remaining frames if offset table ended early
                while (framesWritten < totalFrames) {
                    val padFrames = minOf(BLOCK_FRAMES, totalFrames - framesWritten)
                    val padBytes = padFrames * channels * 2
                    pcmChunkBytes.fill(0, 0, padBytes)
                    bos.write(pcmChunkBytes, 0, padBytes)
                    framesWritten += padFrames
                }
            }

            if (targetWav.exists()) targetWav.delete()
            if (!tmpWav.renameTo(targetWav)) {
                tmpWav.copyTo(targetWav, overwrite = true)
                tmpWav.delete()
            }
            SamplerDfdDiskCache.touchAndEnforceBudget(targetWav)

            val dfd = DfdSampleSource(
                sourceFile = targetWav,
                dataOffsetBytes = 44L,
                totalFrames = totalFrames,
                numChannels = channels,
                bitsPerSample = 16,
                isFloat = false,
                preloadFrames = preloadFrames
            )
            return SampleBuffer(
                dataL = preloadL,
                dataR = preloadR,
                sampleRate = header.sampleRate,
                dfdSource = dfd
            )
        } catch (_: Throwable) {
            try { tmpWav.delete() } catch (_: Throwable) {}
            return null
        }
    }

    // =========================================================================
    // HEADER, OFFSET TABLE & BIT-UNPACKING BLOCK DECODER
    // =========================================================================

    private fun parseHeader(reader: RandomSliceReader): NcwHeader? {
        if (reader.length < HEADER_SIZE) return null
        val hdr = ByteArray(32)
        if (reader.readAt(0L, hdr, 0, 32) != 32) return null

        val magic = readInt32LE(hdr, 0)
        if (magic != FILE_MAGIC) return null

        val version = readInt32LE(hdr, 4)
        val channels = readUInt16LE(hdr, 8)
        val bitsPerSample = readUInt16LE(hdr, 10)
        val sampleRate = readInt32LE(hdr, 12)
        val numberOfSamples = readInt32LE(hdr, 16)
        val offsetBlockAddress = readInt32LE(hdr, 20)
        val offsetBlockData = readInt32LE(hdr, 24)
        val totalBlocksSize = readInt32LE(hdr, 28)

        if (channels !in 1..2) return null
        if (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) return null
        if (sampleRate !in 4000..384000) return null
        if (numberOfSamples <= 0 || numberOfSamples > MAX_SAMPLE_FRAMES) return null
        if (offsetBlockAddress < 32 || offsetBlockData <= offsetBlockAddress) return null
        if (offsetBlockData.toLong() >= reader.length) return null

        return NcwHeader(
            version = version,
            channels = channels,
            bitsPerSample = bitsPerSample,
            sampleRate = sampleRate,
            numberOfSamples = numberOfSamples,
            offsetBlockAddress = offsetBlockAddress,
            offsetBlockData = offsetBlockData,
            totalBlocksSize = totalBlocksSize
        )
    }

    private fun readBlockOffsets(reader: RandomSliceReader, header: NcwHeader): LongArray? {
        val count = header.offsetTableCount
        if (count < 2 || count > 2_000_000) return null
        val byteLen = count * 4
        if (header.offsetBlockAddress.toLong() + byteLen > reader.length) return null
        val raw = ByteArray(byteLen)
        if (reader.readAt(header.offsetBlockAddress.toLong(), raw, 0, byteLen) != byteLen) return null

        val offsets = LongArray(count)
        for (i in 0 until count) {
            offsets[i] = readInt32LE(raw, i * 4).toLong() and 0xFFFFFFFFL
        }
        if (offsets[0] != 0L) return null
        for (i in 1 until count) {
            if (offsets[i] < offsets[i - 1]) return null
        }
        return offsets
    }

    private class BlockScratch(channels: Int) {
        val intCh = Array(channels) { IntArray(BLOCK_FRAMES) }
        val floatCh = Array(channels) { FloatArray(BLOCK_FRAMES) }
        val deltas = IntArray(BLOCK_FRAMES)
        var rawBlockBuf = ByteArray(8192)
        var isFloatBlock = false
    }

    private fun decodeBlock(
        reader: RandomSliceReader,
        blockAbsOffset: Long,
        blockSize: Int,
        header: NcwHeader,
        scratch: BlockScratch
    ): Boolean {
        if (blockSize < 16 * header.channels || blockSize > MAX_BLOCK_BYTES) return false
        if (blockAbsOffset < 0L || blockAbsOffset + blockSize > reader.length) return false

        if (scratch.rawBlockBuf.size < blockSize) {
            scratch.rawBlockBuf = ByteArray(blockSize)
        }
        val buf = scratch.rawBlockBuf
        if (reader.readAt(blockAbsOffset, buf, 0, blockSize) != blockSize) return false

        var pos = 0
        var blockFlags = 0
        val bytesPerPcmSample = header.bitsPerSample / 8

        for (ch in 0 until header.channels) {
            if (pos + 16 > blockSize) return false
            val blockMagic = readInt32LE(buf, pos)
            if (blockMagic != BLOCK_MAGIC) return false

            val baseValue = readInt32LE(buf, pos + 4)
            val bits = readInt16LE(buf, pos + 8)
            val flags = readUInt16LE(buf, pos + 10)
            // pos + 12..15 = 4 bytes padding
            pos += 16
            if (ch == 0) blockFlags = flags

            val dst = scratch.intCh[ch]
            when {
                bits > 0 -> {
                    if (bits > 32) return false
                    val payloadBytes = (BLOCK_FRAMES * bits) / 8
                    if (pos + payloadBytes > blockSize) return false
                    unpackSignedLsbFirst(buf, pos, payloadBytes, bits, scratch.deltas, BLOCK_FRAMES)
                    var acc = baseValue
                    for (i in 0 until BLOCK_FRAMES) {
                        dst[i] = acc
                        acc += scratch.deltas[i]
                    }
                    pos += payloadBytes
                }

                bits < 0 -> {
                    val precision = abs(bits)
                    if (precision > 32) return false
                    val payloadBytes = (BLOCK_FRAMES * precision) / 8
                    if (pos + payloadBytes > blockSize) return false
                    unpackSignedLsbFirst(buf, pos, payloadBytes, precision, dst, BLOCK_FRAMES)
                    pos += payloadBytes
                }

                else -> {
                    // bits == 0: raw uncompressed signed little-endian PCM (fixes reference bug!)
                    val payloadBytes = BLOCK_FRAMES * bytesPerPcmSample
                    if (pos + payloadBytes > blockSize) return false
                    decodeRawPcmSamples(buf, pos, bytesPerPcmSample, dst, BLOCK_FRAMES)
                    pos += payloadBytes
                }
            }
        }

        val isFloat = (blockFlags and FLAG_IEEE_FLOAT) != 0
        val isMidSide = (blockFlags and FLAG_MID_SIDE) != 0 && header.channels == 2
        scratch.isFloatBlock = isFloat

        if (isFloat) {
            for (ch in 0 until header.channels) {
                val src = scratch.intCh[ch]
                val dst = scratch.floatCh[ch]
                for (i in 0 until BLOCK_FRAMES) {
                    val f = Float.fromBits(src[i])
                    dst[i] = if (f.isFinite()) f else 0f
                }
            }
            if (isMidSide) {
                val ch0 = scratch.floatCh[0]
                val ch1 = scratch.floatCh[1]
                for (i in 0 until BLOCK_FRAMES) {
                    val mid = ch0[i]
                    val side = ch1[i]
                    ch0[i] = mid + side
                    ch1[i] = mid - side
                }
            }
        } else if (isMidSide) {
            val ch0 = scratch.intCh[0]
            val ch1 = scratch.intCh[1]
            for (i in 0 until BLOCK_FRAMES) {
                val mid = ch0[i]
                val side = ch1[i]
                ch0[i] = mid + side
                ch1[i] = mid - side
            }
        }

        return true
    }

    /**
     * Fast LSB-first signed bit-unpacker using a 64-bit accumulator (safe for all precisions 1..32
     * without sign-bit or shift overflow!).
     */
    internal fun unpackSignedLsbFirst(
        data: ByteArray,
        offset: Int,
        byteLength: Int,
        precisionBits: Int,
        out: IntArray,
        sampleCount: Int
    ) {
        if (precisionBits == 32) {
            var p = offset
            val limit = offset + byteLength
            for (i in 0 until sampleCount) {
                out[i] = if (p + 4 <= limit) readInt32LE(data, p) else 0
                p += 4
            }
            return
        }

        val mask = (1L shl precisionBits) - 1L
        val signBit = 1L shl (precisionBits - 1)
        val signExtend = (-1L) shl precisionBits

        var bitAcc = 0L
        var bitsInAcc = 0
        var bytePos = offset
        val byteEnd = offset + byteLength
        var outIdx = 0

        while (outIdx < sampleCount) {
            while (bitsInAcc < precisionBits && bytePos < byteEnd) {
                bitAcc = bitAcc or ((data[bytePos++].toLong() and 0xFFL) shl bitsInAcc)
                bitsInAcc += 8
            }
            if (bitsInAcc < precisionBits) {
                while (outIdx < sampleCount) out[outIdx++] = 0
                break
            }
            var v = bitAcc and mask
            if ((v and signBit) != 0L) {
                v = v or signExtend
            }
            out[outIdx++] = v.toInt()
            bitAcc = bitAcc ushr precisionBits
            bitsInAcc -= precisionBits
        }
    }

    private fun decodeRawPcmSamples(
        data: ByteArray,
        offset: Int,
        bytesPerSample: Int,
        out: IntArray,
        sampleCount: Int
    ) {
        var p = offset
        when (bytesPerSample) {
            1 -> for (i in 0 until sampleCount) {
                out[i] = data[p++].toInt()
            }
            2 -> for (i in 0 until sampleCount) {
                out[i] = ((data[p].toInt() and 0xFF) or (data[p + 1].toInt() shl 8)).toShort().toInt()
                p += 2
            }
            3 -> for (i in 0 until sampleCount) {
                val raw = (data[p].toInt() and 0xFF) or
                    ((data[p + 1].toInt() and 0xFF) shl 8) or
                    (data[p + 2].toInt() shl 16)
                out[i] = raw
                p += 3
            }
            4 -> for (i in 0 until sampleCount) {
                out[i] = readInt32LE(data, p)
                p += 4
            }
            else -> out.fill(0, 0, sampleCount)
        }
    }

    private fun writeBlockToShorts(
        scratch: BlockScratch,
        bitsPerSample: Int,
        validFrames: Int,
        outL: ShortArray,
        outR: ShortArray?,
        outOffset: Int
    ) {
        if (scratch.isFloatBlock) {
            val fl = scratch.floatCh[0]
            val fr = if (outR != null) scratch.floatCh[1] else null
            for (i in 0 until validFrames) {
                outL[outOffset + i] = (fl[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                if (outR != null && fr != null) {
                    outR[outOffset + i] = (fr[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                }
            }
            return
        }

        val il = scratch.intCh[0]
        val ir = if (outR != null) scratch.intCh[1] else null
        when (bitsPerSample) {
            8 -> for (i in 0 until validFrames) {
                outL[outOffset + i] = (il[i] shl 8).coerceIn(-32768, 32767).toShort()
                if (outR != null && ir != null) {
                    outR[outOffset + i] = (ir[i] shl 8).coerceIn(-32768, 32767).toShort()
                }
            }
            16 -> for (i in 0 until validFrames) {
                outL[outOffset + i] = il[i].coerceIn(-32768, 32767).toShort()
                if (outR != null && ir != null) {
                    outR[outOffset + i] = ir[i].coerceIn(-32768, 32767).toShort()
                }
            }
            24 -> for (i in 0 until validFrames) {
                outL[outOffset + i] = (il[i] shr 8).coerceIn(-32768, 32767).toShort()
                if (outR != null && ir != null) {
                    outR[outOffset + i] = (ir[i] shr 8).coerceIn(-32768, 32767).toShort()
                }
            }
            32 -> for (i in 0 until validFrames) {
                outL[outOffset + i] = (il[i] shr 16).coerceIn(-32768, 32767).toShort()
                if (outR != null && ir != null) {
                    outR[outOffset + i] = (ir[i] shr 16).coerceIn(-32768, 32767).toShort()
                }
            }
        }
    }

    private fun pcmScaleToFloat(bitsPerSample: Int): Float = when (bitsPerSample) {
        8 -> 1f / 128f
        16 -> 1f / 32768f
        24 -> 1f / 8388608f
        32 -> 1f / 2147483648f
        else -> 1f / 32768f
    }

    private fun readWavPreloadShorts(wavFile: File, channels: Int, preloadFrames: Int): Pair<ShortArray, ShortArray?>? {
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val availFrames = ((raf.length() - 44L) / (channels * 2L)).toInt().coerceAtLeast(0)
                val count = minOf(preloadFrames, availFrames)
                if (count <= 0) return null
                raf.seek(44L)
                val raw = ByteArray(count * channels * 2)
                raf.readFully(raw)
                val outL = ShortArray(count)
                val outR = if (channels == 2) ShortArray(count) else null
                var p = 0
                for (i in 0 until count) {
                    outL[i] = ((raw[p].toInt() and 0xFF) or (raw[p + 1].toInt() shl 8)).toShort()
                    p += 2
                    if (outR != null) {
                        outR[i] = ((raw[p].toInt() and 0xFF) or (raw[p + 1].toInt() shl 8)).toShort()
                        p += 2
                    }
                }
                outL to outR
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildPcm16WavHeader(sampleRate: Int, channels: Int, dataBytes: Int): ByteArray {
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * channels * 2)
        bb.putShort((channels * 2).toShort())
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        return bb.array()
    }

    private fun cacheWavFileForKey(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(24)
        for (i in 0 until 12) {
            val b = digest[i].toInt()
            hex.append(HEX[(b ushr 4) and 0xF]).append(HEX[b and 0xF])
        }
        return File(SamplerDfdDiskCache.getCacheDir(), "dfd_ncw_$hex.wav")
    }

    private fun readUInt16LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun readInt16LE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)).toShort().toInt()

    private fun readInt32LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private val HEX = "0123456789abcdef".toCharArray()
}
