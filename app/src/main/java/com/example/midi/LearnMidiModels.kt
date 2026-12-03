package com.example.midi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Clean App Settings & Simple Learn MIDI Controller Mapping models.
 * (Removed Apple/exotic bloat: Articulation Switches, MIDI 2.0 display modes,
 * Ableton Link, MIDI Clock SPP, PDC, Two's/One's Complement, Sign-Magnitude, MIDI Feedback.)
 */

enum class AudioRecordFormat(val label: String) {
    WAV("Wave (.wav)")
}

enum class GridLinePlacement(val label: String) {
    BACKGROUND("На заднем плане"),
    FOREGROUND("Поверх регионов")
}

enum class RegionColorMode(val label: String) {
    AS_TRACK_COLOR("Как цвет дорожки"),
    INDIVIDUAL("Индивидуально")
}

data class AppSettingsConfig(
    val runInBackground: Boolean = false,
    val selectRegionsOnTrackSelection: Boolean = false,
    val selectTrackOnRegionSelection: Boolean = true,
    val ioBufferSize: Int = 1024,
    val inputGainDb: Float = 0f,
    val softwareMonitoring: Boolean = true,
    val autoInputMonitoring: Boolean = true,
    val autoFreeze: Boolean = false,
    val recordFormat: AudioRecordFormat = AudioRecordFormat.WAV,
    val recordBitDepth: Int = 24,
    val regionColorMode: RegionColorMode = RegionColorMode.AS_TRACK_COLOR,
    val gridLinePlacement: GridLinePlacement = GridLinePlacement.BACKGROUND,
    val liquidGlassEnabled: Boolean = true,
    val loadOnlyNeededPlugins: Boolean = true,
    val multiCoreDsp: Boolean = true
)

// ==================== SIMPLE LEARN MIDI ASSIGNMENTS ====================

enum class LearnMidiTargetType(val label: String, val isDiscrete: Boolean = false) {
    TRACK_VOLUME("Громкость дорожки"),
    TRACK_PAN("Панорама дорожки"),
    TRACK_MUTE("Mute дорожки", isDiscrete = true),
    TRACK_SOLO("Solo дорожки", isDiscrete = true),
    SYNTH_CUTOFF("Синтезатор: Cutoff"),
    SYNTH_RESONANCE("Синтезатор: Resonance"),
    FX_PARAM_1("Эффект 1: Параметр 1"),
    FX_PARAM_2("Эффект 1: Параметр 2"),
    FX_PARAM_3("Эффект 1: Параметр 3"),
    REMIX_FILTER_X("Remix FX: Filter X"),
    REMIX_REPEAT_X("Remix FX: Repeater X"),
    TRANSPORT_PLAY("Транспорт: Play / Pause", isDiscrete = true),
    TRANSPORT_STOP("Транспорт: Stop", isDiscrete = true),
    TRANSPORT_RECORD("Транспорт: Record", isDiscrete = true),
    TRANSPORT_CYCLE("Транспорт: Cycle", isDiscrete = true)
}

enum class MidiControlBehavior(val label: String) {
    ABSOLUTE("Absolute"),
    TOGGLE("Toggle")
}

