package com.example.plugins.slice

import com.example.audio.FastDspMath
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.alchemy.AlchemyAudioImporter
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Lock-free, zero-allocation live playhead & level telemetry shared between
 * [AuraSliceInstance] (RT audio thread) and [AuraSliceWaveformCanvas] (Compose UI).
 */
object AuraSliceTelemetryBus {
    @Volatile var activePlayheadNorm: Float = -1f
        private set
    @Volatile var activeSliceIndex: Int = -1
        private set
    @Volatile var lazyPreviewActive: Boolean = false
        private set
    @Volatile var lazyPreviewNorm: Float = 0f
        private set
    @Volatile var peakLevel: Float = 0f
        private set

    fun publish(
        playheadNorm: Float,
        sliceIdx: Int,
        lazyActive: Boolean,
        lazyNorm: Float,
        blockPeak: Float
    ) {
        activePlayheadNorm = playheadNorm
        activeSliceIndex = sliceIdx
        lazyPreviewActive = lazyActive
        lazyPreviewNorm = lazyNorm
        peakLevel = peakLevel * 0.70f + blockPeak * 0.30f
    }

    fun clear() {
        activePlayheadNorm = -1f
        activeSliceIndex = -1
        lazyPreviewActive = false
        lazyPreviewNorm = 0f
        peakLevel = 0f
    }
}

/**
 * Flagship Interactive Sample Chopper & Slicer Plugin (`aura_slice`),
 * inspired by Serato Sample + Koala Sampler + FL Slicex.
 */
object AuraSlicePlugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_SLICE,
        name = "AuraSlice",
        shortDescription = "Интерактивный чоппер и слайсер сэмплов (Serato Sample / Koala / Slicex): 8 лупов, импорт WAV/MP3, запись с микрофона, Auto/Grid/Lazy/Random нарезка, 16 пэдов и Dump MIDI",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SAMPLER,
        badge = "SLICER",
        accentColor = 0xFFFB923CL,
        supportsExternalLibraries = true,
        supportedExtensions = listOf("wav", "mp3", "m4a", "ogg", "flac"),
        parameters = AuraSliceParams.allSpecs,
        quickTileParamIds = listOf(
            AuraSliceParams.GLOBAL_PITCH,
            AuraSliceParams.CHOKE,
            AuraSliceParams.TRIGGER_MODE,
            AuraSliceParams.BPM_SYNC
        ),
        presets = AuraSliceParams.starterPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraSliceInstance(sampleRate)
}

/**
 * Strictly Zero-Allocation RT-safe Slicer & Chopper DSP Engine.
 *
 * Guarantees:
 * - Pre-allocated fixed voice pool: `Array(8) { SliceVoice() }` — ZERO allocations in [renderStereo].
 * - Smooth 5 ms `chokeFadeOut` when Cut Itself (Choke) is enabled — completely click-free slicing.
 * - `ONE_SHOT` and `GATE` trigger modes with linear interpolation, Reverse, and mandatory >= 3 ms edge fades.
 * - Per-slice zero-allocation DJ Filter (`< 0` Low-Pass, `0` Bypass, `> 0` High-Pass) with denormal guard.
 * - Optional global BPM Sync (1/2/4 bars repitch to DAW BPM).
 * - MIDI `C1..D#2` (36..51) maps to slices `0..15`; special audition note `126` runs full-sample Lazy Chop preview.
 */
