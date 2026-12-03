package com.example.plugins.sampler

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Smart Folder Auto-Mapper for AuraSampler.
 *
 * Scans a local directory ([File]) or Android SAF document tree ([Uri] via [DocumentsContract],
 * zero storage permissions) for `.wav`, `.flac`, and `.ogg` audio files and automatically maps
 * them into a complete playable [SamplerInstrument]:
 *
 * 1. **Metadata Priority:**
 *    - First checks binary RIFF `smpl` (`dwMIDIUnityNote`, `dwMIDIPitchFraction`, `cSampleLoops`)
 *      and `inst` (`bUnshiftedNote`, `chFineTune`) chunks inside WAV headers without reading audio data.
 *    - Falls back to a robust Regex filename parser supporting note names (`C4`, `C#4`, `Db4`,
 *      `F_3`, `a#2`, `Bb3`, `C-1`), explicit MIDI numbers (`_060_`, `_60.wav`, `note60`), dynamic
 *      layers (`ppp`..`fff`, `v1`/`vel1`/`dyn1`), Round-Robin (`rr1`/`alt1`/`take1`/`var1`), and
 *      group roles (`rel`/`release` -> [SamplerGroupRole.RELEASE], `close`/`room`/`hall`/`mic1` ->
 *      [SamplerGroupRole.MIC_LAYER]).
 * 2. **Automatic Mapping:**
 *    - Midpoint-split key range stretching (or 1-key mapping when `autoKeyRange = false`).
 *    - Chromatic fallback starting at C3 (MIDI 48) with a clear UI warning if filenames lack notes.
 *    - Even velocity splitting (`0..127`) OR overlapping equal-power **CC1 Dynamic Crossfade**
 *      across dynamic layers (`ccNumber = 1`, `loVel = 0`, `hiVel = 127`).
 */
object FolderAutoMapper {

    private val SUPPORTED_EXTS = setOf("wav", "wave", "flac", "ogg", "oga")

    data class AutoMapOptions(
        val instrumentName: String = "Auto-Mapped Instrument",
        val octaveShift: Int = 0, // -1, 0, +1
        val autoKeyRange: Boolean = true,
        val cc1DynamicCrossfade: Boolean = false,
        val recursive: Boolean = true
    )

    data class WavBinaryMeta(
        val unityNote: Int = -1,       // 0..127 or -1
        val fineTuneCents: Float = 0f,
        val hasLoop: Boolean = false,
        val loopStart: Int = -1,
        val loopEnd: Int = -1
    )

    data class ParsedFilenameMeta(
        val midiNote: Int = -1,        // raw MIDI note before octaveShift (C4 = 60)
        val dynamicRank: Int = -1,     // normalized ordering rank (-1 = unspecified)
        val dynamicLabel: String = "", // e.g. "pp", "mf", "ff", "v1"
        val rrIndex: Int = 0,          // 1-based Round-Robin index (0 = unspecified)
        val groupRole: SamplerGroupRole = SamplerGroupRole.SUSTAIN,
        val groupName: String = "Main"
    )

    data class ScannedAudioItem(
        val displayName: String,
        val relativePath: String,
        val extension: String,
        val file: File? = null,
        val documentUri: Uri? = null,
        val sizeBytes: Long = 0L,
        val wavMeta: WavBinaryMeta = WavBinaryMeta(),
        val fileMeta: ParsedFilenameMeta = ParsedFilenameMeta()
    )

    data class PlannedRegion(
        val item: ScannedAudioItem,
        val groupIndex: Int,
        val groupName: String,
        val groupRole: SamplerGroupRole,
        val rootKey: Int,
        val loKey: Int,
        val hiKey: Int,
        val loVel: Int,
        val hiVel: Int,
        val fineTuneCents: Float,
        val dynamicLabel: String,
        val rrLength: Int,
        val rrPosition: Int,
        val ccCrossfade: CrossfadeRange,
        val hasLoop: Boolean,
        val loopStart: Int,
        val loopEnd: Int,
        val noteRecognized: Boolean
    )

    data class PlannedGroup(
        val index: Int,
        val name: String,
        val role: SamplerGroupRole,
        val rrLength: Int,
        val regionCount: Int
    )

    data class AutoMapPreview(
        val options: AutoMapOptions,
        val items: List<ScannedAudioItem>,
        val groups: List<PlannedGroup>,
        val plannedRegions: List<PlannedRegion>,
        val totalFiles: Int,
        val recognizedNoteCount: Int,
        val unrecognizedNoteCount: Int,
        val dynamicLayerLabels: List<String>,
        val maxRoundRobinCount: Int,
        val warningMessage: String?
    )

    // =========================================================================
    // 1. SCANNING (LOCAL DIRECTORY & ANDROID SAF DOCUMENT TREE)
    // =========================================================================

