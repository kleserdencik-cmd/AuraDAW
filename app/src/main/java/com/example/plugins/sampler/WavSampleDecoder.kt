package com.example.plugins.sampler

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Pure-Kotlin RIFF/WAVE decoder supporting 8-bit, 16-bit PCM, 24-bit PCM, 32-bit integer PCM,
 * and 32-bit IEEE Float WAV (mono & stereo, including `WAVE_FORMAT_EXTENSIBLE` and `smpl` loops).
 *
 * - [decodeFile]: full in-RAM decode (backward-compatible for short samples & Alchemy/tests).
 * - [decodeForSampler]: smart DFD-aware loader! Short WAVs (<= [DfdSampleSource.DEFAULT_PRELOAD_FRAMES])
 *   load completely into RAM; long WAVs load ONLY the preload head into RAM and attach a
 *   [DfdSampleSource] so large multi-sampled pianos/orchestras never cause OOM.
 */
object WavSampleDecoder {

    private const val MAX_SAMPLE_FRAMES = 48000 * 60 // Safety cap ~60s per single zone sample

    data class WavHeaderInfo(
        val audioFormat: Int,
        val numChannels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val isFloat: Boolean,
        val dataOffset: Long,
        val totalFrames: Int,
        val smplLoopStart: Int,
        val smplLoopEnd: Int
    ) {
        val bytesPerSample: Int get() = (bitsPerSample / 8).coerceAtLeast(1)
        val frameBytes: Int get() = bytesPerSample * numChannels
    }

