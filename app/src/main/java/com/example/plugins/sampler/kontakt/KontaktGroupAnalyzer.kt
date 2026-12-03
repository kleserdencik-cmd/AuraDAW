package com.example.plugins.sampler.kontakt

import com.example.plugins.sampler.RoundRobinMode
import com.example.plugins.sampler.SampleLoopMode
import com.example.plugins.sampler.SamplerGroup
import com.example.plugins.sampler.SamplerGroupRole
import com.example.plugins.sampler.SamplerInstrument
import com.example.plugins.sampler.SamplerRegion
import com.example.plugins.sampler.TriggerMode
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runtime legato engine mode selectable in real time from `InstrumentGroupManagerSheet`
 * and read lock-free in `AuraSamplerInstance`.
 */
enum class SamplerLegatoMode(val code: String, val label: String) {
    OFF("poly", "Off"),
    SIMULATED("simulated", "Simulated"),
    TRUE_LEGATO("true_legato", "True Legato");

    companion object {
        fun fromCode(code: String?): SamplerLegatoMode = when (code?.lowercase(Locale.ROOT)?.trim()) {
            "simulated", "mono" -> SIMULATED
            "true_legato", "legato" -> TRUE_LEGATO
            else -> OFF
        }
    }
}

/**
 * Immutable summary of per-group geometry & overlap diagnostics produced by [KontaktGroupAnalyzer].
 */
data class GroupRangeSummary(
    val groupIndex: Int,
    val zoneCount: Int,
    val minKey: Int,
    val maxKey: Int,
    val minVel: Int,
    val maxVel: Int
) {
    val keyRangeLabel: String
        get() = if (zoneCount == 0 || minKey < 0 || maxKey < 0) {
            "—"
        } else if (minKey == maxKey) {
            midiNoteName(minKey)
        } else {
            "${midiNoteName(minKey)} – ${midiNoteName(maxKey)}"
        }

    companion object {
        private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        fun midiNoteName(note: Int): String {
            val n = note.coerceIn(0, 127)
            val octave = (n / 12) - 1
            return "${NOTE_NAMES[n % 12]}$octave"
        }
    }
}

data class GroupAnalysisSummary(
    val hasOverlappingGroups: Boolean = false,
    val overlappingSustainCount: Int = 0,
    val micLayerCount: Int = 0,
    val legatoGroupCount: Int = 0,
    val releaseGroupCount: Int = 0,
    val warningMessage: String = "",
    val groupRanges: List<GroupRangeSummary> = emptyList()
)

/**
 * Zero-allocation, lock-free real-time group control table shared between the Compose
 * `InstrumentGroupManagerSheet` and the RT audio callback inside `AuraSamplerInstance`.
 *
 * All arrays are fixed-size primitives allocated ONCE when an instrument loads, so edits to
 * Mute, Solo, Volume, Pan, Role, Interval Semitones, and Legato Mode apply immediately with
 * zero GC allocations on the audio thread.
 */
