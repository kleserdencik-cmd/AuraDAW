package com.example.plugins.sampler

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

/**
 * Immutable Direct-From-Disk (DFD) stream descriptor attached to a [SampleBuffer] whose
 * total duration exceeds [DEFAULT_PRELOAD_FRAMES].
 *
 * The first [preloadFrames] frames live permanently in RAM inside [SampleBuffer.dataL]/[SampleBuffer.dataR]
 * for instant zero-latency attack. Any frame >= [preloadFrames] is fetched lock-free from
 * pre-allocated double-buffered pages managed by [SamplerDfdEngine].
 */
class DfdSampleSource(
    val sourceFile: File,
    val dataOffsetBytes: Long,
    val totalFrames: Int,
    val numChannels: Int,
    val bitsPerSample: Int,
    val isFloat: Boolean,
    val preloadFrames: Int
) {
    val bytesPerSample: Int = (bitsPerSample / 8).coerceAtLeast(1)
    val frameBytes: Int = bytesPerSample * numChannels.coerceAtLeast(1)

    companion object {
        /** ~0.74 seconds at 44.1 kHz resident in RAM for instant attack + ample DFD prefetch runway. */
        const val DEFAULT_PRELOAD_FRAMES = 32768
        const val PAGE_FRAMES = 8192
    }
}

/**
 * Bounded on-disk PCM cache (`context.cacheDir/aura_sampler_dfd_cache`) used for long
 * compressed `.flac` / `.ogg` samples in SFZ v2 libraries so large libraries (e.g., Salamander,
 * VSCO 2) stream via DFD without exhausting Android heap RAM.
 */
object SamplerDfdDiskCache {
    private const val CACHE_DIR_NAME = "aura_sampler_dfd_cache"
    private const val MAX_CACHE_BYTES = 192L * 1024L * 1024L // 192 MB hard disk cap

    @Volatile
    private var cacheDir: File? = null
    private val cacheLock = Any()

    fun init(context: Context) {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        cacheDir = dir
    }

    fun getCacheDir(): File {
        cacheDir?.let {
            if (!it.exists()) it.mkdirs()
            return it
        }
        val fallback = File(System.getProperty("java.io.tmpdir") ?: "/tmp", CACHE_DIR_NAME)
        if (!fallback.exists()) fallback.mkdirs()
        cacheDir = fallback
        return fallback
    }

    /**
     * Returns deterministic cache WAV file for a compressed source file (`path + mtime + length`).
     */
    fun cacheWavFileFor(sourceFile: File): File {
        val key = "${sourceFile.absolutePath}|${sourceFile.lastModified()}|${sourceFile.length()}"
        val hash = sha256Hex(key).take(24)
        return File(getCacheDir(), "dfd_$hash.wav")
    }

