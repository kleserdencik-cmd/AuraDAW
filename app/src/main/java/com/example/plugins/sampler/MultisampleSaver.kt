package com.example.plugins.sampler

import android.content.Context
import android.net.Uri
import com.example.plugins.sampler.kontakt.SamplerLiveGroupState
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Bitwig / Studio One `.multisample` writer + AuraDAW `sampler_engine.json` exporter.
 *
 * Strictly complies with `MULTISAMPLE_SPEC.md`:
 * - `multisample.xml` encoded as UTF-8 with `standalone="yes"`, `Locale.US` decimal formatting,
 *   all WAV files placed in ZIP root with sanitized collision-free filenames, and 0-based `<group>` indexing.
 * - **ALL ZIP entries** (`multisample.xml`, `sampler_engine.json`, and every `.wav`) are stored
 *   uncompressed via [ZipEntry.STORED] with precomputed exact byte size and CRC-32, and NO
 *   extra fields or creation-time headers — ensuring instant zero-unpack DFD streaming on reload
 *   AND full compatibility with Bitwig Studio & PreSonus Studio One.
 * - Deduplicates shared [SampleBuffer] references so multi-zone instruments never duplicate WAV data.
 * - Streams DFD-backed [SampleBuffer]s in small chunks (2-pass CRC32 + direct stream) so exporting
 *   huge multi-sampled instruments never causes OOM on Android.
 */
object MultisampleSaver {

    private val BITWIG_GROUP_COLORS = arrayOf(
        "d92e24", // Crimson
        "28a79d", // Teal
        "e59819", // Amber
        "7d5fff", // Violet
        "2e9e5b", // Emerald
        "3b82f6", // Cobalt
        "d946ef", // Magenta
        "ec6b2d"  // Tangerine
    )

    private data class ExportedWavRef(
        val fileName: String,
        val buffer: SampleBuffer,
        val sampleRate: Int,
        val numChannels: Int,
        val totalFrames: Int,
        val unityNote: Int,
        val loopStart: Int,
        val loopEnd: Int,
        val hasLoop: Boolean
    )

    /**
     * Exports [instrument] + current engine parameters to a local `.multisample` [File] atomically.
     */
    fun saveToFile(
        instrument: SamplerInstrument,
        targetFile: File,
        macroParams: Map<String, Float> = emptyMap(),
        masterFxParams: Map<String, Float> = emptyMap(),
        metadataOverride: SamplerInstrumentMetadata? = null,
        excludeMutedGroups: Boolean = false,
        liveGroupState: SamplerLiveGroupState? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): Result<File> = runCatching {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            BufferedOutputStream(FileOutputStream(tmpFile), 65536).use { bos ->
                saveToOutputStream(
                    outputStream = bos,
                    instrument = instrument,
                    macroParams = macroParams,
                    masterFxParams = masterFxParams,
                    metadataOverride = metadataOverride,
                    excludeMutedGroups = excludeMutedGroups,
                    liveGroupState = liveGroupState,
                    onProgress = onProgress
                )
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            targetFile
        } catch (t: Throwable) {
            try { tmpFile.delete() } catch (_: Throwable) {}
            throw t
        }
    }

    /**
     * Exports [instrument] + current engine parameters to an Android SAF [Uri] (zero permissions).
     */
    fun saveToUri(
        context: Context,
        uri: Uri,
        instrument: SamplerInstrument,
        macroParams: Map<String, Float> = emptyMap(),
        masterFxParams: Map<String, Float> = emptyMap(),
        metadataOverride: SamplerInstrumentMetadata? = null,
        excludeMutedGroups: Boolean = false,
        liveGroupState: SamplerLiveGroupState? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { rawOut ->
            BufferedOutputStream(rawOut, 65536).use { bos ->
                saveToOutputStream(
                    outputStream = bos,
                    instrument = instrument,
                    macroParams = macroParams,
                    masterFxParams = masterFxParams,
                    metadataOverride = metadataOverride,
                    excludeMutedGroups = excludeMutedGroups,
                    liveGroupState = liveGroupState,
                    onProgress = onProgress
                )
            }
        } ?: error("Не удалось открыть поток записи для выбранного .multisample файла")
    }

