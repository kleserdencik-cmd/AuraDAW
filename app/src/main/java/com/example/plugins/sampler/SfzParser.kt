package com.example.plugins.sampler

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.pow

/**
 * Pure-Kotlin SFZ v1 + SFZ v2 (.sfz) parser mapping directly into the unified
 * [SamplerInstrument] model (compatible with VSCO 2, Salamander Grand Piano,
 * Piano in 162, SM Drums, MuldjordKit, Pianobook, and ConvertWithMoss exports).
 *
 * Capabilities:
 * - Full 5-level cascade: `<control>` -> `<global>` -> `<master>` -> `<group>` -> `<region>`
 * - Preprocessor: `//` and `/*...*/` comments, `#define $VAR value` (length-sorted),
 *   `#include "path"` with cycle protection & case-insensitive path resolution
 * - `<control>`: `default_path`, `set_ccN`, `label_ccN`, `octave_offset`, `note_offset`
 * - Space-safe parsing of `sample=`, `default_path=`, `sw_label=`, `group_label=`, `label_ccN=`
 * - Audio formats: `.wav` (8/16/24/32-bit int PCM & 32-bit float -> RAM or DFD streaming),
 *   `.flac` & `.ogg` (Android `MediaExtractor`+`MediaCodec` -> RAM or disk-cached DFD streaming)
 * - Automatic [SamplerGroupRole] inference (`SUSTAIN`, `RELEASE`, `LEGATO_INTERVAL`, `KEYSWITCH_ARTICULATION`)
 */
object SfzParser {

    data class ParsedSfzGroup(
        val index: Int,
        val name: String,
        val role: SamplerGroupRole = SamplerGroupRole.SUSTAIN,
        val groupId: Int = 0,
        val offByGroup: Int = 0,
        val offMode: OffMode = OffMode.FAST,
        val offTimeSec: Float = 0.004f,
        val polyphonyLimit: Int = 0,
        val notePolyphonyLimit: Int = 0,
        val keyswitchLo: Int = -1,
        val keyswitchHi: Int = -1,
        val keyswitchKey: Int = -1,
        val roundRobinLength: Int = 0,
        val ccCrossfade: CrossfadeRange = CrossfadeRange.NONE
    )

    data class ParsedSfzRegion(
        val groupIndex: Int = 0,
        val sampleRelPath: String,
        val loKey: Int = 0,
        val hiKey: Int = 127,
        val pitchKeycenter: Int = 60,
        val pitchKeytrack: Float = 100f,
        val loVel: Int = 0,
        val hiVel: Int = 127,
        val tuneCents: Float = 0f,
        val transpose: Int = 0,
        val pitchRandomCents: Float = 0f,
        val volumeDb: Float = 0f,
        val pan: Float = 0f,
        val ampVelTrack: Float = 1.0f,
        val ampKeyTrackDb: Float = 0f,
        val ampRandomDb: Float = 0f,
        val loopMode: SampleLoopMode? = null,
        val loopStart: Int = -1,
        val loopEnd: Int = -1,
        val loopCrossfadeSec: Float = 0f,
        val direction: SampleDirection = SampleDirection.FORWARD,
        val offset: Int = 0,
        val offsetRandom: Int = 0,
        val end: Int = -1,
        val delaySec: Float = 0f,
        val attackSec: Float = 0.002f,
        val holdSec: Float = 0f,
        val decaySec: Float = 0.25f,
        val sustainLevel: Float = 1.0f,
        val releaseSec: Float = 0.35f,
        val velToAttackSec: Float = 0f,
        val velToDecaySec: Float = 0f,
        val modEnv: EnvelopeSpec = EnvelopeSpec.DEFAULT_MOD,
        val modEnvToFilterCents: Float = 0f,
        val modEnvToPitchCents: Float = 0f,
        val filterType: SamplerFilterType = SamplerFilterType.LP_2P,
        val cutoffHz: Float = 20000f,
        val resonanceDb: Float = 0f,
        val filterKeyTrackCents: Float = 0f,
        val filterVelTrackCents: Float = 0f,
        val modLfo: LfoSpec = LfoSpec.INACTIVE,
        val vibLfo: LfoSpec = LfoSpec.INACTIVE,
        val groupId: Int = 0,
        val offByGroup: Int = 0,
        val offMode: OffMode = OffMode.FAST,
        val offTimeSec: Float = 0.004f,
        val polyphonyLimit: Int = 0,
        val notePolyphonyLimit: Int = 0,
        val triggerMode: TriggerMode = TriggerMode.ATTACK,
        val rtDecayDbPerSec: Float = 0f,
        val seqLength: Int = 0,
        val seqPosition: Int = 0,
        val loRand: Float = 0f,
        val hiRand: Float = 1f,
        val swLoKey: Int = -1,
        val swHiKey: Int = -1,
        val swLast: Int = -1,
        val swPrevious: Int = -1,
        val swLabel: String? = null,
        val groupLabel: String? = null,
        val loccNumber: Int = -1,
        val loccLo: Int = 0,
        val loccHi: Int = 127,
        val velCrossfade: CrossfadeRange = CrossfadeRange.NONE,
        val keyCrossfade: CrossfadeRange = CrossfadeRange.NONE,
        val ccCrossfade: CrossfadeRange = CrossfadeRange.NONE,
        val modRoutes: List<ModRoute> = emptyList()
    )

    data class ParsedSfzDocument(
        val defaultPath: String,
        val regions: List<ParsedSfzRegion>,
        val defaultKeyswitch: Int = -1,
        val keyswitchLabels: Map<Int, String> = emptyMap(),
        val groupCount: Int = 1,
        val groups: List<ParsedSfzGroup> = emptyList(),
        val initialCcValues: Map<Int, Float> = emptyMap(),
        val ccLabels: Map<Int, String> = emptyMap()
    )

    private enum class SfzSection { NONE, CONTROL, GLOBAL, MASTER, GROUP, REGION }

    private const val MAX_INCLUDE_DEPTH = 8

    private val HEADER_REGEX = Regex("<(control|global|master|group|region|curve|effect|midi)>", RegexOption.IGNORE_CASE)
    private val OPCODE_CANDIDATE_REGEX = Regex("(?<=^|\\s)([a-zA-Z][a-zA-Z0-9_]*)=")

    private val SET_CC_REGEX = Regex("^set_cc(\\d+)$")
    private val LABEL_CC_REGEX = Regex("^label_cc(\\d+)$")
    private val LOCC_REGEX = Regex("^locc(\\d+)$")
    private val HICC_REGEX = Regex("^hicc(\\d+)$")
    private val XFIN_LOCC_REGEX = Regex("^xfin_locc(\\d+)$")
    private val XFIN_HICC_REGEX = Regex("^xfin_hicc(\\d+)$")
    private val XFOUT_LOCC_REGEX = Regex("^xfout_locc(\\d+)$")
    private val XFOUT_HICC_REGEX = Regex("^xfout_hicc(\\d+)$")
    private val CUTOFF_CC_REGEX = Regex("^cutoff_(?:on)?cc(\\d+)$")
    private val GAIN_DB_CC_REGEX = Regex("^(?:gain|volume)_(?:on)?cc(\\d+)$")
    private val AMP_LINEAR_CC_REGEX = Regex("^amplitude_(?:on)?cc(\\d+)$")
    private val PITCH_CC_REGEX = Regex("^pitch_(?:on)?cc(\\d+)$")
    private val PAN_CC_REGEX = Regex("^pan_(?:on)?cc(\\d+)$")
    private val PITCHLFO_DEPTHCC_REGEX = Regex("^(?:pitchlfo_depth_?(?:on)?cc|lfo01_pitch_(?:on)?cc)(\\d+)$")
    private val DYNAMIC_OPCODE_REGEX = Regex(
        "^(?:(?:lfo|eg|eq|var)\\d+_[a-z0-9_]+|" +
            "(?:set_cc|label_cc|locc|hicc|start_locc|start_hicc|stop_locc|stop_hicc|" +
            "xfin_locc|xfin_hicc|xfout_locc|xfout_hicc|on_locc|on_hicc|" +
            "[a-z0-9_]+_?(?:on)?cc|[a-z0-9_]+_velcc|[a-z0-9_]+_smoothcc|[a-z0-9_]+_stepcc|[a-z0-9_]+_curvecc)\\d+)$"
    )

