package com.example.plugins.sampler

import com.example.plugins.sampler.kontakt.GroupAnalysisSummary
import com.example.plugins.sampler.kontakt.KontaktFormatLoader
import com.example.plugins.sampler.kontakt.SamplerLiveGroupState
import java.io.File
import kotlin.math.pow

/**
 * ============================================================================
 * UNIVERSAL FORMAT-AGNOSTIC SAMPLER INSTRUMENT MODEL
 * ============================================================================
 *
 * Every current format (`.sf2`, `.sfz`) and future format (SFZ v2, `.sf3`,
 * Decent Sampler `.dspreset`, `.nki`) maps cleanly into this single immutable,
 * cache-friendly, RT-safe internal model.
 *
 * Design guarantees:
 * - Immutable after load time -> safe for lock-free `AtomicReference` swaps.
 * - Pre-indexed CSR (Compressed Sparse Row) note lookup table (`noteRegionOffsets`,
 *   `noteRegionIndices`) gives O(1) region dispatch per MIDI note with ZERO heap
 *   allocations in `noteOn` / `noteOff` / `renderStereo`.
 * - Fixed primitive fields & pre-computed arrays avoid boxing and GC pressure.
 */

enum class SampleLoopMode {
    NO_LOOP,
    ONE_SHOT,
    LOOP_CONTINUOUS,
    LOOP_SUSTAIN
}

enum class SampleDirection {
    FORWARD,
    REVERSE
}

enum class TriggerMode {
    /** Standard note-on trigger. */
    ATTACK,
    /** Fires on note-off (or sustain pedal up), attenuated by `rtDecayDbPerSec * heldSec`. */
    RELEASE,
    /** Fires specifically on physical key release even if sustain pedal is held. */
    RELEASE_KEY,
    /** Fires only when no other keys are currently held (monophonic/legato first note). */
    FIRST,
    /** Fires only when another key is already held (legato transition). */
    LEGATO
}

enum class OffMode {
    /** Fast 3 ms de-clicked choke (e.g., closed hi-hat choking open hi-hat). */
    FAST,
    /** Triggers the voice's normal release stage when choked. */
    NORMAL
}

enum class XfadeCurve {
    EQUAL_POWER,
    LINEAR
}

enum class RoundRobinMode {
    NONE,
    SEQUENTIAL,
    RANDOM,
    TRUE_RANDOM
}

enum class SamplerFilterType(val label: String, val index: Int) {
    LP_2P("LP12", 0),
    LP_4P("LP24", 1),
    HP_2P("HP12", 2),
    BP_2P("BP12", 3),
    NOTCH("NOTCH", 4),
    BYPASS("OFF", 5);

    companion object {
        fun fromIndex(idx: Int): SamplerFilterType = entries.getOrElse(idx) { LP_2P }
    }
}

enum class ModSource {
    CC1_MOD_WHEEL,
    CC7_VOLUME,
    CC11_EXPRESSION,
    CC74_BRIGHTNESS,
    CUSTOM_CC,
    VELOCITY,
    KEY_TRACK,
    AFTERTOUCH,
    MOD_ENV,
    MOD_LFO,
    VIB_LFO,
    PITCH_BEND
}

enum class SamplerGroupRole {
    SUSTAIN,
    RELEASE,
    LEGATO_INTERVAL,
    KEYSWITCH_ARTICULATION,
    MIC_LAYER
}

enum class ModDestination {
    PITCH_CENTS,
    FILTER_CUTOFF_CENTS,
    FILTER_RESONANCE,
    AMP_GAIN_DB,
    /** Linear 0..100% amplitude modulation (SFZ v2 `amplitude_onccN`). */
    AMP_LINEAR_SCALE,
    PAN,
    VIB_LFO_DEPTH,
    MOD_LFO_DEPTH
}

/**
 * Full 6-stage DAHDSR envelope specification (Delay, Attack, Hold, Decay, Sustain, Release).
 * Covers SoundFont 2 VolEnv/ModEnv, SFZ v1/v2 `ampeg_*`/`fileg_*`/`pitcheg_*`,
 * Decent Sampler, and Kontakt envelopes uniformly.
 */
