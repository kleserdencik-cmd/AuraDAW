package com.example.plugins.sampler.kontakt

import android.content.Context
import android.net.Uri
import com.example.plugins.sampler.CrossfadeRange
import com.example.plugins.sampler.DfdSampleSource
import com.example.plugins.sampler.EnvelopeSpec
import com.example.plugins.sampler.LfoSpec
import com.example.plugins.sampler.ModDestination
import com.example.plugins.sampler.ModRoute
import com.example.plugins.sampler.ModSource
import com.example.plugins.sampler.MultisampleLoader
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
import com.example.plugins.sampler.WavSampleDecoder
import com.example.plugins.sampler.XfadeCurve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin FastLZ Level 1 & Level 2 codec per `KONTAKT_SPEC.md` §3.1.3.
 * Strictly bounds-checked so encrypted or corrupted streams return `null` instead of throwing OOM/AIOOBE.
 */
object FastLzCodec {
    private const val MAX_DISTANCE_LZ1 = 8192
    private const val MAX_DISTANCE_LZ2 = 8191
    private const val MAX_FAR_DISTANCE_LZ2 = 65535 + MAX_DISTANCE_LZ2 - 1
    private const val MAX_COPY = 32
    private const val MAX_LEN = 264
    private const val MAX_OUTPUT_BYTES = 64 * 1024 * 1024

    fun detectLevel(compressed: ByteArray): Int {
        if (compressed.isEmpty()) return 0
        return ((compressed[0].toInt() and 0xFF) ushr 5) + 1
    }

    /**
     * Decompresses a FastLZ Level 1 or Level 2 block into at most [expectedOutputSize] bytes.
     * Returns `null` if the block is malformed, truncated, or uses an invalid level (e.g. encrypted DRM payload).
     */
    fun uncompress(compressed: ByteArray, expectedOutputSize: Int): ByteArray? {
        if (compressed.isEmpty() || expectedOutputSize <= 0 || expectedOutputSize > MAX_OUTPUT_BYTES) {
            return null
        }
        val level = detectLevel(compressed)
        if (level != 1 && level != 2) return null

        val out = ByteArray(expectedOutputSize)
        var ip = 0
        var op = 0
        var ctrl = compressed[ip++].toInt() and 31
        var loop = true

        while (loop) {
            var ref = op
            var len = ctrl ushr 5
            var ofs = (ctrl and 31) shl 8

            if (ctrl >= 32) {
                len -= 1
                ref -= ofs

                if (len == 6) {
                    if (level == 1) {
                        if (ip >= compressed.size) return null
                        len += compressed[ip++].toInt() and 0xFF
                    } else {
                        var code: Int
                        do {
                            if (ip >= compressed.size) return null
                            code = compressed[ip++].toInt() and 0xFF
                            len += code
                            if (len > expectedOutputSize) return null
                        } while (code == 255)
                    }
                }

                if (level == 1) {
                    if (ip >= compressed.size) return null
                    ref -= compressed[ip++].toInt() and 0xFF
                } else {
                    if (ip >= compressed.size) return null
                    val code = compressed[ip++].toInt() and 0xFF
                    ref -= code
                    if (code == 255 && ofs == (31 shl 8)) {
                        if (ip + 2 > compressed.size) return null
                        val hi = compressed[ip++].toInt() and 0xFF
                        val lo = compressed[ip++].toInt() and 0xFF
                        ofs = (hi shl 8) or lo
                        ref = op - ofs - MAX_DISTANCE_LZ2
                    }
                }

                val totalCopy = len + 3
                if (totalCopy <= 0 || op + totalCopy > out.size || ref - 1 < 0) {
                    return null
                }

                if (ip < compressed.size && op + totalCopy < out.size) {
                    ctrl = compressed[ip++].toInt() and 0xFF
                } else {
                    loop = false
                }

                if (ref == op) {
                    val b = out[ref - 1]
                    for (i in 0 until totalCopy) {
                        out[op++] = b
                    }
                } else {
                    var src = ref - 1
                    for (i in 0 until totalCopy) {
                        out[op++] = out[src++]
                    }
                }
            } else {
                val litLen = ctrl + 1
                if (op + litLen > out.size || ip + litLen > compressed.size) {
                    return null
                }
                System.arraycopy(compressed, ip, out, op, litLen)
                ip += litLen
                op += litLen

                loop = ip < compressed.size && op < out.size
                if (loop) {
                    ctrl = compressed[ip++].toInt() and 0xFF
                }
            }
        }

        return if (op == out.size) out else out.copyOf(op)
    }

    /**
     * Pure-Kotlin FastLZ Level 1/2 compressor (used for self-contained round-trip unit tests).
     */
    internal fun compress(data: ByteArray, level: Int = if (data.size < 65536) 1 else 2): ByteArray {
        if (data.isEmpty()) return ByteArray(0)
        val useLevel2 = level == 2
        val maxDist = if (useLevel2) MAX_FAR_DISTANCE_LZ2 else MAX_DISTANCE_LZ1
        val out = ByteArrayOutputStream(data.size + (data.size / 16) + 32)
        val litBuf = ByteArray(MAX_COPY)
        var litCount = 0

        fun flushLiterals() {
            if (litCount <= 0) return
            out.write(litCount - 1)
            out.write(litBuf, 0, litCount)
            litCount = 0
        }

        val htab = IntArray(1 shl 13) { -1 }
        fun hashAt(pos: Int): Int {
            val v = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16)
            return ((v * 2654435761L).toInt() ushr 19) and ((1 shl 13) - 1)
        }

        var ip = 0
        val ipLimit = data.size - 12
        // Always emit at least 1 leading literal byte so byte 0 carries the FastLZ level bits cleanly.
        litBuf[litCount++] = data[ip++]

        while (ip < ipLimit) {
            val h = hashAt(ip)
            val ref = htab[h]
            htab[h] = ip
            val dist = if (ref >= 0) ip - ref else 0

            val canMatch = ref >= 0 && dist in 1 until maxDist &&
                data[ref] == data[ip] && data[ref + 1] == data[ip + 1] && data[ref + 2] == data[ip + 2]

            if (!canMatch) {
                litBuf[litCount++] = data[ip++]
                if (litCount == MAX_COPY) flushLiterals()
                continue
            }

            // Compute match length
            var matchLen = 3
            val maxPossible = minOf(data.size - ip, if (useLevel2) 4096 else MAX_LEN)
            while (matchLen < maxPossible && data[ref + matchLen] == data[ip + matchLen]) {
                matchLen++
            }
            if (useLevel2 && dist >= MAX_DISTANCE_LZ2 && matchLen < 5) {
                litBuf[litCount++] = data[ip++]
                if (litCount == MAX_COPY) flushLiterals()
                continue
            }

            flushLiterals()
            val lenCode = matchLen - 2
            val dMinus1 = dist - 1

            if (!useLevel2) {
                if (lenCode < 7) {
                    out.write((lenCode shl 5) or (dMinus1 ushr 8))
                    out.write(dMinus1 and 0xFF)
                } else {
                    out.write((7 shl 5) or (dMinus1 ushr 8))
                    out.write((lenCode - 7).coerceIn(0, 255))
                    out.write(dMinus1 and 0xFF)
                }
            } else {
                if (dist < MAX_DISTANCE_LZ2) {
                    if (lenCode < 7) {
                        out.write((lenCode shl 5) or (dMinus1 ushr 8))
                        out.write(dMinus1 and 0xFF)
                    } else {
                        out.write((7 shl 5) or (dMinus1 ushr 8))
                        var rem = lenCode - 7
                        while (rem >= 255) {
                            out.write(255)
                            rem -= 255
                        }
                        out.write(rem)
                        out.write(dMinus1 and 0xFF)
                    }
                } else {
                    val farOfs = dist - MAX_DISTANCE_LZ2
                    if (lenCode < 7) {
                        out.write((lenCode shl 5) or 31)
                        out.write(255)
                    } else {
                        out.write((7 shl 5) or 31)
                        var rem = lenCode - 7
                        while (rem >= 255) {
                            out.write(255)
                            rem -= 255
                        }
                        out.write(rem)
                        out.write(255)
                    }
                    out.write((farOfs ushr 8) and 0xFF)
                    out.write(farOfs and 0xFF)
                }
            }
            ip += matchLen
        }

        while (ip < data.size) {
            litBuf[litCount++] = data[ip++]
            if (litCount == MAX_COPY) flushLiterals()
        }
        flushLiterals()

        val bytes = out.toByteArray()
        if (useLevel2 && bytes.isNotEmpty()) {
            bytes[0] = (bytes[0].toInt() or (1 shl 5)).toByte()
        }
        return bytes
    }
}

/**
 * Complete pure-Kotlin binary parser for **Native Instruments Kontakt 4.2 – 8**
 * (`.nki`, `.nkm`, NI Container `"hsin"`, Kontakt 4.2 FastLZ binary, and unencrypted
 * Kontakt 5–8 monoliths `"/\ NI FC MTD  /\"`) strictly following `KONTAKT_SPEC.md`.
 *
 * Connected to [KontaktLoader] via [KontaktModernParser].
 */
object KontaktModernParserImpl : KontaktModernParser {

    private const val MAX_PRESET_BLOB_BYTES = 64 * 1024 * 1024
    private const val MAX_CHUNK_DEPTH = 32
    private const val MAX_MONOLITH_FILES = 65536
    private const val MAX_ARRAY_ELEMENTS = 131072
    private const val MAX_SLOTS = 64

    // NI Container chunk type IDs (KONTAKT_SPEC.md §2.2 & §3.1.1)
    private const val NI_CHUNK_TERMINATOR = 1
    private const val NI_CHUNK_AUTHORING_APP = 101
    private const val NI_CHUNK_AUTHORIZATION = 106
    private const val NI_CHUNK_SOUNDINFO_ITEM = 108
    private const val NI_CHUNK_PRESET_CHUNK_ITEM = 109
    private const val NI_CHUNK_SUB_TREE_ITEM = 115
    private const val NI_APP_KONTAKT = 1

    // KontaktPresetChunk IDs (KONTAKT_SPEC.md §3.3.1)
    private const val CHUNK_BANK = 0x03
    private const val CHUNK_GROUP = 0x04
    private const val CHUNK_PAR_SCRIPT = 0x06
    private const val CHUNK_PAR_FX_SEND_LEVELS = 0x17
    private const val CHUNK_PAR_MOD_BASE = 0x22
    private const val CHUNK_PAR_FX = 0x25
    private const val CHUNK_PROGRAM = 0x28
    private const val CHUNK_PROGRAM_CONTAINER = 0x29
    private const val CHUNK_VOICE_GROUPS = 0x32
    private const val CHUNK_GROUP_LIST = 0x33
    private const val CHUNK_ZONE_LIST = 0x34
    private const val CHUNK_PROGRAM_LIST = 0x36
    private const val CHUNK_SLOT_LIST = 0x37
    private const val CHUNK_START_CRIT_LIST = 0x38
    private const val CHUNK_LOOP_ARRAY = 0x39
    private const val CHUNK_PARAMETER_ARRAY_8 = 0x3A
    private const val CHUNK_PARAMETER_ARRAY_16 = 0x3B
    private const val CHUNK_PARAMETER_ARRAY_32 = 0x3C
    private const val CHUNK_FILENAME_LIST = 0x3D
    private const val CHUNK_PAR_INTERNAL_MOD = 0x41
    private const val CHUNK_PAR_EXTERNAL_MOD = 0x42
    private const val CHUNK_INSERT_BUS = 0x45
    private const val CHUNK_SAVE_SETTINGS = 0x47
    private const val CHUNK_FILENAME_LIST_EX = 0x4B
    private const val CHUNK_MULTI_CONFIGURATION = 0x4C
    private const val CHUNK_QUICK_BROWSE_DATA = 0x4E

    private const val FIXED_ARRAY_K8_VERSION = 0x13
    private const val START_CRIT_SIZE = 34
    private const val START_CRIT_VERSION = 0x70
    private const val START_MODE_RR = 3
    private const val START_MODE_RANDOM = 4
    private const val START_MODE_KEY = 1

    private const val K5_MONOLITH_MTD = "/\\ NI FC MTD  /\\"
    private const val K5_MONOLITH_TOC = "/\\ NI FC TOC  /\\"

    // Filter parameter table (KONTAKT_SPEC.md §3.3.5 / Group.java)
    private data class FilterDef(
        val legacyName: String?,
        val type: SamplerFilterType,
        val noteOffset: Double,
        val noteRange: Double
    )