    /**
     * Core pure-Kotlin `.multisample` ZIP stream writer.
     */
    fun saveToOutputStream(
        outputStream: OutputStream,
        instrument: SamplerInstrument,
        macroParams: Map<String, Float> = emptyMap(),
        masterFxParams: Map<String, Float> = emptyMap(),
        metadataOverride: SamplerInstrumentMetadata? = null,
        excludeMutedGroups: Boolean = false,
        liveGroupState: SamplerLiveGroupState? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ) {
        val exportInst = prepareInstrumentForExport(instrument, excludeMutedGroups, liveGroupState)
        require(exportInst.regions.isNotEmpty()) {
            if (excludeMutedGroups) {
                "Все группы заглушены (Muted) — нечего сохранять в .multisample"
            } else {
                "Инструмент не содержит сэмплов для экспорта"
            }
        }
        onProgress?.invoke(0.03f, "Подготовка сэмплов…")

        val meta = resolveMetadata(exportInst, metadataOverride)

        // 1. Deduplicate SampleBuffer instances so shared audio buffers are written ONLY once
        // (and samples belonging exclusively to excluded muted groups are never packed into ZIP)
        val bufferToWav = IdentityHashMap<SampleBuffer, ExportedWavRef>(exportInst.regions.size)
        val uniqueWavs = ArrayList<ExportedWavRef>()
        val usedFileNames = HashSet<String>()

        val basePrefix = sanitizeFileComponent(meta.name.ifBlank { exportInst.presetName }).ifBlank { "Sample" }

        for (i in exportInst.regions.indices) {
            val reg = exportInst.regions[i]
            val buf = reg.buffer
            if (buf.frameCount <= 0) continue
            if (!bufferToWav.containsKey(buf)) {
                val noteLabel = midiNoteLabel(reg.rootKey)
                val rawStem = "${basePrefix}_${noteLabel}_${reg.rootKey}"
                val fileName = allocateUniqueWavName(rawStem, usedFileNames)
                val hasLoop = (reg.loopMode == SampleLoopMode.LOOP_CONTINUOUS || reg.loopMode == SampleLoopMode.LOOP_SUSTAIN) &&
                    reg.loopEnd > reg.loopStart
                val wavRef = ExportedWavRef(
                    fileName = fileName,
                    buffer = buf,
                    sampleRate = buf.sampleRate.coerceAtLeast(8000),
                    numChannels = if (buf.isStereo) 2 else 1,
                    totalFrames = buf.frameCount,
                    unityNote = reg.rootKey.coerceIn(0, 127),
                    loopStart = if (hasLoop) reg.loopStart.coerceIn(0, buf.frameCount - 1) else 0,
                    loopEnd = if (hasLoop) reg.loopEnd.coerceIn(1, buf.frameCount) else 0,
                    hasLoop = hasLoop
                )
                bufferToWav[buf] = wavRef
                uniqueWavs.add(wavRef)
            }
        }
        require(uniqueWavs.isNotEmpty()) { "Нет валидных аудиоданных для сохранения" }

        onProgress?.invoke(0.08f, "Генерация multisample.xml…")

        // 2. Build multisample.xml (strictly per MULTISAMPLE_SPEC.md)
        val xmlBytes = buildMultisampleXml(exportInst, meta, bufferToWav).toByteArray(Charsets.UTF_8)

        // 3. Build sampler_engine.json (AuraDAW native engine state extension)
        val liveLegatoCode = liveGroupState?.getLegatoMode()?.code
            ?: exportInst.engineExtension?.legatoMode
            ?: "poly"
        val engineExt = SamplerEngineExtension.fromInstrumentAndParams(
            instrument = exportInst,
            macroParams = macroParams,
            masterFxParams = masterFxParams,
            legatoMode = liveLegatoCode
        ).let { ext ->
            if (liveGroupState != null) ext.copy(legatoMode = liveLegatoCode) else ext
        }
        val engineJsonBytes = engineExt.toJsonString().toByteArray(Charsets.UTF_8)

        // 4. Write ZIP container with EVERY entry strictly ZipEntry.STORED (no extra fields!)
        ZipOutputStream(outputStream).use { zos ->
            zos.setLevel(0)

            writeStoredByteEntry(zos, MultisampleLoader.XML_ENTRY_NAME, xmlBytes)
            writeStoredByteEntry(zos, SamplerEngineExtension.ENGINE_JSON_ENTRY, engineJsonBytes)

            val totalWavs = uniqueWavs.size
            for (idx in uniqueWavs.indices) {
                val wavRef = uniqueWavs[idx]
                writeStoredWavEntry(zos, wavRef)
                val pct = 0.12f + 0.86f * ((idx + 1).toFloat() / totalWavs.coerceAtLeast(1).toFloat())
                onProgress?.invoke(pct, "Упаковка WAV: ${idx + 1} / $totalWavs")
            }

            zos.finish()
        }

        onProgress?.invoke(1.0f, "Сохранено")
    }