class EnvelopeSpec(
    val delaySec: Float = 0f,
    val attackSec: Float = 0.002f,
    val holdSec: Float = 0f,
    val decaySec: Float = 0.25f,
    val sustainLevel: Float = 1.0f,
    val releaseSec: Float = 0.30f,
    val velToAttackSec: Float = 0f,
    val velToDecaySec: Float = 0f,
    /** Semitone scaling around key 60 (SF2 `keynumToVolEnvHold` / `keynumToModEnvHold`, cents per key). */
    val keyToHoldCents: Float = 0f,
    /** Semitone scaling around key 60 (SF2 `keynumToVolEnvDecay` / `keynumToModEnvDecay`, cents per key). */
    val keyToDecayCents: Float = 0f
) {
    companion object {
        val DEFAULT_AMP = EnvelopeSpec()
        val DEFAULT_MOD = EnvelopeSpec(
            delaySec = 0f,
            attackSec = 0.001f,
            holdSec = 0f,
            decaySec = 0.35f,
            sustainLevel = 0f,
            releaseSec = 0.25f
        )
    }
}

/**
 * Unified LFO specification (supports SF2 ModLFO / VibLFO and SFZ v1/v2 LFOs).
 */
class LfoSpec(
    val freqHz: Float = 0f,
    val delaySec: Float = 0f,
    val fadeSec: Float = 0f,
    val toPitchCents: Float = 0f,
    val toFilterCents: Float = 0f,
    val toVolumeDb: Float = 0f,
    val cc1ToPitchCents: Float = 0f,
    val cc1ToFilterCents: Float = 0f,
    /** MIDI CC number driving dynamic pitch LFO depth (defaults to CC1 Mod Wheel; supports SFZ `pitchlfo_depthccN`). */
    val depthCcNumber: Int = 1
) {
    val isActive: Boolean
        get() = freqHz > 0.001f && (
            toPitchCents != 0f || toFilterCents != 0f || toVolumeDb != 0f ||
                cc1ToPitchCents != 0f || cc1ToFilterCents != 0f
            )

    companion object {
        val INACTIVE = LfoSpec()
    }
}

/**
 * Zero-allocation modulation routing entry evaluated at block rate per active voice.
 */
class ModRoute(
    val source: ModSource,
    val destination: ModDestination,
    val amount: Float,
    val ccNumber: Int = -1,
    val bipolar: Boolean = false
)

/**
 * Trapezoidal fade-in / fade-out crossfade window (Velocity, Key, or Real-Time MIDI CC).
 * Bounds < 0 indicate that edge is disabled.
 */
class CrossfadeRange(
    val inLo: Int = -1,
    val inHi: Int = -1,
    val outLo: Int = -1,
    val outHi: Int = -1,
    val curve: XfadeCurve = XfadeCurve.EQUAL_POWER,
    val ccNumber: Int = -1
) {
    val isEnabled: Boolean
        get() = (inLo >= 0 && inHi > inLo) || (outLo >= 0 && outHi > outLo)

    fun evaluate(value: Float): Float {
        if (!isEnabled) return 1.0f
        return SamplerDspLuts.evaluateCrossfadeWindow(
            value = value,
            inLo = inLo,
            inHi = inHi,
            outLo = outLo,
            outHi = outHi,
            equalPower = curve == XfadeCurve.EQUAL_POWER
        )
    }

    companion object {
        val NONE = CrossfadeRange()
    }
}

/**
 * Logical group / articulation layer (SFZ `<group>`, SF2 instrument split,
 * Decent Sampler `<group>`, or Kontakt Group).
 */
class SamplerGroup(
    val index: Int,
    val name: String = "Group $index",
    val role: SamplerGroupRole = SamplerGroupRole.SUSTAIN,
    val groupId: Int = 0,
    val offByGroup: Int = 0,
    val offMode: OffMode = OffMode.FAST,
    val offTimeSec: Float = 0.004f,
    val polyphonyLimit: Int = 0, // 0 = unlimited
    val notePolyphonyLimit: Int = 0, // 0 = unlimited per MIDI note
    val keyswitchLo: Int = -1,
    val keyswitchHi: Int = -1,
    val keyswitchKey: Int = -1,
    val roundRobinLength: Int = 0,
    val roundRobinMode: RoundRobinMode = RoundRobinMode.SEQUENTIAL,
    val volumeLinear: Float = 1.0f,
    val pan: Float = 0.0f,
    val transpose: Int = 0,
    val tuneCents: Float = 0.0f,
    val ccGateNumber: Int = -1,
    val ccGateLo: Int = 0,
    val ccGateHi: Int = 127,
    val ccCrossfade: CrossfadeRange = CrossfadeRange.NONE,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val intervalSemitones: Int = 0
) {
    companion object {
        val DEFAULT = SamplerGroup(index = 0, name = "Default")
    }
}

