package com.example.plugins.chords

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure Kotlin models, compact per-track JSON serialization (`TrackEntity.midiFxConfigJson`),
 * and UI state (`AuraChordsState`, kept outside `StudioUiState` to avoid constructor bloat).
 */

enum class ChordBankCategory(val labelRu: String, val iconEmoji: String) {
    NOIR_CINEMA("Нуар и Кино", "🕵️"),
    JAZZ_NEOSOUL("Джаз и Нео-Соул", "🎷"),
    CLASSICAL_MELODY("Классика и Мелодия", "🎹"),
    MODERN_TRENDS("Современные / TikTok 2026", "🔥")
}

data class ChordPadSpec(
    val id: String,
    val label: String,
    val rootPitchClass: Int, // 0..11 (C..B)
    val intervals: List<Int>, // semitone offsets relative to rootPitchClass (e.g. [0, 3, 7, 10, 14] for m9)
    val bassPitchClass: Int? = null, // optional slash bass (0..11)
    val qualityTag: String = "" // e.g., "m9", "maj7#11", "7alt"
) {
    fun transpose(deltaSemitones: Int): ChordPadSpec {
        val d = ((deltaSemitones % 12) + 12) % 12
        if (d == 0) return this
        val newRoot = (rootPitchClass + d) % 12
        val newBass = bassPitchClass?.let { (it + d) % 12 }
        val newLabel = buildChordSymbol(newRoot, qualityTag, newBass)
        return copy(
            label = newLabel,
            rootPitchClass = newRoot,
            bassPitchClass = newBass
        )
    }

    companion object {
        val NOTE_NAMES_FLAT = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        val NOTE_NAMES_SHARP = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

        fun noteName(pc: Int): String = NOTE_NAMES_SHARP[((pc % 12) + 12) % 12]

        fun buildChordSymbol(rootPc: Int, qualityTag: String, bassPc: Int? = null): String {
            val root = noteName(rootPc)
            val bass = if (bassPc != null && ((bassPc - rootPc + 12) % 12) != 0) "/${noteName(bassPc)}" else ""
            return "$root$qualityTag$bass"
        }
    }
}

data class ChordBankDefinition(
    val id: String,
    val name: String,
    val category: ChordBankCategory,
    val defaultRoot: Int,
    val defaultScaleId: String,
    val chords: List<ChordPadSpec>
)

enum class VoiceLeadingMode(val labelRu: String, val shortLabel: String) {
    OFF("Выкл", "Выкл"),
    SMOOTH("Плавный", "Плавн."),
    TIGHT("Тесный", "Тесн.");

    companion object {
        fun fromName(name: String?): VoiceLeadingMode =
            entries.firstOrNull { it.name == name } ?: SMOOTH
    }
}

enum class VoicingStyle(val labelRu: String) {
    NORMAL("Normal"),
    OPEN("Open"),
    DROP_2("Drop 2"),
    DROP_3("Drop 3"),
    OCTAVE_BASS("Oct Bass");

