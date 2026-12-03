package com.example.audio

import android.os.Process
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

/**
 * Strictly zero-allocation persistent DSP worker pool for parallel multi-track rendering.
 *
 * Design:
 * - Spawns 2–3 persistent threads with [Process.THREAD_PRIORITY_URGENT_AUDIO] at engine startup.
 * - Exposes each worker's native Linux `tid` ([Process.myTid]) so all audio threads can be
 *   enrolled together in a single Android ADPF [android.os.PerformanceHintManager.Session].
 * - Uses pre-allocated [Runnable] workers, [AtomicInteger] work-stealing dispatch, and
 *   [LockSupport.park]/[LockSupport.unpark] barriers — ZERO heap allocations or lambda objects
 *   per audio block.
 */
internal class MultiCoreTrackPool(
    private val executeTask: (taskIndex: Int) -> Unit
) {
    val workerCount: Int = (Runtime.getRuntime().availableProcessors().coerceIn(2, 4) - 1).coerceIn(2, 3)

    private val workerThreads = arrayOfNulls<Thread>(workerCount)
    private val workerTids = IntArray(workerCount)
    private val startupLatch = CountDownLatch(workerCount)

    @Volatile
    private var running = true

    @Volatile
    private var mainAudioThread: Thread? = null

    @Volatile
    private var currentEpoch = 0

    @Volatile
    private var currentTaskCount = 0

    private val nextTaskIdx = AtomicInteger(0)
    private val completedTasks = AtomicInteger(0)

    private val workerRunnables = Array(workerCount) { idx ->
        Runnable {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            } catch (_: Throwable) {
            }
            workerTids[idx] = Process.myTid()
            startupLatch.countDown()

            var seenEpoch = 0
            while (running) {
                val ep = currentEpoch
                if (ep == seenEpoch) {
                    LockSupport.park()
                    continue
                }
                seenEpoch = ep
                if (!running) break

                val total = currentTaskCount
                while (true) {
                    val tIdx = nextTaskIdx.getAndIncrement()
                    if (tIdx >= total) break
                    try {
                        executeTask(tIdx)
                    } catch (_: Throwable) {
                    }
                    if (completedTasks.incrementAndGet() >= total) {
                        val mainT = mainAudioThread
                        if (mainT != null) LockSupport.unpark(mainT)
                    }
                }
            }
        }
    }

    fun start(mainTid: Int): IntArray {
        for (i in 0 until workerCount) {
            val t = Thread(workerRunnables[i], "AuraDAW-DSP-W$i").apply {
                priority = Thread.MAX_PRIORITY
                isDaemon = true
                start()
            }
            workerThreads[i] = t
        }
        try {
            startupLatch.await(300L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
        val tids = IntArray(workerCount + 1)
        tids[0] = mainTid
        var validCount = 1
        for (i in 0 until workerCount) {
            val tid = workerTids[i]
            if (tid > 0) {
                tids[validCount++] = tid
            }
        }
        return if (validCount == tids.size) tids else tids.copyOf(validCount)
    }

    /**
     * Dispatches [taskCount] independent track render jobs across the worker pool AND executes
     * tasks on the calling RT audio thread simultaneously so zero cores sit idle.
     */
    fun runParallel(taskCount: Int) {
        if (taskCount <= 0) return
        if (taskCount == 1) {
            executeTask(0)
            return
        }
        mainAudioThread = Thread.currentThread()
        currentTaskCount = taskCount
        nextTaskIdx.set(0)
        completedTasks.set(0)
        currentEpoch++

        val wakeCount = minOf(workerCount, taskCount - 1)
        for (w in 0 until wakeCount) {
            val wt = workerThreads[w]
            if (wt != null) LockSupport.unpark(wt)
        }

        // Main RT thread also steals tasks to avoid context-switch stalls
        while (true) {
            val tIdx = nextTaskIdx.getAndIncrement()
            if (tIdx >= taskCount) break
            try {
                executeTask(tIdx)
            } catch (_: Throwable) {
            }
            completedTasks.incrementAndGet()
        }

        // Wait for remaining workers to finish (typically < 1 ms, woken immediately by last worker)
        var spin = 0
        while (completedTasks.get() < taskCount && running) {
            if (spin < 64) {
                spin++
                Thread.yield()
            } else {
                LockSupport.parkNanos(50_000L)
            }
        }
    }

    fun shutdown() {
        running = false
        currentEpoch++
        for (i in 0 until workerCount) {
            val wt = workerThreads[i]
            if (wt != null) LockSupport.unpark(wt)
        }
    }
}