/**
 * Format-agnostic, immutable playback region ready for RT-safe zero-allocation rendering.
 */
class SamplerRegion(
    // --- Group & Mapping ---
    val groupIndex: Int = 0,
    val loKey: Int = 0,
    val hiKey: Int = 127,
    val rootKey: Int = 60,
    val loVel: Int = 0,
    val hiVel: Int = 127,

    // --- Triggering, Round-Robin, Keyswitches, Legato & CC Gating ---
    val triggerMode: TriggerMode = TriggerMode.ATTACK,
    val rtDecayDbPerSec: Float = 0f,
    val seqLength: Int = 0,
    val seqPosition: Int = 0, // 1-based (0 = disabled)
    val loRand: Float = 0f,
    val hiRand: Float = 1f,
    val swLoKey: Int = -1,
    val swHiKey: Int = -1,
    val swLast: Int = -1,
    /** SFZ v2 `sw_previous`: fires only when the immediately preceding played note equals this MIDI note (-1 = disabled). */
    val swPrevious: Int = -1,
    val loccNumber: Int = -1,
    val loccLo: Int = 0,
    val loccHi: Int = 127,

    // --- Crossfades (Velocity, Key, and Dynamic CC) ---
    val velCrossfade: CrossfadeRange = CrossfadeRange.NONE,
    val keyCrossfade: CrossfadeRange = CrossfadeRange.NONE,
    val ccCrossfade: CrossfadeRange = CrossfadeRange.NONE,

    // --- Pitch & Tuning ---
    val coarseTune: Int = 0,
    val fineTuneCents: Float = 0f,
    val scaleTuning: Float = 100f,
    val pitchRandomCents: Float = 0f,

    // --- Sample Buffer, Bounds, Loop & Direction ---
    val buffer: SampleBuffer,
    val startOffset: Int = 0,
    val endOffset: Int = buffer.frameCount,
    val offsetRandom: Int = 0,
    val loopStart: Int = 0,
    val loopEnd: Int = buffer.frameCount,
    val loopMode: SampleLoopMode = SampleLoopMode.NO_LOOP,
    val loopCrossfadeSamples: Int = 0,
    val direction: SampleDirection = SampleDirection.FORWARD,

    // --- Amplitude & Pan ---
    val attenuationLinear: Float = 1.0f,
    val pan: Float = 0.0f,
    val ampVelTrack: Float = 1.0f, // 0f..1f (1.0 = full velocity sensitivity)
    val ampKeyTrackDb: Float = 0f, // dB per semitone relative to rootKey
    val ampRandomDb: Float = 0f,

    // --- DAHDSR Envelopes ---
    val ampEnv: EnvelopeSpec = EnvelopeSpec.DEFAULT_AMP,
    val modEnv: EnvelopeSpec = EnvelopeSpec.DEFAULT_MOD,
    val modEnvToFilterCents: Float = 0f,
    val modEnvToPitchCents: Float = 0f,

    // --- Multi-Mode Filter ---
    val filterType: SamplerFilterType = SamplerFilterType.LP_2P,
    val filterCutoffHz: Float = 20000f,
    val filterResonanceQ: Float = 0.707f,
    val filterKeyTrackCents: Float = 0f,
    val filterVelTrackCents: Float = 0f,

    // --- LFOs ---
    val modLfo: LfoSpec = LfoSpec.INACTIVE,
    val vibLfo: LfoSpec = LfoSpec.INACTIVE,

    // --- Choke / Polyphony ---
    val groupId: Int = 0,
    val offByGroup: Int = 0,
    val offMode: OffMode = OffMode.FAST,
    val offTimeSec: Float = 0.004f,
    val polyphonyLimit: Int = 0,
    val notePolyphonyLimit: Int = 0,

    // --- Modulation Matrix ---
    val modRoutes: Array<ModRoute> = EMPTY_MOD_ROUTES
) {
    /** Pre-computed flag indicating whether any dynamic per-block modulation is active for this region. */
    val hasModEnv: Boolean = (modEnvToFilterCents != 0f || modEnvToPitchCents != 0f)
    val hasDynamicCcXfade: Boolean = ccCrossfade.isEnabled && ccCrossfade.ccNumber in 0..127

    fun matchesKeyAndVel(pitch: Int, velocity127: Int): Boolean =
        pitch in loKey..hiKey && velocity127 in loVel..hiVel

    /**
     * Computes base playback increment per output frame for [pitch] before dynamic pitch bend / LFO / MPE.
     */
    fun computeBasePlaybackRate(
        pitch: Int,
        outputSampleRate: Float,
        extraCents: Float = 0f
    ): Double {
        val keyDeltaSt = (pitch - rootKey) * (scaleTuning / 100.0)
        val totalSemitones = keyDeltaSt + coarseTune + (fineTuneCents + extraCents) / 100.0
        val ratio = 2.0.pow(totalSemitones / 12.0)
        return ratio * (buffer.sampleRate.toDouble() / outputSampleRate.toDouble())
    }

    companion object {
        val EMPTY_MOD_ROUTES: Array<ModRoute> = emptyArray()
    }
}

