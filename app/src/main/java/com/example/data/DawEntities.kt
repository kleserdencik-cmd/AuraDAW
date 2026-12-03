package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginParamsJson
import com.example.plugins.effects.StudioEffectPlugins

enum class TrackIconType(val key: String, val label: String) {
    SYNTH("synth", "Синт"),
    KEYS("keys", "Клавиши"),
    BASS("bass", "Бас"),
    DRUMS("drums", "Ударные"),
    GUITAR("guitar", "Гитара"),
    STRINGS("strings", "Струнные"),
    MIC("mic", "Вокал/Аудио"),
    FX("fx", "FX/Шина");

    companion object {
        fun fromKey(key: String?): TrackIconType =
            entries.firstOrNull { it.key == key } ?: SYNTH
    }
}

enum class DefaultRegionType(val label: String) {
    MIDI("MIDI"),
    PATTERN("Pattern"),
    AUDIO("Audio"),
    SESSION_PLAYER("Generator");

    companion object {
        fun fromName(name: String?): DefaultRegionType =
            entries.firstOrNull { it.name == name } ?: MIDI
    }
}

enum class FreezeMode(val label: String) {
    SOURCE_ONLY("Source Only"),
    PRE_FADER("Pre Fader");

    companion object {
        fun fromName(name: String?): FreezeMode =
            entries.firstOrNull { it.name == name } ?: PRE_FADER
    }
}

enum class TrackStackType(val label: String) {
    FOLDER("Folder Stack"),
    SUMMING("Summing Stack");

    companion object {
        fun fromName(name: String?): TrackStackType? =
            entries.firstOrNull { it.name == name }
    }
}

enum class AudioChannelFormat(val label: String) {
    MONO("Mono"),
    STEREO("Stereo"),
    LEFT("Left"),
    RIGHT("Right");

    companion object {
        fun fromName(name: String?): AudioChannelFormat =
            entries.firstOrNull { it.name == name } ?: STEREO
    }
}

enum class PitchSourceMode(val label: String) {
    OFF("Off"),
    KEY_SIGNATURE("Key Signature"),
    CHORD_TRACK("Chord Track"),
    REGION_CHORDS("Region Chords");