    /**
     * Exact set of standard SFZ v1/v2 opcodes used as token boundaries when parsing
     * space-containing values (`sample=`, `default_path=`, `sw_label=`, `group_label=`, `label_ccN=`).
     */
    private val KNOWN_OPCODES = hashSetOf(
        "sample", "default_path", "octave_offset", "note_offset", "hint_ram_based", "hint_stealing",
        "key", "lokey", "hikey", "pitch_keycenter", "pitch_keytrack", "pitch_veltrack", "pitch_random",
        "lovel", "hivel", "tune", "transpose", "volume", "amplitude", "pan", "width", "position",
        "amp_veltrack", "amp_keytrack", "amp_keycenter", "amp_random", "amp_velcurve_1", "amp_velcurve_127",
        "group_volume", "master_volume", "global_volume", "group_label", "master_label", "global_label", "region_label",
        "loop_mode", "loop_start", "loop_end", "loop_crossfade", "loop_type", "loop_count",
        "offset", "offset_random", "end", "count", "delay", "delay_random", "direction", "phase",
        "trigger", "rt_decay", "rt_dead", "seq_length", "seq_position", "lorand", "hirand",
        "sw_lokey", "sw_hikey", "sw_last", "sw_down", "sw_up", "sw_previous", "sw_default", "sw_label", "sw_vel",
        "group", "off_by", "off_mode", "off_time", "off_shape", "polyphony", "note_polyphony", "note_selfmask",
        "xfin_lovel", "xfin_hivel", "xfout_lovel", "xfout_hivel", "xf_velcurve",
        "xfin_lokey", "xfin_hikey", "xfout_lokey", "xfout_hikey", "xf_keycurve", "xf_cccurve",
        "ampeg_delay", "ampeg_start", "ampeg_attack", "ampeg_hold", "ampeg_decay", "ampeg_sustain", "ampeg_release",
        "ampeg_vel2delay", "ampeg_vel2attack", "ampeg_vel2hold", "ampeg_vel2decay", "ampeg_vel2sustain", "ampeg_vel2release",
        "ampeg_dynamic", "ampeg_attack_shape", "ampeg_decay_shape", "ampeg_release_shape",
        "fileg_delay", "fileg_start", "fileg_attack", "fileg_hold", "fileg_decay", "fileg_sustain", "fileg_release", "fileg_depth",
        "fileg_vel2delay", "fileg_vel2attack", "fileg_vel2hold", "fileg_vel2decay", "fileg_vel2sustain", "fileg_vel2release", "fileg_vel2depth",
        "pitcheg_delay", "pitcheg_start", "pitcheg_attack", "pitcheg_hold", "pitcheg_decay", "pitcheg_sustain", "pitcheg_release", "pitcheg_depth",
        "pitcheg_vel2delay", "pitcheg_vel2attack", "pitcheg_vel2hold", "pitcheg_vel2decay", "pitcheg_vel2sustain", "pitcheg_vel2release", "pitcheg_vel2depth",
        "cutoff", "cutoff2", "resonance", "resonance2", "fil_type", "fil2_type", "fil_keytrack", "fil_keycenter", "fil_veltrack", "fil_random",
        "pitchlfo_freq", "pitchlfo_depth", "pitchlfo_delay", "pitchlfo_fade", "pitchlfo_depthchanaft",
        "fillfo_freq", "fillfo_depth", "fillfo_delay", "fillfo_fade", "fillfo_depthchanaft",
        "amplfo_freq", "amplfo_depth", "amplfo_delay", "amplfo_fade", "amplfo_depthchanaft",
        "bend_up", "bend_down", "bend_step", "bend_smooth",
        "lobend", "hibend", "lochanaft", "hichanaft", "lopolyaft", "hipolyaft", "lobpm", "hibpm",
        "lochan", "hichan", "loprog", "hiprog", "sustain_sw", "sostenuto_sw", "sustain_lo", "sustain_cc",
        "output", "bus", "effect1", "effect2", "effect3", "effect4", "sync_beats", "sync_offset",
        "sw_lolast", "sw_hilast", "locc1", "hicc1"
    )

    private fun isKnownSfzOpcode(name: String): Boolean {
        if (name in KNOWN_OPCODES) return true
        return DYNAMIC_OPCODE_REGEX.matches(name)
    }