    /**
     * Projects live Group Manager edits ([liveGroupState]) onto [instrument] and optionally removes
     * all muted groups (and their regions) with clean 0-based group re-indexing.
     */
    private fun prepareInstrumentForExport(
        instrument: SamplerInstrument,
        excludeMutedGroups: Boolean,
        liveGroupState: SamplerLiveGroupState?
    ): SamplerInstrument {
        val state = liveGroupState ?: instrument.liveGroupState
        if (!excludeMutedGroups && state == null) return instrument

        val srcGroups = instrument.groups
        val oldToNewIndex = IntArray(srcGroups.size) { -1 }
        val keptGroups = ArrayList<SamplerGroup>(srcGroups.size)

        for (i in srcGroups.indices) {
            val g = srcGroups[i]
            val isMuted = if (state != null && i < state.groupCount) state.muted[i] else g.muted
            val isSolo = if (state != null && i < state.groupCount) state.solo[i] else g.solo
            val vol = if (state != null && i < state.groupCount) state.volumeLinear[i] else g.volumeLinear
            val pan = if (state != null && i < state.groupCount) state.pan[i] else g.pan
            val role = if (state != null && i < state.groupCount) state.getRole(i) else g.role
            val interval = if (state != null && i < state.groupCount) state.intervalSemitones[i] else g.intervalSemitones

            if (excludeMutedGroups && isMuted) continue

            val newIdx = keptGroups.size
            oldToNewIndex[i] = newIdx
            keptGroups.add(
                SamplerGroup(
                    index = newIdx,
                    name = g.name,
                    role = role,
                    intervalSemitones = if (role == SamplerGroupRole.LEGATO_INTERVAL) interval else 0,
                    groupId = g.groupId,
                    offByGroup = g.offByGroup,
                    offMode = g.offMode,
                    offTimeSec = g.offTimeSec,
                    polyphonyLimit = g.polyphonyLimit,
                    notePolyphonyLimit = g.notePolyphonyLimit,
                    keyswitchLo = g.keyswitchLo,
                    keyswitchHi = g.keyswitchHi,
                    keyswitchKey = g.keyswitchKey,
                    roundRobinLength = g.roundRobinLength,
                    roundRobinMode = g.roundRobinMode,
                    volumeLinear = vol,
                    pan = pan,
                    transpose = g.transpose,
                    tuneCents = g.tuneCents,
                    ccGateNumber = g.ccGateNumber,
                    ccGateLo = g.ccGateLo,
                    ccGateHi = g.ccGateHi,
                    ccCrossfade = g.ccCrossfade,
                    muted = isMuted,
                    solo = isSolo
                )
            )
        }

        val keptRegions = ArrayList<SamplerRegion>(instrument.regions.size)
        for (r in instrument.regions) {
            val mappedIdx = if (r.groupIndex in oldToNewIndex.indices) oldToNewIndex[r.groupIndex] else -1
            if (mappedIdx < 0) continue
            val grpRole = keptGroups[mappedIdx].role
            val effTrigger = if (grpRole == SamplerGroupRole.RELEASE && r.triggerMode == TriggerMode.ATTACK) {
                TriggerMode.RELEASE
            } else {
                r.triggerMode
            }
            if (mappedIdx == r.groupIndex && effTrigger == r.triggerMode) {
                keptRegions.add(r)
            } else {
                keptRegions.add(
                    SamplerRegion(
                        groupIndex = mappedIdx,
                        loKey = r.loKey,
                        hiKey = r.hiKey,
                        rootKey = r.rootKey,
                        loVel = r.loVel,
                        hiVel = r.hiVel,
                        triggerMode = effTrigger,
                        rtDecayDbPerSec = r.rtDecayDbPerSec,
                        seqLength = r.seqLength,
                        seqPosition = r.seqPosition,
                        loRand = r.loRand,
                        hiRand = r.hiRand,
                        swLoKey = r.swLoKey,
                        swHiKey = r.swHiKey,
                        swLast = r.swLast,
                        swPrevious = r.swPrevious,
                        loccNumber = r.loccNumber,
                        loccLo = r.loccLo,
                        loccHi = r.loccHi,
                        velCrossfade = r.velCrossfade,
                        keyCrossfade = r.keyCrossfade,
                        ccCrossfade = r.ccCrossfade,
                        coarseTune = r.coarseTune,
                        fineTuneCents = r.fineTuneCents,
                        scaleTuning = r.scaleTuning,
                        pitchRandomCents = r.pitchRandomCents,
                        buffer = r.buffer,
                        startOffset = r.startOffset,
                        endOffset = r.endOffset,
                        offsetRandom = r.offsetRandom,
                        loopStart = r.loopStart,
                        loopEnd = r.loopEnd,
                        loopMode = r.loopMode,
                        loopCrossfadeSamples = r.loopCrossfadeSamples,
                        direction = r.direction,
                        attenuationLinear = r.attenuationLinear,
                        pan = r.pan,
                        ampVelTrack = r.ampVelTrack,
                        ampKeyTrackDb = r.ampKeyTrackDb,
                        ampRandomDb = r.ampRandomDb,
                        ampEnv = r.ampEnv,
                        modEnv = r.modEnv,
                        modEnvToFilterCents = r.modEnvToFilterCents,
                        modEnvToPitchCents = r.modEnvToPitchCents,
                        filterType = r.filterType,
                        filterCutoffHz = r.filterCutoffHz,
                        filterResonanceQ = r.filterResonanceQ,
                        filterKeyTrackCents = r.filterKeyTrackCents,
                        filterVelTrackCents = r.filterVelTrackCents,
                        modLfo = r.modLfo,
                        vibLfo = r.vibLfo,
                        groupId = r.groupId,
                        offByGroup = r.offByGroup,
                        offMode = r.offMode,
                        offTimeSec = r.offTimeSec,
                        polyphonyLimit = r.polyphonyLimit,
                        notePolyphonyLimit = r.notePolyphonyLimit,
                        modRoutes = r.modRoutes
                    )
                )
            }
        }

        return SamplerInstrument.build(
            libraryPath = instrument.libraryPath,
            bank = instrument.bank,
            preset = instrument.preset,
            presetName = instrument.presetName,
            formatTag = instrument.formatTag,
            groups = keptGroups.toTypedArray(),
            regions = keptRegions.toTypedArray(),
            keyswitchLabels = instrument.keyswitchLabels,
            defaultKeyswitchKey = instrument.defaultKeyswitchKey,
            initialCcValues = instrument.initialCcValues,
            ccLabels = instrument.ccLabels,
            metadata = instrument.metadata,
            engineExtension = instrument.engineExtension
        )
    }

