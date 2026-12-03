package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.chords.AuraChordsMidiProcessor
import com.example.plugins.effects.StudioEffectAdapterInstance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Real-time multitrack PCM Audio Engine & Sequencer hosting modular [AuraInstrumentInstance]
 * and [AuraEffectInstance] cartridges via [AuraPluginRegistry].
 *
 * Real-time guarantees:
 * - Strictly ZERO per-block heap allocations or primitive boxing in the audio render loop.
 * - Strictly lock-free UI -> Audio parameter/graph delivery via [AtomicReference] & [ConcurrentLinkedQueue].
 * - [Process.THREAD_PRIORITY_URGENT_AUDIO] + Android ADPF ([android.os.PerformanceHintManager], API 31+)
 *   to keep RT & DSP worker threads on performance cores.
 * - True Mute (0% CPU / 0 voices on muted tracks) + FX Idle-Bypass (0% CPU after 1s silence).
 * - Multi-Core parallel track DSP rendering across 2–3 persistent URGENT_AUDIO worker threads.
 * - One-pole parameter smoothing on track/bus/master gain & pan (zero zipper noise).
 * - Strict `1e-15f` denormal flush, NaN/Infinity guard, 64-sample lookahead peak limiter,
 *   soft-knee safety (>0.85f), and hard `coerceIn(-1f, 1f)` before output.
 */