    /**
     * Parses raw SFZ v1/v2 text into structured groups & regions without touching audio decoders (pure & unit-testable).
     */
    fun parseText(
        rawText: String,
        baseDir: File? = null,
        includeDepth: Int = 0,
        sourceFile: File? = null
    ): ParsedSfzDocument {
        val defines = LinkedHashMap<String, String>()
        val visited = HashSet<String>()
        sourceFile?.let { f ->
            runCatching { f.canonicalPath }.getOrNull()?.let { visited.add(it) }
        }
        val fileIndex = baseDir?.let { buildCaseInsensitiveFileIndex(it) } ?: emptyMap()
        val expanded = preprocessText(rawText, baseDir, defines, includeDepth, visited, fileIndex)

        var defaultPath = ""
        var octaveOffset = 0
        var noteOffset = 0
        var defaultKeyswitch = -1
        val ksLabels = LinkedHashMap<Int, String>()
        val initialCcValues = LinkedHashMap<Int, Float>()
        val ccLabels = LinkedHashMap<Int, String>()

        val globalOps = LinkedHashMap<String, String>()
        val masterOps = LinkedHashMap<String, String>()
        val groupOps = LinkedHashMap<String, String>()
        val regionOps = LinkedHashMap<String, String>()
        val regions = ArrayList<ParsedSfzRegion>()
        val groupMergedSnapshots = ArrayList<Map<String, String>>()

        var currentSection = SfzSection.NONE
        var currentGroupIdx = 0
        var hasExplicitGroup = false

        fun ensureGroupSlot(): Int {
            if (!hasExplicitGroup && groupMergedSnapshots.isEmpty()) {
                val snap = LinkedHashMap<String, String>(globalOps.size + masterOps.size)
                snap.putAll(globalOps)
                snap.putAll(masterOps)
                groupMergedSnapshots.add(snap)
                currentGroupIdx = 0
            }
            return currentGroupIdx
        }

        fun flushRegion() {
            if (currentSection != SfzSection.REGION || regionOps.isEmpty()) return
            val grpIdx = ensureGroupSlot()
            val merged = LinkedHashMap<String, String>(globalOps.size + masterOps.size + groupOps.size + regionOps.size)
            merged.putAll(globalOps)
            merged.putAll(masterOps)
            merged.putAll(groupOps)
            merged.putAll(regionOps)
            val sampleRaw = merged["sample"]?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val totalNoteShift = octaveOffset * 12 + noteOffset
            val parsed = buildRegion(defaultPath, sampleRaw, merged, grpIdx, totalNoteShift)
            if (parsed.swLast in 0..127 && !parsed.swLabel.isNullOrBlank()) {
                ksLabels[parsed.swLast] = parsed.swLabel
            }
            if (defaultKeyswitch < 0) {
                parseMidiNote(merged["sw_default"])?.let { defaultKeyswitch = it }
            }
            regions.add(parsed)
        }

        val matches = HEADER_REGEX.findAll(expanded).toList()
        for (i in matches.indices) {
            val match = matches[i]
            val tag = match.groupValues[1].lowercase()
            val bodyStart = match.range.last + 1
            val bodyEnd = if (i + 1 < matches.size) matches[i + 1].range.first else expanded.length
            val body = expanded.substring(bodyStart, bodyEnd)

            flushRegion()
            when (tag) {
                "control" -> {
                    currentSection = SfzSection.CONTROL
                    val ops = parseOpcodes(body)
                    ops["default_path"]?.let { defaultPath = normalizePath(it) }
                    ops["octave_offset"]?.toIntOrNull()?.let { octaveOffset = it.coerceIn(-4, 4) }
                    ops["note_offset"]?.toIntOrNull()?.let { noteOffset = it.coerceIn(-48, 48) }
                    for ((k, v) in ops) {
                        SET_CC_REGEX.matchEntire(k)?.let { m ->
                            val cc = m.groupValues[1].toIntOrNull()
                            val rawVal = v.toFloatOrNull()
                            if (cc != null && cc in 0..127 && rawVal != null) {
                                initialCcValues[cc] = (rawVal / 127f).coerceIn(0f, 1f)
                            }
                        }
                        LABEL_CC_REGEX.matchEntire(k)?.let { m ->
                            val cc = m.groupValues[1].toIntOrNull()
                            val lbl = v.trim()
                            if (cc != null && cc in 0..127 && lbl.isNotEmpty()) {
                                ccLabels[cc] = lbl
                            }
                        }
                    }
                }

                "global" -> {
                    currentSection = SfzSection.GLOBAL
                    masterOps.clear()
                    groupOps.clear()
                    regionOps.clear()
                    globalOps.putAll(parseOpcodes(body))
                    parseMidiNote(globalOps["sw_default"])?.let { defaultKeyswitch = it }
                }

                "master" -> {
                    currentSection = SfzSection.MASTER
                    masterOps.clear()
                    groupOps.clear()
                    regionOps.clear()
                    masterOps.putAll(parseOpcodes(body))
                    parseMidiNote(masterOps["sw_default"])?.let { defaultKeyswitch = it }
                }

                "group" -> {
                    currentSection = SfzSection.GROUP
                    hasExplicitGroup = true
                    groupOps.clear()
                    regionOps.clear()
                    groupOps.putAll(parseOpcodes(body))
                    currentGroupIdx = groupMergedSnapshots.size
                    val snap = LinkedHashMap<String, String>(globalOps.size + masterOps.size + groupOps.size)
                    snap.putAll(globalOps)
                    snap.putAll(masterOps)
                    snap.putAll(groupOps)
                    groupMergedSnapshots.add(snap)
                    parseMidiNote(snap["sw_default"])?.let { if (defaultKeyswitch < 0) defaultKeyswitch = it }
                    val gSwLast = parseMidiNote(snap["sw_last"])
                    val gSwLabel = snap["sw_label"]?.trim()?.takeIf { it.isNotEmpty() }
                    if (gSwLast != null && gSwLast in 0..127 && gSwLabel != null) {
                        ksLabels[gSwLast] = gSwLabel
                    }
                }

                "region" -> {
                    currentSection = SfzSection.REGION
                    regionOps.clear()
                    regionOps.putAll(parseOpcodes(body))
                }

                else -> {
                    currentSection = SfzSection.NONE
                    regionOps.clear()
                }
            }
        }
        flushRegion()

        val parsedGroups = buildParsedGroups(groupMergedSnapshots, regions)
        return ParsedSfzDocument(
            defaultPath = defaultPath,
            regions = regions,
            defaultKeyswitch = defaultKeyswitch,
            keyswitchLabels = ksLabels,
            groupCount = parsedGroups.size.coerceAtLeast(1),
            groups = parsedGroups,
            initialCcValues = initialCcValues,
            ccLabels = ccLabels
        )
    }

