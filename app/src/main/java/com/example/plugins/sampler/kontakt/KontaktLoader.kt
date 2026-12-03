package com.example.plugins.sampler.kontakt

import android.content.Context
import android.net.Uri
import com.example.plugins.sampler.DfdSampleSource
import com.example.plugins.sampler.SamplerFormatLoader
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerPresetRef
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Detected Native Instruments Kontakt container variant (per `KONTAKT_SPEC.md` §2.1–2.2).
 */
enum class KontaktFormatKind {
    KONTAKT_1,
    KONTAKT_1_5,
    KONTAKT_2_TO_4_1,
    KONTAKT_4_2,
    KONTAKT_5_TO_8,
    ENCRYPTED_DRM,
    UNKNOWN
}

data class KontaktDetectionResult(
    val kind: KontaktFormatKind,
    val isBigEndian: Boolean = false,
    val isMulti: Boolean = false,
    val isMonolith: Boolean = false,
    val isEncrypted: Boolean = false,
    val versionLabel: String = "",
    val message: String? = null
) {
    val isSupportedInPart1: Boolean
        get() = kind == KontaktFormatKind.KONTAKT_1 ||
            kind == KontaktFormatKind.KONTAKT_1_5 ||
            kind == KontaktFormatKind.KONTAKT_2_TO_4_1

    val isModernBinary: Boolean
        get() = kind == KontaktFormatKind.KONTAKT_4_2 || kind == KontaktFormatKind.KONTAKT_5_TO_8
}

data class KontaktLoadResult(
    val instrument: SamplerInstrument? = null,
    val missingZoneCount: Int = 0,
    val warningMessage: String? = null,
    val errorMessage: String? = null
)

/**
 * Extension point for Kontakt 4.2–8 binary / NI Container parser (Part 2).
 *
 * Allows plugging in a full FastLZ + NI Container (`hsin`) / K5+ monolith implementation without
 * touching [Kontakt1To4Parser], [NcwDecoder], or the audio engine.
 */
interface KontaktModernParser {
    fun canHandle(detection: KontaktDetectionResult): Boolean
    fun listPresets(file: File, detection: KontaktDetectionResult): List<SamplerPresetRef>
    fun loadInstrument(
        file: File,
        detection: KontaktDetectionResult,
        bank: Int = 0,
        preset: Int = 0,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        safContext: Context? = null,
        safTreeUri: Uri? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): KontaktLoadResult
}

/**
 * Default Part 1 stub for Kontakt 4.2–8 returning clear user-facing Russian status messages.
 */
object StubKontaktModernParser : KontaktModernParser {
    override fun canHandle(detection: KontaktDetectionResult): Boolean = detection.isModernBinary

    override fun listPresets(file: File, detection: KontaktDetectionResult): List<SamplerPresetRef> =
        listOf(
            SamplerPresetRef(
                bank = 0,
                preset = 0,
                name = "${file.nameWithoutExtension} (${detection.versionLabel})",
                sfzFilePath = file.absolutePath
            )
        )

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
        val msg = detection.message ?: when (detection.kind) {
            KontaktFormatKind.KONTAKT_4_2 ->
                "Формат Kontakt 4.2 (бинарный) пока не поддерживается — будет добавлен в следующем обновлении."
            KontaktFormatKind.KONTAKT_5_TO_8 ->
                "Формат Kontakt 5–8 (NI Container) пока не поддерживается — будет добавлен в следующем обновлении."
            else -> "Неподдерживаемая версия формата Kontakt."
        }
        return KontaktLoadResult(errorMessage = msg)
    }
}

/**
 * Pure-Kotlin magic-byte & DRM detector for Native Instruments Kontakt containers
 * (`.nki`, `.nkm`, `.nkx`, `.nicnt`), strictly per `KONTAKT_SPEC.md` §2.1–2.2.
 */
object KontaktDetector {