data class LearnMidiAssignment(
    val id: String,
    val targetType: LearnMidiTargetType,
    val targetLabel: String,
    val pinnedTrackId: Long? = null,
    val isFocusedTrack: Boolean = true,
    val midiPortName: String = "Any MIDI Port",
    val customMidiName: String = "",
    val channel: Int = 0, // 0..15
    val ccOrNote: Int = 1, // 0..127
    val isNoteMessage: Boolean = false,
    val behavior: MidiControlBehavior = if (targetType.isDiscrete) MidiControlBehavior.TOGGLE else MidiControlBehavior.ABSOLUTE,
    val rangeMin: Float = 0f,
    val rangeMax: Float = 1f,
    val invert: Boolean = false
) {
    val displayMidiControl: String
        get() = customMidiName.ifBlank {
            if (isNoteMessage) "Ch ${channel + 1} · Note $ccOrNote" else "Ch ${channel + 1} · CC#$ccOrNote"
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("tt", targetType.name)
        put("tl", targetLabel)
        if (pinnedTrackId != null) put("pt", pinnedTrackId)
        put("ft", isFocusedTrack)
        put("pn", midiPortName)
        put("cn", customMidiName)
        put("ch", channel)
        put("cc", ccOrNote)
        put("nt", isNoteMessage)
        put("bh", behavior.name)
        put("min", rangeMin.toDouble())
        put("max", rangeMax.toDouble())
        put("inv", invert)
    }

    companion object {
        fun fromJson(o: JSONObject): LearnMidiAssignment {
            val tt = LearnMidiTargetType.entries.firstOrNull { it.name == o.optString("tt") } ?: LearnMidiTargetType.TRACK_VOLUME
            return LearnMidiAssignment(
                id = o.optString("id", "lm_${System.nanoTime()}"),
                targetType = tt,
                targetLabel = o.optString("tl", tt.label),
                pinnedTrackId = if (o.has("pt")) o.optLong("pt") else null,
                isFocusedTrack = o.optBoolean("ft", true),
                midiPortName = o.optString("pn", "Any MIDI Port"),
                customMidiName = o.optString("cn", ""),
                channel = o.optInt("ch", 0).coerceIn(0, 15),
                ccOrNote = o.optInt("cc", 1).coerceIn(0, 127),
                isNoteMessage = o.optBoolean("nt", false),
                behavior = MidiControlBehavior.entries.firstOrNull { it.name == o.optString("bh") } ?: MidiControlBehavior.ABSOLUTE,
                rangeMin = o.optDouble("min", 0.0).toFloat().coerceIn(0f, 1f),
                rangeMax = o.optDouble("max", 1.0).toFloat().coerceIn(0f, 1f),
                invert = o.optBoolean("inv", false)
            )
        }
    }
}

object AppSettingsStore {
    private const val PREF_NAME = "auradaw_part5_prefs"
    private const val KEY_LIQUID_GLASS = "liquid_glass"
    private const val KEY_IO_BUFFER = "io_buffer"
    private const val KEY_RUN_BG = "run_bg"
    private const val KEY_SOFT_MON = "soft_mon"
    private const val KEY_GRID_FG = "grid_fg"
    private const val KEY_MULTI_CORE_DSP = "multi_core_dsp"
    private const val KEY_LEARN_MIDI = "learn_midi_json"

    fun loadAppSettings(context: Context): AppSettingsConfig {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rawBuf = p.getInt(KEY_IO_BUFFER, 1024)
        val normalizedBuf = when {
            rawBuf == 512 -> 512
            rawBuf >= 2048 -> 2048
            else -> 1024 // Upgrade legacy 64/128/256 defaults to Balanced 1024
        }
        return AppSettingsConfig(
            liquidGlassEnabled = p.getBoolean(KEY_LIQUID_GLASS, true),
            ioBufferSize = normalizedBuf,
            runInBackground = p.getBoolean(KEY_RUN_BG, false),
            softwareMonitoring = p.getBoolean(KEY_SOFT_MON, true),
            gridLinePlacement = if (p.getBoolean(KEY_GRID_FG, false)) GridLinePlacement.FOREGROUND else GridLinePlacement.BACKGROUND,
            multiCoreDsp = p.getBoolean(KEY_MULTI_CORE_DSP, true)
        )
    }

    fun saveAppSettings(context: Context, cfg: AppSettingsConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_LIQUID_GLASS, cfg.liquidGlassEnabled)
            .putInt(KEY_IO_BUFFER, cfg.ioBufferSize)
            .putBoolean(KEY_RUN_BG, cfg.runInBackground)
            .putBoolean(KEY_SOFT_MON, cfg.softwareMonitoring)
            .putBoolean(KEY_GRID_FG, cfg.gridLinePlacement == GridLinePlacement.FOREGROUND)
            .putBoolean(KEY_MULTI_CORE_DSP, cfg.multiCoreDsp)
            .apply()
    }

    fun loadLearnMidi(context: Context): List<LearnMidiAssignment> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_LEARN_MIDI, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> LearnMidiAssignment.fromJson(arr.getJSONObject(i)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveLearnMidi(context: Context, list: List<LearnMidiAssignment>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LEARN_MIDI, arr.toString())
            .apply()
    }
}