    /**
     * Touches a cache file's mtime and enforces [MAX_CACHE_BYTES] via LRU eviction.
     */
    fun touchAndEnforceBudget(file: File) {
        synchronized(cacheLock) {
            try {
                file.setLastModified(System.currentTimeMillis())
                val dir = getCacheDir()
                val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".wav") } ?: return
                var total = files.sumOf { it.length() }
                if (total <= MAX_CACHE_BYTES) return
                val sortedOldestFirst = files.sortedBy { it.lastModified() }
                for (f in sortedOldestFirst) {
                    if (total <= (MAX_CACHE_BYTES * 3L) / 4L) break
                    if (f.absolutePath == file.absolutePath) continue
                    val len = f.length()
                    if (f.delete()) {
                        total -= len
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun clearAll() {
        synchronized(cacheLock) {
            try {
                getCacheDir().listFiles()?.forEach { if (it.isFile) it.delete() }
            } catch (_: Throwable) {
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val hi = (b.toInt() ushr 4) and 0xF
            val lo = b.toInt() and 0xF
            sb.append(HEX_CHARS[hi]).append(HEX_CHARS[lo])
        }
        return sb.toString()
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}

/**
 * Pre-allocated, lock-free double-buffered DFD page slot assigned to a single active voice.
 * ZERO heap allocations during audio callback.
 */
class DfdStreamSlot {
    val pageL0 = ShortArray(DfdSampleSource.PAGE_FRAMES)
    val pageR0 = ShortArray(DfdSampleSource.PAGE_FRAMES)
    val pageL1 = ShortArray(DfdSampleSource.PAGE_FRAMES)
    val pageR1 = ShortArray(DfdSampleSource.PAGE_FRAMES)

    @Volatile var source: DfdSampleSource? = null
    @Volatile var p0Start: Int = -1
    @Volatile var p0Len: Int = 0
    @Volatile var p1Start: Int = -1
    @Volatile var p1Len: Int = 0

    /** Atomic frame request from RT thread -> background reader thread (-1 = no pending request). */
    val pendingRequestFrame = AtomicInteger(-1)
    /** Monotonic generation incremented on voice re-bind so stale disk reads are discarded. */
    val generation = AtomicInteger(0)
    @Volatile var nextWritePage: Int = 0
    @Volatile var lastRequestedPageStart: Int = -1

    fun bind(dfd: DfdSampleSource?, initialFetchFrame: Int = -1) {
        generation.incrementAndGet()
        p0Start = -1
        p0Len = 0
        p1Start = -1
        p1Len = 0
        nextWritePage = 0
        lastRequestedPageStart = -1
        source = dfd
        if (dfd != null && initialFetchFrame >= 0) {
            requestPageForFrame(initialFetchFrame)
        } else {
            pendingRequestFrame.set(-1)
        }
    }

    fun release() {
        generation.incrementAndGet()
        source = null
        p0Start = -1
        p0Len = 0
        p1Start = -1
        p1Len = 0
        lastRequestedPageStart = -1
        pendingRequestFrame.set(-1)
    }

    /**
     * Lock-free RT page prefetch request (zero allocations).
     */
    fun requestPageForFrame(frameIdx: Int) {
        val dfd = source ?: return
        if (frameIdx < 0 || frameIdx >= dfd.totalFrames) return
        val alignedStart = (frameIdx / DfdSampleSource.PAGE_FRAMES) * DfdSampleSource.PAGE_FRAMES
        if (alignedStart == p0Start && p0Len > 0) return
        if (alignedStart == p1Start && p1Len > 0) return
        if (alignedStart == lastRequestedPageStart) return
        lastRequestedPageStart = alignedStart
        pendingRequestFrame.set(alignedStart)
        SamplerDfdEngine.signalReader()
    }

    /**
     * Lock-free RT sample read for left channel at [frameIdx] (when `frameIdx >= preloadFrames`).
     * Returns 0 if the disk page is still being filled (never blocks RT thread).
     */
    fun readSampleL(frameIdx: Int): Short {
        val s0 = p0Start
        if (s0 >= 0) {
            val off = frameIdx - s0
            if (off >= 0 && off < p0Len) return pageL0[off]
        }
        val s1 = p1Start
        if (s1 >= 0) {
            val off = frameIdx - s1
            if (off >= 0 && off < p1Len) return pageL1[off]
        }
        requestPageForFrame(frameIdx)
        return 0
    }

    /**
     * Lock-free RT sample read for right channel at [frameIdx].
     */
    fun readSampleR(frameIdx: Int): Short {
        val s0 = p0Start
        if (s0 >= 0) {
            val off = frameIdx - s0
            if (off >= 0 && off < p0Len) return pageR0[off]
        }
        val s1 = p1Start
        if (s1 >= 0) {
            val off = frameIdx - s1
            if (off >= 0 && off < p1Len) return pageR1[off]
        }
        return 0
    }
}

/**
 * Shared background Direct-From-Disk (DFD) streaming engine serving all active sampler voices.
 *
 * Design:
 * - Pre-allocated slot pool (no allocations in RT).
 * - Single dedicated daemon I/O thread woken lock-free via [LockSupport.unpark].
 * - Reuses a single 64 KB raw read scratch buffer across all disk reads.
 * - Closes `RandomAccessFile` handles cleanly via LRU handle cache / `use` blocks.
 */
object SamplerDfdEngine {

    private const val MAX_REGISTERED_SLOTS = 128

    private val registeredSlots = arrayOfNulls<DfdStreamSlot>(MAX_REGISTERED_SLOTS)
    private val slotCount = AtomicInteger(0)
    private val workerStarted = AtomicBoolean(false)
    @Volatile private var workerThread: Thread? = null
    private val wakePending = AtomicBoolean(false)

    /** Allocates and registers a [DfdStreamSlot] ONCE during voice pool init (never in RT). */
    fun createSlot(): DfdStreamSlot {
        val slot = DfdStreamSlot()
        val idx = slotCount.getAndIncrement()
        if (idx < MAX_REGISTERED_SLOTS) {
            registeredSlots[idx] = slot
        }
        ensureWorkerStarted()
        return slot
    }

    /** Lock-free RT wakeup signal (zero allocations, zero locks). */
    fun signalReader() {
        if (wakePending.compareAndSet(false, true)) {
            val t = workerThread
            if (t != null) {
                LockSupport.unpark(t)
            }
        }
    }

    /**
     * Synchronous helper for offline WAV export and unit tests: immediately fulfills any pending
     * DFD page request on [slot] so deterministic offline rendering never misses a disk frame.
     */
    fun fulfillSlotSync(slot: DfdStreamSlot) {
        val req = slot.pendingRequestFrame.getAndSet(-1)
        if (req >= 0) {
            val scratch = ByteArray(DfdSampleSource.PAGE_FRAMES * 8)
            readPageIntoSlot(slot, req, scratch)
        }
    }

    private fun ensureWorkerStarted() {
        if (workerStarted.compareAndSet(false, true)) {
            val t = Thread({ runReaderLoop() }, "AuraSampler-DFD").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY + 1
            }
            workerThread = t
            t.start()
        }
    }

    private fun runReaderLoop() {
        // Reusable 64 KB I/O scratch buffer (max 8192 frames * 2 channels * 4 bytes = 65536 bytes)
        val scratch = ByteArray(DfdSampleSource.PAGE_FRAMES * 8)
        while (!Thread.currentThread().isInterrupted) {
            wakePending.set(false)
            var didWork = false
            val count = slotCount.get().coerceAtMost(MAX_REGISTERED_SLOTS)
            for (i in 0 until count) {
                val slot = registeredSlots[i] ?: continue
                val req = slot.pendingRequestFrame.getAndSet(-1)
                if (req >= 0) {
                    readPageIntoSlot(slot, req, scratch)
                    didWork = true
                }
            }
            if (!didWork && !wakePending.get()) {
                // Park up to 15 ms so thread sleeps with 0% CPU when idle
                LockSupport.parkNanos(15_000_000L)
            }
        }
    }

    private fun readPageIntoSlot(slot: DfdStreamSlot, startFrame: Int, scratch: ByteArray) {
        val genBefore = slot.generation.get()
        val dfd = slot.source ?: return
        if (startFrame < 0 || startFrame >= dfd.totalFrames) return
        val framesToRead = minOf(DfdSampleSource.PAGE_FRAMES, dfd.totalFrames - startFrame)
        if (framesToRead <= 0) return

        val targetPage = slot.nextWritePage and 1
        val dstL = if (targetPage == 0) slot.pageL0 else slot.pageL1
        val dstR = if (targetPage == 0) slot.pageR0 else slot.pageR1

        // Invalidate target page while filling
        if (targetPage == 0) {
            slot.p0Len = 0
            slot.p0Start = -1
        } else {
            slot.p1Len = 0
            slot.p1Start = -1
        }

        val gotFrames = try {
            RandomAccessFile(dfd.sourceFile, "r").use { raf ->
                val bytePos = dfd.dataOffsetBytes + startFrame.toLong() * dfd.frameBytes.toLong()
                if (bytePos < 0L || bytePos >= raf.length()) return
                raf.seek(bytePos)
                val maxBytes = minOf(framesToRead * dfd.frameBytes, scratch.size)
                var totalRead = 0
                while (totalRead < maxBytes) {
                    val n = raf.read(scratch, totalRead, maxBytes - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
                val decodedFrames = totalRead / dfd.frameBytes
                WavSampleDecoder.decodePcmChunkIntoShorts(
                    rawBuf = scratch,
                    frameCount = decodedFrames,
                    numChannels = dfd.numChannels,
                    bitsPerSample = dfd.bitsPerSample,
                    isFloat = dfd.isFloat,
                    outL = dstL,
                    outR = if (dfd.numChannels >= 2) dstR else null,
                    outOffset = 0
                )
                decodedFrames
            }
        } catch (_: Throwable) {
            0
        }

        // Discard if voice was rebound/released while disk read was in flight
        if (slot.generation.get() != genBefore || gotFrames <= 0) return

        if (targetPage == 0) {
            slot.p0Start = startFrame
            slot.p0Len = gotFrames
        } else {
            slot.p1Start = startFrame
            slot.p1Len = gotFrames
        }
        slot.nextWritePage = targetPage xor 1
    }
}
