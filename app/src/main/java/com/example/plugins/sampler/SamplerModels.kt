package com.example.plugins.sampler

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.pow

enum class SamplerLibraryFormat(val badge: String) {
    SF2("SF2"),
    SFZ("SFZ"),
    SF3("SF3"),
    MULTISAMPLE("MS"),
    DECENT_SAMPLER("DS"),
    NKI("NKI")
}

data class SamplerLibraryEntry(
    val id: String,
    val name: String,
    val format: SamplerLibraryFormat,
    val filePath: String,
    val sizeBytes: Long,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    val sizeLabel: String
        get() = when {
            sizeBytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f МБ", sizeBytes / (1024.0 * 1024.0))
            sizeBytes >= 1024L -> "${(sizeBytes / 1024L).coerceAtLeast(1L)} КБ"
            else -> "$sizeBytes Б"
        }
}

data class SamplerPresetRef(
    val bank: Int,
    val preset: Int,
    val name: String,
    val sfzFilePath: String? = null
) {
    val idKey: String get() = "$bank:$preset"
    val displayCode: String get() = String.format(java.util.Locale.US, "%03d:%03d", bank, preset)

    companion object {
        fun parseBankPreset(presetId: String?): Pair<Int, Int> {
            if (presetId.isNullOrBlank()) return 0 to 0
            val parts = presetId.split(':')
            val b = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 16383) ?: 0
            val p = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 127) ?: 0
            return b to p
        }
    }
}

/**
 * Compact 16-bit PCM sample buffer (mono or true stereo) with optional Direct-From-Disk (DFD) backing.
 * Stored in [SamplerSampleCache] to keep RAM usage strictly bounded.
 */
class SampleBuffer(
    val dataL: ShortArray,
    val dataR: ShortArray?,
    val sampleRate: Int,
    val embeddedLoopStart: Int = -1,
    val embeddedLoopEnd: Int = -1,
    val dfdSource: DfdSampleSource? = null
) {
    /** Total playable frames (full disk file length when DFD-backed, else RAM array size). */
    val frameCount: Int get() = dfdSource?.totalFrames ?: dataL.size
    /** Number of initial frames permanently resident in RAM for zero-latency attack. */
    val preloadFrameCount: Int get() = dataL.size
    val isDfdStreaming: Boolean get() = dfdSource != null
    val isStereo: Boolean get() = dataR != null
    val byteSize: Long get() = (dataL.size.toLong() + (dataR?.size?.toLong() ?: 0L)) * 2L
}

/**
 * Backward-compatible zone descriptor bridging legacy callers & unit tests into
 * the unified [SamplerRegion] / [SamplerInstrument] architecture.
 */
class SamplerZone(
    val loKey: Int,
    val hiKey: Int,
    val loVel: Int,
    val hiVel: Int,
    val rootKey: Int,
    val coarseTune: Int,
    val fineTuneCents: Float,
    val scaleTuning: Float,
    val startOffset: Int,
    val endOffset: Int,
    val loopStart: Int,
    val loopEnd: Int,
    val loopMode: SampleLoopMode,
    val attenuationLinear: Float,
    val pan: Float,
    val attackSec: Float,
    val decaySec: Float,
    val sustainLevel: Float,
    val releaseSec: Float,
    val filterCutoffHz: Float,
    val filterResonanceQ: Float,
    val groupId: Int,
    val offByGroup: Int,
    val buffer: SampleBuffer
) {
    fun matches(pitch: Int, velocity127: Int): Boolean =
        pitch in loKey..hiKey && velocity127 in loVel..hiVel

    fun computePlaybackRate(
        pitch: Int,
        outputSampleRate: Float,
        macroTransposeSt: Float,
        macroFineCents: Float,
        pitchBendSt: Float,
        tuningOffsetCents: Float
    ): Double {
        val keyDeltaSt = (pitch - rootKey) * (scaleTuning / 100.0)
        val totalSemitones = keyDeltaSt + coarseTune + macroTransposeSt + pitchBendSt +
            (fineTuneCents + macroFineCents + tuningOffsetCents) / 100.0
        val ratio = 2.0.pow(totalSemitones / 12.0)
        return ratio * (buffer.sampleRate.toDouble() / outputSampleRate.toDouble())
    }

    fun toUnifiedRegion(): SamplerRegion = SamplerRegion(
        groupIndex = 0,
        loKey = loKey,
        hiKey = hiKey,
        rootKey = rootKey,
        loVel = loVel,
        hiVel = hiVel,
        coarseTune = coarseTune,
        fineTuneCents = fineTuneCents,
        scaleTuning = scaleTuning,
        buffer = buffer,
        startOffset = startOffset,
        endOffset = endOffset,
        loopStart = loopStart,
        loopEnd = loopEnd,
        loopMode = loopMode,
        attenuationLinear = attenuationLinear,
        pan = pan,
        ampEnv = EnvelopeSpec(
            delaySec = 0f,
            attackSec = attackSec,
            holdSec = 0f,
            decaySec = decaySec,
            sustainLevel = sustainLevel,
            releaseSec = releaseSec
        ),
        filterType = SamplerFilterType.LP_2P,
        filterCutoffHz = filterCutoffHz,
        filterResonanceQ = filterResonanceQ,
        groupId = groupId,
        offByGroup = offByGroup
    )
}

