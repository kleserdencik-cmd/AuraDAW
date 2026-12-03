package com.example.plugins.sampler.kontakt

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.plugins.sampler.AndroidAudioSampleDecoder
import com.example.plugins.sampler.DfdSampleSource
import com.example.plugins.sampler.MultisampleLoader
import com.example.plugins.sampler.SampleBuffer
import com.example.plugins.sampler.SamplerDfdDiskCache
import com.example.plugins.sampler.WavSampleDecoder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

sealed class KontaktSampleSource {
    abstract val cacheKey: String
    abstract val displayName: String

    data class MonolithSlice(
        val containerFile: File,
        val offsetBytes: Long,
        val lengthBytes: Long,
        override val displayName: String
    ) : KontaktSampleSource() {
        override val cacheKey: String
            get() = "mono|${containerFile.absolutePath}|${containerFile.lastModified()}|$offsetBytes|$lengthBytes"
    }

    data class LocalFile(
        val file: File
    ) : KontaktSampleSource() {
        override val displayName: String get() = file.name
        override val cacheKey: String
            get() = "file|${file.absolutePath}|${file.lastModified()}|${file.length()}"
    }

    data class SafDocument(
        val context: Context,
        val uri: Uri,
        override val displayName: String
    ) : KontaktSampleSource() {
        override val cacheKey: String get() = "saf|$uri"
    }
}

data class DecodedKontaktSamplePath(
    val normalizedPath: String,
    val fileName: String,
    val isAbsolute: Boolean,
    val nksLibrary: String? = null
)

/**
 * Smart Kontakt sample path decoder & multi-tier Android resolver (`File` + SAF `Uri` + Monolith slices).
 *
 * Resolution order:
 * 1. Embedded monolith entries (exact/case-insensitive/filename/stem match, zero RAM copy).
 * 2. Normalized relative path directly next to the `.nki`/`.nkm` file.
 * 3. Lazy single-pass case-insensitive index of `Samples/` subfolders & parent directory
 *    (plus optional SAF tree) in `Map<String, KontaktSampleSource>` — O(1) lookup per zone!
 */
