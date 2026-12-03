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
import java.security.MessageDigest
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin AIFF / AIFC big-endian PCM decoder tailored for Kontakt 1–4 libraries & monoliths.
 *
 * Supports:
 * - Uncompressed big-endian PCM **8, 16, 24, and 32-bit** (mono & stereo).
 * - AIFC `NONE` / `twos` (big-endian PCM), `sowt` (little-endian PCM), and `fl32` (32-bit IEEE float).
 * - `COMM` (80-bit IEEE-754 extended sample rate), `SSND`, `MARK`, and `INST` sustain loop markers.
 * - Streaming decoding from [File] or monolith slice `(containerFile, sliceOffset, sliceLength)`
 *   directly into a cached 16-bit WAV in [SamplerDfdDiskCache] for long samples (zero OOM!).
 */
object KontaktAiffDecoder {

    private const val MAX_SAMPLE_FRAMES = 48000 * 120

    fun isAiffHeader(bytes: ByteArray, offset: Int = 0): Boolean {
        if (bytes.size - offset < 12) return false
        val form = String(bytes, offset, 4, Charsets.US_ASCII)
        val kind = String(bytes, offset + 8, 4, Charsets.US_ASCII)
        return form == "FORM" && (kind == "AIFF" || kind == "AIFC")
    }