class SamplerLiveGroupState(
    val groupCount: Int,
    val groupNames: Array<String>,
    val groupRanges: Array<GroupRangeSummary>,
    val muted: BooleanArray,
    val solo: BooleanArray,
    val volumeLinear: FloatArray,
    val pan: FloatArray,
    /** Ordinal of [SamplerGroupRole] for lock-free RT reads. */
    val roleOrdinals: IntArray,
    /** Signed semitone interval (-12..+12) for [SamplerGroupRole.LEGATO_INTERVAL] groups. */
    val intervalSemitones: IntArray,
    initialLegatoMode: SamplerLegatoMode = SamplerLegatoMode.OFF
) {
    @Volatile
    var legatoModeOrdinal: Int = initialLegatoMode.ordinal

    @Volatile
    var hasAnySolo: Boolean = solo.any { it }

    @Volatile
    var hasAnyLegatoGroups: Boolean = roleOrdinals.any { it == SamplerGroupRole.LEGATO_INTERVAL.ordinal }

    @Volatile
    var hasAnyReleaseGroups: Boolean = roleOrdinals.any { it == SamplerGroupRole.RELEASE.ordinal }

    /** Monotonic revision incremented on every UI mutation so Compose can observe snapshots cheaply. */
    val revision = AtomicInteger(1)

    fun getLegatoMode(): SamplerLegatoMode =
        SamplerLegatoMode.entries.getOrElse(legatoModeOrdinal) { SamplerLegatoMode.OFF }

    fun setLegatoMode(mode: SamplerLegatoMode) {
        legatoModeOrdinal = mode.ordinal
        revision.incrementAndGet()
    }

    fun getRole(index: Int): SamplerGroupRole {
        if (index !in roleOrdinals.indices) return SamplerGroupRole.SUSTAIN
        return SamplerGroupRole.entries.getOrElse(roleOrdinals[index]) { SamplerGroupRole.SUSTAIN }
    }

    fun setMuted(index: Int, value: Boolean) {
        if (index !in muted.indices) return
        muted[index] = value
        revision.incrementAndGet()
    }

    fun setSolo(index: Int, value: Boolean) {
        if (index !in solo.indices) return
        solo[index] = value
        recomputeSoloFlag()
        revision.incrementAndGet()
    }

    fun setVolume(index: Int, linear: Float) {
        if (index !in volumeLinear.indices) return
        volumeLinear[index] = linear.coerceIn(0f, 2.0f)
        revision.incrementAndGet()
    }

    fun setPan(index: Int, panVal: Float) {
        if (index !in pan.indices) return
        pan[index] = panVal.coerceIn(-1f, 1f)
        revision.incrementAndGet()
    }

    fun setRole(index: Int, role: SamplerGroupRole) {
        if (index !in roleOrdinals.indices) return
        roleOrdinals[index] = role.ordinal
        recomputeRoleFlags()
        revision.incrementAndGet()
    }

    fun setIntervalSemitones(index: Int, semitones: Int) {
        if (index !in intervalSemitones.indices) return
        intervalSemitones[index] = semitones.coerceIn(-12, 12)
        revision.incrementAndGet()
    }

    fun enableAllUnmuted() {
        for (i in 0 until groupCount) {
            muted[i] = false
            solo[i] = false
        }
        hasAnySolo = false
        revision.incrementAndGet()
    }

    fun soloOnlySustain() {
        var foundSustain = false
        for (i in 0 until groupCount) {
            val isSustain = roleOrdinals[i] == SamplerGroupRole.SUSTAIN.ordinal
            if (isSustain) foundSustain = true
        }
        if (foundSustain) {
            for (i in 0 until groupCount) {
                val isSustain = roleOrdinals[i] == SamplerGroupRole.SUSTAIN.ordinal
                solo[i] = isSustain
                muted[i] = !isSustain
            }
            hasAnySolo = true
        } else {
            enableAllUnmuted()
        }
        revision.incrementAndGet()
    }

    fun isGroupAudible(index: Int): Boolean {
        if (index !in 0 until groupCount) return true
        if (muted[index]) return false
        return !hasAnySolo || solo[index]
    }

    fun applyRolesAndIntervals(roles: Array<SamplerGroupRole>, intervals: IntArray) {
        val n = minOf(groupCount, roles.size, intervals.size)
        for (i in 0 until n) {
            roleOrdinals[i] = roles[i].ordinal
            intervalSemitones[i] = intervals[i].coerceIn(-12, 12)
        }
        recomputeRoleFlags()
        if (hasAnyLegatoGroups && getLegatoMode() == SamplerLegatoMode.OFF) {
            legatoModeOrdinal = SamplerLegatoMode.TRUE_LEGATO.ordinal
        }
        revision.incrementAndGet()
    }

    private fun recomputeSoloFlag() {
        var any = false
        for (i in 0 until groupCount) {
            if (solo[i]) {
                any = true
                break
            }
        }
        hasAnySolo = any
    }

    private fun recomputeRoleFlags() {
        var anyLeg = false
        var anyRel = false
        for (i in 0 until groupCount) {
            val ord = roleOrdinals[i]
            if (ord == SamplerGroupRole.LEGATO_INTERVAL.ordinal) anyLeg = true
            if (ord == SamplerGroupRole.RELEASE.ordinal) anyRel = true
        }
        hasAnyLegatoGroups = anyLeg
        hasAnyReleaseGroups = anyRel
    }

    companion object {
        fun fromInstrument(instrument: SamplerInstrument): SamplerLiveGroupState {
            val groups = instrument.groups
            val count = groups.size
            val ranges = KontaktGroupAnalyzer.computeGroupRanges(groups, instrument.regions)
            val names = Array(count) { i -> groups[i].name.ifBlank { "Group ${i + 1}" } }
            val muted = BooleanArray(count) { i -> groups[i].muted }
            val solo = BooleanArray(count) { i -> groups[i].solo }
            val vol = FloatArray(count) { i -> groups[i].volumeLinear.coerceIn(0f, 2.0f) }
            val panArr = FloatArray(count) { i -> groups[i].pan.coerceIn(-1f, 1f) }
            val roles = IntArray(count) { i -> groups[i].role.ordinal }
            val intervals = IntArray(count) { i -> groups[i].intervalSemitones.coerceIn(-12, 12) }

            val extMode = SamplerLegatoMode.fromCode(instrument.engineExtension?.legatoMode)
            val hasLeg = groups.any { it.role == SamplerGroupRole.LEGATO_INTERVAL }
            val initialMode = when {
                instrument.engineExtension != null -> extMode
                hasLeg -> SamplerLegatoMode.TRUE_LEGATO
                else -> SamplerLegatoMode.OFF
            }

            return SamplerLiveGroupState(
                groupCount = count,
                groupNames = names,
                groupRanges = ranges.toTypedArray(),
                muted = muted,
                solo = solo,
                volumeLinear = vol,
                pan = panArr,
                roleOrdinals = roles,
                intervalSemitones = intervals,
                initialLegatoMode = initialMode
            )
        }
    }
}