    private fun resolveMetadata(
        instrument: SamplerInstrument,
        override: SamplerInstrumentMetadata?
    ): SamplerInstrumentMetadata {
        val base = instrument.metadata
        val name = override?.name?.takeIf { it.isNotBlank() }
            ?: base.name.takeIf { it.isNotBlank() }
            ?: instrument.presetName.takeIf { it.isNotBlank() }
            ?: "Aura Instrument"
        val category = override?.category?.takeIf { it.isNotBlank() }
            ?: base.category.takeIf { it.isNotBlank() }
            ?: "Sampler"
        val creator = override?.creator?.takeIf { it.isNotBlank() }
            ?: base.creator.takeIf { it.isNotBlank() }
            ?: "AuraDAW"
        val description = override?.description?.takeIf { it.isNotBlank() }
            ?: base.description
        val keywords = when {
            !override?.keywords.isNullOrEmpty() -> override!!.keywords
            base.keywords.isNotEmpty() -> base.keywords
            else -> listOf("AuraDAW", "Multisample")
        }
        return SamplerInstrumentMetadata(
            name = name,
            category = category,
            creator = creator,
            description = description,
            keywords = keywords
        )
    }

    /**
     * Generates Bitwig / Studio One compliant `multisample.xml` strictly following `MULTISAMPLE_SPEC.md`.
     */
    private fun buildMultisampleXml(
        instrument: SamplerInstrument,
        meta: SamplerInstrumentMetadata,
        bufferToWav: IdentityHashMap<SampleBuffer, ExportedWavRef>
    ): String {
        val sb = StringBuilder(4096 + instrument.regions.size * 220)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<multisample name=\"").append(xmlAttrEscape(meta.name)).append("\">\n")
        sb.append("  <generator>AuraDAW</generator>\n")
        if (meta.category.isNotBlank()) {
            sb.append("  <category>").append(xmlTextEscape(meta.category)).append("</category>\n")
        }
        if (meta.creator.isNotBlank()) {
            sb.append("  <creator>").append(xmlTextEscape(meta.creator)).append("</creator>\n")
        }
        if (meta.description.isNotBlank()) {
            sb.append("  <description>").append(xmlTextEscape(meta.description)).append("</description>\n")
        }
        if (meta.keywords.isNotEmpty()) {
            sb.append("  <keywords>\n")
            for (kw in meta.keywords) {
                if (kw.isNotBlank()) {
                    sb.append("    <keyword>").append(xmlTextEscape(kw)).append("</keyword>\n")
                }
            }
            sb.append("  </keywords>\n")
        }