    fun decodeFileForSampler(
        file: File,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!file.isFile || file.length() < 46L) return null
        val key = "aiff_file|${file.absolutePath}|${file.lastModified()}|${file.length()}"
        return decodeSliceForSampler(file, 0L, file.length(), key, preloadFrames)
    }

    fun decodeSliceForSampler(
        containerFile: File,
        sliceOffset: Long,
        sliceLength: Long,
        cacheTag: String = "",
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (!containerFile.isFile || sliceOffset < 0L || sliceLength < 46L) return null
        val key = "aiff_slice|${containerFile.absolutePath}|${containerFile.lastModified()}|$sliceOffset|$sliceLength|$cacheTag"
        return try {
            RandomAccessFile(containerFile, "r").use { raf ->
                val sliceEnd = minOf(sliceOffset + sliceLength, raf.length())
                if (sliceEnd - sliceOffset < 46L) return null
                raf.seek(sliceOffset)

                val formHdr = ByteArray(12)
                if (raf.read(formHdr) != 12) return null
                if (!isAiffHeader(formHdr, 0)) return null
                val formType = String(formHdr, 8, 4, Charsets.US_ASCII)

                var numChannels = 0
                var numSampleFrames = 0
                var sampleSizeBits = 0
                var sampleRate = 44100
                var littleEndian = false
                var isFloat32 = false

                var ssndDataAbsOffset = -1L
                var ssndDataLen = 0L
                val markers = HashMap<Int, Int>()
                var loopStartId = -1
                var loopEndId = -1

                val chunkHdr = ByteArray(8)
                while (raf.filePointer + 8L <= sliceEnd) {
                    if (raf.read(chunkHdr) != 8) break
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val chunkSize = readUInt32BE(chunkHdr, 4)
                    val chunkStart = raf.filePointer
                    val safeSize = chunkSize.coerceAtMost((sliceEnd - chunkStart).coerceAtLeast(0L))
                    val nextPos = chunkStart + chunkSize + (chunkSize and 1L)

                    when (id) {
                        "COMM" -> {
                            val toRead = safeSize.coerceAtMost(64L).toInt()
                            if (toRead >= 18) {
                                val buf = ByteArray(toRead)
                                raf.readFully(buf)
                                numChannels = readUInt16BE(buf, 0)
                                numSampleFrames = readInt32BE(buf, 2)
                                sampleSizeBits = readUInt16BE(buf, 6)
                                sampleRate = readIeeeExtended80(buf, 8).roundToInt().coerceIn(8000, 192000)
                                if (formType == "AIFC" && toRead >= 22) {
                                    when (String(buf, 18, 4, Charsets.US_ASCII)) {
                                        "sowt" -> littleEndian = true
                                        "fl32", "FL32" -> isFloat32 = true
                                        "NONE", "twos" -> Unit
                                        else -> return null
                                    }
                                }
                            }
                        }

                        "SSND" -> {
                            if (safeSize >= 8L) {
                                val ssndHdr = ByteArray(8)
                                raf.readFully(ssndHdr)
                                val ssndOffset = readUInt32BE(ssndHdr, 0)
                                ssndDataAbsOffset = chunkStart + 8L + ssndOffset
                                ssndDataLen = (safeSize - 8L - ssndOffset).coerceAtLeast(0L)
                            }
                        }

                        "MARK" -> {
                            if (safeSize in 2L..65536L) {
                                val buf = ByteArray(safeSize.toInt())
                                raf.readFully(buf)
                                val count = readUInt16BE(buf, 0)
                                var mp = 2
                                for (m in 0 until count) {
                                    if (mp + 7 > buf.size) break
                                    val mId = readUInt16BE(buf, mp)
                                    val mPos = readInt32BE(buf, mp + 2)
                                    val nameLen = buf[mp + 6].toInt() and 0xFF
                                    markers[mId] = mPos
                                    mp += 7 + nameLen + ((nameLen + 1) and 1)
                                }
                            }
                        }

                        "INST" -> {
                            if (safeSize >= 14L) {
                                val buf = ByteArray(14)
                                raf.readFully(buf)
                                val playMode = readUInt16BE(buf, 8)
                                if (playMode != 0) {
                                    loopStartId = readUInt16BE(buf, 10)
                                    loopEndId = readUInt16BE(buf, 12)
                                }
                            }
                        }
                    }

                    if (nextPos > sliceEnd || nextPos <= chunkStart - 8L) break
                    raf.seek(nextPos)
                }

                if (numChannels !in 1..2 || ssndDataAbsOffset < 0L || ssndDataLen <= 0L) return null
                val bytesPerSample = if (isFloat32) 4 else (sampleSizeBits + 7) / 8
                if (bytesPerSample !in 1..4) return null
                val frameBytes = bytesPerSample * numChannels
                val availFrames = (ssndDataLen / frameBytes).toInt()
                val totalFrames = (if (numSampleFrames > 0) minOf(numSampleFrames, availFrames) else availFrames)
                    .coerceIn(0, MAX_SAMPLE_FRAMES)
                if (totalFrames <= 0) return null

                val loopStart = markers[loopStartId] ?: -1
                val loopEnd = markers[loopEndId] ?: -1

                val useDfd = preloadFrames > 0 && totalFrames > preloadFrames
                if (useDfd) {
                    val cachedWav = cacheWavFileForKey(key)
                    if (cachedWav.isFile && cachedWav.length() >= 44L + totalFrames.toLong() * numChannels * 2L) {
                        SamplerDfdDiskCache.touchAndEnforceBudget(cachedWav)
                        val preload = readPreloadFromWav(cachedWav, numChannels, preloadFrames)
                        if (preload != null) {
                            return SampleBuffer(
                                dataL = preload.first,
                                dataR = preload.second,
                                sampleRate = sampleRate,
                                embeddedLoopStart = loopStart,
                                embeddedLoopEnd = loopEnd,
                                dfdSource = DfdSampleSource(
                                    sourceFile = cachedWav,
                                    dataOffsetBytes = 44L,
                                    totalFrames = totalFrames,
                                    numChannels = numChannels,
                                    bitsPerSample = 16,
                                    isFloat = false,
                                    preloadFrames = preload.first.size
                                )
                            )
                        }
                    }
                    return streamAiffToCachedWavDfd(
                        raf = raf,
                        ssndDataAbsOffset = ssndDataAbsOffset,
                        totalFrames = totalFrames,
                        numChannels = numChannels,
                        bytesPerSample = bytesPerSample,
                        littleEndian = littleEndian,
                        isFloat32 = isFloat32,
                        sampleRate = sampleRate,
                        loopStart = loopStart,
                        loopEnd = loopEnd,
                        preloadFrames = preloadFrames,
                        targetWav = cachedWav
                    )
                }

                // Short AIFF -> decode directly into RAM
                raf.seek(ssndDataAbsOffset)
                val outL = ShortArray(totalFrames)
                val outR = if (numChannels == 2) ShortArray(totalFrames) else null
                val chunkFrames = 4096
                val rawBuf = ByteArray(chunkFrames * frameBytes)
                var readFrames = 0
                while (readFrames < totalFrames) {
                    val wantFrames = minOf(chunkFrames, totalFrames - readFrames)
                    val gotBytes = raf.read(rawBuf, 0, wantFrames * frameBytes)
                    if (gotBytes <= 0) break
                    val gotFrames = gotBytes / frameBytes
                    decodeAiffChunkIntoShorts(
                        raw = rawBuf,
                        frameCount = gotFrames,
                        numChannels = numChannels,
                        bytesPerSample = bytesPerSample,
                        littleEndian = littleEndian,
                        isFloat32 = isFloat32,
                        outL = outL,
                        outR = outR,
                        outOffset = readFrames
                    )
                    readFrames += gotFrames
                }
                if (readFrames <= 0) return null

                SampleBuffer(
                    dataL = if (readFrames == totalFrames) outL else outL.copyOf(readFrames),
                    dataR = outR?.let { if (readFrames == totalFrames) it else it.copyOf(readFrames) },
                    sampleRate = sampleRate,
                    embeddedLoopStart = loopStart,
                    embeddedLoopEnd = loopEnd
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeUriForSampler(
        context: Context,
        uri: Uri,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        return try {
            // Stream SAF URI to a hashed temp/cache file to avoid holding huge AIFFs in RAM
            val srcCache = cacheRawFileForKey("aiff_uri|$uri")
            if (!srcCache.isFile || srcCache.length() < 46L) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    writeStreamAtomic(input, srcCache)
                } ?: return null
                SamplerDfdDiskCache.touchAndEnforceBudget(srcCache)
            }
            decodeFileForSampler(srcCache, preloadFrames)
        } catch (_: Throwable) {
            null
        }
    }

    private fun streamAiffToCachedWavDfd(
        raf: RandomAccessFile,
        ssndDataAbsOffset: Long,
        totalFrames: Int,
        numChannels: Int,
        bytesPerSample: Int,
        littleEndian: Boolean,
        isFloat32: Boolean,
        sampleRate: Int,
        loopStart: Int,
        loopEnd: Int,
        preloadFrames: Int,
        targetWav: File
    ): SampleBuffer? {
        targetWav.parentFile?.mkdirs()
        val tmpWav = File(targetWav.parentFile, "${targetWav.name}.tmp")
        val frameBytes = bytesPerSample * numChannels
        val chunkFrames = 4096
        val rawBuf = ByteArray(chunkFrames * frameBytes)
        val chunkL = ShortArray(chunkFrames)
        val chunkR = if (numChannels == 2) ShortArray(chunkFrames) else null
        val outBytes = ByteArray(chunkFrames * numChannels * 2)
        val preloadL = ShortArray(preloadFrames)
        val preloadR = if (numChannels == 2) ShortArray(preloadFrames) else null

        try {
            raf.seek(ssndDataAbsOffset)
            BufferedOutputStream(FileOutputStream(tmpWav), 32768).use { bos ->
                bos.write(buildPcm16WavHeader(sampleRate, numChannels, totalFrames * numChannels * 2))
                var framesDone = 0
                while (framesDone < totalFrames) {
                    val wantFrames = minOf(chunkFrames, totalFrames - framesDone)
                    val gotBytes = raf.read(rawBuf, 0, wantFrames * frameBytes)
                    if (gotBytes <= 0) break
                    val gotFrames = gotBytes / frameBytes
                    if (gotFrames <= 0) break

                    decodeAiffChunkIntoShorts(
                        raw = rawBuf,
                        frameCount = gotFrames,
                        numChannels = numChannels,
                        bytesPerSample = bytesPerSample,
                        littleEndian = littleEndian,
                        isFloat32 = isFloat32,
                        outL = chunkL,
                        outR = chunkR,
                        outOffset = 0
                    )

                    if (framesDone < preloadFrames) {
                        val copyCount = minOf(gotFrames, preloadFrames - framesDone)
                        System.arraycopy(chunkL, 0, preloadL, framesDone, copyCount)
                        if (preloadR != null && chunkR != null) {
                            System.arraycopy(chunkR, 0, preloadR, framesDone, copyCount)
                        }
                    }

                    var p = 0
                    for (i in 0 until gotFrames) {
                        val sL = chunkL[i].toInt()
                        outBytes[p++] = (sL and 0xFF).toByte()
                        outBytes[p++] = ((sL ushr 8) and 0xFF).toByte()
                        if (chunkR != null) {
                            val sR = chunkR[i].toInt()
                            outBytes[p++] = (sR and 0xFF).toByte()
                            outBytes[p++] = ((sR ushr 8) and 0xFF).toByte()
                        }
                    }
                    bos.write(outBytes, 0, p)
                    framesDone += gotFrames
                }
            }

            if (targetWav.exists()) targetWav.delete()
            if (!tmpWav.renameTo(targetWav)) {
                tmpWav.copyTo(targetWav, overwrite = true)
                tmpWav.delete()
            }
            SamplerDfdDiskCache.touchAndEnforceBudget(targetWav)

            return SampleBuffer(
                dataL = preloadL,
                dataR = preloadR,
                sampleRate = sampleRate,
                embeddedLoopStart = loopStart,
                embeddedLoopEnd = loopEnd,
                dfdSource = DfdSampleSource(
                    sourceFile = targetWav,
                    dataOffsetBytes = 44L,
                    totalFrames = totalFrames,
                    numChannels = numChannels,
                    bitsPerSample = 16,
                    isFloat = false,
                    preloadFrames = preloadFrames
                )
            )
        } catch (_: Throwable) {
            try { tmpWav.delete() } catch (_: Throwable) {}
            return null
        }
    }

    private fun decodeAiffChunkIntoShorts(
        raw: ByteArray,
        frameCount: Int,
        numChannels: Int,
        bytesPerSample: Int,
        littleEndian: Boolean,
        isFloat32: Boolean,
        outL: ShortArray,
        outR: ShortArray?,
        outOffset: Int
    ) {
        var p = 0
        for (i in 0 until frameCount) {
            outL[outOffset + i] = decodeSingleSample(raw, p, bytesPerSample, littleEndian, isFloat32)
            p += bytesPerSample
            if (numChannels == 2 && outR != null) {
                outR[outOffset + i] = decodeSingleSample(raw, p, bytesPerSample, littleEndian, isFloat32)
                p += bytesPerSample
            }
        }
    }

    private fun decodeSingleSample(
        buf: ByteArray,
        offset: Int,
        bytesPerSample: Int,
        littleEndian: Boolean,
        isFloat32: Boolean
    ): Short {
        if (isFloat32 && bytesPerSample == 4) {
            val bits = if (littleEndian) readInt32LE(buf, offset) else readInt32BE(buf, offset)
            val f = Float.fromBits(bits)
            val clamped = if (f.isFinite()) f.coerceIn(-1f, 1f) else 0f
            return (clamped * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return when (bytesPerSample) {
            1 -> (buf[offset].toInt() shl 8).toShort()
            2 -> if (littleEndian) {
                ((buf[offset].toInt() and 0xFF) or (buf[offset + 1].toInt() shl 8)).toShort()
            } else {
                ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
            }
            3 -> if (littleEndian) {
                ((buf[offset + 1].toInt() and 0xFF) or (buf[offset + 2].toInt() shl 8)).toShort()
            } else {
                ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
            }
            4 -> if (littleEndian) {
                ((buf[offset + 2].toInt() and 0xFF) or (buf[offset + 3].toInt() shl 8)).toShort()
            } else {
                ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
            }
            else -> 0
        }
    }

    private fun readPreloadFromWav(wavFile: File, channels: Int, preloadFrames: Int): Pair<ShortArray, ShortArray?>? {
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val avail = ((raf.length() - 44L) / (channels * 2L)).toInt().coerceAtLeast(0)
                val count = minOf(preloadFrames, avail)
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

    private fun writeStreamAtomic(input: InputStream, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            BufferedOutputStream(FileOutputStream(tmp), 32768).use { bos ->
                input.copyTo(bos, 32768)
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            throw t
        }
    }

    private fun cacheWavFileForKey(key: String): File =
        File(SamplerDfdDiskCache.getCacheDir(), "dfd_aiff_${shortSha256(key)}.wav")

    private fun cacheRawFileForKey(key: String): File =
        File(SamplerDfdDiskCache.getCacheDir(), "src_aiff_${shortSha256(key)}.aiff")

    private fun shortSha256(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(24)
        for (i in 0 until 12) {
            val b = digest[i].toInt()
            sb.append(HEX[(b ushr 4) and 0xF]).append(HEX[b and 0xF])
        }
        return sb.toString()
    }

    private fun readUInt16BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun readInt32BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun readUInt32BE(b: ByteArray, o: Int): Long =
        readInt32BE(b, o).toLong() and 0xFFFFFFFFL

    private fun readInt32LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Decodes 80-bit IEEE-754 extended float (AIFF `COMM` sampleRate). */
    private fun readIeeeExtended80(b: ByteArray, o: Int): Double {
        val expon = ((b[o].toInt() and 0x7F) shl 8) or (b[o + 1].toInt() and 0xFF)
        val hiMant = readUInt32BE(b, o + 2)
        val loMant = readUInt32BE(b, o + 6)
        if (expon == 0 && hiMant == 0L && loMant == 0L) return 0.0
        val exp = expon - 16383
        val v = hiMant.toDouble() * 2.0.pow(exp - 31) + loMant.toDouble() * 2.0.pow(exp - 63)
        return if ((b[o].toInt() and 0x80) != 0) -v else v
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