/**
 * Thread-safe registry connecting loaded [SamplerInstrument] instances to their live
 * [SamplerLiveGroupState] so the Compose `InstrumentGroupManagerSheet` can edit Mute/Solo/Mix/Roles
 * and trigger clean `.multisample` exports for the active instrument without reloading it.
 */
object SamplerLiveGroupRegistry {
    data class LiveInstrumentBundle(
        val instrument: SamplerInstrument,
        val state: SamplerLiveGroupState,
        val analysis: GroupAnalysisSummary
    )

    private val map = ConcurrentHashMap<String, LiveInstrumentBundle>()

    private fun key(path: String?, bank: Int, preset: Int): String = "${path.orEmpty()}|$bank:$preset"

    fun register(instrument: SamplerInstrument): LiveInstrumentBundle {
        val state = instrument.liveGroupState ?: SamplerLiveGroupState.fromInstrument(instrument)
        val analysis = instrument.groupAnalysis ?: KontaktGroupAnalyzer.analyzeSummary(instrument.groups, instrument.regions)
        val bundle = LiveInstrumentBundle(instrument, state, analysis)
        map[key(instrument.libraryPath, instrument.bank, instrument.preset)] = bundle
        return bundle
    }

    fun get(path: String?, bank: Int, preset: Int): LiveInstrumentBundle? {
        if (path.isNullOrBlank()) return null
        return map[key(path, bank, preset)]
    }

    fun clearForPath(path: String) {
        val prefix = "$path|"
        map.keys.removeIf { it.startsWith(prefix) }
    }
}

