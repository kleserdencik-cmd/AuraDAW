package com.example.plugins.sampler

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.plugins.sampler.kontakt.KontaktDetector
import com.example.plugins.sampler.kontakt.KontaktFormatKind
import com.example.plugins.sampler.kontakt.KontaktLoadDiagnostics
import com.example.plugins.sampler.kontakt.KontaktLoader
import com.example.plugins.sampler.kontakt.SamplerLiveGroupRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Local library storage manager for AuraSampler (zero-permission Android SAF compliant).
 *
 * Delegates format preset listing & instrument loading to [SamplerFormatRegistry] so all current
 * (`.sf2`, `.sfz`) and future formats (SFZ v2, `.sf3`, Decent Sampler `.dspreset`, `.nki`)
 * map cleanly into [SamplerInstrument].
 */
object SamplerLibraryManager {

    private const val ROOT_DIR_NAME = "aura_libraries"
    private const val SF2_SUBDIR = "sf2"
    private const val SFZ_SUBDIR = "sfz"
    private const val MULTISAMPLE_SUBDIR = "multisample"
    private const val DECENT_SUBDIR = "decent"
    private const val KONTAKT_SUBDIR = "kontakt"
    private const val INDEX_FILE_NAME = "index.json"

    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var rootDir: File? = null

    private val _libraries = MutableStateFlow<List<SamplerLibraryEntry>>(emptyList())
    val libraries: StateFlow<List<SamplerLibraryEntry>> = _libraries.asStateFlow()

    fun init(context: Context) {
        try {
            SamplerDfdDiskCache.init(context)
            val dir = File(context.applicationContext.filesDir, ROOT_DIR_NAME)
            if (!dir.exists()) dir.mkdirs()
            File(dir, SF2_SUBDIR).mkdirs()
            File(dir, SFZ_SUBDIR).mkdirs()
            File(dir, MULTISAMPLE_SUBDIR).mkdirs()
            File(dir, DECENT_SUBDIR).mkdirs()
            File(dir, KONTAKT_SUBDIR).mkdirs()
            rootDir = dir
            reloadIndexInternal(dir)
        } catch (_: Throwable) {
        }
    }

    /**
     * Launches a cancellable asynchronous instrument/preset load on [Dispatchers.IO].
     */
    fun launchInstrumentLoad(block: suspend () -> Unit): Job = loaderScope.launch {
        try {
            block()
        } catch (_: CancellationException) {
            // Superseded by a newer library/preset selection
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
        } catch (_: Throwable) {
        }
    }

    fun submitBackgroundLoad(task: () -> Unit) {
        launchInstrumentLoad { task() }
    }

    fun refresh(context: Context) {
        if (rootDir == null) init(context)
        else try { reloadIndexInternal(rootDir!!) } catch (_: Throwable) {}
    }

    suspend fun importSf2(context: Context, uri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        val peekName = queryDisplayName(context, uri).orEmpty().lowercase()
        if (peekName.endsWith(".multisample")) {
            return@withContext importMultisample(context, uri)
        }
        if (peekName.endsWith(".dslibrary") || peekName.endsWith(".dspreset")) {
            return@withContext importDecentLibrary(context, uri)
        }
        if (peekName.endsWith(".nki") || peekName.endsWith(".nkm") ||
            peekName.endsWith(".nkx") || peekName.endsWith(".nicnt")
        ) {
            return@withContext importKontaktFile(context, uri)
        }
        runCatching {
            if (rootDir == null) init(context)
            val sf2Dir = File(rootDir!!, SF2_SUBDIR).apply { mkdirs() }
            val rawName = queryDisplayName(context, uri) ?: "SoundFont_${System.currentTimeMillis()}.sf2"
            val rawIsSf3 = rawName.lowercase().endsWith(".sf3")
            val baseName = sanitizeName(rawName.substringBeforeLast('.'))
            var target = uniqueFile(sf2Dir, baseName, if (rawIsSf3) "sf3" else "sf2")

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 32768).use { output ->
                        input.copyTo(output, 32768)
                    }
                } ?: error("Не удалось открыть выбранный .sf2/.sf3 файл")

