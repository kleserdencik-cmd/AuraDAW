package com.example.plugins.sampler

import com.example.audio.FastDspMath
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import com.example.plugins.sampler.kontakt.KontaktLoadDiagnostics
import com.example.plugins.sampler.kontakt.SamplerLegatoMode
import com.example.plugins.sampler.kontakt.SamplerLiveGroupRegistry
import com.example.plugins.sampler.kontakt.SamplerLiveGroupState
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure DSP math helpers for AuraSampler (directly unit-testable, zero-allocation where LUT-backed).
 */
object SamplerDspMath {

    /**
     * 4-point Cubic Hermite (Catmull-Rom) interpolation for artifact-free sample pitching.
     */
    fun hermite4(y0: Float, y1: Float, y2: Float, y3: Float, frac: Float): Float {
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        return ((c3 * frac + c2) * frac + c1) * frac + c0
    }

    /**
     * Applies velocity curve shaping:
     * 0 = Soft (convex, louder at soft hits), 1 = Linear, 2 = Hard (concave, expressive dynamics).
     */
    fun applyVelocityCurve(vel01: Float, curveIndex: Int): Float {
        val v127 = (vel01.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(1, 127)
        return SamplerDspLuts.velocityCurveFast(v127, curveIndex)
    }

    /**
     * Maps normalized macro cutoff (0..1) logarithmically to 80 Hz .. 20,000 Hz.
     */
    fun normalizedToCutoffHz(norm: Float): Float =
        SamplerDspLuts.normalizedToCutoffHzFast(norm)

    /**
     * Maps normalized macro ADSR time (0..1) to seconds (0.001s .. maxSec).
     */
    fun normalizedToTimeSec(norm: Float, maxSec: Float = 5.0f): Float {
        val x = norm.coerceIn(0f, 1f)
        return 0.001f + x * x * x * maxSec
    }
}

/**
 * Flagship modular instrument plugin: **AuraSampler** — Universal Pro Multi-Sampler Core.
 * Supports SoundFont 2 (.sf2), SFZ v1/v2 (.sfz / .zip), and pluggable future formats
 * (.sf3, Decent Sampler, .nki) via [SamplerInstrument] and [SamplerFormatRegistry].
 */
object AuraSamplerPlugin : AuraInstrumentPlugin {

    override val descriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_SAMPLER,
        name = "AuraSampler",
        shortDescription = "Универсальный 64-голосный мультисэмплер (.sf2 / .sf3 / .sfz v2 / .multisample / .dspreset / .nki)",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SAMPLER,
        badge = "SAMPLER",
        accentColor = 0xFF00D4B4L,
        supportsExternalLibraries = true,
        supportedExtensions = listOf("sf2", "sf3", "sfz", "multisample", "dspreset", "dslibrary", "nki", "nkm", "zip"),
        parameters = listOf(
            PluginParamSpec(
                id = "cutoff",
                name = "Cutoff",
                min = 0f,
                max = 1f,
                defaultValue = 1.0f,
                formatter = { v ->
                    val hz = SamplerDspMath.normalizedToCutoffHz(v)
                    if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f)
                    else "${hz.roundToInt()} Hz"
                }
            ),
            PluginParamSpec(
                id = "resonance",
                name = "Resonance",
                min = 0f,
                max = 1f,
                defaultValue = 0.10f,
                unit = "%"
            ),
            PluginParamSpec(
                id = "vel_to_filter",
                name = "Vel→Cut",
                min = 0f,
                max = 1f,
                defaultValue = 0.30f,
                unit = "%"
            ),
            PluginParamSpec(
                id = "filter_mode",
                name = "Filter Mode",
                min = 0f,
                max = 5f,
                defaultValue = 0f,
                valueLabels = listOf("Auto", "LP12", "LP24", "HP12", "BP12", "Notch")
            ),
            PluginParamSpec(
                id = "dynamics_cc1",
                name = "Dynamics",
                min = 0f,
                max = 1f,
                defaultValue = 0.75f,
                unit = "%"
            ),
            PluginParamSpec(
                id = "attack",
                name = "Attack",
                min = 0f,
                max = 1f,
                defaultValue = 0.0f,
                formatter = { v -> formatTimeMs(SamplerDspMath.normalizedToTimeSec(v, 4.0f)) }
            ),
            PluginParamSpec(
                id = "decay",
                name = "Decay",
                min = 0f,
                max = 1f,
                defaultValue = 0.50f,
                formatter = { v -> formatTimeMs(SamplerDspMath.normalizedToTimeSec(v, 6.0f)) }
            ),
            PluginParamSpec(
                id = "sustain",
                name = "Sustain",
                min = 0f,
                max = 1f,
                defaultValue = 1.0f,
                unit = "%"
            ),
            PluginParamSpec(
                id = "release",
                name = "Release",
                min = 0f,
                max = 1f,
                defaultValue = 0.20f,
                formatter = { v -> formatTimeMs(SamplerDspMath.normalizedToTimeSec(v, 6.0f)) }
            ),
            PluginParamSpec(
                id = "gain",
                name = "Gain",
                min = 0f,
                max = 1.5f,
                defaultValue = 1.0f,
                formatter = { v -> "${(v * 100f).roundToInt()}%" }
            ),
            PluginParamSpec(
                id = "transpose",
                name = "Transpose",
                min = -24f,
                max = 24f,
                defaultValue = 0f,
                formatter = { v ->
                    val st = v.roundToInt()
                    if (st > 0) "+$st st" else "$st st"
                }
            ),
            PluginParamSpec(
                id = "fine_tune",
                name = "Fine",
                min = -100f,
                max = 100f,
                defaultValue = 0f,
                formatter = { v ->
                    val ct = v.roundToInt()
                    if (ct > 0) "+$ct ct" else "$ct ct"
                }
            ),
            PluginParamSpec(
                id = "stereo_width",
                name = "Width",
                min = 0f,
                max = 1.5f,
                defaultValue = 1.0f,
                formatter = { v -> "${(v * 100f).roundToInt()}%" }
            ),
            PluginParamSpec(
                id = "vel_curve",
                name = "Vel Curve",
                min = 0f,
                max = 2f,
                defaultValue = 1f,
                valueLabels = listOf("Soft", "Linear", "Hard")
            )
        ),
        quickTileParamIds = listOf("cutoff", "attack", "release", "gain"),
        presets = listOf(
            AuraPluginPreset(
                id = "sampler_default",
                name = "Natural Studio",
                params = mapOf(
                    "cutoff" to 1.0f,
                    "resonance" to 0.10f,
                    "vel_to_filter" to 0.30f,
                    "filter_mode" to 0f,
                    "dynamics_cc1" to 0.75f,
                    "attack" to 0.0f,
                    "decay" to 0.50f,
                    "sustain" to 1.0f,
                    "release" to 0.20f,
                    "gain" to 1.0f,
                    "stereo_width" to 1.0f,
                    "vel_curve" to 1f
                )
            ),
            AuraPluginPreset(
                id = "sampler_warm_felt",
                name = "Warm Felt",
                params = mapOf(
                    "cutoff" to 0.62f,
                    "resonance" to 0.16f,
                    "vel_to_filter" to 0.55f,
                    "filter_mode" to 1f,
                    "dynamics_cc1" to 0.55f,
                    "attack" to 0.08f,
                    "decay" to 0.55f,
                    "sustain" to 0.85f,
                    "release" to 0.38f,
                    "gain" to 1.05f,
                    "stereo_width" to 1.15f,
                    "vel_curve" to 0f
                )
            ),
            AuraPluginPreset(
                id = "sampler_cinematic_pad",
                name = "Cinematic Swell",
                params = mapOf(
                    "cutoff" to 0.72f,
                    "resonance" to 0.22f,
                    "vel_to_filter" to 0.45f,
                    "filter_mode" to 2f,
                    "dynamics_cc1" to 0.85f,
                    "attack" to 0.46f,
                    "decay" to 0.65f,
                    "sustain" to 0.90f,
                    "release" to 0.62f,
                    "gain" to 0.95f,
                    "stereo_width" to 1.35f,
                    "vel_curve" to 1f
                )
            )
        )
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraSamplerInstance(sampleRate)