/**
 * Smart automatic analyzer for Kontakt (and any multi-group) instruments.
 *
 * Since KSP scripts are not executed, Kontakt patches frequently stack all microphone layers,
 * legato transitions, release triggers, and articulations simultaneously. [KontaktGroupAnalyzer]:
 * 1. Auto-classifies group roles (`RELEASE`, `MIC_LAYER`, `LEGATO_INTERVAL`, `KEYSWITCH_ARTICULATION`,
 *    `SUSTAIN`) from release flags & group names (case-insensitive) and extracts signed
 *    `intervalSemitones` (`-12..+12`) for legato transitions.
 * 2. Detects the "simultaneous layers trap" (overlapping active `SUSTAIN` groups not separated by
 *    Round Robin or Keyswitches, or presence of `LEGATO_INTERVAL` / `MIC_LAYER` groups) and produces
 *    a clear UI warning summary (`hasOverlappingGroups = true`).
 */
object KontaktGroupAnalyzer {

    private val TOKEN_SPLIT = Regex("[\\s_\\-/\\\\.,;:()\\[\\]{}|]+")

    private val RELEASE_WORDS = setOf(
        "rel", "release", "releases", "rt", "keyoff", "pedal", "mech", "mechanical", "noise", "noises", "damper"
    )

    private val MIC_WORDS = setOf(
        "close", "spot", "decca", "tree", "room", "hall", "ambient", "amb", "ambience",
        "far", "out", "outrigger", "outriggers", "mic", "mics", "overhead", "overheads", "oh",
        "stage", "direct", "main", "surround", "ribbon", "condenser", "vintage", "front", "back"
    )

    private val LEGATO_WORDS = setOf(
        "legato", "leg", "interval", "intervals", "trans", "transition", "transitions", "slur", "slurs", "portamento", "porta"
    )

    // Direction + semitone patterns (ordered from most specific to general)
    private val SIGNED_NUM_REGEX = Regex("(?<![a-z0-9])([+-])\\s*(1[0-2]|[1-9])(?![0-9])")
    private val DIR_WORD_NUM_REGEX = Regex("(?<![a-z0-9])(up|asc|ascending|dn|down|desc|descending)[\\s_\\-]*0?(1[0-2]|[1-9])(?![0-9])", RegexOption.IGNORE_CASE)
    private val SHORT_DIR_NUM_REGEX = Regex("(?<![a-z0-9])([ud])[\\s_\\-]*0?(1[0-2]|[1-9])(?![0-9])", RegexOption.IGNORE_CASE)
    private val NUM_THEN_DIR_REGEX = Regex("(?<![a-z0-9])0?(1[0-2]|[1-9])[\\s_\\-]*(up|dn|down|asc|desc)(?![a-z0-9])", RegexOption.IGNORE_CASE)

    data class GroupRoleGuess(
        val role: SamplerGroupRole,
        val intervalSemitones: Int = 0
    )

    /**
     * Classifies a single group by its name and metadata flags.
     */
    fun classifyGroup(
        name: String,
        hasReleaseTrigger: Boolean = false,
        hasKeyswitch: Boolean = false
    ): GroupRoleGuess {
        val raw = name.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val tokens = TOKEN_SPLIT.split(lower).filter { it.isNotEmpty() }

        // 1. RELEASE detection (flag or keywords including two-word "key off")
        if (hasReleaseTrigger || lower.contains("key off") || tokens.any { it in RELEASE_WORDS }) {
            return GroupRoleGuess(SamplerGroupRole.RELEASE, 0)
        }

        // 2. LEGATO_INTERVAL detection (legato keyword + optional signed/directional interval)
        val hasLegatoWord = tokens.any { it in LEGATO_WORDS } ||
            lower.contains("legato") || lower.contains("transition") || lower.contains("interval")
        val extractedInterval = extractIntervalSemitones(lower)
        if (hasLegatoWord) {
            return GroupRoleGuess(SamplerGroupRole.LEGATO_INTERVAL, extractedInterval)
        }
        // Also catch explicit interval tags like "Up +3" / "Down -5" / "u_04" / "d_07" even without word "leg"
        if (extractedInterval != 0 && (lower.contains("slur") || lower.contains("glide") ||
                SHORT_DIR_NUM_REGEX.containsMatchIn(lower) || DIR_WORD_NUM_REGEX.containsMatchIn(lower))
        ) {
            return GroupRoleGuess(SamplerGroupRole.LEGATO_INTERVAL, extractedInterval)
        }

        // 3. MIC_LAYER detection (words or "mic1"/"mic2")
        if (tokens.any { it in MIC_WORDS || (it.startsWith("mic") && it.length in 4..6 && it.drop(3).all { ch -> ch.isDigit() }) }) {
            return GroupRoleGuess(SamplerGroupRole.MIC_LAYER, 0)
        }

        // 4. Preserve keyswitch articulation if already mapped to a keyswitch
        if (hasKeyswitch) {
            return GroupRoleGuess(SamplerGroupRole.KEYSWITCH_ARTICULATION, 0)
        }

        return GroupRoleGuess(SamplerGroupRole.SUSTAIN, 0)
    }