/**
 * Immutable, pre-indexed Universal Sampler Instrument ready for RT-safe zero-allocation playback.
 */
class SamplerInstrument private constructor(
    val libraryPath: String,
    val bank: Int,
    val preset: Int,
    val presetName: String,
    val formatTag: String,
    val groups: Array<SamplerGroup>,
    val regions: Array<SamplerRegion>,
    /** CSR index offsets of length 129: regions matching MIDI note `p` are in `noteRegionIndices[noteRegionOffsets[p] until noteRegionOffsets[p+1]]`. */
    val noteRegionOffsets: IntArray,
    val noteRegionIndices: IntArray,
    val coveredKeys: BooleanArray,
    val keyswitchKeys: BooleanArray,
    val keyswitchLabels: Map<Int, String>,
    val defaultKeyswitchKey: Int,
    val hasCcCrossfade: Boolean,
    val hasReleaseTriggers: Boolean,
    val hasRoundRobin: Boolean,
    val hasDfdStreams: Boolean,
    val initialCcValues: Map<Int, Float>,
    val ccLabels: Map<Int, String>,
    val totalSampleBytes: Long,
    val metadata: SamplerInstrumentMetadata = SamplerInstrumentMetadata.EMPTY,
    val engineExtension: SamplerEngineExtension? = null,
    val decentRuntimeState: DecentRuntimeControlState? = null,
    val liveGroupState: SamplerLiveGroupState? = null,
    val groupAnalysis: GroupAnalysisSummary? = null
) {
    val zoneCount: Int get() = regions.size
    val groupCount: Int get() = groups.size

    fun withLiveGroupState(
        state: SamplerLiveGroupState,
        analysis: GroupAnalysisSummary? = groupAnalysis
    ): SamplerInstrument = SamplerInstrument(
        libraryPath = libraryPath,
        bank = bank,
        preset = preset,
        presetName = presetName,
        formatTag = formatTag,
        groups = groups,
        regions = regions,
        noteRegionOffsets = noteRegionOffsets,
        noteRegionIndices = noteRegionIndices,
        coveredKeys = coveredKeys,
        keyswitchKeys = keyswitchKeys,
        keyswitchLabels = keyswitchLabels,
        defaultKeyswitchKey = defaultKeyswitchKey,
        hasCcCrossfade = hasCcCrossfade,
        hasReleaseTriggers = hasReleaseTriggers,
        hasRoundRobin = hasRoundRobin,
        hasDfdStreams = hasDfdStreams,
        initialCcValues = initialCcValues,
        ccLabels = ccLabels,
        totalSampleBytes = totalSampleBytes,
        metadata = metadata,
        engineExtension = engineExtension,
        decentRuntimeState = decentRuntimeState,
        liveGroupState = state,
        groupAnalysis = analysis
    )

    companion object {
        /**
         * Compiles flat [regions] and [groups] into a CSR-indexed, RT-ready [SamplerInstrument].
         * Executed ONLY on background loader threads (never inside audio callback).
         */
        fun build(
            libraryPath: String,
            bank: Int,
            preset: Int,
            presetName: String,
            formatTag: String,
            groups: Array<SamplerGroup>,
            regions: Array<SamplerRegion>,
            keyswitchLabels: Map<Int, String> = emptyMap(),
            defaultKeyswitchKey: Int = -1,
            initialCcValues: Map<Int, Float> = emptyMap(),
            ccLabels: Map<Int, String> = emptyMap(),
            metadata: SamplerInstrumentMetadata = SamplerInstrumentMetadata.EMPTY,
            engineExtension: SamplerEngineExtension? = null,
            decentRuntimeState: DecentRuntimeControlState? = null,
            liveGroupState: SamplerLiveGroupState? = null,
            groupAnalysis: GroupAnalysisSummary? = null
        ): SamplerInstrument {
            val safeGroups = if (groups.isEmpty()) arrayOf(SamplerGroup.DEFAULT) else groups

            // 1. Count regions per MIDI note (0..127)
            val counts = IntArray(128)
            val covered = BooleanArray(128)
            val ksKeys = BooleanArray(128)
            var hasCcXf = false
            var hasRel = false
            var hasRr = false
            var hasDfd = false
            var firstKsKey = -1

            // Track unique sample buffers for accurate RAM reporting
            val seenBuffers = java.util.IdentityHashMap<SampleBuffer, Boolean>(regions.size)
            var totalBytes = 0L

            for (r in regions) {
                val lo = r.loKey.coerceIn(0, 127)
                val hi = r.hiKey.coerceIn(lo, 127)
                for (k in lo..hi) {
                    counts[k]++
                    if (r.triggerMode != TriggerMode.RELEASE && r.triggerMode != TriggerMode.RELEASE_KEY) {
                        covered[k] = true
                    }
                }
                if (r.swLoKey in 0..127 && r.swHiKey in r.swLoKey..127) {
                    for (ks in r.swLoKey..r.swHiKey) {
                        ksKeys[ks] = true
                        if (firstKsKey < 0) firstKsKey = ks
                    }
                }
                if (r.swLast in 0..127) {
                    ksKeys[r.swLast] = true
                    if (firstKsKey < 0) firstKsKey = r.swLast
                }
                if (r.hasDynamicCcXfade) hasCcXf = true
                if (r.triggerMode == TriggerMode.RELEASE || r.triggerMode == TriggerMode.RELEASE_KEY) hasRel = true
                if (r.seqLength > 1 || r.loRand > 0f || r.hiRand < 1f) hasRr = true
                if (r.buffer.isDfdStreaming) hasDfd = true
                if (seenBuffers.put(r.buffer, java.lang.Boolean.TRUE) == null) {
                    totalBytes += r.buffer.byteSize
                }
            }

            // Also mark group-level keyswitches & CC crossfades
            for (g in safeGroups) {
                if (g.keyswitchLo in 0..127 && g.keyswitchHi in g.keyswitchLo..127) {
                    for (ks in g.keyswitchLo..g.keyswitchHi) {
                        ksKeys[ks] = true
                        if (firstKsKey < 0) firstKsKey = ks
                    }
                }
                if (g.keyswitchKey in 0..127) {
                    ksKeys[g.keyswitchKey] = true
                    if (firstKsKey < 0) firstKsKey = g.keyswitchKey
                }
                if (g.ccCrossfade.isEnabled && g.ccCrossfade.ccNumber in 0..127) hasCcXf = true
                if (g.roundRobinLength > 1) hasRr = true
            }

            // 2. Build CSR prefix sums
            val offsets = IntArray(129)
            var running = 0
            for (k in 0 until 128) {
                offsets[k] = running
                running += counts[k]
            }
            offsets[128] = running

            val indices = IntArray(running)
            val cursor = offsets.copyOf(128)
            for (ri in regions.indices) {
                val r = regions[ri]
                val lo = r.loKey.coerceIn(0, 127)
                val hi = r.hiKey.coerceIn(lo, 127)
                for (k in lo..hi) {
                    indices[cursor[k]++] = ri
                }
            }

            val resolvedDefaultKs = when {
                defaultKeyswitchKey in 0..127 -> defaultKeyswitchKey
                firstKsKey in 0..127 -> firstKsKey
                else -> -1
            }

            return SamplerInstrument(
                libraryPath = libraryPath,
                bank = bank,
                preset = preset,
                presetName = presetName,
                formatTag = formatTag,
                groups = safeGroups,
                regions = regions,
                noteRegionOffsets = offsets,
                noteRegionIndices = indices,
                coveredKeys = covered,
                keyswitchKeys = ksKeys,
                keyswitchLabels = keyswitchLabels,
                defaultKeyswitchKey = resolvedDefaultKs,
                hasCcCrossfade = hasCcXf,
                hasReleaseTriggers = hasRel,
                hasRoundRobin = hasRr,
                hasDfdStreams = hasDfd,
                initialCcValues = initialCcValues,
                ccLabels = ccLabels,
                totalSampleBytes = totalBytes,
                metadata = metadata,
                engineExtension = engineExtension,
                decentRuntimeState = decentRuntimeState,
                liveGroupState = liveGroupState,
                groupAnalysis = groupAnalysis
            )
        }
    }
}

