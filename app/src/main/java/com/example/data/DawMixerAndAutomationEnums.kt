package com.example.data

/**
 * Clean enums for Track/Region Absolute Automation, Mixer Sends/Aux, Plug-in Tiles, and Global Tracks.
 */

enum class AutomationMode(val label: String, val shortLabel: String) {
    OFF("Off", "Off"),
    READ("Read", "Read"),
    TOUCH("Touch", "Touch"),
    LATCH("Latch", "Latch");

    companion object {
        fun fromName(name: String?): AutomationMode =
            entries.firstOrNull { it.name == name } ?: READ
    }
}

enum class AutomationTarget(val label: String, val prefix: String) {
    TRACK("Track", "T"),
    REGION("Region", "R");

    companion object {
        fun fromName(name: String?): AutomationTarget =
            entries.firstOrNull { it.name == name } ?: TRACK
    }
}

enum class AutomationTool(val label: String) {
    MOVE("Move"),
    PENCIL("Pencil"),
    BRUSH("Brush"),
    CURVE("Curve")
}

enum class MoveAutomationWithRegions(val label: String) {
    NEVER("Never"),
    ALWAYS("Always"),
    ASK("Ask")
}

enum class PanMode(val label: String) {
    BALANCE("Balance"),
    STEREO_PAN("Stereo Pan");

    companion object {
        fun fromName(name: String?): PanMode =
            entries.firstOrNull { it.name == name } ?: BALANCE
    }
}

enum class SendMode(val label: String, val shortLabel: String) {
    POST_PAN("Post Pan", "Post Pan"),
    POST_FADER("Post Fader", "Post Fdr"),
    PRE_FADER("Pre Fader", "Pre Fdr");

    companion object {
        fun fromName(name: String?): SendMode =
            entries.firstOrNull { it.name == name } ?: POST_PAN
    }
}

enum class MidiFxType(
    val displayName: String,
    val shortLabel: String,
    val p1Label: String,
    val p2Label: String,
    val p3Label: String,
    val defaultP1: Float,
    val defaultP2: Float,
    val defaultP3: Float
) {
    ARPEGGIATOR("Arpeggiator", "ARP", "Rate", "Octave", "Gate", 0.5f, 0.33f, 0.7f),
    CHORD_TRIGGER("Chord Trigger", "CHRD", "Voicing", "Spread", "Velocity", 0.3f, 0.5f, 0.85f),
    NOTE_REPEATER("Note Repeater", "REPT", "Repeats", "Delay", "Decay", 0.4f, 0.5f, 0.65f),
    VELOCITY_PROCESSOR("Velocity Processor", "VEL", "Comp", "Scale", "Offset", 0.35f, 0.5f, 0.5f),
    TRANSPOSER("Transposer", "TRNS", "Semi", "Scale", "Root", 0.5f, 0.0f, 0.0f),
    MODULATOR("Modulator", "MOD", "Rate", "Depth", "Shape", 0.4f, 0.5f, 0.25f);

    companion object {
        fun fromName(name: String?): MidiFxType =
            entries.firstOrNull { it.name == name } ?: ARPEGGIATOR
    }
}

enum class PluginAreaViewMode(val label: String) {
    TRACK("Track"),
    SENDS("Sends"),
    OUTPUT("Output")
}

enum class PluginControlSize(val label: String) {
    COMPACT("Compact"),
    STANDARD("Standard"),
    LARGE("Large")
}

enum class MixerViewMode(val label: String) {
    MIX("Mix"),
    SETUP("Setup")
}

enum class StepConditionMode(val label: String, val shortLabel: String) {
    ALWAYS("Always", "All"),
    RECURRENCE("Recurrence", "m/n"),
    FIRST_LOOP("First Loop", "1st"),
    LAST_LOOP("Last Loop", "Last");

    companion object {
        fun fromName(name: String?): StepConditionMode =
            entries.firstOrNull { it.name == name } ?: ALWAYS
    }
}

enum class StepDisplayValuesMode(val label: String) {
    ONLY_WHEN_EDITING("Only When Editing"),
    SELECTED_ROW("Selected Row"),
    ALL_ROWS("All Rows");

    companion object {
        fun fromName(name: String?): StepDisplayValuesMode =
            entries.firstOrNull { it.name == name } ?: ONLY_WHEN_EDITING
    }
}