    companion object {
        fun fromName(name: String?): PitchSourceMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class FadeInStyle(val label: String) {
    FADE_IN("Fade-In"),
    SPEED_UP("Speed Up");

    companion object {
        fun fromName(name: String?): FadeInStyle =
            entries.firstOrNull { it.name == name } ?: FADE_IN
    }
}

enum class FadeOutStyle(val label: String) {
    FADE_OUT("Fade-Out"),
    SLOW_DOWN("Slow Down");

    companion object {
        fun fromName(name: String?): FadeOutStyle =
            entries.firstOrNull { it.name == name } ?: FADE_OUT
    }
}

enum class FadeOutType(val label: String) {
    OUT("Out"),
    CROSSFADE("X (Crossfade)"),
    EQP("EqP (Equal Power)"),
    XS("X S (S-Curve)");

    companion object {
        fun fromName(name: String?): FadeOutType =
            entries.firstOrNull { it.name == name } ?: OUT
    }
}

enum class CellTriggerMode(val label: String) {
    START_STOP("Start/Stop"),
    MOMENTARY("Momentary"),
    RETRIGGER("Retrigger");

    companion object {
        fun fromName(name: String?): CellTriggerMode =
            entries.firstOrNull { it.name == name } ?: START_STOP
    }
}

enum class CellPlayFromMode(val label: String) {
    START("Start"),
    STOP_POSITION("Stop Position"),
    PLAYING_CELL_POS("Playing Cell Pos"),
    PLAYHEAD_POS("Playhead Pos");

    companion object {
        fun fromName(name: String?): CellPlayFromMode =
            entries.firstOrNull { it.name == name } ?: START
    }
}

enum class CellQuantizeStart(val label: String, val beats: Double) {
    GLOBAL("Global", -1.0),
    OFF("Off", 0.0),
    CELL_END("Cell End", -2.0),
    Q_1_16("1/16", 0.25),
    Q_1_8("1/8", 0.5),
    Q_1_4("1/4", 1.0),
    Q_1_2("1/2", 2.0),
    BAR_1("1 Bar", 4.0),
    BAR_2("2 Bars", 8.0),
    BAR_4("4 Bars", 16.0);

    companion object {
        fun fromName(name: String?): CellQuantizeStart =
            entries.firstOrNull { it.name == name } ?: GLOBAL
    }
}

enum class CellQLoopStart(val label: String) {
    OFF("Off"),
    ON("On"),
    ON_PRESERVE_START("On, Preserve Start");

    companion object {
        fun fromName(name: String?): CellQLoopStart =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class CellRecordMode(val label: String) {
    MERGE("Merge"),
    REPLACE("Replace");

    companion object {
        fun fromName(name: String?): CellRecordMode =
            entries.firstOrNull { it.name == name } ?: MERGE
    }
}

enum class CellRecLengthMode(val label: String) {
    CELL_LENGTH("Cell Length"),
    AUTO_BARS("Auto (Bars)"),
    AUTO_BEATS("Auto (Beats)");

    companion object {
        fun fromName(name: String?): CellRecLengthMode =
            entries.firstOrNull { it.name == name } ?: CELL_LENGTH
    }
}

enum class CellAtRecEndMode(val label: String) {
    PLAY_CELL("Play Cell"),
    CONTINUE_RECORDING("Continue Recording");

    companion object {
        fun fromName(name: String?): CellAtRecEndMode =
            entries.firstOrNull { it.name == name } ?: PLAY_CELL
    }
}

enum class EffectCategory(val label: String) {
    EQ_DYNAMICS("EQ & Dynamics"),
    DELAY_REVERB("Delay & Reverb"),
    FILTER_MOD("Filter & Mod"),
    DRIVE_AMPS("Drive & Amp")
}

/**
 * Curated "Golden Ten" studio effects (+ Noise Gate for microphone audio recording).
 */
enum class EffectType(
    val displayName: String,
    val shortLabel: String,
    val param1Label: String,
    val param2Label: String,
    val param3Label: String,
    val defaultP1: Float,
    val defaultP2: Float,
    val defaultP3: Float,
    val category: EffectCategory = EffectCategory.DELAY_REVERB
) {
    // 1–3 (+ Noise Gate): EQ & Dynamics
    EQ_3BAND("Channel EQ", "CHEQ", "Low", "Mid", "High", 0.50f, 0.50f, 0.50f, EffectCategory.EQ_DYNAMICS),
    COMPRESSOR("Compressor", "CMP", "Thresh", "Ratio", "Makeup", 0.55f, 0.45f, 0.35f, EffectCategory.EQ_DYNAMICS),
    LIMITER("Limiter", "LIM", "Gain", "Ceiling", "Release", 0.30f, 0.95f, 0.35f, EffectCategory.EQ_DYNAMICS),
    NOISE_GATE("Noise Gate", "GATE", "Thresh", "Reduction", "Release", 0.28f, 0.80f, 0.35f, EffectCategory.EQ_DYNAMICS),

    // 4–5: Delay & Reverb
    REVERB("Studio Reverb", "REV", "Room", "Damp", "Mix", 0.62f, 0.45f, 0.26f, EffectCategory.DELAY_REVERB),
    TAPE_DELAY("Stereo / Tape Delay", "DLY", "Time", "Feedback", "Wet", 0.42f, 0.48f, 0.32f, EffectCategory.DELAY_REVERB),

    // 6–7: Filter & Modulation
    MODULATION("Modulation FX", "MOD", "Rate", "Depth", "Mix", 0.32f, 0.55f, 0.45f, EffectCategory.FILTER_MOD),
    AUTO_FILTER("AutoFilter", "AFLT", "Cutoff", "Reso", "Mod", 0.65f, 0.30f, 0.40f, EffectCategory.FILTER_MOD),

    // 8–10: Drive, Lo-Fi & Compact Amp
    CHROMA_GLOW("ChromaGlow / Overdrive", "GLOW", "Mode", "Drive", "Mix", 0.0f, 0.45f, 0.65f, EffectCategory.DRIVE_AMPS),
    BITCRUSHER("Bitcrusher", "CRUSH", "Bits", "Downsmp", "Mix", 0.35f, 0.25f, 0.50f, EffectCategory.DRIVE_AMPS),
    AMP_SIM("Compact Amp Sim", "AMP", "Gain", "Tone", "Master", 0.50f, 0.55f, 0.72f, EffectCategory.DRIVE_AMPS);

    companion object {
        fun fromName(name: String): EffectType {
            entries.firstOrNull { it.name == name }?.let { return it }
            return when (name) {
                "DELAY" -> TAPE_DELAY
                "CHORUS", "BEAT_BREAKER" -> MODULATION
                "OVERDRIVE" -> CHROMA_GLOW
                "AMP_DESIGNER", "BASS_AMP_DESIGNER", "STOMPBOX" -> AMP_SIM
                else -> EQ_3BAND
            }
        }
    }
}

val MUSICAL_KEY_ROOTS = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bpm: Double = 120.0,
    val timeSigNumerator: Int = 4,
    val timeSigDenominator: Int = 4,
    val keyRoot: Int = 9,
    val keyIsMinor: Boolean = true,
    val sampleRate: Int = 44100,
    val projectEndBars: Int = 32,
    val loopStartBeat: Double = 0.0,
    val loopEndBeat: Double = 16.0,
    val isLoopEnabled: Boolean = true,
    val isMetronomeEnabled: Boolean = false,
    val masterVolume: Float = 0.85f,
    val updatedAt: Long = System.currentTimeMillis(),
    val outputFxJson: String = "[]",
    val globalKeySigsJson: String = "[]",
    val globalTempoJson: String = "[]"
) {
    val keySignatureLabel: String
        get() = "${MUSICAL_KEY_ROOTS[keyRoot.coerceIn(0, 11)]} ${if (keyIsMinor) "min" else "maj"}"
}

@Entity(
    tableName = "tracks",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val orderIndex: Int,
    val name: String,
    val colorIndex: Int,
    val instrumentPluginId: String = AuraPluginIds.INIT_SYNTH,
    val instrumentParamsJson: String = "{}",
    val instrumentLibraryPath: String? = null,
    val instrumentPresetId: String? = null,
    val volume: Float = 0.78f,
    val pan: Float = 0f,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    val iconKey: String = TrackIconType.SYNTH.key,
    val defaultRegionType: String = DefaultRegionType.MIDI.name,
    val isEnabled: Boolean = true,
    val isFrozen: Boolean = false,
    val freezeMode: String = FreezeMode.PRE_FADER.name,
    val frozenAudioPath: String? = null,
    val isRecordArmed: Boolean = false,
    val isInputMonitoring: Boolean = false,
    val transpose: Int = 0,
    val velocityOffset: Int = 0,
    val keyLimitLow: Int = 0,
    val keyLimitHigh: Int = 127,
    val delayMs: Float = 0f,
    val noTranspose: Boolean = false,
    val noReset: Boolean = false,
    val stackParentId: Long? = null,
    val stackType: String? = null,
    val isStackCollapsed: Boolean = false,
    val isSoloSafe: Boolean = false,
    val audioInputChannel: String = "INPUT_1_2",
    val audioChannelFormat: String = AudioChannelFormat.STEREO.name,
    val audioOutputTarget: String = "STEREO_OUT",
    val midiInPort: String = "ALL",
    val midiInChannel: Int = 0,
    val panMode: String = PanMode.BALANCE.name,
    val stereoPanSpread: Float = 1.0f,
    val outputBusIndex: Int = 0,
    val automationMode: String = AutomationMode.READ.name,
    val automationTarget: String = AutomationTarget.TRACK.name,
    val visibleAutomationParam: String = AutomationParams.VOLUME,
    val midiFxJson: String = "[]",
    val midiFxConfigJson: String? = null,
    val orbitConfigJson: String? = null,
    val sendsJson: String = "[]",
    val stepTrackTemplateJson: String = "",
    val isAuxTrack: Boolean = false,
    val auxBusIndex: Int = 0
) {
    fun instrumentDescriptor(): AuraPluginDescriptor =
        AuraPluginRegistry.getInstrumentDescriptor(instrumentPluginId)

    fun instrumentParamsMap(): Map<String, Float> =
        PluginParamsJson.mergedWithDefaults(instrumentDescriptor(), instrumentParamsJson)

    fun instrumentParam(paramId: String): Float {
        val desc = instrumentDescriptor()
        val parsed = PluginParamsJson.parse(instrumentParamsJson)
        return parsed[paramId] ?: desc.parameters.firstOrNull { it.id == paramId }?.defaultValue ?: 0.5f
    }

    fun withInstrumentParam(paramId: String, value: Float): TrackEntity {
        val desc = instrumentDescriptor()
        val spec = desc.parameters.firstOrNull { it.id == paramId }
        val clamped = if (spec != null) value.coerceIn(spec.min, spec.max) else value
        val updated = instrumentParamsMap().toMutableMap().apply { put(paramId, clamped) }
        val keepPreset = instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER ||
            ((instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_DX ||
                instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_ALCHEMY ||
                instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SLICE) &&
                !instrumentLibraryPath.isNullOrBlank())
        return copy(
            instrumentParamsJson = PluginParamsJson.serialize(updated),
            instrumentPresetId = if (keepPreset) instrumentPresetId else null
        )
    }

    fun withInstrumentParams(newParams: Map<String, Float>): TrackEntity {
        val desc = instrumentDescriptor()
        val specById = desc.parameters.associateBy { it.id }
        val updated = instrumentParamsMap().toMutableMap()
        for ((k, v) in newParams) {
            if (!v.isFinite()) continue
            val spec = specById[k]
            updated[k] = if (spec != null) v.coerceIn(spec.min, spec.max) else v
        }
        val keepPreset = instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER ||
            ((instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_DX ||
                instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_ALCHEMY ||
                instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SLICE) &&
                !instrumentLibraryPath.isNullOrBlank())
        return copy(
            instrumentParamsJson = PluginParamsJson.serialize(updated),
            instrumentPresetId = if (keepPreset) instrumentPresetId else null
        )
    }

    val isDrumTrack: Boolean get() = AuraPluginRegistry.isDrumInstrument(instrumentPluginId)
    val instrumentDisplayName: String get() = instrumentDescriptor().name
    val instrumentShortLabel: String get() = instrumentDescriptor().badge
    val iconType: TrackIconType get() = TrackIconType.fromKey(iconKey)
    val regionType: DefaultRegionType get() = DefaultRegionType.fromName(defaultRegionType)
    val freezeModeEnum: FreezeMode get() = FreezeMode.fromName(freezeMode)
    val stackTypeEnum: TrackStackType? get() = TrackStackType.fromName(stackType)
    val isStackMaster: Boolean get() = stackType != null
    val isAudioTrack: Boolean get() = regionType == DefaultRegionType.AUDIO
    val channelFormatEnum: AudioChannelFormat get() = AudioChannelFormat.fromName(audioChannelFormat)
    val panModeEnum: PanMode get() = PanMode.fromName(panMode)
    val automationModeEnum: AutomationMode get() = AutomationMode.fromName(automationMode)
    val automationTargetEnum: AutomationTarget get() = AutomationTarget.fromName(automationTarget)
}

@Entity(
    tableName = "midi_clips",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId")]
)
data class MidiClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val name: String,
    val startBeat: Double,
    val lengthBeats: Double,
    val regionType: String = DefaultRegionType.MIDI.name,
    val colorIndex: Int? = null,
    val isMuted: Boolean = false,
    val isLooped: Boolean = false,
    val loopTotalBeats: Double = 0.0,
    val isPositionLocked: Boolean = false,
    val audioFilePath: String? = null,
    val gainDb: Float = 0f,
    val transpose: Int = 0,
    val fineTuneCents: Int = 0,
    val velocityOffset: Int = 0,
    val delayTicks: Int = 0,
    val isReversed: Boolean = false,
    val playbackSpeed: Float = 1f,
    val pitchSource: String = PitchSourceMode.OFF.name,
    val followTempo: Boolean = true,
    val dynamicsPercent: Int = 100,
    val gateTimePercent: Int = 100,
    val clipLengthCut: Boolean = false,
    val quantizeGrid: String = "OFF",
    val qSwing: Int = 50,
    val qStrength: Int = 100,
    val fadeInMs: Int = 0,
    val fadeInCurve: Int = 0,
    val fadeInStyle: String = FadeInStyle.FADE_IN.name,
    val fadeOutMs: Int = 0,
    val fadeOutCurve: Int = 0,
    val fadeOutStyle: String = FadeOutStyle.FADE_OUT.name,
    val fadeOutType: String = FadeOutType.OUT.name,
    val regionChordsJson: String = "",
    val sessionPlayerJson: String = "",
    val patternJson: String = "",
    val regionAutomationJson: String = "",
    val tunedAudioPath: String? = null,
    val pitchEditsJson: String? = null
) {
    val effectiveAudioFilePath: String?
        get() = tunedAudioPath?.takeIf { it.isNotBlank() } ?: audioFilePath
    val hasVocalPitchEdits: Boolean
        get() = !tunedAudioPath.isNullOrBlank()
    val regionTypeEnum: DefaultRegionType get() = DefaultRegionType.fromName(regionType)
    val pitchSourceEnum: PitchSourceMode get() = PitchSourceMode.fromName(pitchSource)
    val fadeInStyleEnum: FadeInStyle get() = FadeInStyle.fromName(fadeInStyle)
    val fadeOutStyleEnum: FadeOutStyle get() = FadeOutStyle.fromName(fadeOutStyle)
    val fadeOutTypeEnum: FadeOutType get() = FadeOutType.fromName(fadeOutType)
    val effectiveEndBeat: Double
        get() = if (isLooped && loopTotalBeats > lengthBeats) startBeat + loopTotalBeats else startBeat + lengthBeats
}

@Entity(
    tableName = "midi_notes",
    foreignKeys = [
        ForeignKey(
            entity = MidiClipEntity::class,
            parentColumns = ["id"],
            childColumns = ["clipId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("clipId")]
)
data class MidiNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clipId: Long,
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int = 100,
    val isMuted: Boolean = false,
    val isPositionLocked: Boolean = false,
    val midiChannel: Int = 1,
    val pitchCurveJson: String? = null
)

@Entity(
    tableName = "track_effects",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId")]
)
data class TrackEffectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val slotIndex: Int,
    val pluginId: String = AuraPluginIds.CHANNEL_EQ,
    val isBypassed: Boolean = false,
    val paramsJson: String = "{}",
    val sideChainSourceTrackId: Long? = null,
    val sideChainSourceBus: Int = 0,
    val presetName: String = "Default"
) {
    val isEnabled: Boolean get() = !isBypassed
    val type: EffectType get() = StudioEffectPlugins.effectTypeForPluginId(pluginId)
    fun descriptor(): AuraPluginDescriptor = AuraPluginRegistry.getEffectDescriptor(pluginId)
    fun paramsMap(): Map<String, Float> = PluginParamsJson.mergedWithDefaults(descriptor(), paramsJson)

    fun paramValue(paramId: String): Float {
        val desc = descriptor()
        val parsed = PluginParamsJson.parse(paramsJson)
        return parsed[paramId] ?: desc.parameters.firstOrNull { it.id == paramId }?.defaultValue ?: 0.5f
    }

    val param1: Float get() = descriptor().parameters.getOrNull(0)?.let { paramValue(it.id) } ?: type.defaultP1
    val param2: Float get() = descriptor().parameters.getOrNull(1)?.let { paramValue(it.id) } ?: type.defaultP2
    val param3: Float get() = descriptor().parameters.getOrNull(2)?.let { paramValue(it.id) } ?: type.defaultP3

    fun withParam(paramId: String, value: Float): TrackEffectEntity {
        val desc = descriptor()
        val spec = desc.parameters.firstOrNull { it.id == paramId }
        val clamped = if (spec != null) value.coerceIn(spec.min, spec.max) else value
        val updated = paramsMap().toMutableMap().apply { put(paramId, clamped) }
        return copy(paramsJson = PluginParamsJson.serialize(updated), presetName = "Custom")
    }

    fun withParams(values: Map<String, Float>, newPresetName: String? = null): TrackEffectEntity {
        val updated = paramsMap().toMutableMap().apply { putAll(values) }
        return copy(
            paramsJson = PluginParamsJson.serialize(updated),
            presetName = newPresetName ?: presetName
        )
    }
}

@Entity(tableName = "custom_patches")
data class CustomPatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String = "Мои патчи",
    val instrumentPluginId: String = AuraPluginIds.INIT_SYNTH,
    val instrumentParamsJson: String = "{}",
    val instrumentLibraryPath: String? = null,
    val instrumentPresetId: String? = null,
    val effectsSpec: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "browser_favorites")
data class BrowserFavoriteEntity(
    @PrimaryKey val itemId: String,
    val itemType: String,
    val isFavorite: Boolean = false,
    val lastUsedAt: Long = 0L
)

@Entity(tableName = "sample_folders")
data class SampleFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val treeUri: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chord_items",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class ChordItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val startBeat: Double,
    val lengthBeats: Double = 4.0,
    val rootPitch: Int = 0,
    val quality: String = "Maj",
    val extensions: String = "",
    val bassPitch: Int? = null,
    val scaleName: String = "Auto",
    val groupId: Long? = null,
    val colorIndex: Int = 0,
    val loopTotalBeats: Double = 0.0
) {
    val displaySymbol: String
        get() {
            val root = MUSICAL_KEY_ROOTS[rootPitch.coerceIn(0, 11)]
            val qual = when (quality) {
                "Maj" -> ""
                "Min" -> "m"
                else -> quality.lowercase()
            }
            val exts = extensions.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val extStr = when {
                exts.isEmpty() -> ""
                exts.size == 1 && exts[0] in listOf("6", "7", "maj7", "9", "11", "13") -> exts[0]
                else -> "(${exts.joinToString(",")})"
            }
            val bass = bassPitch?.let { "/${MUSICAL_KEY_ROOTS[it.coerceIn(0, 11)]}" } ?: ""
            return "$root$qual$extStr$bass"
        }
}

@Entity(
    tableName = "live_loop_cells",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId"), Index("projectId")]
)
data class LiveLoopCellEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val trackId: Long,
    val sceneIndex: Int,
    val name: String,
    val regionType: String = DefaultRegionType.MIDI.name,
    val colorIndex: Int? = null,
    val isMuted: Boolean = false,
    val isLooped: Boolean = true,
    val gainDb: Float = 0f,
    val transpose: Int = 0,
    val fineTuneCents: Int = 0,
    val isReversed: Boolean = false,
    val triggerMode: String = CellTriggerMode.START_STOP.name,
    val quantizeStart: String = CellQuantizeStart.GLOBAL.name,
    val quantizeLoopStart: String = CellQLoopStart.OFF.name,
    val playFrom: String = CellPlayFromMode.START.name,
    val startOffsetBeats: Double = 0.0,
    val loopStartBeats: Double = 0.0,
    val loopLengthBeats: Double = 4.0,
    val cellLengthBeats: Double = 4.0,
    val recordMode: String = CellRecordMode.MERGE.name,
    val recLengthMode: String = CellRecLengthMode.CELL_LENGTH.name,
    val atRecEndMode: String = CellAtRecEndMode.PLAY_CELL.name,
    val audioFilePath: String? = null,
    val notesSpec: String = "",
    val playbackSpeed: Float = 1f,
    val patternJson: String = "",
    val sessionPlayerJson: String = "",
    val cellAutomationJson: String = ""
) {
    val regionTypeEnum: DefaultRegionType get() = DefaultRegionType.fromName(regionType)
    val triggerModeEnum: CellTriggerMode get() = CellTriggerMode.fromName(triggerMode)
    val qStartEnum: CellQuantizeStart get() = CellQuantizeStart.fromName(quantizeStart)
    val qLoopStartEnum: CellQLoopStart get() = CellQLoopStart.fromName(quantizeLoopStart)
    val playFromEnum: CellPlayFromMode get() = CellPlayFromMode.fromName(playFrom)
    val recordModeEnum: CellRecordMode get() = CellRecordMode.fromName(recordMode)
    val recLengthEnum: CellRecLengthMode get() = CellRecLengthMode.fromName(recLengthMode)
    val atRecEndEnum: CellAtRecEndMode get() = CellAtRecEndMode.fromName(atRecEndMode)
}