/**
 * Backward-compatible preset container that wraps or converts into [SamplerInstrument].
 */
class LoadedSamplerPreset(
    val libraryPath: String,
    val bank: Int,
    val preset: Int,
    val presetName: String,
    val zones: Array<SamplerZone>,
    val coveredKeys: BooleanArray,
    val instrument: SamplerInstrument? = null
) {
    val zoneCount: Int get() = instrument?.zoneCount ?: zones.size

    fun toUnifiedInstrument(): SamplerInstrument {
        instrument?.let { return it }
        val regions = Array(zones.size) { i -> zones[i].toUnifiedRegion() }
        return SamplerInstrument.build(
            libraryPath = libraryPath,
            bank = bank,
            preset = preset,
            presetName = presetName,
            formatTag = "LEGACY",
            groups = arrayOf(SamplerGroup.DEFAULT),
            regions = regions
        )
    }

    companion object {
        fun buildCoveredKeys(zones: Array<SamplerZone>): BooleanArray {
            val map = BooleanArray(128)
            for (z in zones) {
                val lo = z.loKey.coerceIn(0, 127)
                val hi = z.hiKey.coerceIn(0, 127)
                for (k in lo..hi) map[k] = true
            }
            return map
        }

        fun fromInstrument(inst: SamplerInstrument): LoadedSamplerPreset {
            val legacyZones = Array(inst.regions.size) { i ->
                val r = inst.regions[i]
                SamplerZone(
                    loKey = r.loKey,
                    hiKey = r.hiKey,
                    loVel = r.loVel,
                    hiVel = r.hiVel,
                    rootKey = r.rootKey,
                    coarseTune = r.coarseTune,
                    fineTuneCents = r.fineTuneCents,
                    scaleTuning = r.scaleTuning,
                    startOffset = r.startOffset,
                    endOffset = r.endOffset,
                    loopStart = r.loopStart,
                    loopEnd = r.loopEnd,
                    loopMode = r.loopMode,
                    attenuationLinear = r.attenuationLinear,
                    pan = r.pan,
                    attackSec = r.ampEnv.attackSec,
                    decaySec = r.ampEnv.decaySec,
                    sustainLevel = r.ampEnv.sustainLevel,
                    releaseSec = r.ampEnv.releaseSec,
                    filterCutoffHz = r.filterCutoffHz,
                    filterResonanceQ = r.filterResonanceQ,
                    groupId = r.groupId,
                    offByGroup = r.offByGroup,
                    buffer = r.buffer
                )
            }
            return LoadedSamplerPreset(
                libraryPath = inst.libraryPath,
                bank = inst.bank,
                preset = inst.preset,
                presetName = inst.presetName,
                zones = legacyZones,
                coveredKeys = inst.coveredKeys,
                instrument = inst
            )
        }
    }
}

/**
 * Thread-safe bounded LRU cache for decoded 16-bit PCM sample slices, sized safely for Android heap.
 */