        // Emit 0-based `<group>` declarations matching SamplerInstrument.groups indices
        val groups = instrument.groups
        for (gIdx in groups.indices) {
            val g = groups[gIdx]
            val color = BITWIG_GROUP_COLORS[gIdx % BITWIG_GROUP_COLORS.size]
            val gName = g.name.ifBlank { "Group ${gIdx + 1}" }
            sb.append("  <group name=\"")
                .append(xmlAttrEscape(gName))
                .append("\" color=\"")
                .append(color)
                .append("\"/>\n")
        }

        // Emit `<sample>` elements in exact 1-to-1 order with `instrument.regions` (matching sampler_engine.json)
        for (reg in instrument.regions) {
            val wavRef = bufferToWav[reg.buffer] ?: continue
            val grpIdx = reg.groupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
            val grp = groups.getOrNull(grpIdx)

            val gainDb = linearToDb(reg.attenuationLinear)
            val startFrame = reg.startOffset.coerceIn(0, (wavRef.totalFrames - 1).coerceAtLeast(0))
            val stopFrame = reg.endOffset.coerceIn(startFrame + 1, wavRef.totalFrames)
            val isRoundRobin = reg.seqLength > 1 || (grp != null && grp.roundRobinLength > 1)

            sb.append("  <sample file=\"").append(xmlAttrEscape(wavRef.fileName)).append('"')
            sb.append(" group=\"").append(grpIdx).append('"')
            sb.append(" gain=\"").append(fmt2(gainDb)).append('"')
            if (abs(reg.pan) > 0.001f) {
                sb.append(" pan=\"").append(fmt2(reg.pan.coerceIn(-1f, 1f))).append('"')
            }
            sb.append(" sample-start=\"").append(fmt3(startFrame.toFloat())).append('"')
            sb.append(" sample-stop=\"").append(fmt3(stopFrame.toFloat())).append('"')
            if (reg.direction == SampleDirection.REVERSE) {
                sb.append(" reverse=\"true\"")
            }
            if (reg.loopMode == SampleLoopMode.ONE_SHOT) {
                sb.append(" one-shot=\"true\"")
            }
            if (isRoundRobin) {
                sb.append(" zone-logic=\"round-robin\"")
            }
            sb.append(">\n")

            // <key .../>
            val keyTrack = (reg.scaleTuning / 100f).coerceIn(0f, 12f)
            val tuneSemitones = reg.coarseTune.toFloat() + (reg.fineTuneCents / 100f)
            val keyLoFade = extractLowFade(reg.keyCrossfade, reg.loKey)
            val keyHiFade = extractHighFade(reg.keyCrossfade, reg.hiKey)

            sb.append("    <key low=\"").append(reg.loKey.coerceIn(0, 127)).append('"')
            sb.append(" high=\"").append(reg.hiKey.coerceIn(0, 127)).append('"')
            sb.append(" root=\"").append(reg.rootKey.coerceIn(0, 127)).append('"')
            sb.append(" track=\"").append(fmt4(keyTrack)).append('"')
            if (abs(tuneSemitones) > 0.001f) {
                sb.append(" tune=\"").append(fmt2(tuneSemitones)).append('"')
            }
            if (keyLoFade > 0) sb.append(" low-fade=\"").append(keyLoFade).append('"')
            if (keyHiFade > 0) sb.append(" high-fade=\"").append(keyHiFade).append('"')
            sb.append("/>\n")

            // <velocity .../>
            val velLoFade = extractLowFade(reg.velCrossfade, reg.loVel)
            val velHiFade = extractHighFade(reg.velCrossfade, reg.hiVel)
            sb.append("    <velocity low=\"").append(reg.loVel.coerceIn(0, 127)).append('"')
            sb.append(" high=\"").append(reg.hiVel.coerceIn(0, 127)).append('"')
            if (velLoFade > 0) sb.append(" low-fade=\"").append(velLoFade).append('"')
            if (velHiFade > 0) sb.append(" high-fade=\"").append(velHiFade).append('"')
            sb.append("/>\n")

            // <loop .../>
            val loopActive = (reg.loopMode == SampleLoopMode.LOOP_CONTINUOUS || reg.loopMode == SampleLoopMode.LOOP_SUSTAIN) &&
                reg.loopEnd > reg.loopStart
            if (loopActive) {
                val lStart = reg.loopStart.coerceIn(startFrame, (stopFrame - 1).coerceAtLeast(startFrame))
                val lStop = reg.loopEnd.coerceIn(lStart + 1, stopFrame)
                val loopLen = (lStop - lStart).coerceAtLeast(1)
                val fadeFrac = (reg.loopCrossfadeSamples.toFloat() / loopLen.toFloat()).coerceIn(0f, 1f)
                sb.append("    <loop mode=\"loop\" start=\"")
                    .append(fmt3(lStart.toFloat()))
                    .append("\" stop=\"")
                    .append(fmt3(lStop.toFloat()))
                    .append("\" fade=\"")
                    .append(fmt4(fadeFrac))
                    .append("\"/>\n")
            } else {
                sb.append("    <loop mode=\"off\"/>\n")
            }

            sb.append("  </sample>\n")
        }

