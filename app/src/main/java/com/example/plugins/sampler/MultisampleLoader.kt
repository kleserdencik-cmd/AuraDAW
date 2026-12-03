package com.example.plugins.sampler

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Bitwig / Studio One `.multisample` reader + AuraDAW `sampler_engine.json` loader.
 *
 * Key Architecture & Memory Guarantees:
 * - Parses `multisample.xml` via Android's built-in [XmlPullParser] (zero extra dependencies).
 * - **Direct Zero-Unpack DFD Streaming:** For WAV entries stored with [ZipEntry.STORED],
 *   computes exact byte offset inside the `.multisample` container via Central Directory +
 *   Local File Header inspection and binds long samples directly to [DfdSampleSource] pointing
 *   at the `.multisample` file itself — ZERO extraction and ZERO heap bloat!
 * - For `DEFLATED` WAVs and `.flac`/`.ogg` entries, short samples stay in RAM while long samples
 *   extract/decode into the bounded hashed cache in [SamplerDfdDiskCache] for DFD streaming.
 * - Restores optional `sampler_engine.json` extension (AHDSR, SVF filter, Legato, Vibrato LFO,
 *   Velocity Curve, group roles & Mute/Solo/Volume mixer, master FX rack).
 */
object MultisampleLoader {

    const val XML_ENTRY_NAME = "multisample.xml"
    private const val MAX_SAMPLE_FRAMES = 48000 * 60

    data class StoredZipSlice(
        val entryName: String,
        val dataOffset: Long,
        val dataSize: Long
    )

    internal data class ParsedXmlGroup(
        val index: Int,
        val name: String
    )

    internal data class ParsedXmlSample(
        val filePath: String,
        val groupIndex: Int,
        val gainDb: Float = 0f,
        val pan: Float = 0f,
        val sampleStart: Int = -1,
        val sampleStop: Int = -1,
        val reverse: Boolean = false,
        val oneShot: Boolean = false,
        val isRoundRobin: Boolean = false,
        val loKey: Int = 0,
        val hiKey: Int = 127,
        val rootKey: Int = -1,
        val keyLowFade: Int = 0,
        val keyHighFade: Int = 0,
        val keyTrack: Float = 1.0f,
        val tuneSemitones: Float = 0f,
        val loVel: Int = 0,
        val hiVel: Int = 127,
        val velLowFade: Int = 0,
        val velHighFade: Int = 0,
        val loopMode: SampleLoopMode = SampleLoopMode.NO_LOOP,
        val loopStart: Int = -1,
        val loopStop: Int = -1,
        val loopFadeFraction: Float = 0f
    )

    internal data class ParsedMultisampleXml(
        val metadata: SamplerInstrumentMetadata,
        val groups: List<ParsedXmlGroup>,
        val samples: List<ParsedXmlSample>
    )

