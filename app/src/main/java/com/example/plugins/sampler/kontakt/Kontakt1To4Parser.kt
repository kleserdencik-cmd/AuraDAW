package com.example.plugins.sampler.kontakt

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.plugins.sampler.CrossfadeRange
import com.example.plugins.sampler.DfdSampleSource
import com.example.plugins.sampler.EnvelopeSpec
import com.example.plugins.sampler.LfoSpec
import com.example.plugins.sampler.ModDestination
import com.example.plugins.sampler.ModRoute
import com.example.plugins.sampler.ModSource
import com.example.plugins.sampler.OffMode
import com.example.plugins.sampler.RoundRobinMode
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SampleDirection
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerFilterType
import com.example.plugins.sampler.SamplerGroup
import com.example.plugins.sampler.SamplerGroupRole
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerInstrumentMetadata
import com.example.plugins.sampler.SamplerPresetRef
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.SamplerSampleCache
import com.example.plugins.sampler.TriggerMode
import com.example.plugins.sampler.XfadeCurve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.io.StringReader
import java.nio.charset.Charset
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin parser for Native Instruments **Kontakt 1, 1.5, and 2–4.1** (`.nki`, `.nkm`, and
 * unencrypted K2–4.1 monoliths) strictly per `KONTAKT_SPEC.md` §2.3–2.4 & §3.
 *
 * - Decompresses ZLIB XML using `java.util.zip.Inflater` (always released in `finally`).
 * - Indexes K2–4.1 monolith samples by `(fileOffset, byteLength)` without loading monolith audio into RAM.
 * - Parses both `NiSS_*` (K1/1.5) and `K2_*` (K2–4.1) XML via Android's built-in `XmlPullParser`.
 */
object Kontakt1To4Parser {

    private const val K1_HEADER_SIZE = 36L
    private const val K2_HEADER_SIZE = 170L
    private const val MAX_XML_DECOMPRESSED_BYTES = 64 * 1024 * 1024

    // Kontakt 2-4.1 monolith block IDs (KONTAKT_SPEC.md §2.4)
    private const val NKR_HEADER_ID = 0x5E70AC54
    private const val NKR_WALLPAPER_ID = 0x2AE905FA
    private const val NKR_NKI_ID = 0x4916E63C
    private const val NKR_SAMPLE_ID = 0x16CCF80A
    private const val NKR_SAMPLE_RAW_ID = 0x0040179F

    // Cutoff lookup tables (KONTAKT_SPEC.md §3.2.5)
    private val LP_CUTOFF_TABLE = doubleArrayOf(
        43.6, 91.2, 179.3, 342.2, 642.9, 1200.0, 2200.0, 4000.0, 7200.0, 12600.0, 21800.0
    )
    private val OTHER_CUTOFF_TABLE = doubleArrayOf(
        36.1, 75.5, 148.5, 283.4, 532.5, 990.3, 1800.0, 3300.0, 5900.0, 10500.0, 18100.0
    )

    private data class ExtractedXmlBundle(
        val xmlText: String,
        val isKontakt1: Boolean,
        val headerAuthor: String = "",
        val monolithSamples: Map<String, KontaktSampleSource.MonolithSlice> = emptyMap()
    )

