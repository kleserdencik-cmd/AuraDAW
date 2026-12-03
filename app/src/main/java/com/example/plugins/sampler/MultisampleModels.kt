package com.example.plugins.sampler

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Standard Bitwig / Studio One `.multisample` header metadata parsed from `multisample.xml`.
 */
data class SamplerInstrumentMetadata(
    val name: String = "",
    val category: String = "",
    val creator: String = "",
    val description: String = "",
    val keywords: List<String> = emptyList()
) {
    companion object {
        val EMPTY = SamplerInstrumentMetadata()
    }
}

/**
 * Extended DAW-native engine state serialized alongside `multisample.xml` in `sampler_engine.json`
 * inside `.multisample` archives.
 *
 * Uses strictly Android's built-in `org.json.JSONObject` / `JSONArray` (zero external dependencies).
 * Standard Bitwig / Studio One `.multisample` files omit `sampler_engine.json` and cleanly fall
 * back to neutral engine defaults.
 */
data class SamplerEngineExtension(
    val schemaVersion: Int = 1,
    // AHDSR macro envelope
    val attack: Float = 0.0f,
    val hold: Float = 0.0f,
    val decay: Float = 0.50f,
    val sustain: Float = 1.0f,
    val release: Float = 0.20f,
    // SVF Filter
    val cutoff: Float = 1.0f,
    val resonance: Float = 0.10f,
    val velToFilter: Float = 0.30f,
    val filterMode: Int = 0,
    // Global dynamics, tuning & output
    val dynamicsCc1: Float = 0.75f,
    val gain: Float = 1.0f,
    val transpose: Float = 0.0f,
    val fineTune: Float = 0.0f,
    val stereoWidth: Float = 1.0f,
    val velCurve: Int = 1,
    // Legato engine settings
    val legatoMode: String = "poly", // "poly", "mono", "legato"
    val portamentoSec: Float = 0.0f,
    val legatoCrossfadeMs: Float = 12.0f,
    // Global Vibrato LFO
    val vibratoFreqHz: Float = 5.2f,
    val vibratoDepthCents: Float = 0.0f,
    val vibratoDelaySec: Float = 0.0f,
    val vibratoFadeSec: Float = 0.25f,
    val vibratoCc: Int = 1,
    // Per-group roles & mixer state
    val groups: List<GroupExtension> = emptyList(),
    // Per-region extended sampler core settings not covered by Bitwig XML
    val regions: List<RegionExtension> = emptyList(),
    // Optional master FX rack snapshot
    val masterFxParams: Map<String, Float> = emptyMap(),
    // Initial CC values & labels
    val initialCcValues: Map<Int, Float> = emptyMap(),
    val ccLabels: Map<Int, String> = emptyMap(),
    val keyswitchLabels: Map<Int, String> = emptyMap(),
    val defaultKeyswitchKey: Int = -1
) {
    data class GroupExtension(
        val index: Int,
        val name: String,
        val role: SamplerGroupRole = SamplerGroupRole.SUSTAIN,
        val volumeLinear: Float = 1.0f,
        val pan: Float = 0.0f,
        val muted: Boolean = false,
        val solo: Boolean = false,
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
        val roundRobinMode: RoundRobinMode = RoundRobinMode.SEQUENTIAL,
        val intervalSemitones: Int = 0
    )

    data class RegionExtension(
        val index: Int,
        val pan: Float = 0.0f,
        val ampVelTrack: Float = 1.0f,
        val triggerMode: TriggerMode = TriggerMode.ATTACK,
        val rtDecayDbPerSec: Float = 0.0f,
        val oneShot: Boolean = false,
        val loopMode: SampleLoopMode? = null,
        val seqLength: Int = 0,
        val seqPosition: Int = 0,
        val swLoKey: Int = -1,
        val swHiKey: Int = -1,
        val swLast: Int = -1,
        val swPrevious: Int = -1,
        val loccNumber: Int = -1,
        val loccLo: Int = 0,
        val loccHi: Int = 127,
        val ccCrossfade: CrossfadeRange = CrossfadeRange.NONE,
        val groupId: Int = 0,
        val offByGroup: Int = 0,
        val offMode: OffMode = OffMode.FAST,
        val offTimeSec: Float = 0.004f,
        val polyphonyLimit: Int = 0,
        val notePolyphonyLimit: Int = 0,
        val filterType: SamplerFilterType = SamplerFilterType.LP_2P,
        val filterCutoffHz: Float = 20000f,
        val filterResonanceQ: Float = 0.707f,
        val ampEnv: EnvelopeSpec? = null,
        val vibLfo: LfoSpec? = null
    )

    fun toMacroParamsMap(): Map<String, Float> = linkedMapOf(
        "cutoff" to cutoff.coerceIn(0f, 1f),
        "resonance" to resonance.coerceIn(0f, 1f),
        "vel_to_filter" to velToFilter.coerceIn(0f, 1f),
        "filter_mode" to filterMode.coerceIn(0, 5).toFloat(),
        "dynamics_cc1" to dynamicsCc1.coerceIn(0f, 1f),
        "attack" to attack.coerceIn(0f, 1f),
        "decay" to decay.coerceIn(0f, 1f),
        "sustain" to sustain.coerceIn(0f, 1f),
        "release" to release.coerceIn(0f, 1f),
        "gain" to gain.coerceIn(0f, 1.5f),
        "transpose" to transpose.coerceIn(-24f, 24f),
        "fine_tune" to fineTune.coerceIn(-100f, 100f),
        "stereo_width" to stereoWidth.coerceIn(0f, 2f),
        "vel_curve" to velCurve.coerceIn(0, 2).toFloat()
    )

    fun toJsonString(): String {
        val root = JSONObject()
        root.put("schemaVersion", schemaVersion)

        root.put(
            "ahdsr",
            JSONObject().apply {
                put("attack", attack.toDouble())
                put("hold", hold.toDouble())
                put("decay", decay.toDouble())
                put("sustain", sustain.toDouble())
                put("release", release.toDouble())
            }
        )

        root.put(
            "svfFilter",
            JSONObject().apply {
                put("cutoff", cutoff.toDouble())
                put("resonance", resonance.toDouble())
                put("velToFilter", velToFilter.toDouble())
                put("filterMode", filterMode)
            }
        )

        root.put(
            "global",
            JSONObject().apply {
                put("dynamicsCc1", dynamicsCc1.toDouble())
                put("gain", gain.toDouble())
                put("transpose", transpose.toDouble())
                put("fineTune", fineTune.toDouble())
                put("stereoWidth", stereoWidth.toDouble())
                put("velCurve", velCurve)
                put("defaultKeyswitchKey", defaultKeyswitchKey)
            }
        )

        root.put(
            "legato",
            JSONObject().apply {
                put("mode", legatoMode)
                put("portamentoSec", portamentoSec.toDouble())
                put("crossfadeMs", legatoCrossfadeMs.toDouble())
            }
        )

        root.put(
            "vibratoLfo",
            JSONObject().apply {
                put("freqHz", vibratoFreqHz.toDouble())
                put("depthCents", vibratoDepthCents.toDouble())
                put("delaySec", vibratoDelaySec.toDouble())
                put("fadeSec", vibratoFadeSec.toDouble())
                put("cc", vibratoCc)
            }
        )

        val grpArr = JSONArray()
        for (g in groups) {
            grpArr.put(
                JSONObject().apply {
                    put("index", g.index)
                    put("name", g.name)
                    put("role", g.role.name)
                    put("volumeLinear", g.volumeLinear.toDouble())
                    put("pan", g.pan.toDouble())
                    put("muted", g.muted)
                    put("solo", g.solo)
                    put("groupId", g.groupId)
                    put("offByGroup", g.offByGroup)
                    put("offMode", g.offMode.name)
                    put("offTimeSec", g.offTimeSec.toDouble())
                    put("polyphonyLimit", g.polyphonyLimit)
                    put("notePolyphonyLimit", g.notePolyphonyLimit)
                    put("keyswitchLo", g.keyswitchLo)
                    put("keyswitchHi", g.keyswitchHi)
                    put("keyswitchKey", g.keyswitchKey)
                    put("roundRobinLength", g.roundRobinLength)
                    put("roundRobinMode", g.roundRobinMode.name)
                    if (g.intervalSemitones != 0) put("intervalSemitones", g.intervalSemitones)
                }
            )
        }
        root.put("groups", grpArr)

        val regArr = JSONArray()
        for (r in regions) {
            regArr.put(
                JSONObject().apply {
                    put("index", r.index)
                    if (r.pan != 0f) put("pan", r.pan.toDouble())
                    if (r.ampVelTrack != 1f) put("ampVelTrack", r.ampVelTrack.toDouble())
                    if (r.triggerMode != TriggerMode.ATTACK) put("triggerMode", r.triggerMode.name)
                    if (r.rtDecayDbPerSec > 0f) put("rtDecayDbPerSec", r.rtDecayDbPerSec.toDouble())
                    if (r.oneShot) put("oneShot", true)
                    r.loopMode?.let { put("loopMode", it.name) }
                    if (r.seqLength > 1) {
                        put("seqLength", r.seqLength)
                        put("seqPosition", r.seqPosition)
                    }
                    if (r.swLoKey >= 0) put("swLoKey", r.swLoKey)
                    if (r.swHiKey >= 0) put("swHiKey", r.swHiKey)
                    if (r.swLast >= 0) put("swLast", r.swLast)
                    if (r.swPrevious >= 0) put("swPrevious", r.swPrevious)
                    if (r.loccNumber in 0..127) {
                        put("loccNumber", r.loccNumber)
                        put("loccLo", r.loccLo)
                        put("loccHi", r.loccHi)
                    }
                    if (r.ccCrossfade.isEnabled && r.ccCrossfade.ccNumber in 0..127) {
                        put(
                            "ccCrossfade",
                            JSONObject().apply {
                                put("ccNumber", r.ccCrossfade.ccNumber)
                                put("inLo", r.ccCrossfade.inLo)
                                put("inHi", r.ccCrossfade.inHi)
                                put("outLo", r.ccCrossfade.outLo)
                                put("outHi", r.ccCrossfade.outHi)
                                put("curve", r.ccCrossfade.curve.name)
                            }
                        )
                    }
                    if (r.groupId != 0) put("groupId", r.groupId)
                    if (r.offByGroup != 0) {
                        put("offByGroup", r.offByGroup)
                        put("offMode", r.offMode.name)
                        put("offTimeSec", r.offTimeSec.toDouble())
                    }
                    if (r.polyphonyLimit > 0) put("polyphonyLimit", r.polyphonyLimit)
                    if (r.notePolyphonyLimit > 0) put("notePolyphonyLimit", r.notePolyphonyLimit)
                    if (r.filterType != SamplerFilterType.LP_2P) put("filterType", r.filterType.name)
                    if (r.filterCutoffHz < 19999f) put("filterCutoffHz", r.filterCutoffHz.toDouble())
                    if (r.filterResonanceQ > 0.72f) put("filterResonanceQ", r.filterResonanceQ.toDouble())
                    r.ampEnv?.let { env ->
                        put(
                            "ampEnv",
                            JSONObject().apply {
                                put("delaySec", env.delaySec.toDouble())
                                put("attackSec", env.attackSec.toDouble())
                                put("holdSec", env.holdSec.toDouble())
                                put("decaySec", env.decaySec.toDouble())
                                put("sustainLevel", env.sustainLevel.toDouble())
                                put("releaseSec", env.releaseSec.toDouble())
                            }
                        )
                    }
                    r.vibLfo?.takeIf { it.isActive }?.let { lfo ->
                        put(
                            "vibLfo",
                            JSONObject().apply {
                                put("freqHz", lfo.freqHz.toDouble())
                                put("delaySec", lfo.delaySec.toDouble())
                                put("fadeSec", lfo.fadeSec.toDouble())
                                put("toPitchCents", lfo.toPitchCents.toDouble())
                                put("cc1ToPitchCents", lfo.cc1ToPitchCents.toDouble())
                                put("depthCcNumber", lfo.depthCcNumber)
                            }
                        )
                    }
                }
            )
        }
        root.put("regions", regArr)

        if (masterFxParams.isNotEmpty()) {
            val fxObj = JSONObject()
            for ((k, v) in masterFxParams) fxObj.put(k, v.toDouble())
            root.put("masterFx", fxObj)
        }

        if (initialCcValues.isNotEmpty()) {
            val ccObj = JSONObject()
            for ((cc, v) in initialCcValues) ccObj.put(cc.toString(), v.toDouble())
            root.put("initialCcValues", ccObj)
        }

        if (ccLabels.isNotEmpty()) {
            val lblObj = JSONObject()
            for ((cc, lbl) in ccLabels) lblObj.put(cc.toString(), lbl)
            root.put("ccLabels", lblObj)
        }

        if (keyswitchLabels.isNotEmpty()) {
            val ksObj = JSONObject()
            for ((k, lbl) in keyswitchLabels) ksObj.put(k.toString(), lbl)
            root.put("keyswitchLabels", ksObj)
        }

        return root.toString(2)
    }

    companion object {
        const val ENGINE_JSON_ENTRY = "sampler_engine.json"

        fun fromInstrumentAndParams(
            instrument: SamplerInstrument,
            macroParams: Map<String, Float> = emptyMap(),
            masterFxParams: Map<String, Float> = emptyMap(),
            legatoMode: String = "poly",
            portamentoSec: Float = 0f
        ): SamplerEngineExtension {
            val base = instrument.engineExtension
            fun p(key: String, def: Float): Float = macroParams[key] ?: def

            val groupExts = instrument.groups.map { g ->
                GroupExtension(
                    index = g.index,
                    name = g.name,
                    role = g.role,
                    volumeLinear = g.volumeLinear,
                    pan = g.pan,
                    muted = g.muted,
                    solo = g.solo,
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
                    intervalSemitones = g.intervalSemitones
                )
            }

            val regionExts = instrument.regions.mapIndexed { idx, r ->
                RegionExtension(
                    index = idx,
                    pan = r.pan,
                    ampVelTrack = r.ampVelTrack,
                    triggerMode = r.triggerMode,
                    rtDecayDbPerSec = r.rtDecayDbPerSec,
                    oneShot = r.loopMode == SampleLoopMode.ONE_SHOT,
                    loopMode = r.loopMode,
                    seqLength = r.seqLength,
                    seqPosition = r.seqPosition,
                    swLoKey = r.swLoKey,
                    swHiKey = r.swHiKey,
                    swLast = r.swLast,
                    swPrevious = r.swPrevious,
                    loccNumber = r.loccNumber,
                    loccLo = r.loccLo,
                    loccHi = r.loccHi,
                    ccCrossfade = r.ccCrossfade,
                    groupId = r.groupId,
                    offByGroup = r.offByGroup,
                    offMode = r.offMode,
                    offTimeSec = r.offTimeSec,
                    polyphonyLimit = r.polyphonyLimit,
                    notePolyphonyLimit = r.notePolyphonyLimit,
                    filterType = r.filterType,
                    filterCutoffHz = r.filterCutoffHz,
                    filterResonanceQ = r.filterResonanceQ,
                    ampEnv = r.ampEnv,
                    vibLfo = r.vibLfo.takeIf { it.isActive }
                )
            }

            return SamplerEngineExtension(
                schemaVersion = 1,
                attack = p("attack", base?.attack ?: 0.0f),
                hold = p("hold", base?.hold ?: 0.0f),
                decay = p("decay", base?.decay ?: 0.50f),
                sustain = p("sustain", base?.sustain ?: 1.0f),
                release = p("release", base?.release ?: 0.20f),
                cutoff = p("cutoff", base?.cutoff ?: 1.0f),
                resonance = p("resonance", base?.resonance ?: 0.10f),
                velToFilter = p("vel_to_filter", base?.velToFilter ?: 0.30f),
                filterMode = p("filter_mode", (base?.filterMode ?: 0).toFloat()).toInt().coerceIn(0, 5),
                dynamicsCc1 = p("dynamics_cc1", base?.dynamicsCc1 ?: 0.75f),
                gain = p("gain", base?.gain ?: 1.0f),
                transpose = p("transpose", base?.transpose ?: 0.0f),
                fineTune = p("fine_tune", base?.fineTune ?: 0.0f),
                stereoWidth = p("stereo_width", base?.stereoWidth ?: 1.0f),
                velCurve = p("vel_curve", (base?.velCurve ?: 1).toFloat()).toInt().coerceIn(0, 2),
                legatoMode = base?.legatoMode ?: legatoMode,
                portamentoSec = base?.portamentoSec ?: portamentoSec,
                legatoCrossfadeMs = base?.legatoCrossfadeMs ?: 12.0f,
                vibratoFreqHz = base?.vibratoFreqHz ?: 5.2f,
                vibratoDepthCents = base?.vibratoDepthCents ?: 0.0f,
                vibratoDelaySec = base?.vibratoDelaySec ?: 0.0f,
                vibratoFadeSec = base?.vibratoFadeSec ?: 0.25f,
                vibratoCc = base?.vibratoCc ?: 1,
                groups = groupExts,
                regions = regionExts,
                masterFxParams = if (masterFxParams.isNotEmpty()) masterFxParams else (base?.masterFxParams ?: emptyMap()),
                initialCcValues = instrument.initialCcValues,
                ccLabels = instrument.ccLabels,
                keyswitchLabels = instrument.keyswitchLabels,
                defaultKeyswitchKey = instrument.defaultKeyswitchKey
            )
        }

        fun fromJsonString(raw: String): SamplerEngineExtension? {
            return try {
                val root = JSONObject(raw)
                val ahdsr = root.optJSONObject("ahdsr")
                val filter = root.optJSONObject("svfFilter")
                val global = root.optJSONObject("global")
                val legato = root.optJSONObject("legato")
                val vib = root.optJSONObject("vibratoLfo")

                val groups = ArrayList<GroupExtension>()
                val grpArr = root.optJSONArray("groups")
                if (grpArr != null) {
                    for (i in 0 until grpArr.length()) {
                        val g = grpArr.optJSONObject(i) ?: continue
                        groups.add(
                            GroupExtension(
                                index = g.optInt("index", i),
                                name = g.optString("name", "Group ${i + 1}"),
                                role = parseEnum(g.optString("role"), SamplerGroupRole.SUSTAIN),
                                volumeLinear = g.optDouble("volumeLinear", 1.0).toFloat().coerceIn(0f, 4f),
                                pan = g.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                                muted = g.optBoolean("muted", false),
                                solo = g.optBoolean("solo", false),
                                groupId = g.optInt("groupId", 0),
                                offByGroup = g.optInt("offByGroup", 0),
                                offMode = parseEnum(g.optString("offMode"), OffMode.FAST),
                                offTimeSec = g.optDouble("offTimeSec", 0.004).toFloat().coerceIn(0.002f, 5f),
                                polyphonyLimit = g.optInt("polyphonyLimit", 0).coerceAtLeast(0),
                                notePolyphonyLimit = g.optInt("notePolyphonyLimit", 0).coerceAtLeast(0),
                                keyswitchLo = g.optInt("keyswitchLo", -1),
                                keyswitchHi = g.optInt("keyswitchHi", -1),
                                keyswitchKey = g.optInt("keyswitchKey", -1),
                                roundRobinLength = g.optInt("roundRobinLength", 0).coerceAtLeast(0),
                                roundRobinMode = parseEnum(g.optString("roundRobinMode"), RoundRobinMode.SEQUENTIAL),
                                intervalSemitones = g.optInt("intervalSemitones", 0).coerceIn(-12, 12)
                            )
                        )
                    }
                }

                val regions = ArrayList<RegionExtension>()
                val regArr = root.optJSONArray("regions")
                if (regArr != null) {
                    for (i in 0 until regArr.length()) {
                        val r = regArr.optJSONObject(i) ?: continue
                        val xfObj = r.optJSONObject("ccCrossfade")
                        val ccXf = if (xfObj != null) {
                            CrossfadeRange(
                                inLo = xfObj.optInt("inLo", -1),
                                inHi = xfObj.optInt("inHi", -1),
                                outLo = xfObj.optInt("outLo", -1),
                                outHi = xfObj.optInt("outHi", -1),
                                curve = parseEnum(xfObj.optString("curve"), XfadeCurve.EQUAL_POWER),
                                ccNumber = xfObj.optInt("ccNumber", -1)
                            )
                        } else {
                            CrossfadeRange.NONE
                        }
                        val envObj = r.optJSONObject("ampEnv")
                        val ampEnv = envObj?.let {
                            EnvelopeSpec(
                                delaySec = it.optDouble("delaySec", 0.0).toFloat().coerceIn(0f, 10f),
                                attackSec = it.optDouble("attackSec", 0.002).toFloat().coerceIn(0.001f, 15f),
                                holdSec = it.optDouble("holdSec", 0.0).toFloat().coerceIn(0f, 15f),
                                decaySec = it.optDouble("decaySec", 0.25).toFloat().coerceIn(0.004f, 30f),
                                sustainLevel = it.optDouble("sustainLevel", 1.0).toFloat().coerceIn(0f, 1f),
                                releaseSec = it.optDouble("releaseSec", 0.30).toFloat().coerceIn(0.004f, 20f)
                            )
                        }
                        val lfoObj = r.optJSONObject("vibLfo")
                        val vibLfo = lfoObj?.let {
                            LfoSpec(
                                freqHz = it.optDouble("freqHz", 0.0).toFloat().coerceAtLeast(0f),
                                delaySec = it.optDouble("delaySec", 0.0).toFloat().coerceAtLeast(0f),
                                fadeSec = it.optDouble("fadeSec", 0.0).toFloat().coerceAtLeast(0f),
                                toPitchCents = it.optDouble("toPitchCents", 0.0).toFloat(),
                                cc1ToPitchCents = it.optDouble("cc1ToPitchCents", 0.0).toFloat(),
                                depthCcNumber = it.optInt("depthCcNumber", 1).coerceIn(0, 127)
                            )
                        }
                        val loopModeStr = r.optString("loopMode", "")
                        val loopMode = if (loopModeStr.isNotEmpty()) {
                            parseEnum(loopModeStr, SampleLoopMode.NO_LOOP)
                        } else {
                            null
                        }
                        regions.add(
                            RegionExtension(
                                index = r.optInt("index", i),
                                pan = r.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                                ampVelTrack = r.optDouble("ampVelTrack", 1.0).toFloat().coerceIn(0f, 1f),
                                triggerMode = parseEnum(r.optString("triggerMode"), TriggerMode.ATTACK),
                                rtDecayDbPerSec = r.optDouble("rtDecayDbPerSec", 0.0).toFloat().coerceIn(0f, 96f),
                                oneShot = r.optBoolean("oneShot", false),
                                loopMode = loopMode,
                                seqLength = r.optInt("seqLength", 0).coerceAtLeast(0),
                                seqPosition = r.optInt("seqPosition", 0).coerceAtLeast(0),
                                swLoKey = r.optInt("swLoKey", -1),
                                swHiKey = r.optInt("swHiKey", -1),
                                swLast = r.optInt("swLast", -1),
                                swPrevious = r.optInt("swPrevious", -1),
                                loccNumber = r.optInt("loccNumber", -1),
                                loccLo = r.optInt("loccLo", 0).coerceIn(0, 127),
                                loccHi = r.optInt("loccHi", 127).coerceIn(0, 127),
                                ccCrossfade = ccXf,
                                groupId = r.optInt("groupId", 0),
                                offByGroup = r.optInt("offByGroup", 0),
                                offMode = parseEnum(r.optString("offMode"), OffMode.FAST),
                                offTimeSec = r.optDouble("offTimeSec", 0.004).toFloat().coerceIn(0.002f, 5f),
                                polyphonyLimit = r.optInt("polyphonyLimit", 0).coerceAtLeast(0),
                                notePolyphonyLimit = r.optInt("notePolyphonyLimit", 0).coerceAtLeast(0),
                                filterType = parseEnum(r.optString("filterType"), SamplerFilterType.LP_2P),
                                filterCutoffHz = r.optDouble("filterCutoffHz", 20000.0).toFloat().coerceIn(40f, 20000f),
                                filterResonanceQ = r.optDouble("filterResonanceQ", 0.707).toFloat().coerceIn(0.707f, 12f),
                                ampEnv = ampEnv,
                                vibLfo = vibLfo
                            )
                        )
                    }
                }

                val masterFx = LinkedHashMap<String, Float>()
                root.optJSONObject("masterFx")?.let { fx ->
                    val keys = fx.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        masterFx[k] = fx.optDouble(k, 0.0).toFloat()
                    }
                }

                val initialCc = LinkedHashMap<Int, Float>()
                root.optJSONObject("initialCcValues")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        k.toIntOrNull()?.takeIf { it in 0..127 }?.let { cc ->
                            initialCc[cc] = obj.optDouble(k, 0.0).toFloat().coerceIn(0f, 1f)
                        }
                    }
                }

                val ccLabels = LinkedHashMap<Int, String>()
                root.optJSONObject("ccLabels")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        k.toIntOrNull()?.takeIf { it in 0..127 }?.let { cc ->
                            val lbl = obj.optString(k, "").trim()
                            if (lbl.isNotEmpty()) ccLabels[cc] = lbl
                        }
                    }
                }

                val ksLabels = LinkedHashMap<Int, String>()
                root.optJSONObject("keyswitchLabels")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        k.toIntOrNull()?.takeIf { it in 0..127 }?.let { ks ->
                            val lbl = obj.optString(k, "").trim()
                            if (lbl.isNotEmpty()) ksLabels[ks] = lbl
                        }
                    }
                }

                SamplerEngineExtension(
                    schemaVersion = root.optInt("schemaVersion", 1),
                    attack = ahdsr?.optDouble("attack", 0.0)?.toFloat() ?: 0.0f,
                    hold = ahdsr?.optDouble("hold", 0.0)?.toFloat() ?: 0.0f,
                    decay = ahdsr?.optDouble("decay", 0.50)?.toFloat() ?: 0.50f,
                    sustain = ahdsr?.optDouble("sustain", 1.0)?.toFloat() ?: 1.0f,
                    release = ahdsr?.optDouble("release", 0.20)?.toFloat() ?: 0.20f,
                    cutoff = filter?.optDouble("cutoff", 1.0)?.toFloat() ?: 1.0f,
                    resonance = filter?.optDouble("resonance", 0.10)?.toFloat() ?: 0.10f,
                    velToFilter = filter?.optDouble("velToFilter", 0.30)?.toFloat() ?: 0.30f,
                    filterMode = filter?.optInt("filterMode", 0)?.coerceIn(0, 5) ?: 0,
                    dynamicsCc1 = global?.optDouble("dynamicsCc1", 0.75)?.toFloat() ?: 0.75f,
                    gain = global?.optDouble("gain", 1.0)?.toFloat() ?: 1.0f,
                    transpose = global?.optDouble("transpose", 0.0)?.toFloat() ?: 0.0f,
                    fineTune = global?.optDouble("fineTune", 0.0)?.toFloat() ?: 0.0f,
                    stereoWidth = global?.optDouble("stereoWidth", 1.0)?.toFloat() ?: 1.0f,
                    velCurve = global?.optInt("velCurve", 1)?.coerceIn(0, 2) ?: 1,
                    legatoMode = legato?.optString("mode", "poly") ?: "poly",
                    portamentoSec = legato?.optDouble("portamentoSec", 0.0)?.toFloat() ?: 0.0f,
                    legatoCrossfadeMs = legato?.optDouble("crossfadeMs", 12.0)?.toFloat() ?: 12.0f,
                    vibratoFreqHz = vib?.optDouble("freqHz", 5.2)?.toFloat() ?: 5.2f,
                    vibratoDepthCents = vib?.optDouble("depthCents", 0.0)?.toFloat() ?: 0.0f,
                    vibratoDelaySec = vib?.optDouble("delaySec", 0.0)?.toFloat() ?: 0.0f,
                    vibratoFadeSec = vib?.optDouble("fadeSec", 0.25)?.toFloat() ?: 0.25f,
                    vibratoCc = vib?.optInt("cc", 1)?.coerceIn(0, 127) ?: 1,
                    groups = groups,
                    regions = regions,
                    masterFxParams = masterFx,
                    initialCcValues = initialCc,
                    ccLabels = ccLabels,
                    keyswitchLabels = ksLabels,
                    defaultKeyswitchKey = global?.optInt("defaultKeyswitchKey", -1) ?: -1
                )
            } catch (_: Throwable) {
                null
            }
        }

        private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
            if (raw.isNullOrBlank()) return fallback
            return try {
                enumValueOf<T>(raw.trim())
            } catch (_: IllegalArgumentException) {
                fallback
            }
        }
    }
}

/**
 * Pluggable [SamplerFormatLoader] registering Bitwig / Studio One `.multisample`
 * (and AuraDAW `sampler_engine.json` extensions) into [SamplerFormatRegistry].
 */
object MultisampleFormatLoader : SamplerFormatLoader {
    override val formatTag: String = "MULTISAMPLE"
    override val supportedExtensions: Set<String> = setOf("multisample")

    override fun canHandle(file: File): Boolean =
        file.isFile && file.extension.equals("multisample", ignoreCase = true)

    override fun listPresets(file: File): List<SamplerPresetRef> {
        val meta = MultisampleLoader.readMetadata(file)
        val name = meta?.name?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
        return listOf(SamplerPresetRef(bank = 0, preset = 0, name = name))
    }

    override fun loadInstrument(
        file: File,
        bank: Int,
        preset: Int,
        onProgress: ((Float, String) -> Unit)?
    ): SamplerInstrument? = MultisampleLoader.loadInstrument(file, bank = bank, preset = preset, onProgress = onProgress)
}