    /**
     * Parses ONLY the WAV RIFF/fmt/data/smpl header without reading sample data.
     */
    fun readHeader(file: File): WavHeaderInfo? {
        if (!file.exists() || !file.isFile || file.length() < 44L) return null
        return try {
            RandomAccessFile(file, "r").use { raf -> readHeaderFromRaf(raf) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Full in-RAM decode (backward-compatible for callers that require the entire buffer in memory).
     */
    fun decodeFile(file: File): SampleBuffer? = decodeForSampler(file, preloadFrames = MAX_SAMPLE_FRAMES)

    /**
     * Smart sampler loader:
     * - If `totalFrames <= preloadFrames`, loads the entire WAV into RAM (`dfdSource = null`).
     * - If `totalFrames > preloadFrames`, loads ONLY the first [preloadFrames] into RAM and
     *   attaches a [DfdSampleSource] for zero-allocation Direct-From-Disk streaming!
     */
    fun decodeForSampler(
        file: File,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!file.exists() || !file.isFile || file.length() < 44L) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val info = readHeaderFromRaf(raf) ?: return null
                val totalFrames = info.totalFrames
                if (totalFrames <= 0) return null

                val useDfd = totalFrames > preloadFrames && preloadFrames > 0
                val framesToRead = if (useDfd) preloadFrames else totalFrames
                val outL = ShortArray(framesToRead)
                val outR = if (info.numChannels >= 2) ShortArray(framesToRead) else null

                raf.seek(info.dataOffset)
                val chunkFrames = 4096
                val rawBuf = ByteArray(chunkFrames * info.frameBytes)
                var framesRead = 0

                while (framesRead < framesToRead) {
                    val toReadFrames = minOf(chunkFrames, framesToRead - framesRead)
                    val toReadBytes = toReadFrames * info.frameBytes
                    val actual = raf.read(rawBuf, 0, toReadBytes)
                    if (actual <= 0) break
                    val gotFrames = actual / info.frameBytes
                    decodePcmChunkIntoShorts(
                        rawBuf = rawBuf,
                        frameCount = gotFrames,
                        numChannels = info.numChannels,
                        bitsPerSample = info.bitsPerSample,
                        isFloat = info.isFloat,
                        outL = outL,
                        outR = outR,
                        outOffset = framesRead
                    )
                    framesRead += gotFrames
                }

                if (framesRead <= 0) return null
                val finalL = if (framesRead == framesToRead) outL else outL.copyOf(framesRead)
                val finalR = outR?.let { if (framesRead == framesToRead) it else it.copyOf(framesRead) }

                val dfdSource = if (useDfd && framesRead < totalFrames) {
                    DfdSampleSource(
                        sourceFile = file,
                        dataOffsetBytes = info.dataOffset,
                        totalFrames = totalFrames,
                        numChannels = info.numChannels,
                        bitsPerSample = info.bitsPerSample,
                        isFloat = info.isFloat,
                        preloadFrames = framesRead
                    )
                } else {
                    null
                }

                SampleBuffer(
                    dataL = finalL,
                    dataR = finalR,
                    sampleRate = info.sampleRate,
                    embeddedLoopStart = info.smplLoopStart,
                    embeddedLoopEnd = info.smplLoopEnd,
                    dfdSource = dfdSource
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decodes a raw WAV PCM/Float chunk directly into pre-allocated 16-bit [outL]/[outR] arrays.
     * Shared by [decodeForSampler] and [SamplerDfdEngine] (zero allocations).
     */
    fun decodePcmChunkIntoShorts(
        rawBuf: ByteArray,
        frameCount: Int,
        numChannels: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        outL: ShortArray,
        outR: ShortArray?,
        outOffset: Int
    ) {
        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val frameBytes = bytesPerSample * numChannels.coerceAtLeast(1)
        var byteIdx = 0
        for (f in 0 until frameCount) {
            val sL = decodeSampleToShort(rawBuf, byteIdx, bitsPerSample, isFloat)
            outL[outOffset + f] = sL
            if (outR != null && numChannels >= 2) {
                val sR = decodeSampleToShort(rawBuf, byteIdx + bytesPerSample, bitsPerSample, isFloat)
                outR[outOffset + f] = sR
            }
            byteIdx += frameBytes
        }
    }

    private fun readHeaderFromRaf(raf: RandomAccessFile): WavHeaderInfo? {
        val header = ByteArray(12)
        if (raf.read(header) != 12) return null
        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val wave = String(header, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        var audioFormat = 1
        var numChannels = 1
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataOffset = -1L
        var dataSize = 0L
        var smplLoopStart = -1
        var smplLoopEnd = -1

        val chunkHeader = ByteArray(8)
        val fileLen = raf.length()
        while (raf.filePointer + 8 <= fileLen) {
            if (raf.read(chunkHeader) != 8) break
            val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
            val chunkSize = readUInt32LE(chunkHeader, 4)
            val chunkStart = raf.filePointer
            val nextPos = chunkStart + chunkSize + (chunkSize and 1L)

            when (id) {
                "fmt " -> {
                    val toRead = chunkSize.coerceAtMost(64L).toInt()
                    if (toRead >= 16) {
                        val fmtBytes = ByteArray(toRead)
                        raf.readFully(fmtBytes)
                        val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                        audioFormat = bb.short.toInt() and 0xFFFF
                        numChannels = bb.short.toInt() and 0xFFFF
                        sampleRate = bb.int
                        bb.int // byteRate
                        bb.short // blockAlign
                        bitsPerSample = bb.short.toInt() and 0xFFFF
                        // WAVE_FORMAT_EXTENSIBLE (0xFFFE) -> check SubFormat GUID first 2 bytes
                        if (audioFormat == 0xFFFE && toRead >= 40) {
                            audioFormat = (fmtBytes[24].toInt() and 0xFF) or
                                ((fmtBytes[25].toInt() and 0xFF) shl 8)
                        }
                    }
                }

                "data" -> {
                    dataOffset = chunkStart
                    dataSize = chunkSize.coerceAtMost(fileLen - chunkStart)
                }

                "smpl" -> {
                    if (chunkSize >= 60L) {
                        val smplBytes = ByteArray(60)
                        raf.readFully(smplBytes)
                        val bb = ByteBuffer.wrap(smplBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val numLoops = bb.getInt(28)
                        if (numLoops > 0) {
                            smplLoopStart = bb.getInt(44)
                            smplLoopEnd = bb.getInt(48)
                        }
                    }
                }
            }

            if (nextPos > fileLen || nextPos <= chunkStart - 8L) break
            raf.seek(nextPos)
        }

        if (dataOffset < 0L || dataSize <= 0L || numChannels <= 0 || sampleRate <= 0) return null
        val bytesPerSample = bitsPerSample / 8
        if (bytesPerSample <= 0) return null
        val frameBytes = bytesPerSample * numChannels
        if (frameBytes <= 0) return null
        val frameCount = (dataSize / frameBytes).toInt().coerceIn(0, MAX_SAMPLE_FRAMES)
        if (frameCount == 0) return null

        val isFloat = audioFormat == 3
        val isPcm = audioFormat == 1
        if (!isPcm && !isFloat) return null

        return WavHeaderInfo(
            audioFormat = audioFormat,
            numChannels = numChannels,
            sampleRate = sampleRate,
            bitsPerSample = bitsPerSample,
            isFloat = isFloat,
            dataOffset = dataOffset,
            totalFrames = frameCount,
            smplLoopStart = smplLoopStart,
            smplLoopEnd = smplLoopEnd
        )
    }

    private fun decodeSampleToShort(buf: ByteArray, offset: Int, bitsPerSample: Int, isFloat: Boolean): Short {
        return when {
            isFloat && bitsPerSample == 32 -> {
                val bits = (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                    ((buf[offset + 3].toInt() and 0xFF) shl 24)
                val f = Float.fromBits(bits)
                if (!f.isFinite()) 0 else (f.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            }

            !isFloat && bitsPerSample == 16 -> {
                val v = (buf[offset].toInt() and 0xFF) or (buf[offset + 1].toInt() shl 8)
                v.toShort()
            }

            !isFloat && bitsPerSample == 24 -> {
                // Little-endian signed 24-bit -> top 16 bits
                val v24 = (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    (buf[offset + 2].toInt() shl 16)
                (v24 shr 8).coerceIn(-32768, 32767).toShort()
            }

            !isFloat && bitsPerSample == 32 -> {
                val v32 = (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                    ((buf[offset + 3].toInt() and 0xFF) shl 24)
                (v32 shr 16).coerceIn(-32768, 32767).toShort()
            }

            !isFloat && bitsPerSample == 8 -> {
                val u8 = (buf[offset].toInt() and 0xFF) - 128
                (u8 shl 8).toShort()
            }

            else -> 0
        }
    }

    private fun readUInt32LE(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL)) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
    }
}