enum class StepSortType(val label: String) {
    BY_TYPE("By Type"),
    BY_TYPE_AND_NOTE("By Type and Note"),
    BY_TYPE_AND_NAME("By Type and Name"),
    BY_TYPE_AND_DMD("By Type and DMD Subtrack");

    companion object {
        fun fromName(name: String?): StepSortType =
            entries.firstOrNull { it.name == name } ?: BY_TYPE
    }
}

enum class GlobalTrackType(val label: String, val shortLabel: String) {
    MARKER("Marker", "Marker"),
    TEMPO("Tempo", "Tempo"),
    TIME_SIGNATURE("Time Signature", "Time Sig"),
    KEY_SIGNATURE("Key Signature", "Key Sig"),
    CHORD("Chord", "Chord")
}

/**
 * Standard Absolute Automation Parameter IDs (Volume, Pan, Mute, Cutoff, Resonance, Sends, FX Mix).
 */
object AutomationParams {
    const val VOLUME = "Volume"
    const val PAN = "Pan"
    const val MUTE = "Mute"
    const val SOLO = "Solo"
    const val CUTOFF = "Cutoff"
    const val RESONANCE = "Resonance"
    const val LFO_DEPTH = "LFO Depth"
    const val SEND_1 = "Send 1"
    const val SEND_2 = "Send 2"
    const val SEND_3 = "Send 3"
    const val SEND_4 = "Send 4"
    const val FX_1_MIX = "Insert 1 Mix"
    const val FX_2_MIX = "Insert 2 Mix"

    // MIDI Data Points for Piano Roll / Region Automation
    const val MIDI_VOLUME = "MIDI Volume (CC7)"
    const val MIDI_PAN = "MIDI Pan (CC10)"
    const val MIDI_MODULATION = "Modulation (CC1)"
    const val MIDI_EXPRESSION = "Expression (CC11)"
    const val MIDI_SUSTAIN = "Sustain (CC64)"
    const val MIDI_PITCH_BEND = "Pitch Bend"

    val MAIN_TRACK_PARAMS = listOf(
        VOLUME, PAN, MUTE, CUTOFF, RESONANCE, LFO_DEPTH,
        SEND_1, SEND_2, SEND_3, SEND_4,
        FX_1_MIX, FX_2_MIX
    )

    val MIDI_DATA_PARAMS = listOf(
        MIDI_VOLUME, MIDI_PAN, MIDI_MODULATION, MIDI_EXPRESSION,
        MIDI_SUSTAIN, MIDI_PITCH_BEND
    )

    fun isBooleanParam(paramId: String): Boolean = paramId == MUTE || paramId == SOLO || paramId == MIDI_SUSTAIN
    fun isBipolar(paramId: String): Boolean = paramId == PAN || paramId == MIDI_PITCH_BEND || paramId == MIDI_PAN

    fun defaultNormalizedValue(paramId: String): Float = when (paramId) {
        VOLUME -> 0.78f
        PAN, MIDI_PAN, MIDI_PITCH_BEND -> 0.5f
        MUTE, SOLO, MIDI_SUSTAIN, MIDI_MODULATION -> 0f
        CUTOFF -> 0.72f
        RESONANCE -> 0.22f
        LFO_DEPTH -> 0f
        SEND_1, SEND_2, SEND_3, SEND_4 -> 0f
        else -> 0.5f
    }

    fun formatValue(paramId: String, normalized: Float): String {
        val v = normalized.coerceIn(0f, 1f)
        return when (paramId) {
            VOLUME -> {
                if (v <= 0.005f) "-∞ dB"
                else {
                    val db = (20.0 * kotlin.math.log10((v * 1.25f).toDouble())).toFloat()
                    String.format(java.util.Locale.US, "%+.1f dB", db)
                }
            }
            PAN, MIDI_PAN -> {
                val p = ((v - 0.5f) * 128f).toInt()
                when {
                    p == 0 -> "C"
                    p < 0 -> "${p} L"
                    else -> "+$p R"
                }
            }
            MUTE, SOLO, MIDI_SUSTAIN -> if (v >= 0.5f) "On" else "Off"
            MIDI_PITCH_BEND -> String.format(java.util.Locale.US, "%+.0f", (v - 0.5f) * 128f)
            MIDI_VOLUME, MIDI_MODULATION, MIDI_EXPRESSION -> "${(v * 127f).toInt()}"
            else -> "${(v * 100f).toInt()}%"
        }
    }
}