    /**
     * Scans a local filesystem directory for audio files and extracts WAV binary + filename metadata.
     */
    fun scanDirectory(
        dir: File,
        options: AutoMapOptions = AutoMapOptions(instrumentName = dir.name.ifBlank { "Auto-Mapped" }),
        onProgress: ((Float, String) -> Unit)? = null
    ): AutoMapPreview {
        if (!dir.exists() || !dir.isDirectory) {
            return computePreview(emptyList(), options)
        }
        onProgress?.invoke(0.05f, "Сканирование папки…")
        val files = if (options.recursive) {
            dir.walkTopDown().maxDepth(6)
        } else {
            dir.listFiles()?.asSequence() ?: emptySequence()
        }
            .filter { f ->
                f.isFile &&
                    !f.name.startsWith("._") &&
                    !f.name.startsWith(".") &&
                    f.extension.lowercase() in SUPPORTED_EXTS
            }
            .sortedBy { it.relativeTo(dir).path.lowercase() }
            .toList()

        val items = ArrayList<ScannedAudioItem>(files.size)
        val total = files.size.coerceAtLeast(1)
        for (i in files.indices) {
            val f = files[i]
            val ext = f.extension.lowercase()
            val relPath = f.relativeTo(dir).path.replace('\\', '/')
            val wavMeta = if (ext == "wav" || ext == "wave") readWavSmplInstMetadata(f) else WavBinaryMeta()
            val fileMeta = parseFilenameMetadata(relPath)
            items.add(
                ScannedAudioItem(
                    displayName = f.name,
                    relativePath = relPath,
                    extension = ext,
                    file = f,
                    documentUri = null,
                    sizeBytes = f.length(),
                    wavMeta = wavMeta,
                    fileMeta = fileMeta
                )
            )
            if (i % 8 == 0 || i == files.lastIndex) {
                onProgress?.invoke(0.1f + 0.85f * ((i + 1).toFloat() / total.toFloat()), "Анализ: ${i + 1} / ${files.size}")
            }
        }
        onProgress?.invoke(1f, "Анализ завершён")
        val resolvedName = options.instrumentName.ifBlank { dir.name.ifBlank { "Auto-Mapped" } }
        return computePreview(items, options.copy(instrumentName = resolvedName))
    }

    /**
     * Scans an Android SAF [treeUri] (from `OpenDocumentTree`, zero storage permissions) for audio
     * files and extracts WAV binary headers + filename metadata cleanly.
     */
    fun scanDocumentTree(
        context: Context,
        treeUri: Uri,
        options: AutoMapOptions = AutoMapOptions(),
        onProgress: ((Float, String) -> Unit)? = null
    ): AutoMapPreview {
        onProgress?.invoke(0.05f, "Чтение структуры папки…")
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Throwable) {
            return computePreview(emptyList(), options)
        }
        val folderTitle = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Auto-Mapped" }

        data class RawSafEntry(val name: String, val relPath: String, val ext: String, val uri: Uri, val size: Long)

        val discovered = ArrayList<RawSafEntry>()

        fun walk(parentDocId: String, prefix: String, depth: Int) {
            if (depth > 6) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val childName = if (nameCol >= 0) cursor.getString(nameCol) ?: continue else continue
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                        val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        if (childName.startsWith("._") || childName.startsWith(".")) continue

                        val rel = if (prefix.isEmpty()) childName else "$prefix/$childName"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (options.recursive) {
                                walk(childId, rel, depth + 1)
                            }
                        } else {
                            val ext = childName.substringAfterLast('.', "").lowercase()
                            if (ext in SUPPORTED_EXTS) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                discovered.add(RawSafEntry(childName, rel, ext, docUri, size))
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        walk(rootDocId, "", 0)
        discovered.sortBy { it.relPath.lowercase() }

        val items = ArrayList<ScannedAudioItem>(discovered.size)
        val total = discovered.size.coerceAtLeast(1)
        for (i in discovered.indices) {
            val e = discovered[i]
            val wavMeta = if (e.ext == "wav" || e.ext == "wave") {
                try {
                    context.contentResolver.openInputStream(e.uri)?.use { stream ->
                        readWavSmplInstMetadata(stream)
                    } ?: WavBinaryMeta()
                } catch (_: Throwable) {
                    WavBinaryMeta()
                }
            } else {
                WavBinaryMeta()
            }
            val fileMeta = parseFilenameMetadata(e.relPath)
            items.add(
                ScannedAudioItem(
                    displayName = e.name,
                    relativePath = e.relPath,
                    extension = e.ext,
                    file = null,
                    documentUri = e.uri,
                    sizeBytes = e.size,
                    wavMeta = wavMeta,
                    fileMeta = fileMeta
                )
            )
            if (i % 6 == 0 || i == discovered.lastIndex) {
                onProgress?.invoke(0.15f + 0.80f * ((i + 1).toFloat() / total.toFloat()), "Анализ: ${i + 1} / ${discovered.size}")
            }
        }

        onProgress?.invoke(1f, "Анализ завершён")
        val resolvedName = options.instrumentName.takeIf { it.isNotBlank() && it != "Auto-Mapped Instrument" }
            ?: folderTitle
        return computePreview(items, options.copy(instrumentName = resolvedName))
    }

    // =========================================================================
    // 2. FAST PREVIEW & MAPPING ALGORITHM (LIVE-RECOMPUTABLE ON UI TOGGLES)
    // =========================================================================