    /**
     * Parses an `.sfz` file on disk and maps directly into a unified [SamplerInstrument],
     * decoding `.wav` (RAM + DFD streaming) and `.flac`/`.ogg` (MediaCodec + DFD disk cache)
     * in parallel with progress updates.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun loadInstrument(
        sfzFile: File,
        bank: Int = 0,
        preset: Int = 0,
        libraryPathOverride: String? = null,
        onProgress: ((Float, String) -> Unit)? = null
    ): SamplerInstrument? {
        if (!sfzFile.exists() || !sfzFile.isFile) return null
        onProgress?.invoke(0.05f, "Чтение SFZ…")
        val text = try {
            sfzFile.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        val baseDir = sfzFile.parentFile ?: return null
        val doc = parseText(text, baseDir, sourceFile = sfzFile)
        if (doc.regions.isEmpty()) return null

        onProgress?.invoke(0.12f, "Индексация сэмплов…")
        val fileIndex = buildCaseInsensitiveFileIndex(baseDir)

        // Resolve unique sample files up front so we decode each file once (and in parallel!)
        val regionToFile = arrayOfNulls<File>(doc.regions.size)
        val uniqueFiles = LinkedHashMap<String, File>()
        for (i in doc.regions.indices) {
            val f = resolveSampleFile(baseDir, doc.regions[i].sampleRelPath, fileIndex) ?: continue
            regionToFile[i] = f
            uniqueFiles[f.absolutePath] = f
        }
        if (uniqueFiles.isEmpty()) return null

        val decodedMap = ConcurrentHashMap<String, SampleBuffer>(uniqueFiles.size)
        val totalUnique = uniqueFiles.size
        val doneCounter = AtomicInteger(0)
        val decodeDispatcher = Dispatchers.Default.limitedParallelism(3)

        runBlocking {
            uniqueFiles.values.map { sampleFile ->
                async(decodeDispatcher) {
                    val buf = loadSampleFileCached(sampleFile)
                    if (buf != null) {
                        decodedMap[sampleFile.absolutePath] = buf
                    }
                    val done = doneCounter.incrementAndGet()
                    val pct = 0.15f + 0.80f * (done.toFloat() / totalUnique.coerceAtLeast(1).toFloat())
                    onProgress?.invoke(pct, "Сэмплы: $done / $totalUnique")
                }
            }.awaitAll()
        }

        onProgress?.invoke(0.96f, "Сборка инструмента…")
        val builtRegions = ArrayList<SamplerRegion>(doc.regions.size)
        for (i in doc.regions.indices) {
            val reg = doc.regions[i]
            val sampleFile = regionToFile[i] ?: continue
            val buffer = decodedMap[sampleFile.absolutePath] ?: continue
            if (buffer.frameCount <= 0) continue

            val startOff = reg.offset.coerceIn(0, buffer.frameCount - 1)
            val endOff = if (reg.end > startOff) reg.end.coerceAtMost(buffer.frameCount) else buffer.frameCount

            val effLoopStart = when {
                reg.loopStart >= 0 -> reg.loopStart.coerceIn(startOff, endOff - 1)
                buffer.embeddedLoopStart >= 0 -> buffer.embeddedLoopStart.coerceIn(startOff, endOff - 1)
                else -> startOff
            }
            val effLoopEnd = when {
                reg.loopEnd > effLoopStart -> reg.loopEnd.coerceAtMost(endOff)
                buffer.embeddedLoopEnd > effLoopStart -> buffer.embeddedLoopEnd.coerceAtMost(endOff)
                else -> endOff
            }

            val effLoopMode = reg.loopMode ?: if (buffer.embeddedLoopStart >= 0 && buffer.embeddedLoopEnd > buffer.embeddedLoopStart) {
                SampleLoopMode.LOOP_CONTINUOUS
            } else {
                SampleLoopMode.NO_LOOP
            }

            val loopXfadeSamples = if (reg.loopCrossfadeSec > 0f) {
                (reg.loopCrossfadeSec * buffer.sampleRate).toInt().coerceAtLeast(0)
            } else {
                0
            }

            val linearGain = 10.0.pow(reg.volumeDb / 20.0).toFloat().coerceIn(0.001f, 4f)
            val filterQ = (0.707 * 10.0.pow(reg.resonanceDb / 20.0)).toFloat().coerceIn(0.707f, 12f)

            builtRegions.add(
                SamplerRegion(
                    groupIndex = reg.groupIndex.coerceIn(0, (doc.groupCount - 1).coerceAtLeast(0)),
                    loKey = reg.loKey.coerceIn(0, 127),
                    hiKey = reg.hiKey.coerceIn(0, 127),
                    rootKey = reg.pitchKeycenter.coerceIn(0, 127),
                    loVel = reg.loVel.coerceIn(0, 127),
                    hiVel = reg.hiVel.coerceIn(0, 127),
                    triggerMode = reg.triggerMode,
                    rtDecayDbPerSec = reg.rtDecayDbPerSec,
                    seqLength = reg.seqLength,
                    seqPosition = reg.seqPosition,
                    loRand = reg.loRand,
                    hiRand = reg.hiRand,
                    swLoKey = reg.swLoKey,
                    swHiKey = reg.swHiKey,
                    swLast = reg.swLast,
                    swPrevious = reg.swPrevious,
                    loccNumber = reg.loccNumber,
                    loccLo = reg.loccLo,
                    loccHi = reg.loccHi,
                    velCrossfade = reg.velCrossfade,
                    keyCrossfade = reg.keyCrossfade,
                    ccCrossfade = reg.ccCrossfade,
                    coarseTune = reg.transpose,
                    fineTuneCents = reg.tuneCents,
                    scaleTuning = reg.pitchKeytrack,
                    pitchRandomCents = reg.pitchRandomCents,
                    buffer = buffer,
                    startOffset = startOff,
                    endOffset = endOff,
                    offsetRandom = reg.offsetRandom,
                    loopStart = effLoopStart,
                    loopEnd = effLoopEnd,
                    loopMode = effLoopMode,
                    loopCrossfadeSamples = loopXfadeSamples,
                    direction = reg.direction,
                    attenuationLinear = linearGain,
                    pan = (reg.pan / 100f).coerceIn(-1f, 1f),
                    ampVelTrack = reg.ampVelTrack,
                    ampKeyTrackDb = reg.ampKeyTrackDb,
                    ampRandomDb = reg.ampRandomDb,
                    ampEnv = EnvelopeSpec(
                        delaySec = reg.delaySec.coerceIn(0f, 10f),
                        attackSec = reg.attackSec.coerceIn(0.001f, 15f),
                        holdSec = reg.holdSec.coerceIn(0f, 15f),
                        decaySec = reg.decaySec.coerceIn(0.004f, 30f),
                        sustainLevel = reg.sustainLevel.coerceIn(0f, 1f),
                        releaseSec = reg.releaseSec.coerceIn(0.004f, 20f),
                        velToAttackSec = reg.velToAttackSec,
                        velToDecaySec = reg.velToDecaySec
                    ),
                    modEnv = reg.modEnv,
                    modEnvToFilterCents = reg.modEnvToFilterCents,
                    modEnvToPitchCents = reg.modEnvToPitchCents,
                    filterType = reg.filterType,
                    filterCutoffHz = reg.cutoffHz.coerceIn(40f, 20000f),
                    filterResonanceQ = filterQ,
                    filterKeyTrackCents = reg.filterKeyTrackCents,
                    filterVelTrackCents = reg.filterVelTrackCents,
                    modLfo = reg.modLfo,
                    vibLfo = reg.vibLfo,
                    groupId = reg.groupId,
                    offByGroup = reg.offByGroup,
                    offMode = reg.offMode,
                    offTimeSec = reg.offTimeSec,
                    polyphonyLimit = reg.polyphonyLimit,
                    notePolyphonyLimit = reg.notePolyphonyLimit,
                    modRoutes = if (reg.modRoutes.isEmpty()) SamplerRegion.EMPTY_MOD_ROUTES else reg.modRoutes.toTypedArray()
                )
            )
        }

        if (builtRegions.isEmpty()) return null

        val groups = if (doc.groups.isNotEmpty()) {
            Array(doc.groups.size) { idx ->
                val g = doc.groups[idx]
                SamplerGroup(
                    index = g.index,
                    name = g.name,
                    role = g.role,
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
                    ccCrossfade = g.ccCrossfade
                )
            }
        } else {
            Array(doc.groupCount) { idx -> SamplerGroup(index = idx, name = "Group ${idx + 1}") }
        }

        return SamplerInstrument.build(
            libraryPath = libraryPathOverride ?: sfzFile.absolutePath,
            bank = bank,
            preset = preset,
            presetName = sfzFile.nameWithoutExtension,
            formatTag = "SFZ",
            groups = groups,
            regions = builtRegions.toTypedArray(),
            keyswitchLabels = doc.keyswitchLabels,
            defaultKeyswitchKey = doc.defaultKeyswitch,
            initialCcValues = doc.initialCcValues,
            ccLabels = doc.ccLabels
        )
    }

    /**
     * Backward-compatible SFZ file loader returning [LoadedSamplerPreset].
     */
    fun loadSfzFile(sfzFile: File, bank: Int = 0, preset: Int = 0): LoadedSamplerPreset? =
        loadInstrument(sfzFile, bank, preset)?.let { LoadedSamplerPreset.fromInstrument(it) }

    /**
     * Parses a MIDI note specification: either integer (`60`) or note name (`c4`, `F#3`, `Bb2`, `c-1`).
     */
    fun parseMidiNote(value: String?): Int? {
        if (value.isNullOrBlank()) return null
        val t = value.trim()
        t.toIntOrNull()?.let { return it.coerceIn(0, 127) }
        val lower = t.lowercase()
        val base = when (lower[0]) {
            'c' -> 0
            'd' -> 2
            'e' -> 4
            'f' -> 5
            'g' -> 7
            'a' -> 9
            'b' -> 11
            else -> return null
        }
        var idx = 1
        var accidental = 0
        if (idx < lower.length) {
            when (lower[idx]) {
                '#' -> { accidental = 1; idx++ }
                'b' -> { accidental = -1; idx++ }
            }
        }
        val octave = lower.substring(idx).toIntOrNull() ?: return null
        return ((octave + 1) * 12 + base + accidental).coerceIn(0, 127)
    }