    companion object {
        fun fromName(name: String?): VoicingStyle =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

enum class ArpGridRate(val label: String, val stepBeats: Double) {
    Q_1_4("1/4", 1.0),
    Q_1_8("1/8", 0.5),
    Q_1_16("1/16", 0.25),
    Q_1_8T("1/8T", 1.0 / 3.0),
    Q_1_16T("1/16T", 1.0 / 6.0);

    companion object {
        fun fromName(name: String?): ArpGridRate =
            entries.firstOrNull { it.name == name } ?: Q_1_16
    }
}

enum class ArpNoteSelector(val index: Int, val label: String) {
    N1(0, "1"),
    N2(1, "2"),
    N3(2, "3"),
    N4(3, "4"),
    N5(4, "5"),
    ALL(-1, "ALL"),
    RND(-2, "RND");

    companion object {
        fun fromName(name: String?): ArpNoteSelector =
            entries.firstOrNull { it.name == name } ?: N1
    }
}

data class ArpStepSpec(
    val enabled: Boolean = true,
    val noteSelector: ArpNoteSelector = ArpNoteSelector.N1,
    val octaveOffset: Int = 0, // -1, 0, +1
    val tie: Boolean = false,
    val velocity: Int = 102 // 1..127
)

data class ArpMotionPreset(
    val id: String,
    val name: String,
    val length: Int,
    val rate: ArpGridRate,
    val swing: Float,
    val gate: Float,
    val steps: List<ArpStepSpec>
)

data class ProgressionSlot(
    val id: String,
    val chord: ChordPadSpec,
    val lengthBeats: Double = 4.0 // 2.0 (1/2 bar), 4.0 (1 bar), 8.0 (2 bars)
) {
    val lengthLabel: String
        get() = when {
            lengthBeats <= 2.1 -> "1/2"
            lengthBeats <= 4.1 -> "1т"
            else -> "2т"
        }

    fun cycleLength(): ProgressionSlot {
        val next = when {
            lengthBeats <= 2.1 -> 4.0
            lengthBeats <= 4.1 -> 8.0
            else -> 2.0
        }
        return copy(lengthBeats = next)
    }
}

enum class BassLineStyle(val labelRu: String, val subtitleRu: String) {
    LONG_SUB("Длинный Sub", "Целые ноты с глубокой опорой"),
    PULSE_8("Пульс 1/8", "Энергичный драйв восьмыми"),
    WALKING_JAZZ("Джаз-шагающий", "Четверти с проходящими тонами"),
    HOUSE_BOUNCE("Хаус-отскок", "Синкопированный грув с октавой")
}

/**
 * Compact per-track MIDI FX configuration stored in `TrackEntity.midiFxConfigJson`.
 */
data class AuraChordsTrackConfig(
    val enabled: Boolean = false,
    val chordTriggerEnabled: Boolean = false, // Live/Playback single-key chord trigger
    val arpEnabled: Boolean = false,
    val latchEnabled: Boolean = false,
    val bankId: String = "rainy_alley_noir",
    val transposeRoot: Int = 0, // 0..11 (C..B)
    val scaleId: String = "natural_minor",
    val voiceLeading: VoiceLeadingMode = VoiceLeadingMode.SMOOTH,
    val voicing: VoicingStyle = VoicingStyle.NORMAL,
    val strumMs: Float = 12f, // 0..45 ms
    val humanize: Float = 0.16f, // 0..1
    val arpMotionId: String = "classic_up_16",
    val arpLength: Int = 8, // 4..16
    val arpRate: ArpGridRate = ArpGridRate.Q_1_16,
    val arpSwing: Float = 0f, // 0..0.60
    val arpGate: Float = 0.72f, // 0.15..1.0
    val arpSteps: List<ArpStepSpec> = AuraArpMotionCatalog.defaultSteps(),
    val customBankName: String? = null,
    val customChords: List<ChordPadSpec> = emptyList(),
    val progression: List<ProgressionSlot> = emptyList()
) {
    val activeStatusBadge: String
        get() = when {
            !enabled -> "OFF"
            chordTriggerEnabled && arpEnabled -> "CHORD+ARP"
            arpEnabled -> "ARP"
            chordTriggerEnabled -> "CHORD"
            else -> "READY"
        }

    fun resolvedPads(): List<ChordPadSpec> {
        if (bankId == CUSTOM_MIDI_BANK_ID && customChords.isNotEmpty()) {
            val delta = transposeRoot % 12
            return if (delta == 0) customChords else customChords.map { it.transpose(delta) }
        }
        val bank = AuraChordBankCatalog.findById(bankId)
        val delta = ((transposeRoot - bank.defaultRoot) % 12 + 12) % 12
        return if (delta == 0) bank.chords else bank.chords.map { it.transpose(delta) }
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("en", enabled)
        obj.put("ct", chordTriggerEnabled)
        obj.put("arp", arpEnabled)
        obj.put("lat", latchEnabled)
        obj.put("bk", bankId)
        obj.put("tr", transposeRoot)
        obj.put("sc", scaleId)
        obj.put("vl", voiceLeading.name)
        obj.put("vc", voicing.name)
        obj.put("str", strumMs.toDouble())
        obj.put("hum", humanize.toDouble())
        obj.put("am", arpMotionId)
        obj.put("al", arpLength)
        obj.put("ar", arpRate.name)
        obj.put("asw", arpSwing.toDouble())
        obj.put("agt", arpGate.toDouble())

        val stepsArr = JSONArray()
        arpSteps.take(16).forEach { st ->
            val sObj = JSONObject()
            sObj.put("e", st.enabled)
            sObj.put("n", st.noteSelector.name)
            sObj.put("o", st.octaveOffset)
            sObj.put("t", st.tie)
            sObj.put("v", st.velocity)
            stepsArr.put(sObj)
        }
        obj.put("st", stepsArr)

        if (!customBankName.isNullOrBlank() && customChords.isNotEmpty()) {
            obj.put("cbn", customBankName)
            obj.put("cbc", encodeChordList(customChords))
        }
        if (progression.isNotEmpty()) {
            val progArr = JSONArray()
            progression.take(8).forEach { slot ->
                val pObj = JSONObject()
                pObj.put("id", slot.id)
                pObj.put("len", slot.lengthBeats)
                pObj.put("c", encodeChord(slot.chord))
                progArr.put(pObj)
            }
            obj.put("pr", progArr)
        }
        return obj.toString()
    }

    companion object {
        const val CUSTOM_MIDI_BANK_ID = "custom_midi_import"

        fun fromJson(json: String?): AuraChordsTrackConfig {
            if (json.isNullOrBlank()) return AuraChordsTrackConfig()
            return try {
                val obj = JSONObject(json)
                val defaultSteps = AuraArpMotionCatalog.defaultSteps()
                val stepsArr = obj.optJSONArray("st")
                val parsedSteps = if (stepsArr != null && stepsArr.length() > 0) {
                    List(16) { idx ->
                        val sObj = stepsArr.optJSONObject(idx)
                        if (sObj != null) {
                            ArpStepSpec(
                                enabled = sObj.optBoolean("e", true),
                                noteSelector = ArpNoteSelector.fromName(sObj.optString("n")),
                                octaveOffset = sObj.optInt("o", 0).coerceIn(-1, 1),
                                tie = sObj.optBoolean("t", false),
                                velocity = sObj.optInt("v", 100).coerceIn(1, 127)
                            )
                        } else defaultSteps[idx]
                    }
                } else defaultSteps

                val customChords = obj.optJSONArray("cbc")?.let { decodeChordList(it) }.orEmpty()
                val progArr = obj.optJSONArray("pr")
                val prog = buildList {
                    if (progArr != null) {
                        for (i in 0 until progArr.length()) {
                            val pObj = progArr.optJSONObject(i) ?: continue
                            val cObj = pObj.optJSONObject("c") ?: continue
                            val chord = decodeChord(cObj) ?: continue
                            add(
                                ProgressionSlot(
                                    id = pObj.optString("id", "slot_$i"),
                                    chord = chord,
                                    lengthBeats = pObj.optDouble("len", 4.0).coerceIn(2.0, 8.0)
                                )
                            )
                        }
                    }
                }

                AuraChordsTrackConfig(
                    enabled = obj.optBoolean("en", false),
                    chordTriggerEnabled = obj.optBoolean("ct", false),
                    arpEnabled = obj.optBoolean("arp", false),
                    latchEnabled = obj.optBoolean("lat", false),
                    bankId = obj.optString("bk", "rainy_alley_noir"),
                    transposeRoot = obj.optInt("tr", 0).coerceIn(0, 11),
                    scaleId = obj.optString("sc", "natural_minor"),
                    voiceLeading = VoiceLeadingMode.fromName(obj.optString("vl")),
                    voicing = VoicingStyle.fromName(obj.optString("vc")),
                    strumMs = obj.optDouble("str", 12.0).toFloat().coerceIn(0f, 45f),
                    humanize = obj.optDouble("hum", 0.16).toFloat().coerceIn(0f, 1f),
                    arpMotionId = obj.optString("am", "classic_up_16"),
                    arpLength = obj.optInt("al", 8).coerceIn(4, 16),
                    arpRate = ArpGridRate.fromName(obj.optString("ar")),
                    arpSwing = obj.optDouble("asw", 0.0).toFloat().coerceIn(0f, 0.60f),
                    arpGate = obj.optDouble("agt", 0.72).toFloat().coerceIn(0.15f, 1.0f),
                    arpSteps = parsedSteps,
                    customBankName = obj.optString("cbn").takeIf { it.isNotBlank() },
                    customChords = customChords,
                    progression = prog
                )
            } catch (_: Exception) {
                AuraChordsTrackConfig()
            }
        }

        private fun encodeChord(c: ChordPadSpec): JSONObject {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("l", c.label)
            o.put("r", c.rootPitchClass)
            o.put("q", c.qualityTag)
            if (c.bassPitchClass != null) o.put("b", c.bassPitchClass)
            val iv = JSONArray()
            c.intervals.forEach { iv.put(it) }
            o.put("iv", iv)
            return o
        }

        private fun decodeChord(o: JSONObject): ChordPadSpec? {
            val ivArr = o.optJSONArray("iv") ?: return null
            val intervals = buildList {
                for (i in 0 until ivArr.length()) add(ivArr.optInt(i, 0))
            }.ifEmpty { listOf(0, 4, 7) }
            return ChordPadSpec(
                id = o.optString("id", "c_${o.optInt("r")}"),
                label = o.optString("l", "C"),
                rootPitchClass = o.optInt("r", 0).coerceIn(0, 11),
                intervals = intervals,
                bassPitchClass = if (o.has("b")) o.optInt("b").coerceIn(0, 11) else null,
                qualityTag = o.optString("q", "")
            )
        }

        private fun encodeChordList(list: List<ChordPadSpec>): JSONArray {
            val arr = JSONArray()
            list.forEach { arr.put(encodeChord(it)) }
            return arr
        }

        private fun decodeChordList(arr: JSONArray): List<ChordPadSpec> = buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { decodeChord(it) }?.let { add(it) }
            }
        }
    }
}

/**
 * Compact standalone UI state for AuraChords (kept outside StudioUiState!).
 */
data class AuraChordsState(
    val trackId: Long? = null,
    val activeTab: Int = 0, // 0 = Аккорды, 1 = Арпеджиатор
    val config: AuraChordsTrackConfig = AuraChordsTrackConfig(),
    val activePadIndex: Int? = null,
    val latchedPadIndex: Int? = null,
    val lastSelectedChord: ChordPadSpec? = null,
    val lastVoicedPitches: List<Int> = emptyList(),
    val playingArpStep: Int = -1,
    val isPreviewingProgression: Boolean = false,
    val previewingSlotIndex: Int = -1,
    val showSuggestPopover: Boolean = false,
    val showBassGeneratorDialog: Boolean = false,
    val showDisableMidiFxPrompt: Boolean = false,
    val statusBanner: String? = null
)