/**
 * ============================================================================
 * PLUGGABLE FORMAT LOADER CONTRACT & REGISTRY
 * ============================================================================
 */
interface SamplerFormatLoader {
    val formatTag: String
    val supportedExtensions: Set<String>
    fun canHandle(file: File): Boolean
    fun listPresets(file: File): List<SamplerPresetRef>
    fun loadInstrument(
        file: File,
        bank: Int = 0,
        preset: Int = 0,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument?
}

object SamplerFormatRegistry {
    private val loaders = ArrayList<SamplerFormatLoader>(8)

    init {
        register(SoundFont2FormatLoader)
        register(SfzFormatLoader)
        register(MultisampleFormatLoader)
        register(DecentSamplerFormatLoader)
        register(KontaktFormatLoader)
    }

    @Synchronized
    fun register(loader: SamplerFormatLoader) {
        loaders.removeAll { it.formatTag == loader.formatTag }
        loaders.add(loader)
    }

    @Synchronized
    fun findLoader(file: File): SamplerFormatLoader? {
        for (l in loaders) {
            if (l.canHandle(file)) return l
        }
        return null
    }

    @Synchronized
    fun allSupportedExtensions(): List<String> =
        loaders.flatMap { it.supportedExtensions }.distinct()
}

object SoundFont2FormatLoader : SamplerFormatLoader {
    override val formatTag: String = "SF2/SF3"
    override val supportedExtensions: Set<String> = setOf("sf2", "sf3")