                if (!SoundFont2Parser.isValidSf2Header(target)) {
                    target.delete()
                    error("Файл не является корректным SoundFont (.sf2 / .sf3)")
                }

                val meta = SoundFont2Parser.parseMetadata(target)
                if (meta == null || meta.presetRefs.isEmpty()) {
                    target.delete()
                    error("Не удалось прочитать пресеты в SoundFont (повреждённый или неподдерживаемый формат)")
                }

                val isSf3 = rawIsSf3 || meta.isSf3
                if (isSf3 && !target.extension.equals("sf3", ignoreCase = true)) {
                    val sf3Target = uniqueFile(sf2Dir, baseName, "sf3")
                    if (target.renameTo(sf3Target)) {
                        SoundFont2Parser.invalidateCache(target.absolutePath)
                        target = sf3Target
                    }
                }

                val displayName = meta.bankName.takeIf { it.isNotBlank() } ?: baseName
                val entry = SamplerLibraryEntry(
                    id = UUID.randomUUID().toString(),
                    name = displayName,
                    format = if (isSf3) SamplerLibraryFormat.SF3 else SamplerLibraryFormat.SF2,
                    filePath = target.absolutePath,
                    sizeBytes = target.length()
                )
                addEntryAndPersist(entry)
                entry
            } catch (t: Throwable) {
                if (target.exists()) target.delete()
                if (t is OutOfMemoryError) {
                    SamplerSampleCache.clear()
                    error("Недостаточно памяти для импорта этого SoundFont файла")
                }
                throw t
            }
        }
    }

    suspend fun importSfzZip(context: Context, uri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (rootDir == null) init(context)
            val sfzRoot = File(rootDir!!, SFZ_SUBDIR).apply { mkdirs() }
            val rawName = queryDisplayName(context, uri) ?: "SFZ_Library_${System.currentTimeMillis()}.zip"
            val libName = sanitizeName(rawName.substringBeforeLast('.'))
            val destDir = uniqueDir(sfzRoot, libName)
            destDir.mkdirs()

            val canonicalRoot = destDir.canonicalPath + File.separator
            var extractedAny = false

            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(BufferedInputStream(input, 32768)).use { zis ->
                    val buffer = ByteArray(16384)
                    while (true) {
                        val ze = zis.nextEntry ?: break
                        val normEntry = ze.name.replace('\\', '/').trimStart('/')
                        if (normEntry.isEmpty() || normEntry.startsWith("__MACOSX/") || normEntry.contains("/._")) {
                            zis.closeEntry()
                            continue
                        }
                        val outFile = File(destDir, normEntry)
                        // Zip-Slip path traversal protection
                        if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                            zis.closeEntry()
                            continue
                        }
                        if (ze.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile), 16384).use { bos ->
                                while (true) {
                                    val r = zis.read(buffer)
                                    if (r <= 0) break
                                    bos.write(buffer, 0, r)
                                }
                            }
                            extractedAny = true
                        }
                        zis.closeEntry()
                    }
                }
            } ?: error("Не удалось открыть .zip архив")

            val sfzFiles = findSfzFiles(destDir)
            val dsFiles = DecentSamplerLoader.findPresetFilesInDir(destDir)
            val nkiFiles = KontaktLoader.findKontaktFilesInDir(destDir)
            if (!extractedAny || (sfzFiles.isEmpty() && dsFiles.isEmpty() && nkiFiles.isEmpty())) {
                destDir.deleteRecursively()
                error("В архиве не найден файл .sfz, .dspreset или .nki")
            }

            val detectedFormat = when {
                sfzFiles.isNotEmpty() -> SamplerLibraryFormat.SFZ
                dsFiles.isNotEmpty() -> SamplerLibraryFormat.DECENT_SAMPLER
                else -> SamplerLibraryFormat.NKI
            }
            val totalSize = computeDirSize(destDir)
            val entry = SamplerLibraryEntry(
                id = UUID.randomUUID().toString(),
                name = libName,
                format = detectedFormat,
                filePath = destDir.absolutePath,
                sizeBytes = totalSize
            )
            addEntryAndPersist(entry)
            entry
        }
    }

    suspend fun importSfzFolder(context: Context, treeUri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (rootDir == null) init(context)
            val sfzRoot = File(rootDir!!, SFZ_SUBDIR).apply { mkdirs() }
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val folderTitle = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "SFZ_Folder" }
            val libName = sanitizeName(folderTitle)
            val destDir = uniqueDir(sfzRoot, libName)
            destDir.mkdirs()

            copyDocumentTreeRecursive(context, treeUri, rootDocId, destDir, depth = 0)

            val sfzFiles = findSfzFiles(destDir)
            val dsFiles = DecentSamplerLoader.findPresetFilesInDir(destDir)
            val nkiFiles = KontaktLoader.findKontaktFilesInDir(destDir)
            if (sfzFiles.isEmpty() && dsFiles.isEmpty() && nkiFiles.isEmpty()) {
                destDir.deleteRecursively()
                error("В выбранной папке не найден файл .sfz, .dspreset или .nki")
            }

            val detectedFormat = when {
                sfzFiles.isNotEmpty() -> SamplerLibraryFormat.SFZ
                dsFiles.isNotEmpty() -> SamplerLibraryFormat.DECENT_SAMPLER
                else -> SamplerLibraryFormat.NKI
            }
            val totalSize = computeDirSize(destDir)
            val entry = SamplerLibraryEntry(
                id = UUID.randomUUID().toString(),
                name = libName,
                format = detectedFormat,
                filePath = destDir.absolutePath,
                sizeBytes = totalSize
            )
            addEntryAndPersist(entry)
            entry
        }
    }

    suspend fun importMultisample(context: Context, uri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (rootDir == null) init(context)
            val msDir = File(rootDir!!, MULTISAMPLE_SUBDIR).apply { mkdirs() }
            val rawName = queryDisplayName(context, uri) ?: "Instrument_${System.currentTimeMillis()}.multisample"
            val baseName = sanitizeName(rawName.substringBeforeLast('.'))
            val target = uniqueFile(msDir, baseName, "multisample")

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 65536).use { output ->
                        input.copyTo(output, 65536)
                    }
                } ?: error("Не удалось открыть выбранный .multisample файл")

                if (!MultisampleLoader.isMultisampleZip(target)) {
                    target.delete()
                    error("Файл не является корректным .multisample архивом (отсутствует multisample.xml)")
                }

                val meta = MultisampleLoader.readMetadata(target)
                val displayName = meta?.name?.takeIf { it.isNotBlank() } ?: baseName
                val entry = SamplerLibraryEntry(
                    id = UUID.randomUUID().toString(),
                    name = displayName,
                    format = SamplerLibraryFormat.MULTISAMPLE,
                    filePath = target.absolutePath,
                    sizeBytes = target.length()
                )
                addEntryAndPersist(entry)
                entry
            } catch (t: Throwable) {
                if (target.exists()) target.delete()
                throw t
            }
        }
    }

    /**
     * Allocates a unique local `.multisample` destination inside managed AuraDAW library storage.
     */
    fun createManagedMultisampleTarget(context: Context, baseName: String): File {
        if (rootDir == null) init(context)
        val msDir = File(rootDir!!, MULTISAMPLE_SUBDIR).apply { mkdirs() }
        return uniqueFile(msDir, sanitizeName(baseName), "multisample")
    }

    /**
     * Registers a newly generated `.multisample` file (e.g. from Folder Auto-Mapper) into the library list.
     */
    suspend fun registerSavedMultisample(
        context: Context,
        file: File,
        displayName: String? = null
    ): SamplerLibraryEntry = withContext(Dispatchers.IO) {
        if (rootDir == null) init(context)
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: MultisampleLoader.readMetadata(file)?.name?.takeIf { it.isNotBlank() }
            ?: file.nameWithoutExtension
        val entry = SamplerLibraryEntry(
            id = UUID.randomUUID().toString(),
            name = name,
            format = SamplerLibraryFormat.MULTISAMPLE,
            filePath = file.absolutePath,
            sizeBytes = file.length()
        )
        addEntryAndPersist(entry)
        entry
    }

    suspend fun importDecentLibrary(context: Context, uri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (rootDir == null) init(context)
            val dsDir = File(rootDir!!, DECENT_SUBDIR).apply { mkdirs() }
            val rawName = queryDisplayName(context, uri) ?: "Decent_${System.currentTimeMillis()}.dslibrary"
            val lower = rawName.lowercase()
            val ext = if (lower.endsWith(".dspreset")) "dspreset" else "dslibrary"
            val baseName = sanitizeName(rawName.substringBeforeLast('.'))
            val target = uniqueFile(dsDir, baseName, ext)

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 65536).use { output ->
                        input.copyTo(output, 65536)
                    }
                } ?: error("Не удалось открыть выбранный Decent Sampler файл")

                val presets = DecentSamplerLoader.listPresets(target)
                if (presets.isEmpty()) {
                    target.delete()
                    error("В файле не найдено ни одного .dspreset (повреждённый .dslibrary/.dspreset)")
                }

                val displayName = baseName.ifBlank { presets.first().name }
                val entry = SamplerLibraryEntry(
                    id = UUID.randomUUID().toString(),
                    name = displayName,
                    format = SamplerLibraryFormat.DECENT_SAMPLER,
                    filePath = target.absolutePath,
                    sizeBytes = target.length()
                )
                addEntryAndPersist(entry)
                entry
            } catch (t: Throwable) {
                if (target.exists()) target.delete()
                throw t
            }
        }
    }

    suspend fun importKontaktFile(context: Context, uri: Uri): Result<SamplerLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (rootDir == null) init(context)
            val rawName = queryDisplayName(context, uri) ?: "Kontakt_${System.currentTimeMillis()}.nki"
            val lower = rawName.lowercase()
            if (lower.endsWith(".nkx") || lower.endsWith(".nicnt")) {
                error("Файл защищён DRM Native Instruments (.nkx / .nicnt) и не поддерживается.")
            }
            val nkiDir = File(rootDir!!, KONTAKT_SUBDIR).apply { mkdirs() }
            val ext = if (lower.endsWith(".nkm")) "nkm" else "nki"
            val baseName = sanitizeName(rawName.substringBeforeLast('.'))
            val target = uniqueFile(nkiDir, baseName, ext)

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(target), 65536).use { output ->
                        input.copyTo(output, 65536)
                    }
                } ?: error("Не удалось открыть выбранный файл Kontakt")

                val detection = KontaktDetector.detect(target)
                when {
                    detection.kind == KontaktFormatKind.ENCRYPTED_DRM -> {
                        target.delete()
                        error(detection.message ?: "Зашифрованный инструмент Kontakt (DRM) не поддерживается.")
                    }
                    detection.kind == KontaktFormatKind.UNKNOWN -> {
                        target.delete()
                        error(detection.message ?: "Файл не является корректным инструментом Kontakt (.nki / .nkm).")
                    }
                    detection.isModernBinary -> {
                        val presets = KontaktLoader.listPresets(target)
                        if (presets.isEmpty()) {
                            target.delete()
                            error(
                                detection.message
                                    ?: "Зашифрованный или повреждённый файл ${detection.versionLabel} не поддерживается."
                            )
                        }
                        val displayName = presets.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: baseName
                        val entry = SamplerLibraryEntry(
                            id = UUID.randomUUID().toString(),
                            name = displayName,
                            format = SamplerLibraryFormat.NKI,
                            filePath = target.absolutePath,
                            sizeBytes = target.length()
                        )
                        addEntryAndPersist(entry)
                        entry
                    }
                    else -> {
                        val presets = KontaktLoader.listPresets(target)
                        val displayName = presets.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: baseName
                        val entry = SamplerLibraryEntry(
                            id = UUID.randomUUID().toString(),
                            name = displayName,
                            format = SamplerLibraryFormat.NKI,
                            filePath = target.absolutePath,
                            sizeBytes = target.length()
                        )
                        addEntryAndPersist(entry)
                        entry
                    }
                }
            } catch (t: Throwable) {
                if (target.exists()) target.delete()
                throw t
            }
        }
    }

    suspend fun importAnyFile(context: Context, uri: Uri): Result<SamplerLibraryEntry> {
        val name = queryDisplayName(context, uri).orEmpty().lowercase()
        return when {
            name.endsWith(".nki") || name.endsWith(".nkm") || name.endsWith(".nkx") || name.endsWith(".nicnt") ->
                importKontaktFile(context, uri)
            name.endsWith(".dslibrary") || name.endsWith(".dspreset") -> importDecentLibrary(context, uri)
            name.endsWith(".multisample") -> importMultisample(context, uri)
            name.endsWith(".zip") -> importSfzZip(context, uri)
            name.endsWith(".sf2") || name.endsWith(".sf3") -> importSf2(context, uri)
            else -> {
                val sfAttempt = importSf2(context, uri)
                if (sfAttempt.isSuccess) return sfAttempt
                val msAttempt = importMultisample(context, uri)
                if (msAttempt.isSuccess) return msAttempt
                val dsAttempt = importDecentLibrary(context, uri)
                if (dsAttempt.isSuccess) return dsAttempt
                val nkiAttempt = importKontaktFile(context, uri)
                if (nkiAttempt.isSuccess) return nkiAttempt
                importSfzZip(context, uri)
            }
        }
    }

    suspend fun deleteLibrary(entry: SamplerLibraryEntry) = withContext(Dispatchers.IO) {
        val target = File(entry.filePath)
        if (target.exists()) {
            if (target.isDirectory) target.deleteRecursively() else target.delete()
        }
        SoundFont2Parser.invalidateCache(entry.filePath)
        SamplerSampleCache.clearForPathPrefix(entry.filePath)
        DecentUiRegistry.clearForPath(entry.filePath)
        DecentBitmapCache.clearForContainer(entry.filePath)
        KontaktLoadDiagnostics.clearForPath(entry.filePath)
        SamplerLiveGroupRegistry.clearForPath(entry.filePath)
        val updated = _libraries.value.filterNot { it.id == entry.id }
        _libraries.value = updated
        persistIndex(updated)
    }

    suspend fun listPresets(libraryPath: String): List<SamplerPresetRef> = withContext(Dispatchers.IO) {
        listPresetsBlocking(libraryPath)
    }

    fun listPresetsBlocking(libraryPath: String): List<SamplerPresetRef> {
        if (libraryPath.isBlank()) return emptyList()
        return try {
            val f = File(libraryPath)
            if (!f.exists()) return emptyList()
            SamplerFormatRegistry.findLoader(f)?.listPresets(f).orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Synchronous unified instrument loader routed through [SamplerFormatRegistry].
     */
    fun loadInstrumentBlocking(
        libraryPath: String,
        bank: Int = 0,
        preset: Int = 0,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        if (libraryPath.isBlank()) return null
        return try {
            val f = File(libraryPath)
            if (!f.exists()) return null
            SamplerFormatRegistry.findLoader(f)?.loadInstrument(f, bank, preset, onProgress)
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Backward-compatible synchronous preset loader wrapping [loadInstrumentBlocking].
     */
    fun loadPresetBlocking(libraryPath: String, bank: Int = 0, preset: Int = 0): LoadedSamplerPreset? =
        loadInstrumentBlocking(libraryPath, bank, preset)?.let { LoadedSamplerPreset.fromInstrument(it) }

    fun resolveDisplayLabel(libraryPath: String?, presetId: String?): String? {
        if (libraryPath.isNullOrBlank()) return null
        val (bank, preset) = SamplerPresetRef.parseBankPreset(presetId)
        SamplerTelemetry.getMeta(libraryPath, bank, preset)?.let { meta ->
            if (meta.presetName.isNotBlank()) return meta.presetName
        }
        val entry = _libraries.value.firstOrNull { it.filePath == libraryPath }
        return entry?.name ?: File(libraryPath).nameWithoutExtension.takeIf { it.isNotBlank() }
    }

    private fun copyDocumentTreeRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        destDir: File,
        depth: Int
    ) {
        if (depth > 6) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                val childName = if (nameCol >= 0) cursor.getString(nameCol) ?: continue else continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                if (childName.startsWith("._") || childName == ".DS_Store") continue

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val subDir = File(destDir, childName).apply { mkdirs() }
                    copyDocumentTreeRecursive(context, treeUri, childId, subDir, depth + 1)
                } else {
                    val lower = childName.lowercase()
                    if (lower.endsWith(".sfz") || lower.endsWith(".dspreset") || lower.endsWith(".nki") ||
                        lower.endsWith(".nkm") || lower.endsWith(".ncw") || lower.endsWith(".wav") ||
                        lower.endsWith(".flac") || lower.endsWith(".ogg") || lower.endsWith(".oga") ||
                        lower.endsWith(".aif") || lower.endsWith(".aiff") || lower.endsWith(".aifc") ||
                        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                        lower.endsWith(".txt") || lower.endsWith(".sfzh") || lower.endsWith(".inc")
                    ) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val outFile = File(destDir, childName)
                        context.contentResolver.openInputStream(docUri)?.use { input ->
                            BufferedOutputStream(FileOutputStream(outFile), 16384).use { output ->
                                input.copyTo(output, 16384)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun findSfzFiles(dir: File): List<File> =
        dir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.extension.equals("sfz", ignoreCase = true) && !it.name.startsWith("._") }
            .sortedBy { it.name.lowercase() }
            .toList()

    private fun computeDirSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun addEntryAndPersist(entry: SamplerLibraryEntry) {
        val next = listOf(entry) + _libraries.value.filterNot { it.filePath == entry.filePath }
        _libraries.value = next
        persistIndex(next)
    }

    private fun reloadIndexInternal(dir: File) {
        val indexFile = File(dir, INDEX_FILE_NAME)
        val loaded = ArrayList<SamplerLibraryEntry>()
        if (indexFile.exists()) {
            try {
                val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("filePath")
                    if (path.isBlank() || !File(path).exists()) continue
                    val fmt = when (o.optString("format")) {
                        "SFZ" -> SamplerLibraryFormat.SFZ
                        "SF3" -> SamplerLibraryFormat.SF3
                        "MULTISAMPLE" -> SamplerLibraryFormat.MULTISAMPLE
                        "DECENT_SAMPLER" -> SamplerLibraryFormat.DECENT_SAMPLER
                        "NKI" -> SamplerLibraryFormat.NKI
                        else -> SamplerLibraryFormat.SF2
                    }
                    loaded.add(
                        SamplerLibraryEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = o.optString("name").ifBlank { File(path).nameWithoutExtension },
                            format = fmt,
                            filePath = path,
                            sizeBytes = o.optLong("sizeBytes", File(path).let { if (it.isDirectory) computeDirSize(it) else it.length() }),
                            addedAtMs = o.optLong("addedAtMs", 0L)
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
        val knownPaths = loaded.map { it.filePath }.toHashSet()
        File(dir, SF2_SUBDIR).listFiles()?.filter {
            it.isFile && (it.extension.equals("sf2", ignoreCase = true) || it.extension.equals("sf3", ignoreCase = true))
        }?.forEach { f ->
            if (f.absolutePath !in knownPaths) {
                val fmt = if (f.extension.equals("sf3", ignoreCase = true)) SamplerLibraryFormat.SF3 else SamplerLibraryFormat.SF2
                loaded.add(SamplerLibraryEntry(UUID.randomUUID().toString(), f.nameWithoutExtension, fmt, f.absolutePath, f.length(), f.lastModified()))
            }
        }
        File(dir, SFZ_SUBDIR).listFiles()?.filter { it.isDirectory }?.forEach { d ->
            if (d.absolutePath !in knownPaths) {
                val hasSfz = findSfzFiles(d).isNotEmpty()
                val hasDs = !hasSfz && DecentSamplerLoader.findPresetFilesInDir(d).isNotEmpty()
                val hasNki = !hasSfz && !hasDs && KontaktLoader.findKontaktFilesInDir(d).isNotEmpty()
                if (hasSfz || hasDs || hasNki) {
                    val fmt = when {
                        hasSfz -> SamplerLibraryFormat.SFZ
                        hasDs -> SamplerLibraryFormat.DECENT_SAMPLER
                        else -> SamplerLibraryFormat.NKI
                    }
                    loaded.add(SamplerLibraryEntry(UUID.randomUUID().toString(), d.name, fmt, d.absolutePath, computeDirSize(d), d.lastModified()))
                }
            }
        }
        File(dir, MULTISAMPLE_SUBDIR).listFiles()?.filter {
            it.isFile && it.extension.equals("multisample", ignoreCase = true)
        }?.forEach { f ->
            if (f.absolutePath !in knownPaths) {
                val msName = MultisampleLoader.readMetadata(f)?.name?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension
                loaded.add(SamplerLibraryEntry(UUID.randomUUID().toString(), msName, SamplerLibraryFormat.MULTISAMPLE, f.absolutePath, f.length(), f.lastModified()))
            }
        }
        File(dir, DECENT_SUBDIR).listFiles()?.filter {
            it.isFile && (it.extension.equals("dslibrary", ignoreCase = true) || it.extension.equals("dspreset", ignoreCase = true))
        }?.forEach { f ->
            if (f.absolutePath !in knownPaths) {
                loaded.add(SamplerLibraryEntry(UUID.randomUUID().toString(), f.nameWithoutExtension, SamplerLibraryFormat.DECENT_SAMPLER, f.absolutePath, f.length(), f.lastModified()))
            }
        }
        File(dir, KONTAKT_SUBDIR).listFiles()?.filter {
            it.isFile && (it.extension.equals("nki", ignoreCase = true) || it.extension.equals("nkm", ignoreCase = true))
        }?.forEach { f ->
            if (f.absolutePath !in knownPaths) {
                loaded.add(SamplerLibraryEntry(UUID.randomUUID().toString(), f.nameWithoutExtension, SamplerLibraryFormat.NKI, f.absolutePath, f.length(), f.lastModified()))
            }
        }
        _libraries.value = loaded.sortedByDescending { it.addedAtMs }
    }

    private fun persistIndex(entries: List<SamplerLibraryEntry>) {
        val dir = rootDir ?: return
        try {
            val arr = JSONArray()
            for (e in entries) {
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("name", e.name)
                        put("format", e.format.name)
                        put("filePath", e.filePath)
                        put("sizeBytes", e.sizeBytes)
                        put("addedAtMs", e.addedAtMs)
                    }
                )
            }
            File(dir, INDEX_FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/')
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/')
        }
    }

    private fun sanitizeName(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Zа-яА-Я0-9_\\- ]"), "_").ifBlank { "Library" }.take(48)

    private fun uniqueFile(dir: File, base: String, ext: String): File {
        var f = File(dir, "$base.$ext")
        var n = 2
        while (f.exists()) {
            f = File(dir, "${base}_$n.$ext")
            n++
        }
        return f
    }

    private fun uniqueDir(dir: File, base: String): File {
        var d = File(dir, base)
        var n = 2
        while (d.exists()) {
            d = File(dir, "${base}_$n")
            n++
        }
        return d
    }
}