    // Kontakt 1 magic IDs (read as Big-Endian i32 at 0x00)
    const val MAGIC_K1_NKI_LE: Int = 0x5EE56EB3
    const val MAGIC_K1_NKI_BE: Int = 0xB36EE55E.toInt()
    const val MAGIC_K1_NKM_LE: Int = 0x5AE5D6A4
    const val MAGIC_K1_NKM_BE: Int = 0xA4D6E55A.toInt()

    // Kontakt 1.5 / 2-4.2 magic IDs (read as Big-Endian i32 at 0x00)
    const val MAGIC_K2_NKI_LE: Int = 0x1290A87F
    const val MAGIC_K2_NKI_BE: Int = 0x7FA89012
    const val MAGIC_K2_NKM_LE: Int = 0x01EF85AB
    const val MAGIC_K2_NKM_BE: Int = 0xAB85EF01.toInt()

    // Kontakt 5-8 monolith magic ("/\ N", full 16B: "/\ NI FC MTD  /\")
    const val MAGIC_K5_MONOLITH_PREFIX: Int = 0x2F5C204E
    private val K5_MONOLITH_FULL_ASCII = "/\\ NI FC MTD  /\\"

    // Header version discriminator in Kontakt 2-4.2 (offset 0x08, u16)
    const val HEADER_VERSION_K2_41: Int = 0x0100
    const val HEADER_VERSION_K42: Int = 0x0110

    // NI Container Authorization chunk ID (KONTAKT_SPEC.md §2.2)
    private const val NI_CHUNK_AUTHORIZATION: Int = 106