    /**
     * Pure deterministic mapping computation from already-scanned [items] and [options].
     * Re-runs in < 1 ms whenever the user toggles octave shift `-1 / 0 / +1`, `CC1 Crossfade`,
     * or `Auto Key Range` in the preview dialog!
     */
    fun computePreview(
        items: List<ScannedAudioItem>,
        options: AutoMapOptions
    ): AutoMapPreview {
        if (items.isEmpty()) {
            return AutoMapPreview(
                options = options,
                items = emptyList(),
                groups = emptyList(),
                plannedRegions = emptyList(),
                totalFiles = 0,
                recognizedNoteCount = 0,
                unrecognizedNoteCount = 0,
                dynamicLayerLabels = emptyList(),
                maxRoundRobinCount = 0,
                warningMessage = "В выбранной папке не найдены аудиофайлы (.wav, .flac, .ogg)."
            )
        }

        val shiftSemitones = options.octaveShift.coerceIn(-2, 2) * 12

        // Resolve note + fine tune per item (Priority 1: WAV smpl/inst, Priority 2: Regex filename)
        data class ResolvedItem(
            val item: ScannedAudioItem,
            val rootKey: Int, // -1 if unrecognized
            val recognized: Boolean,
            val fineTuneCents: Float,
            val dynamicRank: Int,
            val dynamicLabel: String,
            val rrIndex: Int,
            val groupRole: SamplerGroupRole,
            val groupName: String
        )

        var recognizedCount = 0
        var unrecognizedCount = 0

        val resolvedAll = items.map { item ->
            val wavNote = item.wavMeta.unityNote
            val fileNote = item.fileMeta.midiNote
            val (note, isRecognized) = when {
                wavNote in 0..127 -> (wavNote + shiftSemitones).coerceIn(0, 127) to true
                fileNote in 0..127 -> (fileNote + shiftSemitones).coerceIn(0, 127) to true
                else -> -1 to false
            }
            if (isRecognized) recognizedCount++ else unrecognizedCount++
            ResolvedItem(
                item = item,
                rootKey = note,
                recognized = isRecognized,
                fineTuneCents = item.wavMeta.fineTuneCents,
                dynamicRank = item.fileMeta.dynamicRank,
                dynamicLabel = item.fileMeta.dynamicLabel,
                rrIndex = item.fileMeta.rrIndex,
                groupRole = item.fileMeta.groupRole,
                groupName = item.fileMeta.groupName
            )
        }

        // Group items by (groupName, groupRole) preserving natural musical order (Main/Sustain first, Mic layers next, Release last)
        val groupKeyOrder = resolvedAll
            .map { it.groupName to it.groupRole }
            .distinct()
            .sortedWith(
                compareBy<Pair<String, SamplerGroupRole>>(
                    { roleSortOrder(it.second) },
                    { it.first.lowercase() }
                )
            )
        val groupIndexMap = groupKeyOrder.withIndex().associate { (idx, key) -> key to idx }

        val plannedGroups = ArrayList<PlannedGroup>(groupKeyOrder.size)
        val plannedRegions = ArrayList<PlannedRegion>(resolvedAll.size)
        val allDynamicLabels = LinkedHashSet<String>()
        var globalMaxRr = 0

        for ((gIdx, groupKey) in groupKeyOrder.withIndex()) {
            val (gName, gRole) = groupKey
            val groupItems = resolvedAll.filter { it.groupName == gName && it.groupRole == gRole }

            // Assign chromatic fallback starting at C3 (48) for any unrecognized notes in this group
            var fallbackKey = 48
            val keyedGroupItems = groupItems.map { ri ->
                if (ri.rootKey in 0..127) {
                    ri
                } else {
                    val assigned = fallbackKey.coerceIn(0, 127)
                    fallbackKey = (fallbackKey + 1).coerceAtMost(127)
                    ri.copy(rootKey = assigned)
                }
            }

            // Determine distinct dynamic layers within this group, ordered softly -> loudly
            val dynamicBuckets = keyedGroupItems
                .groupBy { it.dynamicRank to it.dynamicLabel }
                .entries
                .sortedWith(compareBy({ it.key.first }, { it.key.second.lowercase() }))

            val numDynLayers = dynamicBuckets.size
            if (numDynLayers > 1) {
                for (b in dynamicBuckets) {
                    val lbl = b.key.second.ifBlank { "Layer" }
                    allDynamicLabels.add(lbl)
                }
            } else if (numDynLayers == 1 && dynamicBuckets[0].key.second.isNotBlank()) {
                allDynamicLabels.add(dynamicBuckets[0].key.second)
            }

            // Precompute velocity & CC1 crossfade ranges for each dynamic layer
            val useCc1Xfade = options.cc1DynamicCrossfade && numDynLayers >= 2 && gRole != SamplerGroupRole.RELEASE
            var groupMaxRr = 0
            var groupRegionCount = 0

            for (dynIdx in dynamicBuckets.indices) {
                val dynLabel = dynamicBuckets[dynIdx].key.second.ifBlank {
                    if (numDynLayers > 1) "Dyn ${dynIdx + 1}" else ""
                }
                val layerItems = dynamicBuckets[dynIdx].value

                val (loVel, hiVel, ccXfade) = computeDynamicWindow(
                    layerIndex = dynIdx,
                    totalLayers = numDynLayers,
                    useCc1Crossfade = useCc1Xfade
                )

                // Organize within this dynamic layer by rootKey -> Round-Robin slots
                val byRoot = layerItems
                    .groupBy { it.rootKey }
                    .toSortedMap()

                val sortedRoots = byRoot.keys.toList()
                val keyRanges = computeKeyRanges(sortedRoots, options.autoKeyRange)

                for (rIdx in sortedRoots.indices) {
                    val root = sortedRoots[rIdx]
                    val (loKey, hiKey) = keyRanges[rIdx]
                    val rrCandidates = byRoot[root]!!
                        .sortedWith(compareBy({ it.rrIndex }, { it.item.displayName.lowercase() }))
                    val rrCount = if (rrCandidates.size > 1) rrCandidates.size else 0
                    if (rrCount > groupMaxRr) groupMaxRr = rrCount
                    if (rrCount > globalMaxRr) globalMaxRr = rrCount

                    for (pos in rrCandidates.indices) {
                        val cand = rrCandidates[pos]
                        val wm = cand.item.wavMeta
                        plannedRegions.add(
                            PlannedRegion(
                                item = cand.item,
                                groupIndex = gIdx,
                                groupName = gName,
                                groupRole = gRole,
                                rootKey = root,
                                loKey = loKey,
                                hiKey = hiKey,
                                loVel = loVel,
                                hiVel = hiVel,
                                fineTuneCents = cand.fineTuneCents,
                                dynamicLabel = dynLabel,
                                rrLength = rrCount,
                                rrPosition = if (rrCount > 1) pos + 1 else 0,
                                ccCrossfade = ccXfade,
                                hasLoop = wm.hasLoop,
                                loopStart = wm.loopStart,
                                loopEnd = wm.loopEnd,
                                noteRecognized = cand.recognized
                            )
                        )
                        groupRegionCount++
                    }
                }
            }

            plannedGroups.add(
                PlannedGroup(
                    index = gIdx,
                    name = gName,
                    role = gRole,
                    rrLength = groupMaxRr,
                    regionCount = groupRegionCount
                )
            )
        }

        val warning = when {
            unrecognizedCount == items.size ->
                "Ноты не распознаны ни в одном имени файла — применена хроматическая раскладка начиная с C3 (48)."
            unrecognizedCount > 0 ->
                "У $unrecognizedCount из ${items.size} файлов не распознана нота — им назначена хроматическая раскладка с C3 (48)."
            else -> null
        }

        return AutoMapPreview(
            options = options,
            items = items,
            groups = plannedGroups,
            plannedRegions = plannedRegions,
            totalFiles = items.size,
            recognizedNoteCount = recognizedCount,
            unrecognizedNoteCount = unrecognizedCount,
            dynamicLayerLabels = allDynamicLabels.toList(),
            maxRoundRobinCount = globalMaxRr,
            warningMessage = warning
        )
    }