    fun listPresets(file: File, detection: KontaktDetectionResult): List<SamplerPresetRef> {
        val bundle = extractXmlAndMonolithIndex(file, detection) ?: return emptyList()
        val programs = parseProgramsXml(bundle.xmlText, bundle.isKontakt1, file.nameWithoutExtension)
        if (programs.isEmpty()) return emptyList()
        return programs.mapIndexed { idx, prog ->
            SamplerPresetRef(
                bank = 0,
                preset = idx.coerceAtMost(127),
                name = prog.displayName.ifBlank { file.nameWithoutExtension },
                sfzFilePath = file.absolutePath
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun loadInstrument(
        file: File,
        detection: KontaktDetectionResult,
        bank: Int = 0,
        preset: Int = 0,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        safContext: Context? = null,
        safTreeUri: Uri? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): KontaktLoadResult {
        onProgress?.invoke(0.05f, "Распаковка Kontakt XML…")
        val bundle = extractXmlAndMonolithIndex(file, detection)
            ?: return KontaktLoadResult(errorMessage = "Не удалось распаковать контейнер Kontakt 1–4.1")

        onProgress?.invoke(0.12f, "Парсинг групп и зон…")
        val programs = parseProgramsXml(bundle.xmlText, bundle.isKontakt1, file.nameWithoutExtension)
        if (programs.isEmpty()) {
            return KontaktLoadResult(errorMessage = "В файле Kontakt не найдено ни одной программы")
        }

        val safePresetIdx = preset.coerceIn(0, programs.lastIndex)
        val prog = programs[safePresetIdx]
        if (prog.zones.isEmpty()) {
            return KontaktLoadResult(errorMessage = "В программе «${prog.displayName}» отсутствуют зоны сэмплов")
        }

        // Resolve all zone sample references via smart KontaktSampleResolver
        val resolver = KontaktSampleResolver(
            baseDir = file.parentFile,
            monolithEntries = bundle.monolithSamples,
            safContext = safContext,
            safTreeUri = safTreeUri
        )

        val zoneSources = arrayOfNulls<KontaktSampleSource>(prog.zones.size)
        val uniqueSources = LinkedHashMap<String, KontaktSampleSource>()
        var missingCount = 0

        for (i in prog.zones.indices) {
            val z = prog.zones[i]
            val src = resolver.resolve(z.sampleFile)
            if (src != null) {
                zoneSources[i] = src
                uniqueSources.putIfAbsent(src.cacheKey, src)
            } else {
                missingCount++
            }
        }

        if (uniqueSources.isEmpty()) {
            return KontaktLoadResult(
                missingZoneCount = missingCount,
                errorMessage = "Не найдены аудиофайлы сэмплов ($missingCount зон). Поместите папку Samples рядом с .nki"
            )
        }

        onProgress?.invoke(0.18f, "Декодирование сэмплов…")
        val decodedBuffers = ConcurrentHashMap<String, SampleBuffer>(uniqueSources.size)
        val totalUnique = uniqueSources.size
        val doneCounter = AtomicInteger(0)
        val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)

        runBlocking {
            uniqueSources.entries.map { (key, source) ->
                async(decodeDispatcher) {
                    val cacheKey = "nki:${file.absolutePath}:$key:p$preloadFrames"
                    val buf = SamplerSampleCache.getOrLoad(cacheKey) {
                        KontaktSampleResolver.decodeSource(source, preloadFrames)
                    }
                    if (buf != null) {
                        decodedBuffers[key] = buf
                    }
                    val done = doneCounter.incrementAndGet()
                    val pct = 0.18f + 0.76f * (done.toFloat() / totalUnique.coerceAtLeast(1).toFloat())
                    onProgress?.invoke(pct, "Сэмплы: $done / $totalUnique")
                }
            }.awaitAll()
        }

        onProgress?.invoke(0.95f, "Сборка инструмента…")
        val inst = buildSamplerInstrument(
            prog = prog,
            zoneSources = zoneSources,
            decodedBuffers = decodedBuffers,
            libraryPath = file.absolutePath,
            bank = bank,
            preset = safePresetIdx,
            headerAuthor = bundle.headerAuthor,
            isKontakt1 = bundle.isKontakt1
        ) ?: return KontaktLoadResult(
            missingZoneCount = missingCount,
            errorMessage = "Не удалось декодировать ни одного сэмпла инструмента"
        )

        val warning = if (missingCount > 0) {
            "Пропущено зон: $missingCount (не найдены сэмплы)"
        } else {
            null
        }
        return KontaktLoadResult(
            instrument = inst,
            missingZoneCount = missingCount,
            warningMessage = warning
        )
    }

    // =========================================================================
    // CONTAINER & MONOLITH EXTRACTION (ZLIB + ZERO-COPY SAMPLE SLICE INDEXING)
    // =========================================================================

    private fun extractXmlAndMonolithIndex(
        file: File,
        detection: KontaktDetectionResult
    ): ExtractedXmlBundle? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                val isBe = detection.isBigEndian

                if (detection.kind == KontaktFormatKind.KONTAKT_1 || detection.kind == KontaktFormatKind.KONTAKT_1_5) {
                    if (fileLen <= K1_HEADER_SIZE) return null
                    raf.seek(K1_HEADER_SIZE)
                    val compressed = ByteArray((fileLen - K1_HEADER_SIZE).toInt())
                    raf.readFully(compressed)
                    val xml = inflateZlib(compressed) ?: return null
                    return ExtractedXmlBundle(xmlText = xml, isKontakt1 = true)
                }

                // Kontakt 2 - 4.1 (170-byte header)
                if (fileLen <= K2_HEADER_SIZE) return null
                raf.seek(0L)
                val hdr = ByteArray(K2_HEADER_SIZE.toInt())
                raf.readFully(hdr)

                val compressedLen = readUInt32(hdr, 0x04, isBe)
                val isMonolith = readUInt32(hdr, 0x2A, isBe) == 1L
                val authorRaw = String(hdr, 0x3A, 8, Charset.forName("ISO-8859-1")).trim { it <= ' ' }

                if (isMonolith) {
                    val monoResult = scanKontakt2Monolith(file, raf, isBe) ?: return null
                    return ExtractedXmlBundle(
                        xmlText = monoResult.xmlText,
                        isKontakt1 = false,
                        headerAuthor = authorRaw,
                        monolithSamples = monoResult.sampleSlices
                    )
                }

                // Non-monolith K2-4.1: ZLIB XML begins immediately at 0xAA (170)
                val avail = (fileLen - K2_HEADER_SIZE).coerceAtLeast(0L)
                val readLen = if (compressedLen in 2L..avail) compressedLen.toInt() else avail.toInt()
                raf.seek(K2_HEADER_SIZE)
                val compressed = ByteArray(readLen)
                raf.readFully(compressed)
                val xml = inflateZlib(compressed) ?: return null
                ExtractedXmlBundle(xmlText = xml, isKontakt1 = false, headerAuthor = authorRaw)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private data class MonolithScanResult(
        val xmlText: String,
        val sampleSlices: Map<String, KontaktSampleSource.MonolithSlice>
    )

    private data class MonolithDirEntry(
        val pointer: Long,
        val type: Int, // 0=END, 1=DIR, 2=SAMPLE, 3=NKI, 4=WALLPAPER
        val name: String
    )

    private data class MonolithSliceSpan(
        val offset: Long,
        val length: Long
    )

    /**
     * Scans a Kontakt 2–4.1 monolith starting at offset `0xAA` without loading embedded sample
     * audio bytes into RAM — records only `(offset, length)` slices for DFD / lazy decoding!
     */
    private fun scanKontakt2Monolith(
        containerFile: File,
        raf: RandomAccessFile,
        isBe: Boolean
    ): MonolithScanResult? {
        raf.seek(K2_HEADER_SIZE)
        val fileLen = raf.length()
        val directories = TreeMap<Long, List<MonolithDirEntry>>()
        val sampleSpans = ArrayList<MonolithSliceSpan>()
        var xmlText: String? = null

        while (raf.filePointer + 4L <= fileLen) {
            val pos = raf.filePointer
            val magic = readUInt32Raf(raf, isBe).toInt()
            raf.seek(pos)

            when (magic) {
                NKR_HEADER_ID -> {
                    // Skip 4-byte magic + 10 bytes = 14 bytes total
                    if (pos + 22L > fileLen) break
                    raf.seek(pos + 14L)
                    val numItems = readUInt32Raf(raf, isBe).toInt().coerceIn(0, 100_000)
                    raf.skipBytes(4)
                    val entries = ArrayList<MonolithDirEntry>(numItems)
                    for (i in 0 until numItems) {
                        if (raf.filePointer + 8L > fileLen) break
                        val entryLen = readUInt16Raf(raf, isBe)
                        val pointer = readUInt32Raf(raf, isBe)
                        var entryType = readInt16Raf(raf, isBe)
                        val nameBytesLen = (entryLen - 8).coerceAtLeast(0)
                        val name = if (nameBytesLen > 0 && raf.filePointer + nameBytesLen <= fileLen) {
                            val nb = ByteArray(nameBytesLen)
                            raf.readFully(nb)
                            String(nb, if (isBe) Charsets.UTF_16BE else Charsets.UTF_16LE)
                                .trimEnd('\u0000', ' ')
                        } else {
                            ""
                        }
                        // Workaround per KONTAKT_SPEC.md §2.4: NKI type (3) ending in audio ext -> SAMPLE (2)
                        val lower = name.lowercase(Locale.ROOT)
                        if (entryType == 3 && (lower.endsWith(".wav") || lower.endsWith(".ncw") ||
                                lower.endsWith(".aif") || lower.endsWith(".aiff"))
                        ) {
                            entryType = 2
                        }
                        entries.add(MonolithDirEntry(pointer, entryType, name))
                    }
                    directories[pos] = entries
                }

                NKR_WALLPAPER_ID -> {
                    if (pos + 22L > fileLen) break
                    raf.seek(pos + 14L)
                    val wpLen = readUInt64Raf(raf, isBe)
                    val next = raf.filePointer + wpLen
                    if (next > fileLen || next <= pos) break
                    raf.seek(next)
                }

                NKR_SAMPLE_ID -> {
                    // 4B magic + 2B version + 13B skip + 4B sampleLen + 4B overviewLen + 4B padding = 31B header
                    if (pos + 31L > fileLen) break
                    raf.seek(pos + 4L)
                    readUInt16Raf(raf, isBe) // version
                    raf.skipBytes(13)
                    val sampleLen = readUInt32Raf(raf, isBe)
                    val overviewLen = readUInt32Raf(raf, isBe)
                    raf.skipBytes(4)
                    val payloadOffset = raf.filePointer
                    if (overviewLen > 0L && sampleLen > 0L && payloadOffset + sampleLen <= fileLen) {
                        // Record ONLY offset + length (zero RAM allocation!)
                        sampleSpans.add(MonolithSliceSpan(payloadOffset, sampleLen))
                    }
                    val next = payloadOffset + sampleLen + overviewLen
                    if (next > fileLen || next <= pos) break
                    raf.seek(next)
                }

                NKR_SAMPLE_RAW_ID -> {
                    if (pos + 36L > fileLen) break
                    raf.seek(pos + 8L)
                    val bitsPerVal = readUInt32Raf(raf, isBe)
                    val numCh = readUInt32Raf(raf, isBe)
                    val numPts = readUInt32Raf(raf, isBe)
                    raf.skipBytes(16)
                    val skipBytes = numPts * numCh * 2L * (bitsPerVal / 8L)
                    val next = raf.filePointer + skipBytes
                    if (next > fileLen || next <= pos) break
                    raf.seek(next)
                }

                NKR_NKI_ID -> {
                    // Skip 27B record header + 170B NKI header -> ZLIB XML stream begins here
                    val zlibStart = pos + 27L + K2_HEADER_SIZE
                    if (zlibStart >= fileLen) break
                    raf.seek(zlibStart)
                    val remaining = (fileLen - zlibStart).coerceAtMost(32L * 1024L * 1024L).toInt()
                    val compressed = ByteArray(remaining)
                    raf.readFully(compressed)
                    xmlText = inflateZlib(compressed)
                    break
                }

                else -> break
            }
        }

        val finalXml = xmlText ?: return null

        // Exclude "IR Samples" directories so sample names stay 1-to-1 with recorded non-IR sampleSpans
        val irDirPointers = HashSet<Long>()
        for (entries in directories.values) {
            for (e in entries) {
                if (e.type == 1 && e.name.equals("IR Samples", ignoreCase = true)) {
                    irDirPointers.add(e.pointer)
                }
            }
        }
        val sampleItems = ArrayList<MonolithDirEntry>()
        for ((dirPos, entries) in directories) {
            if (dirPos in irDirPointers) continue
            for (e in entries) {
                if (e.type == 2 && e.name.isNotBlank()) {
                    sampleItems.add(e)
                }
            }
        }

        val mapped = LinkedHashMap<String, KontaktSampleSource.MonolithSlice>()
        val pairCount = minOf(sampleItems.size, sampleSpans.size)
        for (i in 0 until pairCount) {
            val item = sampleItems[i]
            val span = sampleSpans[i]
            mapped[item.name] = KontaktSampleSource.MonolithSlice(
                containerFile = containerFile,
                offsetBytes = span.offset,
                lengthBytes = span.length,
                displayName = item.name
            )
        }
        return MonolithScanResult(finalXml, mapped)
    }

    /**
     * Decompresses a ZLIB stream using standard `java.util.zip.Inflater` (always closed in `finally`).
     */
    internal fun inflateZlib(compressed: ByteArray, offset: Int = 0, length: Int = compressed.size - offset): String? {
        if (length <= 2 || offset < 0 || offset + length > compressed.size) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(compressed, offset, length)
            val baos = ByteArrayOutputStream(minOf(length * 4, 256 * 1024))
            val buf = ByteArray(16384)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    total += n
                    if (total > MAX_XML_DECOMPRESSED_BYTES) return null
                    baos.write(buf, 0, n)
                } else {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                }
            }
            if (total == 0) null else baos.toString("UTF-8")
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    // =========================================================================
    // KONTAKT 1–4.1 XML PARSER (XmlPullParser, NiSS_* & K2_*)
    // =========================================================================

    private data class ParsedFilter(
        val type: SamplerFilterType,
        val cutoffHz: Float,
        val resonanceQ: Float,
        val effectIndex: Int = -1
    )

    private data class ParsedLoop(
        val mode: String = "", // "oneshot", "until_end", "until_release"
        val start: Int = 0,
        val length: Int = 0,
        val xfadeLength: Int = 0
    )

    private data class ParsedGroup(
        val xmlIndex: Int,
        val name: String,
        val volumeLinear: Float = 1f,
        val panRaw: Float = 0f,
        val tuneRaw: Float = 1f,
        val hasTuneRaw: Boolean = false,
        val keyTracking: Boolean = true,
        val reverse: Boolean = false,
        val releaseTrigger: Boolean = false,
        val voiceGroup: Int = -1,
        val muted: Boolean = false,
        val soloed: Boolean = false,
        val sequencerOnly: Boolean = false,
        val rrMode: RoundRobinMode = RoundRobinMode.NONE,
        val rrPosition: Int = 0, // 1-based
        val keyswitchLo: Int = -1,
        val keyswitchHi: Int = -1,
        val noteOffLessMode: Boolean = false,
        val ampEnv: EnvelopeSpec = EnvelopeSpec.DEFAULT_AMP,
        val modEnv: EnvelopeSpec = EnvelopeSpec.DEFAULT_MOD,
        val modEnvToFilterCents: Float = 0f,
        val modEnvToPitchCents: Float = 0f,
        val filter: ParsedFilter? = null,
        val vibLfo: LfoSpec = LfoSpec.INACTIVE,
        val modLfo: LfoSpec = LfoSpec.INACTIVE,
        val ampVelTrack: Float = 1.0f,
        val modRoutes: List<ModRoute> = emptyList()
    )

    private data class ParsedZone(
        val groupIdx: Int,
        val sampleFile: String,
        val rootKey: Int = 60,
        val lowKey: Int = 0,
        val highKey: Int = 127,
        val lowVelocity: Int = 0,
        val highVelocity: Int = 127,
        val fadeLowKey: Int = 0,
        val fadeHighKey: Int = 0,
        val fadeLowVel: Int = 0,
        val fadeHighVel: Int = 0,
        val sampleStart: Int = 0,
        val sampleEnd: Int = 0,
        val volumeLinear: Float = 1f,
        val panRaw: Float = 0f,
        val tuneRatio: Float = 1f,
        val loops: List<ParsedLoop> = emptyList()
    )

    private data class ParsedProgram(
        val name: String,
        val version: Float,
        val volumeLinear: Float,
        val panRaw: Float,
        val tuneRaw: Float,
        val hasTuneRaw: Boolean,
        val transpose: Int,
        val clipLowKey: Int,
        val clipHighKey: Int,
        val author: String,
        val credits: String,
        val groups: List<ParsedGroup>,
        val zones: List<ParsedZone>
    ) {
        val displayName: String
            get() = if (name.equals("Instrument 1", ignoreCase = true) && groups.size == 1 && groups[0].name.isNotBlank()) {
                groups[0].name
            } else {
                name
            }
    }

    private fun parseProgramsXml(
        xmlText: String,
        isKontakt1: Boolean,
        fallbackName: String
    ): List<ParsedProgram> {
        val cleaned = xmlText.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val programs = ArrayList<ParsedProgram>()

        try {
            val parser = createPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(cleaned))

            // Context stack to know exactly where each <V name="..." value="..."/> belongs
            val tagStack = ArrayDeque<String>()

            // Active Program state
            var inProgram = false
            var progName = fallbackName
            var progVersion = 0f
            val progParams = HashMap<String, String>()
            val progGroups = ArrayList<ParsedGroup>()
            val progZones = ArrayList<ParsedZone>()

            // Active Group state
            var inGroup = false
            var groupXmlIdx = 0
            var groupName = ""
            val groupParams = HashMap<String, String>()
            var groupSequencerOnly = false
            var groupRrMode = RoundRobinMode.NONE
            var groupRrPos = 0
            var groupKsLo = -1
            var groupKsHi = -1
            var groupAmpEnv = EnvelopeSpec.DEFAULT_AMP
            var groupModEnv = EnvelopeSpec.DEFAULT_MOD
            var groupModEnvToFilter = 0f
            var groupModEnvToPitch = 0f
            var groupNoteOffLess = false
            var groupFilter: ParsedFilter? = null
            var groupVibLfo = LfoSpec.INACTIVE
            var groupModLfo = LfoSpec.INACTIVE
            var groupAmpVelTrack = 1.0f
            val groupModRoutes = ArrayList<ModRoute>()

            // Sub-element accumulators inside Group
            var currentStartCrit: MutableMap<String, String>? = null
            var currentEffectIndex = -1
            var currentEffectBypass = false
            var currentFilterTypeAttr = ""
            var currentFilterParams: MutableMap<String, String>? = null

            // Modulator accumulators
            var inIntMod = false
            var inExtMod = false
            var currentModParams: MutableMap<String, String>? = null
            var currentModTargetList: MutableList<Map<String, String>>? = null
            var currentTargetMap: MutableMap<String, String>? = null
            var currentEnvType = ""
            var currentEnvParams: MutableMap<String, String>? = null
            var currentLfoType = ""
            var currentLfoParams: MutableMap<String, String>? = null

            // Active Zone state
            var inZone = false
            var zoneGroupIdx = 0
            val zoneParams = HashMap<String, String>()
            var zoneSampleFile = ""
            var zoneSampleFallback = ""
            val zoneLoops = ArrayList<ParsedLoop>()
            var currentLoopParams: MutableMap<String, String>? = null

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name ?: ""
                        val tagLow = tag.lowercase(Locale.ROOT)
                        tagStack.addLast(tagLow)

                        when (tagLow) {
                            "k2_program", "niss_program" -> {
                                inProgram = true
                                progName = parser.getAttributeValue(null, "name")?.trim()?.ifBlank { fallbackName }
                                    ?: fallbackName
                                progVersion = parser.getAttributeValue(null, "version")?.trim()?.toFloatOrNull() ?: 0f
                                progParams.clear()
                                progGroups.clear()
                                progZones.clear()
                            }

                            "k2_group", "niss_group" -> {
                                inGroup = true
                                groupXmlIdx = parser.getAttributeValue(null, "index")?.trim()?.toIntOrNull()
                                    ?: progGroups.size
                                groupName = parser.getAttributeValue(null, "name")?.trim()
                                    ?.ifBlank { "Group ${progGroups.size + 1}" }
                                    ?: "Group ${progGroups.size + 1}"
                                groupParams.clear()
                                groupSequencerOnly = false
                                groupRrMode = RoundRobinMode.NONE
                                groupRrPos = 0
                                groupKsLo = -1
                                groupKsHi = -1
                                groupAmpEnv = EnvelopeSpec.DEFAULT_AMP
                                groupModEnv = EnvelopeSpec.DEFAULT_MOD
                                groupModEnvToFilter = 0f
                                groupModEnvToPitch = 0f
                                groupNoteOffLess = false
                                groupFilter = null
                                groupVibLfo = LfoSpec.INACTIVE
                                groupModLfo = LfoSpec.INACTIVE
                                groupAmpVelTrack = 1.0f
                                groupModRoutes.clear()
                            }

                            "startcriteria" -> {
                                if (inGroup) currentStartCrit = HashMap()
                            }

                            "k2_effect" -> {
                                if (inGroup) {
                                    currentEffectIndex = parser.getAttributeValue(null, "index")?.trim()?.toIntOrNull() ?: -1
                                    currentEffectBypass = false
                                }
                            }

                            "filter" -> {
                                if (inGroup) {
                                    currentFilterTypeAttr = parser.getAttributeValue(null, "type")?.trim().orEmpty()
                                    currentFilterParams = HashMap()
                                }
                            }

                            "k2_intmod", "niss_intmod" -> {
                                if (inGroup) {
                                    inIntMod = true
                                    currentModParams = HashMap()
                                    currentModTargetList = ArrayList()
                                    currentEnvType = ""
                                    currentEnvParams = null
                                    currentLfoType = ""
                                    currentLfoParams = null
                                }
                            }

                            "k2_extmod", "niss_extmod" -> {
                                if (inGroup) {
                                    inExtMod = true
                                    currentModParams = HashMap()
                                    currentModTargetList = ArrayList()
                                }
                            }

                            "target" -> {
                                if (inIntMod || inExtMod) {
                                    currentTargetMap = HashMap()
                                }
                            }

                            "envelope" -> {
                                if (inIntMod) {
                                    currentEnvType = parser.getAttributeValue(null, "type")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                                    currentEnvParams = HashMap()
                                }
                            }

                            "lfo" -> {
                                if (inIntMod) {
                                    currentLfoType = parser.getAttributeValue(null, "type")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                                    currentLfoParams = HashMap()
                                }
                            }

                            "k2_zone", "niss_zone" -> {
                                if (inProgram) {
                                    inZone = true
                                    zoneGroupIdx = parser.getAttributeValue(null, "groupIdx")?.trim()?.toIntOrNull() ?: 0
                                    zoneParams.clear()
                                    zoneSampleFile = ""
                                    zoneSampleFallback = ""
                                    zoneLoops.clear()
                                }
                            }

                            "loop" -> {
                                if (inZone) currentLoopParams = HashMap()
                            }

                            "v" -> {
                                val vName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                                val vVal = parser.getAttributeValue(null, "value") ?: ""
                                if (vName.isNotEmpty()) {
                                    val parentTag = if (tagStack.size >= 2) tagStack[tagStack.size - 2] else ""
                                    val grandParent = if (tagStack.size >= 3) tagStack[tagStack.size - 3] else ""
                                    when {
                                        currentTargetMap != null -> currentTargetMap[vName] = vVal
                                        currentEnvParams != null -> currentEnvParams[vName] = vVal
                                        currentLfoParams != null -> currentLfoParams[vName] = vVal
                                        currentModParams != null -> currentModParams[vName] = vVal
                                        currentFilterParams != null -> currentFilterParams[vName] = vVal
                                        currentStartCrit != null -> currentStartCrit[vName] = vVal
                                        currentLoopParams != null -> currentLoopParams[vName] = vVal
                                        inZone && parentTag == "sample" -> {
                                            when (vName) {
                                                "file_ex2" -> zoneSampleFile = vVal
                                                "file" -> if (zoneSampleFile.isEmpty()) zoneSampleFile = vVal else zoneSampleFallback = vVal
                                                "file_ex" -> if (zoneSampleFallback.isEmpty()) zoneSampleFallback = vVal
                                            }
                                        }
                                        inZone -> zoneParams[vName] = vVal
                                        inGroup && (parentTag == "k2_effect" || grandParent == "k2_effect") -> {
                                            if (vName == "bypass") currentEffectBypass = vVal.equals("yes", ignoreCase = true)
                                        }
                                        inGroup && (parentTag == "parameters" || parentTag == "k2_group" || parentTag == "niss_group") -> {
                                            groupParams[vName] = vVal
                                        }
                                        inProgram && !inGroup && !inZone && (parentTag == "parameters" || parentTag == "k2_program" || parentTag == "niss_program") -> {
                                            progParams[vName] = vVal
                                        }
                                    }
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val tagLow = (parser.name ?: "").lowercase(Locale.ROOT)
                        if (tagStack.isNotEmpty()) tagStack.removeLast()

                        when (tagLow) {
                            "startcriteria" -> {
                                val sc = currentStartCrit
                                if (sc != null) {
                                    if (sc["sequencerOnly"].equals("yes", ignoreCase = true)) {
                                        groupSequencerOnly = true
                                    }
                                    val mode = sc["mode"]?.lowercase(Locale.ROOT).orEmpty()
                                    if (mode.startsWith("cycle") && groupRrMode == RoundRobinMode.NONE) {
                                        groupRrMode = if (mode.contains("random")) RoundRobinMode.RANDOM else RoundRobinMode.SEQUENTIAL
                                        val cc = sc["cycleClass"]?.toIntOrNull() ?: 0
                                        groupRrPos = cc + 1
                                    }
                                    if (mode.contains("key")) {
                                        val lk = sc["lowKey"]?.toIntOrNull() ?: sc["key"]?.toIntOrNull() ?: -1
                                        val hk = sc["highKey"]?.toIntOrNull() ?: lk
                                        if (lk in 0..127) {
                                            groupKsLo = minOf(lk, hk.coerceIn(0, 127))
                                            groupKsHi = maxOf(lk, hk.coerceIn(0, 127))
                                        }
                                    }
                                }
                                currentStartCrit = null
                            }

                            "filter" -> {
                                val fp = currentFilterParams
                                if (fp != null && inGroup) {
                                    val bypassed = currentEffectBypass || fp["bypass"].equals("yes", ignoreCase = true)
                                    if (!bypassed) {
                                        val rawType = currentFilterTypeAttr.ifBlank { fp["type"].orEmpty() }
                                        val parsed = buildKontaktFilter(rawType, fp, currentEffectIndex)
                                        if (parsed != null) {
                                            // Prioritize first LP filter per KONTAKT_SPEC.md §3.2.5
                                            val isLp = parsed.type == SamplerFilterType.LP_2P || parsed.type == SamplerFilterType.LP_4P
                                            if (groupFilter == null || (isLp && groupFilter!!.type != SamplerFilterType.LP_2P && groupFilter!!.type != SamplerFilterType.LP_4P)) {
                                                groupFilter = parsed
                                            }
                                        }
                                    }
                                }
                                currentFilterParams = null
                                currentFilterTypeAttr = ""
                            }

                            "k2_effect" -> {
                                currentEffectIndex = -1
                                currentEffectBypass = false
                            }

                            "target" -> {
                                currentTargetMap?.let { currentModTargetList?.add(it) }
                                currentTargetMap = null
                            }

                            "k2_intmod", "niss_intmod" -> {
                                val mp = currentModParams
                                val targets = buildList {
                                    currentModTargetList?.let { addAll(it) }
                                    if (isEmpty() && mp != null && mp.containsKey("target")) {
                                        add(mp)
                                    }
                                }
                                val bypassed = mp?.get("bypass").equals("yes", ignoreCase = true)
                                if (!bypassed && targets.isNotEmpty()) {
                                    val envP = currentEnvParams
                                    val lfoP = currentLfoParams
                                    if (envP != null) {
                                        val env = parseKontaktEnvelope(currentEnvType, envP)
                                        for (t in targets) {
                                            val tgt = t["target"]?.lowercase(Locale.ROOT).orEmpty()
                                            val intensity = t["intensity"]?.toFloatOrNull() ?: 1f
                                            when (tgt) {
                                                "volume" -> {
                                                    groupAmpEnv = env
                                                    if (envP["noteOffLessMode"].equals("yes", ignoreCase = true)) {
                                                        groupNoteOffLess = true
                                                    }
                                                }
                                                "filtercutoff", "cutoff" -> {
                                                    groupModEnv = env
                                                    groupModEnvToFilter = (intensity * 4800f).coerceIn(-9600f, 9600f)
                                                }
                                                "pitch" -> {
                                                    groupModEnv = env
                                                    groupModEnvToPitch = (intensity * 1200f).coerceIn(-2400f, 2400f)
                                                }
                                            }
                                        }
                                    } else if (lfoP != null) {
                                        val freq = lfoP["frequency"]?.toFloatOrNull() ?: 0f
                                        val delaySec = (lfoP["delay"]?.toFloatOrNull() ?: 0f) / 1000f
                                        if (freq > 0.01f) {
                                            for (t in targets) {
                                                val tgt = t["target"]?.lowercase(Locale.ROOT).orEmpty()
                                                val intensity = t["intensity"]?.toFloatOrNull() ?: 0f
                                                when (tgt) {
                                                    "pitch" -> {
                                                        val cents = (abs(intensity) * 1200f).coerceIn(0f, 1200f)
                                                        if (cents > 0.1f) {
                                                            groupVibLfo = LfoSpec(
                                                                freqHz = freq,
                                                                delaySec = delaySec.coerceAtLeast(0f),
                                                                toPitchCents = cents
                                                            )
                                                        }
                                                    }
                                                    "filtercutoff", "cutoff" -> {
                                                        val cents = (abs(intensity) * 2400f).coerceIn(0f, 4800f)
                                                        if (cents > 1f) {
                                                            groupModLfo = LfoSpec(
                                                                freqHz = freq,
                                                                delaySec = delaySec.coerceAtLeast(0f),
                                                                toFilterCents = cents
                                                            )
                                                        }
                                                    }
                                                    "volume" -> {
                                                        val a = abs(intensity).coerceIn(0f, 0.999f)
                                                        val db = if (a >= 0.999f) 24f else (-20.0 * log10(1.0 - a)).toFloat().coerceIn(0f, 24f)
                                                        if (db > 0.1f) {
                                                            groupModLfo = LfoSpec(
                                                                freqHz = freq,
                                                                delaySec = delaySec.coerceAtLeast(0f),
                                                                toVolumeDb = db
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                inIntMod = false
                                currentModParams = null
                                currentModTargetList = null
                                currentEnvParams = null
                                currentLfoParams = null
                            }

                            "k2_extmod", "niss_extmod" -> {
                                val mp = currentModParams
                                val targets = buildList {
                                    currentModTargetList?.let { addAll(it) }
                                    if (isEmpty() && mp != null && mp.containsKey("target")) {
                                        add(mp)
                                    }
                                }
                                val src = mp?.get("source")?.lowercase(Locale.ROOT).orEmpty()
                                val ccNum = mp?.get("ccNumber")?.toIntOrNull() ?: mp?.get("midiCC")?.toIntOrNull() ?: -1
                                for (t in targets) {
                                    val tgt = t["target"]?.lowercase(Locale.ROOT).orEmpty()
                                    val intensity = t["intensity"]?.toFloatOrNull() ?: 0f
                                    when {
                                        src == "velocity" && tgt == "volume" -> {
                                            groupAmpVelTrack = abs(intensity).coerceIn(0f, 1f)
                                        }
                                        src == "midicc" && ccNum in 0..127 && (tgt == "filtercutoff" || tgt == "cutoff") -> {
                                            val modSrc = if (ccNum == 1) ModSource.CC1_MOD_WHEEL else ModSource.CUSTOM_CC
                                            groupModRoutes.add(
                                                ModRoute(
                                                    source = modSrc,
                                                    destination = ModDestination.FILTER_CUTOFF_CENTS,
                                                    amount = (intensity * 4800f).coerceIn(-9600f, 9600f),
                                                    ccNumber = ccNum
                                                )
                                            )
                                        }
                                        src == "midicc" && ccNum == 1 && tgt == "intensity" -> {
                                            groupModRoutes.add(
                                                ModRoute(
                                                    source = ModSource.CC1_MOD_WHEEL,
                                                    destination = ModDestination.VIB_LFO_DEPTH,
                                                    amount = abs(intensity).coerceIn(0f, 2f),
                                                    ccNumber = 1
                                                )
                                            )
                                        }
                                    }
                                }
                                inExtMod = false
                                currentModParams = null
                                currentModTargetList = null
                            }

                            "k2_group", "niss_group" -> {
                                if (inGroup) {
                                    val gVol = groupParams["volume"]?.toFloatOrNull()
                                        ?: groupParams["groupVolume"]?.toFloatOrNull() ?: 1f
                                    val gPan = groupParams["pan"]?.toFloatOrNull()
                                        ?: groupParams["groupPan"]?.toFloatOrNull()
                                        ?: if (isKontakt1) 0.5f else 0f
                                    val tuneStr = groupParams["tune"] ?: groupParams["groupTune"]
                                    val gTune = tuneStr?.toFloatOrNull() ?: if (progVersion >= 0.8f && !isKontakt1) 0f else 1f
                                    val keyTrack = !groupParams["keyTracking"].equals("no", ignoreCase = true)
                                    val rev = groupParams["reverse"].equals("yes", ignoreCase = true)
                                    val relTrig = groupParams["releaseTrigger"].equals("yes", ignoreCase = true)
                                    val vg = groupParams["voiceGroup"]?.toIntOrNull() ?: -1
                                    val muted = groupParams["muted"].equals("yes", ignoreCase = true) ||
                                        groupParams["mute"].equals("yes", ignoreCase = true)
                                    val soloed = groupParams["soloed"].equals("yes", ignoreCase = true) ||
                                        groupParams["solo"].equals("yes", ignoreCase = true)

                                    progGroups.add(
                                        ParsedGroup(
                                            xmlIndex = groupXmlIdx,
                                            name = groupName,
                                            volumeLinear = gVol.coerceIn(0f, 8f),
                                            panRaw = gPan,
                                            tuneRaw = gTune,
                                            hasTuneRaw = tuneStr != null,
                                            keyTracking = keyTrack,
                                            reverse = rev,
                                            releaseTrigger = relTrig,
                                            voiceGroup = vg,
                                            muted = muted,
                                            soloed = soloed,
                                            sequencerOnly = groupSequencerOnly,
                                            rrMode = groupRrMode,
                                            rrPosition = groupRrPos,
                                            keyswitchLo = groupKsLo,
                                            keyswitchHi = groupKsHi,
                                            noteOffLessMode = groupNoteOffLess,
                                            ampEnv = groupAmpEnv,
                                            modEnv = groupModEnv,
                                            modEnvToFilterCents = groupModEnvToFilter,
                                            modEnvToPitchCents = groupModEnvToPitch,
                                            filter = groupFilter,
                                            vibLfo = groupVibLfo,
                                            modLfo = groupModLfo,
                                            ampVelTrack = groupAmpVelTrack,
                                            modRoutes = groupModRoutes.toList()
                                        )
                                    )
                                }
                                inGroup = false
                            }

                            "loop" -> {
                                val lp = currentLoopParams
                                if (lp != null) {
                                    zoneLoops.add(
                                        ParsedLoop(
                                            mode = lp["mode"]?.lowercase(Locale.ROOT).orEmpty(),
                                            start = lp["loopStart"]?.toIntOrNull() ?: 0,
                                            length = lp["loopLength"]?.toIntOrNull() ?: 0,
                                            xfadeLength = lp["xfadeLength"]?.toIntOrNull() ?: 0
                                        )
                                    )
                                }
                                currentLoopParams = null
                            }

                            "k2_zone", "niss_zone" -> {
                                if (inZone) {
                                    val samplePath = zoneSampleFile.ifBlank { zoneSampleFallback }
                                    if (samplePath.isNotBlank()) {
                                        val zVol = zoneParams["zoneVolume"]?.toFloatOrNull()
                                            ?: zoneParams["volume"]?.toFloatOrNull() ?: 1f
                                        val zPan = zoneParams["zonePan"]?.toFloatOrNull()
                                            ?: zoneParams["pan"]?.toFloatOrNull()
                                            ?: if (isKontakt1) 0.5f else 0f
                                        val zTune = zoneParams["zoneTune"]?.toFloatOrNull()
                                            ?: zoneParams["tune"]?.toFloatOrNull() ?: 1f

                                        progZones.add(
                                            ParsedZone(
                                                groupIdx = zoneGroupIdx,
                                                sampleFile = samplePath,
                                                rootKey = zoneParams["rootKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 60,
                                                lowKey = zoneParams["lowKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                highKey = zoneParams["highKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 127,
                                                lowVelocity = zoneParams["lowVelocity"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                highVelocity = zoneParams["highVelocity"]?.toIntOrNull()?.coerceIn(0, 127) ?: 127,
                                                fadeLowKey = zoneParams["fadeLowKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                fadeHighKey = zoneParams["fadeHighKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                fadeLowVel = zoneParams["fadeLowVelo"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                fadeHighVel = zoneParams["fadeHighVelo"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                                sampleStart = zoneParams["sampleStart"]?.toIntOrNull() ?: 0,
                                                sampleEnd = zoneParams["sampleEnd"]?.toIntOrNull() ?: 0,
                                                volumeLinear = zVol.coerceIn(0f, 8f),
                                                panRaw = zPan,
                                                tuneRatio = zTune.coerceIn(0.05f, 32f),
                                                loops = zoneLoops.toList()
                                            )
                                        )
                                    }
                                }
                                inZone = false
                            }

                            "k2_program", "niss_program" -> {
                                if (inProgram) {
                                    val pVol = progParams["volume"]?.toFloatOrNull()
                                        ?: progParams["masterVolume"]?.toFloatOrNull() ?: 1f
                                    val pPan = progParams["pan"]?.toFloatOrNull()
                                        ?: progParams["masterPan"]?.toFloatOrNull()
                                        ?: if (isKontakt1) 0.5f else 0f
                                    val pTuneStr = progParams["tune"] ?: progParams["masterTune"]
                                    val pTune = pTuneStr?.toFloatOrNull()
                                        ?: if (progVersion >= 0.8f && !isKontakt1) 0f else 1f
                                    programs.add(
                                        ParsedProgram(
                                            name = progName,
                                            version = progVersion,
                                            volumeLinear = pVol.coerceIn(0f, 8f),
                                            panRaw = pPan,
                                            tuneRaw = pTune,
                                            hasTuneRaw = pTuneStr != null,
                                            transpose = progParams["transpose"]?.toIntOrNull()?.coerceIn(-48, 48) ?: 0,
                                            clipLowKey = progParams["lowKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0,
                                            clipHighKey = progParams["highKey"]?.toIntOrNull()?.coerceIn(0, 127) ?: 127,
                                            author = progParams["instrumentAuthor"].orEmpty().trim(),
                                            credits = progParams["instrumentCredits"].orEmpty().trim(),
                                            groups = progGroups.toList(),
                                            zones = progZones.toList()
                                        )
                                    )
                                }
                                inProgram = false
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Throwable) {
        }

        return programs
    }

    // =========================================================================
    // MAPPING TO UNIFIED SAMPLER INSTRUMENT
    // =========================================================================

    private fun buildSamplerInstrument(
        prog: ParsedProgram,
        zoneSources: Array<KontaktSampleSource?>,
        decodedBuffers: Map<String, SampleBuffer>,
        libraryPath: String,
        bank: Int,
        preset: Int,
        headerAuthor: String,
        isKontakt1: Boolean
    ): SamplerInstrument? {
        val activeGroups = prog.groups.filter { !it.sequencerOnly }
        val groupByXmlIdx = HashMap<Int, Int>() // xmlIndex -> compact SamplerGroup index
        val samplerGroups = ArrayList<SamplerGroup>()
        val keyswitchLabels = LinkedHashMap<Int, String>()

        // Calculate RR cycle lengths across groups sharing RR mode
        val maxRrPos = activeGroups.maxOfOrNull { it.rrPosition } ?: 0

        if (activeGroups.isEmpty()) {
            samplerGroups.add(SamplerGroup.DEFAULT)
            groupByXmlIdx[0] = 0
        } else {
            for (g in activeGroups) {
                val compactIdx = samplerGroups.size
                groupByXmlIdx[g.xmlIndex] = compactIdx

                val nameLow = g.name.lowercase(Locale.ROOT)
                val role = when {
                    g.releaseTrigger || nameLow.contains("release") || Regex("""\brel\b""").containsMatchIn(nameLow) ->
                        SamplerGroupRole.RELEASE
                    g.keyswitchLo in 0..127 -> SamplerGroupRole.KEYSWITCH_ARTICULATION
                    else -> SamplerGroupRole.SUSTAIN
                }

                if (g.keyswitchLo in 0..127) {
                    keyswitchLabels.putIfAbsent(g.keyswitchLo, g.name)
                }

                val chokeId = if (g.voiceGroup >= 0) (g.voiceGroup + 1) else 0
                val rrLen = if (g.rrMode != RoundRobinMode.NONE && maxRrPos > 1) maxRrPos else 0

                samplerGroups.add(
                    SamplerGroup(
                        index = compactIdx,
                        name = g.name,
                        role = role,
                        groupId = chokeId,
                        offByGroup = chokeId,
                        offMode = OffMode.FAST,
                        roundRobinLength = rrLen,
                        roundRobinMode = g.rrMode,
                        keyswitchLo = g.keyswitchLo,
                        keyswitchHi = g.keyswitchHi,
                        keyswitchKey = g.keyswitchLo,
                        volumeLinear = 1.0f, // combined accurately per-zone below
                        pan = 0f,
                        muted = g.muted,
                        solo = g.soloed
                    )
                )
            }
        }

        val isK3PlusAdditiveTune = !isKontakt1 && prog.version >= 0.8f
        val progPanNorm = normalizeKontaktPan(prog.panRaw, isKontakt1)
        val progTuneRatio = if (prog.hasTuneRaw) {
            if (isK3PlusAdditiveTune) 2.0.pow(prog.tuneRaw.toDouble()) else prog.tuneRaw.toDouble().coerceAtLeast(0.05)
        } else 1.0

        val regions = ArrayList<SamplerRegion>(prog.zones.size)
        for (i in prog.zones.indices) {
            val z = prog.zones[i]
            val src = zoneSources[i] ?: continue
            val buf = decodedBuffers[src.cacheKey] ?: continue

            val parsedGroup = activeGroups.firstOrNull { it.xmlIndex == z.groupIdx }
                ?: if (prog.groups.any { it.xmlIndex == z.groupIdx && it.sequencerOnly }) continue else null
            val gIdx = groupByXmlIdx[z.groupIdx] ?: 0

            val loKey = maxOf(minOf(z.lowKey, z.highKey), prog.clipLowKey).coerceIn(0, 127)
            val hiKey = minOf(maxOf(z.lowKey, z.highKey), prog.clipHighKey).coerceIn(loKey, 127)
            val rootKey = z.rootKey.coerceIn(0, 127)
            val loVel = minOf(z.lowVelocity, z.highVelocity).coerceIn(0, 127)
            val hiVel = maxOf(z.lowVelocity, z.highVelocity).coerceIn(loVel, 127)

            // Combined volume: linear multiplication -> Kontakt 6 dB/doubling conversion (KONTAKT_SPEC.md §3.2.3)
            val gVol = parsedGroup?.volumeLinear ?: 1f
            val combinedLinear = (z.volumeLinear * gVol * prog.volumeLinear).toDouble()
            val db = if (combinedLinear <= 1e-6) -96.0 else maxOf(-96.0, 6.0 * (ln(combinedLinear) / ln(2.0)))
            val attenLinear = 10.0.pow(db / 20.0).toFloat().coerceIn(0f, 4f)

            // Combined pan
            val gPanNorm = if (parsedGroup != null) normalizeKontaktPan(parsedGroup.panRaw, isKontakt1) else 0f
            val zPanNorm = normalizeKontaktPan(z.panRaw, isKontakt1)
            val finalPan = (zPanNorm + gPanNorm + progPanNorm).coerceIn(-1f, 1f)

            // Combined tuning (zoneTune always ratio; K3-4.1 groupTune/progTune additive octaves!)
            val gTuneRatio = if (parsedGroup != null && parsedGroup.hasTuneRaw) {
                if (isK3PlusAdditiveTune) 2.0.pow(parsedGroup.tuneRaw.toDouble())
                else parsedGroup.tuneRaw.toDouble().coerceAtLeast(0.05)
            } else 1.0
            val totalRatio = z.tuneRatio.toDouble().coerceAtLeast(0.05) * gTuneRatio * progTuneRatio
            val totalSt = 12.0 * (ln(totalRatio) / ln(2.0)) + prog.transpose
            val totalCents = (totalSt * 100.0).toFloat()
            val coarse = (totalCents / 100f).toInt()
            val fine = totalCents - coarse * 100f

            // Sample bounds (KONTAKT_SPEC.md §3.2.3: sampleEnd > 0 absolute, == 0 end, < 0 offset from end)
            val totalFrames = buf.frameCount.coerceAtLeast(1)
            val startOff = z.sampleStart.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
            val endOff = when {
                z.sampleEnd > 0 -> z.sampleEnd.coerceIn(startOff + 1, totalFrames)
                z.sampleEnd < 0 -> (totalFrames + z.sampleEnd).coerceIn(startOff + 1, totalFrames)
                else -> totalFrames
            }

            // Loops & One-Shot
            var loopMode = if (parsedGroup?.noteOffLessMode == true) SampleLoopMode.ONE_SHOT else SampleLoopMode.NO_LOOP
            var loopStart = startOff
            var loopEnd = endOff
            var loopXfade = 0
            val firstLoop = z.loops.firstOrNull()
            if (firstLoop != null) {
                when (firstLoop.mode) {
                    "oneshot" -> loopMode = SampleLoopMode.ONE_SHOT
                    "until_end", "until_release" -> {
                        val lS = firstLoop.start.coerceIn(startOff, (endOff - 1).coerceAtLeast(startOff))
                        val lE = (lS + firstLoop.length).coerceIn(lS, endOff)
                        if (lE > lS + 16) {
                            loopMode = if (firstLoop.mode == "until_release") SampleLoopMode.LOOP_SUSTAIN else SampleLoopMode.LOOP_CONTINUOUS
                            loopStart = lS
                            loopEnd = lE
                            loopXfade = firstLoop.xfadeLength.coerceAtLeast(0)
                        }
                    }
                }
            } else if (buf.embeddedLoopStart in startOff until endOff && buf.embeddedLoopEnd > buf.embeddedLoopStart + 16) {
                loopStart = buf.embeddedLoopStart
                loopEnd = buf.embeddedLoopEnd.coerceAtMost(endOff)
                if (loopMode == SampleLoopMode.NO_LOOP) loopMode = SampleLoopMode.LOOP_CONTINUOUS
            }

            val keyXfade = buildEdgeCrossfade(loKey, hiKey, z.fadeLowKey, z.fadeHighKey)
            val velXfade = buildEdgeCrossfade(loVel, hiVel, z.fadeLowVel, z.fadeHighVel)

            val chokeId = if (parsedGroup != null && parsedGroup.voiceGroup >= 0) (parsedGroup.voiceGroup + 1) else 0
            val rrLen = if (parsedGroup != null && parsedGroup.rrMode != RoundRobinMode.NONE && maxRrPos > 1) maxRrPos else 0
            val rrPos = if (rrLen > 1) parsedGroup!!.rrPosition.coerceIn(1, rrLen) else 0

            val filter = parsedGroup?.filter
            regions.add(
                SamplerRegion(
                    groupIndex = gIdx,
                    loKey = loKey,
                    hiKey = hiKey,
                    rootKey = rootKey,
                    loVel = loVel,
                    hiVel = hiVel,
                    triggerMode = if (parsedGroup?.releaseTrigger == true) TriggerMode.RELEASE else TriggerMode.ATTACK,
                    seqLength = rrLen,
                    seqPosition = rrPos,
                    swLoKey = parsedGroup?.keyswitchLo ?: -1,
                    swHiKey = parsedGroup?.keyswitchHi ?: -1,
                    swLast = parsedGroup?.keyswitchLo ?: -1,
                    velCrossfade = velXfade,
                    keyCrossfade = keyXfade,
                    coarseTune = coarse,
                    fineTuneCents = fine,
                    scaleTuning = if (parsedGroup?.keyTracking == false) 0f else 100f,
                    buffer = buf,
                    startOffset = startOff,
                    endOffset = endOff,
                    loopStart = loopStart,
                    loopEnd = loopEnd,
                    loopMode = loopMode,
                    loopCrossfadeSamples = loopXfade,
                    direction = if (parsedGroup?.reverse == true) SampleDirection.REVERSE else SampleDirection.FORWARD,
                    attenuationLinear = attenLinear,
                    pan = finalPan,
                    ampVelTrack = parsedGroup?.ampVelTrack ?: 1.0f,
                    ampEnv = parsedGroup?.ampEnv ?: EnvelopeSpec.DEFAULT_AMP,
                    modEnv = parsedGroup?.modEnv ?: EnvelopeSpec.DEFAULT_MOD,
                    modEnvToFilterCents = parsedGroup?.modEnvToFilterCents ?: 0f,
                    modEnvToPitchCents = parsedGroup?.modEnvToPitchCents ?: 0f,
                    filterType = filter?.type ?: SamplerFilterType.LP_2P,
                    filterCutoffHz = filter?.cutoffHz ?: 20000f,
                    filterResonanceQ = filter?.resonanceQ ?: 0.707f,
                    modLfo = parsedGroup?.modLfo ?: LfoSpec.INACTIVE,
                    vibLfo = parsedGroup?.vibLfo ?: LfoSpec.INACTIVE,
                    groupId = chokeId,
                    offByGroup = chokeId,
                    offMode = OffMode.FAST,
                    modRoutes = parsedGroup?.modRoutes?.toTypedArray() ?: SamplerRegion.EMPTY_MOD_ROUTES
                )
            )
        }

        if (regions.isEmpty()) return null

        val meta = SamplerInstrumentMetadata(
            name = prog.displayName,
            category = "Kontakt",
            creator = prog.author.ifBlank { headerAuthor.ifBlank { "Native Instruments" } },
            description = prog.credits
        )

        val built = SamplerInstrument.build(
            libraryPath = libraryPath,
            bank = bank,
            preset = preset,
            presetName = prog.displayName,
            formatTag = "NKI",
            groups = samplerGroups.toTypedArray(),
            regions = regions.toTypedArray(),
            keyswitchLabels = keyswitchLabels,
            metadata = meta
        )
        return KontaktGroupAnalyzer.analyzeAndApply(built)
    }

    // =========================================================================
    // FILTER & ENVELOPE FORMULA HELPERS (KONTAKT_SPEC.md §3.2.5–3.2.6)
    // =========================================================================

    internal fun denormalizeKontaktCutoffHz(filterTypeName: String, normalizedCutoff: Float): Float {
        val c = normalizedCutoff.coerceIn(0f, 1f).toDouble()
        val low = filterTypeName.lowercase(Locale.ROOT)
        if (low == "pro52" || low == "ladder") {
            val note = 20.0 + 100.0 * c
            return (440.0 * 2.0.pow((note - 69.0) / 12.0)).toFloat().coerceIn(20f, 22000f)
        }
        val table = if (low.startsWith("lp")) LP_CUTOFF_TABLE else OTHER_CUTOFF_TABLE
        val pos = c * 10.0
        val idx = pos.toInt().coerceIn(0, 9)
        val frac = (pos - idx).coerceIn(0.0, 1.0)
        val lo = table[idx]
        val hi = table[idx + 1]
        return (lo * (hi / lo).pow(frac)).toFloat().coerceIn(20f, 22000f)
    }

    private fun buildKontaktFilter(rawType: String, params: Map<String, String>, effectIdx: Int): ParsedFilter? {
        val t = rawType.trim().lowercase(Locale.ROOT)
        if (t.isEmpty()) return null
        val mapped = when {
            t == "pro52" || t == "ladder" -> SamplerFilterType.LP_4P
            t.startsWith("lp") && t.endsWith("pole") -> {
                val poles = t.removePrefix("lp").removeSuffix("pole").toIntOrNull() ?: 2
                if (poles >= 4) SamplerFilterType.LP_4P else SamplerFilterType.LP_2P
            }
            t.startsWith("hp") && t.endsWith("pole") -> SamplerFilterType.HP_2P
            t.startsWith("bp") && t.endsWith("pole") -> SamplerFilterType.BP_2P
            t.startsWith("br") && t.endsWith("pole") -> SamplerFilterType.NOTCH
            else -> return null
        }
        val cutNorm = params["cutoff"]?.toFloatOrNull() ?: 1.0f
        val resNorm = params["resonance"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
        val cutoffHz = denormalizeKontaktCutoffHz(t, cutNorm)
        val q = (0.707f + resNorm * 8.0f).coerceIn(0.5f, 10f)
        return ParsedFilter(mapped, cutoffHz, q, effectIdx)
    }

    private fun parseKontaktEnvelope(envType: String, p: Map<String, String>): EnvelopeSpec {
        if (envType == "dbd") {
            val d1 = (p["decay1"]?.toFloatOrNull() ?: 100f) / 1000f
            val brk = p["break"]?.toFloatOrNull() ?: 0f
            val d2 = (p["decay2"]?.toFloatOrNull() ?: 100f) / 1000f
            val totalDecay = (if (brk == 0f) d1 else d1 + d2).coerceIn(0.004f, 30f)
            return EnvelopeSpec(attackSec = 0.002f, decaySec = totalDecay, sustainLevel = 0f, releaseSec = 0.1f)
        }
        val atk = ((p["attack"]?.toFloatOrNull() ?: 2f) / 1000f).coerceIn(0.001f, 20f)
        val hold = ((p["hold"]?.toFloatOrNull() ?: 0f) / 1000f).coerceIn(0f, 15f)
        val dec = ((p["decay"]?.toFloatOrNull() ?: 250f) / 1000f).coerceIn(0.004f, 30f)
        val sus = if (envType == "ahd") 0f else (p["sustain"]?.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)
        val rel = ((p["release"]?.toFloatOrNull() ?: 300f) / 1000f).coerceIn(0.004f, 30f)
        return EnvelopeSpec(
            attackSec = atk,
            holdSec = hold,
            decaySec = dec,
            sustainLevel = sus,
            releaseSec = rel
        )
    }

    private fun normalizeKontaktPan(raw: Float, isKontakt1: Boolean): Float =
        if (isKontakt1) ((raw - 0.5f) / 0.5f).coerceIn(-1f, 1f) else raw.coerceIn(-1f, 1f)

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

    // =========================================================================
    // ENDIAN BINARY READERS & XML FACTORY
    // =========================================================================

    private fun createPullParser(): XmlPullParser = try {
        Xml.newPullParser()
    } catch (_: Throwable) {
        XmlPullParserFactory.newInstance().newPullParser()
    }

    private fun readUInt32(b: ByteArray, o: Int, bigEndian: Boolean): Long {
        val i = if (bigEndian) {
            ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
                ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
        } else {
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
        }
        return i.toLong() and 0xFFFFFFFFL
    }

    private fun readUInt16Raf(raf: RandomAccessFile, bigEndian: Boolean): Int {
        val b0 = raf.read() and 0xFF
        val b1 = raf.read() and 0xFF
        return if (bigEndian) (b0 shl 8) or b1 else b0 or (b1 shl 8)
    }

    private fun readInt16Raf(raf: RandomAccessFile, bigEndian: Boolean): Int =
        readUInt16Raf(raf, bigEndian).toShort().toInt()

    private fun readUInt32Raf(raf: RandomAccessFile, bigEndian: Boolean): Long {
        val b = ByteArray(4)
        raf.readFully(b)
        return readUInt32(b, 0, bigEndian)
    }

    private fun readUInt64Raf(raf: RandomAccessFile, bigEndian: Boolean): Long {
        val b = ByteArray(8)
        raf.readFully(b)
        var r = 0L
        if (bigEndian) {
            for (i in 0 until 8) r = (r shl 8) or (b[i].toLong() and 0xFFL)
        } else {
            for (i in 7 downTo 0) r = (r shl 8) or (b[i].toLong() and 0xFFL)
        }
        return r
    }
}