object SamplerSampleCache {
    private val maxBytes: Long = (Runtime.getRuntime().maxMemory() / 10L)
        .coerceIn(10L * 1024L * 1024L, 24L * 1024L * 1024L)

    private val lock = Any()
    private val map = LinkedHashMap<String, SampleBuffer>(64, 0.75f, true)
    private var currentBytes: Long = 0L

    fun get(key: String): SampleBuffer? = synchronized(lock) { map[key] }

    fun put(key: String, buffer: SampleBuffer) {
        val size = buffer.byteSize
        if (size <= 0L || size > maxBytes) return
        synchronized(lock) {
            val existing = map.remove(key)
            if (existing != null) currentBytes -= existing.byteSize
            while (currentBytes + size > maxBytes && map.isNotEmpty()) {
                val oldestKey = map.entries.iterator().next().key
                val removed = map.remove(oldestKey)
                if (removed != null) currentBytes -= removed.byteSize
            }
            map[key] = buffer
            currentBytes += size
        }
    }

    fun getOrLoad(key: String, loader: () -> SampleBuffer?): SampleBuffer? {
        get(key)?.let { return it }
        val loaded = loader() ?: return null
        put(key, loaded)
        return loaded
    }

    fun clear() = synchronized(lock) {
        map.clear()
        currentBytes = 0L
    }

    fun clearForPathPrefix(pathPrefix: String) = synchronized(lock) {
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key.startsWith(pathPrefix)) {
                currentBytes -= e.value.byteSize
                it.remove()
            }
        }
    }

    fun currentByteUsage(): Long = synchronized(lock) { currentBytes }
}

/**
 * Lock-free telemetry bridge between RT [AuraSamplerInstance] and Compose UI.
 */
object SamplerTelemetry {
    data class LoadedMeta(
        val libraryPath: String,
        val bank: Int,
        val preset: Int,
        val presetName: String,
        val zoneCount: Int,
        val coveredKeys: BooleanArray,
        val isLoading: Boolean = false,
        val errorMessage: String? = null,
        val formatTag: String = "",
        val groupCount: Int = 0,
        val keyswitchKeys: BooleanArray = BooleanArray(128),
        val keyswitchLabels: Map<Int, String> = emptyMap(),
        val defaultKeyswitchKey: Int = -1,
        val hasCcCrossfade: Boolean = false,
        val hasReleaseTriggers: Boolean = false,
        val hasRoundRobin: Boolean = false,
        val hasDfdStreams: Boolean = false,
        val ccLabels: Map<Int, String> = emptyMap(),
        val loadProgress: Float = 1f,
        val loadStage: String = "",
        val hasOverlappingGroups: Boolean = false,
        val overlapSummary: String = ""
    )

    private val voiceCounters = ConcurrentHashMap<String, AtomicInteger>()
    private val keyswitchCounters = ConcurrentHashMap<String, AtomicInteger>()
    private val loadedMetaMap = ConcurrentHashMap<String, LoadedMeta>()

    private fun key(path: String?, bank: Int, preset: Int): String = "${path.orEmpty()}|$bank:$preset"

    fun reportLoading(path: String, bank: Int, preset: Int, stage: String = "Загрузка…") {
        val k = key(path, bank, preset)
        val prev = loadedMetaMap[k]
        loadedMetaMap[k] = LoadedMeta(
            libraryPath = path,
            bank = bank,
            preset = preset,
            presetName = prev?.presetName ?: "Загрузка…",
            zoneCount = prev?.zoneCount ?: 0,
            coveredKeys = prev?.coveredKeys ?: BooleanArray(128),
            isLoading = true,
            errorMessage = null,
            loadProgress = 0.05f,
            loadStage = stage
        )
    }

