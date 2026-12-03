package com.example.plugins.slice

import androidx.compose.ui.graphics.Color
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Trigger mode for AuraSlice playback:
 * - [ONE_SHOT]: plays the full slice from start to end regardless of key release.
 * - [GATE]: plays while held and enters smooth release on key/MIDI note-off.
 */
enum class AuraSliceTriggerMode(val label: String) {
    ONE_SHOT("One-Shot"),
    GATE("Gate");

    companion object {
        fun fromParam(v: Float): AuraSliceTriggerMode =
            if (v >= 0.5f) GATE else ONE_SHOT
    }
}

/**
 * Global BPM Sync (Repitch to DAW BPM) loop bar length options.
 */
enum class AuraSliceBpmSync(val label: String, val bars: Int) {
    OFF("Sync Off", 0),
    BARS_1("1 Bar", 1),
    BARS_2("2 Bars", 2),
    BARS_4("4 Bars", 4);

    companion object {
        fun fromParam(v: Float): AuraSliceBpmSync =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * 8 built-in procedural starter loops generated at 120 BPM (2 bars = 4.0s @ 44.1 kHz)
 * so AuraSlice works immediately without external audio files.
 */
enum class AuraSliceStarterLoop(
    val presetId: String,
    val displayName: String,
    val categoryTag: String,
    val bars: Int,
    val defaultGridOrAuto: Boolean, // true = Auto Transients, false = Grid
    val defaultGridDiv: Int,
    val defaultSensitivity: Float
) {
    CLASSIC_BREAKBEAT("slice_breakbeat", "Classic Breakbeat", "DRUMS", 2, true, 16, 0.58f),
    BOOMBAP_90S("slice_boombap", "Boom-Bap 90s", "HIP-HOP", 2, true, 16, 0.52f),
    LOFI_RHODES("slice_lofi_rhodes", "Lo-Fi Rhodes Chords", "KEYS", 2, false, 8, 0.45f),
    NOIR_SOUL("slice_noir_soul", "Noir Soul Loop", "SOUL", 2, false, 8, 0.48f),
    PHONK_COWBELL("slice_phonk_cowbell", "Phonk Cowbell Riff", "PHONK", 2, true, 16, 0.62f),
    TRAP_PERC("slice_trap_perc", "Trap Perc Groove", "TRAP", 2, true, 16, 0.64f),
    ELECTRO_ACID("slice_electro_acid", "Electro Acid Arp", "ELECTRO", 2, false, 16, 0.55f),
    VOCAL_PAD("slice_vocal_pad", "Vocal Pad Texture", "VOCAL", 2, false, 8, 0.40f);

    companion object {
        fun fromParam(v: Float): AuraSliceStarterLoop =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]

        fun fromPresetId(id: String?): AuraSliceStarterLoop? =
            entries.firstOrNull { it.presetId == id }
    }
}

/**
 * Immutable UI/algorithm representation of one slice pad (index 0..15 -> MIDI 36..51, C1..D#2).
 */
data class SliceData(
    val index: Int,
    val isActive: Boolean = false,
    val startSample: Int = 0,
    val endSample: Int = 0,
    val colorIndex: Int = index % 16,
    val pitchSemitones: Float = 0f,
    val reverse: Boolean = false,
    val gain: Float = 1f,
    val pan: Float = 0f,
    val djFilter: Float = 0f, // -1..0 = LPF, 0 = bypass, 0..+1 = HPF
    val attackMs: Float = 3f,
    val releaseMs: Float = 15f
)

/**
 * Global parameter definitions & compact per-slice parameter serialization for **AuraSlice**.
 * All 16 slices serialize cleanly into `TrackEntity.instrumentParamsJson` (`Map<String, Float>`)
 * so slice layouts, pitches, reverse flags, filters, gains, and pans save automatically with every project!
 */
object AuraSliceParams {
    const val SLICE_COUNT = 16
    const val BASE_MIDI_NOTE = 36 // C1..D#2 (36..51)
    const val LAZY_PREVIEW_MIDI_NOTE = 126 // Special audition pitch for Lazy Chop full-sample preview

    // Global parameters
    const val SOURCE_ID = "source_id"
    const val CHOKE = "choke"
    const val TRIGGER_MODE = "trigger_mode"
    const val GLOBAL_PITCH = "global_pitch"
    const val BPM_SYNC = "bpm_sync"
    const val SENSITIVITY = "sensitivity"
    const val MASTER_GAIN = "master_gain"

