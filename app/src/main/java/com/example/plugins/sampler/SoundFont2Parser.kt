package com.example.plugins.sampler

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.pow

/**
 * Pure-Kotlin SoundFont 2.04 (`.sf2`) & SoundFont 3.0 (`.sf3` Ogg Vorbis) RIFF parser
 * mapping directly into the unified [SamplerInstrument] model with zero-OOM mobile execution.
 *
 * CRITICAL MEMORY & SF3 DESIGN:
 * - [parseMetadata] reads ONLY `INFO` and `pdta` headers and records `sdta/smpl` file offset.
 *   It NEVER reads or decodes the `sdta` audio blob.
 * - For `.sf2` (16-bit PCM): [loadInstrument] reads via `RandomAccessFile` ONLY the slices
 *   referenced by `(bank, preset)` with live-heap-aware stride budgeting & LRU caching.
 * - For `.sf3` (Ogg Vorbis, `sfSampleType & 0x0010 != 0`):
 *   - `dwStart` / `dwEnd` are **byte offsets** inside the `smpl` chunk.
 *   - `dwStartloop` / `dwEndloop` are **0-based decoded PCM frame offsets** relative to this sample.
 *   - [loadInstrument] lazily decodes ONLY the unique Ogg Vorbis slices used by the chosen preset
 *     in parallel on `Dispatchers.Default.limitedParallelism(3)` via custom [android.media.MediaDataSource]
 *     (zero temp files!) with bounded LRU caching in [SamplerSampleCache].
 */
object SoundFont2Parser {

    // SF2 Generator IDs (SoundFont 2.04 / 3.0 spec)
    private const val GEN_START_ADDRS_OFFSET = 0
    private const val GEN_END_ADDRS_OFFSET = 1
    private const val GEN_STARTLOOP_ADDRS_OFFSET = 2
    private const val GEN_ENDLOOP_ADDRS_OFFSET = 3
    private const val GEN_START_ADDRS_COARSE_OFFSET = 4
    private const val GEN_MOD_LFO_TO_PITCH = 5
    private const val GEN_VIB_LFO_TO_PITCH = 6
    private const val GEN_MOD_ENV_TO_PITCH = 7
    private const val GEN_INITIAL_FILTER_FC = 8
    private const val GEN_INITIAL_FILTER_Q = 9
    private const val GEN_MOD_LFO_TO_FILTER_FC = 10
    private const val GEN_MOD_ENV_TO_FILTER_FC = 11
    private const val GEN_END_ADDRS_COARSE_OFFSET = 12
    private const val GEN_MOD_LFO_TO_VOLUME = 13
    private const val GEN_PAN = 17
    private const val GEN_DELAY_MOD_LFO = 21
    private const val GEN_FREQ_MOD_LFO = 22
    private const val GEN_DELAY_VIB_LFO = 23
    private const val GEN_FREQ_VIB_LFO = 24
    private const val GEN_DELAY_MOD_ENV = 25
    private const val GEN_ATTACK_MOD_ENV = 26
    private const val GEN_HOLD_MOD_ENV = 27
    private const val GEN_DECAY_MOD_ENV = 28
    private const val GEN_SUSTAIN_MOD_ENV = 29
    private const val GEN_RELEASE_MOD_ENV = 30
    private const val GEN_KEYNUM_TO_MOD_ENV_HOLD = 31
    private const val GEN_KEYNUM_TO_MOD_ENV_DECAY = 32
    private const val GEN_DELAY_VOL_ENV = 33
    private const val GEN_ATTACK_VOL_ENV = 34
    private const val GEN_HOLD_VOL_ENV = 35
    private const val GEN_DECAY_VOL_ENV = 36
    private const val GEN_SUSTAIN_VOL_ENV = 37
    private const val GEN_RELEASE_VOL_ENV = 38
    private const val GEN_KEYNUM_TO_VOL_ENV_HOLD = 39
    private const val GEN_KEYNUM_TO_VOL_ENV_DECAY = 40
    private const val GEN_INSTRUMENT = 41
    private const val GEN_KEY_RANGE = 43
    private const val GEN_VEL_RANGE = 44
    private const val GEN_STARTLOOP_ADDRS_COARSE_OFFSET = 45
    private const val GEN_INITIAL_ATTENUATION = 48
    private const val GEN_ENDLOOP_ADDRS_COARSE_OFFSET = 50
    private const val GEN_COARSE_TUNE = 51
    private const val GEN_FINE_TUNE = 52
    private const val GEN_SAMPLE_ID = 53
    private const val GEN_SAMPLE_MODES = 54
    private const val GEN_SCALE_TUNING = 56
    private const val GEN_EXCLUSIVE_CLASS = 57
    private const val GEN_OVERRIDING_ROOT_KEY = 58

    private const val SAMPLE_TYPE_RIGHT = 0x0002
    private const val SAMPLE_TYPE_LEFT = 0x0004
    /** SoundFont 3.0 bit flag indicating Ogg Vorbis compression in `shdr.sfSampleType`. */
    const val SAMPLE_TYPE_VORBIS = 0x0010

    data class Sf2PresetHeader(
        val name: String,
        val preset: Int,
        val bank: Int,
        val bagIndex: Int
    )

    data class Sf2InstHeader(val name: String, val bagIndex: Int)

    data class Sf2SampleHeader(
        val name: String,
        val start: Int,
        val end: Int,
        val startLoop: Int,
        val endLoop: Int,
        val sampleRate: Int,
        val originalPitch: Int,
        val pitchCorrection: Int,
        val sampleLink: Int,
        val sampleType: Int
    ) {
        /** True if this sample header points to a compressed Ogg Vorbis stream (SoundFont 3.0). */
        val isVorbis: Boolean get() = (sampleType and SAMPLE_TYPE_VORBIS) != 0
    }

    class Sf2FileIndex(
        val filePath: String,
        val lastModified: Long,
        val bankName: String,
        val smplDataOffset: Long,
        val smplDataBytes: Long,
        val presets: List<Sf2PresetHeader>,
        val presetRefs: List<SamplerPresetRef>,
        val pbagGenIdx: IntArray,
        val pgenOps: ShortArray,
        val pgenAmts: ShortArray,
        val insts: List<Sf2InstHeader>,
        val ibagGenIdx: IntArray,
        val igenOps: ShortArray,
        val igenAmts: ShortArray,
        val samples: List<Sf2SampleHeader>,
        val isSf3: Boolean = false
    )

    private val metadataCache = ConcurrentHashMap<String, Sf2FileIndex>()