class AudioEngine(
    private val clipStore: AudioClipStore? = null,
    private val context: Context? = null
) {

    companion object {
        private const val MAX_BLOCK_FRAMES = 2048
        const val DEFAULT_BLOCK_FRAMES = 1024
        private const val TELEMETRY_WINDOW_MS = 250L
        private const val LIM_LOOKAHEAD = 64
        private const val LIM_LOOKAHEAD_MASK = LIM_LOOKAHEAD - 1
        private const val MAX_RT_TRACKS = 64
        private const val MAX_RT_FX_SLOTS = 256
        private const val MAX_FX_PER_TRACK = 16
        private const val MAX_RT_METERS = 128
        private const val MAX_RT_CELLS = 64
        private const val FX_IDLE_EPS = 1e-5f
        private const val FX_IDLE_BYPASS_SAMPLES = SAMPLE_RATE // 1.0 s of silence -> idle bypass

        // Precomputed 257-pt equal-power pan LUT for pan in [-1, +1] (zero cos/sin in audio loop)
        private const val PAN_LUT_SIZE = 256
        private val PAN_L_LUT = FloatArray(PAN_LUT_SIZE + 1) { i ->
            cos((i.toFloat() / PAN_LUT_SIZE) * (PI * 0.5)).toFloat() * 1.4142135f
        }
        private val PAN_R_LUT = FloatArray(PAN_LUT_SIZE + 1) { i ->
            sin((i.toFloat() / PAN_LUT_SIZE) * (PI * 0.5)).toFloat() * 1.4142135f
        }

        fun normalizeBufferFrames(frames: Int): Int = when {
            frames <= 512 -> 512
            frames >= 2048 -> 2048
            else -> 1024
        }
    }

    private class AudioTrackHandle(val track: AudioTrack, val isFloat: Boolean)

    private val graphRef = AtomicReference(AudioGraphSnapshot())
    private val masteringRef = AtomicReference(MasteringAssistantState())
    private val remixFxRef = AtomicReference(RemixFxState())
    private val auditionQueue = ConcurrentLinkedQueue<UmpEvent>()
    private val isRunning = AtomicBoolean(false)
    private val isPlayingAtomic = AtomicBoolean(false)

    // Configurable buffer size (512 / 1024 / 2048), defaults to 1024 (Balanced)
    @Volatile
    private var requestedBlockFrames: Int = DEFAULT_BLOCK_FRAMES
    private val recreateTrackRequested = AtomicBoolean(false)

    // Multi-Core parallel track DSP toggle (default ON)
    @Volatile
    private var multiCoreEnabled: Boolean = true

    // Android ADPF PerformanceHintManager helper (API 31+)
    private val adpf = AudioAdpfHelper(context)

    // Shared lock-free RT tables (exposed read-only for UI CPU profiler popup)
    private val tracksRt = TrackRtTable()
    private val fxRt = FxRtTable()

    // Per-block profiling accumulators (written on RT thread, read by UI profiler when open)
    @Volatile
    private var auxBusesRenderNs: Long = 0L

    @Volatile
    private var masterBusRenderNs: Long = 0L

    @Volatile
    private var lastBlockRenderNs: Long = 0L

    @Volatile
    private var lastBlockBudgetNs: Long = 23_219_955L

    @Volatile
    private var isFloatTrackRt: Boolean = true

    @Volatile
    private var multiCoreActiveRt: Boolean = false

    // Primitive sentinel (-1.0 = none) avoids boxed Double? allocations
    @Volatile
    private var pendingSeekBeat: Double = -1.0

    @Volatile
    private var pendingManualClickFreq: Float = 0f

    // Lock-free, zero-allocation live DSP telemetry primitives (written on RT thread, read by UI every 250 ms)
    @Volatile
    var telemetryCpuPercent: Int = 0
        private set

    @Volatile
    var telemetryXrunCount: Int = 0
        private set

    @Volatile
    var telemetryMasterPeakPreLim: Float = 0f
        private set

    @Volatile
    var telemetryActiveVoices: Int = 0
        private set

    @Volatile
    var telemetryBufferFrames: Int = DEFAULT_BLOCK_FRAMES
        private set

    @Volatile
    private var playheadBeatRt: Double = 0.0

    // Shared lock-free meter table (single writer RT thread, single reader off-RT 25 FPS bridge)
    private val metersRt = MeterRtTable()
    @Volatile
    private var lastEmittedIdleSilenceOffRt = false

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playheadBeat = MutableStateFlow(0.0)
    val playheadBeat: StateFlow<Double> = _playheadBeat.asStateFlow()

    private val _meterLevels = MutableStateFlow<Map<Long, StereoPeakLevel>>(emptyMap())
    val meterLevels: StateFlow<Map<Long, StereoPeakLevel>> = _meterLevels.asStateFlow()

    private val _peakHoldLevels = MutableStateFlow<Map<Long, StereoPeakLevel>>(emptyMap())
    val peakHoldLevels: StateFlow<Map<Long, StereoPeakLevel>> = _peakHoldLevels.asStateFlow()

    private val _cellProgress = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val cellProgress: StateFlow<Map<Long, Float>> = _cellProgress.asStateFlow()

    private val _cpuLoadPercent = MutableStateFlow(4)
    val cpuLoadPercent: StateFlow<Int> = _cpuLoadPercent.asStateFlow()

    private val resetPeakHoldRequested = AtomicBoolean(false)

    private var audioThread: Thread? = null

    fun setBufferFrames(frames: Int) {
        val normalized = normalizeBufferFrames(frames)
        if (normalized != requestedBlockFrames) {
            requestedBlockFrames = normalized
            telemetryBufferFrames = normalized
            recreateTrackRequested.set(true)
        }
    }

    fun setMultiCoreEnabled(enabled: Boolean) {
        multiCoreEnabled = enabled
    }

    /** Zero-allocation reader for the header DSP telemetry badge (called on UI every 250 ms). */
    fun readDspTelemetry(outInts: IntArray, outPeak: FloatArray) {
        outInts[0] = telemetryCpuPercent
        outInts[1] = telemetryXrunCount
        outInts[2] = telemetryActiveVoices
        outInts[3] = telemetryBufferFrames
        outPeak[0] = telemetryMasterPeakPreLim
    }

    /** Zero-allocation lock-free reader for AuraOrbit 60fps ring/Fugue visualizers. */
    fun readAuraOrbitTelemetry(
        trackId: Long,
        outRingSteps: IntArray,
        outRingHitNanos: LongArray,
        outFugueSteps: IntArray,
        outFugueHitNanos: LongArray
    ) {
        val slot = tracksRt.findSlot(trackId)
        val proc = if (slot >= 0) tracksRt.orbitProcessors[slot] else null
        if (proc == null) {
            for (i in 0 until 4) {
                outRingSteps[i] = -1
                outFugueSteps[i] = -1
            }
            return
        }
        for (i in 0 until 4) {
            outRingSteps[i] = proc.liveRingStep[i]
            outRingHitNanos[i] = proc.liveRingHitNanos[i]
            outFugueSteps[i] = proc.liveFugueStep[i]
            outFugueHitNanos[i] = proc.liveFugueHitNanos[i]
        }
    }

    /**
     * Reads a detailed per-track & per-FX CPU profiler snapshot strictly OFF the RT audio thread
     * (only polled every ~350 ms while the clickable CPU Profiler popup is open).
     */
    fun readCpuProfilerSnapshot(): CpuProfilerSnapshot {
        val graph = graphRef.get()
        val budgetNs = lastBlockBudgetNs.coerceAtLeast(1_000_000L).toDouble()
        val toPct: (Long) -> Float = { ns -> ((ns / budgetNs) * 100.0).toFloat().coerceIn(0f, 199.9f) }

        val trackEntries = ArrayList<TrackCpuEntry>(graph.tracks.size)
        for (tr in graph.tracks) {
            if (!tr.isEnabled || tr.isStackMaster) continue
            val slot = tracksRt.findSlot(tr.trackId)
            val isMuted = if (slot >= 0) tracksRt.isMutedRt[slot] else tr.isMuted
            val isFrozen = tr.isFrozen && !tr.frozenAudioPath.isNullOrBlank()
            val voices = if (slot >= 0 && !isMuted && !isFrozen) tracksRt.activeVoicesRt[slot] else 0
            val instPct = if (slot >= 0 && !isMuted) toPct(tracksRt.instRenderNs[slot]) else 0f
            val totalPct = if (slot >= 0 && !isMuted) toPct(tracksRt.totalTrackNs[slot]) else 0f
            val instLabel = if (isFrozen) "❄ Frozen Audio" else AuraPluginRegistry.getInstrumentDescriptor(tr.instrumentPluginId).name

            val fxList = ArrayList<FxCpuEntry>(if (isFrozen) 0 else tr.effects.size)
            if (!isFrozen) {
                for (fx in tr.effects) {
                    if (!fx.isEnabled) continue
                    val fxSlot = fxRt.findSlot(tr.trackId, fx.id)
                    val fxName = AuraPluginRegistry.getEffectDescriptor(fx.pluginId).name
                    val idle = if (fxSlot >= 0) fxRt.idleBypassed[fxSlot] else false
                    val fxPct = if (fxSlot >= 0 && !isMuted && !idle) toPct(fxRt.renderNs[fxSlot]) else 0f
                    fxList.add(
                        FxCpuEntry(
                            fxId = fx.id,
                            name = fxName,
                            cpuPercent = fxPct,
                            isIdleBypassed = idle && !isMuted
                        )
                    )
                }
            }
            trackEntries.add(
                TrackCpuEntry(
                    trackId = tr.trackId,
                    name = tr.trackName.ifBlank { "Track ${tr.trackId}" },
                    instrumentName = instLabel,
                    isMuted = isMuted,
                    isFrozen = isFrozen,
                    activeVoices = voices,
                    instrumentCpuPercent = instPct,
                    totalTrackCpuPercent = totalPct,
                    effects = fxList
                )
            )
        }
        return CpuProfilerSnapshot(
            totalCpuPercent = telemetryCpuPercent,
            xrunCount = telemetryXrunCount,
            preLimPeak = telemetryMasterPeakPreLim,
            totalVoices = telemetryActiveVoices,
            bufferFrames = telemetryBufferFrames,
            blockRenderMs = (lastBlockRenderNs / 1_000_000.0).toFloat(),
            blockBudgetMs = (budgetNs / 1_000_000.0).toFloat(),
            adpfActive = adpf.isActive,
            multiCoreActive = multiCoreEnabled && multiCoreActiveRt,
            isFloatPcm = isFloatTrackRt,
            auxBusesCpuPercent = toPct(auxBusesRenderNs),
            masterBusCpuPercent = toPct(masterBusRenderNs),
            tracks = trackEntries
        )
    }

    /**
     * Publishes meter, playhead, and CPU snapshots to StateFlows strictly OFF the RT audio thread
     * (called at ~25 FPS from ViewModel on Dispatchers.Default so RT audio loop has ZERO GC pressure).
     */
    fun publishUiSnapshotsOffRt() {
        val beat = playheadBeatRt
        if (_playheadBeat.value != beat) {
            _playheadBeat.value = beat
        }
        val cpu = telemetryCpuPercent
        if (_cpuLoadPercent.value != cpu) {
            _cpuLoadPercent.value = cpu
        }
        val playing = isPlayingAtomic.get()
        val anyMeterActive = metersRt.hasAnyActiveMeter()
        val isIdleSilent = !playing && !anyMeterActive && metersRt.cellCount == 0
        if (!isIdleSilent) {
            lastEmittedIdleSilenceOffRt = false
            _meterLevels.value = metersRt.snapshotSmoothMap()
            _peakHoldLevels.value = metersRt.snapshotHoldMap()
            _cellProgress.value = metersRt.snapshotCellMap()
        } else if (!lastEmittedIdleSilenceOffRt) {
            lastEmittedIdleSilenceOffRt = true
            _meterLevels.value = emptyMap()
            _peakHoldLevels.value = metersRt.snapshotHoldMap()
            _cellProgress.value = emptyMap()
        }
    }

    fun resetAllPeakHolds() {
        resetPeakHoldRequested.set(true)
        _peakHoldLevels.value = emptyMap()
    }

    fun startEngine() {
        if (!isRunning.compareAndSet(false, true)) return
        audioThread = Thread(::audioLoop, "AuraDAW-AudioRT").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun release() {
        isPlayingAtomic.set(false)
        _isPlaying.value = false
        isRunning.set(false)
        audioThread?.join(500)
        audioThread = null
    }

    fun updateGraph(snapshot: AudioGraphSnapshot) {
        graphRef.set(snapshot)
    }

    fun updateMasteringState(state: MasteringAssistantState) {
        masteringRef.set(state)
    }

    fun updateRemixFxState(state: RemixFxState) {
        remixFxRef.set(state)
    }

    fun play() {
        if (!isRunning.get()) startEngine()
        isPlayingAtomic.set(true)
        _isPlaying.value = true
    }

    fun pause() {
        isPlayingAtomic.set(false)
        _isPlaying.value = false
        auditionQueue.add(UmpEvent.AllNotesOff(null))
    }

    fun stop() {
        isPlayingAtomic.set(false)
        _isPlaying.value = false
        pendingSeekBeat = 0.0
        playheadBeatRt = 0.0
        _playheadBeat.value = 0.0
        _cellProgress.value = emptyMap()
        auditionQueue.add(UmpEvent.AllNotesOff(null))
    }

    fun seekToBeat(beat: Double) {
        val clamped = beat.coerceAtLeast(0.0)
        pendingSeekBeat = clamped
        playheadBeatRt = clamped
        _playheadBeat.value = clamped
        auditionQueue.add(UmpEvent.AllNotesOff(null))
    }

    fun auditionNoteOn(trackId: Long, pitch: Int, velocity: Int = 105, bypassMidiFx: Boolean = false) {
        if (!isRunning.get()) startEngine()
        auditionQueue.add(
            UmpEvent.NoteOn(
                trackId = trackId,
                pitch = pitch.coerceIn(0, 127),
                velocity = (velocity.coerceIn(1, 127) / 127f),
                bypassMidiFx = bypassMidiFx
            )
        )
    }

    fun auditionNoteOff(trackId: Long, pitch: Int, bypassMidiFx: Boolean = false) {
        auditionQueue.add(
            UmpEvent.NoteOff(
                trackId = trackId,
                pitch = pitch.coerceIn(0, 127),
                bypassMidiFx = bypassMidiFx
            )
        )
    }

    fun setPitchBend(trackId: Long, semitones: Float) {
        if (!isRunning.get()) startEngine()
        auditionQueue.add(UmpEvent.PitchBend(trackId = trackId, semitones = semitones.coerceIn(-12f, 12f)))
    }

    fun setSustain(trackId: Long, pressed: Boolean) {
        if (!isRunning.get()) startEngine()
        auditionQueue.add(UmpEvent.Sustain(trackId = trackId, pressed = pressed))
    }

    fun setControlChange(trackId: Long, cc: Int, value01: Float) {
        if (cc !in 0..127) return
        if (!isRunning.get()) startEngine()
        auditionQueue.add(UmpEvent.ControlChange(trackId = trackId, cc = cc, value01 = value01.coerceIn(0f, 1f)))
    }

    fun triggerCountInClick(accent: Boolean) {
        if (!isRunning.get()) startEngine()
        pendingManualClickFreq = if (accent) 1480f else 980f
    }

    private fun createAudioTrack(blockFrames: Int): AudioTrackHandle? {
        val perfMode = if (blockFrames < 2048) {
            AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
        } else {
            AudioTrack.PERFORMANCE_MODE_NONE
        }
        // Prefer native 32-bit float PCM (API 23+) to eliminate PCM16 quantization & conversion overhead
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val minBufFloat = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_FLOAT
                ).coerceAtLeast(blockFrames * 8)
                val targetBufFloat = maxOf(minBufFloat * 2, blockFrames * 8 * 4)
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(targetBufFloat)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(perfMode)
                }
                val track = builder.build()
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    return AudioTrackHandle(track, isFloat = true)
                } else {
                    track.release()
                }
            } catch (_: Exception) {
                // Fall back to PCM16 below
            }
        }
        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(blockFrames * 4)
            val targetBuf = maxOf(minBuf * 2, blockFrames * 4 * 4)
            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(targetBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(perfMode)
            }
            val track = builder.build()
            AudioTrackHandle(track, isFloat = false)
        } catch (_: Exception) {
            null
        }
    }

    private fun computeEffectiveBpm(graph: AudioGraphSnapshot, beat: Double): Double {
        if (graph.tempoTrackDeactivated) return graph.bpm.coerceIn(40.0, 240.0)
        val events = graph.globalTempoEvents
        if (events.isEmpty()) return graph.bpm.coerceIn(40.0, 240.0)
        var prevIdx = -1
        for (i in 0 until events.size) {
            if (events[i].startBeat <= beat) prevIdx = i else break
        }
        if (prevIdx < 0) return graph.bpm.coerceIn(40.0, 240.0)
        val cur = events[prevIdx]
        val next = if (prevIdx + 1 < events.size) events[prevIdx + 1] else null
        if (next != null && abs(cur.curve) > 0.01f && next.startBeat > cur.startBeat) {
            val t = ((beat - cur.startBeat) / (next.startBeat - cur.startBeat)).coerceIn(0.0, 1.0)
            val expPow = 2.0.pow(-cur.curve.coerceIn(-1f, 1f).toDouble() * 1.8)
            val shaped = t.pow(expPow)
            return (cur.bpm + (next.bpm - cur.bpm) * shaped).coerceIn(40.0, 240.0)
        }
        return cur.bpm.coerceIn(40.0, 240.0)
    }

    /**
     * Smoothly ramps gain & pan across [frames] using LUT equal-power pan law (zero zipper noise, zero trig).
     */
    private fun mixWithPanAndGainSmoothed(
        srcL: FloatArray,
        srcR: FloatArray,
        dstL: FloatArray,
        dstR: FloatArray,
        frames: Int,
        startGain: Float,
        endGain: Float,
        startPan: Float,
        endPan: Float,
        panMode: com.example.data.PanMode,
        spread: Float,
        outPeaks: FloatArray
    ) {
        val idxStart = ((startPan.coerceIn(-1f, 1f) + 1f) * 0.5f * PAN_LUT_SIZE).toInt().coerceIn(0, PAN_LUT_SIZE)
        val idxEnd = ((endPan.coerceIn(-1f, 1f) + 1f) * 0.5f * PAN_LUT_SIZE).toInt().coerceIn(0, PAN_LUT_SIZE)
        var gL = PAN_L_LUT[idxStart] * startGain
        var gR = PAN_R_LUT[idxStart] * startGain
        val targetGL = PAN_L_LUT[idxEnd] * endGain
        val targetGR = PAN_R_LUT[idxEnd] * endGain
        val invFrames = if (frames > 0) 1f / frames.toFloat() else 0f
        val stepGL = (targetGL - gL) * invFrames
        val stepGR = (targetGR - gR) * invFrames

        var peakL = 0f
        var peakR = 0f
        if (panMode == com.example.data.PanMode.STEREO_PAN) {
            val sp = spread.coerceIn(-1f, 1f)
            val swap = sp < 0f
            val width = abs(sp)
            for (i in 0 until frames) {
                val rawL = if (swap) srcR[i] else srcL[i]
                val rawR = if (swap) srcL[i] else srcR[i]
                val mid = (rawL + rawR) * 0.5f
                val side = (rawL - rawR) * 0.5f * width
                val sL = (mid + side) * gL
                val sR = (mid - side) * gR
                dstL[i] += sL
                dstR[i] += sR
                val aL = abs(sL)
                val aR = abs(sR)
                if (aL > peakL) peakL = aL
                if (aR > peakR) peakR = aR
                gL += stepGL
                gR += stepGR
            }
        } else {
            for (i in 0 until frames) {
                val sL = srcL[i] * gL
                val sR = srcR[i] * gR
                dstL[i] += sL
                dstR[i] += sR
                val aL = abs(sL)
                val aR = abs(sR)
                if (aL > peakL) peakL = aL
                if (aR > peakR) peakR = aR
                gL += stepGL
                gR += stepGR
            }
        }
        outPeaks[0] = peakL
        outPeaks[1] = peakR
    }

    /** Zero-allocation primitive slot table for per-track DSP instances, disjoint parallel buffers & CPU profiling. */
    private class TrackRtTable {
        val ids = LongArray(MAX_RT_TRACKS)
        val instruments = arrayOfNulls<AuraInstrumentInstance>(MAX_RT_TRACKS)
        val loadedLibPaths = arrayOfNulls<String>(MAX_RT_TRACKS)
        val loadedPresetKeys = arrayOfNulls<String>(MAX_RT_TRACKS)
        val hasLoadedLib = BooleanArray(MAX_RT_TRACKS)
        val lastParamsRef = arrayOfNulls<Map<String, Float>>(MAX_RT_TRACKS)
        val lastCutoff = FloatArray(MAX_RT_TRACKS) { Float.NaN }
        val midiProcessors = arrayOfNulls<AuraChordsMidiProcessor>(MAX_RT_TRACKS)
        val orbitProcessors = arrayOfNulls<com.example.plugins.orbit.AuraOrbitMidiProcessor>(MAX_RT_TRACKS)
        val mpeDrivers = arrayOfNulls<TrackMpeDriver>(MAX_RT_TRACKS)
        val smoothGain = FloatArray(MAX_RT_TRACKS)
        val smoothPan = FloatArray(MAX_RT_TRACKS)
        val gainInit = BooleanArray(MAX_RT_TRACKS)

        // Disjoint per-track stereo buffers & region scratch list (lazily allocated once per track for lock-free Multi-Core DSP)
        val outL = arrayOfNulls<FloatArray>(MAX_RT_TRACKS)
        val outR = arrayOfNulls<FloatArray>(MAX_RT_TRACKS)
        val singleRegionBuf = arrayOfNulls<ArrayList<ScheduledAudioRegion>>(MAX_RT_TRACKS)

        // True Mute & Frozen state + per-track CPU profiler timings
        val wasMuted = BooleanArray(MAX_RT_TRACKS)
        val isMutedRt = BooleanArray(MAX_RT_TRACKS)
        val wasFrozen = BooleanArray(MAX_RT_TRACKS)
        val isFrozenRt = BooleanArray(MAX_RT_TRACKS)
        val frozenExpectedSample = LongArray(MAX_RT_TRACKS) { Long.MIN_VALUE }
        val frozenPrevOutL = FloatArray(MAX_RT_TRACKS)
        val frozenPrevOutR = FloatArray(MAX_RT_TRACKS)
        val instRenderNs = LongArray(MAX_RT_TRACKS)
        val totalTrackNs = LongArray(MAX_RT_TRACKS)
        val activeVoicesRt = IntArray(MAX_RT_TRACKS)

        @Volatile
        var count = 0

        fun findSlot(trackId: Long): Int {
            val c = count
            for (i in 0 until c) {
                if (ids[i] == trackId) return i
            }
            return -1
        }

        fun getOrAllocateSlot(trackId: Long): Int {
            val existing = findSlot(trackId)
            if (existing >= 0) return existing
            if (count >= MAX_RT_TRACKS) return MAX_RT_TRACKS - 1
            val idx = count
            ids[idx] = trackId
            instruments[idx] = null
            loadedLibPaths[idx] = null
            loadedPresetKeys[idx] = null
            hasLoadedLib[idx] = false
            lastParamsRef[idx] = null
            lastCutoff[idx] = Float.NaN
            midiProcessors[idx] = null
            orbitProcessors[idx] = null
            mpeDrivers[idx] = null
            smoothGain[idx] = 0f
            smoothPan[idx] = 0f
            gainInit[idx] = false
            if (outL[idx] == null) outL[idx] = FloatArray(MAX_BLOCK_FRAMES)
            if (outR[idx] == null) outR[idx] = FloatArray(MAX_BLOCK_FRAMES)
            if (singleRegionBuf[idx] == null) singleRegionBuf[idx] = ArrayList(1)
            wasMuted[idx] = false
            isMutedRt[idx] = false
            wasFrozen[idx] = false
            isFrozenRt[idx] = false
            frozenExpectedSample[idx] = Long.MIN_VALUE
            frozenPrevOutL[idx] = 0f
            frozenPrevOutR[idx] = 0f
            instRenderNs[idx] = 0L
            totalTrackNs[idx] = 0L
            activeVoicesRt[idx] = 0
            count = idx + 1
            return idx
        }

        fun resetAll() {
            val c = count
            for (i in 0 until c) {
                instruments[i] = null
                loadedLibPaths[i] = null
                loadedPresetKeys[i] = null
                hasLoadedLib[i] = false
                lastParamsRef[i] = null
                lastCutoff[i] = Float.NaN
                midiProcessors[i] = null
                orbitProcessors[i] = null
                mpeDrivers[i] = null
                smoothGain[i] = 0f
                smoothPan[i] = 0f
                gainInit[i] = false
                wasMuted[i] = false
                isMutedRt[i] = false
                instRenderNs[i] = 0L
                totalTrackNs[i] = 0L
                activeVoicesRt[i] = 0
            }
            count = 0
        }
    }

    /** Zero-allocation primitive slot table for insert/bus/master FX instances with Idle-Bypass & CPU profiling. */
    private class FxRtTable {
        val keys = LongArray(MAX_RT_FX_SLOTS)
        val instances = arrayOfNulls<AuraEffectInstance>(MAX_RT_FX_SLOTS)
        val lastParamsRef = arrayOfNulls<Map<String, Float>>(MAX_RT_FX_SLOTS)
        val lastP1 = FloatArray(MAX_RT_FX_SLOTS) { Float.NaN }
        val lastP2 = FloatArray(MAX_RT_FX_SLOTS) { Float.NaN }
        val lastP3 = FloatArray(MAX_RT_FX_SLOTS) { Float.NaN }
        val silentSamples = IntArray(MAX_RT_FX_SLOTS)
        val idleBypassed = BooleanArray(MAX_RT_FX_SLOTS)
        val renderNs = LongArray(MAX_RT_FX_SLOTS)

        @Volatile
        var count = 0

        fun findSlot(ownerId: Long, fxId: Long): Int {
            val key = ((ownerId and 0xFFFF_FFFFL) shl 32) or (fxId and 0xFFFF_FFFFL)
            val c = count
            for (i in 0 until c) {
                if (keys[i] == key) return i
            }
            return -1
        }

        fun getOrAllocateSlot(ownerId: Long, fxId: Long): Int {
            val key = ((ownerId and 0xFFFF_FFFFL) shl 32) or (fxId and 0xFFFF_FFFFL)
            val c = count
            for (i in 0 until c) {
                if (keys[i] == key) return i
            }
            if (c >= MAX_RT_FX_SLOTS) return MAX_RT_FX_SLOTS - 1
            keys[c] = key
            instances[c] = null
            lastParamsRef[c] = null
            lastP1[c] = Float.NaN
            lastP2[c] = Float.NaN
            lastP3[c] = Float.NaN
            silentSamples[c] = 0
            idleBypassed[c] = false
            renderNs[c] = 0L
            count = c + 1
            return c
        }

        fun resetAll() {
            val c = count
            for (i in 0 until c) {
                instances[i] = null
                lastParamsRef[i] = null
                lastP1[i] = Float.NaN
                lastP2[i] = Float.NaN
                lastP3[i] = Float.NaN
                silentSamples[i] = 0
                idleBypassed[i] = false
                renderNs[i] = 0L
            }
            count = 0
        }
    }

    /** Zero-allocation primitive meter table (eliminates 2–4 StereoPeakLevel allocations per track every block!). */
    private class MeterRtTable {
        val ids = LongArray(MAX_RT_METERS)
        val smoothL = FloatArray(MAX_RT_METERS)
        val smoothR = FloatArray(MAX_RT_METERS)
        val holdL = FloatArray(MAX_RT_METERS)
        val holdR = FloatArray(MAX_RT_METERS)
        @Volatile var count = 0

        val cellIds = LongArray(MAX_RT_CELLS)
        val cellProg = FloatArray(MAX_RT_CELLS)
        @Volatile var cellCount = 0

        fun clearPeakHolds() {
            for (i in 0 until count) {
                holdL[i] = 0f
                holdR[i] = 0f
            }
        }

        fun clearCells() {
            cellCount = 0
        }

        fun recordCellProgress(cellId: Long, progress: Float) {
            for (i in 0 until cellCount) {
                if (cellIds[i] == cellId) {
                    cellProg[i] = progress
                    return
                }
            }
            if (cellCount < MAX_RT_CELLS) {
                cellIds[cellCount] = cellId
                cellProg[cellCount] = progress
                cellCount++
            }
        }

        fun updateMeter(id: Long, peakL: Float, peakR: Float) {
            var idx = -1
            for (i in 0 until count) {
                if (ids[i] == id) {
                    idx = i
                    break
                }
            }
            if (idx < 0) {
                if (count >= MAX_RT_METERS) return
                idx = count++
                ids[idx] = id
                smoothL[idx] = 0f
                smoothR[idx] = 0f
                holdL[idx] = 0f
                holdR[idx] = 0f
            }
            val cL = peakL.coerceIn(0f, 1.5f)
            val cR = peakR.coerceIn(0f, 1.5f)
            val nextL = maxOf(cL, smoothL[idx] * 0.84f)
            val nextR = maxOf(cR, smoothR[idx] * 0.84f)
            smoothL[idx] = if (nextL < 1e-6f) 0f else nextL
            smoothR[idx] = if (nextR < 1e-6f) 0f else nextR
            if (peakL > holdL[idx]) holdL[idx] = peakL
            if (peakR > holdR[idx]) holdR[idx] = peakR
        }

        fun zeroMeter(id: Long) {
            for (i in 0 until count) {
                if (ids[i] == id) {
                    smoothL[i] = 0f
                    smoothR[i] = 0f
                    return
                }
            }
        }

        fun hasAnyActiveMeter(): Boolean {
            for (i in 0 until count) {
                if (smoothL[i] > 0.0015f || smoothR[i] > 0.0015f) return true
            }
            return false
        }

        fun snapshotSmoothMap(): Map<Long, StereoPeakLevel> {
            val map = HashMap<Long, StereoPeakLevel>(count + 4)
            for (i in 0 until count) {
                map[ids[i]] = StereoPeakLevel(smoothL[i], smoothR[i])
            }
            return map
        }

        fun snapshotHoldMap(): Map<Long, StereoPeakLevel> {
            val map = HashMap<Long, StereoPeakLevel>(count + 4)
            for (i in 0 until count) {
                map[ids[i]] = StereoPeakLevel(holdL[i], holdR[i])
            }
            return map
        }

        fun snapshotCellMap(): Map<Long, Float> {
            if (cellCount == 0) return emptyMap()
            val map = HashMap<Long, Float>(cellCount + 2)
            for (i in 0 until cellCount) {
                map[cellIds[i]] = cellProg[i]
            }
            return map
        }
    }

    private fun audioLoop() {
        // Real-time URGENT audio thread priority prevents OS scheduling underruns
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Exception) {
        }

        tracksRt.resetAll()
        fxRt.resetAll()

        var activeBlockFrames = requestedBlockFrames
        telemetryBufferFrames = activeBlockFrames
        var trackHandle = createAudioTrack(activeBlockFrames)
        isFloatTrackRt = trackHandle?.isFloat == true
        try {
            trackHandle?.track?.play()
        } catch (_: Exception) {
        }

        val busSmoothGain = FloatArray(9)
        val busSmoothPan = FloatArray(9)
        val busGainInit = BooleanArray(9)

        val remixFxProcessor = RemixFxProcessor(SAMPLE_RATE)
        val masteringProcessor = MasteringBusProcessor()
        val klopfgeist = KlopfgeistSynthesizer(SAMPLE_RATE)

        fun getMidiProcessor(slot: Int, track: TrackGraphSpec, inst: AuraInstrumentInstance?): AuraChordsMidiProcessor {
            var proc = tracksRt.midiProcessors[slot]
            if (proc == null) {
                proc = AuraChordsMidiProcessor()
                tracksRt.midiProcessors[slot] = proc
            }
            proc.updateConfig(track.auraChordsConfig, inst)
            return proc
        }

        fun getOrbitProcessor(
            slot: Int,
            track: TrackGraphSpec,
            inst: AuraInstrumentInstance?,
            downstreamChords: AuraChordsMidiProcessor?
        ): com.example.plugins.orbit.AuraOrbitMidiProcessor {
            var proc = tracksRt.orbitProcessors[slot]
            if (proc == null) {
                proc = com.example.plugins.orbit.AuraOrbitMidiProcessor()
                tracksRt.orbitProcessors[slot] = proc
            }
            proc.updateConfig(track.orbitConfig, inst, downstreamChords)
            return proc
        }

        fun getMpeDriver(slot: Int): TrackMpeDriver {
            var drv = tracksRt.mpeDrivers[slot]
            if (drv == null) {
                drv = TrackMpeDriver()
                tracksRt.mpeDrivers[slot] = drv
            }
            return drv
        }

        fun getOrCreateInstrument(slot: Int, track: TrackGraphSpec): AuraInstrumentInstance {
            val resolvedId = AuraPluginRegistry.resolveInstrumentId(track.instrumentPluginId)
            val existing = tracksRt.instruments[slot]
            val inst = if (existing != null && existing.pluginId == resolvedId) {
                existing
            } else {
                AuraPluginRegistry.createInstrument(resolvedId, SAMPLE_RATE.toFloat()).also {
                    tracksRt.instruments[slot] = it
                    tracksRt.hasLoadedLib[slot] = false
                    tracksRt.loadedLibPaths[slot] = null
                    tracksRt.loadedPresetKeys[slot] = null
                    tracksRt.lastParamsRef[slot] = null
                    tracksRt.lastCutoff[slot] = Float.NaN
                }
            }
            val libPath = track.instrumentLibraryPath
            val presetKey = track.instrumentPresetId
            if (!tracksRt.hasLoadedLib[slot] ||
                tracksRt.loadedLibPaths[slot] != libPath ||
                tracksRt.loadedPresetKeys[slot] != presetKey
            ) {
                tracksRt.hasLoadedLib[slot] = true
                tracksRt.loadedLibPaths[slot] = libPath
                tracksRt.loadedPresetKeys[slot] = presetKey
                val (bank, preset) = com.example.plugins.sampler.SamplerPresetRef.parseBankPreset(presetKey)
                inst.loadLibraryAsset(libPath, bank, preset)
            }
            return inst
        }

        fun syncInstrumentParamsIfChanged(slot: Int, inst: AuraInstrumentInstance, params: Map<String, Float>, effCutoff: Float) {
            if (tracksRt.lastParamsRef[slot] !== params) {
                tracksRt.lastParamsRef[slot] = params
                for ((pId, pVal) in params) {
                    inst.setParameter(pId, if (pId == "cutoff") effCutoff else pVal)
                }
                tracksRt.lastCutoff[slot] = effCutoff
            } else if (tracksRt.lastCutoff[slot] != effCutoff) {
                tracksRt.lastCutoff[slot] = effCutoff
                inst.setParameter("cutoff", effCutoff)
            }
        }

        /**
         * Phase 1 (main RT thread only): resolves/creates effect slot & pushes changed params.
         * Any parameter mutation wakes the effect out of FX Idle-Bypass immediately.
         */
        fun prepareEffectSlot(
            ownerId: Long,
            fx: InsertFxSpec,
            bpm: Double,
            playheadBeat: Double,
            isPlaying: Boolean
        ): Int {
            val resolvedFxId = AuraPluginRegistry.resolveEffectId(fx.pluginId)
            val slot = fxRt.getOrAllocateSlot(ownerId, fx.id)
            val existing = fxRt.instances[slot]
            var paramsChanged = false
            val proc = if (existing != null && existing.pluginId == resolvedFxId) {
                existing
            } else {
                paramsChanged = true
                AuraPluginRegistry.createEffect(resolvedFxId, SAMPLE_RATE.toFloat()).also {
                    fxRt.instances[slot] = it
                    fxRt.lastParamsRef[slot] = null
                    fxRt.lastP1[slot] = Float.NaN
                    fxRt.lastP2[slot] = Float.NaN
                    fxRt.lastP3[slot] = Float.NaN
                    fxRt.silentSamples[slot] = 0
                    fxRt.idleBypassed[slot] = false
                }
            }
            proc.setTransport(bpm, playheadBeat, isPlaying)
            val params = fx.params
            if (params.isNotEmpty()) {
                if (fxRt.lastParamsRef[slot] !== params) {
                    fxRt.lastParamsRef[slot] = params
                    paramsChanged = true
                    for ((pId, pVal) in params) {
                        proc.setParameter(pId, pVal)
                    }
                }
            } else {
                if (fxRt.lastP1[slot] != fx.param1) {
                    fxRt.lastP1[slot] = fx.param1
                    paramsChanged = true
                    proc.setParameter("param1", fx.param1)
                }
                if (fxRt.lastP2[slot] != fx.param2) {
                    fxRt.lastP2[slot] = fx.param2
                    paramsChanged = true
                    proc.setParameter("param2", fx.param2)
                }
                if (fxRt.lastP3[slot] != fx.param3) {
                    fxRt.lastP3[slot] = fx.param3
                    paramsChanged = true
                    proc.setParameter("param3", fx.param3)
                }
            }
            if (proc is StudioEffectAdapterInstance) {
                proc.setExtendedConfig(fx.extConfig)
            }
            if (paramsChanged) {
                fxRt.silentSamples[slot] = 0
                fxRt.idleBypassed[slot] = false
            }
            return slot
        }

        /**
         * Phase 2 (thread-safe per disjoint slot): runs prepared FX with automatic Idle-Bypass (0% CPU after 1s silence)
         * and records EMA execution time into [fxRt.renderNs].
         */
        fun runPreparedEffect(slot: Int, bufL: FloatArray, bufR: FloatArray, frames: Int) {
            val proc = fxRt.instances[slot] ?: return
            var inPeak = 0f
            for (i in 0 until frames) {
                val aL = abs(bufL[i])
                val aR = abs(bufR[i])
                if (aL > inPeak) inPeak = aL
                if (aR > inPeak) inPeak = aR
            }
            if (inPeak < FX_IDLE_EPS && fxRt.idleBypassed[slot]) {
                fxRt.renderNs[slot] = 0L
                return
            }

            val t0 = System.nanoTime()
            proc.processStereo(bufL, bufR, frames)
            val elapsed = System.nanoTime() - t0
            val prev = fxRt.renderNs[slot]
            fxRt.renderNs[slot] = if (prev == 0L) elapsed else (prev * 3L + elapsed) ushr 2

            var outPeak = 0f
            for (i in 0 until frames) {
                val aL = abs(bufL[i])
                val aR = abs(bufR[i])
                if (aL > outPeak) outPeak = aL
                if (aR > outPeak) outPeak = aR
            }
            if (inPeak < FX_IDLE_EPS && outPeak < FX_IDLE_EPS) {
                val nextSilent = fxRt.silentSamples[slot] + frames
                fxRt.silentSamples[slot] = nextSilent
                if (nextSilent >= FX_IDLE_BYPASS_SAMPLES) {
                    fxRt.idleBypassed[slot] = true
                }
            } else {
                fxRt.silentSamples[slot] = 0
                fxRt.idleBypassed[slot] = false
            }
        }

        fun resetAllActivePlaybackState() {
            val c = tracksRt.count
            for (i in 0 until c) {
                tracksRt.mpeDrivers[i]?.reset()
                tracksRt.orbitProcessors[i]?.reset(null)
                tracksRt.midiProcessors[i]?.reset(null)
                tracksRt.instruments[i]?.allNotesOff()
            }
        }

        // Pre-allocated parallel task descriptor arrays (strictly zero allocation per block!)
        val taskTrackIdx = IntArray(MAX_RT_TRACKS)
        val taskSlot = IntArray(MAX_RT_TRACKS)
        val taskEffVol = FloatArray(MAX_RT_TRACKS)
        val taskEffPan = FloatArray(MAX_RT_TRACKS)
        val taskHasCurves = BooleanArray(MAX_RT_TRACKS)
        val taskFxSlots = Array(MAX_RT_TRACKS) { IntArray(MAX_FX_PER_TRACK) }
        val taskFxCount = IntArray(MAX_RT_TRACKS)

        // Per-track automation scratch evaluated once per block before MIDI dispatch (True Mute)
        val scratchEffCutoff = FloatArray(MAX_RT_TRACKS)
        val scratchEffVol = FloatArray(MAX_RT_TRACKS)
        val scratchEffPan = FloatArray(MAX_RT_TRACKS)
        val scratchEffMuted = BooleanArray(MAX_RT_TRACKS)
        val scratchEffSolo = BooleanArray(MAX_RT_TRACKS)

        // Shared read-only per-block state read by worker tasks during runParallel()
        var blockGraph = graphRef.get()
        var blockPlaying = false
        var blockCurBeat = 0.0
        var blockNextBeat = 0.0
        var blockFreeBeat = 0.0
        var blockEffBpm = 120.0
        var blockBeatsPerSample = 120.0 / (60.0 * SAMPLE_RATE)
        var blockFramesNow = activeBlockFrames

        // Disjoint parallel track DSP task: renders frozen audio OR instrument + audio regions + channel format + insert FX chain
        fun renderPreparedTrackTask(tIdx: Int) {
            val ti = taskTrackIdx[tIdx]
            val slot = taskSlot[tIdx]
            val track = blockGraph.tracks[ti]
            val outL = tracksRt.outL[slot] ?: return
            val outR = tracksRt.outR[slot] ?: return
            val frames = blockFramesNow

            val trackT0 = System.nanoTime()
            outL.fill(0f, 0, frames)
            outR.fill(0f, 0, frames)

            // ❄️ FROZEN TRACK FAST PATH: 0 voices, 0 synth DSP, 0 insert FX DSP — pure pre-fader PCM playback!
            if (tracksRt.isFrozenRt[slot]) {
                val fadeSamples = minOf(88, frames) // ~2 ms at 44.1 kHz
                val prevL = tracksRt.frozenPrevOutL[slot]
                val prevR = tracksRt.frozenPrevOutR[slot]
                var renderedNow = false
                if (blockPlaying && clipStore != null) {
                    val frozenBuf = clipStore.getCachedIfLoaded(track.frozenAudioPath)
                    if (frozenBuf != null && frozenBuf.frameCount > 0) {
                        val bpmSafe = blockGraph.bpm.coerceIn(40.0, 240.0)
                        val startSampleLong = ((blockCurBeat * 60.0 / bpmSafe) * SAMPLE_RATE).toLong()
                        val srcL = frozenBuf.left
                        val srcR = frozenBuf.right
                        val totalLen = frozenBuf.frameCount
                        if (startSampleLong >= 0L && startSampleLong < totalLen.toLong()) {
                            val startIdx = startSampleLong.toInt()
                            val avail = minOf(frames, totalLen - startIdx)
                            val expected = tracksRt.frozenExpectedSample[slot]
                            val jumped = expected == Long.MIN_VALUE || kotlin.math.abs(startSampleLong - expected) > 2L
                            for (i in 0 until avail) {
                                outL[i] = srcL[startIdx + i]
                                outR[i] = srcR[startIdx + i]
                            }
                            if (jumped && fadeSamples > 0) {
                                val invFade = 1f / fadeSamples.toFloat()
                                for (i in 0 until fadeSamples) {
                                    val t = i * invFade
                                    val oneMinus = 1f - t
                                    outL[i] = prevL * oneMinus + outL[i] * t
                                    outR[i] = prevR * oneMinus + outR[i] * t
                                }
                            }
                            tracksRt.frozenExpectedSample[slot] = startSampleLong + frames.toLong()
                            tracksRt.frozenPrevOutL[slot] = outL[frames - 1]
                            tracksRt.frozenPrevOutR[slot] = outR[frames - 1]
                            renderedNow = true
                        }
                    }
                }
                if (!renderedNow) {
                    // 2 ms click-free micro fade-out when transport stops or leaves frozen buffer end
                    if ((kotlin.math.abs(prevL) > 1e-5f || kotlin.math.abs(prevR) > 1e-5f) && fadeSamples > 0) {
                        val invFade = 1f / fadeSamples.toFloat()
                        for (i in 0 until fadeSamples) {
                            val g = 1f - (i + 1) * invFade
                            outL[i] = prevL * g
                            outR[i] = prevR * g
                        }
                    }
                    tracksRt.frozenExpectedSample[slot] = Long.MIN_VALUE
                    tracksRt.frozenPrevOutL[slot] = 0f
                    tracksRt.frozenPrevOutR[slot] = 0f
                }
                val totalElapsed = System.nanoTime() - trackT0
                val prevTotal = tracksRt.totalTrackNs[slot]
                tracksRt.instRenderNs[slot] = if (prevTotal == 0L) totalElapsed else (prevTotal * 3L + totalElapsed) ushr 2
                tracksRt.totalTrackNs[slot] = tracksRt.instRenderNs[slot]
                tracksRt.activeVoicesRt[slot] = 0
                return
            }

            val inst = tracksRt.instruments[slot] ?: return

            val mpeDriver = tracksRt.mpeDrivers[slot]
            if (blockPlaying && mpeDriver != null && mpeDriver.hasActiveCurvedNotes()) {
                mpeDriver.renderStereoSubBlocked(
                    inst = inst,
                    outL = outL,
                    outR = outR,
                    frames = frames,
                    blockStartBeat = blockCurBeat,
                    blockEndBeat = blockNextBeat,
                    bpm = blockEffBpm
                )
            } else {
                inst.renderStereo(outL, outR, frames)
            }

            // Mix PCM Audio Regions or Live Loop Audio Cell (uses disjoint per-slot singleRegionBuf!)
            if (blockPlaying && clipStore != null) {
                val cell = track.activeLiveCell
                if (track.useLiveLoopsSource) {
                    val audioReg = cell?.audioRegion
                    if (audioReg != null) {
                        val elapsed = (blockFreeBeat - cell.triggerOriginBeat).coerceAtLeast(0.0)
                        val len = cell.loopLengthBeats.coerceAtLeast(0.5)
                        if (cell.isLooped || elapsed < cell.cellLengthBeats) {
                            val localBeat = if (cell.isLooped) elapsed % len else elapsed
                            val regList = tracksRt.singleRegionBuf[slot]
                            if (regList != null) {
                                regList.clear()
                                regList.add(audioReg)
                                mixAudioRegionsIntoBlock(
                                    regions = regList,
                                    blockStartBeat = localBeat,
                                    beatsPerSample = blockBeatsPerSample,
                                    frames = frames,
                                    outL = outL,
                                    outR = outR,
                                    clipStore = clipStore
                                )
                            }
                        }
                    }
                } else if (track.audioRegions.isNotEmpty()) {
                    mixAudioRegionsIntoBlock(
                        regions = track.audioRegions,
                        blockStartBeat = blockCurBeat,
                        beatsPerSample = blockBeatsPerSample,
                        frames = frames,
                        outL = outL,
                        outR = outR,
                        clipStore = clipStore
                    )
                }
            }

            // Apply Input Channel Format
            when (track.audioChannelFormat) {
                com.example.data.AudioChannelFormat.MONO -> {
                    for (i in 0 until frames) {
                        val m = (outL[i] + outR[i]) * 0.5f
                        outL[i] = m; outR[i] = m
                    }
                }
                com.example.data.AudioChannelFormat.LEFT -> {
                    for (i in 0 until frames) outR[i] = outL[i]
                }
                com.example.data.AudioChannelFormat.RIGHT -> {
                    for (i in 0 until frames) outL[i] = outR[i]
                }
                com.example.data.AudioChannelFormat.STEREO -> Unit
            }

            val instElapsed = System.nanoTime() - trackT0
            val prevInst = tracksRt.instRenderNs[slot]
            tracksRt.instRenderNs[slot] = if (prevInst == 0L) instElapsed else (prevInst * 3L + instElapsed) ushr 2

            // Run ordered modular insert FX chain with Idle-Bypass & per-FX profiling
            val fxCnt = taskFxCount[tIdx]
            val fxArr = taskFxSlots[tIdx]
            for (fi in 0 until fxCnt) {
                runPreparedEffect(fxArr[fi], outL, outR, frames)
            }

            val totalElapsed = System.nanoTime() - trackT0
            val prevTotal = tracksRt.totalTrackNs[slot]
            tracksRt.totalTrackNs[slot] = if (prevTotal == 0L) totalElapsed else (prevTotal * 3L + totalElapsed) ushr 2
            tracksRt.activeVoicesRt[slot] = inst.getActiveVoiceCount()
        }

        // Start persistent Multi-Core DSP pool and enroll RT + worker TIDs in Android ADPF session
        val workerPool = MultiCoreTrackPool(::renderPreparedTrackTask)
        val adpfTids = workerPool.start(Process.myTid())

        var blockDurationNs = (activeBlockFrames.toDouble() / SAMPLE_RATE) * 1_000_000_000.0
        lastBlockBudgetNs = blockDurationNs.toLong()
        adpf.openSession(adpfTids, (blockDurationNs * 0.75).toLong())

        // Pre-allocate bus & master buffers to MAX_BLOCK_FRAMES (2048)
        val mixBufL = FloatArray(MAX_BLOCK_FRAMES)
        val mixBufR = FloatArray(MAX_BLOCK_FRAMES)
        val auxBufL = Array(9) { FloatArray(MAX_BLOCK_FRAMES) }
        val auxBufR = Array(9) { FloatArray(MAX_BLOCK_FRAMES) }
        val stereoPair = FloatArray(2)
        val floatOut = FloatArray(MAX_BLOCK_FRAMES * 2)
        val pcmOut = ShortArray(MAX_BLOCK_FRAMES * 2)

        // Pre-allocated 64-sample (~1.45 ms) lookahead ring for transparent master peak limiting
        val limRingL = FloatArray(LIM_LOOKAHEAD)
        val limRingR = FloatArray(LIM_LOOKAHEAD)
        var limWriteIdx = 0

        var currentBeat = 0.0
        var freeRunningBeat = 0.0
        var lastMetronomeDivIndex = -1
        var lastTelemetryWindowMs = System.currentTimeMillis()
        var smoothedCpuLoad = 2f
        var windowPreLimPeak = 0f
        var masterLimEnv = 0f
        var smoothMasterGain = 0.85f
        var masterGainInit = false

        while (isRunning.get()) {
            try {
                // Live buffer size change from Settings (512 / 1024 / 2048)
                if (recreateTrackRequested.compareAndSet(true, false)) {
                    val nextFrames = requestedBlockFrames
                    if (nextFrames != activeBlockFrames || trackHandle == null) {
                        try {
                            trackHandle?.track?.stop()
                            trackHandle?.track?.release()
                        } catch (_: Exception) {
                        }
                        activeBlockFrames = nextFrames
                        telemetryBufferFrames = activeBlockFrames
                        blockDurationNs = (activeBlockFrames.toDouble() / SAMPLE_RATE) * 1_000_000_000.0
                        lastBlockBudgetNs = blockDurationNs.toLong()
                        adpf.updateTarget((blockDurationNs * 0.75).toLong())
                        trackHandle = createAudioTrack(activeBlockFrames)
                        isFloatTrackRt = trackHandle?.isFloat == true
                        try {
                            trackHandle?.track?.play()
                        } catch (_: Exception) {
                        }
                        limRingL.fill(0f)
                        limRingR.fill(0f)
                        limWriteIdx = 0
                        masterLimEnv = 0f
                    }
                }

                val blockStartNs = System.nanoTime()
                val graph = graphRef.get()
                val playing = isPlayingAtomic.get()
                val tracks = graph.tracks
                val trackCount = minOf(tracks.size, MAX_RT_TRACKS)

                if (resetPeakHoldRequested.compareAndSet(true, false)) {
                    metersRt.clearPeakHolds()
                }

                val seek = pendingSeekBeat
                if (seek >= 0.0) {
                    pendingSeekBeat = -1.0
                    currentBeat = seek
                    lastMetronomeDivIndex = -1
                    val c = tracksRt.count
                    for (i in 0 until c) {
                        tracksRt.mpeDrivers[i]?.reset()
                    }
                }

                // Drain live UMP audition queue (indexed lookup — zero lambda/iterator allocs!)
                while (true) {
                    val ev = auditionQueue.poll() ?: break
                    when (ev) {
                        is UmpEvent.NoteOn -> {
                            var spec: TrackGraphSpec? = null
                            for (ti in 0 until trackCount) {
                                if (tracks[ti].trackId == ev.trackId) {
                                    spec = tracks[ti]
                                    break
                                }
                            }
                            if (spec != null) {
                                val slot = tracksRt.getOrAllocateSlot(spec.trackId)
                                val inst = getOrCreateInstrument(slot, spec)
                                val baseCut = spec.instrumentParams["cutoff"] ?: 0.72f
                                syncInstrumentParamsIfChanged(slot, inst, spec.instrumentParams, baseCut)
                                inst.setTuningOffsetCents(graph.tuningConfig.tuneCents.toFloat())
                                if (ev.bypassMidiFx || !spec.auraChordsConfig.enabled) {
                                    inst.noteOn(ev.pitch, ev.velocity)
                                } else {
                                    getMidiProcessor(slot, spec, inst).onNoteOn(ev.pitch, ev.velocity, inst)
                                }
                            }
                        }
                        is UmpEvent.NoteOff -> {
                            val slot = tracksRt.findSlot(ev.trackId)
                            val inst = if (slot >= 0) tracksRt.instruments[slot] else null
                            var spec: TrackGraphSpec? = null
                            for (ti in 0 until trackCount) {
                                if (tracks[ti].trackId == ev.trackId) {
                                    spec = tracks[ti]
                                    break
                                }
                            }
                            if (inst != null) {
                                if (ev.bypassMidiFx || spec == null || !spec.auraChordsConfig.enabled) {
                                    inst.noteOff(ev.pitch)
                                } else {
                                    getMidiProcessor(slot, spec, inst).onNoteOff(ev.pitch, inst)
                                }
                            }
                        }
                        is UmpEvent.PitchBend -> {
                            val slot = tracksRt.findSlot(ev.trackId)
                            if (slot >= 0) tracksRt.instruments[slot]?.setPitchBend(ev.semitones)
                        }
                        is UmpEvent.Sustain -> {
                            val slot = tracksRt.findSlot(ev.trackId)
                            if (slot >= 0) tracksRt.instruments[slot]?.setSustain(ev.pressed)
                        }
                        is UmpEvent.ControlChange -> {
                            val slot = tracksRt.findSlot(ev.trackId)
                            if (slot >= 0) tracksRt.instruments[slot]?.setControlChange(ev.cc, ev.value01)
                        }
                        is UmpEvent.AllNotesOff -> {
                            val targetId = ev.trackId
                            if (targetId == null) {
                                resetAllActivePlaybackState()
                            } else {
                                val slot = tracksRt.findSlot(targetId)
                                if (slot >= 0) {
                                    tracksRt.mpeDrivers[slot]?.reset()
                                    val inst = tracksRt.instruments[slot]
                                    tracksRt.orbitProcessors[slot]?.reset(inst)
                                    tracksRt.midiProcessors[slot]?.reset(inst)
                                    inst?.allNotesOff()
                                }
                            }
                        }
                    }
                }

                // Standalone Count-In click using Klopfgeist synthesizer
                val manualClickFreq = pendingManualClickFreq
                if (manualClickFreq > 0f) {
                    pendingManualClickFreq = 0f
                    val kCfg = graph.klopfgeistConfig
                    val isAccent = manualClickFreq > 1100f
                    klopfgeist.trigger(
                        midiNote = if (isAccent) kCfg.barNote else kCfg.beatNote,
                        velocity = if (isAccent) kCfg.barVelocity else kCfg.beatVelocity,
                        config = kCfg
                    )
                }

                mixBufL.fill(0f, 0, activeBlockFrames)
                mixBufR.fill(0f, 0, activeBlockFrames)
                for (b in 1..8) {
                    auxBufL[b].fill(0f, 0, activeBlockFrames)
                    auxBufR[b].fill(0f, 0, activeBlockFrames)
                }

                val effectiveBpm = computeEffectiveBpm(graph, currentBeat)
                val beatsPerSample = effectiveBpm / (60.0 * SAMPLE_RATE)
                val blockBeats = beatsPerSample * activeBlockFrames
                val nextBeat = currentBeat + blockBeats
                val nextFreeBeat = freeRunningBeat + blockBeats
                val tuningCents = graph.tuningConfig.tuneCents.toFloat()

                // Pre-pass: evaluate effective Mute/Solo/Automation & detect anySolo BEFORE MIDI dispatch (True Mute!)
                var anyLiveCells = false
                var anySolo = false
                for (ti in 0 until trackCount) {
                    val track = tracks[ti]
                    if (track.activeLiveCell != null) anyLiveCells = true
                    if (!track.isEnabled || track.isStackMaster) {
                        scratchEffMuted[ti] = true
                        scratchEffSolo[ti] = false
                        continue
                    }
                    val curves = track.automationCurves
                    val hasCurves = curves.isNotEmpty()
                    val effMuted = if (!hasCurves) track.isMuted else {
                        AutomationEngine.evaluateTrackCurves(
                            curves, com.example.data.AutomationParams.MUTE, currentBeat, if (track.isMuted) 1f else 0f
                        ) >= 0.5f
                    }
                    val effSolo = if (!hasCurves) track.isSolo else {
                        AutomationEngine.evaluateTrackCurves(
                            curves, com.example.data.AutomationParams.SOLO, currentBeat, if (track.isSolo) 1f else 0f
                        ) >= 0.5f
                    }
                    scratchEffMuted[ti] = effMuted
                    scratchEffSolo[ti] = effSolo
                    if (effSolo) anySolo = true

                    val effVolNorm = if (!hasCurves) (track.volume / 1.25f).coerceIn(0f, 1f) else AutomationEngine.evaluateTrackCurves(
                        curves, com.example.data.AutomationParams.VOLUME, currentBeat, (track.volume / 1.25f).coerceIn(0f, 1f)
                    )
                    scratchEffVol[ti] = (effVolNorm * 1.25f).coerceIn(0f, 1.5f)
                    val effPanNorm = if (!hasCurves) (track.pan + 1f) * 0.5f else AutomationEngine.evaluateTrackCurves(
                        curves, com.example.data.AutomationParams.PAN, currentBeat, (track.pan + 1f) * 0.5f
                    )
                    scratchEffPan[ti] = (effPanNorm * 2f - 1f).coerceIn(-1f, 1f)
                    val slotExisting = tracksRt.findSlot(track.trackId)
                    val baseCutoff = if (hasCurves || slotExisting < 0) {
                        track.instrumentParams["cutoff"] ?: 0.72f
                    } else if (tracksRt.lastParamsRef[slotExisting] !== track.instrumentParams) {
                        track.instrumentParams["cutoff"] ?: 0.72f
                    } else {
                        tracksRt.lastCutoff[slotExisting].let { if (it.isNaN()) 0.72f else it }
                    }
                    scratchEffCutoff[ti] = if (!hasCurves) baseCutoff else AutomationEngine.evaluateTrackCurves(
                        curves, com.example.data.AutomationParams.CUTOFF, currentBeat, baseCutoff
                    )
                }
                val auxBuses = graph.auxBuses
                val auxCount = auxBuses.size
                if (!anySolo) {
                    for (bi in 0 until auxCount) {
                        if (auxBuses[bi].isSolo) {
                            anySolo = true
                            break
                        }
                    }
                }

                metersRt.clearCells()

                // Phase 1 (Sequential on RT thread): True Mute silencing, MIDI dispatch & parallel task preparation
                var taskCount = 0
                for (ti in 0 until trackCount) {
                    val track = tracks[ti]
                    if (!track.isEnabled || track.isStackMaster) {
                        metersRt.zeroMeter(track.trackId)
                        continue
                    }
                    val effMuted = scratchEffMuted[ti]
                    val effSolo = scratchEffSolo[ti]
                    val audible = if (anySolo) (effSolo || track.isSoloSafe) && !effMuted else !effMuted

                    if (!audible) {
                        // TRUE MUTE: 0 voices, 0% CPU — silence immediately on mute transition & skip rendering completely!
                        val slot = tracksRt.findSlot(track.trackId)
                        if (slot >= 0) {
                            if (!tracksRt.wasMuted[slot]) {
                                tracksRt.wasMuted[slot] = true
                                tracksRt.mpeDrivers[slot]?.reset()
                                val inst = tracksRt.instruments[slot]
                                tracksRt.orbitProcessors[slot]?.reset(inst)
                                tracksRt.midiProcessors[slot]?.reset(inst)
                                inst?.allNotesOff()
                                tracksRt.smoothGain[slot] = 0f
                            }
                            tracksRt.isMutedRt[slot] = true
                            tracksRt.instRenderNs[slot] = 0L
                            tracksRt.totalTrackNs[slot] = 0L
                            tracksRt.activeVoicesRt[slot] = 0
                        }
                        val trackFx = track.effects
                        for (fi in 0 until trackFx.size) {
                            val fxSlot = fxRt.findSlot(track.trackId, trackFx[fi].id)
                            if (fxSlot >= 0) fxRt.renderNs[fxSlot] = 0L
                        }
                        metersRt.zeroMeter(track.trackId)
                        continue
                    }

                    val slot = tracksRt.getOrAllocateSlot(track.trackId)
                    tracksRt.isMutedRt[slot] = false
                    tracksRt.wasMuted[slot] = false

                    val isFrozenTrack = track.isFrozen && !track.frozenAudioPath.isNullOrBlank()
                    if (isFrozenTrack) {
                        if (!tracksRt.wasFrozen[slot]) {
                            tracksRt.wasFrozen[slot] = true
                            tracksRt.mpeDrivers[slot]?.reset()
                            val prevInst = tracksRt.instruments[slot]
                            tracksRt.orbitProcessors[slot]?.reset(prevInst)
                            tracksRt.midiProcessors[slot]?.reset(prevInst)
                            prevInst?.allNotesOff()
                        }
                        tracksRt.isFrozenRt[slot] = true
                        tracksRt.activeVoicesRt[slot] = 0
                        val trackFx = track.effects
                        for (fi in 0 until trackFx.size) {
                            val fxSlot = fxRt.findSlot(track.trackId, trackFx[fi].id)
                            if (fxSlot >= 0) fxRt.renderNs[fxSlot] = 0L
                        }
                        taskTrackIdx[taskCount] = ti
                        taskSlot[taskCount] = slot
                        taskEffVol[taskCount] = scratchEffVol[ti]
                        taskEffPan[taskCount] = scratchEffPan[ti]
                        taskHasCurves[taskCount] = track.automationCurves.isNotEmpty()
                        taskFxCount[taskCount] = 0
                        taskCount++
                        continue
                    }

                    tracksRt.isFrozenRt[slot] = false
                    tracksRt.wasFrozen[slot] = false
                    val inst = getOrCreateInstrument(slot, track)
                    val midiProc = if (track.auraChordsConfig.enabled) getMidiProcessor(slot, track, inst) else null

                    // Sequencer / Live Loops MIDI dispatch ONLY for audible tracks
                    if (playing) {
                        val cell = track.activeLiveCell
                        if (track.useLiveLoopsSource) {
                            if (cell != null) {
                                val elapsed = (freeRunningBeat - cell.triggerOriginBeat).coerceAtLeast(0.0)
                                val elapsedNext = (nextFreeBeat - cell.triggerOriginBeat).coerceAtLeast(0.0)
                                val len = cell.loopLengthBeats.coerceAtLeast(0.5)
                                val localStart = if (cell.isLooped) elapsed % len else elapsed
                                val localEnd = if (cell.isLooped) elapsedNext % len else elapsedNext
                                val wrapped = cell.isLooped && localEnd < localStart

                                if (cell.isLooped || elapsed < cell.cellLengthBeats) {
                                    metersRt.recordCellProgress(cell.cellId, (localStart / len).toFloat().coerceIn(0f, 1f))
                                    val cellNotes = cell.notes
                                    for (ni in 0 until cellNotes.size) {
                                        val note = cellNotes[ni]
                                        val triggerOn = if (!wrapped) {
                                            note.startBeat >= localStart && note.startBeat < localEnd
                                        } else {
                                            note.startBeat >= localStart || note.startBeat < localEnd
                                        }
                                        val triggerOff = if (!wrapped) {
                                            note.endBeat >= localStart && note.endBeat < localEnd
                                        } else {
                                            note.endBeat >= localStart || note.endBeat < localEnd
                                        }
                                        if (triggerOn) {
                                            if (midiProc != null) midiProc.onNoteOn(note.pitch, note.velocity, inst)
                                            else inst.noteOn(note.pitch, note.velocity)
                                        }
                                        if (triggerOff) {
                                            if (midiProc != null) midiProc.onNoteOff(note.pitch, inst)
                                            else inst.noteOff(note.pitch)
                                        }
                                    }
                                } else {
                                    metersRt.recordCellProgress(cell.cellId, 1f)
                                }
                            }
                        } else {
                            val mpeDriver = getMpeDriver(slot)
                            val trackNotes = track.notes
                            for (ni in 0 until trackNotes.size) {
                                val note = trackNotes[ni]
                                if (note.startBeat >= currentBeat && note.startBeat < nextBeat) {
                                    if (midiProc != null) {
                                        midiProc.onNoteOn(note.pitch, note.velocity, inst)
                                    } else {
                                        inst.noteOn(note.noteId, note.pitch, note.velocity)
                                        val curve = note.pitchCurve
                                        if (curve != null) {
                                            mpeDriver.registerCurvedNoteOn(
                                                noteId = note.noteId,
                                                pitch = note.pitch,
                                                startBeat = note.startBeat,
                                                endBeat = note.endBeat,
                                                curve = curve
                                            )
                                            inst.setNotePitchBend(note.noteId, curve.evaluateSemitones(0f, 0f))
                                        }
                                    }
                                }
                                if (note.endBeat >= currentBeat && note.endBeat < nextBeat) {
                                    if (midiProc != null) {
                                        midiProc.onNoteOff(note.pitch, inst)
                                    } else {
                                        inst.noteOff(note.noteId, note.pitch)
                                        mpeDriver.unregisterNote(note.noteId)
                                    }
                                }
                            }
                        }
                    }

                    if (track.orbitConfig.enabled) {
                        val orbitProc = getOrbitProcessor(slot, track, inst, midiProc)
                        orbitProc.processBlock(
                            blockStartBeat = currentBeat,
                            blockEndBeat = nextBeat,
                            bpm = effectiveBpm,
                            isPlaying = playing,
                            inst = inst,
                            downstreamChords = midiProc
                        )
                    } else {
                        tracksRt.orbitProcessors[slot]?.updateConfig(track.orbitConfig, inst, midiProc)
                    }

                    if (midiProc != null) {
                        if (playing) midiProc.processBlock(currentBeat, nextBeat, inst)
                        else midiProc.processBlock(freeRunningBeat, nextFreeBeat, inst)
                    } else {
                        tracksRt.midiProcessors[slot]?.updateConfig(track.auraChordsConfig, inst)
                    }

                    syncInstrumentParamsIfChanged(slot, inst, track.instrumentParams, scratchEffCutoff[ti])
                    inst.setBpm(graph.bpm)
                    inst.setTuningOffsetCents(tuningCents)

                    // Prepare insert FX slots sequentially on RT thread before parallel execution
                    val fxSlotsRow = taskFxSlots[taskCount]
                    var fxCnt = 0
                    val trackFx = track.effects
                    for (fi in 0 until trackFx.size) {
                        val fx = trackFx[fi]
                        if (!fx.isEnabled || fxCnt >= MAX_FX_PER_TRACK) continue
                        fxSlotsRow[fxCnt++] = prepareEffectSlot(track.trackId, fx, effectiveBpm, currentBeat, playing)
                    }

                    taskTrackIdx[taskCount] = ti
                    taskSlot[taskCount] = slot
                    taskEffVol[taskCount] = scratchEffVol[ti]
                    taskEffPan[taskCount] = scratchEffPan[ti]
                    taskHasCurves[taskCount] = track.automationCurves.isNotEmpty()
                    taskFxCount[taskCount] = fxCnt
                    taskCount++
                }

                // Klopfgeist Metronome pulse
                if (playing && graph.isMetronomeEnabled) {
                    val divIndex = floor(currentBeat * 4.0).toInt()
                    if (divIndex != lastMetronomeDivIndex) {
                        lastMetronomeDivIndex = divIndex
                        val kCfg = graph.klopfgeistConfig
                        val subBeat = divIndex % 4
                        val beatInt = divIndex / 4
                        val barBeat = beatInt % graph.timeSigNumerator.coerceAtLeast(1)
                        val isGroupBeat = graph.timeSigNumerator >= 6 && barBeat == graph.timeSigNumerator / 2
                        when {
                            subBeat == 0 && barBeat == 0 && kCfg.barEnabled ->
                                klopfgeist.trigger(kCfg.barNote, kCfg.barVelocity, kCfg)
                            subBeat == 0 && isGroupBeat && kCfg.groupEnabled ->
                                klopfgeist.trigger(kCfg.groupNote, kCfg.groupVelocity, kCfg)
                            subBeat == 0 && kCfg.beatEnabled ->
                                klopfgeist.trigger(kCfg.beatNote, kCfg.beatVelocity, kCfg)
                            subBeat != 0 && kCfg.divisionEnabled ->
                                klopfgeist.trigger(kCfg.divisionNote, kCfg.divisionVelocity, kCfg)
                        }
                    }
                }

                // Phase 2: Render audible tracks in parallel across Multi-Core pool (or sequentially if disabled / 1 track)
                blockGraph = graph
                blockPlaying = playing
                blockCurBeat = currentBeat
                blockNextBeat = nextBeat
                blockFreeBeat = freeRunningBeat
                blockEffBpm = effectiveBpm
                blockBeatsPerSample = beatsPerSample
                blockFramesNow = activeBlockFrames

                if (multiCoreEnabled && taskCount >= 2) {
                    multiCoreActiveRt = true
                    workerPool.runParallel(taskCount)
                } else {
                    multiCoreActiveRt = false
                    for (t in 0 until taskCount) {
                        renderPreparedTrackTask(t)
                    }
                }

                // Phase 3 (Sequential on RT thread): Sends, Smoothed Pan/Gain summing into Master/Aux buses & Meters
                for (t in 0 until taskCount) {
                    val ti = taskTrackIdx[t]
                    val slot = taskSlot[t]
                    val track = tracks[ti]
                    val outL = tracksRt.outL[slot] ?: continue
                    val outR = tracksRt.outR[slot] ?: continue
                    val effVol = taskEffVol[t]
                    val effPan = taskEffPan[t]
                    val hasCurves = taskHasCurves[t]
                    val curves = track.automationCurves

                    // Tap PRE-FADER sends
                    val sends = track.sends
                    val sendCount = sends.size
                    if (sendCount > 0) {
                        for (sIdx in 0 until sendCount) {
                            val send = sends[sIdx]
                            if (!send.isEnabled || send.mode != com.example.data.SendMode.PRE_FADER) continue
                            val bus = send.busIndex.coerceIn(1, 8)
                            val sendParamId = when (sIdx) {
                                0 -> com.example.data.AutomationParams.SEND_1
                                1 -> com.example.data.AutomationParams.SEND_2
                                2 -> com.example.data.AutomationParams.SEND_3
                                else -> com.example.data.AutomationParams.SEND_4
                            }
                            val sendLvl = if (!hasCurves) send.level else {
                                AutomationEngine.evaluateTrackCurves(curves, sendParamId, currentBeat, (send.level / 1.25f).coerceIn(0f, 1f)) * 1.25f
                            }
                            if (sendLvl > 0.001f) {
                                val bL = auxBufL[bus]; val bR = auxBufR[bus]
                                for (i in 0 until activeBlockFrames) {
                                    bL[i] += outL[i] * sendLvl
                                    bR[i] += outR[i] * sendLvl
                                }
                            }
                        }
                    }

                    val startGain: Float
                    val startPan: Float
                    if (!tracksRt.gainInit[slot]) {
                        tracksRt.gainInit[slot] = true
                        tracksRt.smoothGain[slot] = effVol
                        tracksRt.smoothPan[slot] = effPan
                        startGain = effVol
                        startPan = effPan
                    } else {
                        startGain = tracksRt.smoothGain[slot]
                        startPan = tracksRt.smoothPan[slot]
                        tracksRt.smoothGain[slot] = startGain + (effVol - startGain) * 0.45f
                        tracksRt.smoothPan[slot] = startPan + (effPan - startPan) * 0.45f
                    }
                    val endGain = tracksRt.smoothGain[slot]
                    val endPan = tracksRt.smoothPan[slot]

                    val targetOutL = if (track.outputBusIndex in 1..8) auxBufL[track.outputBusIndex] else mixBufL
                    val targetOutR = if (track.outputBusIndex in 1..8) auxBufR[track.outputBusIndex] else mixBufR

                    mixWithPanAndGainSmoothed(
                        srcL = outL,
                        srcR = outR,
                        dstL = targetOutL,
                        dstR = targetOutR,
                        frames = activeBlockFrames,
                        startGain = startGain,
                        endGain = endGain,
                        startPan = startPan,
                        endPan = endPan,
                        panMode = track.panMode,
                        spread = track.stereoPanSpread,
                        outPeaks = stereoPair
                    )
                    val peakL = stereoPair[0]
                    val peakR = stereoPair[1]

                    // Tap POST-FADER and POST-PAN sends
                    if (sendCount > 0) {
                        for (sIdx in 0 until sendCount) {
                            val send = sends[sIdx]
                            if (!send.isEnabled || send.mode == com.example.data.SendMode.PRE_FADER) continue
                            val bus = send.busIndex.coerceIn(1, 8)
                            val sendParamId = when (sIdx) {
                                0 -> com.example.data.AutomationParams.SEND_1
                                1 -> com.example.data.AutomationParams.SEND_2
                                2 -> com.example.data.AutomationParams.SEND_3
                                else -> com.example.data.AutomationParams.SEND_4
                            }
                            val sendLvl = if (!hasCurves) send.level else {
                                AutomationEngine.evaluateTrackCurves(curves, sendParamId, currentBeat, (send.level / 1.25f).coerceIn(0f, 1f)) * 1.25f
                            }
                            if (sendLvl > 0.001f) {
                                val bL = auxBufL[bus]; val bR = auxBufR[bus]
                                if (send.mode == com.example.data.SendMode.POST_FADER) {
                                    val gSend = endGain * sendLvl
                                    for (i in 0 until activeBlockFrames) {
                                        bL[i] += outL[i] * gSend
                                        bR[i] += outR[i] * gSend
                                    }
                                } else {
                                    mixWithPanAndGainSmoothed(
                                        srcL = outL,
                                        srcR = outR,
                                        dstL = bL,
                                        dstR = bR,
                                        frames = activeBlockFrames,
                                        startGain = startGain * sendLvl,
                                        endGain = endGain * sendLvl,
                                        startPan = startPan,
                                        endPan = endPan,
                                        panMode = track.panMode,
                                        spread = track.stereoPanSpread,
                                        outPeaks = stereoPair
                                    )
                                }
                            }
                        }
                    }

                    metersRt.updateMeter(track.trackId, peakL, peakR)
                }

                // Process Aux Buses 1..8 (timed + FX Idle-Bypass + True Mute)
                val auxT0 = System.nanoTime()
                for (bi in 0 until auxCount) {
                    val bus = auxBuses[bi]
                    val bIdx = bus.busIndex.coerceIn(1, 8)
                    val meterKey = AUX_BUS_ID_BASE - bIdx
                    val busAudible = if (anySolo) (bus.isSolo || bus.isSoloSafe) && !bus.isMuted else !bus.isMuted
                    if (!busAudible) {
                        busSmoothGain[bIdx] = 0f
                        metersRt.zeroMeter(meterKey)
                        continue
                    }

                    val bL = auxBufL[bIdx]
                    val bR = auxBufR[bIdx]
                    val busFx = bus.effects
                    for (fi in 0 until busFx.size) {
                        val fx = busFx[fi]
                        if (!fx.isEnabled) continue
                        val fxSlot = prepareEffectSlot(meterKey, fx, effectiveBpm, currentBeat, playing)
                        runPreparedEffect(fxSlot, bL, bR, activeBlockFrames)
                    }

                    val targetBusGain = bus.volume
                    val startBusGain: Float
                    val startBusPan: Float
                    if (!busGainInit[bIdx]) {
                        busGainInit[bIdx] = true
                        busSmoothGain[bIdx] = targetBusGain
                        busSmoothPan[bIdx] = bus.pan
                        startBusGain = targetBusGain
                        startBusPan = bus.pan
                    } else {
                        startBusGain = busSmoothGain[bIdx]
                        startBusPan = busSmoothPan[bIdx]
                        busSmoothGain[bIdx] = startBusGain + (targetBusGain - startBusGain) * 0.45f
                        busSmoothPan[bIdx] = startBusPan + (bus.pan - startBusPan) * 0.45f
                    }

                    val dstL = if (bus.outputBusIndex in (bIdx + 1)..8) auxBufL[bus.outputBusIndex] else mixBufL
                    val dstR = if (bus.outputBusIndex in (bIdx + 1)..8) auxBufR[bus.outputBusIndex] else mixBufR

                    mixWithPanAndGainSmoothed(
                        srcL = bL,
                        srcR = bR,
                        dstL = dstL,
                        dstR = dstR,
                        frames = activeBlockFrames,
                        startGain = startBusGain,
                        endGain = busSmoothGain[bIdx],
                        startPan = startBusPan,
                        endPan = busSmoothPan[bIdx],
                        panMode = bus.panMode,
                        spread = bus.stereoPanSpread,
                        outPeaks = stereoPair
                    )
                    metersRt.updateMeter(meterKey, stereoPair[0], stereoPair[1])
                }
                val auxElapsed = System.nanoTime() - auxT0
                auxBusesRenderNs = if (auxBusesRenderNs == 0L) auxElapsed else (auxBusesRenderNs * 3L + auxElapsed) ushr 2

                // Master Bus stage (timed)
                val masterT0 = System.nanoTime()

                // Mix audible Klopfgeist metronome click
                klopfgeist.mixInto(mixBufL, mixBufR, activeBlockFrames)

                // Stereo Out Mastering FX chain (with FX Idle-Bypass)
                val outFx = graph.outputEffects
                for (fi in 0 until outFx.size) {
                    val fx = outFx[fi]
                    if (!fx.isEnabled) continue
                    val fxSlot = prepareEffectSlot(MASTER_BUS_ID, fx, effectiveBpm, currentBeat, playing)
                    runPreparedEffect(fxSlot, mixBufL, mixBufR, activeBlockFrames)
                }

                // Live Remix FX Performance Stage
                remixFxProcessor.process(mixBufL, mixBufR, activeBlockFrames, remixFxRef.get(), effectiveBpm)

                // Live Logic Pro Mastering Assistant Bus Chain
                masteringProcessor.process(mixBufL, mixBufR, activeBlockFrames, masteringRef.get())

                // Master Bus: smoothed gain + 64-sample lookahead transparent limiter + soft-knee (>0.85f, 100% linear below 0.85f)
                val targetMasterGain = graph.masterVolume.coerceIn(0f, 1.5f)
                if (!masterGainInit) {
                    masterGainInit = true
                    smoothMasterGain = targetMasterGain
                }
                val startMasterGain = smoothMasterGain
                smoothMasterGain = startMasterGain + (targetMasterGain - startMasterGain) * 0.45f
                val masterGainStep = (smoothMasterGain - startMasterGain) / activeBlockFrames.toFloat()

                val isFloatOut = trackHandle?.isFloat == true
                var curMasterGain = startMasterGain
                var masterPeakL = 0f
                var masterPeakR = 0f
                var blockPreLimPeak = 0f

                for (i in 0 until activeBlockFrames) {
                    val safeL = if (mixBufL[i].isFinite()) mixBufL[i] else 0f
                    val safeR = if (mixBufR[i].isFinite()) mixBufR[i] else 0f
                    val rawL = safeL * curMasterGain
                    val rawR = safeR * curMasterGain
                    curMasterGain += masterGainStep

                    val aL = abs(rawL)
                    val aR = abs(rawR)
                    val peak = maxOf(aL, aR)
                    if (aL > masterPeakL) masterPeakL = aL
                    if (aR > masterPeakR) masterPeakR = aR
                    if (peak > blockPreLimPeak) blockPreLimPeak = peak

                    // 64-sample lookahead delay so peak envelope ducks transients transparently before they hit the ceiling
                    val delL = limRingL[limWriteIdx]
                    val delR = limRingR[limWriteIdx]
                    limRingL[limWriteIdx] = rawL
                    limRingR[limWriteIdx] = rawR
                    limWriteIdx = (limWriteIdx + 1) and LIM_LOOKAHEAD_MASK

                    masterLimEnv = if (peak > masterLimEnv) {
                        masterLimEnv + (peak - masterLimEnv) * 0.35f
                    } else {
                        masterLimEnv + (peak - masterLimEnv) * 0.00055f
                    }
                    if (!masterLimEnv.isFinite() || abs(masterLimEnv) < 1e-15f) masterLimEnv = 0f

                    // 100% linear (unity gain) below 0.85f; smooth lookahead reduction + soft-knee safety above 0.85f
                    val limGain = if (masterLimEnv > 0.85f) 0.85f / masterLimEnv else 1f
                    val outL = FastDspMath.softKneeLimit085(delL * limGain)
                    val outR = FastDspMath.softKneeLimit085(delR * limGain)
                    val clampedL = if (outL.isFinite()) outL.coerceIn(-1f, 1f) else 0f
                    val clampedR = if (outR.isFinite()) outR.coerceIn(-1f, 1f) else 0f

                    if (isFloatOut) {
                        floatOut[i * 2] = clampedL
                        floatOut[i * 2 + 1] = clampedR
                    } else {
                        pcmOut[i * 2] = (clampedL * 32767f).toInt().toShort()
                        pcmOut[i * 2 + 1] = (clampedR * 32767f).toInt().toShort()
                    }
                }
                val masterElapsed = System.nanoTime() - masterT0
                masterBusRenderNs = if (masterBusRenderNs == 0L) masterElapsed else (masterBusRenderNs * 3L + masterElapsed) ushr 2

                metersRt.updateMeter(MASTER_BUS_ID, masterPeakL, masterPeakR)

                // Advance transport clock + Cycle / Project End Marker
                freeRunningBeat = nextFreeBeat
                if (playing) {
                    currentBeat = nextBeat
                    if (graph.isLoopEnabled && currentBeat >= graph.loopEndBeat) {
                        currentBeat = graph.loopStartBeat
                        lastMetronomeDivIndex = -1
                        resetAllActivePlaybackState()
                    }

                    if (!graph.isLoopEnabled && currentBeat >= graph.arrangementEndBeat) {
                        if (anyLiveCells) {
                            currentBeat = graph.arrangementEndBeat
                        } else {
                            isPlayingAtomic.set(false)
                            _isPlaying.value = false
                            currentBeat = 0.0
                            lastMetronomeDivIndex = -1
                            resetAllActivePlaybackState()
                        }
                    }
                }
                playheadBeatRt = currentBeat

                // Report actual work duration to Android ADPF (keeps audio & worker threads on big cores!)
                val renderNs = System.nanoTime() - blockStartNs
                adpf.reportWork(renderNs)
                lastBlockRenderNs = if (lastBlockRenderNs == 0L) renderNs else (lastBlockRenderNs * 3L + renderNs) ushr 2

                // Pure primitive @Volatile DSP telemetry (STRICTLY ZERO allocations on RT thread!)
                val rawCpu = ((renderNs / blockDurationNs) * 100.0).toFloat().coerceIn(0f, 199f)
                smoothedCpuLoad = smoothedCpuLoad * 0.82f + rawCpu * 0.18f
                if (blockPreLimPeak > windowPreLimPeak) windowPreLimPeak = blockPreLimPeak
                if (blockPreLimPeak > telemetryMasterPeakPreLim) telemetryMasterPeakPreLim = blockPreLimPeak

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastTelemetryWindowMs >= TELEMETRY_WINDOW_MS) {
                    lastTelemetryWindowMs = nowMs
                    telemetryCpuPercent = smoothedCpuLoad.toInt().coerceIn(0, 199)
                    telemetryMasterPeakPreLim = windowPreLimPeak
                    windowPreLimPeak = 0f

                    // Sum active voices ONLY for audible (non-muted) tracks!
                    var activeVoicesSum = 0
                    for (t in 0 until taskCount) {
                        val s = taskSlot[t]
                        activeVoicesSum += tracksRt.activeVoicesRt[s]
                    }
                    telemetryActiveVoices = activeVoicesSum

                    val trk = trackHandle?.track
                    if (trk != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        telemetryXrunCount = try {
                            trk.underrunCount
                        } catch (_: Exception) {
                            telemetryXrunCount
                        }
                    }
                }

                val activeTrack = trackHandle?.track
                if (activeTrack != null) {
                    try {
                        val sampleCount = activeBlockFrames * 2
                        if (isFloatOut && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            activeTrack.write(floatOut, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
                        } else {
                            activeTrack.write(pcmOut, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
                        }
                    } catch (_: Exception) {
                        Thread.sleep(10)
                    }
                } else {
                    Thread.sleep(16)
                }
            } catch (_: OutOfMemoryError) {
                com.example.plugins.sampler.SamplerSampleCache.clear()
                try { Thread.sleep(20) } catch (_: InterruptedException) {}
            } catch (_: Throwable) {
                try { Thread.sleep(15) } catch (_: InterruptedException) {}
            }
        }

        adpf.close()
        workerPool.shutdown()

        try {
            trackHandle?.track?.stop()
            trackHandle?.track?.release()
        } catch (_: Exception) {
        }
    }
}