    override fun canHandle(file: File): Boolean =
        file.isFile && (
            file.extension.equals("sf2", ignoreCase = true) ||
                file.extension.equals("sf3", ignoreCase = true)
            )

    override fun listPresets(file: File): List<SamplerPresetRef> =
        SoundFont2Parser.parseMetadata(file)?.presetRefs.orEmpty()

    override fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? = SoundFont2Parser.loadInstrument(file, bank, preset, onProgress)
}

object SfzFormatLoader : SamplerFormatLoader {
    override val formatTag: String = "SFZ"
    override val supportedExtensions: Set<String> = setOf("sfz")

    override fun canHandle(file: File): Boolean {
        if (file.isFile && file.extension.equals("sfz", ignoreCase = true)) return true
        if (file.isDirectory) return findSfzFiles(file).isNotEmpty()
        return false
    }

    override fun listPresets(file: File): List<SamplerPresetRef> {
        if (file.isFile && file.extension.equals("sfz", ignoreCase = true)) {
            return listOf(SamplerPresetRef(0, 0, file.nameWithoutExtension, file.absolutePath))
        }
        if (file.isDirectory) {
            return findSfzFiles(file).mapIndexed { idx, sfz ->
                SamplerPresetRef(
                    bank = 0,
                    preset = idx.coerceAtMost(127),
                    name = sfz.nameWithoutExtension,
                    sfzFilePath = sfz.absolutePath
                )
            }
        }
        return emptyList()
    }

    override fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? {
        if (file.isFile && file.extension.equals("sfz", ignoreCase = true)) {
            return SfzParser.loadInstrument(file, bank = 0, preset = 0, onProgress = onProgress)
        }
        if (file.isDirectory) {
            val sfzFiles = findSfzFiles(file)
            if (sfzFiles.isEmpty()) return null
            val safeIdx = preset.coerceIn(0, sfzFiles.lastIndex)
            val chosen = sfzFiles[safeIdx]
            return SfzParser.loadInstrument(
                sfzFile = chosen,
                bank = 0,
                preset = safeIdx,
                libraryPathOverride = file.absolutePath,
                onProgress = onProgress
            )
        }
        return null
    }

    private fun findSfzFiles(dir: File): List<File> =
        dir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.extension.equals("sfz", ignoreCase = true) && !it.name.startsWith("._") }
            .sortedBy { it.name.lowercase() }
            .toList()
}