    // 16 vibrant Serato / Koala pad colors matching markers on the waveform
    val SLICE_COLORS: List<Color> = listOf(
        Color(0xFFFF4D6D), // 1  Crimson Rose
        Color(0xFFFF7A18), // 2  Tangerine Ember
        Color(0xFFFACC15), // 3  Solar Yellow
        Color(0xFF4ADE80), // 4  Neon Mint
        Color(0xFF22D3EE), // 5  Electric Cyan
        Color(0xFF38BDF8), // 6  Sky Azure
        Color(0xFF818CF8), // 7  Indigo Glow
        Color(0xFFC084FC), // 8  Orchid Violet
        Color(0xFFF472B6), // 9  Hot Magenta
        Color(0xFFFB7185), // 10 Coral Pink
        Color(0xFFFB923C), // 11 Warm Amber
        Color(0xFFA3E635), // 12 Acid Lime
        Color(0xFF2DD4BF), // 13 Turquoise
        Color(0xFF60A5FA), // 14 Cobalt Blue
        Color(0xFFA78BFA), // 15 Lavender
        Color(0xFFE879F9)  // 16 Neon Fuchsia
    )

    val PAD_NOTE_LABELS: List<String> = listOf(
        "C1", "C#1", "D1", "D#1",
        "E1", "F1", "F#1", "G1",
        "G#1", "A1", "A#1", "B1",
        "C2", "C#2", "D2", "D#2"
    )

    fun colorFor(colorIndex: Int): Color =
        SLICE_COLORS[((colorIndex % SLICE_COLORS.size) + SLICE_COLORS.size) % SLICE_COLORS.size]

    fun noteLabelFor(sliceIndex: Int): String =
        PAD_NOTE_LABELS[sliceIndex.coerceIn(0, PAD_NOTE_LABELS.lastIndex)]

    // Per-slice parameter key helpers (stored as extra float keys in instrumentParamsJson)
    fun keyActive(i: Int) = "s${i}_on"
    fun keyStartNorm(i: Int) = "s${i}_st"
    fun keyEndNorm(i: Int) = "s${i}_en"
    fun keyColor(i: Int) = "s${i}_cl"
    fun keyPitch(i: Int) = "s${i}_pt"
    fun keyReverse(i: Int) = "s${i}_rv"
    fun keyGain(i: Int) = "s${i}_gn"
    fun keyPan(i: Int) = "s${i}_pn"
    fun keyDjFilter(i: Int) = "s${i}_fl"
    fun keyAttackMs(i: Int) = "s${i}_at"
    fun keyReleaseMs(i: Int) = "s${i}_rl"

    fun encodeSlicesToMap(slices: List<SliceData>, sampleCount: Int): Map<String, Float> {
        val len = sampleCount.coerceAtLeast(1).toFloat()
        val out = LinkedHashMap<String, Float>(SLICE_COUNT * 11)
        for (i in 0 until SLICE_COUNT) {
            val s = slices.getOrNull(i) ?: SliceData(index = i)
            val stNorm = (s.startSample.toFloat() / len).coerceIn(0f, 0.998f)
            val enNorm = (s.endSample.toFloat() / len).coerceIn(stNorm + 0.002f, 1f)
            out[keyActive(i)] = if (s.isActive) 1f else 0f
            out[keyStartNorm(i)] = stNorm
            out[keyEndNorm(i)] = enNorm
            out[keyColor(i)] = s.colorIndex.toFloat()
            out[keyPitch(i)] = s.pitchSemitones.coerceIn(-12f, 12f)
            out[keyReverse(i)] = if (s.reverse) 1f else 0f
            out[keyGain(i)] = s.gain.coerceIn(0f, 1.5f)
            out[keyPan(i)] = s.pan.coerceIn(-1f, 1f)
            out[keyDjFilter(i)] = s.djFilter.coerceIn(-1f, 1f)
            out[keyAttackMs(i)] = s.attackMs.coerceIn(3f, 80f)
            out[keyReleaseMs(i)] = s.releaseMs.coerceIn(5f, 500f)
        }
        return out
    }

    fun hasEncodedSlices(params: Map<String, Float>): Boolean =
        params.containsKey(keyActive(0)) && params.containsKey(keyEndNorm(0))

