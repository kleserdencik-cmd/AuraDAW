package com.example.audio

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager

/**
 * Android Dynamic Performance Framework (ADPF) wrapper around [PerformanceHintManager] (API 31+).
 *
 * Keeps the RT audio thread and parallel DSP worker threads scheduled on high-performance big cores
 * (e.g., Cortex-A715 on MediaTek Dimensity / Snapdragon) instead of decaying onto LITTLE cores
 * after Android's initial Touch Boost expires.
 *
 * All hot-path calls ([reportWork]) are strictly zero-allocation.
 */
internal class AudioAdpfHelper(private val context: Context?) {

    @Volatile
    var isActive: Boolean = false
        private set

    private var session: Any? = null
    private var lastTargetNanos: Long = 0L

    fun openSession(tids: IntArray, targetDurationNanos: Long) {
        close()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val ctx = context ?: return
        if (tids.isEmpty() || targetDurationNanos <= 0L) return
        try {
            val manager = ctx.getSystemService(PerformanceHintManager::class.java) ?: return
            val created = manager.createHintSession(tids, targetDurationNanos)
            if (created != null) {
                session = created
                lastTargetNanos = targetDurationNanos
                isActive = true
            }
        } catch (_: Throwable) {
            session = null
            isActive = false
        }
    }

    fun updateTarget(targetDurationNanos: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (targetDurationNanos <= 0L || targetDurationNanos == lastTargetNanos) return
        val s = session as? PerformanceHintManager.Session ?: return
        try {
            s.updateTargetWorkDuration(targetDurationNanos)
            lastTargetNanos = targetDurationNanos
        } catch (_: Throwable) {
        }
    }

    fun reportWork(actualWorkNanos: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val s = session as? PerformanceHintManager.Session ?: return
        val clamped = if (actualWorkNanos < 1_000L) 1_000L else actualWorkNanos
        try {
            s.reportActualWorkDuration(clamped)
        } catch (_: Throwable) {
        }
    }

    fun close() {
        isActive = false
        val s = session
        session = null
        lastTargetNanos = 0L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && s is PerformanceHintManager.Session) {
            try {
                s.close()
            } catch (_: Throwable) {
            }
        }
    }
}