    /**
     * Extracts signed interval semitones (`-12..-1` or `+1..+12`, `0` if none found) from a group name.
     * Supports `+1`..`+12`, `-1`..`-12`, `up 2`, `dn 3`, `down 5`, `u_04`, `d_07`, `3 up`, `5dn`, etc.
     */
    fun extractIntervalSemitones(nameLower: String): Int {
        // 1. Explicit sign: +1..+12, -1..-12
        SIGNED_NUM_REGEX.find(nameLower)?.let { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            val num = m.groupValues[2].toIntOrNull() ?: 0
            if (num in 1..12) return sign * num
        }
        // 2. Word direction + number: up 2, down 5, dn_03, asc 4, desc 7
        DIR_WORD_NUM_REGEX.find(nameLower)?.let { m ->
            val dir = m.groupValues[1].lowercase(Locale.ROOT)
            val sign = if (dir.startsWith("d")) -1 else 1
            val num = m.groupValues[2].toIntOrNull() ?: 0
            if (num in 1..12) return sign * num
        }
        // 3. Short prefix direction + number: u_04, d_07, u2, d12
        SHORT_DIR_NUM_REGEX.find(nameLower)?.let { m ->
            val dir = m.groupValues[1].lowercase(Locale.ROOT)
            val sign = if (dir == "d") -1 else 1
            val num = m.groupValues[2].toIntOrNull() ?: 0
            if (num in 1..12) return sign * num
        }
        // 4. Number then direction: 2 up, 5dn, 07_down
        NUM_THEN_DIR_REGEX.find(nameLower)?.let { m ->
            val num = m.groupValues[1].toIntOrNull() ?: 0
            val dir = m.groupValues[2].lowercase(Locale.ROOT)
            val sign = if (dir.startsWith("d")) -1 else 1
            if (num in 1..12) return sign * num
        }
        return 0
    }

    /**
     * Computes per-group zone counts and MIDI key / velocity bounding boxes.
     */
    fun computeGroupRanges(
        groups: Array<SamplerGroup>,
        regions: Array<SamplerRegion>
    ): List<GroupRangeSummary> {
        val counts = IntArray(groups.size)
        val minK = IntArray(groups.size) { 128 }
        val maxK = IntArray(groups.size) { -1 }
        val minV = IntArray(groups.size) { 128 }
        val maxV = IntArray(groups.size) { -1 }

        for (r in regions) {
            val gi = r.groupIndex
            if (gi !in groups.indices) continue
            counts[gi]++
            if (r.loKey < minK[gi]) minK[gi] = r.loKey
            if (r.hiKey > maxK[gi]) maxK[gi] = r.hiKey
            if (r.loVel < minV[gi]) minV[gi] = r.loVel
            if (r.hiVel > maxV[gi]) maxV[gi] = r.hiVel
        }

        return List(groups.size) { i ->
            if (counts[i] == 0) {
                GroupRangeSummary(i, 0, -1, -1, 0, 127)
            } else {
                GroupRangeSummary(
                    groupIndex = i,
                    zoneCount = counts[i],
                    minKey = minK[i].coerceIn(0, 127),
                    maxKey = maxK[i].coerceIn(0, 127),
                    minVel = minV[i].coerceIn(0, 127),
                    maxVel = maxV[i].coerceIn(0, 127)
                )
            }
        }
    }