    fun decodeSlicesFromMap(params: Map<String, Float>, sampleCount: Int): List<SliceData> {
        val len = sampleCount.coerceAtLeast(64)
        if (!hasEncodedSlices(params)) {
            // Default 8-slice equal grid fallback until chopped
            return List(SLICE_COUNT) { i ->
                if (i < 8) {
                    val st = ((i / 8f) * len).roundToInt()
                    val en = (((i + 1) / 8f) * len).roundToInt().coerceAtLeast(st + 64)
                    SliceData(index = i, isActive = true, startSample = st, endSample = en, colorIndex = i)
                } else {
                    SliceData(index = i, isActive = false, startSample = 0, endSample = 0, colorIndex = i)
                }
            }
        }
        return List(SLICE_COUNT) { i ->
            val active = (params[keyActive(i)] ?: 0f) >= 0.5f
            val stNorm = (params[keyStartNorm(i)] ?: 0f).coerceIn(0f, 0.998f)
            val enNorm = (params[keyEndNorm(i)] ?: 1f).coerceIn(stNorm + 0.002f, 1f)
            val st = (stNorm * len).roundToInt().coerceIn(0, len - 32)
            val en = (enNorm * len).roundToInt().coerceIn(st + 32, len)
            SliceData(
                index = i,
                isActive = active,
                startSample = st,
                endSample = en,
                colorIndex = (params[keyColor(i)] ?: i.toFloat()).roundToInt().coerceIn(0, 15),
                pitchSemitones = (params[keyPitch(i)] ?: 0f).coerceIn(-12f, 12f),
                reverse = (params[keyReverse(i)] ?: 0f) >= 0.5f,
                gain = (params[keyGain(i)] ?: 1f).coerceIn(0f, 1.5f),
                pan = (params[keyPan(i)] ?: 0f).coerceIn(-1f, 1f),
                djFilter = (params[keyDjFilter(i)] ?: 0f).coerceIn(-1f, 1f),
                attackMs = (params[keyAttackMs(i)] ?: 3f).coerceIn(3f, 80f),
                releaseMs = (params[keyReleaseMs(i)] ?: 15f).coerceIn(5f, 500f)
            )
        }
    }

    val allSpecs: List<PluginParamSpec> = listOf(
        PluginParamSpec(
            id = SOURCE_ID,
            name = "Starter Loop",
            min = 0f,
            max = (AuraSliceStarterLoop.entries.size - 1).toFloat(),
            defaultValue = 0f,
            valueLabels = AuraSliceStarterLoop.entries.map { it.displayName }
        ),
        PluginParamSpec(
            id = CHOKE,
            name = "Cut Itself",
            min = 0f,
            max = 1f,
            defaultValue = 1f,
            valueLabels = listOf("POLY", "CHOKE")
        ),
        PluginParamSpec(
            id = TRIGGER_MODE,
            name = "Trigger",
            min = 0f,
            max = 1f,
            defaultValue = 0f,
            valueLabels = AuraSliceTriggerMode.entries.map { it.label }
        ),
        PluginParamSpec(
            id = GLOBAL_PITCH,
            name = "Global Pitch",
            min = -12f,
            max = 12f,
            defaultValue = 0f,
            formatter = { v ->
                val r = (v * 10f).roundToInt() / 10f
                if (r > 0f) "+${String.format(Locale.US, "%.1f", r)} st"
                else "${String.format(Locale.US, "%.1f", r)} st"
            }
        ),
        PluginParamSpec(
            id = BPM_SYNC,
            name = "BPM Sync",
            min = 0f,
            max = 3f,
            defaultValue = 2f, // 2 Bars default (matches 2-bar starter loops!)
            valueLabels = AuraSliceBpmSync.entries.map { it.label }
        ),
        PluginParamSpec(
            id = SENSITIVITY,
            name = "Sensitivity",
            min = 0f,
            max = 1f,
            defaultValue = 0.56f,
            unit = "%"
        ),
        PluginParamSpec(
            id = MASTER_GAIN,
            name = "Master",
            min = 0f,
            max = 1.25f,
            defaultValue = 0.90f,
            formatter = { "${(it * 100f).roundToInt()}%" }
        )
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }

    val starterPresets: List<AuraPluginPreset> = AuraSliceStarterLoop.entries.map { loop ->
        val base = LinkedHashMap<String, Float>(defaultParams()).apply {
            put(SOURCE_ID, loop.ordinal.toFloat())
            put(CHOKE, 1f)
            put(TRIGGER_MODE, 0f)
            put(GLOBAL_PITCH, 0f)
            put(BPM_SYNC, when (loop.bars) { 1 -> 1f; 4 -> 3f; else -> 2f })
            put(SENSITIVITY, loop.defaultSensitivity)
            put(MASTER_GAIN, 0.92f)
        }
        // Pre-populate clean initial grid markers so every starter loop immediately plays across pads!
        val div = loop.defaultGridDiv.coerceIn(4, 16)
        for (i in 0 until SLICE_COUNT) {
            val active = i < div
            val st = if (active) i.toFloat() / div.toFloat() else 0f
            val en = if (active) (i + 1).toFloat() / div.toFloat() else 0f
            base[keyActive(i)] = if (active) 1f else 0f
            base[keyStartNorm(i)] = st
            base[keyEndNorm(i)] = en
            base[keyColor(i)] = i.toFloat()
            base[keyPitch(i)] = 0f
            base[keyReverse(i)] = 0f
            base[keyGain(i)] = 1f
            base[keyPan(i)] = 0f
            base[keyDjFilter(i)] = 0f
            base[keyAttackMs(i)] = 3f
            base[keyReleaseMs(i)] = 15f
        }
        AuraPluginPreset(
            id = loop.presetId,
            name = loop.displayName,
            params = base
        )
    }
}