    private fun formatTimeMs(sec: Float): String =
        if (sec < 1f) "${(sec * 1000f).roundToInt()} ms"
        else String.format(Locale.US, "%.2f s", sec)
}

/**
 * Universal Pro 64-Voice (configurable up to 96) Real-Time Multi-Sampler DSP Core.
 *
 * Strict Pure-Kotlin Real-Time Audio Guarantees:
 * - **ZERO heap allocations** inside [renderStereo], [noteOn], [noteOff], [setControlChange],
 *   [setSustain], [setPitchBend], and [allNotesOff].
 * - All 64 [UniversalSamplerVoice] slots, MIDI CC arrays, Round-Robin counters, key-hold
 *   timers, and scratch buffers are pre-allocated ONCE at initialization.
 * - O(1) CSR note lookup via [SamplerInstrument.noteRegionOffsets] & [SamplerInstrument.noteRegionIndices].
 * - Pre-computed LUTs ([SamplerDspLuts]) for Equal-Power crossfades, -3 dB pan law, exponential
 *   DAHDSR envelopes, dB-to-linear, cents-to-ratio, and velocity curves.
 * - Lock-free instrument swap via [AtomicReference].
 */
class AuraSamplerInstance(
    private val sampleRate: Float,
    val voicePoolSize: Int = MAX_VOICES
) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_SAMPLER

    companion object {
        const val MAX_VOICES = 64
        const val MAX_SUPPORTED_VOICES = 96
        private const val MAX_RR_SLOTS = 256
        private const val MAX_GROUPS_TRACKED = 128
        private const val MAX_SCRATCH_FRAMES = 4096
    }

    private val actualPoolSize: Int = voicePoolSize.coerceIn(16, MAX_SUPPORTED_VOICES)
    private val voices = Array(actualPoolSize) { UniversalSamplerVoice() }
    private val instrumentRef = AtomicReference<SamplerInstrument?>(null)

    // Pre-allocated RT scratch buffers (reused across every renderStereo call)
    private val scratchL = FloatArray(MAX_SCRATCH_FRAMES)
    private val scratchR = FloatArray(MAX_SCRATCH_FRAMES)
    private val decentInlineFx = DecentInlineFxProcessor(sampleRate)

    // Pre-allocated lock-free RT MIDI CC arrays (0..127), initialized to GM defaults
    private val ccTarget = FloatArray(128).apply {
        this[1] = 0.75f          // CC1 Mod Wheel / Dynamics
        this[7] = 1.0f           // CC7 Channel Volume
        this[10] = 0.5f          // CC10 Pan center
        this[11] = 1.0f          // CC11 Expression
        this[74] = 0.5f          // CC74 Filter Cutoff neutral
    }
    private val ccSmooth = ccTarget.copyOf()

    // Pre-allocated RT Round-Robin, Key-Hold (for rt_decay & Legato), and Keyswitch state
    private val rrCounters = IntArray(MAX_RR_SLOTS)
    private val keyIsDown = BooleanArray(128)
    private val keyHeldSec = FloatArray(128)
    private val keyLastVel01 = FloatArray(128) { 0.8f }
    private val keyLastVel127 = IntArray(128) { 100 }
    private var heldKeyCount: Int = 0
    private var lastPlayedPitch: Int = -1
    private val prng = FastXorShift32(0x4A91F32B)

    @Volatile private var activeKeyswitchKey: Int = -1
    @Volatile private var requestedLibPath: String? = null
    @Volatile private var requestedBank: Int = 0
    @Volatile private var requestedPreset: Int = 0
    private val loadGeneration = AtomicInteger(0)
    private val pendingVoiceClear = AtomicBoolean(false)
    @Volatile private var activeLoadJob: kotlinx.coroutines.Job? = null
    @Volatile private var voiceCounterRef: AtomicInteger? = null
    @Volatile private var keyswitchCounterRef: AtomicInteger? = null

    // Macro parameters (volatile for lock-free RT visibility)
    @Volatile private var macroGain: Float = 1.0f
    @Volatile private var macroCutoff: Float = 1.0f
    @Volatile private var macroResonance: Float = 0.10f
    @Volatile private var macroVelToFilter: Float = 0.30f
    @Volatile private var macroFilterMode: Int = 0 // 0=Auto, 1=LP12, 2=LP24, 3=HP12, 4=BP12, 5=Notch
    @Volatile private var macroAttack: Float = 0.0f
    @Volatile private var macroDecay: Float = 0.50f
    @Volatile private var macroSustain: Float = 1.0f
    @Volatile private var macroRelease: Float = 0.20f
    @Volatile private var macroTranspose: Float = 0f
    @Volatile private var macroFineTune: Float = 0f
    @Volatile private var macroStereoWidth: Float = 1.0f
    @Volatile private var macroVelCurve: Int = 1

    @Volatile private var pitchBendSt: Float = 0f
    @Volatile private var sustainPedalDown: Boolean = false
    @Volatile private var tuningOffsetCents: Float = 0f
    @Volatile private var activeVoiceCountCached: Int = 0

    private var voiceAgeSeq: Long = 0L
    private val chokeSamples: Int = (sampleRate * 0.003f).roundToInt().coerceAtLeast(16)
    private val legatoChokeSamples: Int = (sampleRate * 0.012f).roundToInt().coerceAtLeast(64)
    private val invSampleRate: Float = 1.0f / sampleRate.coerceAtLeast(8000f)

    override fun getActiveVoiceCount(): Int = activeVoiceCountCached

    fun getActiveKeyswitchKey(): Int = activeKeyswitchKey

    /**
     * Non-blocking library & preset loader (safe to call from RT audio loop!).
     */
    override fun loadLibraryAsset(path: String?, bank: Int, preset: Int) {
        if (path == requestedLibPath && bank == requestedBank && preset == requestedPreset) return
        val switchingPreset = requestedLibPath != null
        requestedLibPath = path
        requestedBank = bank
        requestedPreset = preset
        val gen = loadGeneration.incrementAndGet()

        activeLoadJob?.cancel()
        instrumentRef.set(null)
        pendingVoiceClear.set(true)
        voiceCounterRef = if (!path.isNullOrBlank()) {
            SamplerTelemetry.getOrCreateVoiceCounter(path, bank, preset)
        } else {
            null
        }
        keyswitchCounterRef = if (!path.isNullOrBlank()) {
            SamplerTelemetry.getOrCreateKeyswitchCounter(path, bank, preset)
        } else {
            null
        }

        if (path.isNullOrBlank()) return

        SamplerTelemetry.reportLoading(path, bank, preset, "Чтение метаданных…")
        activeLoadJob = SamplerLibraryManager.launchInstrumentLoad {
            if (gen != loadGeneration.get()) return@launchInstrumentLoad

            if (switchingPreset && !path.endsWith(".sf3", ignoreCase = true) && !path.endsWith(".sf2", ignoreCase = true)) {
                SamplerSampleCache.clear()
            }

            val loaded = try {
                SamplerLibraryManager.loadInstrumentBlocking(path, bank, preset) { progress, stage ->
                    if (gen == loadGeneration.get()) {
                        SamplerTelemetry.reportProgress(path, bank, preset, progress, stage)
                    }
                }
            } catch (_: OutOfMemoryError) {
                SamplerSampleCache.clear()
                null
            } catch (_: Throwable) {
                null
            }
            if (gen == loadGeneration.get()) {
                if (loaded != null) {
                    val prepared = attachLiveGroupState(loaded)
                    if (prepared.hasDfdStreams) {
                        ensureDfdSlotsAllocated()
                    }
                    applyInitialCcValues(prepared)
                    activeKeyswitchKey = prepared.defaultKeyswitchKey
                    keyswitchCounterRef?.set(prepared.defaultKeyswitchKey)
                    instrumentRef.set(prepared)
                    SamplerTelemetry.reportLoadedInstrument(prepared)
                } else {
                    instrumentRef.set(null)
                    val diagMsg = KontaktLoadDiagnostics.get(path, bank, preset)?.message
                    SamplerTelemetry.reportError(
                        path,
                        bank,
                        preset,
                        diagMsg ?: "Не удалось загрузить пресет (нехватка RAM или формат)"
                    )
                }
            }
        }
    }

    /**
     * Synchronous loader for offline WAV/M4A/Stems exports and unit tests.
     */
    override fun loadLibraryAssetSync(path: String?, bank: Int, preset: Int) {
        requestedLibPath = path
        requestedBank = bank
        requestedPreset = preset
        loadGeneration.incrementAndGet()
        activeLoadJob?.cancel()
        instrumentRef.set(null)
        clearAllVoicesImmediate()
        voiceCounterRef = if (!path.isNullOrBlank()) {
            SamplerTelemetry.getOrCreateVoiceCounter(path, bank, preset)
        } else {
            null
        }
        keyswitchCounterRef = if (!path.isNullOrBlank()) {
            SamplerTelemetry.getOrCreateKeyswitchCounter(path, bank, preset)
        } else {
            null
        }
        if (path.isNullOrBlank()) return

        val loaded = try {
            SamplerLibraryManager.loadInstrumentBlocking(path, bank, preset)
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
            null
        } catch (_: Throwable) {
            null
        }
        if (loaded != null) {
            val prepared = attachLiveGroupState(loaded)
            if (prepared.hasDfdStreams) {
                ensureDfdSlotsAllocated()
            }
            applyInitialCcValues(prepared)
            activeKeyswitchKey = prepared.defaultKeyswitchKey
            keyswitchCounterRef?.set(prepared.defaultKeyswitchKey)
            instrumentRef.set(prepared)
            SamplerTelemetry.reportLoadedInstrument(prepared)
        } else {
            instrumentRef.set(null)
        }
    }

    /**
     * Direct preset injection (backward-compatible helper for unit tests).
     */
    fun setLoadedPresetDirect(loaded: LoadedSamplerPreset?) {
        setInstrumentDirect(loaded?.toUnifiedInstrument())
    }

    /**
     * Direct unified [SamplerInstrument] injection (for unit tests & future custom loaders).
     */
    fun setInstrumentDirect(instrument: SamplerInstrument?) {
        clearAllVoicesImmediate()
        val prepared = instrument?.let { attachLiveGroupState(it) }
        if (prepared != null && prepared.hasDfdStreams) {
            ensureDfdSlotsAllocated()
        }
        if (prepared != null) {
            applyInitialCcValues(prepared)
        }
        activeKeyswitchKey = prepared?.defaultKeyswitchKey ?: -1
        keyswitchCounterRef?.set(activeKeyswitchKey)
        instrumentRef.set(prepared)
    }

    private fun attachLiveGroupState(instrument: SamplerInstrument): SamplerInstrument {
        val bundle = SamplerLiveGroupRegistry.register(instrument)
        return if (instrument.liveGroupState === bundle.state && instrument.groupAnalysis === bundle.analysis) {
            instrument
        } else {
            instrument.withLiveGroupState(bundle.state, bundle.analysis)
        }
    }

    /**
     * Pre-allocates DFD double-buffered streaming slots ONCE on a non-RT thread when a
     * DFD-backed instrument is loaded (zero allocations inside audio callback!).
     */
    private fun ensureDfdSlotsAllocated() {
        for (i in 0 until actualPoolSize) {
            if (voices[i].dfdSlot == null) {
                voices[i].dfdSlot = SamplerDfdEngine.createSlot()
            }
        }
    }

    /**
     * Synchronously fulfills all pending DFD disk page fetches across active voices
     * (used by deterministic offline rendering & unit tests; never called in real-time audio).
     */
    fun fulfillPendingDfdSync() {
        for (i in 0 until actualPoolSize) {
            val slot = voices[i].dfdSlot
            if (voices[i].active && slot != null) {
                SamplerDfdEngine.fulfillSlotSync(slot)
            }
        }
    }

    private fun applyInitialCcValues(inst: SamplerInstrument) {
        if (inst.initialCcValues.isEmpty()) return
        for ((cc, val01) in inst.initialCcValues) {
            if (cc in 0..127) {
                val c = val01.coerceIn(0f, 1f)
                ccTarget[cc] = c
                ccSmooth[cc] = c
            }
        }
    }

    private fun clearAllVoicesImmediate() {
        for (i in 0 until actualPoolSize) {
            voices[i].clearImmediate()
        }
        for (k in 0 until 128) {
            keyIsDown[k] = false
            keyHeldSec[k] = 0f
        }
        heldKeyCount = 0
        lastPlayedPitch = -1
        activeVoiceCountCached = 0
        decentInlineFx.reset()
    }

    override fun setParameter(paramId: String, value: Float) {
        when (paramId) {
            "gain" -> macroGain = value.coerceIn(0f, 1.5f)
            "cutoff" -> macroCutoff = value.coerceIn(0f, 1f)
            "resonance" -> macroResonance = value.coerceIn(0f, 1f)
            "vel_to_filter" -> macroVelToFilter = value.coerceIn(0f, 1f)
            "filter_mode" -> macroFilterMode = value.roundToInt().coerceIn(0, 5)
            "dynamics_cc1" -> {
                val c = value.coerceIn(0f, 1f)
                ccTarget[1] = c
            }
            "attack" -> macroAttack = value.coerceIn(0f, 1f)
            "decay" -> macroDecay = value.coerceIn(0f, 1f)
            "sustain" -> macroSustain = value.coerceIn(0f, 1f)
            "release" -> macroRelease = value.coerceIn(0f, 1f)
            "transpose" -> macroTranspose = value.coerceIn(-24f, 24f)
            "fine_tune" -> macroFineTune = value.coerceIn(-100f, 100f)
            "stereo_width" -> macroStereoWidth = value.coerceIn(0f, 1.5f)
            "vel_curve" -> macroVelCurve = value.roundToInt().coerceIn(0, 2)
        }
    }

    override fun setControlChange(cc: Int, value01: Float) {
        if (cc !in 0..127) return
        val clamped = value01.coerceIn(0f, 1f)
        ccTarget[cc] = clamped
        if (activeVoiceCountCached == 0) {
            ccSmooth[cc] = clamped
        }
        if (cc == 64) {
            setSustain(clamped >= 0.5f)
        }
    }

    override fun setPitchBend(semitones: Float) {
        pitchBendSt = semitones.coerceIn(-12f, 12f)
    }

    override fun setTuningOffsetCents(cents: Float) {
        tuningOffsetCents = cents.coerceIn(-100f, 100f)
    }

    override fun setSustain(pressed: Boolean) {
        val wasDown = sustainPedalDown
        sustainPedalDown = pressed
        ccTarget[64] = if (pressed) 1f else 0f
        if (wasDown && !pressed) {
            val inst = instrumentRef.get()
            for (i in 0 until actualPoolSize) {
                val v = voices[i]
                if (v.active && v.sustainedByPedal) {
                    v.sustainedByPedal = false
                    val releasedPitch = v.pitch
                    val releasedNoteId = v.noteId
                    v.triggerRelease()
                    if (inst != null && (inst.hasReleaseTriggers || inst.liveGroupState?.hasAnyReleaseGroups == true)) {
                        triggerReleaseRegions(inst, releasedNoteId, releasedPitch, isPhysicalKeyUp = false)
                    }
                }
            }
        }
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        val clamped = semitoneOffset.coerceIn(-48f, 48f)
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            if (v.active && v.noteId == noteId) {
                v.mpeBendTarget = clamped
            }
        }
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        if (pitch !in 0..127) return
        val inst = instrumentRef.get() ?: return

        // 1. Keyswitch handling (switches articulation silently if key is exclusively a keyswitch)
        if (inst.keyswitchKeys[pitch]) {
            activeKeyswitchKey = pitch
            keyswitchCounterRef?.set(pitch)
            if (!inst.coveredKeys[pitch]) {
                return
            }
        }

        val startIdx = inst.noteRegionOffsets[pitch]
        val endIdx = inst.noteRegionOffsets[pitch + 1]
        if (startIdx >= endIdx) return

        val vel127Raw = (velocity.coerceIn(0.008f, 1f) * 127f).roundToInt().coerceIn(1, 127)
        val velShaped = SamplerDspLuts.velocityCurveFast(vel127Raw, macroVelCurve)
        val vel127 = (velShaped * 127f).roundToInt().coerceIn(1, 127)

        val wasAnyKeyDown = heldKeyCount > 0
        if (!keyIsDown[pitch]) {
            keyIsDown[pitch] = true
            heldKeyCount++
        }
        keyHeldSec[pitch] = 0f
        keyLastVel01[pitch] = velShaped
        keyLastVel127[pitch] = vel127

        // Draw ONE uniform random value per noteOn so complementary lorand/hirand layers partition cleanly
        val noteRand = prng.nextFloat01()

        // Advance per-note Round-Robin counter once per noteOn (zero allocation)
        val rrBaseStep = rrCounters[pitch]
        rrCounters[pitch] = rrBaseStep + 1

        val regions = inst.regions
        val groups = inst.groups
        val idxTable = inst.noteRegionIndices
        val currentKs = activeKeyswitchKey
        val prevPitch = lastPlayedPitch
        val liveState = inst.liveGroupState
        val legatoMode = liveState?.getLegatoMode() ?: SamplerLegatoMode.OFF
        val isLegatoTransition = wasAnyKeyDown && prevPitch in 0..127 && prevPitch != pitch
        val legatoInterval = if (isLegatoTransition) (pitch - prevPitch) else 0

        // Pre-scan whether an exact True Legato interval group exists for this transition (zero allocations)
        var hasExactTrueLegato = false
        var hasFallbackTrueLegato = false
        if (isLegatoTransition && legatoMode == SamplerLegatoMode.TRUE_LEGATO && liveState != null && liveState.hasAnyLegatoGroups) {
            for (k in startIdx until endIdx) {
                val reg = regions[idxTable[k]]
                if (vel127 < reg.loVel || vel127 > reg.hiVel) continue
                val gIdx = reg.groupIndex
                if (gIdx !in 0 until liveState.groupCount) continue
                if (!liveState.isGroupAudible(gIdx)) continue
                if (liveState.roleOrdinals[gIdx] != SamplerGroupRole.LEGATO_INTERVAL.ordinal) continue
                val gInterval = liveState.intervalSemitones[gIdx]
                if (gInterval == legatoInterval) {
                    hasExactTrueLegato = true
                    break
                } else if (gInterval == 0) {
                    hasFallbackTrueLegato = true
                }
            }
        }

        // Choke previous sustaining voices monophonically during active Legato / Simulated Legato transitions
        if (isLegatoTransition && legatoMode != SamplerLegatoMode.OFF) {
            for (vi in 0 until actualPoolSize) {
                val v = voices[vi]
                if (v.active && !v.isReleaseTriggerVoice && v.pitch != pitch &&
                    v.envStage != UniversalSamplerVoice.ENV_CHOKE
                ) {
                    v.triggerChoke(legatoChokeSamples)
                }
            }
        }

        var anyGroupSolo = false
        if (liveState == null) {
            for (g in groups) {
                if (g.solo) {
                    anyGroupSolo = true
                    break
                }
            }
        }

        for (k in startIdx until endIdx) {
            val reg = regions[idxTable[k]]

            // Filter by trigger mode (ATTACK, FIRST, LEGATO only on noteOn)
            when (reg.triggerMode) {
                TriggerMode.ATTACK -> Unit
                TriggerMode.FIRST -> if (wasAnyKeyDown) continue
                TriggerMode.LEGATO -> if (!wasAnyKeyDown) continue
                TriggerMode.RELEASE, TriggerMode.RELEASE_KEY -> continue
            }

            if (vel127 < reg.loVel || vel127 > reg.hiVel) continue

            val grp = if (reg.groupIndex in groups.indices) groups[reg.groupIndex] else SamplerGroup.DEFAULT
            val gIdx = grp.index
            val liveAudible = if (liveState != null && gIdx in 0 until liveState.groupCount) {
                liveState.isGroupAudible(gIdx)
            } else {
                !grp.muted && (!anyGroupSolo || grp.solo)
            }
            if (!liveAudible) continue

            val effRoleOrdinal = if (liveState != null && gIdx in 0 until liveState.groupCount) {
                liveState.roleOrdinals[gIdx]
            } else {
                grp.role.ordinal
            }
            // Live RELEASE groups fire only on noteOff / pedal up
            if (effRoleOrdinal == SamplerGroupRole.RELEASE.ordinal) continue

            // True Legato / Simulated Legato group gating
            if (effRoleOrdinal == SamplerGroupRole.LEGATO_INTERVAL.ordinal) {
                if (legatoMode != SamplerLegatoMode.TRUE_LEGATO || !isLegatoTransition) continue
                val gInterval = if (liveState != null && gIdx in 0 until liveState.groupCount) {
                    liveState.intervalSemitones[gIdx]
                } else {
                    grp.intervalSemitones
                }
                if (hasExactTrueLegato) {
                    if (gInterval != legatoInterval) continue
                } else if (hasFallbackTrueLegato) {
                    if (gInterval != 0) continue
                } else {
                    continue
                }
            } else if (isLegatoTransition && legatoMode == SamplerLegatoMode.TRUE_LEGATO &&
                (hasExactTrueLegato || hasFallbackTrueLegato) &&
                effRoleOrdinal == SamplerGroupRole.SUSTAIN.ordinal
            ) {
                // True Legato transition sample replaces plain sustain attack for clean monophonic slur
                continue
            }

            val dsState = inst.decentRuntimeState
            if (dsState != null && grp.index in 0 until DecentRuntimeControlState.MAX_GROUPS && !dsState.groupEnabled[grp.index]) {
                continue
            }

            // Keyswitch gating (region-level or group-level)
            val reqKs = if (reg.swLast >= 0) reg.swLast else grp.keyswitchKey
            if (reqKs >= 0 && currentKs >= 0 && currentKs != reqKs) continue

            // SFZ v2 Legato interval gating (`sw_previous`)
            if (reg.swPrevious >= 0 && prevPitch != reg.swPrevious) continue

            // CC conditional gating (region-level or group-level)
            if (reg.loccNumber in 0..127) {
                val ccVal127 = (ccTarget[reg.loccNumber] * 127f).roundToInt()
                if (ccVal127 < reg.loccLo || ccVal127 > reg.loccHi) continue
            }
            if (grp.ccGateNumber in 0..127) {
                val ccVal127 = (ccTarget[grp.ccGateNumber] * 127f).roundToInt()
                if (ccVal127 < grp.ccGateLo || ccVal127 > grp.ccGateHi) continue
            }

            // Round-Robin (seq_length / seq_position, 1-based)
            val seqLen = if (reg.seqLength > 1) reg.seqLength else grp.roundRobinLength
            if (seqLen > 1 && reg.seqPosition in 1..seqLen) {
                val rrBucket = if (grp.index in 0 until 128) (128 + grp.index) else pitch
                val chosenPos = when (grp.roundRobinMode) {
                    RoundRobinMode.RANDOM, RoundRobinMode.TRUE_RANDOM -> prng.nextInt(seqLen) + 1
                    else -> ((rrBaseStep % seqLen) + 1)
                }
                if (chosenPos != reg.seqPosition) continue
                rrCounters[rrBucket] = rrCounters[rrBucket] + 1
            }

            // Probabilistic Round-Robin (lorand / hirand)
            if (reg.loRand > 0f || reg.hiRand < 1f) {
                if (noteRand < reg.loRand || noteRand >= reg.hiRand) continue
            }

            // Velocity & Key Equal-Power Crossfades (skip if effectively silent)
            val velXf = reg.velCrossfade.evaluate(vel127.toFloat())
            val keyXf = reg.keyCrossfade.evaluate(pitch.toFloat())
            val staticXf = velXf * keyXf
            if (staticXf <= 0.0005f) continue

            // Choke / exclusiveClass handling (region or group off_by)
            val effOffBy = if (reg.offByGroup > 0) reg.offByGroup else grp.offByGroup
            if (effOffBy > 0) {
                chokeGroupVoices(effOffBy, reg.offMode, reg.offTimeSec)
            }

            // Per-group polyphony cap enforcement (e.g., mono lead or hi-hat cap)
            val polyCap = if (reg.polyphonyLimit > 0) reg.polyphonyLimit else grp.polyphonyLimit
            if (polyCap > 0) {
                enforceGroupPolyphony(reg.groupIndex, polyCap)
            }

            // Per-note polyphony cap enforcement (SFZ v2 `note_polyphony`, e.g., piano re-pedaling)
            val notePolyCap = if (reg.notePolyphonyLimit > 0) reg.notePolyphonyLimit else grp.notePolyphonyLimit
            if (notePolyCap > 0) {
                enforceNotePolyphony(pitch, reg.groupIndex, notePolyCap)
            }

            val voice = allocateVoiceForSteal(pitch, reg)
            startVoice(
                v = voice,
                reg = reg,
                grp = grp,
                noteId = noteId,
                pitch = pitch,
                velShaped = velShaped,
                vel127 = vel127,
                staticXfadeGain = staticXf,
                rtDecayLinear = 1f,
                isReleaseVoice = false
            )
        }
        lastPlayedPitch = pitch
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        if (pitch in 0..127 && keyIsDown[pitch]) {
            keyIsDown[pitch] = false
            heldKeyCount = (heldKeyCount - 1).coerceAtLeast(0)
        }

        val inst = instrumentRef.get()
        var releasedAny = false

        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            val matches = if (noteId != 0L) v.noteId == noteId else v.pitch == pitch
            if (v.active && !v.isReleaseTriggerVoice && matches &&
                v.envStage != UniversalSamplerVoice.ENV_RELEASE &&
                v.envStage != UniversalSamplerVoice.ENV_CHOKE
            ) {
                val r = v.region
                if (r != null && r.loopMode == SampleLoopMode.ONE_SHOT) continue
                if (sustainPedalDown) {
                    v.sustainedByPedal = true
                } else {
                    v.triggerRelease()
                    releasedAny = true
                }
            }
        }

        // Fire RELEASE / RELEASE_KEY triggers if present (e.g., piano damper noise, guitar release)
        if (inst != null && (inst.hasReleaseTriggers || inst.liveGroupState?.hasAnyReleaseGroups == true) && pitch in 0..127) {
            if (sustainPedalDown) {
                triggerReleaseRegions(inst, noteId, pitch, isPhysicalKeyUp = true)
            } else if (releasedAny) {
                triggerReleaseRegions(inst, noteId, pitch, isPhysicalKeyUp = false)
            }
        }
    }

    private fun triggerReleaseRegions(
        inst: SamplerInstrument,
        noteId: Long,
        pitch: Int,
        isPhysicalKeyUp: Boolean
    ) {
        val startIdx = inst.noteRegionOffsets[pitch]
        val endIdx = inst.noteRegionOffsets[pitch + 1]
        if (startIdx >= endIdx) return

        val velShaped = keyLastVel01[pitch]
        val vel127 = keyLastVel127[pitch]
        val heldSec = keyHeldSec[pitch]
        val regions = inst.regions
        val groups = inst.groups
        val idxTable = inst.noteRegionIndices
        val currentKs = activeKeyswitchKey
        val liveState = inst.liveGroupState

        for (k in startIdx until endIdx) {
            val reg = regions[idxTable[k]]
            val grp = if (reg.groupIndex in groups.indices) groups[reg.groupIndex] else SamplerGroup.DEFAULT
            val gIdx = grp.index
            val liveIsReleaseRole = liveState != null && gIdx in 0 until liveState.groupCount &&
                liveState.roleOrdinals[gIdx] == SamplerGroupRole.RELEASE.ordinal
            val matchTrigger = when (reg.triggerMode) {
                TriggerMode.RELEASE -> !isPhysicalKeyUp
                TriggerMode.RELEASE_KEY -> true
                else -> liveIsReleaseRole && !isPhysicalKeyUp
            }
            if (!matchTrigger) continue
            if (vel127 < reg.loVel || vel127 > reg.hiVel) continue
            if (liveState != null && gIdx in 0 until liveState.groupCount && !liveState.isGroupAudible(gIdx)) continue

            val dsState = inst.decentRuntimeState
            if (dsState != null && grp.index in 0 until DecentRuntimeControlState.MAX_GROUPS && !dsState.groupEnabled[grp.index]) {
                continue
            }
            val reqKs = if (reg.swLast >= 0) reg.swLast else grp.keyswitchKey
            if (reqKs >= 0 && currentKs >= 0 && currentKs != reqKs) continue

            // SFZ rt_decay: attenuate release sample by `rtDecayDbPerSec * heldSeconds` via LUT!
            val rtDecayLin = if (reg.rtDecayDbPerSec > 0f && heldSec > 0f) {
                SamplerDspLuts.dbToLinearFast(-(reg.rtDecayDbPerSec * heldSec))
            } else {
                1f
            }
            if (rtDecayLin < 0.002f) continue

            val voice = allocateVoiceForSteal(pitch, reg)
            startVoice(
                v = voice,
                reg = reg,
                grp = grp,
                noteId = noteId,
                pitch = pitch,
                velShaped = velShaped,
                vel127 = vel127,
                staticXfadeGain = 1f,
                rtDecayLinear = rtDecayLin,
                isReleaseVoice = true
            )
        }
    }

    override fun allNotesOff() {
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            if (v.active) {
                v.triggerChoke(chokeSamples)
            }
        }
        for (k in 0 until 128) {
            keyIsDown[k] = false
            keyHeldSec[k] = 0f
        }
        heldKeyCount = 0
    }

    private fun chokeGroupVoices(targetGroupId: Int, offMode: OffMode, offTimeSec: Float) {
        val customChokeFrames = (offTimeSec * sampleRate).roundToInt().coerceAtLeast(chokeSamples)
        for (vi in 0 until actualPoolSize) {
            val v = voices[vi]
            val vr = v.region
            if (v.active && vr != null && vr.groupId == targetGroupId &&
                v.envStage != UniversalSamplerVoice.ENV_CHOKE
            ) {
                if (offMode == OffMode.NORMAL) {
                    v.triggerRelease()
                } else {
                    v.triggerChoke(customChokeFrames)
                }
            }
        }
    }

    private fun enforceGroupPolyphony(groupIndex: Int, limit: Int) {
        var count = 0
        var oldestIdx = -1
        var oldestAge = Long.MAX_VALUE
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            val vr = v.region
            if (v.active && vr != null && vr.groupIndex == groupIndex &&
                v.envStage != UniversalSamplerVoice.ENV_CHOKE
            ) {
                count++
                if (v.ageCounter < oldestAge) {
                    oldestAge = v.ageCounter
                    oldestIdx = i
                }
            }
        }
        if (count >= limit && oldestIdx >= 0) {
            voices[oldestIdx].triggerChoke(chokeSamples)
        }
    }

    private fun enforceNotePolyphony(pitch: Int, groupIndex: Int, limit: Int) {
        var count = 0
        var oldestIdx = -1
        var oldestAge = Long.MAX_VALUE
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            val vr = v.region
            if (v.active && v.pitch == pitch && vr != null && vr.groupIndex == groupIndex &&
                v.envStage != UniversalSamplerVoice.ENV_CHOKE
            ) {
                count++
                if (v.ageCounter < oldestAge) {
                    oldestAge = v.ageCounter
                    oldestIdx = i
                }
            }
        }
        if (count >= limit && oldestIdx >= 0) {
            voices[oldestIdx].triggerChoke(chokeSamples)
        }
    }

    /**
     * 4-Tier Intelligent Priority Voice Stealing (zero allocations):
     * 1. Free inactive slot.
     * 2. Quietest voice already in CHOKE or RELEASE.
     * 3. Oldest duplicate voice playing the exact same pitch+region (prevents rapid piano note buildup).
     * 4. Quietest + oldest active voice.
     */
    private fun allocateVoiceForSteal(pitch: Int, targetRegion: SamplerRegion): UniversalSamplerVoice {
        // Tier 1: Free slot
        for (i in 0 until actualPoolSize) {
            if (!voices[i].active) return voices[i]
        }

        // Tier 2: Quietest voice in CHOKE or RELEASE
        var bestIdx = -1
        var bestScore = Float.MAX_VALUE
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            if (v.envStage == UniversalSamplerVoice.ENV_RELEASE || v.envStage == UniversalSamplerVoice.ENV_CHOKE) {
                val score = v.envLevel
                if (score < bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }
        }
        if (bestIdx >= 0) return voices[bestIdx]

        // Tier 3: Oldest duplicate voice on same pitch + same region
        var dupIdx = -1
        var dupAge = Long.MAX_VALUE
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            if (v.pitch == pitch && v.region === targetRegion && v.ageCounter < dupAge) {
                dupAge = v.ageCounter
                dupIdx = i
            }
        }
        if (dupIdx >= 0) return voices[dupIdx]

        // Tier 4: Quietest/oldest overall active voice
        var oldestIdx = 0
        var oldestScore = Float.MAX_VALUE
        val currentSeq = voiceAgeSeq.coerceAtLeast(1L)
        for (i in 0 until actualPoolSize) {
            val v = voices[i]
            val ageNorm = (currentSeq - v.ageCounter).toFloat() / actualPoolSize.toFloat()
            val score = v.envLevel / (1f + ageNorm * 0.35f)
            if (score < oldestScore) {
                oldestScore = score
                oldestIdx = i
            }
        }
        return voices[oldestIdx]
    }

    private fun startVoice(
        v: UniversalSamplerVoice,
        reg: SamplerRegion,
        grp: SamplerGroup,
        noteId: Long,
        pitch: Int,
        velShaped: Float,
        vel127: Int,
        staticXfadeGain: Float,
        rtDecayLinear: Float,
        isReleaseVoice: Boolean
    ) {
        // Capture last stereo output for click-free 3 ms micro-fade when stealing an active voice
        val wasActive = v.active && v.envLevel > 0.0005f
        if (wasActive) {
            v.stealFadeSamples = chokeSamples
            v.stealFadeTotal = chokeSamples
            v.stealFadePrevL = v.lastOutL
            v.stealFadePrevR = v.lastOutR
        } else {
            v.stealFadeSamples = 0
            v.stealFadePrevL = 0f
            v.stealFadePrevR = 0f
        }

        v.active = true
        v.noteId = noteId
        v.ageCounter = ++voiceAgeSeq
        v.pitch = pitch
        v.velocity01 = velShaped
        v.velocity127 = vel127
        v.sustainedByPedal = false
        v.isReleaseTriggerVoice = isReleaseVoice
        v.region = reg
        v.group = grp
        v.mpeBendTarget = 0f
        v.mpeBendSmooth = 0f

        // Sample bounds, random start offset, direction & loop crossfade setup
        val bufLen = reg.buffer.frameCount.coerceAtLeast(1)
        val randOff = if (reg.offsetRandom > 0) prng.nextInt(reg.offsetRandom) else 0
        val sOff = (reg.startOffset + randOff).coerceIn(0, (bufLen - 1).coerceAtLeast(0))
        val eOff = reg.endOffset.coerceIn((sOff + 1).coerceAtMost(bufLen), bufLen)
        val lStart = reg.loopStart.coerceIn(sOff, (eOff - 1).coerceAtLeast(sOff))
        val lEnd = reg.loopEnd.coerceIn(lStart, eOff)
        val maxXfade = minOf(lStart - sOff, (lEnd - lStart) / 2).coerceAtLeast(0)

        v.startBound = sOff
        v.endBound = eOff
        v.loopStartBound = lStart
        v.loopEndBound = lEnd
        v.loopXfadeLen = reg.loopCrossfadeSamples.coerceIn(0, maxXfade)
        v.isReverse = reg.direction == SampleDirection.REVERSE
        v.position = if (v.isReverse) (eOff - 1).toDouble() else sOff.toDouble()
        v.hasReleasedLoop = false

        // Bind DFD streaming slot if this region's buffer is disk-backed (zero allocations!)
        val dfd = reg.buffer.dfdSource
        if (dfd != null) {
            val initFrame = if (v.isReverse) {
                (eOff - DfdSampleSource.PAGE_FRAMES).coerceAtLeast(sOff)
            } else if (sOff >= dfd.preloadFrames) {
                sOff
            } else {
                dfd.preloadFrames
            }
            v.dfdSlot?.bind(dfd, initialFetchFrame = initFrame)
        } else {
            v.dfdSlot?.release()
        }

        val dsState = instrumentRef.get()?.decentRuntimeState

        // Pitch rate (with group transpose/tune + pitch_random + Decent Sampler live tuning)
        val pitchRandCents = if (reg.pitchRandomCents > 0f) prng.nextSigned() * reg.pitchRandomCents else 0f
        val dsTuneCents = if (dsState != null) {
            val gTune = if (grp.index in 0 until DecentRuntimeControlState.MAX_GROUPS) dsState.groupTuningSemitones[grp.index] else 0f
            (dsState.instrumentTuningSemitones + gTune) * 100f
        } else 0f
        val extraCents = grp.transpose * 100f + grp.tuneCents + pitchRandCents + dsTuneCents
        v.baseRate = reg.computeBasePlaybackRate(pitch, sampleRate, extraCents)

        // Amp DAHDSR Envelope (combining region spec + macro ADSR controls + key scaling + Decent live overrides)
        val envSpec = reg.ampEnv
        val keyDelta60 = (pitch - 60).toFloat()
        val keyHoldMult = if (envSpec.keyToHoldCents != 0f) SamplerDspLuts.centsToRatioFast(keyDelta60 * envSpec.keyToHoldCents) else 1f
        val keyDecayMult = if (envSpec.keyToDecayCents != 0f) SamplerDspLuts.centsToRatioFast(keyDelta60 * envSpec.keyToDecayCents) else 1f

        val baseAtk = if (dsState != null && dsState.envAttackSecOverride >= 0f) dsState.envAttackSecOverride else envSpec.attackSec
        val baseDec = if (dsState != null && dsState.envDecaySecOverride >= 0f) dsState.envDecaySecOverride else envSpec.decaySec
        val baseSus = if (dsState != null && dsState.envSustainOverride >= 0f) dsState.envSustainOverride else envSpec.sustainLevel
        val baseRel = if (dsState != null && dsState.envReleaseSecOverride >= 0f) dsState.envReleaseSecOverride else envSpec.releaseSec

        val effDelay = envSpec.delaySec.coerceIn(0f, 10f)
        val effAttack = (
            baseAtk +
                envSpec.velToAttackSec * velShaped +
                if (macroAttack > 0.01f) SamplerDspMath.normalizedToTimeSec(macroAttack, 4.0f) else 0f
            ).coerceIn(0.0005f, 15f)
        val effHold = (envSpec.holdSec * keyHoldMult).coerceIn(0f, 15f)
        val decayMacroMult = 0.15f + macroDecay * 1.7f
        val effDecay = ((baseDec + envSpec.velToDecaySec * velShaped) * keyDecayMult * decayMacroMult)
            .coerceIn(0.004f, 30f)
        val effSustain = (baseSus * macroSustain).coerceIn(0f, 1f)
        val relAdd = SamplerDspMath.normalizedToTimeSec(macroRelease, 5.0f)
        val effRelease = if (dsState != null && dsState.envReleaseSecOverride >= 0f) {
            baseRel.coerceIn(0.004f, 20f)
        } else {
            (baseRel * 0.5f + relAdd).coerceIn(0.004f, 20f)
        }

        v.ampDelayInc = if (effDelay > 0.0005f) 1.0f / (effDelay * sampleRate).coerceAtLeast(1f) else 1f
        v.ampAttackInc = 1.0f / (effAttack * sampleRate).coerceAtLeast(1f)
        v.ampHoldInc = if (effHold > 0.0005f) 1.0f / (effHold * sampleRate).coerceAtLeast(1f) else 1f
        v.ampDecayInc = 1.0f / (effDecay * sampleRate).coerceAtLeast(1f)
        v.ampSustainLevel = effSustain
        v.ampReleaseInc = 1.0f / (effRelease * sampleRate).coerceAtLeast(1f)

        v.envPhase = 0f
        v.envLevel = 0f
        v.envStartLevel = 0f
        v.envStage = if (effDelay > 0.0005f) UniversalSamplerVoice.ENV_DELAY else UniversalSamplerVoice.ENV_ATTACK

        // Mod DAHDSR Envelope (for Filter Cutoff & Pitch modulation)
        if (reg.hasModEnv) {
            val mSpec = reg.modEnv
            v.modEnvActive = true
            v.modDelayInc = if (mSpec.delaySec > 0.0005f) 1.0f / (mSpec.delaySec * sampleRate).coerceAtLeast(1f) else 1f
            v.modAttackInc = 1.0f / (mSpec.attackSec.coerceIn(0.001f, 15f) * sampleRate).coerceAtLeast(1f)
            v.modHoldInc = if (mSpec.holdSec > 0.0005f) 1.0f / (mSpec.holdSec * sampleRate).coerceAtLeast(1f) else 1f
            v.modDecayInc = 1.0f / (mSpec.decaySec.coerceIn(0.004f, 30f) * sampleRate).coerceAtLeast(1f)
            v.modSustainLevel = mSpec.sustainLevel.coerceIn(0f, 1f)
            v.modReleaseInc = 1.0f / (mSpec.releaseSec.coerceIn(0.004f, 20f) * sampleRate).coerceAtLeast(1f)
            v.modEnvPhase = 0f
            v.modEnvLevel = 0f
            v.modEnvStartLevel = 0f
            v.modEnvStage = if (mSpec.delaySec > 0.0005f) UniversalSamplerVoice.ENV_DELAY else UniversalSamplerVoice.ENV_ATTACK
        } else {
            v.modEnvActive = false
            v.modEnvStage = UniversalSamplerVoice.ENV_IDLE
            v.modEnvLevel = 0f
        }

        // Dual LFO init (including fade-in timers)
        v.modLfoPhase = 0f
        v.modLfoDelayRemSec = reg.modLfo.delaySec.coerceAtLeast(0f)
        v.modLfoFadeElapsedSec = 0f
        v.vibLfoPhase = 0f
        v.vibLfoDelayRemSec = reg.vibLfo.delaySec.coerceAtLeast(0f)
        v.vibLfoFadeElapsedSec = 0f

        // Amp gain (velocity tracking + attenuation + group gain + keytrack + random + rt_decay + Decent live controls)
        val velTrack = (if (dsState != null && dsState.ampVelTrackOverride >= 0f) dsState.ampVelTrackOverride else reg.ampVelTrack).coerceIn(0f, 1f)
        val velCurveGain = (velShaped * velShaped * 0.72f + velShaped * 0.28f)
        val effVelGain = (1f - velTrack) + velTrack * velCurveGain
        val keyAmpLin = if (reg.ampKeyTrackDb != 0f) {
            SamplerDspLuts.dbToLinearFast((pitch - reg.rootKey) * reg.ampKeyTrackDb)
        } else {
            1f
        }
        val randAmpLin = if (reg.ampRandomDb > 0f) {
            SamplerDspLuts.dbToLinearFast(prng.nextSigned() * reg.ampRandomDb)
        } else {
            1f
        }
        val dsVolMult = if (dsState != null) {
            val gVol = if (grp.index in 0 until DecentRuntimeControlState.MAX_GROUPS) dsState.groupVolumeScale[grp.index] else 1f
            (gVol * dsState.instrumentVolumeScale).coerceIn(0f, 8f)
        } else 1f
        val dsPanAdd = if (dsState != null) {
            val gPan = if (grp.index in 0 until DecentRuntimeControlState.MAX_GROUPS) dsState.groupPanOffset[grp.index] else 0f
            dsState.instrumentPanOffset + gPan
        } else 0f
        val liveState = instrumentRef.get()?.liveGroupState
        val hasLiveGrp = liveState != null && grp.index in 0 until liveState.groupCount
        val grpVolForStart = if (hasLiveGrp) 1.0f else grp.volumeLinear
        val grpPanForStart = if (hasLiveGrp) liveState!!.pan[grp.index] else grp.pan
        // Compensate -3 dB center pan law (* sqrt(2)) so centered mono/stereo loudness matches unity reference
        v.baseAmpGain = reg.attenuationLinear * grpVolForStart * dsVolMult * effVelGain * keyAmpLin * randAmpLin * rtDecayLinear * 0.92f
        v.staticXfadeGain = staticXfadeGain
        v.basePan = (reg.pan + grpPanForStart + dsPanAdd).coerceIn(-1f, 1f)

        // Initialize dynamic CC crossfade smoothly at exact starting value (zero attack pop!)
        var initCcXf = 1f
        if (reg.hasDynamicCcXfade) {
            initCcXf *= reg.ccCrossfade.evaluate(ccSmooth[reg.ccCrossfade.ccNumber] * 127f)
        }
        if (grp.ccCrossfade.isEnabled && grp.ccCrossfade.ccNumber in 0..127) {
            initCcXf *= grp.ccCrossfade.evaluate(ccSmooth[grp.ccCrossfade.ccNumber] * 127f)
        }
        v.ccXfadeSmooth = initCcXf

        v.resetFilters()
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val safeFrames = frames.coerceAtMost(left.size).coerceAtMost(right.size)
        if (safeFrames <= 0) return

        // Zero output block
        for (i in 0 until safeFrames) {
            left[i] = 0f
            right[i] = 0f
        }

        // Honour preset-switch voice clear on the RT thread
        if (pendingVoiceClear.getAndSet(false)) {
            clearAllVoicesImmediate()
            voiceCounterRef?.set(0)
            return
        }

        val blockSec = safeFrames * invSampleRate

        // Advance held-key timers for SFZ rt_decay release triggers (zero alloc)
        if (heldKeyCount > 0) {
            for (k in 0 until 128) {
                if (keyIsDown[k]) {
                    keyHeldSec[k] += blockSec
                }
            }
        }

        // Smooth MIDI CCs once per block (zipper-free CC1/CC7/CC10/CC11/CC74)
        for (c in 0 until 128) {
            val target = ccTarget[c]
            val cur = ccSmooth[c]
            if (abs(target - cur) > 1e-4f) {
                ccSmooth[c] = cur + (target - cur) * 0.22f
            } else {
                ccSmooth[c] = target
            }
        }

        // Global real-time pitch multiplier (transpose + fine + pitch bend + project tuning)
        val dynSemitones = macroTranspose + pitchBendSt + (macroFineTune + tuningOffsetCents) / 100.0f
        val globalPitchScale = if (abs(dynSemitones) > 0.0001f) {
            SamplerDspLuts.centsToRatioFast(dynSemitones * 100f).toDouble()
        } else {
            1.0
        }

        val dsState = instrumentRef.get()?.decentRuntimeState
        val baseMacroFcHz = SamplerDspMath.normalizedToCutoffHz(macroCutoff)
        val macroFcHz = if (dsState != null && dsState.filterCutoffHzOverride > 0f) {
            minOf(baseMacroFcHz, dsState.filterCutoffHzOverride.coerceIn(40f, 20000f))
        } else {
            baseMacroFcHz
        }
        val macroQAdd = if (dsState != null && dsState.filterResonanceQOverride > 0f) {
            (dsState.filterResonanceQOverride - 0.707f).coerceAtLeast(0f) + macroResonance * 7.5f
        } else {
            macroResonance * 7.5f
        }
        val velFilterAmt = macroVelToFilter
        val filterOverride = when {
            macroFilterMode > 0 -> macroFilterMode - 1
            dsState != null && dsState.filterTypeOverride >= 0 -> dsState.filterTypeOverride
            else -> -1
        }
        val width = macroStereoWidth
        val outGain = macroGain * 0.55f
        val nyquistLimit = sampleRate * 0.45f
        val blockMpeCoeff = (1.0f - FastDspMath.fastExp(-safeFrames.toFloat() / (0.003f * sampleRate))).coerceIn(0.05f, 1f)

        // Use pre-allocated scratch buffers if block fits (standard DAW buffers: 256..2048), else direct
        val useScratch = safeFrames <= MAX_SCRATCH_FRAMES
        val accL = if (useScratch) scratchL else left
        val accR = if (useScratch) scratchR else right
        if (useScratch) {
            for (i in 0 until safeFrames) {
                accL[i] = 0f
                accR[i] = 0f
            }
        }

        val liveState = instrumentRef.get()?.liveGroupState
        var activeCount = 0
        for (vi in 0 until actualPoolSize) {
            val v = voices[vi]
            if (!v.active) continue
            val gIdx = v.region?.groupIndex ?: -1
            var voiceMasterGain = outGain
            if (liveState != null && gIdx in 0 until liveState.groupCount) {
                val liveVol = if (liveState.isGroupAudible(gIdx)) liveState.volumeLinear[gIdx] else 0f
                voiceMasterGain = outGain * liveVol
                val regPan = v.region?.pan ?: 0f
                val dsPan = if (dsState != null) {
                    val gp = if (gIdx in 0 until DecentRuntimeControlState.MAX_GROUPS) dsState.groupPanOffset[gIdx] else 0f
                    dsState.instrumentPanOffset + gp
                } else 0f
                v.basePan = (regPan + liveState.pan[gIdx] + dsPan).coerceIn(-1f, 1f)
            }
            v.renderInto(
                outL = accL,
                outR = accR,
                frames = safeFrames,
                sampleRate = sampleRate,
                nyquistLimit = nyquistLimit,
                globalPitchScale = globalPitchScale,
                macroCutoffHz = macroFcHz,
                macroQAdd = macroQAdd,
                macroVelToFilter = velFilterAmt,
                macroFilterOverride = filterOverride,
                macroStereoWidth = width,
                masterOutGain = voiceMasterGain,
                ccSmooth = ccSmooth,
                blockMpeCoeff = blockMpeCoeff,
                blockSec = blockSec
            )
            if (v.active) activeCount++
        }

        // Optional zero-allocation Decent Sampler inline Reverb / WaveShaper FX (0% CPU for SF2/SF3/SFZ/MS)
        if (dsState != null && (dsState.reverbWetLevel > 0.002f || dsState.saturationDrive > 0.005f)) {
            decentInlineFx.processBlock(accL, accR, safeFrames, dsState)
        }

        // Copy accumulated stereo bus into output with transparent soft-knee headroom safety
        if (useScratch) {
            for (i in 0 until safeFrames) {
                left[i] = FastDspMath.softKneeLimit085(accL[i])
                right[i] = FastDspMath.softKneeLimit085(accR[i])
            }
        } else {
            for (i in 0 until safeFrames) {
                left[i] = FastDspMath.softKneeLimit085(left[i])
                right[i] = FastDspMath.softKneeLimit085(right[i])
            }
        }

        activeVoiceCountCached = activeCount
        voiceCounterRef?.set(activeCount)
    }
}