@Entity(
    tableName = "live_loop_scenes",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class LiveLoopSceneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val sceneIndex: Int,
    val name: String,
    val quantizeStart: String = CellQuantizeStart.GLOBAL.name,
    val triggerMode: String = CellTriggerMode.START_STOP.name
) {
    val triggerModeEnum: CellTriggerMode get() = CellTriggerMode.fromName(triggerMode)
    val qStartEnum: CellQuantizeStart get() = CellQuantizeStart.fromName(quantizeStart)
}

data class ClipWithNotes(
    val clip: MidiClipEntity,
    val notes: List<MidiNoteEntity>
)

data class TrackWithDetails(
    val track: TrackEntity,
    val clips: List<ClipWithNotes>,
    val effects: List<TrackEffectEntity>
)

data class ProjectSnapshot(
    val project: ProjectEntity,
    val tracks: List<TrackWithDetails>,
    val chords: List<ChordItemEntity> = emptyList(),
    val liveLoopCells: List<LiveLoopCellEntity> = emptyList(),
    val liveLoopScenes: List<LiveLoopSceneEntity> = emptyList(),
    val automationLanes: List<TrackAutomationLaneEntity> = emptyList(),
    val auxBuses: List<AuxBusEntity> = emptyList(),
    val markers: List<GlobalMarkerEntity> = emptyList(),
    val timeSignatures: List<GlobalTimeSignatureEntity> = emptyList()
)