        sb.append("</multisample>\n")
        return sb.toString()
    }

    /**
     * Writes an in-memory byte array as a clean `ZipEntry.STORED` entry (NO extra fields!).
     */
    private fun writeStoredByteEntry(zos: ZipOutputStream, entryName: String, data: ByteArray) {
        val crc = CRC32()
        crc.update(data)
        val entry = ZipEntry(entryName).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc.value
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    /**
     * Writes a 16-bit PCM WAV (plus optional RIFF `smpl` loop chunk) as a `ZipEntry.STORED` entry
     * without loading large DFD buffers entirely into RAM!
     *
     * Uses a lightweight 2-pass streaming approach:
     * - Pass 1 computes exact byte size & CRC-32 using small 8192-frame scratch arrays.
     * - Pass 2 writes the exact header, PCM data chunks, and optional `smpl` chunk into [zos].
     */
    private fun writeStoredWavEntry(zos: ZipOutputStream, wav: ExportedWavRef) {
        val numChannels = wav.numChannels
        val totalFrames = wav.totalFrames
        val dataBytesLong = totalFrames.toLong() * numChannels.toLong() * 2L
        require(dataBytesLong in 2L..0x7FFF_0000L) { "WAV size out of RIFF32 bounds" }
        val dataBytes = dataBytesLong.toInt()
        val smplChunk = if (wav.hasLoop) buildSmplChunk(wav) else null
        val smplSize = smplChunk?.size ?: 0
        val wavHeader = buildWavHeader(
            sampleRate = wav.sampleRate,
            numChannels = numChannels,
            dataBytes = dataBytes,
            extraChunksBytes = smplSize
        )
        val totalEntrySize = wavHeader.size.toLong() + dataBytesLong + smplSize.toLong()

        // Pass 1: compute exact CRC-32 streaming in small chunks
        val crc = CRC32()
        crc.update(wavHeader)
        streamPcm16Bytes(wav.buffer, numChannels, totalFrames) { chunk, len ->
            crc.update(chunk, 0, len)
        }
        if (smplChunk != null) {
            crc.update(smplChunk)
        }

        // Pass 2: emit clean STORED ZipEntry (NO creationTime / NO extra fields per MULTISAMPLE_SPEC.md!)
        val entry = ZipEntry(wav.fileName).apply {
            method = ZipEntry.STORED
            size = totalEntrySize
            compressedSize = totalEntrySize
            this.crc = crc.value
        }
        zos.putNextEntry(entry)
        zos.write(wavHeader)
        streamPcm16Bytes(wav.buffer, numChannels, totalFrames) { chunk, len ->
            zos.write(chunk, 0, len)
        }
        if (smplChunk != null) {
            zos.write(smplChunk)
        }
        zos.closeEntry()
    }

    /**
     * Streams all [totalFrames] of [buffer] as interleaved 16-bit little-endian PCM bytes into [consumer].
     * Works identically for RAM-only buffers and DFD-backed buffers (reads disk frames in 8192-frame chunks).
     */
    private fun streamPcm16Bytes(
        buffer: SampleBuffer,
        numChannels: Int,
        totalFrames: Int,
        consumer: (ByteArray, Int) -> Unit
    ) {
        val chunkFrames = 8192
        val pcmOut = ByteArray(chunkFrames * numChannels * 2)
        val dfd = buffer.dfdSource

        // First write frames resident in RAM (preload head or full RAM sample)
        val ramFrames = minOf(buffer.dataL.size, totalFrames)
        var offset = 0
        while (offset < ramFrames) {
            val count = minOf(chunkFrames, ramFrames - offset)
            val bytes = packShortsToPcm16(buffer.dataL, buffer.dataR, offset, count, numChannels, pcmOut)
            consumer(pcmOut, bytes)
            offset += count
        }

        // If DFD-backed and more frames live on disk, stream remaining frames from dfd.sourceFile
        if (dfd != null && offset < totalFrames && dfd.sourceFile.exists()) {
            val rawReadBuf = ByteArray(chunkFrames * dfd.frameBytes.coerceAtLeast(2))
            val tmpL = ShortArray(chunkFrames)
            val tmpR = if (dfd.numChannels >= 2) ShortArray(chunkFrames) else null

            RandomAccessFile(dfd.sourceFile, "r").use { raf ->
                while (offset < totalFrames) {
                    val wantFrames = minOf(chunkFrames, totalFrames - offset)
                    val bytePos = dfd.dataOffsetBytes + offset.toLong() * dfd.frameBytes.toLong()
                    var decoded = 0
                    if (bytePos >= 0L && bytePos < raf.length()) {
                        raf.seek(bytePos)
                        val wantBytes = minOf(wantFrames * dfd.frameBytes, rawReadBuf.size)
                        var readTotal = 0
                        while (readTotal < wantBytes) {
                            val n = raf.read(rawReadBuf, readTotal, wantBytes - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        decoded = readTotal / dfd.frameBytes
                        if (decoded > 0) {
                            WavSampleDecoder.decodePcmChunkIntoShorts(
                                rawBuf = rawReadBuf,
                                frameCount = decoded,
                                numChannels = dfd.numChannels,
                                bitsPerSample = dfd.bitsPerSample,
                                isFloat = dfd.isFloat,
                                outL = tmpL,
                                outR = tmpR,
                                outOffset = 0
                            )
                        }
                    }
                    // Pad any missing trailing frames with silence to guarantee exact byte size match
                    if (decoded < wantFrames) {
                        for (i in decoded until wantFrames) {
                            tmpL[i] = 0
                            tmpR?.set(i, 0)
                        }
                    }
                    val bytes = packShortsToPcm16(tmpL, tmpR, 0, wantFrames, numChannels, pcmOut)
                    consumer(pcmOut, bytes)
                    offset += wantFrames
                }
            }
        } else if (offset < totalFrames) {
            // Defensive zero-fill if source file disappeared mid-export
            pcmOut.fill(0)
            while (offset < totalFrames) {
                val wantFrames = minOf(chunkFrames, totalFrames - offset)
                consumer(pcmOut, wantFrames * numChannels * 2)
                offset += wantFrames
            }
        }
    }

    private fun packShortsToPcm16(
        dataL: ShortArray,
        dataR: ShortArray?,
        startFrame: Int,
        frameCount: Int,
        numChannels: Int,
        out: ByteArray
    ): Int {
        var bPos = 0
        if (numChannels >= 2) {
            for (i in 0 until frameCount) {
                val idx = startFrame + i
                val l = dataL[idx].toInt()
                val r = (dataR?.get(idx) ?: dataL[idx]).toInt()
                out[bPos++] = (l and 0xFF).toByte()
                out[bPos++] = ((l shr 8) and 0xFF).toByte()
                out[bPos++] = (r and 0xFF).toByte()
                out[bPos++] = ((r shr 8) and 0xFF).toByte()
            }
        } else {
            for (i in 0 until frameCount) {
                val l = dataL[startFrame + i].toInt()
                out[bPos++] = (l and 0xFF).toByte()
                out[bPos++] = ((l shr 8) and 0xFF).toByte()
            }
        }
        return bPos
    }

    private fun buildWavHeader(
        sampleRate: Int,
        numChannels: Int,
        dataBytes: Int,
        extraChunksBytes: Int
    ): ByteArray {
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes + extraChunksBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(numChannels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * numChannels * 2)
        bb.putShort((numChannels * 2).toShort())
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        return bb.array()
    }

    /**
     * Builds a standard 68-byte RIFF `smpl` chunk (8-byte header + 60-byte payload with 1 forward loop)
     * so exported WAVs also carry embedded root note & loop points for DAWs and samplers.
     */
    private fun buildSmplChunk(wav: ExportedWavRef): ByteArray {
        val bb = ByteBuffer.allocate(68).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("smpl".toByteArray(Charsets.US_ASCII))
        bb.putInt(60) // chunk size
        bb.putInt(0) // manufacturer
        bb.putInt(0) // product
        bb.putInt((1_000_000_000.0 / wav.sampleRate.coerceAtLeast(8000)).roundToInt()) // samplePeriod ns
        bb.putInt(wav.unityNote.coerceIn(0, 127)) // dwMIDIUnityNote
        bb.putInt(0) // dwMIDIPitchFraction
        bb.putInt(0) // smpteFormat
        bb.putInt(0) // smpteOffset
        bb.putInt(1) // cSampleLoops = 1
        bb.putInt(0) // samplerData
        // Loop 0 (24 bytes)
        bb.putInt(0) // cuePointId
        bb.putInt(0) // type: 0 = forward loop
        bb.putInt(wav.loopStart.coerceAtLeast(0)) // dwStart
        bb.putInt(wav.loopEnd.coerceAtLeast(wav.loopStart)) // dwEnd
        bb.putInt(0) // fraction
        bb.putInt(0) // playCount (infinite)
        return bb.array()
    }

    private fun extractLowFade(xf: CrossfadeRange, lowBound: Int): Int {
        if (!xf.isEnabled) return 0
        if (xf.inLo >= 0 && xf.inHi > xf.inLo) {
            return (xf.inHi - lowBound).coerceIn(0, 127)
        }
        return 0
    }

    private fun extractHighFade(xf: CrossfadeRange, highBound: Int): Int {
        if (!xf.isEnabled) return 0
        if (xf.outLo >= 0 && xf.outHi > xf.outLo) {
            return (highBound - xf.outLo).coerceIn(0, 127)
        }
        return 0
    }

    private fun linearToDb(linear: Float): Float {
        val clamped = linear.coerceIn(0.0001f, 4.0f)
        return (20.0 * log10(clamped.toDouble())).toFloat().coerceIn(-96f, 12f)
    }

    private fun allocateUniqueWavName(rawStem: String, used: HashSet<String>): String {
        val clean = sanitizeFileComponent(rawStem).ifBlank { "Sample" }.take(64)
        var candidate = "$clean.wav"
        var n = 2
        while (!used.add(candidate.lowercase())) {
            candidate = "${clean}_$n.wav"
            n++
        }
        return candidate
    }

    /**
     * Replaces filesystem/XML/shell unsafe characters (`\ / : * ? " < > | ' & ` $ ; %`) with `_`
     * per `MULTISAMPLE_SPEC.md` `SafeFileNames`.
     */
    internal fun sanitizeFileComponent(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            val safe = when (ch) {
                '\\', '/', ':', '*', '?', '"', '<', '>', '|', '\'', '&', '`', '$', ';', '%' -> '_'
                else -> if (ch.code < 32) '_' else ch
            }
            sb.append(safe)
        }
        return sb.toString().replace(Regex("_+"), "_").trim('_', ' ')
    }

    private fun midiNoteLabel(midi: Int): String {
        val names = arrayOf("C", "Cs", "D", "Ds", "E", "F", "Fs", "G", "Gs", "A", "As", "B")
        val clamped = midi.coerceIn(0, 127)
        val oct = (clamped / 12) - 1
        return "${names[clamped % 12]}$oct"
    }

    private fun fmt2(v: Float): String = String.format(Locale.US, "%.2f", if (v.isFinite()) v else 0f)
    private fun fmt3(v: Float): String = String.format(Locale.US, "%.3f", if (v.isFinite()) v else 0f)
    private fun fmt4(v: Float): String = String.format(Locale.US, "%.4f", if (v.isFinite()) v else 0f)

    private fun xmlAttrEscape(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private fun xmlTextEscape(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }
}