    /**
     * Runs overlap & layer-trap diagnostics over an instrument's groups and regions.
     */
    fun analyzeSummary(
        groups: Array<SamplerGroup>,
        regions: Array<SamplerRegion>,
        liveState: SamplerLiveGroupState? = null
    ): GroupAnalysisSummary {
        val ranges = computeGroupRanges(groups, regions)
        if (groups.size <= 1) {
            val onlyRole = liveState?.getRole(0) ?: groups.firstOrNull()?.role ?: SamplerGroupRole.SUSTAIN
            val mic = if (onlyRole == SamplerGroupRole.MIC_LAYER) 1 else 0
            val leg = if (onlyRole == SamplerGroupRole.LEGATO_INTERVAL) 1 else 0
            val rel = if (onlyRole == SamplerGroupRole.RELEASE) 1 else 0
            return GroupAnalysisSummary(
                hasOverlappingGroups = false,
                micLayerCount = mic,
                legatoGroupCount = leg,
                releaseGroupCount = rel,
                groupRanges = ranges
            )
        }

        var micCount = 0
        var legCount = 0
        var relCount = 0
        val activeSustainIndices = ArrayList<Int>()

        for (i in groups.indices) {
            val g = groups[i]
            val role = liveState?.getRole(i) ?: g.role
            val audible = liveState?.isGroupAudible(i) ?: !g.muted
            when (role) {
                SamplerGroupRole.MIC_LAYER -> micCount++
                SamplerGroupRole.LEGATO_INTERVAL -> legCount++
                SamplerGroupRole.RELEASE -> relCount++
                SamplerGroupRole.SUSTAIN -> {
                    if (audible && ranges[i].zoneCount > 0) {
                        activeSustainIndices.add(i)
                    }
                }
                SamplerGroupRole.KEYSWITCH_ARTICULATION -> Unit
            }
        }

        // Check pairwise overlaps among active SUSTAIN groups not separated by Round Robin or Keyswitch
        val overlappingSet = HashSet<Int>()
        for (aPos in 0 until activeSustainIndices.size) {
            val aIdx = activeSustainIndices[aPos]
            val gA = groups[aIdx]
            val rA = ranges[aIdx]
            for (bPos in (aPos + 1) until activeSustainIndices.size) {
                val bIdx = activeSustainIndices[bPos]
                val gB = groups[bIdx]
                val rB = ranges[bIdx]

                // Separated by distinct keyswitches?
                val ksA = if (gA.keyswitchKey >= 0) gA.keyswitchKey else gA.keyswitchLo
                val ksB = if (gB.keyswitchKey >= 0) gB.keyswitchKey else gB.keyswitchLo
                if (ksA >= 0 && ksB >= 0 && ksA != ksB) continue

                // Separated by Round Robin?
                if (gA.roundRobinLength > 1 && gB.roundRobinLength > 1 &&
                    gA.roundRobinMode != RoundRobinMode.NONE && gB.roundRobinMode != RoundRobinMode.NONE
                ) {
                    continue
                }

                // Check key AND velocity overlap
                val keyOverlap = rA.minKey <= rB.maxKey && rB.minKey <= rA.maxKey
                val velOverlap = rA.minVel <= rB.maxVel && rB.minVel <= rA.maxVel
                if (keyOverlap && velOverlap) {
                    overlappingSet.add(aIdx)
                    overlappingSet.add(bIdx)
                }
            }
        }

        val overlapCount = overlappingSet.size
        val hasTrap = overlapCount >= 2 || legCount > 0 || micCount > 0

        val warning = if (!hasTrap) {
            ""
        } else {
            val parts = ArrayList<String>(3)
            if (overlapCount >= 2) {
                parts.add("перекрывающихся групп: $overlapCount")
            }
            if (legCount > 0) {
                parts.add("легато-переходов: $legCount")
            }
            if (micCount > 0) {
                parts.add("микрофонов: $micCount")
            }
            "Найдено (${parts.joinToString(", ")}) — настройте микс или роли в Менеджере групп"
        }

        return GroupAnalysisSummary(
            hasOverlappingGroups = hasTrap,
            overlappingSustainCount = overlapCount,
            micLayerCount = micCount,
            legatoGroupCount = legCount,
            releaseGroupCount = relCount,
            warningMessage = warning,
            groupRanges = ranges
        )
    }