class AuraSliceInstance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_SLICE

    companion object {
        private const val MAX_VOICES = 8
        private const val SLICE_COUNT = AuraSliceParams.SLICE_COUNT
        private const val DENORMAL_EPS = 1e-15f
        private const val CHOKE_FADE_SEC = 0.005f // 5 ms smooth anti-click choke fade
        private const val MIN_EDGE_FADE_SEC = 0.003f // 3 ms minimum fade-in & fade-out

        private val loaderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "AuraSlice-Loader").apply { isDaemon = true }
        }
    }

    /** Pre-allocated mutable slice parameters (zero allocations on audio thread). */
    private class RuntimeSlice(val index: Int) {
        @Volatile var isActive: Boolean = index < 8
        @Volatile var startNorm: Float = if (index < 8) index / 8f else 0f
        @Volatile var endNorm: Float = if (index < 8) (index + 1) / 8f else 0f
        @Volatile var pitchSemitones: Float = 0f
        @Volatile var reverse: Boolean = false
        @Volatile var gain: Float = 1f
        @Volatile var pan: Float = 0f
        @Volatile var djFilter: Float = 0f
        @Volatile var attackMs: Float = 3f
        @Volatile var releaseMs: Float = 15f
    }

    /** Pre-allocated voice slot inside `Array(8) { SliceVoice() }`. */
    private class SliceVoice {
        var active = false
        var isLazyPreview = false
        var sliceIndex = 0
        var noteId = 0L
        var midiPitch = 36
        var velocity = 1f
        var age = 0L

        var startSample = 0
        var endSample = 0
        var readPos = 0.0
        var reverse = false

        // Envelope & anti-click states
        var envGain = 0f
        var attackInc = 0.01f
        var releaseDec = 0.001f
        var inRelease = false
        var choking = false
        var chokeGain = 1f
        var chokeDec = 0.01f
        var elapsedSamples = 0f

        // Per-voice DJ Filter 2-stage 1-pole states (L/R)
        var lp1L = 0f; var lp2L = 0f
        var lp1R = 0f; var lp2R = 0f
        var hp1L = 0f; var hp2L = 0f
        var hp1R = 0f; var hp2R = 0f

        // MPE per-note pitch bend
        var mpeBendSemis = 0f

        fun resetFilter() {
            lp1L = 0f; lp2L = 0f
            lp1R = 0f; lp2R = 0f
            hp1L = 0f; hp2L = 0f
            hp1R = 0f; hp2R = 0f
        }
    }

    private val voices: Array<SliceVoice> = Array(MAX_VOICES) { SliceVoice() }
    private val slices: Array<RuntimeSlice> = Array(SLICE_COUNT) { RuntimeSlice(it) }
    private var voiceAgeCounter = 0L

    // Audio source management (external WAV/MP3/Mic buffer OR built-in starter loop)
    private val externalBufferRef = AtomicReference<SliceAudioBuffer?>(null)
    @Volatile private var builtInBuffer: SliceAudioBuffer = AuraSliceStarterLoops.get(AuraSliceStarterLoop.CLASSIC_BREAKBEAT)
    @Volatile private var builtInSourceIndex = 0
    private val loadGeneration = AtomicInteger(0)
    @Volatile private var loadedLibraryPath: String? = null
    @Volatile private var loadedFileMtime = -1L

    // Global parameters
    @Volatile private var pSourceId = 0
    @Volatile private var pChoke = true
    @Volatile private var pTriggerMode = AuraSliceTriggerMode.ONE_SHOT
    @Volatile private var pGlobalPitch = 0f
    @Volatile private var pBpmSync = AuraSliceBpmSync.BARS_2
    @Volatile private var pMasterGain = 0.90f

    // Host performance controls
    @Volatile private var hostBpm = 120.0
    @Volatile private var pitchBendSemis = 0f
    @Volatile private var tuningOffsetCents = 0f

    init {
        val defaultPreset = AuraSliceParams.starterPresets.firstOrNull()?.params ?: AuraSliceParams.defaultParams()
        for ((k, v) in defaultPreset) {
            setParameter(k, v)
        }
    }

    private fun activeBuffer(): SliceAudioBuffer {
        val ext = externalBufferRef.get()
        if (ext != null && ext.frameCount >= 64) return ext
        val srcIdx = pSourceId.coerceIn(0, AuraSliceStarterLoop.entries.lastIndex)
        if (srcIdx != builtInSourceIndex) {
            builtInSourceIndex = srcIdx
            builtInBuffer = AuraSliceStarterLoops.get(AuraSliceStarterLoop.entries[srcIdx])
        }
        return builtInBuffer
    }

    override fun setBpm(bpm: Double) {
        if (bpm.isFinite() && bpm > 20.0) {
            hostBpm = bpm.coerceIn(40.0, 260.0)
        }
    }

    override fun setPitchBend(semitones: Float) {
        pitchBendSemis = semitones.coerceIn(-24f, 24f)
    }

    override fun setTuningOffsetCents(cents: Float) {
        tuningOffsetCents = cents.coerceIn(-200f, 200f)
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        val clamped = semitoneOffset.coerceIn(-24f, 24f)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active && v.noteId == noteId) {
                v.mpeBendSemis = clamped
            }
        }
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraSliceParams.SOURCE_ID -> {
                val idx = value.roundToInt().coerceIn(0, AuraSliceStarterLoop.entries.lastIndex)
                pSourceId = idx
                if (idx != builtInSourceIndex) {
                    builtInSourceIndex = idx
                    builtInBuffer = AuraSliceStarterLoops.get(AuraSliceStarterLoop.entries[idx])
                }
            }
            AuraSliceParams.CHOKE -> pChoke = value >= 0.5f
            AuraSliceParams.TRIGGER_MODE -> pTriggerMode = AuraSliceTriggerMode.fromParam(value)
            AuraSliceParams.GLOBAL_PITCH -> pGlobalPitch = value.coerceIn(-12f, 12f)
            AuraSliceParams.BPM_SYNC -> pBpmSync = AuraSliceBpmSync.fromParam(value)
            AuraSliceParams.MASTER_GAIN -> pMasterGain = value.coerceIn(0f, 1.25f)
            else -> parseSliceParam(paramId, value)
        }
    }

    /** Parses compact slice parameter keys (`s0_on`, `s12_pt`, etc.) cleanly without regexes. */
    private fun parseSliceParam(paramId: String, value: Float) {
        if (paramId.length < 5 || paramId[0] != 's') return
        val underIdx = paramId.indexOf('_')
        if (underIdx <= 1 || underIdx + 2 >= paramId.length) return
        val sliceIdx = paramId.substring(1, underIdx).toIntOrNull() ?: return
        if (sliceIdx !in 0 until SLICE_COUNT) return
        val slice = slices[sliceIdx]
        val c1 = paramId[underIdx + 1]
        val c2 = paramId[underIdx + 2]
        when {
            c1 == 'o' && c2 == 'n' -> slice.isActive = value >= 0.5f
            c1 == 's' && c2 == 't' -> slice.startNorm = value.coerceIn(0f, 0.998f)
            c1 == 'e' && c2 == 'n' -> slice.endNorm = value.coerceIn(0.002f, 1f)
            c1 == 'p' && c2 == 't' -> slice.pitchSemitones = value.coerceIn(-12f, 12f)
            c1 == 'r' && c2 == 'v' -> slice.reverse = value >= 0.5f
            c1 == 'g' && c2 == 'n' -> slice.gain = value.coerceIn(0f, 1.5f)
            c1 == 'p' && c2 == 'n' -> slice.pan = value.coerceIn(-1f, 1f)
            c1 == 'f' && c2 == 'l' -> slice.djFilter = value.coerceIn(-1f, 1f)
            c1 == 'a' && c2 == 't' -> slice.attackMs = value.coerceIn(3f, 80f)
            c1 == 'r' && c2 == 'l' -> slice.releaseMs = value.coerceIn(5f, 500f)
        }
    }

    override fun loadLibraryAsset(path: String?, bank: Int, preset: Int) {
        val gen = loadGeneration.incrementAndGet()
        if (path.isNullOrBlank()) {
            loadedLibraryPath = null
            loadedFileMtime = -1L
            externalBufferRef.set(null)
            return
        }
        val mtime = runCatching { File(path).lastModified() }.getOrDefault(0L)
        if (path == loadedLibraryPath && mtime == loadedFileMtime && externalBufferRef.get() != null) return
        loadedLibraryPath = path
        loadedFileMtime = mtime
        loaderExecutor.execute {
            val loaded = AlchemyAudioImporter.getCachedOrLoadSync(path, maxWindowSec = 60f)
            if (loadGeneration.get() == gen) {
                externalBufferRef.set(
                    loaded?.let {
                        SliceAudioBuffer(
                            left = it.samples,
                            right = it.samples,
                            sampleRate = it.sampleRate,
                            displayName = it.displayName,
                            sourcePath = path
                        )
                    }
                )
            }
        }
    }

    override fun loadLibraryAssetSync(path: String?, bank: Int, preset: Int) {
        loadGeneration.incrementAndGet()
        val srcIdx = pSourceId.coerceIn(0, AuraSliceStarterLoop.entries.lastIndex)
        builtInSourceIndex = srcIdx
        builtInBuffer = AuraSliceStarterLoops.get(AuraSliceStarterLoop.entries[srcIdx])
        if (path.isNullOrBlank()) {
            loadedLibraryPath = null
            loadedFileMtime = -1L
            externalBufferRef.set(null)
            return
        }
        loadedLibraryPath = path
        loadedFileMtime = runCatching { File(path).lastModified() }.getOrDefault(0L)
        val loaded = AlchemyAudioImporter.getCachedOrLoadSync(path, maxWindowSec = 60f)
        externalBufferRef.set(
            loaded?.let {
                SliceAudioBuffer(
                    left = it.samples,
                    right = it.samples,
                    sampleRate = it.sampleRate,
                    displayName = it.displayName,
                    sourcePath = path
                )
            }
        )
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        val buf = activeBuffer()
        val totalFrames = buf.frameCount
        if (totalFrames < 64) return

        // Special full-sample Lazy Chop preview playback on MIDI 126
        if (pitch == AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE) {
            triggerLazyPreview(totalFrames)
            return
        }

        val sliceIdx = pitch - AuraSliceParams.BASE_MIDI_NOTE
        if (sliceIdx !in 0 until SLICE_COUNT) return
        val slice = slices[sliceIdx]
        if (!slice.isActive) return

        val st = (slice.startNorm * totalFrames).roundToInt().coerceIn(0, totalFrames - 32)
        val en = (slice.endNorm * totalFrames).roundToInt().coerceIn(st + 32, totalFrames)
        val vel = velocity.coerceIn(0.08f, 1f)

        val chokeStep = 1f / (CHOKE_FADE_SEC * sampleRate).coerceAtLeast(16f)

        // Smooth 5ms choke fade-out on all existing active voices when Cut Itself is enabled
        if (pChoke) {
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.active && !v.choking) {
                    v.choking = true
                    v.chokeGain = 1f
                    v.chokeDec = chokeStep
                }
            }
        } else {
            // Stop any running lazy preview when tapping slices
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.active && v.isLazyPreview) {
                    v.choking = true
                    v.chokeGain = 1f
                    v.chokeDec = chokeStep
                }
            }
        }

        // Pick a free voice slot, or steal the oldest choking/active voice
        var targetIdx = -1
        for (i in 0 until MAX_VOICES) {
            if (!voices[i].active) {
                targetIdx = i
                break
            }
        }
        if (targetIdx < 0) {
            var oldestChoking = -1
            var oldestChokingAge = Long.MAX_VALUE
            var oldestAny = 0
            var oldestAnyAge = Long.MAX_VALUE
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.choking && v.age < oldestChokingAge) {
                    oldestChokingAge = v.age
                    oldestChoking = i
                }
                if (v.age < oldestAnyAge) {
                    oldestAnyAge = v.age
                    oldestAny = i
                }
            }
            targetIdx = if (oldestChoking >= 0) oldestChoking else oldestAny
        }

        val v = voices[targetIdx]
        val atkSamples = (maxOf(MIN_EDGE_FADE_SEC, slice.attackMs * 0.001f) * sampleRate).coerceAtLeast(16f)
        val relSamples = (maxOf(MIN_EDGE_FADE_SEC, slice.releaseMs * 0.001f) * sampleRate).coerceAtLeast(16f)

        v.active = true
        v.isLazyPreview = false
        v.sliceIndex = sliceIdx
        v.noteId = noteId
        v.midiPitch = pitch
        v.velocity = vel
        v.age = ++voiceAgeCounter
        v.startSample = st
        v.endSample = en
        v.reverse = slice.reverse
        v.readPos = if (slice.reverse) (en - 1).toDouble() else st.toDouble()
        v.envGain = 0f
        v.attackInc = 1f / atkSamples
        v.releaseDec = 1f / relSamples
        v.inRelease = false
        v.choking = false
        v.chokeGain = 1f
        v.chokeDec = chokeStep
        v.elapsedSamples = 0f
        v.mpeBendSemis = 0f
        v.resetFilter()
    }

    private fun triggerLazyPreview(totalFrames: Int) {
        val chokeStep = 1f / (CHOKE_FADE_SEC * sampleRate).coerceAtLeast(16f)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active) {
                v.choking = true
                v.chokeGain = 1f
                v.chokeDec = chokeStep
            }
        }
        val slot = voices.indexOfFirst { !it.active }.takeIf { it >= 0 } ?: 0
        val v = voices[slot]
        val fadeSamples = (MIN_EDGE_FADE_SEC * sampleRate).coerceAtLeast(16f)
        v.active = true
        v.isLazyPreview = true
        v.sliceIndex = -1
        v.noteId = 0L
        v.midiPitch = AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE
        v.velocity = 1f
        v.age = ++voiceAgeCounter
        v.startSample = 0
        v.endSample = totalFrames
        v.reverse = false
        v.readPos = 0.0
        v.envGain = 0f
        v.attackInc = 1f / fadeSamples
        v.releaseDec = 1f / fadeSamples
        v.inRelease = false
        v.choking = false
        v.chokeGain = 1f
        v.chokeDec = chokeStep
        v.elapsedSamples = 0f
        v.mpeBendSemis = 0f
        v.resetFilter()
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        if (pitch == AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE) {
            val chokeStep = 1f / (CHOKE_FADE_SEC * sampleRate).coerceAtLeast(16f)
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.active && v.isLazyPreview) {
                    v.choking = true
                    v.chokeGain = 1f
                    v.chokeDec = chokeStep
                }
            }
            return
        }

        // In ONE_SHOT mode, key release does NOT cut the slice!
        if (pTriggerMode == AuraSliceTriggerMode.ONE_SHOT) return

        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active && !v.isLazyPreview && !v.inRelease) {
                val match = if (noteId != 0L) v.noteId == noteId else v.midiPitch == pitch
                if (match) {
                    v.inRelease = true
                }
            }
        }
    }

    override fun allNotesOff() {
        val chokeStep = 1f / (CHOKE_FADE_SEC * sampleRate).coerceAtLeast(16f)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active) {
                v.choking = true
                v.chokeGain = 1f
                v.chokeDec = chokeStep
            }
        }
        AuraSliceTelemetryBus.clear()
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in 0 until MAX_VOICES) {
            if (voices[i].active) c++
        }
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        val buf = activeBuffer()
        val bufL = buf.left
        val bufR = buf.right
        val totalFrames = bufL.size
        if (totalFrames < 4) return

        val srcRateRatio = buf.sampleRate.toDouble() / sampleRate.coerceAtLeast(8000f).toDouble()
        val syncBars = pBpmSync.bars
        val bpmPitchRatio = if (syncBars > 0) {
            val sampleDurSec = totalFrames.toDouble() / buf.sampleRate.coerceAtLeast(8000).toDouble()
            val targetDurSec = (syncBars * 4.0) * (60.0 / hostBpm.coerceIn(40.0, 260.0))
            (sampleDurSec / targetDurSec).coerceIn(0.25, 4.0)
        } else {
            1.0
        }

        val globalSemis = pGlobalPitch + pitchBendSemis + (tuningOffsetCents * 0.01f)
        val masterGain = pMasterGain
        val minEdgeFadeSamples = (MIN_EDGE_FADE_SEC * sampleRate).coerceAtLeast(16f)

        var newestPlayheadNorm = -1f
        var newestSliceIdx = -1
        var newestAge = -1L
        var lazyActive = false
        var lazyNorm = 0f
        var blockPeak = 0f

        for (vIdx in 0 until MAX_VOICES) {
            val v = voices[vIdx]
            if (!v.active) continue

            val slice = if (!v.isLazyPreview && v.sliceIndex in 0 until SLICE_COUNT) slices[v.sliceIndex] else null
            val slicePitch = slice?.pitchSemitones ?: 0f
            val sliceGain = slice?.gain ?: 1f
            val slicePan = slice?.pan ?: 0f
            val djFilter = slice?.djFilter ?: 0f

            // Equal-power stereo panning
            val panAngle = ((slicePan + 1f) * 0.25f * PI).toFloat()
            val panL = cos(panAngle.toDouble()).toFloat() * 1.4142f
            val panR = sin(panAngle.toDouble()).toFloat() * 1.4142f

            // Precompute DJ Filter 1-pole alpha once per voice per block (strictly zero allocations!)
            val filterActive = abs(djFilter) > 0.015f
            val isHighPass = djFilter > 0f
            val filterAlpha: Float = if (!filterActive) {
                1f
            } else if (!isHighPass) {
                // Low-Pass sweep: 17000 Hz down to 130 Hz as djFilter goes 0 -> -1
                val amt = (-djFilter).coerceIn(0f, 1f)
                val hz = (17000.0 * exp(ln(130.0 / 17000.0) * amt)).toFloat().coerceIn(80f, sampleRate * 0.45f)
                (1f - exp((-2.0 * PI * hz / sampleRate).toDouble()).toFloat()).coerceIn(0.001f, 0.99f)
            } else {
                // High-Pass sweep: 35 Hz up to 8500 Hz as djFilter goes 0 -> +1
                val amt = djFilter.coerceIn(0f, 1f)
                val hz = (35.0 * exp(ln(8500.0 / 35.0) * amt)).toFloat().coerceIn(30f, sampleRate * 0.44f)
                (1f - exp((-2.0 * PI * hz / sampleRate).toDouble()).toFloat()).coerceIn(0.001f, 0.99f)
            }

            val totalSemis = if (v.isLazyPreview) {
                globalSemis.toDouble()
            } else {
                (slicePitch + globalSemis + v.mpeBendSemis).toDouble()
            }
            val speed = (srcRateRatio * bpmPitchRatio * 2.0.pow(totalSemis / 12.0)).coerceIn(0.08, 8.0)

            val st = v.startSample.coerceIn(0, totalFrames - 2)
            val en = v.endSample.coerceIn(st + 2, totalFrames)
            val voiceGainBase = v.velocity * sliceGain * masterGain * 0.62f

            for (i in 0 until frames) {
                if (!v.active) break

                val pos = v.readPos
                val i0 = pos.toInt()
                if (i0 < st || i0 >= en) {
                    v.active = false
                    break
                }
                val i1 = (i0 + 1).coerceAtMost(totalFrames - 1)
                val frac = (pos - i0).toFloat()

                // Linear interpolation between sample[i] and sample[i + 1]
                var sL = bufL[i0] + (bufL[i1] - bufL[i0]) * frac
                var sR = bufR[i0] + (bufR[i1] - bufR[i0]) * frac

                // Mandatory anti-click envelope (attack >= 3ms, release >= 3ms, boundary fade >= 3ms)
                var env = v.envGain
                if (!v.inRelease) {
                    if (env < 1f) {
                        env += v.attackInc
                        if (env > 1f) env = 1f
                    }
                } else {
                    env -= v.releaseDec
                    if (env <= 0f) {
                        env = 0f
                        v.active = false
                    }
                }
                v.envGain = env

                // Edge boundary anti-click fade-out near endSample (or startSample when reversed)
                val distToBoundary = if (v.reverse) (pos - st).toFloat() else (en - 1 - pos).toFloat()
                val edgeFadeSamples = minEdgeFadeSamples * speed.toFloat().coerceAtLeast(0.5f)
                val edgeGain = if (distToBoundary < edgeFadeSamples) {
                    (distToBoundary / edgeFadeSamples.coerceAtLeast(1f)).coerceIn(0f, 1f)
                } else {
                    1f
                }

                // 5ms smooth Choke Fade-Out
                var chokeMul = 1f
                if (v.choking) {
                    v.chokeGain -= v.chokeDec
                    if (v.chokeGain <= 0f) {
                        v.chokeGain = 0f
                        v.active = false
                        break
                    }
                    chokeMul = v.chokeGain
                }

                // Per-slice 2-stage zero-allocation DJ Filter with denormal guard
                if (filterActive) {
                    if (!isHighPass) {
                        v.lp1L += filterAlpha * (sL - v.lp1L)
                        v.lp2L += filterAlpha * (v.lp1L - v.lp2L)
                        v.lp1R += filterAlpha * (sR - v.lp1R)
                        v.lp2R += filterAlpha * (v.lp1R - v.lp2R)
                        if (abs(v.lp1L) < DENORMAL_EPS) v.lp1L = 0f
                        if (abs(v.lp2L) < DENORMAL_EPS) v.lp2L = 0f
                        if (abs(v.lp1R) < DENORMAL_EPS) v.lp1R = 0f
                        if (abs(v.lp2R) < DENORMAL_EPS) v.lp2R = 0f
                        sL = v.lp2L
                        sR = v.lp2R
                    } else {
                        v.hp1L += filterAlpha * (sL - v.hp1L)
                        val h1L = sL - v.hp1L
                        v.hp2L += filterAlpha * (h1L - v.hp2L)
                        val h2L = h1L - v.hp2L

                        v.hp1R += filterAlpha * (sR - v.hp1R)
                        val h1R = sR - v.hp1R
                        v.hp2R += filterAlpha * (h1R - v.hp2R)
                        val h2R = h1R - v.hp2R

                        if (abs(v.hp1L) < DENORMAL_EPS) v.hp1L = 0f
                        if (abs(v.hp2L) < DENORMAL_EPS) v.hp2L = 0f
                        if (abs(v.hp1R) < DENORMAL_EPS) v.hp1R = 0f
                        if (abs(v.hp2R) < DENORMAL_EPS) v.hp2R = 0f
                        sL = h2L
                        sR = h2R
                    }
                }

                val totalGain = voiceGainBase * env * edgeGain * chokeMul
                val outL = (sL * totalGain * panL).coerceIn(-1f, 1f)
                val outR = (sR * totalGain * panR).coerceIn(-1f, 1f)

                left[i] = (left[i] + outL).coerceIn(-1.5f, 1.5f)
                right[i] = (right[i] + outR).coerceIn(-1.5f, 1.5f)

                val pAbs = maxOf(abs(outL), abs(outR))
                if (pAbs > blockPeak) blockPeak = pAbs

                // Advance readPos (forward or reverse)
                v.readPos = if (v.reverse) pos - speed else pos + speed
                v.elapsedSamples += 1f
                if (v.reverse && v.readPos < st) {
                    v.active = false
                } else if (!v.reverse && v.readPos >= en) {
                    v.active = false
                }
            }

            if (v.active && !v.choking) {
                val normPos = (v.readPos / totalFrames.toDouble()).toFloat().coerceIn(0f, 1f)
                if (v.isLazyPreview) {
                    lazyActive = true
                    lazyNorm = normPos
                } else if (v.age > newestAge) {
                    newestAge = v.age
                    newestPlayheadNorm = normPos
                    newestSliceIdx = v.sliceIndex
                }
            }
        }

        // Soft headroom safety on summed block when playing polyphonic slices (100% linear below 0.85f)
        if (blockPeak > 0.85f) {
            for (i in 0 until frames) {
                left[i] = FastDspMath.softKneeLimit085(left[i])
                right[i] = FastDspMath.softKneeLimit085(right[i])
            }
        }

        AuraSliceTelemetryBus.publish(
            playheadNorm = if (lazyActive) lazyNorm else newestPlayheadNorm,
            sliceIdx = newestSliceIdx,
            lazyActive = lazyActive,
            lazyNorm = lazyNorm,
            blockPeak = blockPeak.coerceIn(0f, 1f)
        )
    }
}