    fun invalidateCache(filePath: String) {
        metadataCache.remove(filePath)
    }

    fun isValidSf2Header(file: File): Boolean {
        if (!file.exists() || file.length() < 12L) return false
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val h = ByteArray(12)
                if (raf.read(h) != 12) return false
                String(h, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(h, 8, 4, Charsets.US_ASCII) == "sfbk"
            }
        } catch (_: Exception) {
            false
        }
    }

    fun parseMetadata(file: File): Sf2FileIndex? {
        if (!file.exists() || !file.isFile) return null
        val path = file.absolutePath
        val mtime = file.lastModified()
        metadataCache[path]?.let { cached ->
            if (cached.lastModified == mtime) return cached
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val root = ByteArray(12)
                if (raf.read(root) != 12) return null
                if (String(root, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(root, 8, 4, Charsets.US_ASCII) != "sfbk"
                ) return null

                var bankName = file.nameWithoutExtension
                var smplOffset = -1L
                var smplBytes = 0L

                var phdrBytes: ByteArray? = null
                var pbagBytes: ByteArray? = null
                var pgenBytes: ByteArray? = null
                var instBytes: ByteArray? = null
                var ibagBytes: ByteArray? = null
                var igenBytes: ByteArray? = null
                var shdrBytes: ByteArray? = null

                val fileLen = raf.length()
                val hdr = ByteArray(8)

                while (raf.filePointer + 8 <= fileLen) {
                    if (raf.read(hdr) != 8) break
                    val chunkId = String(hdr, 0, 4, Charsets.US_ASCII)
                    val chunkSize = readUInt32LE(hdr, 4)
                    val chunkDataStart = raf.filePointer
                    val chunkEnd = (chunkDataStart + chunkSize).coerceAtMost(fileLen)
                    val nextChunk = chunkDataStart + chunkSize + (chunkSize and 1L)

                    if (chunkId == "LIST" && chunkSize >= 4L && chunkDataStart + 4L <= fileLen) {
                        val listTypeBytes = ByteArray(4)
                        raf.readFully(listTypeBytes)
                        val listType = String(listTypeBytes, Charsets.US_ASCII)

                        while (raf.filePointer + 8 <= chunkEnd) {
                            if (raf.read(hdr) != 8) break
                            val subId = String(hdr, 0, 4, Charsets.US_ASCII)
                            val rawSubSize = readUInt32LE(hdr, 4)
                            val subStart = raf.filePointer
                            val available = (chunkEnd - subStart).coerceAtLeast(0L)
                            val safeSubSize = rawSubSize.coerceAtMost(available)
                            val subNext = subStart + rawSubSize + (rawSubSize and 1L)

                            when (listType) {
                                "INFO" -> {
                                    if (subId == "INAM" && safeSubSize in 1L..512L) {
                                        val b = ByteArray(safeSubSize.toInt())
                                        raf.readFully(b)
                                        val s = readCString(b, 0, b.size)
                                        if (s.isNotBlank()) bankName = s
                                    }
                                }

                                "sdta" -> {
                                    if (subId == "smpl" && safeSubSize > 0L) {
                                        smplOffset = subStart
                                        smplBytes = safeSubSize
                                    }
                                }

                                "pdta" -> {
                                    if (safeSubSize in 1L..(16L * 1024L * 1024L)) {
                                        when (subId) {
                                            "phdr" -> phdrBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "pbag" -> pbagBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "pgen" -> pgenBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "inst" -> instBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "ibag" -> ibagBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "igen" -> igenBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                            "shdr" -> shdrBytes = ByteArray(safeSubSize.toInt()).also { raf.readFully(it) }
                                        }
                                    }
                                }
                            }

                            if (subNext > chunkEnd || subNext <= subStart) break
                            raf.seek(subNext)
                        }
                    }

                    if (nextChunk > fileLen || nextChunk <= chunkDataStart) break
                    raf.seek(nextChunk)
                }

                if (smplOffset < 0L || phdrBytes == null || pbagBytes == null || pgenBytes == null ||
                    instBytes == null || ibagBytes == null || igenBytes == null || shdrBytes == null
                ) return null

                val phdrs = parsePhdrs(phdrBytes)
                val pbagGenIdx = parseBagGenIndices(pbagBytes)
                val (pgenOps, pgenAmts) = parseGenArrays(pgenBytes)
                val insts = parseInsts(instBytes)
                val ibagGenIdx = parseBagGenIndices(ibagBytes)
                val (igenOps, igenAmts) = parseGenArrays(igenBytes)
                val shdrs = parseShdrs(shdrBytes)

                val validPresets = if (phdrs.size > 1) phdrs.dropLast(1) else emptyList()
                val refs = validPresets
                    .map { SamplerPresetRef(bank = it.bank, preset = it.preset, name = it.name.ifBlank { "Preset ${it.bank}:${it.preset}" }) }
                    .sortedWith(compareBy<SamplerPresetRef> { it.bank }.thenBy { it.preset })

                val validShdrs = if (shdrs.size > 1) shdrs.dropLast(1) else shdrs
                val isSf3 = file.extension.equals("sf3", ignoreCase = true) || validShdrs.any { it.isVorbis }

                val index = Sf2FileIndex(
                    filePath = path,
                    lastModified = mtime,
                    bankName = bankName,
                    smplDataOffset = smplOffset,
                    smplDataBytes = smplBytes,
                    presets = phdrs,
                    presetRefs = refs,
                    pbagGenIdx = pbagGenIdx,
                    pgenOps = pgenOps,
                    pgenAmts = pgenAmts,
                    insts = insts,
                    ibagGenIdx = ibagGenIdx,
                    igenOps = igenOps,
                    igenAmts = igenAmts,
                    samples = shdrs,
                    isSf3 = isSf3
                )
                if (metadataCache.size >= 4) metadataCache.clear()
                metadataCache[path] = index
                index
            }
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Loads the selected `(bank, preset)` directly into a unified [SamplerInstrument],
     * lazily reading PCM16 slices (`.sf2`) or parallel-decoding Ogg Vorbis slices (`.sf3`).
     */
    fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        return try {
            loadInstrumentInternal(file, bank, preset, onProgress)
        } catch (_: OutOfMemoryError) {
            SamplerSampleCache.clear()
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Backward-compatible preset loader wrapping [loadInstrument].
     */
    fun loadPreset(file: File, bank: Int, preset: Int): LoadedSamplerPreset? =
        loadInstrument(file, bank, preset)?.let { LoadedSamplerPreset.fromInstrument(it) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun loadInstrumentInternal(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? {
        onProgress?.invoke(0.05f, "Чтение SoundFont…")
        val index = parseMetadata(file) ?: return null
        if (index.presets.size <= 1) return null

        val pIdx = index.presets.dropLast(1).indexOfFirst { it.bank == bank && it.preset == preset }
            .takeIf { it >= 0 } ?: 0
        val phdr = index.presets[pIdx]
        val nextPhdr = index.presets[pIdx + 1]

        val pBagStart = phdr.bagIndex.coerceIn(0, index.pbagGenIdx.size)
        val pBagEnd = nextPhdr.bagIndex.coerceIn(pBagStart, index.pbagGenIdx.size)
        if (pBagStart >= pBagEnd) return null

        val rawZones = ArrayList<RawSf2Zone>(32)
        val builtGroups = ArrayList<SamplerGroup>(4)

        val pGlobalHas = BooleanArray(64)
        val pGlobalAmt = IntArray(64)
        val pHas = BooleanArray(64)
        val pAmt = IntArray(64)
        val iGlobalHas = BooleanArray(64)
        val iGlobalAmt = IntArray(64)
        val iHas = BooleanArray(64)
        val iAmt = IntArray(64)

        var firstLocalPBag = pBagStart
        if (!bagHasOp(index.pbagGenIdx, index.pgenOps, pBagStart, GEN_INSTRUMENT)) {
            fillBagOps(index.pbagGenIdx, index.pgenOps, index.pgenAmts, pBagStart, pGlobalHas, pGlobalAmt)
            firstLocalPBag = pBagStart + 1
        }

        val maxSmplSamplesLong = (index.smplDataBytes / 2L).coerceAtMost(Int.MAX_VALUE.toLong())
        val maxSmplSamples = maxSmplSamplesLong.toInt()
        if (index.smplDataBytes <= 2L) return null

        for (pb in firstLocalPBag until pBagEnd) {
            val instId = findLastBagOpRaw(index.pbagGenIdx, index.pgenOps, index.pgenAmts, pb, GEN_INSTRUMENT)
            if (instId < 0 || instId >= index.insts.size - 1) continue

            System.arraycopy(pGlobalHas, 0, pHas, 0, 64)
            System.arraycopy(pGlobalAmt, 0, pAmt, 0, 64)
            fillBagOps(index.pbagGenIdx, index.pgenOps, index.pgenAmts, pb, pHas, pAmt)

            val pLoKey = if (pHas[GEN_KEY_RANGE]) pAmt[GEN_KEY_RANGE] and 0xFF else 0
            val pHiKey = if (pHas[GEN_KEY_RANGE]) (pAmt[GEN_KEY_RANGE] shr 8) and 0xFF else 127
            val pLoVel = if (pHas[GEN_VEL_RANGE]) pAmt[GEN_VEL_RANGE] and 0xFF else 0
            val pHiVel = if (pHas[GEN_VEL_RANGE]) (pAmt[GEN_VEL_RANGE] shr 8) and 0xFF else 127

            val instHdr = index.insts[instId]
            val nextInstHdr = index.insts[instId + 1]
            val iBagStart = instHdr.bagIndex.coerceIn(0, index.ibagGenIdx.size)
            val iBagEnd = nextInstHdr.bagIndex.coerceIn(iBagStart, index.ibagGenIdx.size)
            if (iBagStart >= iBagEnd) continue

            val groupIdx = builtGroups.size
            builtGroups.add(SamplerGroup(index = groupIdx, name = instHdr.name.ifBlank { "Layer ${groupIdx + 1}" }))

            iGlobalHas.fill(false)
            var firstLocalIBag = iBagStart
            if (!bagHasOp(index.ibagGenIdx, index.igenOps, iBagStart, GEN_SAMPLE_ID)) {
                fillBagOps(index.ibagGenIdx, index.igenOps, index.igenAmts, iBagStart, iGlobalHas, iGlobalAmt)
                firstLocalIBag = iBagStart + 1
            }

            for (ib in firstLocalIBag until iBagEnd) {
                val sampleId = findLastBagOpRaw(index.ibagGenIdx, index.igenOps, index.igenAmts, ib, GEN_SAMPLE_ID)
                if (sampleId < 0 || sampleId >= index.samples.size - 1) continue
                val shdr = index.samples[sampleId]
                val shdrStart = shdr.start.toLong() and 0xFFFFFFFFL
                val shdrEnd = shdr.end.toLong() and 0xFFFFFFFFL
                if (shdrEnd <= shdrStart || shdr.sampleRate <= 0) continue

                System.arraycopy(iGlobalHas, 0, iHas, 0, 64)
                System.arraycopy(iGlobalAmt, 0, iAmt, 0, 64)
                fillBagOps(index.ibagGenIdx, index.igenOps, index.igenAmts, ib, iHas, iAmt)

                val loKey = maxOf(pLoKey, if (iHas[GEN_KEY_RANGE]) iAmt[GEN_KEY_RANGE] and 0xFF else 0)
                val hiKey = minOf(pHiKey, if (iHas[GEN_KEY_RANGE]) (iAmt[GEN_KEY_RANGE] shr 8) and 0xFF else 127)
                if (loKey > hiKey) continue

                val loVel = maxOf(pLoVel, if (iHas[GEN_VEL_RANGE]) iAmt[GEN_VEL_RANGE] and 0xFF else 0)
                val hiVel = minOf(pHiVel, if (iHas[GEN_VEL_RANGE]) (iAmt[GEN_VEL_RANGE] shr 8) and 0xFF else 127)
                if (loVel > hiVel) continue

                fun iSigned(op: Int, def: Int): Int = if (iHas[op]) iAmt[op].toShort().toInt() else def
                fun sumGen(op: Int, defaultInst: Int): Int {
                    val iVal = if (iHas[op]) iAmt[op].toShort().toInt() else defaultInst
                    val pVal = if (pHas[op]) pAmt[op].toShort().toInt() else 0
                    return iVal + pVal
                }

                val startAddrOff = iSigned(GEN_START_ADDRS_OFFSET, 0).toLong() +
                    iSigned(GEN_START_ADDRS_COARSE_OFFSET, 0).toLong() * 32768L
                val endAddrOff = iSigned(GEN_END_ADDRS_OFFSET, 0).toLong() +
                    iSigned(GEN_END_ADDRS_COARSE_OFFSET, 0).toLong() * 32768L
                val startLoopOff = iSigned(GEN_STARTLOOP_ADDRS_OFFSET, 0).toLong() +
                    iSigned(GEN_STARTLOOP_ADDRS_COARSE_OFFSET, 0).toLong() * 32768L
                val endLoopOff = iSigned(GEN_ENDLOOP_ADDRS_OFFSET, 0).toLong() +
                    iSigned(GEN_ENDLOOP_ADDRS_COARSE_OFFSET, 0).toLong() * 32768L

                val shdrLoopStart = shdr.startLoop.toLong() and 0xFFFFFFFFL
                val shdrLoopEnd = shdr.endLoop.toLong() and 0xFFFFFFFFL

                val isVorbis = shdr.isVorbis
                val sliceStart: Long
                val sliceEnd: Long
                val relLoopStart: Int
                val relLoopEnd: Int
                val vorbisStartTrim: Int
                val vorbisEndTrim: Int

                if (isVorbis) {
                    // SoundFont 3.0 spec:
                    // - dwStart / dwEnd are BYTE offsets inside `smpl` chunk delimiting the Ogg Vorbis stream.
                    // - dwStartloop / dwEndloop are 0-based decoded PCM frame offsets relative to THIS sample!
                    sliceStart = shdrStart.coerceIn(0L, index.smplDataBytes)
                    sliceEnd = shdrEnd.coerceIn(sliceStart, index.smplDataBytes)
                    if (sliceEnd - sliceStart <= 4L) continue
                    vorbisStartTrim = startAddrOff.coerceAtLeast(0L).toInt()
                    vorbisEndTrim = endAddrOff.toInt()
                    relLoopStart = (shdrLoopStart + startLoopOff).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    relLoopEnd = (shdrLoopEnd + endLoopOff).coerceAtLeast(relLoopStart.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                } else {
                    if (maxSmplSamples <= 1) continue
                    sliceStart = (shdrStart + startAddrOff).coerceIn(0L, maxSmplSamplesLong)
                    sliceEnd = (shdrEnd + endAddrOff).coerceIn(sliceStart, maxSmplSamplesLong)
                    val sliceLenLong = sliceEnd - sliceStart
                    if (sliceLenLong <= 1L) continue
                    vorbisStartTrim = 0
                    vorbisEndTrim = 0
                    relLoopStart = (shdrLoopStart + startLoopOff - sliceStart).coerceIn(0L, sliceLenLong - 1L).toInt()
                    relLoopEnd = (shdrLoopEnd + endLoopOff - sliceStart).coerceIn(relLoopStart.toLong(), sliceLenLong).toInt()
                }

                val sampleModesVal = if (iHas[GEN_SAMPLE_MODES]) iAmt[GEN_SAMPLE_MODES] else 0
                val loopMode = when (sampleModesVal and 0x3) {
                    1 -> SampleLoopMode.LOOP_CONTINUOUS
                    3 -> SampleLoopMode.LOOP_SUSTAIN
                    else -> SampleLoopMode.NO_LOOP
                }

                val overrideRoot = iSigned(GEN_OVERRIDING_ROOT_KEY, -1)
                val rootKey = if (overrideRoot in 0..127) {
                    overrideRoot
                } else {
                    shdr.originalPitch.takeIf { it in 0..127 } ?: 60
                }

                val coarseTune = sumGen(GEN_COARSE_TUNE, 0)
                val fineTuneCents = (sumGen(GEN_FINE_TUNE, 0) + shdr.pitchCorrection).toFloat()
                val scaleTuning = sumGen(GEN_SCALE_TUNING, 100).coerceIn(0, 1200).toFloat()

                // --- Full SF2 VolEnv DAHDSR ---
                val volDelaySec = timecentsToDelayOrHoldSec(sumGen(GEN_DELAY_VOL_ENV, -12000)).coerceIn(0f, 10f)
                val volAttackSec = timecentsToSeconds(sumGen(GEN_ATTACK_VOL_ENV, -12000)).coerceIn(0.001f, 15f)
                val volHoldSec = timecentsToDelayOrHoldSec(sumGen(GEN_HOLD_VOL_ENV, -12000)).coerceIn(0f, 15f)
                val volDecaySec = timecentsToSeconds(sumGen(GEN_DECAY_VOL_ENV, -12000)).coerceIn(0.004f, 30f)
                val volSustainCb = sumGen(GEN_SUSTAIN_VOL_ENV, 0).coerceIn(0, 1440)
                val volSustainLevel = 10.0.pow(-volSustainCb / 200.0).toFloat().coerceIn(0f, 1f)
                val volReleaseSec = timecentsToSeconds(sumGen(GEN_RELEASE_VOL_ENV, -12000)).coerceIn(0.004f, 20f)
                val keyToVolHold = -sumGen(GEN_KEYNUM_TO_VOL_ENV_HOLD, 0).toFloat()
                val keyToVolDecay = -sumGen(GEN_KEYNUM_TO_VOL_ENV_DECAY, 0).toFloat()

                val ampEnv = EnvelopeSpec(
                    delaySec = volDelaySec,
                    attackSec = volAttackSec,
                    holdSec = volHoldSec,
                    decaySec = volDecaySec,
                    sustainLevel = volSustainLevel,
                    releaseSec = volReleaseSec,
                    keyToHoldCents = keyToVolHold,
                    keyToDecayCents = keyToVolDecay
                )

                // --- Full SF2 ModEnv DAHDSR ---
                val modEnvToPitch = sumGen(GEN_MOD_ENV_TO_PITCH, 0).toFloat()
                val modEnvToFilter = sumGen(GEN_MOD_ENV_TO_FILTER_FC, 0).toFloat()
                val modEnv = if (modEnvToPitch != 0f || modEnvToFilter != 0f) {
                    val mSustainPermille = sumGen(GEN_SUSTAIN_MOD_ENV, 0).coerceIn(0, 1000)
                    EnvelopeSpec(
                        delaySec = timecentsToDelayOrHoldSec(sumGen(GEN_DELAY_MOD_ENV, -12000)).coerceIn(0f, 10f),
                        attackSec = timecentsToSeconds(sumGen(GEN_ATTACK_MOD_ENV, -12000)).coerceIn(0.001f, 15f),
                        holdSec = timecentsToDelayOrHoldSec(sumGen(GEN_HOLD_MOD_ENV, -12000)).coerceIn(0f, 15f),
                        decaySec = timecentsToSeconds(sumGen(GEN_DECAY_MOD_ENV, -12000)).coerceIn(0.004f, 30f),
                        sustainLevel = (1.0f - mSustainPermille / 1000f).coerceIn(0f, 1f),
                        releaseSec = timecentsToSeconds(sumGen(GEN_RELEASE_MOD_ENV, -12000)).coerceIn(0.004f, 20f),
                        keyToHoldCents = -sumGen(GEN_KEYNUM_TO_MOD_ENV_HOLD, 0).toFloat(),
                        keyToDecayCents = -sumGen(GEN_KEYNUM_TO_MOD_ENV_DECAY, 0).toFloat()
                    )
                } else {
                    EnvelopeSpec.DEFAULT_MOD
                }

                // --- SF2 ModLFO & VibLFO ---
                val modLfoFreq = (8.176 * 2.0.pow(sumGen(GEN_FREQ_MOD_LFO, 0) / 1200.0)).toFloat().coerceIn(0.05f, 30f)
                val modLfoDelay = timecentsToDelayOrHoldSec(sumGen(GEN_DELAY_MOD_LFO, -12000)).coerceIn(0f, 10f)
                val modLfoToPitch = sumGen(GEN_MOD_LFO_TO_PITCH, 0).toFloat()
                val modLfoToFilter = sumGen(GEN_MOD_LFO_TO_FILTER_FC, 0).toFloat()
                val modLfoToVolDb = (sumGen(GEN_MOD_LFO_TO_VOLUME, 0) / 10.0f).coerceIn(-24f, 24f)
                val modLfo = if (modLfoToPitch != 0f || modLfoToFilter != 0f || modLfoToVolDb != 0f) {
                    LfoSpec(
                        freqHz = modLfoFreq,
                        delaySec = modLfoDelay,
                        toPitchCents = modLfoToPitch,
                        toFilterCents = modLfoToFilter,
                        toVolumeDb = modLfoToVolDb
                    )
                } else {
                    LfoSpec.INACTIVE
                }

                val vibLfoFreq = (8.176 * 2.0.pow(sumGen(GEN_FREQ_VIB_LFO, 0) / 1200.0)).toFloat().coerceIn(0.05f, 30f)
                val vibLfoDelay = timecentsToDelayOrHoldSec(sumGen(GEN_DELAY_VIB_LFO, -12000)).coerceIn(0f, 10f)
                val vibLfoToPitch = sumGen(GEN_VIB_LFO_TO_PITCH, 0).toFloat()
                // SF2 default modulator: CC1 Mod Wheel -> VibLFO to Pitch (+50 cents max)
                val vibLfo = LfoSpec(
                    freqHz = vibLfoFreq,
                    delaySec = vibLfoDelay,
                    toPitchCents = vibLfoToPitch,
                    cc1ToPitchCents = 50f
                )

                val filterFcCents = sumGen(GEN_INITIAL_FILTER_FC, 13500).coerceIn(1500, 13500)
                val filterCutoffHz = (8.176 * 2.0.pow(filterFcCents / 1200.0)).toFloat().coerceIn(40f, 20000f)
                val filterQCb = sumGen(GEN_INITIAL_FILTER_Q, 0).coerceIn(0, 960)
                val filterQ = (0.707 * 10.0.pow(filterQCb / 200.0)).toFloat().coerceIn(0.707f, 12f)

                val attenCb = sumGen(GEN_INITIAL_ATTENUATION, 0).coerceIn(0, 1440)
                val attenLinear = 10.0.pow(-attenCb / 200.0).toFloat().coerceIn(0.001f, 1.5f)
                val pan = (sumGen(GEN_PAN, 0).coerceIn(-500, 500) / 500f)
                val exclusiveClass = if (iHas[GEN_EXCLUSIVE_CLASS]) iAmt[GEN_EXCLUSIVE_CLASS] else 0

                rawZones.add(
                    RawSf2Zone(
                        groupIndex = groupIdx,
                        sampleId = sampleId,
                        shdr = shdr,
                        isVorbis = isVorbis,
                        absStart = sliceStart,
                        absEnd = sliceEnd,
                        relLoopStart = relLoopStart,
                        relLoopEnd = relLoopEnd,
                        vorbisStartTrim = vorbisStartTrim,
                        vorbisEndTrim = vorbisEndTrim,
                        loKey = loKey,
                        hiKey = hiKey,
                        loVel = loVel,
                        hiVel = hiVel,
                        rootKey = rootKey,
                        coarseTune = coarseTune,
                        fineTuneCents = fineTuneCents,
                        scaleTuning = scaleTuning,
                        loopMode = loopMode,
                        attenuationLinear = attenLinear,
                        pan = pan,
                        ampEnv = ampEnv,
                        modEnv = modEnv,
                        modEnvToPitchCents = modEnvToPitch,
                        modEnvToFilterCents = modEnvToFilter,
                        modLfo = modLfo,
                        vibLfo = vibLfo,
                        filterCutoffHz = filterCutoffHz,
                        filterQ = filterQ,
                        exclusiveClass = exclusiveClass
                    )
                )
            }
        }

        if (rawZones.isEmpty()) return null

        // --- SF3 Lazy Parallel Ogg Vorbis Decoding (ONLY unique slices referenced by THIS preset!) ---
        val vorbisDecodedMap = ConcurrentHashMap<Int, SampleBuffer>()
        val uniqueVorbisJobs = LinkedHashMap<Int, RawSf2Zone>()
        for (z in rawZones) {
            if (z.isVorbis && !uniqueVorbisJobs.containsKey(z.sampleId)) {
                uniqueVorbisJobs[z.sampleId] = z
            }
        }

        if (uniqueVorbisJobs.isNotEmpty()) {
            val totalVorbis = uniqueVorbisJobs.size
            val doneVorbis = AtomicInteger(0)
            val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)
            onProgress?.invoke(0.12f, "Декодирование Ogg (0 / $totalVorbis)…")

            runBlocking {
                uniqueVorbisJobs.entries.map { (sampleId, z) ->
                    async(decodeDispatcher) {
                        val cacheKey = "${index.filePath}#sf3:${index.lastModified}:$sampleId"
                        val cached = SamplerSampleCache.get(cacheKey)
                        val buf = if (cached != null) {
                            cached
                        } else {
                            val byteOffset = index.smplDataOffset + z.absStart
                            val byteLength = (z.absEnd - z.absStart).coerceAtLeast(0L)
                            val decoded = AndroidAudioSampleDecoder.decodeOggVorbisSlice(
                                sf3File = file,
                                sliceOffsetBytes = byteOffset,
                                sliceLengthBytes = byteLength,
                                fallbackSampleRate = z.shdr.sampleRate.coerceAtLeast(8000),
                                maxFrames = MAX_SINGLE_SAMPLE_FRAMES
                            )
                            if (decoded != null && decoded.dataL.isNotEmpty()) {
                                SampleBuffer(decoded.dataL, decoded.dataR, decoded.sampleRate).also { sb ->
                                    SamplerSampleCache.put(cacheKey, sb)
                                }
                            } else {
                                null
                            }
                        }
                        if (buf != null) {
                            vorbisDecodedMap[sampleId] = buf
                        }
                        val done = doneVorbis.incrementAndGet()
                        val pct = 0.15f + 0.78f * (done.toFloat() / totalVorbis.coerceAtLeast(1).toFloat())
                        onProgress?.invoke(pct, "Декодирование Ogg: $done / $totalVorbis")
                    }
                }.awaitAll()
            }
        }

        // --- Live-Heap-Aware Stride Budgeting for PCM16 (.sf2) zones ---
        val hasPcmZones = rawZones.any { !it.isVorbis }
        val stride = if (hasPcmZones) {
            val uniqueSlices = HashMap<Long, Int>(rawZones.size)
            for (z in rawZones) {
                if (z.isVorbis) continue
                val s = z.absStart.toInt()
                val e = z.absEnd.toInt()
                val sliceKey = (s.toLong() shl 32) or (e.toLong() and 0xFFFFFFFFL)
                uniqueSlices[sliceKey] = (e - s).coerceAtMost(MAX_SINGLE_SAMPLE_FRAMES)
            }
            val estimatedBytes = uniqueSlices.values.sumOf { it.toLong() * 2L }

            val rt = Runtime.getRuntime()
            val usedHeap = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
            val availHeap = (rt.maxMemory() - usedHeap).coerceAtLeast(0L)
            val uiReserveBytes = 28L * 1024L * 1024L
            if (availHeap < uiReserveBytes + estimatedBytes) {
                SamplerSampleCache.clear()
            }
            val usedAfterClear = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
            val availAfterClear = (rt.maxMemory() - usedAfterClear).coerceAtLeast(0L)
            val safePresetBudgetBytes = minOf(
                (availAfterClear - uiReserveBytes).coerceAtLeast(4L * 1024L * 1024L),
                18L * 1024L * 1024L
            )
            when {
                estimatedBytes > safePresetBudgetBytes * 4L -> 8
                estimatedBytes > safePresetBudgetBytes * 2L -> 4
                estimatedBytes > safePresetBudgetBytes -> 2
                else -> 1
            }
        } else {
            1
        }

        val consumed = BooleanArray(rawZones.size)
        val builtRegions = ArrayList<SamplerRegion>(rawZones.size)
        val ioScratch = if (hasPcmZones) ByteArray(32768) else ByteArray(0)

        fun buildZonesWithRaf(raf: RandomAccessFile?, fileLen: Long) {
            for (i in rawZones.indices) {
                if (consumed[i]) continue
                val z = rawZones[i]
                val isLeft = (z.shdr.sampleType and SAMPLE_TYPE_LEFT) != 0
                val isRight = (z.shdr.sampleType and SAMPLE_TYPE_RIGHT) != 0

                var partnerIdx = -1
                if (isLeft || isRight) {
                    val expectedLink = z.shdr.sampleLink
                    for (j in i + 1 until rawZones.size) {
                        if (consumed[j]) continue
                        val cand = rawZones[j]
                        if (cand.sampleId == expectedLink &&
                            cand.loKey == z.loKey && cand.hiKey == z.hiKey &&
                            cand.loVel == z.loVel && cand.hiVel == z.hiVel
                        ) {
                            partnerIdx = j
                            break
                        }
                    }
                }

                if (partnerIdx >= 0) {
                    consumed[i] = true
                    consumed[partnerIdx] = true
                    val leftZ = if (isLeft) z else rawZones[partnerIdx]
                    val rightZ = if (isLeft) rawZones[partnerIdx] else z

                    val stereoBuf = if (leftZ.isVorbis || rightZ.isVorbis) {
                        val lBuf = if (leftZ.isVorbis) {
                            vorbisDecodedMap[leftZ.sampleId]
                        } else if (raf != null) {
                            readSampleSliceCached(raf, fileLen, index, leftZ.absStart.toInt(), leftZ.absEnd.toInt(), maxSmplSamples, stride, ioScratch)
                                ?.let { SampleBuffer(it, null, (leftZ.shdr.sampleRate / stride).coerceAtLeast(4000)) }
                        } else null
                        if (lBuf == null) continue

                        val rBuf = if (rightZ.isVorbis) {
                            vorbisDecodedMap[rightZ.sampleId]
                        } else if (raf != null) {
                            readSampleSliceCached(raf, fileLen, index, rightZ.absStart.toInt(), rightZ.absEnd.toInt(), maxSmplSamples, stride, ioScratch)
                                ?.let { SampleBuffer(it, null, (rightZ.shdr.sampleRate / stride).coerceAtLeast(4000)) }
                        } else null

                        if (rBuf != null) {
                            val lArr = lBuf.dataL
                            val rArr = rBuf.dataL
                            if (lArr.size == rArr.size) {
                                SampleBuffer(lArr, rArr, lBuf.sampleRate)
                            } else {
                                val commonLen = minOf(lArr.size, rArr.size)
                                SampleBuffer(lArr.copyOf(commonLen), rArr.copyOf(commonLen), lBuf.sampleRate)
                            }
                        } else {
                            lBuf
                        }
                    } else {
                        if (raf == null) continue
                        val leftPcm = readSampleSliceCached(raf, fileLen, index, leftZ.absStart.toInt(), leftZ.absEnd.toInt(), maxSmplSamples, stride, ioScratch) ?: continue
                        val rightPcm = readSampleSliceCached(raf, fileLen, index, rightZ.absStart.toInt(), rightZ.absEnd.toInt(), maxSmplSamples, stride, ioScratch)
                        val effSr = (leftZ.shdr.sampleRate / stride).coerceAtLeast(4000)
                        if (rightPcm != null && rightPcm.size == leftPcm.size) {
                            SampleBuffer(leftPcm, rightPcm, effSr)
                        } else if (rightPcm != null) {
                            val commonLen = minOf(leftPcm.size, rightPcm.size)
                            SampleBuffer(leftPcm.copyOf(commonLen), rightPcm.copyOf(commonLen), effSr)
                        } else {
                            SampleBuffer(leftPcm, null, effSr)
                        }
                    }
                    val avgPan = ((leftZ.pan + rightZ.pan) * 0.5f).coerceIn(-1f, 1f)
                    val effStride = if (leftZ.isVorbis) 1 else stride
                    builtRegions.add(buildRegion(leftZ, stereoBuf, avgPan, effStride))
                } else {
                    consumed[i] = true
                    if (z.isVorbis) {
                        val buf = vorbisDecodedMap[z.sampleId] ?: continue
                        builtRegions.add(buildRegion(z, buf, z.pan, stride = 1))
                    } else {
                        if (raf == null) continue
                        val pcm = readSampleSliceCached(raf, fileLen, index, z.absStart.toInt(), z.absEnd.toInt(), maxSmplSamples, stride, ioScratch) ?: continue
                        val effSr = (z.shdr.sampleRate / stride).coerceAtLeast(4000)
                        val buf = SampleBuffer(pcm, null, effSr)
                        builtRegions.add(buildRegion(z, buf, z.pan, stride))
                    }
                }

                if (!hasPcmZones || i % 8 == 0) {
                    val basePct = if (uniqueVorbisJobs.isNotEmpty()) 0.93f else 0.20f
                    val span = if (uniqueVorbisJobs.isNotEmpty()) 0.06f else 0.78f
                    onProgress?.invoke(basePct + span * ((i + 1).toFloat() / rawZones.size.coerceAtLeast(1)), "Сборка зон…")
                }
            }
        }

        if (hasPcmZones) {
            RandomAccessFile(file, "r").use { raf ->
                buildZonesWithRaf(raf, raf.length())
            }
        } else {
            buildZonesWithRaf(null, 0L)
        }

        if (builtRegions.isEmpty()) return null
        return SamplerInstrument.build(
            libraryPath = file.absolutePath,
            bank = phdr.bank,
            preset = phdr.preset,
            presetName = phdr.name.ifBlank { "Preset ${phdr.bank}:${phdr.preset}" },
            formatTag = if (index.isSf3) "SF3" else "SF2",
            groups = builtGroups.toTypedArray(),
            regions = builtRegions.toTypedArray()
        )
    }

    private fun buildRegion(z: RawSf2Zone, buf: SampleBuffer, pan: Float, stride: Int): SamplerRegion {
        val total = buf.frameCount.coerceAtLeast(1)
        val startOff = if (z.isVorbis) z.vorbisStartTrim.coerceIn(0, total - 1) else 0
        val endOff = if (z.isVorbis && z.vorbisEndTrim < 0) {
            (total + z.vorbisEndTrim).coerceIn(startOff + 1, total)
        } else {
            total
        }
        val lStart = (z.relLoopStart / stride).coerceIn(startOff, (endOff - 1).coerceAtLeast(startOff))
        val lEnd = (z.relLoopEnd / stride).coerceIn(lStart, endOff)
        return SamplerRegion(
            groupIndex = z.groupIndex,
            loKey = z.loKey,
            hiKey = z.hiKey,
            rootKey = z.rootKey,
            loVel = z.loVel,
            hiVel = z.hiVel,
            coarseTune = z.coarseTune,
            fineTuneCents = z.fineTuneCents,
            scaleTuning = z.scaleTuning,
            buffer = buf,
            startOffset = startOff,
            endOffset = endOff,
            loopStart = lStart,
            loopEnd = lEnd,
            loopMode = z.loopMode,
            attenuationLinear = z.attenuationLinear,
            pan = pan,
            ampEnv = z.ampEnv,
            modEnv = z.modEnv,
            modEnvToFilterCents = z.modEnvToFilterCents,
            modEnvToPitchCents = z.modEnvToPitchCents,
            filterType = SamplerFilterType.LP_2P,
            filterCutoffHz = z.filterCutoffHz,
            filterResonanceQ = z.filterQ,
            modLfo = z.modLfo,
            vibLfo = z.vibLfo,
            groupId = z.exclusiveClass,
            offByGroup = z.exclusiveClass,
            offMode = OffMode.FAST
        )
    }

    private const val MAX_SINGLE_SAMPLE_FRAMES = 768_000

    private fun readSampleSliceCached(
        raf: RandomAccessFile,
        fileLen: Long,
        index: Sf2FileIndex,
        absStart: Int,
        absEnd: Int,
        maxSmplSamples: Int,
        stride: Int,
        ioScratch: ByteArray
    ): ShortArray? {
        val clampedStart = absStart.coerceIn(0, maxSmplSamples)
        val rawEnd = absEnd.coerceIn(clampedStart, maxSmplSamples)
        val clampedEnd = (clampedStart + (rawEnd - clampedStart).coerceAtMost(MAX_SINGLE_SAMPLE_FRAMES * stride))
            .coerceAtMost(maxSmplSamples)
        val srcCount = clampedEnd - clampedStart
        if (srcCount <= 1) return null

        val cacheKey = "${index.filePath}#smpl:$clampedStart:$clampedEnd:s$stride"
        SamplerSampleCache.get(cacheKey)?.let { return it.dataL }

        val byteOffset = index.smplDataOffset + clampedStart.toLong() * 2L
        if (byteOffset < 0L || byteOffset >= fileLen) return null
        val maxReadableSamples = ((fileLen - byteOffset) / 2L).toInt().coerceAtLeast(0)
        val safeSrcCount = srcCount.coerceAtMost(maxReadableSamples)
        if (safeSrcCount <= 1) return null

        val outCount = ((safeSrcCount + stride - 1) / stride).coerceAtLeast(1)
        val shorts = ShortArray(outCount)

        raf.seek(byteOffset)
        var srcIdx = 0
        var outIdx = 0
        val maxBytesPerRead = (ioScratch.size / 2) * 2
        while (srcIdx < safeSrcCount && outIdx < outCount) {
            val remainingBytes = (safeSrcCount - srcIdx) * 2
            val toRead = remainingBytes.coerceAtMost(maxBytesPerRead)
            var gotTotal = 0
            while (gotTotal < toRead) {
                val n = raf.read(ioScratch, gotTotal, toRead - gotTotal)
                if (n <= 0) break
                gotTotal += n
            }
            if (gotTotal <= 1) break
            val samplesInChunk = gotTotal / 2
            var c = 0
            while (c < samplesInChunk && outIdx < outCount) {
                if ((srcIdx + c) % stride == 0) {
                    val bOff = c * 2
                    val lo = ioScratch[bOff].toInt() and 0xFF
                    val hi = ioScratch[bOff + 1].toInt()
                    shorts[outIdx++] = ((hi shl 8) or lo).toShort()
                }
                c++
            }
            srcIdx += samplesInChunk
        }

        if (outIdx <= 1) return null
        val finalShorts = if (outIdx == shorts.size) shorts else shorts.copyOf(outIdx)
        SamplerSampleCache.put(cacheKey, SampleBuffer(finalShorts, null, 44100 / stride))
        return finalShorts
    }

    private fun bagHasOp(bagGenIdx: IntArray, genOps: ShortArray, bagIndex: Int, targetOp: Int): Boolean {
        if (bagIndex < 0 || bagIndex >= bagGenIdx.size - 1) return false
        val start = bagGenIdx[bagIndex].coerceIn(0, genOps.size)
        val end = bagGenIdx[bagIndex + 1].coerceIn(start, genOps.size)
        for (i in start until end) {
            if ((genOps[i].toInt() and 0xFFFF) == targetOp) return true
        }
        return false
    }

    private fun findLastBagOpRaw(
        bagGenIdx: IntArray,
        genOps: ShortArray,
        genAmts: ShortArray,
        bagIndex: Int,
        targetOp: Int
    ): Int {
        if (bagIndex < 0 || bagIndex >= bagGenIdx.size - 1) return -1
        val start = bagGenIdx[bagIndex].coerceIn(0, genOps.size)
        val end = bagGenIdx[bagIndex + 1].coerceIn(start, genOps.size)
        var found = -1
        for (i in start until end) {
            if ((genOps[i].toInt() and 0xFFFF) == targetOp) {
                found = genAmts[i].toInt() and 0xFFFF
            }
        }
        return found
    }

    private fun fillBagOps(
        bagGenIdx: IntArray,
        genOps: ShortArray,
        genAmts: ShortArray,
        bagIndex: Int,
        hasArr: BooleanArray,
        amtArr: IntArray
    ) {
        if (bagIndex < 0 || bagIndex >= bagGenIdx.size - 1) return
        val start = bagGenIdx[bagIndex].coerceIn(0, genOps.size)
        val end = bagGenIdx[bagIndex + 1].coerceIn(start, genOps.size)
        for (i in start until end) {
            val op = genOps[i].toInt() and 0xFFFF
            if (op in 0..63) {
                hasArr[op] = true
                amtArr[op] = genAmts[i].toInt() and 0xFFFF
            }
        }
    }

    private fun timecentsToSeconds(tc: Int): Float {
        if (tc <= -11999) return 0.001f
        return 2.0.pow(tc / 1200.0).toFloat()
    }

    private fun timecentsToDelayOrHoldSec(tc: Int): Float {
        if (tc <= -11999) return 0f
        return 2.0.pow(tc / 1200.0).toFloat()
    }

    private fun parsePhdrs(bytes: ByteArray): List<Sf2PresetHeader> {
        val count = bytes.size / 38
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { i ->
            val off = i * 38
            Sf2PresetHeader(
                name = readCString(bytes, off, 20),
                preset = bb.getShort(off + 20).toInt() and 0xFFFF,
                bank = bb.getShort(off + 22).toInt() and 0xFFFF,
                bagIndex = bb.getShort(off + 24).toInt() and 0xFFFF
            )
        }
    }

    private fun parseBagGenIndices(bytes: ByteArray): IntArray {
        val count = bytes.size / 4
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(count) { i -> bb.getShort(i * 4).toInt() and 0xFFFF }
    }

    private fun parseGenArrays(bytes: ByteArray): Pair<ShortArray, ShortArray> {
        val count = bytes.size / 4
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val ops = ShortArray(count)
        val amts = ShortArray(count)
        for (i in 0 until count) {
            val off = i * 4
            ops[i] = bb.getShort(off)
            amts[i] = bb.getShort(off + 2)
        }
        return ops to amts
    }

    private fun parseInsts(bytes: ByteArray): List<Sf2InstHeader> {
        val count = bytes.size / 22
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { i ->
            val off = i * 22
            Sf2InstHeader(
                name = readCString(bytes, off, 20),
                bagIndex = bb.getShort(off + 20).toInt() and 0xFFFF
            )
        }
    }

    private fun parseShdrs(bytes: ByteArray): List<Sf2SampleHeader> {
        val count = bytes.size / 46
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(count) { i ->
            val off = i * 46
            Sf2SampleHeader(
                name = readCString(bytes, off, 20),
                start = bb.getInt(off + 20),
                end = bb.getInt(off + 24),
                startLoop = bb.getInt(off + 28),
                endLoop = bb.getInt(off + 32),
                sampleRate = bb.getInt(off + 36),
                originalPitch = bytes[off + 40].toInt() and 0xFF,
                pitchCorrection = bytes[off + 41].toInt(),
                sampleLink = bb.getShort(off + 42).toInt() and 0xFFFF,
                sampleType = bb.getShort(off + 44).toInt() and 0xFFFF
            )
        }
    }

    private fun readCString(bytes: ByteArray, offset: Int, maxLen: Int): String {
        var len = 0
        while (len < maxLen && offset + len < bytes.size && bytes[offset + len].toInt() != 0) {
            len++
        }
        return String(bytes, offset, len, Charsets.UTF_8).trim()
    }

    private fun readUInt32LE(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFFL)) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private class RawSf2Zone(
        val groupIndex: Int,
        val sampleId: Int,
        val shdr: Sf2SampleHeader,
        val isVorbis: Boolean,
        val absStart: Long,
        val absEnd: Long,
        val relLoopStart: Int,
        val relLoopEnd: Int,
        val vorbisStartTrim: Int,
        val vorbisEndTrim: Int,
        val loKey: Int,
        val hiKey: Int,
        val loVel: Int,
        val hiVel: Int,
        val rootKey: Int,
        val coarseTune: Int,
        val fineTuneCents: Float,
        val scaleTuning: Float,
        val loopMode: SampleLoopMode,
        val attenuationLinear: Float,
        val pan: Float,
        val ampEnv: EnvelopeSpec,
        val modEnv: EnvelopeSpec,
        val modEnvToPitchCents: Float,
        val modEnvToFilterCents: Float,
        val modLfo: LfoSpec,
        val vibLfo: LfoSpec,
        val filterCutoffHz: Float,
        val filterQ: Float,
        val exclusiveClass: Int
    )
}