    /**
     * Re-analyzes a loaded [SamplerInstrument] (automatically called after Kontakt 1–4.1 & 4.2–8
     * parsing) and returns a rebuilt [SamplerInstrument] with classified group roles, extracted
     * `intervalSemitones`, updated release trigger modes, [GroupAnalysisSummary], and initialized
     * [SamplerLiveGroupState].
     */
    fun analyzeAndApply(instrument: SamplerInstrument): SamplerInstrument {
        val oldGroups = instrument.groups
        if (oldGroups.isEmpty()) return instrument

        // Detect which groups already carry release trigger regions
        val groupHasReleaseRegion = BooleanArray(oldGroups.size)
        for (r in instrument.regions) {
            if (r.groupIndex in oldGroups.indices &&
                (r.triggerMode == TriggerMode.RELEASE || r.triggerMode == TriggerMode.RELEASE_KEY)
            ) {
                groupHasReleaseRegion[r.groupIndex] = true
            }
        }

        val newGroups = Array(oldGroups.size) { i ->
            val g = oldGroups[i]
            val hasKs = g.keyswitchKey in 0..127 || g.keyswitchLo in 0..127
            val hasRel = g.role == SamplerGroupRole.RELEASE || groupHasReleaseRegion[i]
            val guess = classifyGroup(
                name = g.name,
                hasReleaseTrigger = hasRel,
                hasKeyswitch = hasKs
            )
            val finalInterval = if (guess.role == SamplerGroupRole.LEGATO_INTERVAL) {
                if (guess.intervalSemitones != 0) guess.intervalSemitones else g.intervalSemitones
            } else {
                0
            }
            SamplerGroup(
                index = g.index,
                name = g.name,
                role = guess.role,
                intervalSemitones = finalInterval,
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
                volumeLinear = g.volumeLinear,
                pan = g.pan,
                transpose = g.transpose,
                tuneCents = g.tuneCents,
                ccGateNumber = g.ccGateNumber,
                ccGateLo = g.ccGateLo,
                ccGateHi = g.ccGateHi,
                ccCrossfade = g.ccCrossfade,
                muted = g.muted,
                solo = g.solo
            )
        }

        // Propagate detected RELEASE role to regions whose triggerMode was ATTACK
        val newRegions = Array(instrument.regions.size) { idx ->
            val r = instrument.regions[idx]
            val grpRole = if (r.groupIndex in newGroups.indices) newGroups[r.groupIndex].role else SamplerGroupRole.SUSTAIN
            if (grpRole == SamplerGroupRole.RELEASE && r.triggerMode == TriggerMode.ATTACK) {
                SamplerRegion(
                    groupIndex = r.groupIndex,
                    loKey = r.loKey,
                    hiKey = r.hiKey,
                    rootKey = r.rootKey,
                    loVel = r.loVel,
                    hiVel = r.hiVel,
                    velCrossfade = r.velCrossfade,
                    keyCrossfade = r.keyCrossfade,
                    ccCrossfade = r.ccCrossfade,
                    triggerMode = TriggerMode.RELEASE,
                    rtDecayDbPerSec = if (r.rtDecayDbPerSec > 0f) r.rtDecayDbPerSec else 6f,
                    swLoKey = r.swLoKey,
                    swHiKey = r.swHiKey,
                    swLast = r.swLast,
                    swPrevious = r.swPrevious,
                    seqLength = r.seqLength,
                    seqPosition = r.seqPosition,
                    loRand = r.loRand,
                    hiRand = r.hiRand,
                    loccNumber = r.loccNumber,
                    loccLo = r.loccLo,
                    loccHi = r.loccHi,
                    coarseTune = r.coarseTune,
                    fineTuneCents = r.fineTuneCents,
                    scaleTuning = r.scaleTuning,
                    pitchRandomCents = r.pitchRandomCents,
                    attenuationLinear = r.attenuationLinear,
                    ampVelTrack = r.ampVelTrack,
                    ampKeyTrackDb = r.ampKeyTrackDb,
                    ampRandomDb = r.ampRandomDb,
                    pan = r.pan,
                    startOffset = r.startOffset,
                    endOffset = r.endOffset,
                    offsetRandom = r.offsetRandom,
                    loopStart = r.loopStart,
                    loopEnd = r.loopEnd,
                    loopMode = SampleLoopMode.ONE_SHOT,
                    loopCrossfadeSamples = r.loopCrossfadeSamples,
                    direction = r.direction,
                    ampEnv = r.ampEnv,
                    modEnv = r.modEnv,
                    modEnvToPitchCents = r.modEnvToPitchCents,
                    modEnvToFilterCents = r.modEnvToFilterCents,
                    filterType = r.filterType,
                    filterCutoffHz = r.filterCutoffHz,
                    filterResonanceQ = r.filterResonanceQ,
                    filterKeyTrackCents = r.filterKeyTrackCents,
                    filterVelTrackCents = r.filterVelTrackCents,
                    modLfo = r.modLfo,
                    vibLfo = r.vibLfo,
                    modRoutes = r.modRoutes,
                    groupId = r.groupId,
                    offByGroup = r.offByGroup,
                    offMode = r.offMode,
                    offTimeSec = r.offTimeSec,
                    polyphonyLimit = r.polyphonyLimit,
                    notePolyphonyLimit = r.notePolyphonyLimit,
                    buffer = r.buffer
                )
            } else {
                r
            }
        }

        val summary = analyzeSummary(newGroups, newRegions)
        val rebuilt = SamplerInstrument.build(
            libraryPath = instrument.libraryPath,
            bank = instrument.bank,
            preset = instrument.preset,
            presetName = instrument.presetName,
            formatTag = instrument.formatTag,
            groups = newGroups,
            regions = newRegions,
            keyswitchLabels = instrument.keyswitchLabels,
            defaultKeyswitchKey = instrument.defaultKeyswitchKey,
            initialCcValues = instrument.initialCcValues,
            ccLabels = instrument.ccLabels,
            metadata = instrument.metadata,
            engineExtension = instrument.engineExtension,
            decentRuntimeState = instrument.decentRuntimeState,
            groupAnalysis = summary
        )
        val liveState = SamplerLiveGroupState.fromInstrument(rebuilt)
        return rebuilt.withLiveGroupState(liveState, summary)
    }