    private val FILTER_TABLE: Map<Int, FilterDef> = hashMapOf(
        // Legacy filters
        2 to FilterDef("lp1pole", SamplerFilterType.LP_2P, 0.0, 0.0),
        3 to FilterDef("hp1pole", SamplerFilterType.HP_2P, 0.0, 0.0),
        4 to FilterDef("bp2pole", SamplerFilterType.BP_2P, 0.0, 0.0),
        6 to FilterDef("lp2pole", SamplerFilterType.LP_2P, 0.0, 0.0),
        7 to FilterDef("hp2pole", SamplerFilterType.HP_2P, 0.0, 0.0),
        8 to FilterDef("lp4pole", SamplerFilterType.LP_4P, 0.0, 0.0),
        9 to FilterDef("hp4pole", SamplerFilterType.HP_2P, 0.0, 0.0),
        10 to FilterDef("bp4pole", SamplerFilterType.BP_2P, 0.0, 0.0),
        11 to FilterDef("br4pole", SamplerFilterType.NOTCH, 0.0, 0.0),
        12 to FilterDef("lp6pole", SamplerFilterType.LP_4P, 0.0, 0.0),
        16 to FilterDef("pro52", SamplerFilterType.LP_4P, 20.0, 100.0),
        17 to FilterDef("ladder", SamplerFilterType.LP_4P, 20.0, 100.0),
        // Ladder filters (MIDI note = 20 + 115 * cutoff)
        30 to FilterDef(null, SamplerFilterType.LP_2P, 20.0, 115.0),
        31 to FilterDef(null, SamplerFilterType.LP_2P, 20.0, 115.0),
        32 to FilterDef(null, SamplerFilterType.LP_4P, 20.0, 115.0),
        33 to FilterDef(null, SamplerFilterType.LP_4P, 20.0, 115.0),
        34 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        35 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        36 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        37 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        38 to FilterDef(null, SamplerFilterType.BP_2P, 20.0, 115.0),
        39 to FilterDef(null, SamplerFilterType.BP_2P, 20.0, 115.0),
        41 to FilterDef(null, SamplerFilterType.NOTCH, 20.0, 115.0),
        // SV filters (MIDI note = 20 + 115 * cutoff)
        50 to FilterDef(null, SamplerFilterType.LP_2P, 20.0, 115.0),
        51 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        52 to FilterDef(null, SamplerFilterType.LP_2P, 20.0, 115.0),
        53 to FilterDef(null, SamplerFilterType.BP_2P, 20.0, 115.0),
        54 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        55 to FilterDef(null, SamplerFilterType.LP_4P, 20.0, 115.0),
        56 to FilterDef(null, SamplerFilterType.BP_2P, 20.0, 115.0),
        57 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        58 to FilterDef(null, SamplerFilterType.NOTCH, 20.0, 115.0),
        59 to FilterDef(null, SamplerFilterType.LP_4P, 20.0, 115.0),
        60 to FilterDef(null, SamplerFilterType.BP_2P, 20.0, 115.0),
        61 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 115.0),
        62 to FilterDef(null, SamplerFilterType.NOTCH, 20.0, 115.0),
        // Daft filters (MIDI note = 20 + 125 * cutoff)
        70 to FilterDef(null, SamplerFilterType.LP_2P, 20.0, 125.0),
        71 to FilterDef(null, SamplerFilterType.HP_2P, 20.0, 125.0),
        // AR filters (MIDI note = 145 * cutoff)
        100 to FilterDef(null, SamplerFilterType.LP_2P, 0.0, 145.0),
        101 to FilterDef(null, SamplerFilterType.BP_2P, 0.0, 145.0),
        102 to FilterDef(null, SamplerFilterType.HP_2P, 0.0, 145.0),
        103 to FilterDef(null, SamplerFilterType.LP_4P, 0.0, 145.0),
        104 to FilterDef(null, SamplerFilterType.BP_2P, 0.0, 145.0),
        105 to FilterDef(null, SamplerFilterType.HP_2P, 0.0, 145.0),
        106 to FilterDef(null, SamplerFilterType.LP_4P, 0.0, 145.0),
        107 to FilterDef(null, SamplerFilterType.BP_2P, 0.0, 145.0),
        108 to FilterDef(null, SamplerFilterType.HP_2P, 0.0, 145.0)
    )

    override fun canHandle(detection: KontaktDetectionResult): Boolean = detection.isModernBinary

    override fun listPresets(file: File, detection: KontaktDetectionResult): List<SamplerPresetRef> {
        val extracted = extractContainer(file, detection)
        if (extracted.errorMessage != null || extracted.programs.isEmpty()) {
            return if (extracted.isEncryptedDrm) {
                emptyList()
            } else {
                listOf(SamplerPresetRef(0, 0, file.nameWithoutExtension, file.absolutePath))
            }
        }
        return extracted.programs.mapIndexed { idx, prog ->
            val name = prog.name.takeIf { it.isNotBlank() }
                ?: if (extracted.programs.size == 1) file.nameWithoutExtension else "Slot ${prog.slotIndex + 1}"
            SamplerPresetRef(
                bank = 0,
                preset = idx.coerceAtMost(127),
                name = name,
                sfzFilePath = file.absolutePath
            )
        }
    }

    override fun loadInstrument(
        file: File,
        detection: KontaktDetectionResult,
        bank: Int,
        preset: Int,
        preloadFrames: Int,
        safContext: Context?,
        safTreeUri: Uri?,
        onProgress: ((Float, String) -> Unit)?
    ): KontaktLoadResult {
        onProgress?.invoke(0.05f, "Разбор контейнера ${detection.versionLabel}…")
        val extracted = extractContainer(file, detection)
        if (extracted.errorMessage != null) {
            return KontaktLoadResult(errorMessage = extracted.errorMessage)
        }
        if (extracted.programs.isEmpty()) {
            return KontaktLoadResult(errorMessage = "В файле Kontakt не найдено ни одного инструмента (Program).")
        }

        val chosenIdx = preset.coerceIn(0, extracted.programs.lastIndex)
        val program = extracted.programs[chosenIdx]
        if (program.zones.isEmpty()) {
            return KontaktLoadResult(errorMessage = "Инструмент «${program.name.ifBlank { file.nameWithoutExtension }}» не содержит зон (Zones).")
        }

        onProgress?.invoke(0.18f, "Индексация сэмплов…")

        // Build sample lookup resolver (monolith zero-copy TOC + external folder + SAF)
        val resolver = KontaktSampleResolver(
            baseDir = file.parentFile,
            monolithEntries = extracted.monolithSamples,
            safContext = safContext,
            safTreeUri = safTreeUri
        )

        // Resolve each zone's filenameId -> KontaktSampleSource
        val zoneSources = arrayOfNulls<KontaktSampleSource>(program.zones.size)
        val uniqueSources = LinkedHashMap<String, KontaktSampleSource>()
        var missingZones = 0

        for (zi in program.zones.indices) {
            val z = program.zones[zi]
            val rawPath = extracted.sampleFiles.getOrNull(z.filenameId)
                ?: extracted.specialFiles.getOrNull(z.filenameId)
            if (rawPath.isNullOrBlank()) {
                missingZones++
                continue
            }
            val src = resolver.resolve(rawPath)
            if (src != null) {
                zoneSources[zi] = src
                uniqueSources.putIfAbsent(src.cacheKey, src)
            } else {
                missingZones++
            }
        }

        if (uniqueSources.isEmpty()) {
            val examplePath = program.zones.firstOrNull()?.let { extracted.sampleFiles.getOrNull(it.filenameId) }
            val hint = if (!examplePath.isNullOrBlank()) " (например: ${examplePath.substringAfterLast('/')})" else ""
            return KontaktLoadResult(
                missingZoneCount = missingZones,
                errorMessage = "Не найдены аудиосэмплы инструмента$hint. Импортируйте папку с NKI + Samples или монолитный .nki."
            )
        }

        // Decode unique samples in parallel (bounded to 3 threads to protect Android RAM)
        val decodedBuffers = ConcurrentHashMap<String, SampleBuffer>(uniqueSources.size)
        val totalUnique = uniqueSources.size
        val doneCount = AtomicInteger(0)
        val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)

        runBlocking {
            uniqueSources.entries.map { (cacheKey, src) ->
                async(decodeDispatcher) {
                    val sampleCacheKey = "nki:${file.absolutePath}:$cacheKey:p$preloadFrames"
                    val buf = SamplerSampleCache.getOrLoad(sampleCacheKey) {
                        KontaktSampleResolver.decodeSource(src, preloadFrames)
                    }
                    if (buf != null) {
                        decodedBuffers[cacheKey] = buf
                    }
                    val done = doneCount.incrementAndGet()
                    val pct = 0.22f + 0.68f * (done.toFloat() / totalUnique.coerceAtLeast(1).toFloat())
                    onProgress?.invoke(pct, "Сэмплы: $done / $totalUnique")
                }
            }.awaitAll()
        }

        onProgress?.invoke(0.92f, "Сборка групп и анализ ролей…")

        val built = buildSamplerInstrument(
            libraryPath = file.absolutePath,
            bank = bank,
            preset = chosenIdx,
            fileFallbackName = file.nameWithoutExtension,
            program = program,
            extracted = extracted,
            zoneSources = zoneSources,
            decodedBuffers = decodedBuffers
        ) ?: return KontaktLoadResult(
            missingZoneCount = missingZones,
            errorMessage = "Не удалось декодировать аудиоданные сэмплов (проверьте формат .ncw/.wav/.aif)."
        )

        // Automatically classify group roles (RELEASE, MIC_LAYER, LEGATO_INTERVAL, SUSTAIN)
        // and detect simultaneous overlapping layer traps!
        val analyzed = KontaktGroupAnalyzer.analyzeAndApply(built)
        onProgress?.invoke(1.0f, "Готово")

        val warning = if (missingZones > 0) {
            "Загружено с предупреждением: не найдено $missingZones из ${program.zones.size} сэмплов."
        } else {
            null
        }
        return KontaktLoadResult(
            instrument = analyzed,
            missingZoneCount = missingZones,
            warningMessage = warning
        )
    }

    // =========================================================================
    // CONTAINER EXTRACTION (K4.2 / K5-8 NI CONTAINER / K5-8 MONOLITH)
    // =========================================================================

    private data class ExtractedModernContainer(
        val programs: List<ParsedProgram> = emptyList(),
        val sampleFiles: List<String> = emptyList(),
        val specialFiles: List<String> = emptyList(),
        val monolithSamples: Map<String, KontaktSampleSource.MonolithSlice> = emptyMap(),
        val soundInfoName: String = "",
        val soundInfoAuthor: String = "",
        val soundInfoDescription: String = "",
        val bankName: String = "",
        val isEncryptedDrm: Boolean = false,
        val errorMessage: String? = null
    )

    private fun extractContainer(file: File, detection: KontaktDetectionResult): ExtractedModernContainer {
        return try {
            when {
                detection.kind == KontaktFormatKind.KONTAKT_5_TO_8 && detection.isMonolith ->
                    extractKontakt5Monolith(file)
                detection.kind == KontaktFormatKind.KONTAKT_5_TO_8 ->
                    extractNiContainerFile(file)
                detection.kind == KontaktFormatKind.KONTAKT_4_2 ->
                    extractKontakt42File(file, detection.isBigEndian)
                else -> ExtractedModernContainer(errorMessage = "Неподдерживаемый бинарный формат Kontakt.")
            }
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
            ExtractedModernContainer(errorMessage = "Недостаточно памяти для разбора контейнера Kontakt.")
        } catch (t: Throwable) {
            ExtractedModernContainer(errorMessage = "Ошибка разбора Kontakt: ${t.message ?: "повреждённый контейнер"}")
        }
    }

    /**
     * Parses a Kontakt 5–8 Monolith (`"/\ NI FC MTD  /\"`) with zero-copy TOC indexing.
     * Only the embedded `.nki`/`.nkm` bytes are read into memory; all `.ncw`/`.wav`/`.aif`
     * audio files stay on disk as `(offset, byteLength)` slices.
     */
    private fun extractKontakt5Monolith(file: File): ExtractedModernContainer {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 288L + 616L) {
                return ExtractedModernContainer(errorMessage = "Повреждённый монолит Kontakt 5–8 (слишком мал).")
            }
            val sig = ByteArray(16)
            raf.readFully(sig)
            if (String(sig, Charsets.US_ASCII) != K5_MONOLITH_MTD) {
                return ExtractedModernContainer(errorMessage = "Некорректная сигнатура монолита Kontakt 5–8.")
            }
            // Header: 16B magic + 248B skip + 8B (0xF0*8) + u64 fileCount + u64 totalSize = 288B
            raf.seek(272L)
            val fileCountLong = readInt64LERaf(raf)
            if (fileCountLong <= 0L || fileCountLong > MAX_MONOLITH_FILES) {
                return ExtractedModernContainer(errorMessage = "Некорректное число файлов в монолите Kontakt ($fileCountLong).")
            }
            val fileCount = fileCountLong.toInt()
            raf.seek(288L)

            // TOC header: 16B "/\ NI FC TOC  /\" + 600B skip
            val tocSig = ByteArray(16)
            raf.readFully(tocSig)
            if (String(tocSig, Charsets.US_ASCII) != K5_MONOLITH_TOC) {
                return ExtractedModernContainer(errorMessage = "Не найдена таблица TOC в монолите Kontakt 5–8.")
            }
            raf.seek(288L + 16L + 600L)

            data class RawTocEntry(val name: String, val endOffset: Long)
            val rawEntries = ArrayList<RawTocEntry>(fileCount)
            val nameBuf = ByteArray(600)
            for (i in 0 until fileCount) {
                if (raf.filePointer + 640L > fileLen) break
                /* val fileIdx = */ readInt64LERaf(raf)
                raf.skipBytes(16)
                raf.readFully(nameBuf)
                val name = decodeFixedUtf16Le(nameBuf)
                raf.skipBytes(8)
                val endOffset = readInt64LERaf(raf)
                if (endOffset < 0L) break
                rawEntries.add(RawTocEntry(name, endOffset))
            }

            // Skip 8B (0xF1*8) + 16B + second 16B "/\ NI FC TOC  /\" + 592B
            val trailerPos = raf.filePointer
            if (trailerPos + 8L + 16L + 16L + 592L > fileLen) {
                return ExtractedModernContainer(errorMessage = "Обрезанная таблица TOC монолита Kontakt 5–8.")
            }
            raf.seek(trailerPos + 24L)
            val tocSig2 = ByteArray(16)
            raf.readFully(tocSig2)
            if (String(tocSig2, Charsets.US_ASCII) != K5_MONOLITH_TOC) {
                return ExtractedModernContainer(errorMessage = "Повреждённый маркер конца TOC монолита Kontakt 5–8.")
            }
            val dataStartOffset = raf.filePointer + 592L
            if (dataStartOffset >= fileLen) {
                return ExtractedModernContainer(errorMessage = "В монолите Kontakt отсутствуют данные.")
            }

            var presetEntryOffset = -1L
            var presetEntryLen = 0L
            val monolithSamples = LinkedHashMap<String, KontaktSampleSource.MonolithSlice>(rawEntries.size)
            var prevEnd = 0L

            for (entry in rawEntries) {
                val absStart = dataStartOffset + prevEnd
                val entryLen = (entry.endOffset - prevEnd).coerceAtLeast(0L)
                prevEnd = entry.endOffset
                if (entryLen <= 0L || absStart + entryLen > fileLen) continue

                val cleanName = entry.name.replace('\\', '/').trimStart('/')
                val ext = cleanName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if ((ext == "nki" || ext == "nkm") && presetEntryOffset < 0L) {
                    presetEntryOffset = absStart
                    presetEntryLen = entryLen
                } else if (ext == "ncw" || ext == "wav" || ext == "aif" || ext == "aiff") {
                    val slice = KontaktSampleSource.MonolithSlice(
                        containerFile = file,
                        offsetBytes = absStart,
                        lengthBytes = entryLen,
                        displayName = cleanName
                    )
                    monolithSamples[cleanName.lowercase(Locale.ROOT)] = slice
                    val baseName = cleanName.substringAfterLast('/').lowercase(Locale.ROOT)
                    monolithSamples.putIfAbsent(baseName, slice)
                }
            }

            if (presetEntryOffset < 0L || presetEntryLen <= 0L || presetEntryLen > MAX_PRESET_BLOB_BYTES) {
                return ExtractedModernContainer(errorMessage = "В монолите Kontakt 5–8 не найден встроенный пресет .nki/.nkm.")
            }

            raf.seek(presetEntryOffset)
            val presetContainerBytes = ByteArray(presetEntryLen.toInt())
            raf.readFully(presetContainerBytes)

            val parsed = parseNiContainerBytes(presetContainerBytes)
            return parsed.copy(monolithSamples = monolithSamples)
        }
    }

    private fun extractNiContainerFile(file: File): ExtractedModernContainer {
        val len = file.length()
        if (len <= 32L || len > MAX_PRESET_BLOB_BYTES) {
            return ExtractedModernContainer(errorMessage = "Файл NI Container слишком мал или превышает безопасный лимит (64 МБ).")
        }
        val bytes = file.readBytes()
        return parseNiContainerBytes(bytes)
    }

    /**
     * Parses a Kontakt 4.2 binary NKI/NKM (`headerVersion == 0x110`, 182-byte header + CRC32 +
     * decompressedLength + 32B skip + FastLZ compressed `KontaktPresetChunk` stream).
     */
    private fun extractKontakt42File(file: File, isBigEndian: Boolean): ExtractedModernContainer {
        val len = file.length()
        if (len < 182L + 40L) {
            return ExtractedModernContainer(errorMessage = "Файл Kontakt 4.2 повреждён (неполный заголовок).")
        }
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(182)
            raf.readFully(header)
            // Extract compressed payload right after the 182-byte header
            val headerPos = 182L
            raf.seek(headerPos)
            val crcAndLen = ByteArray(8)
            raf.readFully(crcAndLen)
            /* val crc32 = */ readUInt32(crcAndLen, 0, isBigEndian)
            val decompressedLength = readUInt32(crcAndLen, 4, isBigEndian).toInt()
            if (decompressedLength <= 0 || decompressedLength > MAX_PRESET_BLOB_BYTES) {
                return ExtractedModernContainer(errorMessage = "Некорректный размер данных Kontakt 4.2 ($decompressedLength байт).")
            }
            raf.skipBytes(32)
            val remaining = (len - raf.filePointer).coerceAtMost(MAX_PRESET_BLOB_BYTES.toLong()).toInt()
            if (remaining <= 0) {
                return ExtractedModernContainer(errorMessage = "Пустой сжатый сегмент в файле Kontakt 4.2.")
            }
            val compressed = ByteArray(remaining)
            raf.readFully(compressed)

            val decompressed = FastLzCodec.uncompress(compressed, decompressedLength)
                ?: inflateZlib(compressed, decompressedLength)
                ?: return ExtractedModernContainer(
                    isEncryptedDrm = true,
                    errorMessage = "Не удалось распаковать бинарный сегмент Kontakt 4.2 (возможно, файл зашифрован или повреждён)."
                )

            return parsePresetChunkStream(decompressed)
        }
    }

    // =========================================================================
    // NI CONTAINER ("hsin") RECURSIVE PARSER (KONTAKT_SPEC.md §3.1.1)
    // =========================================================================

    private class NiContainerAccumulator {
        var isEncryptedDrm: Boolean = false
        var drmReason: String? = null
        var authoringAppId: Int = -1
        var authoringVersion: String = ""
        var soundInfoName: String = ""
        var soundInfoAuthor: String = ""
        var soundInfoDescription: String = ""
        val presetBlobs = ArrayList<ByteArray>(2)
    }

    private fun parseNiContainerBytes(bytes: ByteArray): ExtractedModernContainer {
        val acc = NiContainerAccumulator()
        val reader = ByteReader(bytes)
        readNiContainerItem(reader, acc, depth = 0)

        if (acc.isEncryptedDrm) {
            return ExtractedModernContainer(
                isEncryptedDrm = true,
                errorMessage = acc.drmReason ?: "Зашифрованный инструмент Kontakt (NKS DRM) не поддерживается."
            )
        }
        if (acc.authoringAppId != -1 && acc.authoringAppId != NI_APP_KONTAKT) {
            return ExtractedModernContainer(
                errorMessage = "Этот NI Container создан не в Kontakt (App ID=${acc.authoringAppId}) и не поддерживается."
            )
        }
        if (acc.presetBlobs.isEmpty()) {
            return ExtractedModernContainer(
                errorMessage = "В контейнере Kontakt не найден чанк пресета (PRESET_CHUNK_ITEM)."
            )
        }

        // Parse first valid preset blob (Kontakt NKI/NKM stores the full preset tree here)
        var lastErr: String? = null
        for (blob in acc.presetBlobs) {
            val parsed = parsePresetChunkStream(blob)
            if (parsed.programs.isNotEmpty()) {
                return parsed.copy(
                    soundInfoName = acc.soundInfoName,
                    soundInfoAuthor = acc.soundInfoAuthor,
                    soundInfoDescription = acc.soundInfoDescription
                )
            }
            if (parsed.errorMessage != null) lastErr = parsed.errorMessage
        }

        return ExtractedModernContainer(
            errorMessage = lastErr ?: "Не удалось извлечь программы из контейнера Kontakt."
        )
    }

    private fun readNiContainerItem(reader: ByteReader, acc: NiContainerAccumulator, depth: Int) {
        if (depth > MAX_CHUNK_DEPTH || reader.remaining() < 36) return
        val itemStart = reader.pos
        val totalLen = reader.readInt64LE()
        if (totalLen < 36L || itemStart + totalLen > reader.limit) {
            reader.pos = reader.limit
            return
        }
        val itemEnd = (itemStart + totalLen).toInt()
        val savedLimit = reader.limit
        reader.limit = itemEnd

        try {
            /* val headerVer = */ reader.readInt32LE()
            val magic = reader.readAscii(4)
            if (magic != "hsin") {
                reader.pos = itemEnd
                return
            }
            /* val one = */ reader.readInt32LE()
            /* val zero = */ reader.readInt32LE()
            reader.skip(16) // UUID

            // Main NIContainerDataChunk
            readNiContainerDataChunk(reader, acc, depth + 1)

            // Child items list
            if (reader.remaining() >= 8) {
                /* val childListVer = */ reader.readInt32LE()
                val numChildren = reader.readInt32LE()
                if (numChildren in 1..4096) {
                    for (i in 0 until numChildren) {
                        if (reader.remaining() < 12) break
                        /* val childIndex = */ reader.readInt32LE()
                        /* val domainId = */ reader.skip(4)
                        /* val childChunkTypeId = */ reader.readInt32LE()
                        readNiContainerItem(reader, acc, depth + 1)
                    }
                }
            }
        } finally {
            reader.limit = savedLimit
            reader.pos = itemEnd
        }
    }

    private fun readNiContainerDataChunk(reader: ByteReader, acc: NiContainerAccumulator, depth: Int) {
        if (depth > MAX_CHUNK_DEPTH || reader.remaining() < 20) return
        val chunkStart = reader.pos
        val totalLen = reader.readInt64LE()
        if (totalLen < 20L || chunkStart + totalLen > reader.limit) {
            reader.pos = reader.limit
            return
        }
        val chunkEnd = (chunkStart + totalLen).toInt()
        val savedLimit = reader.limit
        reader.limit = chunkEnd

        try {
            /* val domainId = */ reader.skip(4)
            val chunkTypeId = reader.readInt32LE()
            /* val version = */ reader.readInt32LE()

            // Non-terminator chunks wrap an inner nextDataChunk FIRST before their own payload!
            if (chunkTypeId != NI_CHUNK_TERMINATOR) {
                readNiContainerDataChunk(reader, acc, depth + 1)
            }

            when (chunkTypeId) {
                NI_CHUNK_TERMINATOR -> Unit

                NI_CHUNK_AUTHORING_APP -> {
                    if (reader.remaining() >= 12) {
                        /* val ver = */ reader.readInt32LE()
                        val appId = reader.readInt32LE()
                        if (appId > 0) acc.authoringAppId = appId
                        /* val one = */ reader.readInt32LE()
                        if (reader.remaining() >= 4) {
                            acc.authoringVersion = reader.readUtf16WithLength()
                        }
                    }
                }

                NI_CHUNK_AUTHORIZATION -> {
                    if (reader.remaining() >= 8) {
                        /* val ver = */ reader.readInt32LE()
                        val pidContent = reader.readInt32LE()
                        if (pidContent == 1 && reader.remaining() >= 8) {
                            val numLic = reader.readInt32LE()
                            val numPids = reader.readInt32LE()
                            if (numLic > 0 && numPids > 0) {
                                acc.isEncryptedDrm = true
                                acc.drmReason = "Зашифрованный инструмент Kontakt (NKS DRM / Authorization) не поддерживается."
                            }
                        }
                    }
                }

                NI_CHUNK_SOUNDINFO_ITEM -> {
                    if (reader.remaining() >= 8) {
                        /* val ver = */ reader.readInt32LE()
                        val xml = reader.readUtf16WithLength()
                        if (xml.isNotBlank()) {
                            extractSoundInfoXml(xml, acc)
                        }
                    }
                }

                NI_CHUNK_PRESET_CHUNK_ITEM -> {
                    if (reader.remaining() >= 8) {
                        /* val ver = */ reader.readInt32LE()
                        val size = reader.readInt32LE()
                        if (size in 1..MAX_PRESET_BLOB_BYTES && size <= reader.remaining()) {
                            acc.presetBlobs.add(reader.readBytes(size))
                        }
                    }
                }

                NI_CHUNK_SUB_TREE_ITEM -> {
                    if (reader.remaining() >= 5) {
                        /* val ver = */ reader.readInt32LE()
                        val isCompressed = reader.readUByte()
                        if (isCompressed > 0) {
                            if (reader.remaining() >= 8) {
                                val uncompSize = reader.readInt32LE()
                                val compSize = reader.readInt32LE()
                                if (compSize in 1..reader.remaining() && uncompSize in 1..MAX_PRESET_BLOB_BYTES) {
                                    val compBytes = reader.readBytes(compSize)
                                    val uncompBytes = FastLzCodec.uncompress(compBytes, uncompSize)
                                        ?: inflateZlib(compBytes, uncompSize)
                                    if (uncompBytes == null) {
                                        acc.isEncryptedDrm = true
                                        acc.drmReason = "Зашифрованный инструмент Kontakt (NKS DRM: SUB_TREE_ITEM защищён) не поддерживается."
                                    } else {
                                        readNiContainerItem(ByteReader(uncompBytes), acc, depth + 1)
                                    }
                                }
                            }
                        } else if (reader.remaining() >= 36) {
                            readNiContainerItem(reader, acc, depth + 1)
                        }
                    }
                }

                else -> {
                    // Safely skip unsupported NI chunks (KSP scripts, UI graphics, NKS tags, etc.)
                }
            }
        } finally {
            reader.limit = savedLimit
            reader.pos = chunkEnd
        }
    }

    private fun extractSoundInfoXml(xml: String, acc: NiContainerAccumulator) {
        fun tagText(tag: String): String {
            val open = "<$tag>"
            val close = "</$tag>"
            val s = xml.indexOf(open)
            if (s < 0) return ""
            val e = xml.indexOf(close, s + open.length)
            if (e <= s) return ""
            return xml.substring(s + open.length, e).trim().takeIf { it != "-" }.orEmpty()
        }
        val n = tagText("name")
        val a = tagText("author")
        val d = tagText("description")
        if (n.isNotEmpty() && acc.soundInfoName.isEmpty()) acc.soundInfoName = n
        if (a.isNotEmpty() && acc.soundInfoAuthor.isEmpty()) acc.soundInfoAuthor = a
        if (d.isNotEmpty() && acc.soundInfoDescription.isEmpty()) acc.soundInfoDescription = d
    }

    // =========================================================================
    // KONTAKT PRESET CHUNK TREE PARSER (KONTAKT_SPEC.md §3.3.1)
    // =========================================================================

    private class PresetChunk(
        var id: Int = -1,
        var version: Int = -1,
        var slotIndex: Int = -1,
        var publicData: ByteArray = ByteArray(0),
        var privateData: ByteArray = ByteArray(0),
        val children: MutableList<PresetChunk> = ArrayList()
    )

    private fun parsePresetChunkStream(data: ByteArray): ExtractedModernContainer {
        val reader = ByteReader(data)
        val topChunks = ArrayList<PresetChunk>()
        while (reader.remaining() >= 6) {
            val chunk = readPresetChunk(reader, depth = 0) ?: break
            topChunks.add(chunk)
        }

        if (topChunks.isEmpty()) {
            return ExtractedModernContainer(errorMessage = "Пресет Kontakt не содержит корректных бинарных чанков.")
        }

        val programs = ArrayList<ParsedProgram>()
        val sampleFiles = ArrayList<String>()
        val specialFiles = ArrayList<String>()
        var bankName = ""

        // Extract top-level FileList(s) first (shared across all programs in an .nki or .nkm)
        collectFileLists(topChunks, sampleFiles, specialFiles)

        // Extract single NKI PROGRAMs or NKM BANK -> SLOT_LIST -> PROGRAM_CONTAINER -> PROGRAM_LIST -> PROGRAM
        for (chunk in topChunks) {
            when (chunk.id) {
                CHUNK_PROGRAM -> {
                    parseProgramChunk(chunk, slotIndex = 0)?.let { programs.add(it) }
                }
                CHUNK_BANK -> {
                    bankName = parseBankName(chunk.publicData)
                    parseBankPrograms(chunk, programs)
                }
            }
        }

        return ExtractedModernContainer(
            programs = programs,
            sampleFiles = sampleFiles,
            specialFiles = specialFiles,
            bankName = bankName
        )
    }

    private fun readPresetChunk(reader: ByteReader, depth: Int): PresetChunk? {
        if (depth > MAX_CHUNK_DEPTH || reader.remaining() < 6) return null
        val id = reader.readUInt16LE()
        val objSizeLong = reader.readUInt32LE()
        if (objSizeLong < 0L || objSizeLong > reader.remaining().toLong() || objSizeLong > MAX_PRESET_BLOB_BYTES) {
            reader.pos = reader.limit
            return null
        }
        val objSize = objSizeLong.toInt()
        val objStart = reader.pos
        val objEnd = objStart + objSize
        val savedLimit = reader.limit
        reader.limit = objEnd

        val chunk = PresetChunk(id = id)
        try {
            when (id) {
                CHUNK_GROUP_LIST -> {
                    readPresetArray(reader, chunk, hasReference = false, depth = depth + 1)
                    for (c in chunk.children) c.id = CHUNK_GROUP
                }
                CHUNK_ZONE_LIST -> {
                    readPresetArray(reader, chunk, hasReference = true, depth = depth + 1)
                }
                CHUNK_BANK,
                CHUNK_PROGRAM_CONTAINER,
                CHUNK_PROGRAM,
                CHUNK_PAR_SCRIPT,
                CHUNK_PAR_FX_SEND_LEVELS,
                CHUNK_VOICE_GROUPS,
                CHUNK_PARAMETER_ARRAY_8,
                CHUNK_INSERT_BUS,
                CHUNK_SAVE_SETTINGS,
                CHUNK_QUICK_BROWSE_DATA -> {
                    readPresetStructure(reader, chunk, objSize, depth + 1)
                }
                CHUNK_PARAMETER_ARRAY_16 -> {
                    readPresetFixedArray(reader, chunk, defaultSlots = 16)
                }
                CHUNK_PARAMETER_ARRAY_32 -> {
                    readPresetFixedArray(reader, chunk, defaultSlots = 32)
                }
                else -> {
                    chunk.publicData = reader.readBytes(reader.remaining())
                }
            }
        } finally {
            reader.limit = savedLimit
            reader.pos = objEnd
        }
        return chunk
    }

    private fun readPresetStructure(reader: ByteReader, target: PresetChunk, fallbackSize: Int, depth: Int) {
        if (depth > MAX_CHUNK_DEPTH || reader.remaining() < 1) return
        val isStructured = reader.readUByte()
        if (isStructured == 0) {
            val toRead = minOf((fallbackSize - 1).coerceAtLeast(0), reader.remaining())
            target.publicData = reader.readBytes(toRead)
            return
        }
        if (reader.remaining() < 2 + 4) return
        target.version = reader.readUInt16LE()

        val privSize = reader.readUInt32LE().toInt()
        if (privSize < 0 || privSize > reader.remaining()) return
        target.privateData = reader.readBytes(privSize)

        if (reader.remaining() < 4) return
        val pubSize = reader.readUInt32LE().toInt()
        if (pubSize < 0 || pubSize > reader.remaining()) return
        target.publicData = reader.readBytes(pubSize)

        if (reader.remaining() < 4) return
        val childrenSize = reader.readUInt32LE().toInt()
        if (childrenSize <= 0 || childrenSize > reader.remaining()) return

        val childrenEnd = reader.pos + childrenSize
        val savedLimit = reader.limit
        reader.limit = childrenEnd
        try {
            while (reader.remaining() >= 6) {
                val child = readPresetChunk(reader, depth + 1) ?: break
                target.children.add(child)
            }
        } finally {
            reader.limit = savedLimit
            reader.pos = childrenEnd
        }
    }

    private fun readPresetArray(reader: ByteReader, target: PresetChunk, hasReference: Boolean, depth: Int) {
        if (depth > MAX_CHUNK_DEPTH || reader.remaining() < 4) return
        val arrayLen = reader.readUInt32LE().toInt()
        if (arrayLen <= 0 || arrayLen > MAX_ARRAY_ELEMENTS) return
        for (i in 0 until arrayLen) {
            if (reader.remaining() < if (hasReference) 5 else 1) break
            val refId = if (hasReference) reader.readUInt32LE().toInt() else -1
            val item = PresetChunk(id = refId)
            readPresetStructure(reader, item, reader.remaining(), depth + 1)
            target.children.add(item)
        }
    }

    private fun readPresetFixedArray(reader: ByteReader, target: PresetChunk, defaultSlots: Int) {
        if (reader.remaining() < 3) return
        val zeroCheck = reader.readUByte()
        if (zeroCheck != 0) return
        target.version = reader.readUInt16LE()
        var slots = defaultSlots
        // Kontakt 8+ (version >= 0x13) encodes the dynamic slot count (e.g. 64 instead of 32)
        if (target.version >= FIXED_ARRAY_K8_VERSION) {
            if (reader.remaining() < 4) return
            val dynamicSlots = reader.readUInt32LE().toInt()
            if (dynamicSlots !in 0..1024) return
            slots = dynamicSlots
        }
        for (i in 0 until slots) {
            if (reader.remaining() < 1) break
            val present = reader.readUByte()
            if (present > 0) {
                if (reader.remaining() < 6) break
                val childId = reader.readUInt16LE()
                val dataSize = reader.readUInt32LE().toInt()
                if (dataSize < 0 || dataSize > reader.remaining()) break
                val child = PresetChunk(
                    id = childId,
                    slotIndex = i,
                    publicData = reader.readBytes(dataSize)
                )
                target.children.add(child)
            }
        }
    }

    // =========================================================================
    // .NKM BANK & SLOT LIST PARSING (KONTAKT_SPEC.md §3.3.1 / Bank.java / Kontakt5Format.java)
    // =========================================================================

    private fun parseBankName(publicData: ByteArray): String {
        val r = ByteReader(publicData)
        if (r.remaining() < 16) return ""
        r.skip(12) // masterVolume(f32), masterTune(f32), masterTempo(u32)
        return r.readUtf16WithLength()
    }

    private fun parseBankPrograms(bankChunk: PresetChunk, outPrograms: MutableList<ParsedProgram>) {
        // Optional MULTI_CONFIGURATION (64 slots x 24 bytes: midiCh u16, mute u8, solo u8, ...)
        val multiMuted = BooleanArray(MAX_SLOTS)
        val multiSolo = BooleanArray(MAX_SLOTS)
        val multiCfg = bankChunk.children.firstOrNull { it.id == CHUNK_MULTI_CONFIGURATION }
        if (multiCfg != null && multiCfg.publicData.size >= MAX_SLOTS * 24) {
            val d = multiCfg.publicData
            for (s in 0 until MAX_SLOTS) {
                val off = s * 24
                multiMuted[s] = (d[off + 2].toInt() and 0xFF) > 0
                multiSolo[s] = (d[off + 3].toInt() and 0xFF) > 0
            }
        }

        val slotList = bankChunk.children.firstOrNull { it.id == CHUNK_SLOT_LIST } ?: return
        val data = slotList.publicData
        if (data.size < 8) return

        // First 8 bytes = 64-bit little-endian bitmask of occupied slots (0..63)
        val mask = readInt64LE(data, 0)
        val reader = ByteReader(data, start = 8)

        for (slot in 0 until MAX_SLOTS) {
            if (((mask ushr slot) and 1L) == 0L) continue
            val container = readPresetChunk(reader, depth = 1) ?: break
            if (container.id == CHUNK_PROGRAM_CONTAINER) {
                val progList = container.children.firstOrNull { it.id == CHUNK_PROGRAM_LIST }
                if (progList != null) {
                    val pr = ByteReader(progList.publicData)
                    val wrapper = PresetChunk(id = CHUNK_PROGRAM_LIST)
                    readPresetArray(pr, wrapper, hasReference = false, depth = 2)
                    for (progChunk in wrapper.children) {
                        progChunk.id = CHUNK_PROGRAM
                        parseProgramChunk(progChunk, slotIndex = slot)?.let { outPrograms.add(it) }
                    }
                } else {
                    for (child in container.children) {
                        if (child.id == CHUNK_PROGRAM) {
                            parseProgramChunk(child, slotIndex = slot)?.let { outPrograms.add(it) }
                        }
                    }
                }
            } else if (container.id == CHUNK_PROGRAM) {
                parseProgramChunk(container, slotIndex = slot)?.let { outPrograms.add(it) }
            }
        }
    }

    // =========================================================================
    // FILELIST (0x3D & 0x4B v2/v3) PARSER (KONTAKT_SPEC.md §3.3.6 / FileList.java)
    // =========================================================================

    private fun collectFileLists(
        chunks: List<PresetChunk>,
        sampleFiles: MutableList<String>,
        specialFiles: MutableList<String>
    ) {
        for (chunk in chunks) {
            if (chunk.id == CHUNK_FILENAME_LIST || chunk.id == CHUNK_FILENAME_LIST_EX) {
                parseFileListChunk(chunk.publicData, isEx = chunk.id == CHUNK_FILENAME_LIST_EX, sampleFiles, specialFiles)
            }
            if (chunk.children.isNotEmpty()) {
                collectFileLists(chunk.children, sampleFiles, specialFiles)
            }
        }
    }

    private fun parseFileListChunk(
        data: ByteArray,
        isEx: Boolean,
        sampleFiles: MutableList<String>,
        specialFiles: MutableList<String>
    ) {
        val r = ByteReader(data)
        val version = if (isEx) {
            if (r.remaining() < 2) return
            r.readUInt16LE()
        } else {
            0
        }

        if (isEx && version >= 3) {
            // Version 3 format (Kontakt 7/8): i32 size, skip 8B, (size - 1) entries each followed by 32B metadata
            if (r.remaining() < 12) return
            val count = r.readInt32LE()
            r.skip(8)
            val entries = (count - 1).coerceIn(0, MAX_ARRAY_ELEMENTS)
            for (i in 0 until entries) {
                val path = readSingleFileListEntry(r) ?: break
                sampleFiles.add(path)
                if (r.remaining() >= 32) {
                    r.skip(32)
                }
            }
        } else {
            // Version 0..2: specialFiles list followed by sampleFiles list
            val special = readFileListSequence(r)
            specialFiles.addAll(special)
            val samples = readFileListSequence(r)
            sampleFiles.addAll(samples)
        }
    }

    private fun readFileListSequence(r: ByteReader): List<String> {
        if (r.remaining() < 4) return emptyList()
        val count = r.readInt32LE()
        if (count <= 0 || count > MAX_ARRAY_ELEMENTS) return emptyList()
        val list = ArrayList<String>(minOf(count, 4096))
        for (i in 0 until count) {
            val path = readSingleFileListEntry(r) ?: break
            list.add(path)
        }
        return list
    }

    private fun readSingleFileListEntry(r: ByteReader): String? {
        if (r.remaining() < 4) return null
        val segmentCount = r.readInt32LE()
        if (segmentCount < 0 || segmentCount > 256) return null
        val sb = StringBuilder(64)
        for (s in 0 until segmentCount) {
            if (r.remaining() < 1) break
            when (val segType = r.readUByte()) {
                0 -> {
                    // 2B ASCII drive letter
                    val drv = r.readAscii(2).trim()
                    if (drv.isEmpty()) sb.append('/') else sb.append(drv).append(":/")
                }
                1 -> {
                    // UTF-16LE drive letter
                    val drv = r.readUtf16WithLength()
                    if (drv.isEmpty()) sb.append('/') else sb.append(drv).append(":/")
                }
                2 -> {
                    // UTF-16LE directory segment
                    sb.append(r.readUtf16WithLength()).append('/')
                }
                3 -> {
                    sb.append("../")
                }
                4, 8, 9 -> {
                    // 4 = sample filename, 8 = NKX filename, 9 = NKM filename
                    sb.append(r.readUtf16WithLength())
                }
                6 -> {
                    // Top element marker (no payload)
                }
                else -> {
                    // Unknown segment type: stop parsing this path safely without crashing
                    return sb.toString()
                }
            }
        }
        return sb.toString()
    }

    // =========================================================================
    // PROGRAM / GROUP / ZONE / LOOP / MODULATOR / FILTER PARSERS
    // =========================================================================

    private data class ParsedProgram(
        val slotIndex: Int,
        val name: String,
        val midiTranspose: Int,
        val volume: Float,
        val pan: Float,
        val tuneRatio: Float,
        val defaultKeyswitch: Int,
        val groupSoloMode: Boolean,
        val credits: String,
        val author: String,
        val maxVoices: Int,
        val groups: List<ParsedGroup>,
        val zones: List<ParsedZone>
    )

    private data class ParsedFilter(
        val type: SamplerFilterType,
        val cutoffHz: Float,
        val resonanceQ: Float
    )

    private data class ParsedGroup(
        val index: Int,
        val name: String,
        val volume: Float,
        val pan: Float,
        val tuneRatio: Float,
        val keyTracking: Boolean,
        val reverse: Boolean,
        val releaseTrigger: Boolean,
        val voiceGroupIdx: Int,
        val muted: Boolean,
        val soloed: Boolean,
        val rrMode: RoundRobinMode,
        val cycleClass: Int,
        val keyswitchLo: Int,
        val keyswitchHi: Int,
        val filter: ParsedFilter?,
        val ampEnv: EnvelopeSpec,
        val modEnv: EnvelopeSpec,
        val modEnvToFilterCents: Float,
        val modEnvToPitchCents: Float,
        val modLfo: LfoSpec,
        val vibLfo: LfoSpec,
        val ampVelTrack: Float,
        val modRoutes: List<ModRoute>
    )

    private data class ParsedLoop(
        val mode: Int, // 1=UNTIL_END, 2=UNTIL_RELEASE, 3=ONESHOT
        val start: Int,
        val length: Int,
        val xfadeLength: Int
    )

    private data class ParsedZone(
        val groupIndex: Int,
        val sampleStart: Int,
        val sampleEndOffsetFromEnd: Int,
        val lowVel: Int,
        val highVel: Int,
        val lowKey: Int,
        val highKey: Int,
        val fadeLowVel: Int,
        val fadeHighVel: Int,
        val fadeLowKey: Int,
        val fadeHighKey: Int,
        val rootKey: Int,
        val zoneVolume: Float,
        val zonePan: Float,
        val zoneTuneRatio: Float,
        val filenameId: Int,
        val numFrames: Int,
        val loops: List<ParsedLoop>
    )

    private fun parseProgramChunk(chunk: PresetChunk, slotIndex: Int): ParsedProgram? {
        val r = ByteReader(chunk.publicData)
        if (r.remaining() < 4) return null

        val name = r.readUtf16WithLength()
        if (r.remaining() < 8 + 1 + 12 + 4 + 2 + 16 + 1 + 4) {
            return null
        }
        /* val sizeOfAllSamples = */ r.readDoubleLE()
        var midiTranspose = r.readUByte()
        if (midiTranspose > 128) midiTranspose -= 256
        val instVol = r.readFloatLE().let { if (it.isFinite() && it >= 0f) it else 0.5f }
        val instPan = r.readFloatLE().let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
        val instTune = r.readFloatLE().let { if (it.isFinite() && it > 0.01f) it else 1f }
        r.skip(4) // clipLowVel, clipHighVel, clipLowKey, clipHighKey
        val defaultKsRaw = r.readUInt16LE()
        val defaultKs = if (defaultKsRaw in 0..127) defaultKsRaw else -1
        r.skip(16) // dfdPreload, libraryID, fingerprint, loadingFlags
        val groupSolo = r.readUByte() > 0
        r.skip(4) // icon ID
        val credits = if (r.remaining() >= 4) r.readUtf16WithLength() else ""
        val author = if (r.remaining() >= 4) r.readUtf16WithLength().takeIf { it != "(null)" }.orEmpty() else ""

        var maxVoices = 0
        val groups = ArrayList<ParsedGroup>()
        val zones = ArrayList<ParsedZone>()

        for (child in chunk.children) {
            when (child.id) {
                CHUNK_VOICE_GROUPS -> {
                    val vr = ByteReader(child.publicData)
                    if (vr.remaining() >= 10 && vr.readUInt16LE() == 0x60) {
                        vr.readUtf16WithLength()
                        if (vr.remaining() >= 7) {
                            vr.skip(3)
                            val voices = vr.readUInt32LE().toInt()
                            if (voices in 1..1000) maxVoices = voices
                        }
                    }
                }
                CHUNK_GROUP_LIST -> {
                    for ((gIdx, groupChunk) in child.children.withIndex()) {
                        parseGroupChunk(groupChunk, gIdx)?.let { groups.add(it) }
                    }
                }
                CHUNK_ZONE_LIST -> {
                    for (zoneChunk in child.children) {
                        parseZoneChunk(zoneChunk)?.let { zones.add(it) }
                    }
                }
                else -> {
                    // Safely ignore PAR_SCRIPT, INSERT_BUS, QUICK_BROWSE_DATA, PARAMETER_ARRAY_8, etc.
                }
            }
        }

        return ParsedProgram(
            slotIndex = slotIndex,
            name = name,
            midiTranspose = midiTranspose.coerceIn(-24, 24),
            volume = instVol,
            pan = instPan,
            tuneRatio = instTune,
            defaultKeyswitch = defaultKs,
            groupSoloMode = groupSolo,
            credits = credits,
            author = author,
            maxVoices = maxVoices,
            groups = groups,
            zones = zones
        )
    }

    private fun parseGroupChunk(chunk: PresetChunk, index: Int): ParsedGroup? {
        val r = ByteReader(chunk.publicData)
        if (r.remaining() < 4) return null

        val name = r.readUtf16WithLength().ifBlank { "Group ${index + 1}" }
        if (r.remaining() < 34) return null

        val vol = r.readFloatLE().let { if (it.isFinite() && it >= 0f) it else 1f }
        val pan = r.readFloatLE().let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
        val tune = r.readFloatLE().let { if (it.isFinite() && it > 0.01f) it else 1f }
        val keyTracking = r.readUByte() > 0
        val reverse = r.readUByte() > 0
        val releaseTrigger = r.readUByte() > 0
        /* val relMono = */ r.readUByte()
        /* val relCounter = */ r.readInt32LE()
        /* val midiChannel = */ r.readInt16LE()
        val voiceGroupIdx = r.readInt32LE()
        /* val fxSplit = */ r.readInt32LE()
        val muted = r.readUByte() > 0
        val soloed = r.readUByte() > 0

        // Parse Start Criteria, Internal Modulators (PARAMETER_ARRAY_16), External Modulators (PARAMETER_ARRAY_32)
        var rrMode = RoundRobinMode.NONE
        var cycleClass = -1
        var ksLo = -1
        var ksHi = -1

        var ampEnv = EnvelopeSpec.DEFAULT_AMP
        var modEnv = EnvelopeSpec.DEFAULT_MOD
        var modEnvToFilterCents = 0f
        var modEnvToPitchCents = 0f
        var modLfo = LfoSpec.INACTIVE
        var vibLfo = LfoSpec.INACTIVE
        var ampVelTrack = 1.0f
        val modRoutes = ArrayList<ModRoute>(4)

        val internalMods = ArrayList<ParsedInternalMod>()

        for (child in chunk.children) {
            when (child.id) {
                CHUNK_START_CRIT_LIST -> {
                    val sc = parseStartCriteria(child.publicData)
                    if (sc.rrMode != RoundRobinMode.NONE) {
                        rrMode = sc.rrMode
                        cycleClass = sc.cycleClass
                    }
                    if (sc.ksLo in 0..127) {
                        ksLo = sc.ksLo
                        ksHi = sc.ksHi
                    }
                }
                CHUNK_PARAMETER_ARRAY_16 -> {
                    for (mChunk in child.children) {
                        if (mChunk.id == CHUNK_PAR_INTERNAL_MOD || mChunk.id == CHUNK_PAR_MOD_BASE) {
                            parseInternalModulator(mChunk)?.let { internalMods.add(it) }
                        }
                    }
                }
                CHUNK_PARAMETER_ARRAY_32 -> {
                    for (eChunk in child.children) {
                        if (eChunk.id == CHUNK_PAR_EXTERNAL_MOD) {
                            parseExternalModulator(eChunk)?.let { em ->
                                when {
                                    (em.sourceType == 0 || em.sourceType == 6) && em.targetName == "volume" -> {
                                        ampVelTrack = abs(em.intensity).coerceIn(0f, 1f)
                                    }
                                    em.sourceType == 4 && em.ccNumber in 0..127 -> {
                                        val src = when (em.ccNumber) {
                                            1 -> ModSource.CC1_MOD_WHEEL
                                            7 -> ModSource.CC7_VOLUME
                                            11 -> ModSource.CC11_EXPRESSION
                                            74 -> ModSource.CC74_BRIGHTNESS
                                            else -> ModSource.CUSTOM_CC
                                        }
                                        when (em.targetName) {
                                            "volume" -> modRoutes.add(ModRoute(src, ModDestination.AMP_GAIN_DB, em.intensity * 18f, em.ccNumber))
                                            "filterCutoff" -> modRoutes.add(ModRoute(src, ModDestination.FILTER_CUTOFF_CENTS, em.intensity * 4800f, em.ccNumber))
                                            "pitch" -> modRoutes.add(ModRoute(src, ModDestination.PITCH_CENTS, em.intensity * 1200f, em.ccNumber))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Apply parsed internal modulators (Envelopes & LFOs)
        for (im in internalMods) {
            if (im.isBypassed) continue
            if (im.isEnvelope) {
                im.envSpec?.let { env ->
                    if (im.hasTarget("volume")) {
                        ampEnv = env
                    }
                    im.targetIntensity("filterCutoff")?.let { intensity ->
                        modEnv = env
                        modEnvToFilterCents = (intensity * 4800f).coerceIn(-7200f, 7200f)
                    }
                    im.targetIntensity("pitch")?.let { intensity ->
                        if (modEnvToFilterCents == 0f) modEnv = env
                        modEnvToPitchCents = (intensity * 1200f).coerceIn(-2400f, 2400f)
                    }
                }
            } else if (im.isLfo && im.lfoFreqHz > 0.05f) {
                im.targetIntensity("pitch")?.let { intensity ->
                    vibLfo = LfoSpec(
                        freqHz = im.lfoFreqHz.coerceIn(0.1f, 30f),
                        delaySec = im.lfoDelaySec.coerceIn(0f, 5f),
                        toPitchCents = (intensity * 1200f).coerceIn(-1200f, 1200f)
                    )
                }
                val filtInt = im.targetIntensity("filterCutoff") ?: 0f
                val volInt = im.targetIntensity("volume") ?: 0f
                if (filtInt != 0f || volInt != 0f) {
                    modLfo = LfoSpec(
                        freqHz = im.lfoFreqHz.coerceIn(0.1f, 30f),
                        delaySec = im.lfoDelaySec.coerceIn(0f, 5f),
                        toFilterCents = (filtInt * 4800f).coerceIn(-4800f, 4800f),
                        toVolumeDb = (volInt * 12f).coerceIn(-24f, 24f)
                    )
                }
            }
        }

        // Parse insert FX filters from group privateData (supports Kontakt 8 dynamic slot count!)
        val filter = parseGroupInsertFilter(chunk.privateData)

        return ParsedGroup(
            index = index,
            name = name,
            volume = vol,
            pan = pan,
            tuneRatio = tune,
            keyTracking = keyTracking,
            reverse = reverse,
            releaseTrigger = releaseTrigger,
            voiceGroupIdx = voiceGroupIdx,
            muted = muted,
            soloed = soloed,
            rrMode = rrMode,
            cycleClass = cycleClass,
            keyswitchLo = ksLo,
            keyswitchHi = ksHi,
            filter = filter,
            ampEnv = ampEnv,
            modEnv = modEnv,
            modEnvToFilterCents = modEnvToFilterCents,
            modEnvToPitchCents = modEnvToPitchCents,
            modLfo = modLfo,
            vibLfo = vibLfo,
            ampVelTrack = ampVelTrack,
            modRoutes = modRoutes
        )
    }

    private data class StartCriteriaInfo(
        val rrMode: RoundRobinMode = RoundRobinMode.NONE,
        val cycleClass: Int = -1,
        val ksLo: Int = -1,
        val ksHi: Int = -1
    )

    private fun parseStartCriteria(data: ByteArray): StartCriteriaInfo {
        if (data.isEmpty()) return StartCriteriaInfo()
        val count = data[0].toInt() and 0xFF
        var rrMode = RoundRobinMode.NONE
        var cycleClass = -1
        var ksLo = -1
        var ksHi = -1

        for (i in 0 until count) {
            val off = 1 + i * START_CRIT_SIZE
            if (off + START_CRIT_SIZE > data.size) break
            if (readUInt16LE(data, off + 1) != START_CRIT_VERSION) break
            val mode = readInt32LE(data, off + 3)
            when (mode) {
                START_MODE_RR -> {
                    rrMode = RoundRobinMode.SEQUENTIAL
                    cycleClass = readUInt16LE(data, off + 21)
                }
                START_MODE_RANDOM -> {
                    rrMode = RoundRobinMode.RANDOM
                    cycleClass = readUInt16LE(data, off + 21)
                }
                START_MODE_KEY -> {
                    val lo = readUInt16LE(data, off + 11)
                    val hi = readUInt16LE(data, off + 13)
                    if (lo in 0..127) {
                        ksLo = lo
                        ksHi = hi.coerceIn(lo, 127)
                    }
                }
            }
        }
        return StartCriteriaInfo(rrMode, cycleClass, ksLo, ksHi)
    }

    /**
     * Parses active (non-bypassed) Insert FX filters from `GROUP.privateData` per `KONTAKT_SPEC.md` §3.3.5,
     * including Kontakt 8 (`version >= 0x13`) dynamic slot counts.
     */
    private fun parseGroupInsertFilter(data: ByteArray): ParsedFilter? {
        if (data.size < 40) return null
        var offset = 0
        while (offset + 12 <= data.size && readInt32LE(data, offset) == 8) {
            offset += 12
        }
        if (offset == 0) return null

        offset += 25
        if (offset + 2 > data.size) return null
        val version = readUInt16LE(data, offset)
        offset += 2

        var numSlots = 8
        if (version >= FIXED_ARRAY_K8_VERSION) {
            if (offset + 4 > data.size) return null
            numSlots = readInt32LE(data, offset).coerceIn(0, 64)
            offset += 4
        }

        var chosen: ParsedFilter? = null
        for (slot in 0 until numSlots) {
            if (offset >= data.size) break
            val present = data[offset++].toInt() and 0xFF
            if (present == 0) continue
            if (offset + 6 > data.size || readUInt16LE(data, offset) != CHUNK_PAR_FX) break
            val fxSize = readInt32LE(data, offset + 2)
            offset += 6
            if (fxSize < 0 || offset + fxSize > data.size) break

            val parsed = parseFilterFxBlock(data, offset, fxSize)
            if (parsed != null) {
                val isLp = parsed.type == SamplerFilterType.LP_2P || parsed.type == SamplerFilterType.LP_4P
                if (chosen == null || (isLp && chosen.type != SamplerFilterType.LP_2P && chosen.type != SamplerFilterType.LP_4P)) {
                    chosen = parsed
                }
            }
            offset += fxSize
        }
        return chosen
    }

    private fun parseFilterFxBlock(data: ByteArray, offset: Int, size: Int): ParsedFilter? {
        if (size < 47) return null
        val fxType = readInt32LE(data, offset + 7)
        val bypassed = data[offset + 16].toInt() != 0
        val paramId = readUInt16LE(data, offset + 37)
        if (fxType != 7 || bypassed || paramId != 0x18) return null

        val paramsOffset = offset + 43
        val paramsSize = minOf(readUInt32LE(data, offset + 39), (size - 43).toLong()).toInt()
        if (paramsSize < 19 || paramsOffset + paramsSize > data.size) return null

        val filterTypeId = readInt32LE(data, paramsOffset + 3)
        val def = FILTER_TABLE[filterTypeId] ?: return null

        var valuesOffset = 11
        if (readInt32LE(data, paramsOffset + 7) != filterTypeId) {
            if (paramsSize < 20 || readInt32LE(data, paramsOffset + 8) != filterTypeId) return null
            valuesOffset = 12
        }
        val numValues = (paramsSize - valuesOffset) / 4
        if (numValues < 2) return null
        val cutoffOffset = paramsOffset + valuesOffset + if (numValues >= 3) 4 else 0
        if (cutoffOffset + 8 > data.size) return null

        val cutoffNorm = readFloatLE(data, cutoffOffset)
        val resNormRaw = readFloatLE(data, cutoffOffset + 4)
        if (!cutoffNorm.isFinite()) return null
        val resNorm = if (resNormRaw.isFinite()) resNormRaw.coerceIn(0f, 1f) else 0f

        val cutoffHz = if (def.legacyName != null) {
            Kontakt1To4Parser.denormalizeKontaktCutoffHz(def.legacyName, cutoffNorm)
        } else {
            val note = def.noteOffset + def.noteRange * cutoffNorm.coerceIn(0f, 1f).toDouble()
            (440.0 * 2.0.pow((note - 69.0) / 12.0)).toFloat().coerceIn(20f, 22000f)
        }
        val q = (0.707f + resNorm * 8.0f).coerceIn(0.5f, 10f)
        return ParsedFilter(def.type, cutoffHz, q)
    }

    // --- Internal & External Modulator Parsers ---

    private data class ParsedModParam(val name: String, val intensity: Float)

    private data class ParsedInternalMod(
        val isBypassed: Boolean,
        val isEnvelope: Boolean,
        val isLfo: Boolean,
        val targets: List<ParsedModParam>,
        val envSpec: EnvelopeSpec?,
        val lfoFreqHz: Float,
        val lfoDelaySec: Float
    ) {
        fun hasTarget(name: String): Boolean = targets.any { it.name == name }
        fun targetIntensity(name: String): Float? = targets.firstOrNull { it.name == name }?.intensity
    }

    private fun parseInternalModulator(chunk: PresetChunk): ParsedInternalMod? {
        val r = ByteReader(chunk.publicData)
        if (chunk.id == CHUNK_PAR_MOD_BASE) {
            if (r.remaining() < 4) return null
            r.skip(4)
        }
        if (r.remaining() < 12) return null
        var mainVer = r.readUByte()
        if (mainVer == 0 && r.remaining() >= 1) mainVer = r.readUByte()
        if (mainVer != 1) return null
        val ver = r.readUInt16LE()
        if (ver !in 0x80..0x81) return null

        val sizeB1 = r.readUInt32LE().toInt()
        if (sizeB1 < 4 || sizeB1 > r.remaining()) return null
        val block1 = r.readBytes(sizeB1)

        if (r.remaining() < 8) return null
        val sep = r.readInt32LE()
        if (sep != 0) return null
        val sizeB2 = r.readUInt32LE().toInt()
        if (sizeB2 < 0 || sizeB2 > r.remaining()) return null
        val block2 = r.readBytes(sizeB2)

        // Decode block1 (modulated targets + trailer)
        val targetCount = readInt32LE(block1, 0)
        if (targetCount !in 1..64) return null
        val targets = ArrayList<ParsedModParam>(targetCount)
        val trailer = parseModBlock1Params(block1, 4, targetCount, targets) ?: return null

        val isEnv = trailer.sourceIndex == 0 || trailer.sourceIndex == 2
        val isLfo = trailer.sourceIndex == 1

        var envSpec: EnvelopeSpec? = null
        var lfoFreqHz = 0f
        var lfoDelaySec = 0f

        if (isLfo && block2.size >= 29) {
            val delayMs = readFloatLE(block2, 13)
            val freq = readFloatLE(block2, 17)
            if (freq.isFinite() && freq > 0f) lfoFreqHz = freq
            if (delayMs.isFinite() && delayMs >= 0f) lfoDelaySec = delayMs / 1000f
        } else if (isEnv) {
            if (trailer.sourceName == "ENV_DBD" && block2.size >= 46) {
                val d1 = readFloatLE(block2, 34).let { if (it.isFinite()) it else 100f }
                val brk = readFloatLE(block2, 38).let { if (it.isFinite()) it else 0f }
                val d2 = readFloatLE(block2, 42).let { if (it.isFinite()) it else 100f }
                val totalDecay = ((if (brk == 0f) d1 else d1 + d2) / 1000f).coerceIn(0.004f, 30f)
                envSpec = EnvelopeSpec(attackSec = 0.002f, decaySec = totalDecay, sustainLevel = 0f, releaseSec = 0.08f)
            } else if (block2.size >= 59) {
                val atk = (readFloatLE(block2, 38).takeIf { it.isFinite() } ?: 2f) / 1000f
                val dec = (readFloatLE(block2, 42).takeIf { it.isFinite() } ?: 250f) / 1000f
                val hold = (readFloatLE(block2, 46).takeIf { it.isFinite() } ?: 0f) / 1000f
                val rel = (readFloatLE(block2, 50).takeIf { it.isFinite() } ?: 300f) / 1000f
                val sus = (readFloatLE(block2, 54).takeIf { it.isFinite() } ?: 1f).coerceIn(0f, 1f)
                val ahdOnly = block2[58].toInt() > 0 || trailer.sourceName == "ENV_AHD"
                envSpec = EnvelopeSpec(
                    attackSec = atk.coerceIn(0.001f, 20f),
                    holdSec = hold.coerceIn(0f, 15f),
                    decaySec = dec.coerceIn(0.004f, 30f),
                    sustainLevel = if (ahdOnly) 0f else sus,
                    releaseSec = (if (ahdOnly) dec else rel).coerceIn(0.004f, 30f)
                )
            }
        }

        return ParsedInternalMod(
            isBypassed = trailer.isBypassed,
            isEnvelope = isEnv,
            isLfo = isLfo,
            targets = targets,
            envSpec = envSpec,
            lfoFreqHz = lfoFreqHz,
            lfoDelaySec = lfoDelaySec
        )
    }

    private data class ModBlock1Trailer(val isBypassed: Boolean, val sourceName: String, val sourceIndex: Int)

    private fun parseModBlock1Params(
        data: ByteArray,
        offset: Int,
        remaining: Int,
        outTargets: MutableList<ParsedModParam>
    ): ModBlock1Trailer? {
        if (remaining == 0) {
            return parseModBlock1Trailer(data, offset) ?: parseModBlock1Trailer(data, offset + 1)
        }
        val name = readLengthPrefixedAscii(data, offset) ?: return null
        var pos = offset + 4 + name.length
        if (pos + 9 > data.size || readUInt16LE(data, pos + 4) != 0xFFFF) return null
        val intensityRaw = readFloatLE(data, pos)
        val flags = data[pos + 6].toInt() and 0xFF
        val intensity = if ((flags and 0x02) != 0) -intensityRaw else intensityRaw
        pos += 9

        outTargets.add(ParsedModParam(name, if (intensity.isFinite()) intensity else 0f))
        if ((flags and 0x08) != 0) {
            parseModBlock1Params(data, pos + 5, remaining - 1, outTargets)?.let { return it }
        } else {
            val desc = readLengthPrefixedAscii(data, pos)
            if (desc != null) {
                pos += 4 + desc.length
                for (unk in 0..2) {
                    val next = skipModShaper(data, pos + unk)
                    if (next >= 0) {
                        parseModBlock1Params(data, next, remaining - 1, outTargets)?.let { return it }
                    }
                }
            }
        }
        outTargets.removeAt(outTargets.lastIndex)
        return null
    }

    private fun parseModBlock1Trailer(data: ByteArray, offset: Int): ModBlock1Trailer? {
        if (offset + 12 > data.size) return null
        for (i in 0 until 3) {
            if ((data[offset + i].toInt() and 0xFF) > 1) return null
        }
        val srcName = readLengthPrefixedAscii(data, offset + 8) ?: return null
        val pos = offset + 12 + srcName.length
        if (pos + 4 != data.size) return null
        return ModBlock1Trailer(
            isBypassed = data[offset + 1].toInt() > 0,
            sourceName = srcName,
            sourceIndex = readInt32LE(data, pos)
        )
    }

    private data class ParsedExternalMod(
        val targetName: String,
        val sourceType: Int,
        val ccNumber: Int,
        val intensity: Float
    )

    private fun parseExternalModulator(chunk: PresetChunk): ParsedExternalMod? {
        val data = chunk.publicData
        if (data.size < 11) return null
        val size = readInt32LE(data, 3)
        if (size < 4 || size > data.size - 7) return null
        val block = data.copyOfRange(7, 7 + size)
        val count = readInt32LE(block, 0)
        if (count !in 1..32) return null

        val resultHolder = arrayOfNulls<ParsedExternalMod>(1)
        parseExtModParams(block, 4, count, isFirst = true, firstTarget = "", firstIntensity = 0f, out = resultHolder)
        return resultHolder[0]
    }

    private fun parseExtModParams(
        data: ByteArray,
        offset: Int,
        remaining: Int,
        isFirst: Boolean,
        firstTarget: String,
        firstIntensity: Float,
        out: Array<ParsedExternalMod?>
    ): Boolean {
        if (remaining == 0) {
            return parseExtModSource(data, offset, firstTarget, firstIntensity, out) ||
                parseExtModSource(data, offset + 1, firstTarget, firstIntensity, out)
        }
        val name = readLengthPrefixedAscii(data, offset) ?: return false
        var pos = offset + 4 + name.length
        if (pos + 9 > data.size || readUInt16LE(data, pos + 4) != 0xFFFF) return false
        val rawInt = readFloatLE(data, pos)
        val flags = data[pos + 6].toInt() and 0xFF
        val signedInt = if ((flags and 0x02) != 0) -rawInt else rawInt
        pos += 9
        val desc = readLengthPrefixedAscii(data, pos) ?: return false
        pos += 4 + desc.length

        val tName = if (isFirst) name else firstTarget
        val tInt = if (isFirst) (if (signedInt.isFinite()) signedInt else 0f) else firstIntensity

        for (unk in 0..2) {
            val next = skipModShaper(data, pos + unk)
            if (next >= 0 && parseExtModParams(data, next, remaining - 1, false, tName, tInt, out)) {
                return true
            }
        }
        return false
    }

    private fun parseExtModSource(
        data: ByteArray,
        offset: Int,
        targetName: String,
        intensity: Float,
        out: Array<ParsedExternalMod?>
    ): Boolean {
        val srcName = readLengthPrefixedAscii(data, offset) ?: return false
        val pos = offset + 4 + srcName.length
        if (pos + 8 > data.size || readInt32LE(data, pos) != 1) return false
        val srcType = readInt32LE(data, pos + 4)
        val cc = if (srcType == 4 && pos + 9 <= data.size) (data[pos + 8].toInt() and 0xFF) else -1
        out[0] = ParsedExternalMod(targetName, srcType, cc, intensity)
        return true
    }

    private fun skipModShaper(data: ByteArray, offset: Int): Int {
        if (offset + 5 > data.size) return -1
        val enabled = data[offset].toInt() and 0xFF
        if (enabled > 1) return -1
        val type = readInt32LE(data, offset + 1)
        var pos = offset + 5
        when (type) {
            0 -> return pos
            1 -> {
                // Table shaper: 128 floats + 4 bytes
                pos += 128 * 4 + 4
                return if (pos <= data.size) pos else -1
            }
            2 -> {
                // Curve shaper: 4 bytes count + count * 12 bytes
                if (pos + 4 > data.size) return -1
                val pts = readInt32LE(data, pos)
                if (pts !in 0..256) return -1
                pos += 4 + pts * 12
                return if (pos <= data.size) pos else -1
            }
            else -> return -1
        }
    }

    // --- Zone & Loop Array Parser (KONTAKT_SPEC.md §3.3.4) ---

    private fun parseZoneChunk(chunk: PresetChunk): ParsedZone? {
        val version = chunk.version
        val r = ByteReader(chunk.publicData)
        if (r.remaining() < 42) return null

        val sampleStart = r.readUInt32LE().toInt().coerceAtLeast(0)
        val sampleEndOffset = r.readUInt32LE().toInt().coerceAtLeast(0)
        r.skip(4) // sampleStartModRange

        val lowVel = r.readUInt16LE().coerceIn(0, 127)
        val highVel = r.readUInt16LE().coerceIn(lowVel, 127)
        val lowKey = r.readUInt16LE().coerceIn(0, 127)
        val highKey = r.readUInt16LE().coerceIn(lowKey, 127)
        val fadeLowVel = r.readUInt16LE().coerceIn(0, 127)
        val fadeHighVel = r.readUInt16LE().coerceIn(0, 127)
        val fadeLowKey = r.readUInt16LE().coerceIn(0, 127)
        val fadeHighKey = r.readUInt16LE().coerceIn(0, 127)
        val rootKey = r.readUInt16LE().coerceIn(0, 127)
        val zoneVol = r.readFloatLE().let { if (it.isFinite() && it >= 0f) it else 1f }
        val zonePan = r.readFloatLE().let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
        val zoneTune = r.readFloatLE().let { if (it.isFinite() && it > 0.01f) it else 1f }

        if (version >= 0x9A) {
            if (r.remaining() < 6) return null
            r.skip(6)
            if (r.remaining() == 0) return null // Script-only zone with no sample
        }

        if (r.remaining() < 17) return null
        val filenameId = r.readInt32LE()
        /* val resolution = */ r.readUInt32LE()
        /* val sampleRate = */ r.readUInt32LE()
        /* val numChannels = */ r.readUByte()
        val numFrames = r.readUInt32LE().toInt().coerceAtLeast(0)

        // Parse child LOOP_ARRAY (0x39)
        val loops = ArrayList<ParsedLoop>(2)
        for (child in chunk.children) {
            if (child.id == CHUNK_LOOP_ARRAY) {
                parseLoopArray(child.publicData, loops)
            }
        }

        return ParsedZone(
            groupIndex = chunk.id.coerceAtLeast(0),
            sampleStart = sampleStart,
            sampleEndOffsetFromEnd = sampleEndOffset,
            lowVel = lowVel,
            highVel = highVel,
            lowKey = lowKey,
            highKey = highKey,
            fadeLowVel = fadeLowVel,
            fadeHighVel = fadeHighVel,
            fadeLowKey = fadeLowKey,
            fadeHighKey = fadeHighKey,
            rootKey = rootKey,
            zoneVolume = zoneVol,
            zonePan = zonePan,
            zoneTuneRatio = zoneTune,
            filenameId = filenameId,
            numFrames = numFrames,
            loops = loops
        )
    }

    private fun parseLoopArray(data: ByteArray, out: MutableList<ParsedLoop>) {
        val r = ByteReader(data)
        if (r.remaining() < 2) return
        val mask = r.readUInt16LE()
        for (bit in 0 until 8) {
            if ((mask and (1 shl bit)) == 0) continue
            if (r.remaining() < 27) break
            /* val loopVer = */ r.readUInt16LE()
            val mode = r.readInt32LE()
            val start = r.readUInt32LE().toInt().coerceAtLeast(0)
            val length = r.readUInt32LE().toInt().coerceAtLeast(0)
            /* val loopCount = */ r.readUInt32LE()
            /* val alternating = */ r.readUByte()
            /* val loopTuning = */ r.readFloatLE()
            val xfade = r.readUInt32LE().toInt().coerceAtLeast(0)
            if (r.remaining() > 0) r.skip(1)
            out.add(ParsedLoop(mode, start, length, xfade))
        }
    }

    // =========================================================================
    // SAMPLER INSTRUMENT ASSEMBLY
    // =========================================================================

    private fun buildSamplerInstrument(
        libraryPath: String,
        bank: Int,
        preset: Int,
        fileFallbackName: String,
        program: ParsedProgram,
        extracted: ExtractedModernContainer,
        zoneSources: Array<KontaktSampleSource?>,
        decodedBuffers: Map<String, SampleBuffer>
    ): SamplerInstrument? {
        val displayName = program.name.takeIf { it.isNotBlank() }
            ?: extracted.soundInfoName.takeIf { it.isNotBlank() }
            ?: fileFallbackName

        // Count Round Robin sequence length across groups
        val maxRrPos = program.groups.maxOfOrNull { if (it.cycleClass >= 0) it.cycleClass + 1 else 0 } ?: 0

        val parsedGroups = if (program.groups.isEmpty()) {
            listOf(
                ParsedGroup(
                    index = 0,
                    name = displayName,
                    volume = 1f,
                    pan = 0f,
                    tuneRatio = 1f,
                    keyTracking = true,
                    reverse = false,
                    releaseTrigger = false,
                    voiceGroupIdx = -1,
                    muted = false,
                    soloed = false,
                    rrMode = RoundRobinMode.NONE,
                    cycleClass = -1,
                    keyswitchLo = -1,
                    keyswitchHi = -1,
                    filter = null,
                    ampEnv = EnvelopeSpec.DEFAULT_AMP,
                    modEnv = EnvelopeSpec.DEFAULT_MOD,
                    modEnvToFilterCents = 0f,
                    modEnvToPitchCents = 0f,
                    modLfo = LfoSpec.INACTIVE,
                    vibLfo = LfoSpec.INACTIVE,
                    ampVelTrack = 1f,
                    modRoutes = emptyList()
                )
            )
        } else {
            program.groups
        }

        val keyswitchLabels = LinkedHashMap<Int, String>()
        val samplerGroups = Array(parsedGroups.size) { i ->
            val g = parsedGroups[i]
            val isSolo = program.groupSoloMode && g.soloed
            val rrLen = if (g.rrMode != RoundRobinMode.NONE && maxRrPos > 1) maxRrPos else 0
            if (g.keyswitchLo in 0..127) {
                keyswitchLabels.putIfAbsent(g.keyswitchLo, g.name)
            }
            val role = when {
                g.releaseTrigger -> SamplerGroupRole.RELEASE
                g.keyswitchLo in 0..127 -> SamplerGroupRole.KEYSWITCH_ARTICULATION
                else -> SamplerGroupRole.SUSTAIN
            }
            val chokeId = if (g.voiceGroupIdx >= 0) g.voiceGroupIdx + 1 else 0
            SamplerGroup(
                index = i,
                name = g.name,
                role = role,
                groupId = chokeId,
                offByGroup = chokeId,
                offMode = OffMode.FAST,
                polyphonyLimit = program.maxVoices.coerceAtLeast(0),
                keyswitchLo = g.keyswitchLo,
                keyswitchHi = g.keyswitchHi,
                keyswitchKey = g.keyswitchLo,
                roundRobinLength = rrLen,
                roundRobinMode = if (rrLen > 1) g.rrMode else RoundRobinMode.NONE,
                volumeLinear = g.volume.coerceIn(0f, 4f),
                pan = g.pan.coerceIn(-1f, 1f),
                muted = g.muted,
                solo = isSolo
            )
        }

        val instVolLinear = (program.volume * 2f).coerceIn(0f, 4f) // Kontakt default program volume is 0.5 (-6 dB) -> normalize near unity
        val instTuneSemitones = ratioToSemitones(program.tuneRatio) + program.midiTranspose

        val regions = ArrayList<SamplerRegion>(program.zones.size)
        for (zi in program.zones.indices) {
            val z = program.zones[zi]
            val src = zoneSources[zi] ?: continue
            val buf = decodedBuffers[src.cacheKey] ?: continue
            if (buf.frameCount <= 0) continue

            val gIdx = z.groupIndex.coerceIn(0, samplerGroups.lastIndex)
            val pg = parsedGroups[gIdx]

            val totalFrames = buf.frameCount
            val startOff = z.sampleStart.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
            // KONTAKT_SPEC.md §3.3.4: sampleEnd is an INVERTED offset from the end of the sample!
            val refFrames = if (z.numFrames > 0) minOf(z.numFrames, totalFrames) else totalFrames
            val endOff = if (z.sampleEndOffsetFromEnd > 0 && z.sampleEndOffsetFromEnd < refFrames) {
                (refFrames - z.sampleEndOffsetFromEnd).coerceIn(startOff + 1, totalFrames)
            } else {
                totalFrames
            }

            // Tuning: program + group + zone
            val totalTuneSt = instTuneSemitones + ratioToSemitones(pg.tuneRatio) + ratioToSemitones(z.zoneTuneRatio)
            val coarse = totalTuneSt.roundToInt()
            val fineCents = ((totalTuneSt - coarse) * 100.0).toFloat()

            // Gain & Pan (group volume/pan applied at group level so Group Manager can edit them live)
            val attenLinear = (z.zoneVolume * instVolLinear).coerceIn(0.001f, 4.0f)
            val zonePan = (z.zonePan + program.pan).coerceIn(-1f, 1f)

            // Loop mapping
            var loopMode = SampleLoopMode.NO_LOOP
            var loopStart = startOff
            var loopEnd = endOff
            var loopXfade = 0
            val firstLoop = z.loops.firstOrNull()
            if (firstLoop != null) {
                when (firstLoop.mode) {
                    3 -> loopMode = SampleLoopMode.ONE_SHOT
                    1, 2 -> {
                        val lS = firstLoop.start.coerceIn(startOff, (endOff - 1).coerceAtLeast(startOff))
                        val lE = (lS + firstLoop.length).coerceIn(lS, endOff)
                        if (lE > lS + 16) {
                            loopMode = if (firstLoop.mode == 2) SampleLoopMode.LOOP_SUSTAIN else SampleLoopMode.LOOP_CONTINUOUS
                            loopStart = lS
                            loopEnd = lE
                            loopXfade = firstLoop.xfadeLength.coerceAtLeast(0)
                        }
                    }
                }
            } else if (buf.embeddedLoopStart in startOff until endOff && buf.embeddedLoopEnd > buf.embeddedLoopStart + 16) {
                loopStart = buf.embeddedLoopStart
                loopEnd = buf.embeddedLoopEnd.coerceAtMost(endOff)
                loopMode = SampleLoopMode.LOOP_CONTINUOUS
            }

            val keyXfade = buildEdgeCrossfade(z.lowKey, z.highKey, z.fadeLowKey, z.fadeHighKey)
            val velXfade = buildEdgeCrossfade(z.lowVel, z.highVel, z.fadeLowVel, z.fadeHighVel)
            val chokeId = if (pg.voiceGroupIdx >= 0) pg.voiceGroupIdx + 1 else 0
            val rrLen = if (pg.rrMode != RoundRobinMode.NONE && maxRrPos > 1) maxRrPos else 0
            val rrPos = if (rrLen > 1 && pg.cycleClass >= 0) (pg.cycleClass + 1).coerceIn(1, rrLen) else 0

            val filter = pg.filter
            regions.add(
                SamplerRegion(
                    groupIndex = gIdx,
                    loKey = z.lowKey,
                    hiKey = z.highKey,
                    rootKey = z.rootKey,
                    loVel = z.lowVel,
                    hiVel = z.highVel,
                    triggerMode = if (pg.releaseTrigger) TriggerMode.RELEASE else TriggerMode.ATTACK,
                    seqLength = rrLen,
                    seqPosition = rrPos,
                    swLoKey = pg.keyswitchLo,
                    swHiKey = pg.keyswitchHi,
                    swLast = pg.keyswitchLo,
                    velCrossfade = velXfade,
                    keyCrossfade = keyXfade,
                    coarseTune = coarse,
                    fineTuneCents = fineCents,
                    scaleTuning = if (pg.keyTracking) 100f else 0f,
                    buffer = buf,
                    startOffset = startOff,
                    endOffset = endOff,
                    loopStart = loopStart,
                    loopEnd = loopEnd,
                    loopMode = loopMode,
                    loopCrossfadeSamples = loopXfade,
                    direction = if (pg.reverse) SampleDirection.REVERSE else SampleDirection.FORWARD,
                    attenuationLinear = attenLinear,
                    pan = zonePan,
                    ampVelTrack = pg.ampVelTrack,
                    ampEnv = pg.ampEnv,
                    modEnv = pg.modEnv,
                    modEnvToFilterCents = pg.modEnvToFilterCents,
                    modEnvToPitchCents = pg.modEnvToPitchCents,
                    filterType = filter?.type ?: SamplerFilterType.LP_2P,
                    filterCutoffHz = filter?.cutoffHz ?: 20000f,
                    filterResonanceQ = filter?.resonanceQ ?: 0.707f,
                    modLfo = pg.modLfo,
                    vibLfo = pg.vibLfo,
                    groupId = chokeId,
                    offByGroup = chokeId,
                    offMode = OffMode.FAST,
                    modRoutes = pg.modRoutes.toTypedArray()
                )
            )
        }

        if (regions.isEmpty()) return null

        val meta = SamplerInstrumentMetadata(
            name = displayName,
            category = "Kontakt",
            creator = program.author.ifBlank { extracted.soundInfoAuthor.ifBlank { "Native Instruments" } },
            description = program.credits.ifBlank { extracted.soundInfoDescription }
        )

        return SamplerInstrument.build(
            libraryPath = libraryPath,
            bank = bank,
            preset = preset,
            presetName = displayName,
            formatTag = "NKI",
            groups = samplerGroups,
            regions = regions.toTypedArray(),
            keyswitchLabels = keyswitchLabels,
            defaultKeyswitchKey = program.defaultKeyswitch,
            metadata = meta
        )
    }

    // =========================================================================
    // LOW-LEVEL BINARY HELPERS (BOUNDS-SAFE, ZERO EXTERNAL DEPENDENCIES)
    // =========================================================================

    private class ByteReader(
        private val data: ByteArray,
        start: Int = 0,
        var limit: Int = data.size
    ) {
        var pos: Int = start.coerceIn(0, limit)

        fun remaining(): Int = (limit - pos).coerceAtLeast(0)

        fun skip(n: Int) {
            if (n > 0) pos = (pos + n).coerceAtMost(limit)
        }

        fun readUByte(): Int {
            if (pos >= limit) return 0
            return data[pos++].toInt() and 0xFF
        }

        fun readUInt16LE(): Int {
            if (pos + 2 > limit) {
                pos = limit
                return 0
            }
            val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            return v
        }

        fun readInt16LE(): Int = readUInt16LE().toShort().toInt()

        fun readInt32LE(): Int {
            if (pos + 4 > limit) {
                pos = limit
                return 0
            }
            val v = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16) or
                ((data[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }

        fun readUInt32LE(): Long = readInt32LE().toLong() and 0xFFFFFFFFL

        fun readInt64LE(): Long {
            if (pos + 8 > limit) {
                pos = limit
                return 0L
            }
            var r = 0L
            for (i in 7 downTo 0) {
                r = (r shl 8) or (data[pos + i].toLong() and 0xFFL)
            }
            pos += 8
            return r
        }

        fun readFloatLE(): Float = java.lang.Float.intBitsToFloat(readInt32LE())

        fun readDoubleLE(): Double = java.lang.Double.longBitsToDouble(readInt64LE())

        fun readBytes(count: Int): ByteArray {
            val safe = count.coerceIn(0, remaining())
            val out = data.copyOfRange(pos, pos + safe)
            pos += safe
            return out
        }

        fun readAscii(count: Int): String {
            val safe = count.coerceIn(0, remaining())
            val s = String(data, pos, safe, Charsets.US_ASCII)
            pos += safe
            return s
        }

        /** Reads a Kontakt UTF-16LE string prefixed with its u32 character count. */
        fun readUtf16WithLength(): String {
            if (remaining() < 4) return ""
            val charCount = readInt32LE()
            if (charCount <= 0 || charCount > 65536) return ""
            val byteLen = charCount * 2
            if (byteLen > remaining()) {
                pos = limit
                return ""
            }
            val s = String(data, pos, byteLen, Charsets.UTF_16LE)
            pos += byteLen
            val nul = s.indexOf('\u0000')
            return if (nul >= 0) s.substring(0, nul) else s
        }
    }

    private fun inflateZlib(compressed: ByteArray, maxOutBytes: Int): ByteArray? {
        if (compressed.isEmpty() || maxOutBytes <= 0 || maxOutBytes > MAX_PRESET_BLOB_BYTES) return null
        val inflater = Inflater(false)
        return try {
            inflater.setInput(compressed)
            val baos = ByteArrayOutputStream(minOf(maxOutBytes, 65536))
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                    return null
                }
                if (baos.size() + n > maxOutBytes + 4096) return null
                baos.write(buf, 0, n)
            }
            baos.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun decodeFixedUtf16Le(buf: ByteArray): String {
        var end = 0
        while (end + 1 < buf.size) {
            if (buf[end].toInt() == 0 && buf[end + 1].toInt() == 0) break
            end += 2
        }
        return if (end <= 0) "" else String(buf, 0, end, Charsets.UTF_16LE)
    }

    private fun readLengthPrefixedAscii(data: ByteArray, offset: Int): String? {
        if (offset < 0 || offset + 4 > data.size) return null
        val len = readInt32LE(data, offset)
        if (len < 0 || len > 512 || offset + 4 + len > data.size) return null
        for (i in 0 until len) {
            val c = data[offset + 4 + i].toInt() and 0xFF
            if (c < 0x20 || c > 0x7E) return null
        }
        return String(data, offset + 4, len, Charsets.US_ASCII)
    }

    private fun readUInt16LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun readInt32LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun readUInt32LE(b: ByteArray, o: Int): Long = readInt32LE(b, o).toLong() and 0xFFFFFFFFL

    private fun readUInt32(b: ByteArray, o: Int, bigEndian: Boolean): Long {
        val raw = if (bigEndian) {
            ((b[o].toInt() and 0xFF) shl 24) or
                ((b[o + 1].toInt() and 0xFF) shl 16) or
                ((b[o + 2].toInt() and 0xFF) shl 8) or
                (b[o + 3].toInt() and 0xFF)
        } else {
            readInt32LE(b, o)
        }
        return raw.toLong() and 0xFFFFFFFFL
    }

    private fun readInt64LE(b: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 7 downTo 0) {
            r = (r shl 8) or (b[o + i].toLong() and 0xFFL)
        }
        return r
    }

    private fun readInt64LERaf(raf: RandomAccessFile): Long {
        val b = ByteArray(8)
        raf.readFully(b)
        return readInt64LE(b, 0)
    }

    private fun readFloatLE(b: ByteArray, o: Int): Float =
        java.lang.Float.intBitsToFloat(readInt32LE(b, o))

    private fun ratioToSemitones(ratio: Float): Double {
        if (!ratio.isFinite() || ratio <= 0.001f) return 0.0
        return 12.0 * log2(ratio.toDouble())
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
}