class KontaktSampleResolver(
    private val baseDir: File?,
    monolithEntries: Map<String, KontaktSampleSource.MonolithSlice> = emptyMap(),
    private val safContext: Context? = null,
    private val safTreeUri: Uri? = null
) {
    private val monolithByLower = HashMap<String, KontaktSampleSource.MonolithSlice>()
    private val monolithByFileName = HashMap<String, KontaktSampleSource.MonolithSlice>()
    private val monolithByStem = HashMap<String, KontaktSampleSource.MonolithSlice>()

    private var indexBuilt = false
    private val byRelLower = HashMap<String, KontaktSampleSource>()
    private val byFileNameLower = HashMap<String, KontaktSampleSource>()
    private val byStemLower = HashMap<String, KontaktSampleSource>()

    init {
        for ((name, slice) in monolithEntries) {
            val norm = normalizeSlashes(name).lowercase(Locale.ROOT)
            monolithByLower[norm] = slice
            val base = norm.substringAfterLast('/')
            monolithByFileName.putIfAbsent(base, slice)
            val stem = base.substringBeforeLast('.')
            if (stem.isNotEmpty()) monolithByStem.putIfAbsent(stem, slice)
        }
    }

    fun resolve(rawPath: String): KontaktSampleSource? {
        if (rawPath.isBlank()) return null
        val decoded = decodeEncodedSamplePath(rawPath)
        val normLower = decoded.normalizedPath.lowercase(Locale.ROOT)
        val fileNameLower = decoded.fileName.lowercase(Locale.ROOT)
        val stemLower = fileNameLower.substringBeforeLast('.')

        // 1. Embedded monolith samples first (highest priority, zero disk extraction)
        if (monolithByLower.isNotEmpty()) {
            monolithByLower[normLower]?.let { return it }
            monolithByFileName[fileNameLower]?.let { return it }
            if (stemLower.isNotEmpty()) monolithByStem[stemLower]?.let { return it }
        }

        // 2. Direct relative file next to .nki / .nkm
        if (baseDir != null && !decoded.isAbsolute && decoded.normalizedPath.isNotEmpty()) {
            val direct = try {
                File(baseDir, decoded.normalizedPath).canonicalFile
            } catch (_: Throwable) {
                File(baseDir, decoded.normalizedPath)
            }
            if (direct.isFile) return KontaktSampleSource.LocalFile(direct)
        }

        // 3. Lazy one-time directory / SAF index lookup (handles Windows C:\, macOS :, case mismatch)
        ensureIndexBuilt()
        byRelLower[normLower]?.let { return it }
        byFileNameLower[fileNameLower]?.let { return it }
        if (stemLower.isNotEmpty()) {
            // Try common extension swaps (.wav <-> .ncw <-> .aif) or exact stem
            byStemLower[stemLower]?.let { return it }
        }
        return null
    }

    private fun ensureIndexBuilt() {
        if (indexBuilt) return
        indexBuilt = true

        // Index local filesystem around the .nki: first baseDir & its subfolders, then parent dir (1 level up)
        if (baseDir != null && baseDir.isDirectory) {
            indexLocalDir(baseDir, baseDir, maxDepth = 6)
            val parent = baseDir.parentFile
            if (parent != null && parent.isDirectory) {
                // Prioritize Samples/ sibling directory, then shallow parent scan
                val samplesDir = parent.listFiles()?.firstOrNull {
                    it.isDirectory && it.name.equals("samples", ignoreCase = true)
                }
                if (samplesDir != null) {
                    indexLocalDir(samplesDir, parent, maxDepth = 5)
                }
                indexLocalDir(parent, parent, maxDepth = 3)
            }
        }

        // Index optional SAF tree once
        if (safContext != null && safTreeUri != null) {
            try {
                val rootDocId = DocumentsContract.getTreeDocumentId(safTreeUri)
                indexSafTreeRecursive(safContext, safTreeUri, rootDocId, "", depth = 0)
            } catch (_: Throwable) {
            }
        }
    }

    private fun indexLocalDir(dir: File, relRoot: File, maxDepth: Int) {
        val rootPath = relRoot.absolutePath
        try {
            dir.walkTopDown().maxDepth(maxDepth).forEach { f ->
                if (f.isFile && !f.name.startsWith("._") && isSupportedAudioName(f.name)) {
                    val src = KontaktSampleSource.LocalFile(f)
                    val rel = f.absolutePath.removePrefix(rootPath).replace('\\', '/').trimStart('/').lowercase(Locale.ROOT)
                    byRelLower.putIfAbsent(rel, src)
                    val fn = f.name.lowercase(Locale.ROOT)
                    byFileNameLower.putIfAbsent(fn, src)
                    val stem = fn.substringBeforeLast('.')
                    if (stem.isNotEmpty()) byStemLower.putIfAbsent(stem, src)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun indexSafTreeRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        relPrefix: String,
        depth: Int
    ) {
        if (depth > 5) return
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
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: continue else continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                if (name.startsWith("._") || name == ".DS_Store") continue
                val rel = if (relPrefix.isEmpty()) name else "$relPrefix/$name"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    indexSafTreeRecursive(context, treeUri, childId, rel, depth + 1)
                } else if (isSupportedAudioName(name)) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val src = KontaktSampleSource.SafDocument(context, docUri, name)
                    byRelLower.putIfAbsent(rel.lowercase(Locale.ROOT), src)
                    val fn = name.lowercase(Locale.ROOT)
                    byFileNameLower.putIfAbsent(fn, src)
                    val stem = fn.substringBeforeLast('.')
                    if (stem.isNotEmpty()) byStemLower.putIfAbsent(stem, src)
                }
            }
        }
    }

    companion object {

        fun isSupportedAudioName(name: String): Boolean {
            val l = name.lowercase(Locale.ROOT)
            return l.endsWith(".wav") || l.endsWith(".wave") ||
                l.endsWith(".ncw") ||
                l.endsWith(".aif") || l.endsWith(".aiff") || l.endsWith(".aifc") ||
                l.endsWith(".flac") || l.endsWith(".ogg") || l.endsWith(".oga")
        }

        /**
         * Decodes a resolved [KontaktSampleSource] using the optimal zero-copy / DFD decoder.
         */
        fun decodeSource(
            source: KontaktSampleSource,
            preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES
        ): SampleBuffer? {
            return when (source) {
                is KontaktSampleSource.MonolithSlice -> decodeMonolithSlice(source, preloadFrames)
                is KontaktSampleSource.LocalFile -> decodeLocalFile(source.file, preloadFrames)
                is KontaktSampleSource.SafDocument -> decodeSafDocument(source, preloadFrames)
            }
        }

        private fun decodeMonolithSlice(
            slice: KontaktSampleSource.MonolithSlice,
            preloadFrames: Int
        ): SampleBuffer? {
            // Peek first 12 bytes to detect format accurately regardless of extension
            val magic = ByteArray(12)
            val got = try {
                RandomAccessFile(slice.containerFile, "r").use { raf ->
                    raf.seek(slice.offsetBytes)
                    raf.read(magic)
                }
            } catch (_: Throwable) {
                0
            }
            val lower = slice.displayName.lowercase(Locale.ROOT)
            return when {
                (got >= 4 && NcwDecoder.isNcwHeader(magic, 0)) || lower.endsWith(".ncw") -> {
                    NcwDecoder.decodeSliceForSampler(
                        containerFile = slice.containerFile,
                        sliceOffset = slice.offsetBytes,
                        sliceLength = slice.lengthBytes,
                        cacheTag = slice.displayName,
                        preloadFrames = preloadFrames
                    )
                }
                (got >= 12 && KontaktAiffDecoder.isAiffHeader(magic, 0)) ||
                    lower.endsWith(".aif") || lower.endsWith(".aiff") || lower.endsWith(".aifc") -> {
                    KontaktAiffDecoder.decodeSliceForSampler(
                        containerFile = slice.containerFile,
                        sliceOffset = slice.offsetBytes,
                        sliceLength = slice.lengthBytes,
                        cacheTag = slice.displayName,
                        preloadFrames = preloadFrames
                    )
                }
                else -> {
                    // Direct zero-unpack DFD streaming straight out of the monolith file for WAV!
                    MultisampleLoader.decodeStoredWavSliceForSampler(
                        zipFile = slice.containerFile,
                        entryOffset = slice.offsetBytes,
                        entrySize = slice.lengthBytes,
                        preloadFrames = preloadFrames
                    )
                }
            }
        }

        private fun decodeLocalFile(file: File, preloadFrames: Int): SampleBuffer? {
            val ext = file.extension.lowercase(Locale.ROOT)
            return when (ext) {
                "ncw" -> NcwDecoder.decodeForSampler(file, preloadFrames)
                "aif", "aiff", "aifc" -> KontaktAiffDecoder.decodeFileForSampler(file, preloadFrames)
                "wav", "wave" -> WavSampleDecoder.decodeForSampler(file, preloadFrames)
                "flac", "ogg", "oga" -> AndroidAudioSampleDecoder.decodeCompressedFileForSampler(file, preloadFrames)
                else -> {
                    // Magic fallback
                    val hdr = ByteArray(12)
                    val n = try { file.inputStream().use { it.read(hdr) } } catch (_: Throwable) { 0 }
                    when {
                        n >= 4 && NcwDecoder.isNcwHeader(hdr, 0) -> NcwDecoder.decodeForSampler(file, preloadFrames)
                        n >= 12 && KontaktAiffDecoder.isAiffHeader(hdr, 0) -> KontaktAiffDecoder.decodeFileForSampler(file, preloadFrames)
                        else -> WavSampleDecoder.decodeForSampler(file, preloadFrames)
                    }
                }
            }
        }

        private fun decodeSafDocument(doc: KontaktSampleSource.SafDocument, preloadFrames: Int): SampleBuffer? {
            val lower = doc.displayName.lowercase(Locale.ROOT)
            return when {
                lower.endsWith(".ncw") -> NcwDecoder.decodeUriForSampler(doc.context, doc.uri, preloadFrames)
                lower.endsWith(".aif") || lower.endsWith(".aiff") || lower.endsWith(".aifc") ->
                    KontaktAiffDecoder.decodeUriForSampler(doc.context, doc.uri, preloadFrames)
                else -> {
                    // Cache SAF WAV/FLAC/OGG once into SamplerDfdDiskCache so DFD can stream safely
                    val ext = lower.substringAfterLast('.', "wav")
                    val cached = cacheSafFile(doc.context, doc.uri, ext) ?: return null
                    decodeLocalFile(cached, preloadFrames)
                }
            }
        }

        private fun cacheSafFile(context: Context, uri: Uri, ext: String): File? {
            return try {
                val digest = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray(Charsets.UTF_8))
                val hex = digest.take(12).joinToString("") { "%02x".format(it) }
                val target = File(SamplerDfdDiskCache.getCacheDir(), "dfd_saf_$hex.$ext")
                if (!target.isFile || target.length() < 16L) {
                    target.parentFile?.mkdirs()
                    val tmp = File(target.parentFile, "${target.name}.tmp")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BufferedOutputStream(FileOutputStream(tmp), 32768).use { bos ->
                            input.copyTo(bos, 32768)
                        }
                    } ?: return null
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    SamplerDfdDiskCache.touchAndEnforceBudget(target)
                }
                target
            } catch (_: Throwable) {
                null
            }
        }

        /**
         * Decodes Kontakt's `@`-encoded sample paths (`KONTAKT_SPEC.md` §3.2.7) as well as plain
         * Windows (`C:\Samples\...`), classic macOS (`HD:Samples:...`), and relative paths.
         */
        fun decodeEncodedSamplePath(raw: String): DecodedKontaktSamplePath {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DecodedKontaktSamplePath("", "", false)

            if (!trimmed.startsWith("@")) {
                val norm = normalizeSlashes(trimmed)
                val isAbs = norm.startsWith("/") || (norm.length >= 2 && norm[1] == ':')
                val fn = norm.substringAfterLast('/')
                return DecodedKontaktSamplePath(norm, fn, isAbs)
            }

            // Parse Kontakt @-encoded path tokens
            val sb = StringBuilder(trimmed.length)
            var i = 1
            val len = trimmed.length
            var isAbs = false
            var nksLib: String? = null

            while (i < len) {
                when (trimmed[i]) {
                    'v' -> {
                        val n = read3DigitLen(trimmed, i + 1)
                        if (n != null && i + 4 + n <= len) {
                            val vol = trimmed.substring(i + 4, i + 4 + n)
                            isAbs = true
                            if (!vol.contains(':')) sb.append('/')
                            sb.append(vol)
                            if (!vol.endsWith('/')) sb.append('/')
                            i += 4 + n
                        } else {
                            i++
                        }
                    }
                    'b' -> {
                        sb.append("../")
                        i++
                    }
                    'd' -> {
                        val n = read3DigitLen(trimmed, i + 1)
                        if (n != null && i + 4 + n <= len) {
                            sb.append(trimmed.substring(i + 4, i + 4 + n)).append('/')
                            i += 4 + n
                        } else {
                            i++
                        }
                    }
                    'm' -> {
                        val n = read3DigitLen(trimmed, i + 1)
                        if (n != null && i + 4 + n <= len) {
                            nksLib = trimmed.substring(i + 4, i + 4 + n)
                            i += 4 + n
                        } else {
                            i++
                        }
                    }
                    'f' -> {
                        val start = (i + 1 + 6).coerceAtMost(len)
                        sb.append(trimmed.substring(start))
                        i = len
                    }
                    'F' -> {
                        val start = (i + 1 + 11).coerceAtMost(len)
                        sb.append(trimmed.substring(start))
                        i = len
                    }
                    else -> {
                        sb.append(trimmed[i])
                        i++
                    }
                }
            }

            val unescaped = unescapeUtf16Percent(sb.toString())
            val norm = normalizeSlashes(unescaped)
            val fn = norm.substringAfterLast('/')
            return DecodedKontaktSamplePath(norm, fn, isAbs, nksLib)
        }

        private fun read3DigitLen(s: String, start: Int): Int? {
            if (start + 3 > s.length) return null
            return s.substring(start, start + 3).toIntOrNull()?.takeIf { it >= 0 }
        }

        /** Replaces `%XXXX` (4 hex digits UTF-16) escapes with Unicode characters. */
        private fun unescapeUtf16Percent(s: String): String {
            if (!s.contains('%')) return s
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                if (s[i] == '%' && i + 5 <= s.length) {
                    val code = s.substring(i + 1, i + 5).toIntOrNull(16)
                    if (code != null) {
                        out.append(code.toChar())
                        i += 5
                        continue
                    }
                }
                out.append(s[i])
                i++
            }
            return out.toString()
        }

        private fun normalizeSlashes(path: String): String {
            var p = path.replace('\\', '/')
            // Classic macOS HFS colon separator (e.g. "Macintosh HD:Samples:Piano.aif") — keep Windows "C:/"
            if (!p.contains('/') && p.contains(':')) {
                p = p.replace(':', '/')
            }
            return p.trimStart { it == ' ' }.removePrefix("./")
        }
    }
}