    /**
     * Runs auto-classification on an already-loaded [SamplerLiveGroupState] (e.g., when the user
     * clicks «Авто-разметка» inside `InstrumentGroupManagerSheet`).
     */
    fun reanalyzeLiveState(instrument: SamplerInstrument, state: SamplerLiveGroupState): GroupAnalysisSummary {
        val groups = instrument.groups
        val groupHasReleaseRegion = BooleanArray(groups.size)
        for (r in instrument.regions) {
            if (r.groupIndex in groups.indices &&
                (r.triggerMode == TriggerMode.RELEASE || r.triggerMode == TriggerMode.RELEASE_KEY)
            ) {
                groupHasReleaseRegion[r.groupIndex] = true
            }
        }
        val newRoles = Array(groups.size) { i ->
            val g = groups[i]
            val hasKs = g.keyswitchKey in 0..127 || g.keyswitchLo in 0..127
            classifyGroup(g.name, groupHasReleaseRegion[i], hasKs).role
        }
        val newIntervals = IntArray(groups.size) { i ->
            val g = groups[i]
            val hasKs = g.keyswitchKey in 0..127 || g.keyswitchLo in 0..127
            classifyGroup(g.name, groupHasReleaseRegion[i], hasKs).intervalSemitones
        }
        state.applyRolesAndIntervals(newRoles, newIntervals)
        return analyzeSummary(groups, instrument.regions, state)
    }
}