    // =========================================================================
    // 3. INSTRUMENT BUILDER (DECODING + DFD + UNIFIED MODEL ASSEMBLY)
    // =========================================================================

    /**
     * Decodes all planned audio files (from [File] or Android SAF [Uri]) and constructs a live
     * [SamplerInstrument] ready for immediate playback OR export via [MultisampleSaver].
     */
    fun buildInstrument(
        context: Context?,
        preview: AutoMapPreview,
        preloadFrames: Int = DfdSampleSource.DEFAULT_PRELOAD_FRAMES,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        if (preview.plannedRegions.isEmpty()) return null

        val regions = ArrayList<SamplerRegion>(preview.plannedRegions.size)
        val total = preview.plannedRegions.size
        var hasCc1Xfade = false

        for (i in preview.plannedRegions.indices) {
            val pr = preview.plannedRegions[i]
            val buf = decodeScannedItem(context, pr.item, preloadFrames) ?: continue
            if (buf.frameCount <= 0) continue

            val useLoop = pr.hasLoop && pr.loopStart >= 0 && pr.loopEnd > pr.loopStart && pr.loopEnd <= buf.frameCount
            val embLoop = !useLoop && buf.embeddedLoopStart >= 0 && buf.embeddedLoopEnd > buf.embeddedLoopStart && buf.embeddedLoopEnd <= buf.frameCount
            val loopMode = if (useLoop || embLoop) SampleLoopMode.LOOP_CONTINUOUS else SampleLoopMode.NO_LOOP
            val lStart = when {
                useLoop -> pr.loopStart
                embLoop -> buf.embeddedLoopStart
                else -> 0
            }
            val lEnd = when {
                useLoop -> pr.loopEnd
                embLoop -> buf.embeddedLoopEnd
                else -> buf.frameCount
            }

            val isRelease = pr.groupRole == SamplerGroupRole.RELEASE
            val triggerMode = if (isRelease) TriggerMode.RELEASE else TriggerMode.ATTACK
            val rtDecay = if (isRelease) 1.5f else 0f
            if (pr.ccCrossfade.isEnabled && pr.ccCrossfade.ccNumber == 1) {
                hasCc1Xfade = true
            }

            regions.add(
                SamplerRegion(
                    groupIndex = pr.groupIndex,
                    loKey = pr.loKey,
                    hiKey = pr.hiKey,
                    rootKey = pr.rootKey,
                    loVel = pr.loVel,
                    hiVel = pr.hiVel,
                    triggerMode = triggerMode,
                    rtDecayDbPerSec = rtDecay,
                    seqLength = pr.rrLength,
                    seqPosition = pr.rrPosition,
                    ccCrossfade = pr.ccCrossfade,
                    coarseTune = 0,
                    fineTuneCents = pr.fineTuneCents,
                    scaleTuning = 100f,
                    buffer = buf,
                    startOffset = 0,
                    endOffset = buf.frameCount,
                    loopStart = lStart,
                    loopEnd = lEnd,
                    loopMode = loopMode,
                    attenuationLinear = 1.0f,
                    pan = 0f,
                    ampVelTrack = if (pr.ccCrossfade.isEnabled) 0.25f else 1.0f,
                    ampEnv = EnvelopeSpec.DEFAULT_AMP
                )
            )
            val pct = 0.05f + 0.90f * ((i + 1).toFloat() / total.coerceAtLeast(1).toFloat())
            onProgress?.invoke(pct, "Декодирование: ${i + 1} / $total")
        }

        if (regions.isEmpty()) return null

        val groups = preview.groups.map { pg ->
            SamplerGroup(
                index = pg.index,
                name = pg.name,
                role = pg.role,
                roundRobinLength = pg.rrLength,
                roundRobinMode = RoundRobinMode.SEQUENTIAL
            )
        }.toTypedArray()

        val name = preview.options.instrumentName.ifBlank { "Auto-Mapped Instrument" }
        val meta = SamplerInstrumentMetadata(
            name = name,
            category = "Auto-Mapped",
            creator = "AuraDAW Auto-Mapper",
            description = "Собрано автоматически из ${regions.size} сэмплов.",
            keywords = listOf("AuraDAW", "AutoMap") + preview.dynamicLayerLabels
        )

        onProgress?.invoke(1.0f, "Инструмент готов")
        return SamplerInstrument.build(
            libraryPath = "",
            bank = 0,
            preset = 0,
            presetName = name,
            formatTag = "MS",
            groups = groups,
            regions = regions.toTypedArray(),
            initialCcValues = if (hasCc1Xfade) mapOf(1 to 0.75f) else emptyMap(),
            ccLabels = if (hasCc1Xfade) mapOf(1 to "Dynamics") else emptyMap(),
            metadata = meta
        )
    }