    fun detect(file: File): KontaktDetectionResult {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext == "nkx" || ext == "nicnt") {
            return KontaktDetectionResult(
                kind = KontaktFormatKind.ENCRYPTED_DRM,
                isEncrypted = true,
                versionLabel = "NI DRM",
                message = "Файл защищён DRM Native Instruments (.$ext) и не может быть загружен."
            )
        }
        if (!file.isFile || file.length() < 16L) {
            return KontaktDetectionResult(
                kind = KontaktFormatKind.UNKNOWN,
                message = "Файл слишком мал или повреждён."
            )
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val toRead = minOf(raf.length(), 256L).toInt()
                val header = ByteArray(toRead)
                raf.readFully(header)
                val base = detectFromHeaderBytes(header, file.name)
                if (base.kind == KontaktFormatKind.KONTAKT_5_TO_8 && !base.isMonolith) {
                    // Inspect NI Container for AUTHORIZATION DRM chunk (ID 106 with pidContent == 1)
                    if (probeNiContainerForAuthorizationDrm(raf)) {
                        return KontaktDetectionResult(
                            kind = KontaktFormatKind.ENCRYPTED_DRM,
                            isBigEndian = false,
                            isMulti = base.isMulti,
                            isMonolith = false,
                            isEncrypted = true,
                            versionLabel = "Kontakt DRM (NKS)",
                            message = "Зашифрованный инструмент Kontakt (NKS DRM) не поддерживается."
                        )
                    }
                }
                base
            }
        } catch (_: Throwable) {
            KontaktDetectionResult(
                kind = KontaktFormatKind.UNKNOWN,
                message = "Не удалось прочитать заголовок файла Kontakt."
            )
        }
    }

    fun detectFromHeaderBytes(header: ByteArray, fileName: String = ""): KontaktDetectionResult {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "nkx" || ext == "nicnt") {
            return KontaktDetectionResult(
                kind = KontaktFormatKind.ENCRYPTED_DRM,
                isEncrypted = true,
                versionLabel = "NI DRM",
                message = "Файл защищён DRM Native Instruments (.$ext) и не может быть загружен."
            )
        }
        if (header.size < 16) {
            return KontaktDetectionResult(
                kind = KontaktFormatKind.UNKNOWN,
                message = "Файл слишком мал для формата Kontakt."
            )
        }

        val isMultiByExt = ext == "nkm"

        // Step 1: Check NI Container magic "hsin" at offset 0x0C..0x0F (Kontakt 5-8)
        if (header[12] == 'h'.code.toByte() &&
            header[13] == 's'.code.toByte() &&
            header[14] == 'i'.code.toByte() &&
            header[15] == 'n'.code.toByte()
        ) {
            return KontaktDetectionResult(
                kind = KontaktFormatKind.KONTAKT_5_TO_8,
                isBigEndian = false,
                isMulti = isMultiByExt,
                isMonolith = false,
                isEncrypted = false,
                versionLabel = "Kontakt 5–8"
            )
        }

        // Step 2: Read Big-Endian i32 typeID at offset 0x00
        val typeId = readInt32BE(header, 0)

        // Check Kontakt 5-8 Monolith ("/\ NI FC MTD  /\")
        if (typeId == MAGIC_K5_MONOLITH_PREFIX) {
            val sig = String(header, 0, minOf(16, header.size), Charsets.US_ASCII)
            if (sig.startsWith(K5_MONOLITH_FULL_ASCII)) {
                return KontaktDetectionResult(
                    kind = KontaktFormatKind.KONTAKT_5_TO_8,
                    isBigEndian = false,
                    isMulti = isMultiByExt,
                    isMonolith = true,
                    isEncrypted = false,
                    versionLabel = "Kontakt 5–8 Monolith"
                )
            }
        }

        return when (typeId) {
            MAGIC_K1_NKI_LE -> KontaktDetectionResult(
                kind = KontaktFormatKind.KONTAKT_1,
                isBigEndian = false,
                isMulti = false,
                versionLabel = "Kontakt 1"
            )
            MAGIC_K1_NKI_BE -> KontaktDetectionResult(
                kind = KontaktFormatKind.KONTAKT_1,
                isBigEndian = true,
                isMulti = false,
                versionLabel = "Kontakt 1 (BE)"
            )
            MAGIC_K1_NKM_LE -> KontaktDetectionResult(
                kind = KontaktFormatKind.KONTAKT_1,
                isBigEndian = false,
                isMulti = true,
                versionLabel = "Kontakt 1 Multi"
            )
            MAGIC_K1_NKM_BE -> KontaktDetectionResult(
                kind = KontaktFormatKind.KONTAKT_1,
                isBigEndian = true,
                isMulti = true,
                versionLabel = "Kontakt 1 Multi (BE)"
            )

            MAGIC_K2_NKI_LE, MAGIC_K2_NKI_BE, MAGIC_K2_NKM_LE, MAGIC_K2_NKM_BE -> {
                val isBe = (typeId == MAGIC_K2_NKI_BE || typeId == MAGIC_K2_NKM_BE)
                val isMulti = (typeId == MAGIC_K2_NKM_LE || typeId == MAGIC_K2_NKM_BE)
                val field04 = readUInt32(header, 0x04, isBe)
                if (field04 == 0x24L) {
                    return KontaktDetectionResult(
                        kind = KontaktFormatKind.KONTAKT_1_5,
                        isBigEndian = isBe,
                        isMulti = isMulti,
                        versionLabel = if (isMulti) "Kontakt 1.5 Multi" else "Kontakt 1.5"
                    )
                }

                val headerVersion = readUInt16(header, 0x08, isBe)
                val isMonolith = if (header.size >= 0x2E) readUInt32(header, 0x2A, isBe) == 1L else false
                if (headerVersion == HEADER_VERSION_K42) {
                    KontaktDetectionResult(
                        kind = KontaktFormatKind.KONTAKT_4_2,
                        isBigEndian = isBe,
                        isMulti = isMulti,
                        isMonolith = isMonolith,
                        versionLabel = if (isMonolith) "Kontakt 4.2 Monolith" else "Kontakt 4.2"
                    )
                } else {
                    KontaktDetectionResult(
                        kind = KontaktFormatKind.KONTAKT_2_TO_4_1,
                        isBigEndian = isBe,
                        isMulti = isMulti,
                        isMonolith = isMonolith,
                        versionLabel = when {
                            isMonolith && isMulti -> "Kontakt 2–4.1 Multi Monolith"
                            isMonolith -> "Kontakt 2–4.1 Monolith"
                            isMulti -> "Kontakt 2–4.1 Multi"
                            else -> "Kontakt 2–4.1"
                        }
                    )
                }
            }

            else -> KontaktDetectionResult(
                kind = KontaktFormatKind.UNKNOWN,
                message = "Неизвестный или повреждённый заголовок файла Kontakt."
            )
        }
    }

    /**
     * Lightweight, bounded scan of an NI Container (`"hsin"`) file to detect an `AUTHORIZATION`
     * chunk (ID `106`) with `pidContent == 1` (NKS DRM license lock) per `KONTAKT_SPEC.md` §2.2.
     */
    private fun probeNiContainerForAuthorizationDrm(raf: RandomAccessFile): Boolean {
        return try {
            val scanLimit = minOf(raf.length(), 256 * 1024L).toInt()
            if (scanLimit < 40) return false
            raf.seek(0L)
            val data = ByteArray(scanLimit)
            raf.readFully(data)

            // Look for "hsin" chunk headers followed by chunkType == 106 (LE i32) and version==1, pidContent==1
            var i = 0
            while (i + 40 <= data.size) {
                if (data[i] == 'h'.code.toByte() &&
                    data[i + 1] == 's'.code.toByte() &&
                    data[i + 2] == 'i'.code.toByte() &&
                    data[i + 3] == 'n'.code.toByte()
                ) {
                    // NI Container chunk header layout:
                    // -12.. -5: chunkSize (u64), -4..-1: chunkVersion (u32), 0..3: "hsin",
                    // +4..+7: chunkType (u32 LE), +8..+11: chunkTypeVersion (u32), ...
                    val chunkType = readInt32LE(data, i + 4)
                    if (chunkType == NI_CHUNK_AUTHORIZATION) {
                        // Look ahead within the next 32 bytes for AuthorizationChunkData: version=1, pidContent=1, numLicenseBlock=1, numPIDs>0
                        var k = i + 8
                        val end = minOf(i + 48, data.size - 16)
                        while (k <= end) {
                            val ver = readInt32LE(data, k)
                            val pidContent = readInt32LE(data, k + 4)
                            val numLic = readInt32LE(data, k + 8)
                            val numPids = readInt32LE(data, k + 12)
                            if (ver == 1 && pidContent == 1 && numLic == 1 && numPids in 1..64) {
                                return true
                            }
                            k += 4
                        }
                    }
                    i += 4
                } else {
                    i++
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun readInt32BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun readInt32LE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun readUInt16(b: ByteArray, o: Int, isBe: Boolean): Int =
        if (isBe) {
            ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        } else {
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        }

    private fun readUInt32(b: ByteArray, o: Int, isBe: Boolean): Long {
        val raw = if (isBe) readInt32BE(b, o) else readInt32LE(b, o)
        return raw.toLong() and 0xFFFFFFFFL
    }
}

/**
 * Thread-safe diagnostic store recording the latest user-facing error or warning message
 * from Kontakt loads so [com.example.plugins.sampler.AuraSamplerInstance] can report exact
 * reasons (e.g., DRM lock, Kontakt 4.2–8 stub, missing samples) to the UI without changing
 * the [SamplerFormatLoader] return signature.
 */
object KontaktLoadDiagnostics {
    data class Diagnostic(
        val message: String,
        val isError: Boolean
    )

    private val map = ConcurrentHashMap<String, Diagnostic>()

    private fun key(path: String, bank: Int, preset: Int): String = "$path|$bank|$preset"

    fun record(path: String, bank: Int, preset: Int, message: String?, isError: Boolean) {
        val k = key(path, bank, preset)
        if (message.isNullOrBlank()) {
            map.remove(k)
        } else {
            map[k] = Diagnostic(message, isError)
        }
    }

    fun get(path: String?, bank: Int, preset: Int): Diagnostic? {
        if (path.isNullOrBlank()) return null
        return map[key(path, bank, preset)]
    }

    fun clearForPath(path: String) {
        val prefix = "$path|"
        map.keys.removeIf { it.startsWith(prefix) }
    }
}

/**
 * Unified Kontakt entry point routing by magic bytes between:
 * - **Kontakt 1 / 1.5 / 2–4.1** -> [Kontakt1To4Parser]
 * - **Kontakt 4.2–8** -> pluggable [KontaktModernParser] (Part 2; defaults to [StubKontaktModernParser])
 * - **DRM / `.nkx` / `.nicnt`** -> clean Russian rejection without crashes.
 */
object KontaktLoader {

    @Volatile
    private var modernParser: KontaktModernParser = KontaktModernParserImpl

    fun registerModernParser(parser: KontaktModernParser) {
        modernParser = parser
    }

    fun resetModernParserToDefault() {
        modernParser = KontaktModernParserImpl
    }

    fun detect(file: File): KontaktDetectionResult = KontaktDetector.detect(file)

    fun isKontaktFile(file: File): Boolean {
        if (!file.isFile) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext == "nki" || ext == "nkm"
    }

    fun findKontaktFilesInDir(dir: File): List<File> {
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown().maxDepth(4)
            .filter {
                it.isFile &&
                    !it.name.startsWith("._") &&
                    (it.extension.equals("nki", ignoreCase = true) ||
                        it.extension.equals("nkm", ignoreCase = true))
            }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
    }

    fun listPresets(file: File): List<SamplerPresetRef> {
        if (file.isDirectory) {
            return findKontaktFilesInDir(file).mapIndexed { idx, nki ->
                SamplerPresetRef(
                    bank = 0,
                    preset = idx.coerceAtMost(127),
                    name = nki.nameWithoutExtension,
                    sfzFilePath = nki.absolutePath
                )
            }
        }
        if (!file.isFile) return emptyList()
        val detection = KontaktDetector.detect(file)
        return when {
            detection.isSupportedInPart1 -> {
                val parsed = Kontakt1To4Parser.listPresets(file, detection)
                parsed.ifEmpty {
                    listOf(SamplerPresetRef(0, 0, file.nameWithoutExtension, file.absolutePath))
                }
            }
            detection.isModernBinary -> modernParser.listPresets(file, detection)
            else -> emptyList()
        }
    }

    fun loadInstrument(
        file: File,
        bank: Int = 0,
        preset: Int = 0,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        safContext: Context? = null,
        safTreeUri: Uri? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): KontaktLoadResult {
        if (file.isDirectory) {
            val nkiFiles = findKontaktFilesInDir(file)
            if (nkiFiles.isEmpty()) {
                return KontaktLoadResult(errorMessage = "В папке не найдены файлы .nki / .nkm")
            }
            val safeIdx = preset.coerceIn(0, nkiFiles.lastIndex)
            val chosen = nkiFiles[safeIdx]
            val inner = loadSingleFile(
                file = chosen,
                bank = bank,
                preset = 0,
                preloadFrames = preloadFrames,
                safContext = safContext,
                safTreeUri = safTreeUri,
                onProgress = onProgress
            )
            // Keep libraryPath pointing to the container folder so SamplerTelemetry matches UI
            val remapped = inner.instrument?.let { inst ->
                SamplerInstrument.build(
                    libraryPath = file.absolutePath,
                    bank = bank,
                    preset = safeIdx,
                    presetName = inst.presetName,
                    formatTag = inst.formatTag,
                    groups = inst.groups,
                    regions = inst.regions,
                    keyswitchLabels = inst.keyswitchLabels,
                    defaultKeyswitchKey = inst.defaultKeyswitchKey,
                    initialCcValues = inst.initialCcValues,
                    ccLabels = inst.ccLabels,
                    metadata = inst.metadata,
                    engineExtension = inst.engineExtension,
                    liveGroupState = inst.liveGroupState,
                    groupAnalysis = inst.groupAnalysis
                )
            }
            val result = inner.copy(instrument = remapped)
            recordDiagnostic(file.absolutePath, bank, preset, result)
            return result
        }

        val result = loadSingleFile(
            file = file,
            bank = bank,
            preset = preset,
            preloadFrames = preloadFrames,
            safContext = safContext,
            safTreeUri = safTreeUri,
            onProgress = onProgress
        )
        recordDiagnostic(file.absolutePath, bank, preset, result)
        return result
    }

    private fun loadSingleFile(
        file: File,
        bank: Int,
        preset: Int,
        preloadFrames: Int,
        safContext: Context?,
        safTreeUri: Uri?,
        onProgress: ((Float, String) -> Unit)?
    ): KontaktLoadResult {
        val detection = KontaktDetector.detect(file)
        return when {
            detection.kind == KontaktFormatKind.ENCRYPTED_DRM -> {
                KontaktLoadResult(
                    errorMessage = detection.message
                        ?: "Зашифрованный файл Kontakt (DRM) не поддерживается."
                )
            }
            detection.isSupportedInPart1 -> {
                Kontakt1To4Parser.loadInstrument(
                    file = file,
                    detection = detection,
                    bank = bank,
                    preset = preset,
                    preloadFrames = preloadFrames,
                    safContext = safContext,
                    safTreeUri = safTreeUri,
                    onProgress = onProgress
                )
            }
            detection.isModernBinary -> {
                modernParser.loadInstrument(
                    file = file,
                    detection = detection,
                    bank = bank,
                    preset = preset,
                    preloadFrames = preloadFrames,
                    safContext = safContext,
                    safTreeUri = safTreeUri,
                    onProgress = onProgress
                )
            }
            else -> {
                KontaktLoadResult(
                    errorMessage = detection.message
                        ?: "Не удалось распознать формат Kontakt (.nki / .nkm)."
                )
            }
        }
    }

    private fun recordDiagnostic(path: String, bank: Int, preset: Int, result: KontaktLoadResult) {
        when {
            !result.errorMessage.isNullOrBlank() ->
                KontaktLoadDiagnostics.record(path, bank, preset, result.errorMessage, isError = true)
            !result.warningMessage.isNullOrBlank() ->
                KontaktLoadDiagnostics.record(path, bank, preset, result.warningMessage, isError = false)
            else ->
                KontaktLoadDiagnostics.record(path, bank, preset, null, isError = false)
        }
    }
}

/**
 * [SamplerFormatLoader] registration adapter plugging Native Instruments Kontakt (`.nki`, `.nkm`,
 * and folders containing `.nki`/`.nkm` + `Samples/`) into [com.example.plugins.sampler.SamplerFormatRegistry].
 */
object KontaktFormatLoader : SamplerFormatLoader {
    override val formatTag: String = "NKI"
    override val supportedExtensions: Set<String> = setOf("nki", "nkm")

    override fun canHandle(file: File): Boolean {
        if (file.isFile) {
            val ext = file.extension.lowercase(Locale.ROOT)
            return ext == "nki" || ext == "nkm" || ext == "nkx" || ext == "nicnt"
        }
        if (file.isDirectory) {
            return KontaktLoader.findKontaktFilesInDir(file).isNotEmpty()
        }
        return false
    }

    override fun listPresets(file: File): List<SamplerPresetRef> =
        KontaktLoader.listPresets(file)

    override fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? =
        KontaktLoader.loadInstrument(
            file = file,
            bank = bank,
            preset = preset,
            onProgress = onProgress
        ).instrument
}