    private fun loadSampleFileCached(sampleFile: File): SampleBuffer? {
        val ext = sampleFile.extension.lowercase()
        val cacheKey = "${sampleFile.absolutePath}#$ext:${sampleFile.lastModified()}"
        return SamplerSampleCache.getOrLoad(cacheKey) {
            when (ext) {
                "wav", "wave" -> WavSampleDecoder.decodeForSampler(sampleFile)
                "flac", "ogg", "oga" -> AndroidAudioSampleDecoder.decodeCompressedFileForSampler(sampleFile)
                else -> WavSampleDecoder.decodeForSampler(sampleFile)
                    ?: AndroidAudioSampleDecoder.decodeCompressedFileForSampler(sampleFile)
            }
        }
    }

    private fun buildParsedGroups(
        snapshots: List<Map<String, String>>,
        regions: List<ParsedSfzRegion>
    ): List<ParsedSfzGroup> {
        val count = snapshots.size.coerceAtLeast(1)
        val out = ArrayList<ParsedSfzGroup>(count)
        for (idx in 0 until count) {
            val snap = snapshots.getOrNull(idx) ?: emptyMap()
            val groupRegions = regions.filter { it.groupIndex == idx }
            val firstReg = groupRegions.firstOrNull()

            val triggerMode = firstReg?.triggerMode ?: parseTriggerMode(snap["trigger"])
            val hasSwPrevious = groupRegions.any { it.swPrevious in 0..127 } || (parseMidiNote(snap["sw_previous"]) != null)
            val swLast = firstReg?.swLast?.takeIf { it in 0..127 } ?: parseMidiNote(snap["sw_last"]) ?: -1
            val swLo = firstReg?.swLoKey?.takeIf { it in 0..127 } ?: parseMidiNote(snap["sw_lokey"]) ?: -1
            val swHi = firstReg?.swHiKey?.takeIf { it in 0..127 } ?: parseMidiNote(snap["sw_hikey"]) ?: -1

            val role = when {
                triggerMode == TriggerMode.RELEASE || triggerMode == TriggerMode.RELEASE_KEY ->
                    SamplerGroupRole.RELEASE
                triggerMode == TriggerMode.LEGATO || hasSwPrevious ->
                    SamplerGroupRole.LEGATO_INTERVAL
                swLast in 0..127 ->
                    SamplerGroupRole.KEYSWITCH_ARTICULATION
                else ->
                    SamplerGroupRole.SUSTAIN
            }

            val name = snap["group_label"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: snap["sw_label"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: firstReg?.swLabel?.takeIf { it.isNotEmpty() }
                ?: "Group ${idx + 1}"

            val offMode = if (snap["off_mode"]?.trim()?.equals("normal", ignoreCase = true) == true) {
                OffMode.NORMAL
            } else {
                OffMode.FAST
            }

            out.add(
                ParsedSfzGroup(
                    index = idx,
                    name = name,
                    role = role,
                    groupId = snap["group"]?.toIntOrNull() ?: firstReg?.groupId ?: 0,
                    offByGroup = snap["off_by"]?.toIntOrNull() ?: firstReg?.offByGroup ?: 0,
                    offMode = offMode,
                    offTimeSec = snap["off_time"]?.toFloatOrNull()?.coerceIn(0.002f, 5f) ?: 0.004f,
                    polyphonyLimit = snap["polyphony"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    notePolyphonyLimit = snap["note_polyphony"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    keyswitchLo = swLo,
                    keyswitchHi = swHi,
                    keyswitchKey = swLast,
                    roundRobinLength = snap["seq_length"]?.toIntOrNull()?.coerceAtLeast(0)
                        ?: groupRegions.maxOfOrNull { it.seqLength } ?: 0,
                    ccCrossfade = firstReg?.ccCrossfade ?: CrossfadeRange.NONE
                )
            )
        }
        return out
    }

    private fun parseTriggerMode(raw: String?): TriggerMode = when (raw?.trim()?.lowercase()) {
        "release" -> TriggerMode.RELEASE
        "release_key" -> TriggerMode.RELEASE_KEY
        "first" -> TriggerMode.FIRST
        "legato" -> TriggerMode.LEGATO
        else -> TriggerMode.ATTACK
    }

    private fun buildRegion(
        defaultPath: String,
        sampleRaw: String,
        ops: Map<String, String>,
        groupIndex: Int,
        controlNoteShift: Int = 0
    ): ParsedSfzRegion {
        val normSample = normalizePath(sampleRaw)
        val combinedPath = if (defaultPath.isNotEmpty() && !normSample.startsWith("/")) {
            val prefix = if (defaultPath.endsWith("/")) defaultPath else "$defaultPath/"
            prefix + normSample
        } else {
            normSample
        }

        fun shiftKey(note: Int?): Int? = note?.let { (it + controlNoteShift).coerceIn(0, 127) }

        val keyVal = shiftKey(parseMidiNote(ops["key"]))
        val loKey = shiftKey(parseMidiNote(ops["lokey"])) ?: keyVal ?: 0
        val hiKey = shiftKey(parseMidiNote(ops["hikey"])) ?: keyVal ?: 127
        val rootKey = shiftKey(parseMidiNote(ops["pitch_keycenter"])) ?: keyVal ?: 60
        val pitchKeytrack = ops["pitch_keytrack"]?.toFloatOrNull()?.coerceIn(0f, 1200f) ?: 100f

        val loVel = ops["lovel"]?.toIntOrNull()?.coerceIn(0, 127) ?: 0
        val hiVel = ops["hivel"]?.toIntOrNull()?.coerceIn(0, 127) ?: 127
        val tune = ops["tune"]?.toFloatOrNull() ?: 0f
        val transpose = ops["transpose"]?.toIntOrNull() ?: 0
        val pitchRand = ops["pitch_random"]?.toFloatOrNull()?.coerceIn(0f, 1200f) ?: 0f

        val volumeDb = (ops["volume"]?.toFloatOrNull() ?: 0f) +
            (ops["group_volume"]?.toFloatOrNull() ?: 0f) +
            (ops["master_volume"]?.toFloatOrNull() ?: 0f) +
            (ops["global_volume"]?.toFloatOrNull() ?: 0f)
        val pan = ops["pan"]?.toFloatOrNull() ?: 0f
        val ampVelTrack = ((ops["amp_veltrack"]?.toFloatOrNull() ?: 100f) / 100f).coerceIn(0f, 1f)
        val ampKeyTrack = ops["amp_keytrack"]?.toFloatOrNull() ?: 0f
        val ampRand = ops["amp_random"]?.toFloatOrNull()?.coerceIn(0f, 24f) ?: 0f

        val loopMode = when (ops["loop_mode"]?.trim()?.lowercase()) {
            "no_loop" -> SampleLoopMode.NO_LOOP
            "one_shot" -> SampleLoopMode.ONE_SHOT
            "loop_continuous" -> SampleLoopMode.LOOP_CONTINUOUS
            "loop_sustain" -> SampleLoopMode.LOOP_SUSTAIN
            else -> null
        }
        val loopStart = ops["loop_start"]?.toIntOrNull() ?: -1
        val loopEnd = ops["loop_end"]?.toIntOrNull() ?: -1
        val loopXfadeSec = ops["loop_crossfade"]?.toFloatOrNull()?.coerceIn(0f, 5f) ?: 0f
        val direction = if (ops["direction"]?.trim()?.equals("reverse", ignoreCase = true) == true) {
            SampleDirection.REVERSE
        } else {
            SampleDirection.FORWARD
        }
        val offset = ops["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val offsetRand = ops["offset_random"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val end = ops["end"]?.toIntOrNull() ?: -1

        // Amp DAHDSR
        val delay = ops["ampeg_delay"]?.toFloatOrNull() ?: 0f
        val attack = ops["ampeg_attack"]?.toFloatOrNull() ?: 0.002f
        val hold = ops["ampeg_hold"]?.toFloatOrNull() ?: 0f
        val decay = ops["ampeg_decay"]?.toFloatOrNull() ?: 0.25f
        val sustainPct = ops["ampeg_sustain"]?.toFloatOrNull() ?: 100f
        val release = ops["ampeg_release"]?.toFloatOrNull() ?: 0.35f
        val vel2Atk = ops["ampeg_vel2attack"]?.toFloatOrNull() ?: 0f
        val vel2Dec = ops["ampeg_vel2decay"]?.toFloatOrNull() ?: 0f

        // Mod / Filter / Pitch Envelope
        val filEgDepth = ops["fileg_depth"]?.toFloatOrNull() ?: 0f
        val pitchEgDepth = ops["pitcheg_depth"]?.toFloatOrNull() ?: 0f
        val modEnv = if (filEgDepth != 0f || pitchEgDepth != 0f) {
            val usePitch = filEgDepth == 0f && pitchEgDepth != 0f
            val pfx = if (usePitch) "pitcheg_" else "fileg_"
            EnvelopeSpec(
                delaySec = ops["${pfx}delay"]?.toFloatOrNull() ?: 0f,
                attackSec = ops["${pfx}attack"]?.toFloatOrNull() ?: 0.002f,
                holdSec = ops["${pfx}hold"]?.toFloatOrNull() ?: 0f,
                decaySec = ops["${pfx}decay"]?.toFloatOrNull() ?: 0.35f,
                sustainLevel = ((ops["${pfx}sustain"]?.toFloatOrNull() ?: 0f) / 100f).coerceIn(0f, 1f),
                releaseSec = ops["${pfx}release"]?.toFloatOrNull() ?: 0.25f
            )
        } else {
            EnvelopeSpec.DEFAULT_MOD
        }

        // Filter (SFZ v1 & v2 filter types + common synonyms)
        val filterType = when (ops["fil_type"]?.trim()?.lowercase()) {
            "lpf_4p", "lpf_6p", "lpf_2p_sv" -> SamplerFilterType.LP_4P
            "lpf_1p", "lpf_2p" -> SamplerFilterType.LP_2P
            "hpf_1p", "hpf_2p", "hpf_4p", "hpf_6p" -> SamplerFilterType.HP_2P
            "bpf_1p", "bpf_2p", "bpf_4p", "pkf_2p" -> SamplerFilterType.BP_2P
            "brf_1p", "brf_2p" -> SamplerFilterType.NOTCH
            else -> SamplerFilterType.LP_2P
        }
        val cutoff = ops["cutoff"]?.toFloatOrNull() ?: 20000f
        val resonance = ops["resonance"]?.toFloatOrNull() ?: 0f
        val filKeyTrack = ops["fil_keytrack"]?.toFloatOrNull() ?: 0f
        val filVelTrack = ops["fil_veltrack"]?.toFloatOrNull() ?: 0f

        // LFOs (SFZ v1 pitchlfo/fillfo/amplfo + SFZ v2 pitchlfo_depthccN / pitchlfo_fade / lfo01_*)
        val pLfoFreq = ops["pitchlfo_freq"]?.toFloatOrNull() ?: ops["lfo01_freq"]?.toFloatOrNull() ?: 0f
        val pLfoDelay = ops["pitchlfo_delay"]?.toFloatOrNull() ?: ops["lfo01_delay"]?.toFloatOrNull() ?: 0f
        val pLfoFade = ops["pitchlfo_fade"]?.toFloatOrNull() ?: ops["lfo01_fade"]?.toFloatOrNull() ?: 0f
        val pLfoDepth = ops["pitchlfo_depth"]?.toFloatOrNull() ?: ops["lfo01_pitch"]?.toFloatOrNull() ?: 0f
        var pLfoDepthCcNum = 1
        var pLfoDepthCcAmt = 0f
        for ((k, v) in ops) {
            PITCHLFO_DEPTHCC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    pLfoDepthCcNum = cc
                    pLfoDepthCcAmt = amt
                }
            }
        }
        val vibLfo = if (pLfoFreq > 0f && (pLfoDepth != 0f || pLfoDepthCcAmt != 0f)) {
            LfoSpec(
                freqHz = pLfoFreq,
                delaySec = pLfoDelay.coerceAtLeast(0f),
                fadeSec = pLfoFade.coerceAtLeast(0f),
                toPitchCents = pLfoDepth,
                cc1ToPitchCents = pLfoDepthCcAmt,
                depthCcNumber = pLfoDepthCcNum
            )
        } else {
            LfoSpec.INACTIVE
        }

        val fLfoFreq = ops["fillfo_freq"]?.toFloatOrNull() ?: ops["amplfo_freq"]?.toFloatOrNull() ?: ops["lfo01_freq"]?.toFloatOrNull() ?: 0f
        val fLfoDelay = ops["fillfo_delay"]?.toFloatOrNull() ?: ops["amplfo_delay"]?.toFloatOrNull() ?: ops["lfo01_delay"]?.toFloatOrNull() ?: 0f
        val fLfoFade = ops["fillfo_fade"]?.toFloatOrNull() ?: ops["amplfo_fade"]?.toFloatOrNull() ?: ops["lfo01_fade"]?.toFloatOrNull() ?: 0f
        val fLfoDepth = ops["fillfo_depth"]?.toFloatOrNull() ?: ops["lfo01_cutoff"]?.toFloatOrNull() ?: 0f
        val aLfoDepth = ops["amplfo_depth"]?.toFloatOrNull() ?: ops["lfo01_volume"]?.toFloatOrNull() ?: 0f
        val modLfo = if (fLfoFreq > 0f && (fLfoDepth != 0f || aLfoDepth != 0f)) {
            LfoSpec(
                freqHz = fLfoFreq,
                delaySec = fLfoDelay.coerceAtLeast(0f),
                fadeSec = fLfoFade.coerceAtLeast(0f),
                toFilterCents = fLfoDepth,
                toVolumeDb = aLfoDepth
            )
        } else {
            LfoSpec.INACTIVE
        }

        // Choke & Polyphony
        val group = ops["group"]?.toIntOrNull() ?: 0
        val offBy = ops["off_by"]?.toIntOrNull() ?: 0
        val offMode = if (ops["off_mode"]?.trim()?.equals("normal", ignoreCase = true) == true) OffMode.NORMAL else OffMode.FAST
        val offTimeSec = ops["off_time"]?.toFloatOrNull()?.coerceIn(0.002f, 5f) ?: 0.004f
        val polyLimit = ops["polyphony"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val notePolyLimit = ops["note_polyphony"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

        // Trigger Mode, Round-Robin, Random, Keyswitches & Legato
        val triggerMode = parseTriggerMode(ops["trigger"])
        val rtDecay = ops["rt_decay"]?.toFloatOrNull()?.coerceIn(0f, 96f) ?: 0f
        val seqLen = ops["seq_length"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val seqPos = ops["seq_position"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val loRand = ops["lorand"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
        val hiRand = ops["hirand"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f

        val swLoKey = parseMidiNote(ops["sw_lokey"]) ?: -1
        val swHiKey = parseMidiNote(ops["sw_hikey"]) ?: -1
        val swLast = parseMidiNote(ops["sw_last"]) ?: -1
        val swPrevious = parseMidiNote(ops["sw_previous"]) ?: -1
        val swLabel = ops["sw_label"]?.trim()?.takeIf { it.isNotEmpty() }
        val groupLabel = ops["group_label"]?.trim()?.takeIf { it.isNotEmpty() }

        // Velocity & Key Crossfades
        val velCurve = if (ops["xf_velcurve"]?.trim()?.equals("gain", ignoreCase = true) == true) XfadeCurve.LINEAR else XfadeCurve.EQUAL_POWER
        val keyCurve = if (ops["xf_keycurve"]?.trim()?.equals("gain", ignoreCase = true) == true) XfadeCurve.LINEAR else XfadeCurve.EQUAL_POWER
        val ccCurve = if (ops["xf_cccurve"]?.trim()?.equals("gain", ignoreCase = true) == true) XfadeCurve.LINEAR else XfadeCurve.EQUAL_POWER

        val velCrossfade = buildCrossfade(
            ops["xfin_lovel"]?.toIntOrNull() ?: -1,
            ops["xfin_hivel"]?.toIntOrNull() ?: -1,
            ops["xfout_lovel"]?.toIntOrNull() ?: -1,
            ops["xfout_hivel"]?.toIntOrNull() ?: -1,
            velCurve
        )
        val keyCrossfade = buildCrossfade(
            shiftKey(parseMidiNote(ops["xfin_lokey"])) ?: -1,
            shiftKey(parseMidiNote(ops["xfin_hikey"])) ?: -1,
            shiftKey(parseMidiNote(ops["xfout_lokey"])) ?: -1,
            shiftKey(parseMidiNote(ops["xfout_hikey"])) ?: -1,
            keyCurve
        )

        // Dynamic CC Gating (loccN / hiccN), CC Crossfades, and CC Mod Matrix (*_onccN / *_ccN)
        var loccNum = -1
        var loccLo = 0
        var loccHi = 127
        var xfCcNum = -1
        var xfCcInLo = -1
        var xfCcInHi = -1
        var xfCcOutLo = -1
        var xfCcOutHi = -1
        val modRoutes = ArrayList<ModRoute>()

        for ((k, v) in ops) {
            LOCC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) {
                    loccNum = cc
                    loccLo = v.toIntOrNull()?.coerceIn(0, 127) ?: 0
                }
            }
            HICC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) {
                    if (loccNum < 0 || loccNum == cc) {
                        loccNum = cc
                        loccHi = v.toIntOrNull()?.coerceIn(0, 127) ?: 127
                    }
                }
            }
            XFIN_LOCC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) { xfCcNum = cc; xfCcInLo = v.toIntOrNull()?.coerceIn(0, 127) ?: -1 }
            }
            XFIN_HICC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) { xfCcNum = cc; xfCcInHi = v.toIntOrNull()?.coerceIn(0, 127) ?: -1 }
            }
            XFOUT_LOCC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) { xfCcNum = cc; xfCcOutLo = v.toIntOrNull()?.coerceIn(0, 127) ?: -1 }
            }
            XFOUT_HICC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                if (cc != null && cc in 0..127) { xfCcNum = cc; xfCcOutHi = v.toIntOrNull()?.coerceIn(0, 127) ?: -1 }
            }
            CUTOFF_CC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    modRoutes.add(ModRoute(ccToModSource(cc), ModDestination.FILTER_CUTOFF_CENTS, amt, ccNumber = cc))
                }
            }
            GAIN_DB_CC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    modRoutes.add(ModRoute(ccToModSource(cc), ModDestination.AMP_GAIN_DB, amt, ccNumber = cc))
                }
            }
            AMP_LINEAR_CC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    modRoutes.add(ModRoute(ccToModSource(cc), ModDestination.AMP_LINEAR_SCALE, amt / 100f, ccNumber = cc))
                }
            }
            PITCH_CC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    modRoutes.add(ModRoute(ccToModSource(cc), ModDestination.PITCH_CENTS, amt, ccNumber = cc))
                }
            }
            PAN_CC_REGEX.matchEntire(k)?.let { m ->
                val cc = m.groupValues[1].toIntOrNull()
                val amt = v.toFloatOrNull()
                if (cc != null && cc in 0..127 && amt != null && amt != 0f) {
                    modRoutes.add(ModRoute(ccToModSource(cc), ModDestination.PAN, (amt / 100f).coerceIn(-1f, 1f), ccNumber = cc))
                }
            }
        }

        val ccCrossfade = if (xfCcNum in 0..127) {
            buildCrossfade(xfCcInLo, xfCcInHi, xfCcOutLo, xfCcOutHi, ccCurve, xfCcNum)
        } else {
            CrossfadeRange.NONE
        }

        return ParsedSfzRegion(
            groupIndex = groupIndex,
            sampleRelPath = combinedPath,
            loKey = minOf(loKey, hiKey),
            hiKey = maxOf(loKey, hiKey),
            pitchKeycenter = rootKey,
            pitchKeytrack = pitchKeytrack,
            loVel = minOf(loVel, hiVel),
            hiVel = maxOf(loVel, hiVel),
            tuneCents = tune,
            transpose = transpose,
            pitchRandomCents = pitchRand,
            volumeDb = volumeDb,
            pan = pan,
            ampVelTrack = ampVelTrack,
            ampKeyTrackDb = ampKeyTrack,
            ampRandomDb = ampRand,
            loopMode = loopMode,
            loopStart = loopStart,
            loopEnd = loopEnd,
            loopCrossfadeSec = loopXfadeSec,
            direction = direction,
            offset = offset,
            offsetRandom = offsetRand,
            end = end,
            delaySec = delay,
            attackSec = attack,
            holdSec = hold,
            decaySec = decay,
            sustainLevel = (sustainPct / 100f).coerceIn(0f, 1f),
            releaseSec = release,
            velToAttackSec = vel2Atk,
            velToDecaySec = vel2Dec,
            modEnv = modEnv,
            modEnvToFilterCents = filEgDepth,
            modEnvToPitchCents = pitchEgDepth,
            filterType = filterType,
            cutoffHz = cutoff,
            resonanceDb = resonance,
            filterKeyTrackCents = filKeyTrack,
            filterVelTrackCents = filVelTrack,
            modLfo = modLfo,
            vibLfo = vibLfo,
            groupId = group,
            offByGroup = offBy,
            offMode = offMode,
            offTimeSec = offTimeSec,
            polyphonyLimit = polyLimit,
            notePolyphonyLimit = notePolyLimit,
            triggerMode = triggerMode,
            rtDecayDbPerSec = rtDecay,
            seqLength = seqLen,
            seqPosition = seqPos,
            loRand = loRand,
            hiRand = hiRand,
            swLoKey = swLoKey,
            swHiKey = swHiKey,
            swLast = swLast,
            swPrevious = swPrevious,
            swLabel = swLabel,
            groupLabel = groupLabel,
            loccNumber = loccNum,
            loccLo = minOf(loccLo, loccHi),
            loccHi = maxOf(loccLo, loccHi),
            velCrossfade = velCrossfade,
            keyCrossfade = keyCrossfade,
            ccCrossfade = ccCrossfade,
            modRoutes = modRoutes
        )
    }

    private fun buildCrossfade(
        inLo: Int,
        inHi: Int,
        outLo: Int,
        outHi: Int,
        curve: XfadeCurve,
        ccNum: Int = -1
    ): CrossfadeRange {
        val hasIn = inLo >= 0 && inHi > inLo
        val hasOut = outLo >= 0 && outHi > outLo
        if (!hasIn && !hasOut) return CrossfadeRange.NONE
        return CrossfadeRange(
            inLo = if (hasIn) inLo else -1,
            inHi = if (hasIn) inHi else -1,
            outLo = if (hasOut) outLo else -1,
            outHi = if (hasOut) outHi else -1,
            curve = curve,
            ccNumber = ccNum
        )
    }

    private fun ccToModSource(cc: Int): ModSource = when (cc) {
        1 -> ModSource.CC1_MOD_WHEEL
        7 -> ModSource.CC7_VOLUME
        11 -> ModSource.CC11_EXPRESSION
        74 -> ModSource.CC74_BRIGHTNESS
        else -> ModSource.CUSTOM_CC
    }

    /**
     * Space-safe SFZ opcode parser:
     * Reads each opcode value up to the next **known SFZ opcode**, `<header>` tag, or end-of-line,
     * preserving spaces inside `sample=Grand Piano/C4 Soft (Close).wav`, `default_path=`,
     * `sw_label=`, `group_label=`, and `label_ccN=`.
     */
    private fun parseOpcodes(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val lines = body.split('\n')
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val allMatches = OPCODE_CANDIDATE_REGEX.findAll(line).toList()
            if (allMatches.isEmpty()) continue

            // Filter candidate `name=` tokens so spurious `=` inside file paths/labels don't split values
            val validMatches = ArrayList<MatchResult>(allMatches.size)
            for (m in allMatches) {
                val key = m.groupValues[1].lowercase()
                if (isKnownSfzOpcode(key)) {
                    validMatches.add(m)
                }
            }
            if (validMatches.isEmpty()) continue

            for (i in validMatches.indices) {
                val key = validMatches[i].groupValues[1].lowercase()
                val valStart = validMatches[i].range.last + 1
                val valEnd = if (i + 1 < validMatches.size) validMatches[i + 1].range.first else line.length
                val value = line.substring(valStart, valEnd).trim()
                if (value.isNotEmpty()) {
                    result[key] = value
                }
            }
        }
        return result
    }

    /**
     * Preprocesses SFZ v2 text:
     * - Strips `/* ... */` block comments and `//` line comments
     * - Evaluates `#define $VAR value` with descending-key-length substitution
     * - Resolves `#include "path"` with case-insensitive lookup and cycle protection
     */
    private fun preprocessText(
        raw: String,
        baseDir: File?,
        defines: MutableMap<String, String>,
        depth: Int,
        visited: MutableSet<String>,
        fileIndex: Map<String, File>
    ): String {
        val noBlockComments = raw.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        val sb = StringBuilder(noBlockComments.length)
        var sortedDefineKeys: List<String> = emptyList()
        var definesDirty = true

        for (line in noBlockComments.lines()) {
            val commentIdx = line.indexOf("//")
            var clean = if (commentIdx >= 0) line.substring(0, commentIdx) else line
            val trimmed = clean.trim()

            if (trimmed.startsWith("#define", ignoreCase = true) &&
                trimmed.length > 7 && trimmed[7].isWhitespace()
            ) {
                val rest = trimmed.substring(7).trim()
                val sp = rest.indexOfFirst { it.isWhitespace() }
                if (sp > 0) {
                    val varName = rest.substring(0, sp).trim()
                    val varVal = rest.substring(sp + 1).trim()
                    if (varName.isNotEmpty()) {
                        defines[varName] = varVal
                        definesDirty = true
                    }
                }
                continue
            }

            if (trimmed.startsWith("#include", ignoreCase = true) && baseDir != null && depth < MAX_INCLUDE_DEPTH) {
                val qStart = trimmed.indexOf('"')
                val qEnd = trimmed.lastIndexOf('"')
                val rawIncPath = if (qStart >= 0 && qEnd > qStart) {
                    trimmed.substring(qStart + 1, qEnd)
                } else {
                    trimmed.substring(8).trim().removeSurrounding("'", "'")
                }
                if (rawIncPath.isNotBlank()) {
                    var incPath = normalizePath(rawIncPath)
                    if (defines.isNotEmpty() && incPath.contains('$')) {
                        if (definesDirty) {
                            sortedDefineKeys = defines.keys.sortedByDescending { it.length }
                            definesDirty = false
                        }
                        for (k in sortedDefineKeys) {
                            defines[k]?.let { v -> incPath = incPath.replace(k, v) }
                        }
                    }
                    val incFile = resolveSampleFile(baseDir, incPath, fileIndex)
                    if (incFile != null && incFile.exists() && incFile.isFile) {
                        val canon = runCatching { incFile.canonicalPath }.getOrDefault(incFile.absolutePath)
                        if (canon !in visited) {
                            visited.add(canon)
                            try {
                                val incText = incFile.readText(Charsets.UTF_8)
                                val incDir = incFile.parentFile ?: baseDir
                                val subIndex = if (incDir.absolutePath == baseDir.absolutePath) {
                                    fileIndex
                                } else {
                                    buildCaseInsensitiveFileIndex(incDir)
                                }
                                sb.append(preprocessText(incText, incDir, defines, depth + 1, visited, subIndex))
                                sb.append('\n')
                            } catch (_: Exception) {
                            } finally {
                                // Remove after unwinding so diamond includes succeed while direct/indirect cycles are blocked
                                visited.remove(canon)
                            }
                        }
                    }
                }
                continue
            }

            if (defines.isNotEmpty() && clean.contains('$')) {
                if (definesDirty) {
                    sortedDefineKeys = defines.keys.sortedByDescending { it.length }
                    definesDirty = false
                }
                for (k in sortedDefineKeys) {
                    defines[k]?.let { v -> clean = clean.replace(k, v) }
                }
            }
            sb.append(clean).append('\n')
        }
        return sb.toString()
    }

    private fun normalizePath(raw: String): String =
        raw.trim().removeSurrounding("\"").replace('\\', '/')

    private fun buildCaseInsensitiveFileIndex(baseDir: File): Map<String, File> {
        val out = HashMap<String, File>()
        val basePathLen = baseDir.absolutePath.length + 1
        baseDir.walkTopDown().maxDepth(6).forEach { f ->
            if (f.isFile) {
                val abs = f.absolutePath
                if (abs.length > basePathLen) {
                    val rel = abs.substring(basePathLen).replace('\\', '/').lowercase()
                    out[rel] = f
                }
            }
        }
        return out
    }

    private fun resolveSampleFile(baseDir: File, relPath: String, index: Map<String, File>): File? {
        val clean = relPath.trimStart('/')
        val direct = File(baseDir, clean)
        if (direct.exists() && direct.isFile) return direct
        val lowerClean = clean.lowercase()
        index[lowerClean]?.let { return it }
        // Handle "../" relative parent traversal (common in VSCO 2 & Salamander includes)
        val canonicalCandidate = runCatching { File(baseDir, clean).canonicalFile }.getOrNull()
        if (canonicalCandidate != null && canonicalCandidate.exists() && canonicalCandidate.isFile) {
            return canonicalCandidate
        }
        val baseName = lowerClean.substringAfterLast('/')
        return index.entries.firstOrNull { it.key.endsWith("/$baseName") || it.key == baseName }?.value
    }
}