    fun reportProgress(path: String, bank: Int, preset: Int, progress: Float, stage: String) {
        val k = key(path, bank, preset)
        val prev = loadedMetaMap[k]
        loadedMetaMap[k] = LoadedMeta(
            libraryPath = path,
            bank = bank,
            preset = preset,
            presetName = prev?.presetName ?: "Загрузка…",
            zoneCount = prev?.zoneCount ?: 0,
            coveredKeys = prev?.coveredKeys ?: BooleanArray(128),
            isLoading = true,
            errorMessage = null,
            formatTag = prev?.formatTag.orEmpty(),
            loadProgress = progress.coerceIn(0f, 0.99f),
            loadStage = stage
        )
    }

    fun reportLoaded(loaded: LoadedSamplerPreset) {
        val inst = loaded.instrument
        if (inst != null) {
            reportLoadedInstrument(inst)
            return
        }
        val k = key(loaded.libraryPath, loaded.bank, loaded.preset)
        loadedMetaMap[k] = LoadedMeta(
            libraryPath = loaded.libraryPath,
            bank = loaded.bank,
            preset = loaded.preset,
            presetName = loaded.presetName,
            zoneCount = loaded.zoneCount,
            coveredKeys = loaded.coveredKeys,
            isLoading = false,
            errorMessage = null,
            loadProgress = 1f,
            loadStage = "",
            hasOverlappingGroups = inst.groupAnalysis?.hasOverlappingGroups ?: false,
            overlapSummary = inst.groupAnalysis?.warningMessage.orEmpty()
        )
    }

    fun reportLoadedInstrument(inst: SamplerInstrument) {
        val k = key(inst.libraryPath, inst.bank, inst.preset)
        loadedMetaMap[k] = LoadedMeta(
            libraryPath = inst.libraryPath,
            bank = inst.bank,
            preset = inst.preset,
            presetName = inst.presetName,
            zoneCount = inst.zoneCount,
            coveredKeys = inst.coveredKeys,
            isLoading = false,
            errorMessage = null,
            formatTag = inst.formatTag,
            groupCount = inst.groupCount,
            keyswitchKeys = inst.keyswitchKeys,
            keyswitchLabels = inst.keyswitchLabels,
            defaultKeyswitchKey = inst.defaultKeyswitchKey,
            hasCcCrossfade = inst.hasCcCrossfade,
            hasReleaseTriggers = inst.hasReleaseTriggers,
            hasRoundRobin = inst.hasRoundRobin,
            hasDfdStreams = inst.hasDfdStreams,
            ccLabels = inst.ccLabels,
            loadProgress = 1f,
            loadStage = ""
        )
        keyswitchCounters.computeIfAbsent(k) { AtomicInteger(inst.defaultKeyswitchKey) }.set(inst.defaultKeyswitchKey)
    }

    fun reportError(path: String, bank: Int, preset: Int, message: String) {
        val k = key(path, bank, preset)
        loadedMetaMap[k] = LoadedMeta(
            libraryPath = path,
            bank = bank,
            preset = preset,
            presetName = "Ошибка загрузки",
            zoneCount = 0,
            coveredKeys = BooleanArray(128),
            isLoading = false,
            errorMessage = message,
            loadProgress = 0f,
            loadStage = ""
        )
    }

    fun getOrCreateVoiceCounter(path: String?, bank: Int, preset: Int): AtomicInteger {
        val k = key(path, bank, preset)
        return voiceCounters.computeIfAbsent(k) { AtomicInteger(0) }
    }

    fun getOrCreateKeyswitchCounter(path: String?, bank: Int, preset: Int): AtomicInteger {
        val k = key(path, bank, preset)
        return keyswitchCounters.computeIfAbsent(k) { AtomicInteger(-1) }
    }

    fun reportVoices(path: String?, bank: Int, preset: Int, count: Int) {
        val k = key(path, bank, preset)
        voiceCounters.computeIfAbsent(k) { AtomicInteger(0) }.set(count)
    }

    fun getActiveVoices(path: String?, bank: Int, preset: Int): Int =
        voiceCounters[key(path, bank, preset)]?.get() ?: 0

    fun getActiveKeyswitch(path: String?, bank: Int, preset: Int): Int =
        keyswitchCounters[key(path, bank, preset)]?.get() ?: -1

    fun getMeta(path: String?, bank: Int, preset: Int): LoadedMeta? =
        loadedMetaMap[key(path, bank, preset)]
}
