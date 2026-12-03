package com.example.plugins.bass808

import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Sub oscillator waveforms tailored for 808 & Kick synthesis.
 */
enum class Aura808Wave(val label: String, val shortLabel: String) {
    SINE("Sine", "SINE"),
    TRIANGLE("Triangle", "TRI"),
    SAT_SINE("Sat Sine", "SAT"),
    SQUARE_SUB("Square Sub", "SQR+");

    companion object {
        fun fromParam(v: Float): Aura808Wave =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Procedural top-transient / click layer models (Kick 3 / SubLab XL inspired).
 */
enum class Aura808ClickType(val label: String, val shortLabel: String) {
    OFF("Выкл", "OFF"),
    TAPE_TICK("Tape Tick", "TAPE"),
    ANALOG_SNAP("Analog Snap", "SNAP"),
    WOOD_KNOCK("Wood Knock", "WOOD"),
    LASER_ZAP("Laser Zap", "ZAP"),
    PHONK_CRUNCH("Phonk Crunch", "CRUNCH"),
    NOISE_BURST("Noise Burst", "NOISE");

    companion object {
        fun fromParam(v: Float): Aura808ClickType =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * X-Sub harmonic enhancement modes (phase-locked sub weight + upper harmonic translation).
 */
enum class Aura808XSubMode(val label: String, val shortLabel: String) {
    OCT_DOWN("Sub -1 Oct", "-1 OCT"),
    HARMONIC_2ND("2nd Harm", "2ND"),
    OCT_AND_2ND("Oct + 2nd", "DUAL");

    companion object {
        fun fromParam(v: Float): Aura808XSubMode =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Distortion / Saturation engines covering smooth analog warmth to Phonk overdrive and Blown Out chaos.
 */
enum class Aura808DriveMode(val label: String, val shortLabel: String) {
    TUBE_WARM("Tube Warm", "TUBE"),
    SOFT_CLIP("Soft Clip", "SOFT"),
    HARD_CLIP("Hard Clip", "HARD"),
    OVERDRIVE("Overdrive", "OD"),
    WAVEFOLD("Wavefold", "FOLD"),
    BIT_CRUSH("Bit Crush", "CRUSH"),
    BLOWN_OUT("Blown Out", "BLOWN");

    companion object {
        fun fromParam(v: Float): Aura808DriveMode =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Parameter IDs, bounds, formatters, and logarithmic curve mappings for **Aura808**.
 */
object Aura808Params {

    // --- Sub & Tuning ---
    const val SUB_WAVE = "sub_wave"
    const val SUB_OCTAVE = "sub_octave"
    const val SUB_FINE_CENTS = "sub_fine"
    const val SUB_LEVEL = "sub_level"

    // --- Pitch Envelope (Kick Punch) ---
    const val PITCH_AMOUNT = "pitch_amount"
    const val PITCH_DECAY_MS = "pitch_decay_ms"
    const val PITCH_CURVE = "pitch_curve"

    // --- Amp Envelope ---
    const val AMP_ATTACK_MS = "amp_attack_ms"
    const val AMP_HOLD_MS = "amp_hold_ms"
    const val AMP_DECAY_MS = "amp_decay_ms"
    const val AMP_SUSTAIN = "amp_sustain"
    const val AMP_RELEASE_MS = "amp_release_ms"

    // --- Glide / Legato Slide ---
    const val GLIDE_MS = "glide_ms"
    const val LEGATO_SLIDE = "legato_slide"

    // --- Click / Transient Layer ---
    const val CLICK_TYPE = "click_type"
    const val CLICK_LEVEL = "click_level"
    const val CLICK_DECAY_MS = "click_decay_ms"
    const val CLICK_TONE = "click_tone"
    const val CLICK_PITCH = "click_pitch"

    // --- X-Sub Harmonic Layer ---
    const val XSUB_MODE = "xsub_mode"
    const val XSUB_LEVEL = "xsub_level"

    // --- Distortion / Saturation ---
    const val DRIVE_MODE = "drive_mode"
    const val DRIVE = "drive"
    const val DRIVE_TONE = "drive_tone"
    const val DRIVE_MIX = "drive_mix"
    const val SUB_PROTECT = "sub_protect"

    // --- Filter, Punch EQ & Output Clipper ---
    const val LPF_CUTOFF = "lpf_cutoff"
    const val LPF_RES = "lpf_res"
    const val PUNCH_EQ = "punch_eq"
    const val CLIPPER_CEILING = "clipper_ceiling"
    const val MASTER_GAIN = "master_gain"

    // Logarithmic frequency mapping helpers (zero allocations)
    fun lpfNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        // 75 Hz .. 16000 Hz
        return (75.0 * exp(ln(16000.0 / 75.0) * n)).toFloat()
    }

    fun hzToLpfNorm(hz: Float): Float {
        val clamped = hz.coerceIn(75f, 16000f)
        return (ln(clamped / 75.0) / ln(16000.0 / 75.0)).toFloat().coerceIn(0f, 1f)
    }

    fun driveToneNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        // 180 Hz .. 14000 Hz
        return (180.0 * exp(ln(14000.0 / 180.0) * n)).toFloat()
    }

    fun clickToneNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        // 350 Hz .. 12000 Hz
        return (350.0 * exp(ln(12000.0 / 350.0) * n)).toFloat()
    }

    fun subProtectNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        if (n < 0.02f) return 0f // OFF — full-spectrum distortion!
        return 40f + n * 110f // 40..150 Hz crossover
    }

    fun formatHz(hz: Float): String =
        if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f)
        else "${hz.roundToInt()} Hz"

    fun formatMs(ms: Float): String =
        if (ms >= 1000f) String.format(Locale.US, "%.2f s", ms / 1000f)
        else if (ms < 10f) String.format(Locale.US, "%.1f ms", ms)
        else "${ms.roundToInt()} ms"

    val allSpecs: List<PluginParamSpec> = listOf(
        // Sub & Tuning
        PluginParamSpec(
            id = SUB_WAVE,
            name = "Sub Wave",
            min = 0f,
            max = 3f,
            defaultValue = 2f, // SAT_SINE
            valueLabels = Aura808Wave.entries.map { it.shortLabel }
        ),
        PluginParamSpec(
            id = SUB_OCTAVE,
            name = "Octave",
            min = -2f,
            max = 1f,
            defaultValue = 0f,
            formatter = { v ->
                val o = v.roundToInt()
                if (o > 0) "+$o Oct" else "$o Oct"
            }
        ),
        PluginParamSpec(
            id = SUB_FINE_CENTS,
            name = "Fine",
            min = -50f,
            max = 50f,
            defaultValue = 0f,
            formatter = { v ->
                val c = v.roundToInt()
                if (c > 0) "+${c}c" else "${c}c"
            }
        ),
        PluginParamSpec(
            id = SUB_LEVEL,
            name = "Sub Level",
            min = 0f,
            max = 1f,
            defaultValue = 0.92f,
            unit = "%"
        ),

        // Pitch Envelope
        PluginParamSpec(
            id = PITCH_AMOUNT,
            name = "Pitch Punch",
            min = 0f,
            max = 48f,
            defaultValue = 24f,
            formatter = { "+${it.roundToInt()} st" }
        ),
        PluginParamSpec(
            id = PITCH_DECAY_MS,
            name = "Pitch Decay",
            min = 5f,
            max = 250f,
            defaultValue = 42f,
            formatter = { formatMs(it) }
        ),
        PluginParamSpec(
            id = PITCH_CURVE,
            name = "Pitch Curve",
            min = 0f,
            max = 1f,
            defaultValue = 0.72f,
            unit = "%"
        ),

        // Amp Envelope
        PluginParamSpec(
            id = AMP_ATTACK_MS,
            name = "Attack",
            min = 0.5f,
            max = 30f,
            defaultValue = 1.2f,
            formatter = { formatMs(it) }
        ),
        PluginParamSpec(
            id = AMP_HOLD_MS,
            name = "Hold",
            min = 0f,
            max = 500f,
            defaultValue = 45f,
            formatter = { formatMs(it) }
        ),
        PluginParamSpec(
            id = AMP_DECAY_MS,
            name = "Decay",
            min = 40f,
            max = 4000f,
            defaultValue = 820f,
            formatter = { formatMs(it) }
        ),
        PluginParamSpec(
            id = AMP_SUSTAIN,
            name = "Sustain",
            min = 0f,
            max = 1f,
            defaultValue = 0.25f,
            unit = "%"
        ),
        PluginParamSpec(
            id = AMP_RELEASE_MS,
            name = "Release",
            min = 5f,
            max = 1200f,
            defaultValue = 110f,
            formatter = { formatMs(it) }
        ),

        // Glide & Legato
        PluginParamSpec(
            id = GLIDE_MS,
            name = "Glide",
            min = 0f,
            max = 400f,
            defaultValue = 55f,
            formatter = { if (it < 1f) "OFF" else formatMs(it) }
        ),
        PluginParamSpec(
            id = LEGATO_SLIDE,
            name = "Legato Slide",
            min = 0f,
            max = 1f,
            defaultValue = 1f,
            valueLabels = listOf("OFF", "ON")
        ),

        // Click / Transient
        PluginParamSpec(
            id = CLICK_TYPE,
            name = "Click Type",
            min = 0f,
            max = 6f,
            defaultValue = 2f, // ANALOG_SNAP
            valueLabels = Aura808ClickType.entries.map { it.shortLabel }
        ),
        PluginParamSpec(
            id = CLICK_LEVEL,
            name = "Click Level",
            min = 0f,
            max = 1f,
            defaultValue = 0.42f,
            unit = "%"
        ),
        PluginParamSpec(
            id = CLICK_DECAY_MS,
            name = "Click Decay",
            min = 2f,
            max = 80f,
            defaultValue = 16f,
            formatter = { formatMs(it) }
        ),
        PluginParamSpec(
            id = CLICK_TONE,
            name = "Click Tone",
            min = 0f,
            max = 1f,
            defaultValue = 0.58f,
            formatter = { formatHz(clickToneNormToHz(it)) }
        ),
        PluginParamSpec(
            id = CLICK_PITCH,
            name = "Click Pitch",
            min = -12f,
            max = 24f,
            defaultValue = 0f,
            formatter = { v ->
                val s = v.roundToInt()
                if (s > 0) "+$s st" else "$s st"
            }
        ),

        // X-Sub Harmonic Layer
        PluginParamSpec(
            id = XSUB_MODE,
            name = "X-Sub Mode",
            min = 0f,
            max = 2f,
            defaultValue = 1f, // HARMONIC_2ND
            valueLabels = Aura808XSubMode.entries.map { it.shortLabel }
        ),
        PluginParamSpec(
            id = XSUB_LEVEL,
            name = "X-Sub",
            min = 0f,
            max = 1f,
            defaultValue = 0.30f,
            unit = "%"
        ),

        // Distortion / Saturation
        PluginParamSpec(
            id = DRIVE_MODE,
            name = "Drive Mode",
            min = 0f,
            max = 6f,
            defaultValue = 3f, // OVERDRIVE
            valueLabels = Aura808DriveMode.entries.map { it.shortLabel }
        ),
        PluginParamSpec(
            id = DRIVE,
            name = "Drive",
            min = 0f,
            max = 1f,
            defaultValue = 0.48f,
            unit = "%"
        ),
        PluginParamSpec(
            id = DRIVE_TONE,
            name = "Drive Tone",
            min = 0f,
            max = 1f,
            defaultValue = 0.62f,
            formatter = { formatHz(driveToneNormToHz(it)) }
        ),
        PluginParamSpec(
            id = DRIVE_MIX,
            name = "Drive Mix",
            min = 0f,
            max = 1f,
            defaultValue = 0.78f,
            unit = "%"
        ),
        PluginParamSpec(
            id = SUB_PROTECT,
            name = "Sub Protect",
            min = 0f,
            max = 1f,
            defaultValue = 0.35f,
            formatter = { n ->
                val hz = subProtectNormToHz(n)
                if (hz <= 0f) "OFF" else "${hz.roundToInt()} Hz"
            }
        ),

        // Filter, Punch EQ & Clipper
        PluginParamSpec(
            id = LPF_CUTOFF,
            name = "Cutoff",
            min = 0f,
            max = 1f,
            defaultValue = 0.82f,
            formatter = { formatHz(lpfNormToHz(it)) }
        ),
        PluginParamSpec(
            id = LPF_RES,
            name = "Resonance",
            min = 0f,
            max = 0.85f,
            defaultValue = 0.14f,
            unit = "%"
        ),
        PluginParamSpec(
            id = PUNCH_EQ,
            name = "Punch EQ",
            min = 0f,
            max = 1f,
            defaultValue = 0.40f,
            unit = "%"
        ),
        PluginParamSpec(
            id = CLIPPER_CEILING,
            name = "Clip Slam",
            min = 0f,
            max = 1f,
            defaultValue = 0.32f,
            unit = "%"
        ),
        PluginParamSpec(
            id = MASTER_GAIN,
            name = "Master",
            min = 0f,
            max = 1.2f,
            defaultValue = 0.86f,
            formatter = { "${(it * 100f).roundToInt()}%" }
        )
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}