    /**
     * Quick header check verifying that [file] is a valid ZIP containing `multisample.xml`.
     */
    fun isMultisampleZip(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 22L) return false
        return try {
            ZipFile(file).use { zip ->
                zip.getEntry(XML_ENTRY_NAME) != null
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reads ONLY `multisample.xml` metadata (no audio decoded).
     */
    fun readMetadata(file: File): SamplerInstrumentMetadata? {
        if (!file.exists() || !file.isFile) return null
        return try {
            ZipFile(file).use { zip ->
                val xmlEntry = zip.getEntry(XML_ENTRY_NAME) ?: return null
                zip.getInputStream(xmlEntry).use { input ->
                    parseMultisampleXml(input)?.metadata
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Reads ONLY optional `sampler_engine.json` extension if present (fast metadata-only read).
     */
    fun readEngineExtension(file: File): SamplerEngineExtension? {
        if (!file.exists() || !file.isFile) return null
        return try {
            ZipFile(file).use { zip ->
                val extEntry = zip.getEntry(SamplerEngineExtension.ENGINE_JSON_ENTRY) ?: return null
                val jsonText = zip.getInputStream(extEntry).use { it.readBytes().toString(Charsets.UTF_8) }
                SamplerEngineExtension.fromJsonString(jsonText)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Loads a `.multisample` archive into a unified [SamplerInstrument] with zero-unpack DFD
     * streaming for `STORED` WAV entries and parallel loading with progress reporting.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun loadInstrument(
        file: File,
        bank: Int = 0,
        preset: Int = 0,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        if (!file.exists() || !file.isFile) return null
        onProgress?.invoke(0.05f, "Чтение multisample.xml…")

        val parsedXml: ParsedMultisampleXml
        val engineExt: SamplerEngineExtension?
        val entryNameMap = HashMap<String, String>() // lowercase harmonized -> exact ZIP entry name
        val entryCompressionMap = HashMap<String, Pair<Int, Long>>() // exact name -> (method, size)

        try {
            ZipFile(file).use { zip ->
                val xmlEntry = zip.getEntry(XML_ENTRY_NAME) ?: return null
                parsedXml = zip.getInputStream(xmlEntry).use { parseMultisampleXml(it) } ?: return null

                engineExt = zip.getEntry(SamplerEngineExtension.ENGINE_JSON_ENTRY)?.let { extEntry ->
                    val jsonStr = zip.getInputStream(extEntry).use { it.readBytes().toString(Charsets.UTF_8) }
                    SamplerEngineExtension.fromJsonString(jsonStr)
                }

                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val ze = entries.nextElement()
                    if (!ze.isDirectory) {
                        val norm = harmonizeZipPath(ze.name)
                        entryNameMap[norm.lowercase()] = ze.name
                        entryCompressionMap[ze.name] = ze.method to ze.size
                    }
                }
            }
        } catch (_: Throwable) {
            return null
        }

        if (parsedXml.samples.isEmpty()) return null
        onProgress?.invoke(0.10f, "Индексация ZIP-смещений…")

        // Compute exact byte offsets for all STORED entries in ONE fast Central Directory pass!
        val storedOffsets = computeStoredZipEntryOffsets(file)

        // Resolve unique ZIP entry names referenced by samples
        val resolvedEntryNames = arrayOfNulls<String>(parsedXml.samples.size)
        val uniqueEntries = LinkedHashSet<String>()
        for (i in parsedXml.samples.indices) {
            val rawPath = harmonizeZipPath(parsedXml.samples[i].filePath)
            val exactName = when {
                entryCompressionMap.containsKey(rawPath) -> rawPath
                entryNameMap.containsKey(rawPath.lowercase()) -> entryNameMap[rawPath.lowercase()]
                else -> {
                    val base = rawPath.substringAfterLast('/').lowercase()
                    entryNameMap.entries.firstOrNull { it.key == base || it.key.endsWith("/$base") }?.value
                }
            }
            if (exactName != null) {
                resolvedEntryNames[i] = exactName
                uniqueEntries.add(exactName)
            }
        }
        if (uniqueEntries.isEmpty()) return null

        val decodedBuffers = ConcurrentHashMap<String, SampleBuffer>(uniqueEntries.size)
        val totalUnique = uniqueEntries.size
        val doneCounter = AtomicInteger(0)
        val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)
        val fileMtime = file.lastModified()

        runBlocking {
            uniqueEntries.map { zipEntryName ->
                async(decodeDispatcher) {
                    val cacheKey = "${file.absolutePath}#ms:$fileMtime:$zipEntryName:p$preloadFrames"
                    val buf = SamplerSampleCache.getOrLoad(cacheKey) {
                        loadSingleZipSample(
                            multisampleFile = file,
                            zipEntryName = zipEntryName,
                            methodAndSize = entryCompressionMap[zipEntryName],
                            storedSlice = storedOffsets[zipEntryName],
                            preloadFrames = preloadFrames
                        )
                    }
                    if (buf != null) {
                        decodedBuffers[zipEntryName] = buf
                    }
                    val done = doneCounter.incrementAndGet()
                    val pct = 0.14f + 0.80f * (done.toFloat() / totalUnique.coerceAtLeast(1).toFloat())
                    onProgress?.invoke(pct, "Сэмплы: $done / $totalUnique")
                }
            }.awaitAll()
        }

        onProgress?.invoke(0.95f, "Сборка инструмента…")

        // Build Round-Robin sequence numbering per overlapping (group, loKey, hiKey, loVel, hiVel) bucket
        val rrBuckets = LinkedHashMap<String, MutableList<Int>>()
        for (i in parsedXml.samples.indices) {
            val s = parsedXml.samples[i]
            if (s.isRoundRobin) {
                val bKey = "${s.groupIndex}|${s.loKey}|${s.hiKey}|${s.loVel}|${s.hiVel}"
                rrBuckets.getOrPut(bKey) { ArrayList() }.add(i)
            }
        }
        val rrSeqLen = IntArray(parsedXml.samples.size)
        val rrSeqPos = IntArray(parsedXml.samples.size)
        for (indices in rrBuckets.values) {
            if (indices.size > 1) {
                for (pos in indices.indices) {
                    rrSeqLen[indices[pos]] = indices.size
                    rrSeqPos[indices[pos]] = pos + 1
                }
            }
        }

        // Assemble groups (merging XML groups with optional sampler_engine.json GroupExtensions)
        val maxGroupIdxFromSamples = parsedXml.samples.maxOfOrNull { it.groupIndex } ?: -1
        val maxGroupIdxFromXml = parsedXml.groups.maxOfOrNull { it.index } ?: -1
        val maxGroupIdxFromExt = engineExt?.groups?.maxOfOrNull { it.index } ?: -1
        val groupCount = (maxOf(maxGroupIdxFromSamples, maxGroupIdxFromXml, maxGroupIdxFromExt) + 1).coerceAtLeast(1)

        val xmlGroupsByIdx = parsedXml.groups.associateBy { it.index }
        val extGroupsByIdx = engineExt?.groups?.associateBy { it.index } ?: emptyMap()

        val groups = Array(groupCount) { idx ->
            val xg = xmlGroupsByIdx[idx]
            val eg = extGroupsByIdx[idx]
            val hasRrInGroup = parsedXml.samples.any { it.groupIndex == idx && it.isRoundRobin }
            SamplerGroup(
                index = idx,
                name = eg?.name?.takeIf { it.isNotBlank() } ?: xg?.name ?: "Group ${idx + 1}",
                role = eg?.role ?: SamplerGroupRole.SUSTAIN,
                groupId = eg?.groupId ?: 0,
                offByGroup = eg?.offByGroup ?: 0,
                offMode = eg?.offMode ?: OffMode.FAST,
                offTimeSec = eg?.offTimeSec ?: 0.004f,
                polyphonyLimit = eg?.polyphonyLimit ?: 0,
                notePolyphonyLimit = eg?.notePolyphonyLimit ?: 0,
                keyswitchLo = eg?.keyswitchLo ?: -1,
                keyswitchHi = eg?.keyswitchHi ?: -1,
                keyswitchKey = eg?.keyswitchKey ?: -1,
                roundRobinLength = eg?.roundRobinLength ?: 0,
                roundRobinMode = eg?.roundRobinMode ?: if (hasRrInGroup) RoundRobinMode.SEQUENTIAL else RoundRobinMode.SEQUENTIAL,
                volumeLinear = eg?.volumeLinear ?: 1.0f,
                pan = eg?.pan ?: 0.0f,
                muted = eg?.muted ?: false,
                solo = eg?.solo ?: false,
                intervalSemitones = eg?.intervalSemitones ?: 0
            )
        }

        val extRegionsByIdx = engineExt?.regions?.associateBy { it.index } ?: emptyMap()
        val globalVibLfo = engineExt?.let { ext ->
            if (ext.vibratoFreqHz > 0.05f && ext.vibratoDepthCents != 0f) {
                LfoSpec(
                    freqHz = ext.vibratoFreqHz,
                    delaySec = ext.vibratoDelaySec,
                    fadeSec = ext.vibratoFadeSec,
                    toPitchCents = 0f,
                    cc1ToPitchCents = ext.vibratoDepthCents,
                    depthCcNumber = ext.vibratoCc
                )
            } else {
                LfoSpec.INACTIVE
            }
        } ?: LfoSpec.INACTIVE

        val builtRegions = ArrayList<SamplerRegion>(parsedXml.samples.size)
        for (i in parsedXml.samples.indices) {
            val s = parsedXml.samples[i]
            val entryName = resolvedEntryNames[i] ?: continue
            val buf = decodedBuffers[entryName] ?: continue
            if (buf.frameCount <= 0) continue

            val extR = extRegionsByIdx[i]
            val startOff = if (s.sampleStart >= 0) s.sampleStart.coerceIn(0, buf.frameCount - 1) else 0
            val endOff = if (s.sampleStop > startOff) s.sampleStop.coerceAtMost(buf.frameCount) else buf.frameCount

            val effLoopMode = when {
                extR?.loopMode != null -> extR.loopMode
                s.oneShot || extR?.oneShot == true -> SampleLoopMode.ONE_SHOT
                else -> s.loopMode
            }
            val effLoopStart = if (s.loopStart >= 0) s.loopStart.coerceIn(startOff, (endOff - 1).coerceAtLeast(startOff)) else startOff
            val effLoopEnd = if (s.loopStop > effLoopStart) s.loopStop.coerceAtMost(endOff) else endOff
            val loopXfadeSamples = if (effLoopMode == SampleLoopMode.LOOP_CONTINUOUS || effLoopMode == SampleLoopMode.LOOP_SUSTAIN) {
                val loopLen = (effLoopEnd - effLoopStart).coerceAtLeast(0)
                (loopLen * s.loopFadeFraction.coerceIn(0f, 1f)).roundToInt().coerceAtMost(loopLen / 2)
            } else {
                0
            }

            val loKey = s.loKey.coerceIn(0, 127)
            val hiKey = s.hiKey.coerceIn(loKey, 127)
            val rootKey = if (s.rootKey in 0..127) s.rootKey else loKey
            val loVel = s.loVel.coerceIn(0, 127)
            val hiVel = s.hiVel.coerceIn(loVel, 127)

            val keyXfade = buildEdgeCrossfade(loKey, hiKey, s.keyLowFade, s.keyHighFade)
            val velXfade = buildEdgeCrossfade(loVel, hiVel, s.velLowFade, s.velHighFade)
            val ccXfade = extR?.ccCrossfade ?: CrossfadeRange.NONE

            val linearGain = 10.0.pow(s.gainDb / 20.0).toFloat().coerceIn(0.001f, 4f)
            val totalTuneCents = s.tuneSemitones * 100f
            val coarseTune = (totalTuneCents / 100f).toInt()
            val fineTuneCents = totalTuneCents - coarseTune * 100f

            val grpIdx = if (s.groupIndex >= 0) s.groupIndex.coerceIn(0, groupCount - 1) else 0
            val seqLen = extR?.seqLength?.takeIf { it > 1 } ?: rrSeqLen[i]
            val seqPos = extR?.seqPosition?.takeIf { it in 1..seqLen } ?: rrSeqPos[i]

            builtRegions.add(
                SamplerRegion(
                    groupIndex = grpIdx,
                    loKey = loKey,
                    hiKey = hiKey,
                    rootKey = rootKey,
                    loVel = loVel,
                    hiVel = hiVel,
                    triggerMode = extR?.triggerMode ?: TriggerMode.ATTACK,
                    rtDecayDbPerSec = extR?.rtDecayDbPerSec ?: 0f,
                    seqLength = seqLen,
                    seqPosition = seqPos,
                    swLoKey = extR?.swLoKey ?: -1,
                    swHiKey = extR?.swHiKey ?: -1,
                    swLast = extR?.swLast ?: -1,
                    swPrevious = extR?.swPrevious ?: -1,
                    loccNumber = extR?.loccNumber ?: -1,
                    loccLo = extR?.loccLo ?: 0,
                    loccHi = extR?.loccHi ?: 127,
                    velCrossfade = velXfade,
                    keyCrossfade = keyXfade,
                    ccCrossfade = ccXfade,
                    coarseTune = coarseTune,
                    fineTuneCents = fineTuneCents,
                    scaleTuning = (s.keyTrack * 100f).coerceIn(0f, 1200f),
                    buffer = buf,
                    startOffset = startOff,
                    endOffset = endOff,
                    loopStart = effLoopStart,
                    loopEnd = effLoopEnd,
                    loopMode = effLoopMode,
                    loopCrossfadeSamples = loopXfadeSamples,
                    direction = if (s.reverse) SampleDirection.REVERSE else SampleDirection.FORWARD,
                    attenuationLinear = linearGain,
                    pan = (extR?.pan ?: s.pan).coerceIn(-1f, 1f),
                    ampVelTrack = extR?.ampVelTrack ?: 1.0f,
                    ampEnv = extR?.ampEnv ?: EnvelopeSpec.DEFAULT_AMP,
                    filterType = extR?.filterType ?: SamplerFilterType.LP_2P,
                    filterCutoffHz = extR?.filterCutoffHz ?: 20000f,
                    filterResonanceQ = extR?.filterResonanceQ ?: 0.707f,
                    vibLfo = extR?.vibLfo ?: globalVibLfo,
                    groupId = extR?.groupId ?: 0,
                    offByGroup = extR?.offByGroup ?: 0,
                    offMode = extR?.offMode ?: OffMode.FAST,
                    offTimeSec = extR?.offTimeSec ?: 0.004f,
                    polyphonyLimit = extR?.polyphonyLimit ?: 0,
                    notePolyphonyLimit = extR?.notePolyphonyLimit ?: 0
                )
            )
        }

        if (builtRegions.isEmpty()) return null

        val presetName = parsedXml.metadata.name.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
        return SamplerInstrument.build(
            libraryPath = file.absolutePath,
            bank = bank,
            preset = preset,
            presetName = presetName,
            formatTag = "MS",
            groups = groups,
            regions = builtRegions.toTypedArray(),
            keyswitchLabels = engineExt?.keyswitchLabels ?: emptyMap(),
            defaultKeyswitchKey = engineExt?.defaultKeyswitchKey ?: -1,
            initialCcValues = engineExt?.initialCcValues ?: emptyMap(),
            ccLabels = engineExt?.ccLabels ?: emptyMap(),
            metadata = parsedXml.metadata,
            engineExtension = engineExt
        )
    }

    /**
     * Parses `multisample.xml` via Android [XmlPullParser] strictly following `MULTISAMPLE_SPEC.md`.
     */
    internal fun parseMultisampleXml(input: InputStream): ParsedMultisampleXml? {
        return try {
            val parser = createPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, "UTF-8")

            var instName = ""
            var category = ""
            var creator = ""
            var description = ""
            val keywords = ArrayList<String>()
            val groups = ArrayList<ParsedXmlGroup>()
            val samples = ArrayList<ParsedXmlSample>()

            var inRoot = false
            var currentTagText: StringBuilder? = null
            var inKeywords = false
            var activeLayerGroupIdx = -1

            // Active `<sample>` accumulator
            var inSample = false
            var sFile = ""
            var sGroup = -1
            var sGain = 0f
            var sPan = 0f
            var sStart = -1
            var sStop = -1
            var sReverse = false
            var sOneShot = false
            var sRoundRobin = false
            var sLoKey = 0
            var sHiKey = 127
            var sRootKey = -1
            var sKeyLoFade = 0
            var sKeyHiFade = 0
            var sKeyTrack = 1.0f
            var sTuneSt = 0f
            var sLoVel = 0
            var sHiVel = 127
            var sVelLoFade = 0
            var sVelHiFade = 0
            var sLoopMode = SampleLoopMode.NO_LOOP
            var sLoopStart = -1
            var sLoopStop = -1
            var sLoopFade = 0f

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name?.lowercase() ?: ""
                        when (tag) {
                            "multisample" -> {
                                inRoot = true
                                instName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                            }

                            "category", "creator", "description", "keyword" -> {
                                if (inRoot) currentTagText = StringBuilder()
                            }

                            "keywords" -> {
                                if (inRoot) inKeywords = true
                            }

                            "group" -> {
                                if (inRoot) {
                                    val idx = groups.size
                                    val gName = parser.getAttributeValue(null, "name")?.trim()
                                        ?.takeIf { it.isNotEmpty() } ?: "Group ${idx + 1}"
                                    groups.add(ParsedXmlGroup(index = idx, name = gName))
                                }
                            }

                            "layer" -> {
                                // Legacy Bitwig format: `<layer name="..."><sample .../></layer>`
                                if (inRoot) {
                                    val idx = groups.size
                                    val lName = parser.getAttributeValue(null, "name")?.trim()
                                        ?.takeIf { it.isNotEmpty() } ?: "Group ${idx + 1}"
                                    groups.add(ParsedXmlGroup(index = idx, name = lName))
                                    activeLayerGroupIdx = idx
                                }
                            }

                            "sample" -> {
                                if (inRoot) {
                                    inSample = true
                                    sFile = parser.getAttributeValue(null, "file")?.trim().orEmpty()
                                    val attrGroup = parser.getAttributeValue(null, "group")?.trim()?.toIntOrNull()
                                    sGroup = attrGroup ?: activeLayerGroupIdx
                                    sGain = parser.getAttributeValue(null, "gain")?.trim()?.toFloatOrNull() ?: 0f
                                    sPan = parser.getAttributeValue(null, "pan")?.trim()?.toFloatOrNull() ?: 0f
                                    sStart = parseRoundedInt(parser.getAttributeValue(null, "sample-start"), -1)
                                    sStop = parseRoundedInt(parser.getAttributeValue(null, "sample-stop"), -1)
                                    sReverse = parser.getAttributeValue(null, "reverse")?.trim()?.equals("true", ignoreCase = true) == true
                                    sOneShot = parser.getAttributeValue(null, "one-shot")?.trim()?.equals("true", ignoreCase = true) == true
                                    val logic = (
                                        parser.getAttributeValue(null, "zone-logic")
                                            ?: parser.getAttributeValue(null, "play-logic")
                                        )?.trim()?.lowercase()
                                    sRoundRobin = logic == "round-robin" || logic == "round_robin" || logic == "random"

                                    // Reset child tag fields to clean defaults per MULTISAMPLE_SPEC.md
                                    sLoKey = 0
                                    sHiKey = 127
                                    sRootKey = -1
                                    sKeyLoFade = 0
                                    sKeyHiFade = 0
                                    sKeyTrack = 1.0f
                                    sTuneSt = 0f
                                    sLoVel = 0
                                    sHiVel = 127
                                    sVelLoFade = 0
                                    sVelHiFade = 0
                                    sLoopMode = SampleLoopMode.NO_LOOP
                                    sLoopStart = -1
                                    sLoopStop = -1
                                    sLoopFade = 0f
                                }
                            }

                            "key" -> {
                                if (inSample) {
                                    parser.getAttributeValue(null, "low")?.trim()?.toIntOrNull()?.let { sLoKey = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "high")?.trim()?.toIntOrNull()?.let { sHiKey = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "root")?.trim()?.toIntOrNull()?.let { sRootKey = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "low-fade")?.trim()?.toIntOrNull()?.let { sKeyLoFade = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "high-fade")?.trim()?.toIntOrNull()?.let { sKeyHiFade = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "tune")?.trim()?.toFloatOrNull()?.let { sTuneSt = it }

                                    val trackRaw = parser.getAttributeValue(null, "track")?.trim()
                                    if (!trackRaw.isNullOrBlank()) {
                                        sKeyTrack = when {
                                            trackRaw.equals("true", ignoreCase = true) -> 1.0f
                                            trackRaw.equals("false", ignoreCase = true) -> 0.0f
                                            else -> trackRaw.toFloatOrNull()?.coerceIn(0f, 12f) ?: 1.0f
                                        }
                                    }
                                }
                            }

                            "velocity" -> {
                                if (inSample) {
                                    parser.getAttributeValue(null, "low")?.trim()?.toIntOrNull()?.let { sLoVel = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "high")?.trim()?.toIntOrNull()?.let { sHiVel = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "low-fade")?.trim()?.toIntOrNull()?.let { sVelLoFade = it.coerceIn(0, 127) }
                                    parser.getAttributeValue(null, "high-fade")?.trim()?.toIntOrNull()?.let { sVelHiFade = it.coerceIn(0, 127) }
                                }
                            }

                            "loop" -> {
                                if (inSample) {
                                    val modeRaw = parser.getAttributeValue(null, "mode")?.trim()?.lowercase()
                                    if (modeRaw != null && modeRaw != "off") {
                                        sLoopMode = when (modeRaw) {
                                            "sustain" -> SampleLoopMode.LOOP_SUSTAIN
                                            else -> SampleLoopMode.LOOP_CONTINUOUS
                                        }
                                        sLoopStart = parseRoundedInt(parser.getAttributeValue(null, "start"), -1)
                                        sLoopStop = parseRoundedInt(parser.getAttributeValue(null, "stop"), -1)
                                        sLoopFade = parser.getAttributeValue(null, "fade")?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
                                    }
                                }
                            }
                        }
                    }

                    XmlPullParser.TEXT -> {
                        currentTagText?.append(parser.text.orEmpty())
                    }

                    XmlPullParser.END_TAG -> {
                        val tag = parser.name?.lowercase() ?: ""
                        when (tag) {
                            "category" -> {
                                category = currentTagText?.toString()?.trim().orEmpty()
                                currentTagText = null
                            }

                            "creator" -> {
                                creator = currentTagText?.toString()?.trim().orEmpty()
                                currentTagText = null
                            }

                            "description" -> {
                                description = currentTagText?.toString()?.trim().orEmpty()
                                currentTagText = null
                            }

                            "keyword" -> {
                                if (inKeywords) {
                                    val kw = currentTagText?.toString()?.trim().orEmpty()
                                    if (kw.isNotEmpty()) keywords.add(kw)
                                }
                                currentTagText = null
                            }

                            "keywords" -> inKeywords = false
                            "layer" -> activeLayerGroupIdx = -1

                            "sample" -> {
                                if (inSample && sFile.isNotBlank()) {
                                    samples.add(
                                        ParsedXmlSample(
                                            filePath = sFile,
                                            groupIndex = sGroup,
                                            gainDb = sGain,
                                            pan = sPan,
                                            sampleStart = sStart,
                                            sampleStop = sStop,
                                            reverse = sReverse,
                                            oneShot = sOneShot,
                                            isRoundRobin = sRoundRobin,
                                            loKey = minOf(sLoKey, sHiKey),
                                            hiKey = maxOf(sLoKey, sHiKey),
                                            rootKey = sRootKey,
                                            keyLowFade = sKeyLoFade,
                                            keyHighFade = sKeyHiFade,
                                            keyTrack = sKeyTrack,
                                            tuneSemitones = sTuneSt,
                                            loVel = minOf(sLoVel, sHiVel),
                                            hiVel = maxOf(sLoVel, sHiVel),
                                            velLowFade = sVelLoFade,
                                            velHighFade = sVelHiFade,
                                            loopMode = sLoopMode,
                                            loopStart = sLoopStart,
                                            loopStop = sLoopStop,
                                            loopFadeFraction = sLoopFade
                                        )
                                    )
                                }
                                inSample = false
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!inRoot) return null
            ParsedMultisampleXml(
                metadata = SamplerInstrumentMetadata(
                    name = instName,
                    category = category,
                    creator = creator,
                    description = description,
                    keywords = keywords
                ),
                groups = groups,
                samples = samples
            )
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Scans the ZIP Central Directory + Local File Headers in a single [RandomAccessFile] session
     * to compute exact payload byte offsets for every `ZipEntry.STORED` entry (compressionMethod == 0).
     * Enables direct zero-unpack DFD streaming straight out of `.multisample` containers!
     */
    fun computeStoredZipEntryOffsets(file: File): Map<String, StoredZipSlice> {
        val result = HashMap<String, StoredZipSlice>()
        if (!file.exists() || file.length() < 22L) return result
        try {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                val searchWindow = minOf(fileLen, 65557L).toInt()
                val tailBuf = ByteArray(searchWindow)
                val tailStart = fileLen - searchWindow
                raf.seek(tailStart)
                raf.readFully(tailBuf)

                // Locate End of Central Directory (EOCD) signature: 0x06054b50
                var eocdPos = -1
                for (i in searchWindow - 22 downTo 0) {
                    if (tailBuf[i] == 0x50.toByte() &&
                        tailBuf[i + 1] == 0x4B.toByte() &&
                        tailBuf[i + 2] == 0x05.toByte() &&
                        tailBuf[i + 3] == 0x06.toByte()
                    ) {
                        eocdPos = i
                        break
                    }
                }
                if (eocdPos < 0) return result

                val eocd = ByteBuffer.wrap(tailBuf, eocdPos, 22).slice().order(ByteOrder.LITTLE_ENDIAN)
                val totalEntries = eocd.getShort(10).toInt() and 0xFFFF
                val cdSize = eocd.getInt(12).toLong() and 0xFFFFFFFFL
                val cdOffset = eocd.getInt(16).toLong() and 0xFFFFFFFFL
                if (cdOffset < 0L || cdOffset + cdSize > fileLen || cdSize <= 0L || cdSize > 32L * 1024L * 1024L) {
                    return result
                }

                val cdBytes = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(cdBytes)
                val cd = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
                val lfhBuf = ByteArray(30)

                var pos = 0
                var count = 0
                while (count < totalEntries && pos + 46 <= cdBytes.size) {
                    val sig = cd.getInt(pos)
                    if (sig != 0x02014b50) break
                    val method = cd.getShort(pos + 10).toInt() and 0xFFFF
                    val uncompSize = cd.getInt(pos + 24).toLong() and 0xFFFFFFFFL
                    val nameLen = cd.getShort(pos + 28).toInt() and 0xFFFF
                    val extraLen = cd.getShort(pos + 30).toInt() and 0xFFFF
                    val commentLen = cd.getShort(pos + 32).toInt() and 0xFFFF
                    val localHdrOffset = cd.getInt(pos + 42).toLong() and 0xFFFFFFFFL

                    if (pos + 46 + nameLen <= cdBytes.size) {
                        val name = String(cdBytes, pos + 46, nameLen, Charsets.UTF_8)
                        if (method == ZipEntry.STORED && uncompSize > 0L && localHdrOffset + 30L <= fileLen) {
                            raf.seek(localHdrOffset)
                            if (raf.read(lfhBuf) == 30) {
                                val lfh = ByteBuffer.wrap(lfhBuf).order(ByteOrder.LITTLE_ENDIAN)
                                if (lfh.getInt(0) == 0x04034b50) {
                                    val lfhNameLen = lfh.getShort(26).toInt() and 0xFFFF
                                    val lfhExtraLen = lfh.getShort(28).toInt() and 0xFFFF
                                    val payloadOffset = localHdrOffset + 30L + lfhNameLen + lfhExtraLen
                                    if (payloadOffset + uncompSize <= fileLen) {
                                        result[name] = StoredZipSlice(name, payloadOffset, uncompSize)
                                    }
                                }
                            }
                        }
                    }

                    pos += 46 + nameLen + extraLen + commentLen
                    count++
                }
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun loadSingleZipSample(
        multisampleFile: File,
        zipEntryName: String,
        methodAndSize: Pair<Int, Long>?,
        storedSlice: StoredZipSlice?,
        preloadFrames: Int
    ): SampleBuffer? {
        val lower = zipEntryName.lowercase()
        val isWav = lower.endsWith(".wav") || lower.endsWith(".wave")
        val isCompressedCodec = lower.endsWith(".flac") || lower.endsWith(".ogg") || lower.endsWith(".oga")

        // 1. FAST ZERO-UNPACK DFD PATH: STORED WAV inside the `.multisample` container!
        if (isWav && storedSlice != null) {
            decodeStoredWavSliceForSampler(
                zipFile = multisampleFile,
                entryOffset = storedSlice.dataOffset,
                entrySize = storedSlice.dataSize,
                preloadFrames = preloadFrames
            )?.let { return it }
        }

        // 2. DEFLATED WAV or FLAC/OGG path: RAM for short WAV, bounded disk cache + DFD for long/compressed
        return try {
            ZipFile(multisampleFile).use { zip ->
                val ze = zip.getEntry(zipEntryName) ?: return null
                val uncompSize = methodAndSize?.second ?: ze.size

                if (isWav) {
                    // Short DEFLATED WAV -> decode directly in RAM without creating any cache file
                    val shortByteLimit = preloadFrames.toLong() * 8L + 8192L
                    if (uncompSize in 44L..shortByteLimit) {
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        decodeWavBytesInRam(bytes)?.let { return it }
                    }
                    // Long DEFLATED WAV -> unpack once to deterministic hashed WAV cache & bind DFD
                    val cachedWav = cacheFileForZipEntry(multisampleFile, zipEntryName, "wav")
                    if (!cachedWav.exists() || cachedWav.length() < 44L) {
                        extractZipEntryAtomic(zip, ze, cachedWav)
                    }
                    SamplerDfdDiskCache.touchAndEnforceBudget(cachedWav)
                    WavSampleDecoder.decodeForSampler(cachedWav, preloadFrames)
                } else if (isCompressedCodec) {
                    val ext = lower.substringAfterLast('.', "ogg")
                    val cachedSrc = cacheFileForZipEntry(multisampleFile, zipEntryName, ext)
                    if (!cachedSrc.exists() || cachedSrc.length() < 16L) {
                        extractZipEntryAtomic(zip, ze, cachedSrc)
                    }
                    AndroidAudioSampleDecoder.decodeCompressedFileForSampler(cachedSrc, preloadFrames)
                } else {
                    // Fallback attempt as WAV
                    val cachedWav = cacheFileForZipEntry(multisampleFile, zipEntryName, "wav")
                    if (!cachedWav.exists() || cachedWav.length() < 44L) {
                        extractZipEntryAtomic(zip, ze, cachedWav)
                    }
                    WavSampleDecoder.decodeForSampler(cachedWav, preloadFrames)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Parses a WAV file stored uncompressed at `[entryOffset, entryOffset + entrySize)` inside [zipFile].
     * Short WAVs stay in RAM; long WAVs load only [preloadFrames] into RAM and attach a [DfdSampleSource]
     * pointing directly into [zipFile] at `entryOffset + relativeDataOffset` (ZERO disk extraction!).
     */
    internal fun decodeStoredWavSliceForSampler(
        zipFile: File,
        entryOffset: Long,
        entrySize: Long,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
    ): SampleBuffer? {
        if (entrySize < 44L || entryOffset < 0L) return null
        return try {
            RandomAccessFile(zipFile, "r").use { raf ->
                val sliceEnd = minOf(entryOffset + entrySize, raf.length())
                if (sliceEnd - entryOffset < 44L) return null
                raf.seek(entryOffset)

                val riffHdr = ByteArray(12)
                if (raf.read(riffHdr) != 12) return null
                if (String(riffHdr, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(riffHdr, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) return null

                var audioFormat = 1
                var numChannels = 1
                var sampleRate = 44100
                var bitsPerSample = 16
                var dataOffsetAbs = -1L
                var dataSize = 0L
                var smplLoopStart = -1
                var smplLoopEnd = -1

                val chunkHdr = ByteArray(8)
                while (raf.filePointer + 8L <= sliceEnd) {
                    if (raf.read(chunkHdr) != 8) break
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val chunkSize = readUInt32LE(chunkHdr, 4)
                    val chunkStart = raf.filePointer
                    val safeChunkSize = chunkSize.coerceAtMost((sliceEnd - chunkStart).coerceAtLeast(0L))
                    val nextPos = chunkStart + chunkSize + (chunkSize and 1L)

                    when (id) {
                        "fmt " -> {
                            val toRead = safeChunkSize.coerceAtMost(64L).toInt()
                            if (toRead >= 16) {
                                val fmtBytes = ByteArray(toRead)
                                raf.readFully(fmtBytes)
                                val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                                audioFormat = bb.short.toInt() and 0xFFFF
                                numChannels = bb.short.toInt() and 0xFFFF
                                sampleRate = bb.int
                                bb.int
                                bb.short
                                bitsPerSample = bb.short.toInt() and 0xFFFF
                                if (audioFormat == 0xFFFE && toRead >= 40) {
                                    audioFormat = (fmtBytes[24].toInt() and 0xFF) or
                                        ((fmtBytes[25].toInt() and 0xFF) shl 8)
                                }
                            }
                        }

                        "data" -> {
                            dataOffsetAbs = chunkStart
                            // Handle edge case from MULTISAMPLE_SPEC.md: dataSize == 0 with audio trailing to EOF
                            dataSize = if (chunkSize == 0L && sliceEnd > chunkStart) {
                                sliceEnd - chunkStart
                            } else {
                                safeChunkSize
                            }
                        }

                        "smpl" -> {
                            if (safeChunkSize >= 60L) {
                                val smplBytes = ByteArray(60)
                                raf.readFully(smplBytes)
                                val bb = ByteBuffer.wrap(smplBytes).order(ByteOrder.LITTLE_ENDIAN)
                                if (bb.getInt(28) > 0) {
                                    smplLoopStart = bb.getInt(44)
                                    smplLoopEnd = bb.getInt(48)
                                }
                            }
                        }
                    }

                    if (nextPos > sliceEnd || nextPos <= chunkStart - 8L) break
                    raf.seek(nextPos)
                }

                if (dataOffsetAbs < 0L || dataSize <= 0L || numChannels !in 1..2 || sampleRate <= 0) return null
                val bytesPerSample = bitsPerSample / 8
                if (bytesPerSample <= 0) return null
                val frameBytes = bytesPerSample * numChannels
                val isFloat = audioFormat == 3
                val isPcm = audioFormat == 1
                if (!isPcm && !isFloat) return null

                val totalFrames = (dataSize / frameBytes).toInt().coerceIn(0, MAX_SAMPLE_FRAMES)
                if (totalFrames <= 0) return null

                val useDfd = totalFrames > preloadFrames && preloadFrames > 0
                val framesToRead = if (useDfd) preloadFrames else totalFrames
                val outL = ShortArray(framesToRead)
                val outR = if (numChannels >= 2) ShortArray(framesToRead) else null

                raf.seek(dataOffsetAbs)
                val chunkFrames = 4096
                val rawBuf = ByteArray(chunkFrames * frameBytes)
                var framesRead = 0
                while (framesRead < framesToRead) {
                    val toReadFrames = minOf(chunkFrames, framesToRead - framesRead)
                    val toReadBytes = toReadFrames * frameBytes
                    val actual = raf.read(rawBuf, 0, toReadBytes)
                    if (actual <= 0) break
                    val gotFrames = actual / frameBytes
                    WavSampleDecoder.decodePcmChunkIntoShorts(
                        rawBuf = rawBuf,
                        frameCount = gotFrames,
                        numChannels = numChannels,
                        bitsPerSample = bitsPerSample,
                        isFloat = isFloat,
                        outL = outL,
                        outR = outR,
                        outOffset = framesRead
                    )
                    framesRead += gotFrames
                }
                if (framesRead <= 0) return null

                val finalL = if (framesRead == framesToRead) outL else outL.copyOf(framesRead)
                val finalR = outR?.let { if (framesRead == framesToRead) it else it.copyOf(framesRead) }
                val dfdSource = if (useDfd && framesRead < totalFrames) {
                    DfdSampleSource(
                        sourceFile = zipFile,
                        dataOffsetBytes = dataOffsetAbs,
                        totalFrames = totalFrames,
                        numChannels = numChannels,
                        bitsPerSample = bitsPerSample,
                        isFloat = isFloat,
                        preloadFrames = framesRead
                    )
                } else {
                    null
                }

                SampleBuffer(
                    dataL = finalL,
                    dataR = finalR,
                    sampleRate = sampleRate,
                    embeddedLoopStart = smplLoopStart,
                    embeddedLoopEnd = smplLoopEnd,
                    dfdSource = dfdSource
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeWavBytesInRam(bytes: ByteArray): SampleBuffer? {
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) return null

        var audioFormat = 1
        var numChannels = 1
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0
        var smplLoopStart = -1
        var smplLoopEnd = -1

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = readUInt32LE(bytes, pos + 4).toInt().coerceAtLeast(0)
            val chunkStart = pos + 8
            val safeSize = chunkSize.coerceAtMost((bytes.size - chunkStart).coerceAtLeast(0))
            when (id) {
                "fmt " -> {
                    if (safeSize >= 16) {
                        val bb = ByteBuffer.wrap(bytes, chunkStart, safeSize).slice().order(ByteOrder.LITTLE_ENDIAN)
                        audioFormat = bb.short.toInt() and 0xFFFF
                        numChannels = bb.short.toInt() and 0xFFFF
                        sampleRate = bb.int
                        bb.int
                        bb.short
                        bitsPerSample = bb.short.toInt() and 0xFFFF
                        if (audioFormat == 0xFFFE && safeSize >= 40) {
                            audioFormat = (bytes[chunkStart + 24].toInt() and 0xFF) or
                                ((bytes[chunkStart + 25].toInt() and 0xFF) shl 8)
                        }
                    }
                }

                "data" -> {
                    dataOffset = chunkStart
                    dataSize = if (chunkSize == 0 && bytes.size > chunkStart) bytes.size - chunkStart else safeSize
                }

                "smpl" -> {
                    if (safeSize >= 60) {
                        val bb = ByteBuffer.wrap(bytes, chunkStart, 60).slice().order(ByteOrder.LITTLE_ENDIAN)
                        if (bb.getInt(28) > 0) {
                            smplLoopStart = bb.getInt(44)
                            smplLoopEnd = bb.getInt(48)
                        }
                    }
                }
            }
            val next = chunkStart + chunkSize + (chunkSize and 1)
            if (next <= pos || next > bytes.size) break
            pos = next
        }

        if (dataOffset < 0 || dataSize <= 0 || numChannels !in 1..2 || sampleRate <= 0) return null
        val bytesPerSample = bitsPerSample / 8
        if (bytesPerSample <= 0) return null
        val frameBytes = bytesPerSample * numChannels
        val isFloat = audioFormat == 3
        if (audioFormat != 1 && !isFloat) return null

        val totalFrames = (dataSize / frameBytes).coerceIn(0, MAX_SAMPLE_FRAMES)
        if (totalFrames <= 0) return null
        val outL = ShortArray(totalFrames)
        val outR = if (numChannels >= 2) ShortArray(totalFrames) else null
        val slice = bytes.copyOfRange(dataOffset, dataOffset + totalFrames * frameBytes)
        WavSampleDecoder.decodePcmChunkIntoShorts(
            rawBuf = slice,
            frameCount = totalFrames,
            numChannels = numChannels,
            bitsPerSample = bitsPerSample,
            isFloat = isFloat,
            outL = outL,
            outR = outR,
            outOffset = 0
        )
        return SampleBuffer(outL, outR, sampleRate, smplLoopStart, smplLoopEnd)
    }

    private fun extractZipEntryAtomic(zip: ZipFile, entry: ZipEntry, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            zip.getInputStream(entry).use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 32768).use { output ->
                    input.copyTo(output, 32768)
                }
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

    private fun cacheFileForZipEntry(multisampleFile: File, entryName: String, ext: String): File {
        val key = "${multisampleFile.absolutePath}|${multisampleFile.lastModified()}|$entryName"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(24)
        for (i in 0 until 12) {
            val b = digest[i].toInt()
            hex.append(HEX[(b ushr 4) and 0xF]).append(HEX[b and 0xF])
        }
        return File(SamplerDfdDiskCache.getCacheDir(), "dfd_ms_$hex.$ext")
    }

    private fun buildEdgeCrossfade(lo: Int, hi: Int, lowFade: Int, highFade: Int): CrossfadeRange {
        val inLo = if (lowFade > 0) lo else -1
        val inHi = if (lowFade > 0) (lo + lowFade).coerceAtMost(hi) else -1
        val outLo = if (highFade > 0) (hi - highFade).coerceAtLeast(lo) else -1
        val outHi = if (highFade > 0) hi else -1
        val hasIn = inLo >= 0 && inHi > inLo
        val hasOut = outLo >= 0 && outHi > outLo
        if (!hasIn && !hasOut) return CrossfadeRange.NONE
        return CrossfadeRange(
            inLo = if (hasIn) inLo else -1,
            inHi = if (hasIn) inHi else -1,
            outLo = if (hasOut) outLo else -1,
            outHi = if (hasOut) outHi else -1,
            curve = XfadeCurve.EQUAL_POWER
        )
    }

    private fun harmonizeZipPath(raw: String): String =
        raw.replace('\\', '/').trimStart('/')

    private fun parseRoundedInt(raw: String?, fallback: Int): Int {
        val d = raw?.trim()?.toDoubleOrNull() ?: return fallback
        return Math.round(d).toInt()
    }

    private fun createPullParser(): XmlPullParser {
        return try {
            Xml.newPullParser()
        } catch (_: Throwable) {
            XmlPullParserFactory.newInstance().newPullParser()
        }
    }

    private fun readUInt32LE(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL)) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