    private fun decodeScannedItem(
        context: Context?,
        item: ScannedAudioItem,
        preloadFrames: Int
    ): SampleBuffer? {
        val ext = item.extension.lowercase()
        val localFile = item.file
        if (localFile != null && localFile.exists()) {
            return if (ext == "wav" || ext == "wave") {
                WavSampleDecoder.decodeForSampler(localFile, preloadFrames)
            } else {
                AndroidAudioSampleDecoder.decodeCompressedFileForSampler(localFile, preloadFrames)
            }
        }

        // SAF Uri path: copy to deterministic cache file inside SamplerDfdDiskCache so WAV DFD & MediaExtractor work seamlessly
        val uri = item.documentUri ?: return null
        val ctx = context ?: return null
        val stagedFile = stageSafAudioToCache(ctx, uri, item.relativePath, ext, item.sizeBytes) ?: return null
        return if (ext == "wav" || ext == "wave") {
            WavSampleDecoder.decodeForSampler(stagedFile, preloadFrames)
        } else {
            AndroidAudioSampleDecoder.decodeCompressedFileForSampler(stagedFile, preloadFrames)
        }
    }

    private fun stageSafAudioToCache(
        context: Context,
        uri: Uri,
        relPath: String,
        ext: String,
        sizeBytes: Long
    ): File? {
        return try {
            val key = "${uri}|$relPath|$sizeBytes"
            val hash = sha256Hex(key).take(24)
            val cacheDir = File(SamplerDfdDiskCache.getCacheDir(), "automap_stage").apply { mkdirs() }
            val dst = File(cacheDir, "am_${hash}.$ext")
            if (dst.exists() && dst.length() > 16L && (sizeBytes <= 0L || dst.length() == sizeBytes)) {
                return dst
            }
            val tmp = File(cacheDir, "am_${hash}.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(tmp), 32768).use { output ->
                    input.copyTo(output, 32768)
                }
            } ?: return null
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            dst
        } catch (_: Throwable) {
            null
        }
    }

    // =========================================================================
    // 4. WAV BINARY METADATA PARSER (`smpl` & `inst` CHUNKS)
    // =========================================================================

    fun readWavSmplInstMetadata(file: File): WavBinaryMeta {
        if (!file.exists() || !file.isFile || file.length() < 44L) return WavBinaryMeta()
        return try {
            BufferedInputStream(FileInputStream(file), 8192).use { readWavSmplInstMetadata(it) }
        } catch (_: Throwable) {
            WavBinaryMeta()
        }
    }

    /**
     * Streams RIFF/WAVE chunks from [input] to extract `smpl` (priority 1) and `inst` (priority 2)
     * chunks while skipping the `data` audio payload cleanly.
     */
    fun readWavSmplInstMetadata(input: InputStream): WavBinaryMeta {
        return try {
            val riffHdr = ByteArray(12)
            if (!readFullyOrFalse(input, riffHdr, 12)) return WavBinaryMeta()
            if (String(riffHdr, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(riffHdr, 8, 4, Charsets.US_ASCII) != "WAVE"
            ) return WavBinaryMeta()

            var smplUnityNote = -1
            var smplFineCents = 0f
            var hasLoop = false
            var loopStart = -1
            var loopEnd = -1

            var instNote = -1
            var instFineCents = 0f

            val chunkHdr = ByteArray(8)
            var chunksSeen = 0
            while (chunksSeen < 128 && readFullyOrFalse(input, chunkHdr, 8)) {
                chunksSeen++
                val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                val chunkSize = ((chunkHdr[4].toLong() and 0xFFL)) or
                    ((chunkHdr[5].toLong() and 0xFFL) shl 8) or
                    ((chunkHdr[6].toLong() and 0xFFL) shl 16) or
                    ((chunkHdr[7].toLong() and 0xFFL) shl 24)
                if (chunkSize < 0L || chunkSize > 512L * 1024L * 1024L) break
                val paddedSize = chunkSize + (chunkSize and 1L)

                when (id) {
                    "smpl" -> {
                        val readLen = chunkSize.coerceAtMost(256L).toInt()
                        if (readLen >= 36) {
                            val buf = ByteArray(readLen)
                            if (readFullyOrFalse(input, buf, readLen)) {
                                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                                val rawNote = bb.getInt(12)
                                if (rawNote in 0..127) {
                                    smplUnityNote = rawNote
                                }
                                val pitchFrac = bb.getInt(16).toLong() and 0xFFFFFFFFL
                                // Fraction of semitone above unityNote (0..0xFFFFFFFF = 0..100 cents)
                                if (pitchFrac > 0L) {
                                    smplFineCents = ((pitchFrac.toDouble() / 4294967296.0) * 100.0).toFloat()
                                }
                                val numLoops = bb.getInt(28)
                                if (numLoops > 0 && readLen >= 60) {
                                    val lStart = bb.getInt(44)
                                    val lEnd = bb.getInt(48)
                                    if (lStart >= 0 && lEnd > lStart) {
                                        hasLoop = true
                                        loopStart = lStart
                                        loopEnd = lEnd
                                    }
                                }
                            }
                            skipExact(input, paddedSize - readLen)
                        } else {
                            skipExact(input, paddedSize)
                        }
                    }

                    "inst" -> {
                        if (chunkSize >= 7L) {
                            val buf = ByteArray(7)
                            if (readFullyOrFalse(input, buf, 7)) {
                                val unshifted = buf[0].toInt() and 0xFF
                                val fineTune = buf[1].toInt() // signed byte -50..+50 cents
                                if (unshifted in 0..127) {
                                    instNote = unshifted
                                    instFineCents = fineTune.coerceIn(-50, 50).toFloat()
                                }
                            }
                            skipExact(input, paddedSize - 7L)
                        } else {
                            skipExact(input, paddedSize)
                        }
                    }

                    else -> {
                        if (!skipExact(input, paddedSize)) break
                    }
                }
            }

            val finalNote = if (smplUnityNote in 0..127) smplUnityNote else instNote
            val finalFine = if (smplUnityNote in 0..127) smplFineCents else instFineCents

            WavBinaryMeta(
                unityNote = finalNote,
                fineTuneCents = finalFine,
                hasLoop = hasLoop,
                loopStart = loopStart,
                loopEnd = loopEnd
            )
        } catch (_: Throwable) {
            WavBinaryMeta()
        }
    }

    // =========================================================================
    // 5. REGEX FILENAME METADATA PARSER
    // =========================================================================

    private val NOTE_NAME_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])([a-g])([#sS]|b)?[_\-]?(-1|[0-9])(?=$|[^a-zA-Z0-9])"""
    )
    private val EXPLICIT_MIDI_PREFIX_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])(?:midi|note|key|mn)[_\-]?(\d{1,3})(?=$|[^a-zA-Z0-9])"""
    )
    private val STANDALONE_MIDI_NUM_REGEX = Regex(
        pattern = """(?:^|[_\-\s])(\d{2,3})(?=$|[_\-\s.])"""
    )
    private val RR_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])(?:rr|alt|take|var|roundrobin)[_\-]?(\d{1,2})(?=$|[^a-zA-Z0-9])"""
    )
    private val VEL_NUM_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])(?:vel|dyn|vl|v|layer)[_\-]?(\d{1,2})(?=$|[^a-zA-Z0-9])"""
    )
    private val DYN_WORD_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])(ppp|pp|mp|mf|fff|ff|p|f|soft|med|medium|loud|hard)(?=$|[^a-zA-Z0-9])"""
    )
    private val MIC_NUM_REGEX = Regex(
        pattern = """(?i)(?:^|[^a-zA-Z0-9])(mic[_\-]?\d{1,2})(?=$|[^a-zA-Z0-9])"""
    )

    private val DYN_WORD_RANKS = mapOf(
        "ppp" to (10 to "ppp"),
        "pp" to (20 to "pp"),
        "soft" to (25 to "soft"),
        "p" to (30 to "p"),
        "mp" to (40 to "mp"),
        "med" to (50 to "med"),
        "medium" to (50 to "med"),
        "mf" to (55 to "mf"),
        "f" to (70 to "f"),
        "loud" to (75 to "loud"),
        "ff" to (80 to "ff"),
        "hard" to (85 to "hard"),
        "fff" to (90 to "fff")
    )

    /**
     * Extracts note number (C4 = 60), dynamic layer, Round-Robin slot, and group/mic role from a
     * sample's relative path or filename.
     */
    fun parseFilenameMetadata(relativePathOrName: String): ParsedFilenameMeta {
        val normPath = relativePathOrName.replace('\\', '/')
        val fileNameOnly = normPath.substringAfterLast('/')
        val stem = fileNameOnly.substringBeforeLast('.')
        val fullStem = normPath.substringBeforeLast('.')

        // 1. Parse Group / Role (check both folder path & filename)
        val (role, groupName) = detectGroupRoleAndName(fullStem)

        // 2. Parse Round-Robin index
        var rrIndex = 0
        RR_REGEX.find(fullStem)?.let { m ->
            rrIndex = m.groupValues[1].toIntOrNull()?.coerceIn(1, 64) ?: 0
        }

        // 3. Parse MIDI Note first (prefer filename stem over parent folders; note name first, then explicit MIDI)
        val stemNoteMatch = parseNoteMatchFromText(stem)
        var midiNote = stemNoteMatch?.first ?: -1
        var maskedFullStem = fullStem
        if (stemNoteMatch != null) {
            // Mask matched note token (e.g. `F_3` or `F4`) so single-letter note `F` is never misread as dynamic `f`
            val stemOffset = fullStem.length - stem.length
            val range = stemNoteMatch.second
            val start = (stemOffset + range.first).coerceIn(0, maskedFullStem.length)
            val end = (stemOffset + range.last + 1).coerceIn(start, maskedFullStem.length)
            maskedFullStem = maskedFullStem.substring(0, start) + "_" + maskedFullStem.substring(end)
        }
        if (midiNote < 0) {
            midiNote = parseExplicitMidiFromText(stem)
        }
        if (midiNote < 0 && fullStem != stem) {
            val fullMatch = parseNoteMatchFromText(fullStem)
            if (fullMatch != null) {
                midiNote = fullMatch.first
                val range = fullMatch.second
                maskedFullStem = maskedFullStem.substring(0, range.first) + "_" + maskedFullStem.substring(range.last + 1)
            }
        }

        // 4. Parse Dynamic layer (prefer multi-letter dynamics like pp/mf/ff over single-letter p/f)
        var dynRank = -1
        var dynLabel = ""
        val dynMatches = DYN_WORD_REGEX.findAll(maskedFullStem).map { it.groupValues[1].lowercase() }.toList()
        val chosenDyn = dynMatches.firstOrNull { it.length >= 2 } ?: dynMatches.firstOrNull()
        if (chosenDyn != null) {
            DYN_WORD_RANKS[chosenDyn]?.let { (rank, lbl) ->
                dynRank = rank
                dynLabel = lbl
            }
        }
        if (dynRank < 0) {
            VEL_NUM_REGEX.find(maskedFullStem)?.let { m ->
                val vNum = m.groupValues[1].toIntOrNull()
                if (vNum != null && vNum in 1..64) {
                    dynRank = 100 + vNum
                    dynLabel = "v$vNum"
                }
            }
        }

        return ParsedFilenameMeta(
            midiNote = midiNote,
            dynamicRank = dynRank,
            dynamicLabel = dynLabel,
            rrIndex = rrIndex,
            groupRole = role,
            groupName = groupName
        )
    }

    private fun parseNoteMatchFromText(text: String): Pair<Int, IntRange>? {
        // Scan all matches in filename; prefer the LAST valid note token (e.g. "B3_Organ_C#4_mf" -> C#4)
        var best: Pair<Int, IntRange>? = null
        for (match in NOTE_NAME_REGEX.findAll(text)) {
            val letter = match.groupValues[1].lowercase()[0]
            val acc = match.groupValues[2].lowercase()
            val octStr = match.groupValues[3]
            val oct = octStr.toIntOrNull() ?: continue
            if (oct !in -1..9) continue

            val semitone = when (letter) {
                'c' -> 0
                'd' -> 2
                'e' -> 4
                'f' -> 5
                'g' -> 7
                'a' -> 9
                'b' -> 11
                else -> continue
            }
            val accOffset = when (acc) {
                "#", "s" -> 1
                "b" -> -1
                else -> 0
            }
            val midi = (oct + 1) * 12 + semitone + accOffset
            if (midi in 0..127) {
                best = midi to match.range
            }
        }
        return best
    }

    private fun parseExplicitMidiFromText(stem: String): Int {
        EXPLICIT_MIDI_PREFIX_REGEX.find(stem)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n != null && n in 0..127) return n
        }
        // Strip known non-note numeric tokens (bit depth, sample rate, velocity, RR, mic) before checking standalone numbers
        val cleaned = stem
            .replace(Regex("(?i)(?:44100|48000|88200|96000|192000|44k|48k|96k|16bit|24bit|32bit)"), "_")
            .replace(RR_REGEX, "_")
            .replace(VEL_NUM_REGEX, "_")
            .replace(MIC_NUM_REGEX, "_")

        var candidate = -1
        for (m in STANDALONE_MIDI_NUM_REGEX.findAll(cleaned)) {
            val rawStr = m.groupValues[1]
            val n = rawStr.toIntOrNull() ?: continue
            // 3-digit zero-padded like 060 or 036..127, or 2-digit MIDI note 21..108
            if ((rawStr.length == 3 && n in 0..127) || (rawStr.length == 2 && n in 12..127)) {
                candidate = n
            }
        }
        return candidate
    }

    private fun detectGroupRoleAndName(fullStem: String): Pair<SamplerGroupRole, String> {
        val tokens = fullStem
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }

        // Release triggers take highest priority
        if (tokens.any { it == "rel" || it == "release" || it == "keyoff" || it == "rt" || it == "releases" }) {
            return SamplerGroupRole.RELEASE to "Release"
        }

        // Legato transitions
        if (tokens.any { it == "legato" || it == "leg" }) {
            return SamplerGroupRole.LEGATO_INTERVAL to "Legato"
        }

        // Mic layers
        val micMap = mapOf(
            "close" to "Close",
            "room" to "Room",
            "hall" to "Hall",
            "oh" to "Overhead",
            "overhead" to "Overhead",
            "amb" to "Ambient",
            "ambient" to "Ambient",
            "spot" to "Spot",
            "decca" to "Decca",
            "tree" to "Tree",
            "far" to "Far",
            "stage" to "Stage",
            "ribbon" to "Ribbon",
            "condenser" to "Condenser"
        )
        for (t in tokens) {
            micMap[t]?.let { label ->
                return SamplerGroupRole.MIC_LAYER to label
            }
        }

        MIC_NUM_REGEX.find(fullStem)?.let { m ->
            val clean = m.groupValues[1].replace('_', ' ').replace('-', ' ').trim()
            val formatted = clean.replaceFirstChar { it.uppercase() }
            return SamplerGroupRole.MIC_LAYER to formatted
        }

        return SamplerGroupRole.SUSTAIN to "Main"
    }

    // =========================================================================
    // 6. MAPPING MATH HELPERS
    // =========================================================================

    private fun computeKeyRanges(sortedRoots: List<Int>, autoKeyRange: Boolean): List<Pair<Int, Int>> {
        if (sortedRoots.isEmpty()) return emptyList()
        if (!autoKeyRange) {
            return sortedRoots.map { it to it }
        }
        if (sortedRoots.size == 1) {
            return listOf(0 to 127)
        }
        val result = ArrayList<Pair<Int, Int>>(sortedRoots.size)
        for (i in sortedRoots.indices) {
            val lo = if (i == 0) {
                (sortedRoots[0] - 12).coerceAtLeast(0)
            } else {
                val prevMid = (sortedRoots[i - 1] + sortedRoots[i]) / 2
                (prevMid + 1).coerceIn(0, 127)
            }
            val hi = if (i == sortedRoots.lastIndex) {
                (sortedRoots[i] + 12).coerceAtMost(127)
            } else {
                ((sortedRoots[i] + sortedRoots[i + 1]) / 2).coerceIn(lo, 127)
            }
            result.add(lo to hi)
        }
        return result
    }

    /**
     * Computes `(loVel, hiVel, ccCrossfade)` for a dynamic layer.
     * - Velocity Split mode: evenly partitions `0..127` with zero gaps.
     * - CC1 Dynamic Crossfade mode: sets `loVel = 0, hiVel = 127` and builds an overlapping
     *   equal-power trapezoidal [CrossfadeRange] on CC1 across `0..127`.
     */
    private fun computeDynamicWindow(
        layerIndex: Int,
        totalLayers: Int,
        useCc1Crossfade: Boolean
    ): Triple<Int, Int, CrossfadeRange> {
        if (totalLayers <= 1) {
            return Triple(0, 127, CrossfadeRange.NONE)
        }
        if (!useCc1Crossfade) {
            val lo = if (layerIndex == 0) 0 else ((layerIndex * 128) / totalLayers).coerceIn(0, 127)
            val hi = if (layerIndex == totalLayers - 1) 127 else (((layerIndex + 1) * 128) / totalLayers - 1).coerceIn(lo, 127)
            return Triple(lo, hi, CrossfadeRange.NONE)
        }

        // Overlapping equal-power CC1 crossfades (anchors evenly distributed across 0..127)
        val anchors = IntArray(totalLayers) { idx ->
            ((idx * 127.0) / (totalLayers - 1).coerceAtLeast(1)).roundToInt().coerceIn(0, 127)
        }
        val inLo = if (layerIndex == 0) -1 else anchors[layerIndex - 1]
        val inHi = if (layerIndex == 0) -1 else anchors[layerIndex]
        val outLo = if (layerIndex == totalLayers - 1) -1 else anchors[layerIndex]
        val outHi = if (layerIndex == totalLayers - 1) -1 else anchors[layerIndex + 1]

        val xf = CrossfadeRange(
            inLo = inLo,
            inHi = inHi,
            outLo = outLo,
            outHi = outHi,
            curve = XfadeCurve.EQUAL_POWER,
            ccNumber = 1
        )
        return Triple(0, 127, xf)
    }

    private fun roleSortOrder(role: SamplerGroupRole): Int = when (role) {
        SamplerGroupRole.SUSTAIN -> 0
        SamplerGroupRole.MIC_LAYER -> 1
        SamplerGroupRole.KEYSWITCH_ARTICULATION -> 2
        SamplerGroupRole.LEGATO_INTERVAL -> 3
        SamplerGroupRole.RELEASE -> 4
    }

    private fun readFullyOrFalse(input: InputStream, buf: ByteArray, len: Int): Boolean {
        var total = 0
        while (total < len) {
            val r = input.read(buf, total, len - total)
            if (r <= 0) return false
            total += r
        }
        return true
    }

    private fun skipExact(input: InputStream, bytes: Long): Boolean {
        var remaining = bytes
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val r = input.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (r <= 0) return false
                remaining -= r
            }
        }
        return true
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef".toCharArray()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(hex[(b.toInt() ushr 4) and 0xF]).append(hex[b.toInt() and 0xF])
        }
        return sb.toString()
    }
}
