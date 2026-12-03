package com.example.audio

/**
 * Snapshot models for the clickable header DSP CPU Profiler overlay.
 * Only allocated on the UI thread while the profiler popup is open (~350 ms interval);
 * RT audio threads write strictly into pre-allocated primitive LongArrays.
 */
data class FxCpuEntry(
    val fxId: Long,
    val name: String,
    val cpuPercent: Float,
    val isIdleBypassed: Boolean
)

data class TrackCpuEntry(
    val trackId: Long,
    val name: String,
    val instrumentName: String,
    val isMuted: Boolean,
    val isFrozen: Boolean = false,
    val activeVoices: Int,
    val instrumentCpuPercent: Float,
    val totalTrackCpuPercent: Float,
    val effects: List<FxCpuEntry>
)

data class CpuProfilerSnapshot(
    val totalCpuPercent: Int = 0,
    val xrunCount: Int = 0,
    val preLimPeak: Float = 0f,
    val totalVoices: Int = 0,
    val bufferFrames: Int = AudioEngine.DEFAULT_BLOCK_FRAMES,
    val blockRenderMs: Float = 0f,
    val blockBudgetMs: Float = 23.2f,
    val adpfActive: Boolean = false,
    val multiCoreActive: Boolean = false,
    val isFloatPcm: Boolean = true,
    val auxBusesCpuPercent: Float = 0f,
    val masterBusCpuPercent: Float = 0f,
    val tracks: List<TrackCpuEntry> = emptyList()
)
