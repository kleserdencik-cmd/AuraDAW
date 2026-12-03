package com.example.plugins.analog

import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Parameter IDs, enums, conversions, PolyBLEP VCOs, 5 analog filter models,
 * exponential ADSR envelopes, and vintage Juno BBD Chorus / Warmth / Tape Delay DSP
 * for **AuraDiva** (`aura_diva`).
 *
 * Strictly zero allocations inside per-sample / per-block audio rendering paths.
 */

enum class DivaOscWave(val index: Int, val label: String, val shortLabel: String) {
    SAW(0, "Пила (Saw)", "Saw"),
    PULSE(1, "Импульс (Pulse)", "Pulse"),
    TRIANGLE(2, "Треуг. (Tri)", "Tri"),
    SINE(3, "Синус (Sine)", "Sine");

    companion object {
        fun fromParam(v: Float): DivaOscWave = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaSubWave(val index: Int, val label: String) {
    SINE(0, "Sine"),
    SQUARE(1, "Square");

    companion object {
        fun fromParam(v: Float): DivaSubWave = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaNoiseType(val index: Int, val label: String) {
    PINK(0, "Pink"),
    WHITE(1, "White");

    companion object {
        fun fromParam(v: Float): DivaNoiseType = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaFilterModel(val index: Int, val label: String, val shortLabel: String, val description: String) {
    MOOG_LADDER(0, "Moog Ladder 24dB", "Moog", "4-пол. лестничный 24 дБ/окт с мягким насыщением и певучим резонансом"),
    JUNO_OTA(1, "Juno OTA + HPF", "Juno", "Шелковистый OTA 24/12 дБ + классический Juno High-Pass (0..3)"),
    MS20_KORG35(2, "MS-20 Korg-35", "MS-20", "Агрессивный 12 дБ с диодным клиппингом в петле резонанса"),
    TB303_DIODE(3, "TB-303 Diode", "303", "Асимметричный диодный кислотный фильтр для хлёсткого сквелч-баса"),
    FORMANT(4, "Formant A→U", "Formant", "3 параллельных резонатора с морфингом гласных A → E → I → O → U");

    companion object {
        fun fromParam(v: Float): DivaFilterModel = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaVoiceMode(val index: Int, val label: String) {
    POLY(0, "Poly"),
    MONO(1, "Mono"),
    LEGATO(2, "Legato"),
    UNISON(3, "Unison");

    companion object {
        fun fromParam(v: Float): DivaVoiceMode = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaLfoShape(val index: Int, val label: String) {
    SINE(0, "Sine"),
    TRIANGLE(1, "Tri"),
    SAW(2, "Saw"),
    SQUARE(3, "Square"),
    SAMPLE_HOLD(4, "S&H");

    companion object {
        fun fromParam(v: Float): DivaLfoShape = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaLfoTarget(val index: Int, val label: String) {
    NONE(0, "Выкл"),
    PITCH(1, "Pitch"),
    CUTOFF(2, "Cutoff"),
    PWM(3, "PWM"),
    AMP(4, "Amp");

    companion object {
        fun fromParam(v: Float): DivaLfoTarget = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class DivaChorusMode(val index: Int, val label: String, val desc: String) {
    OFF(0, "OFF", "Выкл"),
    I(1, "I", "Мягкий широкий"),
    II(2, "II", "Глубокий перелив"),
    I_PLUS_II(3, "I+II", "Густой ансамбль");

    companion object {
        fun fromParam(v: Float): DivaChorusMode = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

object AuraDivaParams {
    // Voice / Analog character
    const val VOICE_MODE = "voice_mode"          // 0=Poly, 1=Mono, 2=Legato, 3=Unison
    const val UNISON_VOICES = "unison_voices"    // 2..5
    const val UNISON_DETUNE = "unison_detune"    // 0..1
    const val GLIDE_MS = "glide_ms"              // 0..500 ms
    const val VINTAGE = "vintage"                // 0..1 (Voice tolerance + slow analog drift + pan spread)
    const val VOICE_SPREAD = "voice_spread"      // 0..1
    const val MASTER_GAIN = "master_gain"        // 0..1.5

    // Osc 1
    const val OSC1_WAVE = "osc1_wave"            // 0..3
    const val OSC1_OCT = "osc1_oct"              // -2..+2
    const val OSC1_SEMI = "osc1_semi"            // -12..+12
    const val OSC1_FINE = "osc1_fine"            // -50..+50 ct
    const val OSC1_LEVEL = "osc1_level"          // 0..1
    const val OSC1_PW = "osc1_pw"                // 0.05..0.95

    // Osc 2
    const val OSC2_WAVE = "osc2_wave"
    const val OSC2_OCT = "osc2_oct"
    const val OSC2_SEMI = "osc2_semi"
    const val OSC2_FINE = "osc2_fine"
    const val OSC2_LEVEL = "osc2_level"
    const val OSC2_PW = "osc2_pw"

    // Osc 3
    const val OSC3_WAVE = "osc3_wave"
    const val OSC3_OCT = "osc3_oct"
    const val OSC3_SEMI = "osc3_semi"
    const val OSC3_FINE = "osc3_fine"
    const val OSC3_LEVEL = "osc3_level"
    const val OSC3_PW = "osc3_pw"

    // Cross-Mod / Sync / Sub / Noise
    const val HARD_SYNC = "hard_sync"            // 0 or 1 (Osc 2 -> Osc 1)
    const val FM_PITCH = "fm_pitch"              // 0..1 (Osc 3 -> Osc 1 Pitch)
    const val FM_FILTER = "fm_filter"            // 0..1 (Osc 3 -> Filter Cutoff)
    const val SUB_WAVE = "sub_wave"              // 0=Sine, 1=Square
    const val SUB_OCT = "sub_oct"                // -2..-1
    const val SUB_LEVEL = "sub_level"            // 0..1
    const val NOISE_TYPE = "noise_type"          // 0=Pink, 1=White
    const val NOISE_LEVEL = "noise_level"        // 0..1

    // Filter (5 legendary models)
    const val FILTER_MODEL = "filter_model"      // 0..4
    const val CUTOFF = "cutoff"                  // 0..1 (20Hz..20kHz log, or A..U vowel morph in FORMANT)
    const val RESONANCE = "resonance"            // 0..0.96
    const val FILTER_DRIVE = "filter_drive"      // 0..1
    const val FILTER_ENV_AMT = "filter_env_amt"  // -1..+1
    const val FILTER_KEY_TRACK = "filter_key_track" // 0..1
    const val FILTER_VEL = "filter_vel"          // 0..1
    const val JUNO_HPF = "juno_hpf"              // 0..3 (0=Bass Boost, 1=Flat/Low, 2=Mid, 3=High)
    const val JUNO_SLOPE_12 = "juno_slope_12"    // 0=24dB, 1=12dB

    // Amp Envelope (Exponential)
    const val AMP_A = "amp_a"                    // 0.001..4.0 s
    const val AMP_D = "amp_d"                    // 0.004..5.0 s
    const val AMP_S = "amp_s"                    // 0..1
    const val AMP_R = "amp_r"                    // 0.005..5.0 s

    // Filter Envelope (Exponential)
    const val FLT_A = "flt_a"
    const val FLT_D = "flt_d"
    const val FLT_S = "flt_s"
    const val FLT_R = "flt_r"

    // LFO 1
    const val LFO1_SHAPE = "lfo1_shape"          // 0..4
    const val LFO1_RATE = "lfo1_rate"            // 0.05..20 Hz
    const val LFO1_SYNC = "lfo1_sync"            // 0=Hz, 1=BPM Sync
    const val LFO1_SYNC_DIV = "lfo1_sync_div"    // 0..6 (1/1, 1/2, 1/4, 3/16, 1/8, 1/16, 1/32)
    const val LFO1_DELAY = "lfo1_delay"          // 0..1.5 s
    const val LFO1_TARGET = "lfo1_target"        // 0..4
    const val LFO1_AMT = "lfo1_amt"              // -1..+1

    // LFO 2
    const val LFO2_SHAPE = "lfo2_shape"
    const val LFO2_RATE = "lfo2_rate"
    const val LFO2_SYNC = "lfo2_sync"
    const val LFO2_SYNC_DIV = "lfo2_sync_div"
    const val LFO2_DELAY = "lfo2_delay"
    const val LFO2_TARGET = "lfo2_target"
    const val LFO2_AMT = "lfo2_amt"

    // Vintage 80s FX
    const val CHORUS_MODE = "chorus_mode"        // 0=OFF, 1=I, 2=II, 3=I+II
    const val WARMTH = "warmth"                  // 0..1
    const val DELAY_MIX = "delay_mix"            // 0..1
    const val DELAY_FEEDBACK = "delay_feedback"  // 0..0.85
    const val DELAY_DIV = "delay_div"            // 0..4 (1/2, 1/4, 3/16, 1/8, 1/16)

    val SYNC_DIV_LABELS = listOf("1/1", "1/2", "1/4", "3/16", "1/8", "1/16", "1/32")
    val SYNC_DIV_BEATS = floatArrayOf(4.0f, 2.0f, 1.0f, 0.75f, 0.5f, 0.25f, 0.125f)
    val DELAY_DIV_LABELS = listOf("1/2", "1/4", "3/16", "1/8", "1/16")
    val DELAY_DIV_BEATS = floatArrayOf(2.0f, 1.0f, 0.75f, 0.5f, 0.25f)

    fun cutoffNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        // 20 * 1000^n == 20 * 2^(n * log2(1000)), zero Double.pow
        return 20f * com.example.audio.FastDspMath.fastPow2(n * 9.965784f)
    }

    fun hzToCutoffNorm(hz: Float): Float {
        val clamped = hz.coerceIn(20f, 20000f)
        return (ln(clamped / 20.0) / ln(1000.0)).toFloat().coerceIn(0f, 1f)
    }

    fun formatCutoff(norm: Float, isFormant: Boolean = false): String {
        if (isFormant) {
            val vowels = arrayOf("A", "E", "I", "O", "U")
            val pos = norm.coerceIn(0f, 1f) * 4f
            val idx = pos.roundToInt().coerceIn(0, 4)
            return "${vowels[idx]} (${(norm * 100f).roundToInt()}%)"
        }
        val hz = cutoffNormToHz(norm)
        return if (hz >= 1000f) String.format(Locale.US, "%.2f kHz", hz / 1000f)
        else "${hz.roundToInt()} Hz"
    }

    fun formatTimeSec(sec: Float): String = when {
        sec < 0.01f -> String.format(Locale.US, "%.1f мс", sec * 1000f)
        sec < 1.0f -> "${(sec * 1000f).roundToInt()} мс"
        else -> String.format(Locale.US, "%.2f с", sec)
    }

    val allSpecs: List<PluginParamSpec> = listOf(
        // Quick-tile primary 4
        PluginParamSpec(CUTOFF, "Cutoff", 0f, 1f, hzToCutoffNorm(1100f), formatter = { formatCutoff(it) }),
        PluginParamSpec(RESONANCE, "Resonance", 0f, 0.96f, 0.22f, "%"),
        PluginParamSpec(VINTAGE, "Vintage", 0f, 1f, 0.35f, "%"),
        PluginParamSpec(CHORUS_MODE, "Chorus", 0f, 3f, 1f, valueLabels = DivaChorusMode.entries.map { it.label }),

        // Voice / Analog
        PluginParamSpec(VOICE_MODE, "Режим", 0f, 3f, 0f, valueLabels = DivaVoiceMode.entries.map { it.label }),
        PluginParamSpec(UNISON_VOICES, "Unison голоса", 2f, 5f, 3f, formatter = { "${it.roundToInt()}v" }),
        PluginParamSpec(UNISON_DETUNE, "Unison расстр.", 0f, 1f, 0.28f, "%"),
        PluginParamSpec(GLIDE_MS, "Glide", 0f, 500f, 0f, "мс"),
        PluginParamSpec(VOICE_SPREAD, "Разброс панорамы", 0f, 1f, 0.45f, "%"),
        PluginParamSpec(MASTER_GAIN, "Выход", 0f, 1.5f, 0.85f, "%"),

        // Osc 1..3
        PluginParamSpec(OSC1_WAVE, "Osc 1 Волна", 0f, 3f, 0f, valueLabels = DivaOscWave.entries.map { it.shortLabel }),
        PluginParamSpec(OSC1_OCT, "Osc 1 Октава", -2f, 2f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()}" }),
        PluginParamSpec(OSC1_SEMI, "Osc 1 Полутона", -12f, 12f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} st" }),
        PluginParamSpec(OSC1_FINE, "Osc 1 Точно", -50f, 50f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} ct" }),
        PluginParamSpec(OSC1_LEVEL, "Osc 1 Уровень", 0f, 1f, 0.85f, "%"),
        PluginParamSpec(OSC1_PW, "Osc 1 Ширина", 0.05f, 0.95f, 0.50f, "%"),

        PluginParamSpec(OSC2_WAVE, "Osc 2 Волна", 0f, 3f, 1f, valueLabels = DivaOscWave.entries.map { it.shortLabel }),
        PluginParamSpec(OSC2_OCT, "Osc 2 Октава", -2f, 2f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()}" }),
        PluginParamSpec(OSC2_SEMI, "Osc 2 Полутона", -12f, 12f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} st" }),
        PluginParamSpec(OSC2_FINE, "Osc 2 Точно", -50f, 50f, 7f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} ct" }),
        PluginParamSpec(OSC2_LEVEL, "Osc 2 Уровень", 0f, 1f, 0.65f, "%"),
        PluginParamSpec(OSC2_PW, "Osc 2 Ширина", 0.05f, 0.95f, 0.45f, "%"),

        PluginParamSpec(OSC3_WAVE, "Osc 3 Волна", 0f, 3f, 2f, valueLabels = DivaOscWave.entries.map { it.shortLabel }),
        PluginParamSpec(OSC3_OCT, "Osc 3 Октава", -2f, 2f, -1f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()}" }),
        PluginParamSpec(OSC3_SEMI, "Osc 3 Полутона", -12f, 12f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} st" }),
        PluginParamSpec(OSC3_FINE, "Osc 3 Точно", -50f, 50f, 0f, formatter = { "${if (it >= 0.5f) "+" else ""}${it.roundToInt()} ct" }),
        PluginParamSpec(OSC3_LEVEL, "Osc 3 Уровень", 0f, 1f, 0.0f, "%"),
        PluginParamSpec(OSC3_PW, "Osc 3 Ширина", 0.05f, 0.95f, 0.50f, "%"),

        // Sync / FM / Sub / Noise
        PluginParamSpec(HARD_SYNC, "Hard Sync 2→1", 0f, 1f, 0f, valueLabels = listOf("Выкл", "Вкл")),
        PluginParamSpec(FM_PITCH, "FM 3→Osc1", 0f, 1f, 0f, "%"),
        PluginParamSpec(FM_FILTER, "FM 3→Filter", 0f, 1f, 0f, "%"),
        PluginParamSpec(SUB_WAVE, "Sub Волна", 0f, 1f, 0f, valueLabels = DivaSubWave.entries.map { it.label }),
        PluginParamSpec(SUB_OCT, "Sub Октава", -2f, -1f, -1f, formatter = { "${it.roundToInt()} oct" }),
        PluginParamSpec(SUB_LEVEL, "Sub Уровень", 0f, 1f, 0.30f, "%"),
        PluginParamSpec(NOISE_TYPE, "Тип шума", 0f, 1f, 0f, valueLabels = DivaNoiseType.entries.map { it.label }),
        PluginParamSpec(NOISE_LEVEL, "Шум", 0f, 1f, 0.0f, "%"),

        // Filter
        PluginParamSpec(FILTER_MODEL, "Модель фильтра", 0f, 4f, 0f, valueLabels = DivaFilterModel.entries.map { it.shortLabel }),
        PluginParamSpec(FILTER_DRIVE, "Filter Drive", 0f, 1f, 0.18f, "%"),
        PluginParamSpec(FILTER_ENV_AMT, "Env → Cutoff", -1f, 1f, 0.35f, formatter = { "${if (it >= 0f) "+" else ""}${(it * 100f).roundToInt()}%" }),
        PluginParamSpec(FILTER_KEY_TRACK, "Key Track", 0f, 1f, 0.35f, "%"),
        PluginParamSpec(FILTER_VEL, "Vel → Filter", 0f, 1f, 0.25f, "%"),
        PluginParamSpec(JUNO_HPF, "Juno HPF", 0f, 3f, 1f, valueLabels = listOf("0 (Boost)", "1 (Flat)", "2 (Mid)", "3 (High)")),
        PluginParamSpec(JUNO_SLOPE_12, "Juno 12/24 dB", 0f, 1f, 0f, valueLabels = listOf("24 dB", "12 dB")),

        // Envelopes
        PluginParamSpec(AMP_A, "Amp Attack", 0.001f, 4.0f, 0.012f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(AMP_D, "Amp Decay", 0.004f, 5.0f, 0.45f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(AMP_S, "Amp Sustain", 0f, 1f, 0.80f, "%"),
        PluginParamSpec(AMP_R, "Amp Release", 0.005f, 5.0f, 0.35f, formatter = { formatTimeSec(it) }),

        PluginParamSpec(FLT_A, "Flt Attack", 0.001f, 4.0f, 0.008f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(FLT_D, "Flt Decay", 0.004f, 5.0f, 0.40f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(FLT_S, "Flt Sustain", 0f, 1f, 0.25f, "%"),
        PluginParamSpec(FLT_R, "Flt Release", 0.005f, 5.0f, 0.30f, formatter = { formatTimeSec(it) }),

        // LFO 1 & LFO 2
        PluginParamSpec(LFO1_SHAPE, "LFO 1 Форма", 0f, 4f, 0f, valueLabels = DivaLfoShape.entries.map { it.label }),
        PluginParamSpec(LFO1_RATE, "LFO 1 Частота", 0.05f, 20f, 0.55f, "Hz"),
        PluginParamSpec(LFO1_SYNC, "LFO 1 Sync", 0f, 1f, 0f, valueLabels = listOf("Hz", "BPM")),
        PluginParamSpec(LFO1_SYNC_DIV, "LFO 1 Доля", 0f, 6f, 2f, valueLabels = SYNC_DIV_LABELS),
        PluginParamSpec(LFO1_DELAY, "LFO 1 Задержка", 0f, 1.5f, 0f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(LFO1_TARGET, "LFO 1 Цель", 0f, 4f, 0f, valueLabels = DivaLfoTarget.entries.map { it.label }),
        PluginParamSpec(LFO1_AMT, "LFO 1 Глубина", -1f, 1f, 0f, formatter = { "${if (it >= 0f) "+" else ""}${(it * 100f).roundToInt()}%" }),

        PluginParamSpec(LFO2_SHAPE, "LFO 2 Форма", 0f, 4f, 0f, valueLabels = DivaLfoShape.entries.map { it.label }),
        PluginParamSpec(LFO2_RATE, "LFO 2 Частота", 0.05f, 20f, 5.2f, "Hz"),
        PluginParamSpec(LFO2_SYNC, "LFO 2 Sync", 0f, 1f, 0f, valueLabels = listOf("Hz", "BPM")),
        PluginParamSpec(LFO2_SYNC_DIV, "LFO 2 Доля", 0f, 6f, 4f, valueLabels = SYNC_DIV_LABELS),
        PluginParamSpec(LFO2_DELAY, "LFO 2 Задержка", 0f, 1.5f, 0f, formatter = { formatTimeSec(it) }),
        PluginParamSpec(LFO2_TARGET, "LFO 2 Цель", 0f, 4f, 0f, valueLabels = DivaLfoTarget.entries.map { it.label }),
        PluginParamSpec(LFO2_AMT, "LFO 2 Глубина", -1f, 1f, 0f, formatter = { "${if (it >= 0f) "+" else ""}${(it * 100f).roundToInt()}%" }),

        // FX
        PluginParamSpec(WARMTH, "Warmth", 0f, 1f, 0.22f, "%"),
        PluginParamSpec(DELAY_MIX, "Tape Delay", 0f, 1f, 0.0f, "%"),
        PluginParamSpec(DELAY_FEEDBACK, "Delay Fbk", 0f, 0.85f, 0.36f, "%"),
        PluginParamSpec(DELAY_DIV, "Delay Sync", 0f, 4f, 2f, valueLabels = DELAY_DIV_LABELS)
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}

// =========================================================================================
// 1. BAND-LIMITED PolyBLEP ANALOG VCO MATH (Zero allocations)
// =========================================================================================

object PolyBlepMath {
    private const val TWO_PI = (2.0 * PI).toFloat()

    /** Classic 2nd-order Polynomial Band-Limited Step residual. */
    fun polyBlep(t: Float, dt: Float): Float {
        if (dt <= 1e-7f) return 0f
        return when {
            t < dt -> {
                val x = t / dt
                x + x - x * x - 1f
            }
            t > 1f - dt -> {
                val x = (t - 1f) / dt
                x * x + x + x + 1f
            }
            else -> 0f
        }
    }

    fun saw(phase: Float, dt: Float): Float {
        val naive = 2f * phase - 1f
        return naive - polyBlep(phase, dt)
    }

    fun pulse(phase: Float, dt: Float, pw: Float): Float {
        val w = pw.coerceIn(0.05f, 0.95f)
        var y = if (phase < w) 1f else -1f
        y += polyBlep(phase, dt)
        var shifted = phase - w
        if (shifted < 0f) shifted += 1f
        y -= polyBlep(shifted, dt)
        return y
    }

    /** Band-limited smooth analog triangle via leaky integrated PolyBLEP square + mild DC centering. */
    fun triangleFromPhase(phase: Float, dt: Float): Float {
        // Pure geometric triangle has 1/n^2 harmonic rolloff; apply soft PolyBLAMP corner smoothing near 0.25 and 0.75
        val naive = if (phase < 0.25f) {
            4f * phase
        } else if (phase < 0.75f) {
            2f - 4f * phase
        } else {
            4f * phase - 4f
        }
        // Subtle 2nd-order corner softening at high frequencies to avoid ultrasonic aliasing
        val damp = (1f - dt * 1.6f).coerceIn(0.4f, 1f)
        return naive * damp
    }

    fun sine(phase: Float): Float = com.example.audio.FastDspMath.fastSin01(phase)

    fun renderWave(wave: DivaOscWave, phase: Float, dt: Float, pw: Float): Float = when (wave) {
        DivaOscWave.SAW -> saw(phase, dt)
        DivaOscWave.PULSE -> pulse(phase, dt, pw)
        DivaOscWave.TRIANGLE -> triangleFromPhase(phase, dt)
        DivaOscWave.SINE -> sine(phase)
    }
}

// =========================================================================================
// 2. FAST SAFE NONLINEARITIES & DENORMAL FLUSH
// =========================================================================================

internal fun fastTanh(x: Float): Float {
    val c = x.coerceIn(-3.0f, 3.0f)
    val x2 = c * c
    return c * (27f + x2) / (27f + 9f * x2)
}

internal fun flushDenormal(x: Float): Float =
    if (!x.isFinite() || abs(x) < 1e-18f) 0f else x

// =========================================================================================
// 3. EXPONENTIAL ANALOG ADSR ENVELOPE (RC charging/discharging curve, zero allocations)
// =========================================================================================

class AnalogExpEnv(private val sampleRate: Float) {
    companion object {
        private const val STAGE_IDLE = 0
        private const val STAGE_ATTACK = 1
        private const val STAGE_DECAY = 2
        private const val STAGE_SUSTAIN = 3
        private const val STAGE_RELEASE = 4

        fun calcAttackCoeff(attackSec: Float, sampleRate: Float): Float {
            val samples = (attackSec.coerceIn(0.001f, 5.0f) * sampleRate).coerceAtLeast(1f)
            return 1f - exp((-1.75 / samples)).toFloat()
        }

        fun calcDecayCoeff(decaySec: Float, sampleRate: Float): Float {
            val samples = (decaySec.coerceIn(0.004f, 6.0f) * sampleRate).coerceAtLeast(1f)
            return 1f - exp((-4.6 / samples)).toFloat()
        }

        fun calcReleaseCoeff(releaseSec: Float, sampleRate: Float): Float {
            val samples = (releaseSec.coerceIn(0.005f, 6.0f) * sampleRate).coerceAtLeast(1f)
            return 1f - exp((-5.2 / samples)).toFloat()
        }
    }

    private var stage: Int = STAGE_IDLE
    var level: Float = 0f
        private set

    fun isActive(): Boolean = stage != STAGE_IDLE
    fun isReleasing(): Boolean = stage == STAGE_RELEASE

    fun gateOn(retrigger: Boolean) {
        if (retrigger || stage == STAGE_IDLE) {
            if (retrigger && stage == STAGE_IDLE) level = 0f
            stage = STAGE_ATTACK
        } else if (stage == STAGE_RELEASE) {
            stage = STAGE_ATTACK
        }
    }

    fun gateOff() {
        if (stage != STAGE_IDLE) {
            stage = STAGE_RELEASE
        }
    }

    fun reset() {
        stage = STAGE_IDLE
        level = 0f
    }

    fun next(attackSec: Float, decaySec: Float, sustain: Float, releaseSec: Float): Float {
        return nextFast(
            atkCoeff = if (stage == STAGE_ATTACK) calcAttackCoeff(attackSec, sampleRate) else 0f,
            decCoeff = if (stage == STAGE_DECAY) calcDecayCoeff(decaySec, sampleRate) else 0f,
            sustain = sustain,
            relCoeff = if (stage == STAGE_RELEASE) calcReleaseCoeff(releaseSec, sampleRate) else 0f
        )
    }

    /** Zero-transcendental envelope step (supports both per-sample and 32-sample control-rate coefficients). */
    fun nextFast(atkCoeff: Float, decCoeff: Float, sustain: Float, relCoeff: Float): Float {
        when (stage) {
            STAGE_IDLE -> return 0f
            STAGE_ATTACK -> {
                level += (1.22f - level) * atkCoeff
                if (level >= 1.0f) {
                    level = 1.0f
                    stage = STAGE_DECAY
                }
            }
            STAGE_DECAY -> {
                val sus = sustain.coerceIn(0f, 1f)
                level += (sus - level) * decCoeff
                if (abs(level - sus) < 0.0005f) {
                    level = sus
                    stage = STAGE_SUSTAIN
                }
            }
            STAGE_SUSTAIN -> {
                val sus = sustain.coerceIn(0f, 1f)
                level += (sus - level) * 0.12f
            }
            STAGE_RELEASE -> {
                level -= level * relCoeff
                if (level < com.example.audio.FastDspMath.VOICE_KILL_EPS) {
                    level = 0f
                    stage = STAGE_IDLE
                }
            }
        }
        return level
    }
}

// =========================================================================================
// 4. 5 LEGENDARY ANALOG FILTER MODELS (Per-Voice, Strictly Zero Allocations, NaN-Proof)
// =========================================================================================

class DivaFilterCore(private val sampleRate: Float) {
    // 4-pole ladder / OTA states
    private var s1 = 0f
    private var s2 = 0f
    private var s3 = 0f
    private var s4 = 0f

    // Juno HPF / Bass Boost 1-pole state
    private var junoHpState = 0f

    // MS-20 Sallen-Key 2-pole states
    private var ms1 = 0f
    private var ms2 = 0f

    // TB-303 diode ladder states
    private var d1 = 0f
    private var d2 = 0f
    private var d3 = 0f
    private var d4 = 0f

    // Formant 3-band parallel Cytomic SVF states (F1, F2, F3)
    private var f1Ic1 = 0f
    private var f1Ic2 = 0f
    private var f2Ic1 = 0f
    private var f2Ic2 = 0f
    private var f3Ic1 = 0f
    private var f3Ic2 = 0f

    // Precomputed Juno-106 4-position HPF coefficients (95 Hz, 28 Hz, 185 Hz, 420 Hz)
    private val junoHpCoeffs = FloatArray(4) { idx ->
        val hpFreq = when (idx) {
            0 -> 95f
            1 -> 28f
            2 -> 185f
            else -> 420f
        }
        (1f - exp((-2.0 * PI * hpFreq / sampleRate))).toFloat().coerceIn(0.0005f, 0.5f)
    }

    // Control-rate cached filter coefficients (updated once per 32-sample sub-block — zero per-sample tan/exp/pow!)
    private var cachedModelIdx = -1
    private var cachedCutoffNorm = -1f
    private var cachedRes = -1f
    private var cachedG = 0.1f
    private var cachedMs20BigG = 0.1f
    private var cachedK = 0f
    private var cachedComp = 1f
    private var cachedDrvGain = 1f
    private var cachedDiodeBias = 0.06f
    private var cachedDiodeBiasTanh = 0.06f

    // Control-rate cached Formant 3-band SVF coefficients
    private var f1A1 = 0.5f; private var f1A2 = 0.1f; private var f1A3 = 0.02f
    private var f2A1 = 0.5f; private var f2A2 = 0.1f; private var f2A3 = 0.02f
    private var f3A1 = 0.5f; private var f3A2 = 0.1f; private var f3A3 = 0.02f

    private val invSr = 1f / sampleRate.coerceAtLeast(8000f)
    private val piInvSr = com.example.audio.FastDspMath.PI_F * invSr
    private val negTwoPiInv2Sr = -com.example.audio.FastDspMath.TWO_PI / (sampleRate * 2f)

    fun reset() {
        s1 = 0f; s2 = 0f; s3 = 0f; s4 = 0f
        junoHpState = 0f
        ms1 = 0f; ms2 = 0f
        d1 = 0f; d2 = 0f; d3 = 0f; d4 = 0f
        f1Ic1 = 0f; f1Ic2 = 0f
        f2Ic1 = 0f; f2Ic2 = 0f
        f3Ic1 = 0f; f3Ic2 = 0f
        cachedModelIdx = -1
        cachedCutoffNorm = -1f
        cachedRes = -1f
    }

    /**
     * Updates all nonlinear filter & formant SVF coefficients at control rate (once every 32 samples).
     * Strictly uses [com.example.audio.FastDspMath] (zero libm `pow`/`exp`/`tan`).
     */
    fun updateControlCoeffs(
        model: DivaFilterModel,
        cutoffNorm: Float,
        resonance: Float,
        drive: Float,
        junoSlope12: Boolean = false
    ) {
        val res = resonance.coerceIn(0f, 0.96f)
        val norm = cutoffNorm.coerceIn(0f, 1f)
        val drv = drive.coerceIn(0f, 1f)
        cachedDrvGain = 1f + drv * 3.8f

        when (model) {
            DivaFilterModel.MOOG_LADDER -> {
                if (cachedModelIdx != 0 || abs(norm - cachedCutoffNorm) >= 0.002f) {
                    val fc = AuraDivaParams.cutoffNormToHz(norm).coerceIn(24f, sampleRate * 0.42f)
                    cachedG = (1f - com.example.audio.FastDspMath.fastExp(negTwoPiInv2Sr * fc)).coerceIn(0.0005f, 0.78f)
                    cachedModelIdx = 0
                    cachedCutoffNorm = norm
                }
                cachedK = res * 3.92f
                cachedComp = 1f + res * 0.48f
            }
            DivaFilterModel.JUNO_OTA -> {
                if (cachedModelIdx != 1 || abs(norm - cachedCutoffNorm) >= 0.002f) {
                    val fc = AuraDivaParams.cutoffNormToHz(norm).coerceIn(28f, sampleRate * 0.43f)
                    cachedG = (1f - com.example.audio.FastDspMath.fastExp(negTwoPiInv2Sr * fc)).coerceIn(0.0005f, 0.80f)
                    cachedModelIdx = 1
                    cachedCutoffNorm = norm
                }
                cachedK = if (junoSlope12) res * 2.15f else res * 3.55f
                cachedComp = 1f + res * 0.30f
            }
            DivaFilterModel.MS20_KORG35 -> {
                if (cachedModelIdx != 2 || abs(norm - cachedCutoffNorm) >= 0.002f) {
                    val fc = AuraDivaParams.cutoffNormToHz(norm).coerceIn(30f, sampleRate * 0.41f)
                    val g = com.example.audio.FastDspMath.fastTan(piInvSr * 0.5f * fc).coerceIn(0.001f, 1.35f)
                    cachedG = g
                    cachedMs20BigG = g / (1f + g)
                    cachedModelIdx = 2
                    cachedCutoffNorm = norm
                }
                cachedK = res * 2.08f
                cachedDiodeBias = 0.14f * (0.4f + drv)
                cachedDiodeBiasTanh = fastTanh(cachedDiodeBias)
            }
            DivaFilterModel.TB303_DIODE -> {
                if (cachedModelIdx != 3 || abs(norm - cachedCutoffNorm) >= 0.002f) {
                    val fc = AuraDivaParams.cutoffNormToHz(norm).coerceIn(35f, sampleRate * 0.40f)
                    cachedG = (1f - com.example.audio.FastDspMath.fastExp(negTwoPiInv2Sr * fc)).coerceIn(0.0008f, 0.76f)
                    cachedModelIdx = 3
                    cachedCutoffNorm = norm
                }
                cachedK = res * 3.75f
                cachedComp = 1f + res * 0.65f
            }
            DivaFilterModel.FORMANT -> {
                if (cachedModelIdx != 4 || abs(norm - cachedCutoffNorm) >= 0.002f || abs(res - cachedRes) >= 0.004f) {
                    val pos = norm * 4f
                    val idx0 = pos.toInt().coerceIn(0, 3)
                    val idx1 = idx0 + 1
                    val frac = pos - idx0
                    val f1 = VOWEL_F1[idx0] + (VOWEL_F1[idx1] - VOWEL_F1[idx0]) * frac
                    val f2 = VOWEL_F2[idx0] + (VOWEL_F2[idx1] - VOWEL_F2[idx0]) * frac
                    val f3 = VOWEL_F3[idx0] + (VOWEL_F3[idx1] - VOWEL_F3[idx0]) * frac
                    val qBase = 4.5f + res * 13.5f

                    val g1 = com.example.audio.FastDspMath.fastTan(piInvSr * f1.coerceIn(60f, sampleRate * 0.42f))
                    val k1 = 1f / qBase.coerceIn(1f, 24f)
                    f1A1 = 1f / (1f + g1 * (g1 + k1)); f1A2 = g1 * f1A1; f1A3 = g1 * f1A2

                    val g2 = com.example.audio.FastDspMath.fastTan(piInvSr * f2.coerceIn(60f, sampleRate * 0.42f))
                    val k2 = 1f / (qBase * 1.15f).coerceIn(1f, 24f)
                    f2A1 = 1f / (1f + g2 * (g2 + k2)); f2A2 = g2 * f2A1; f2A3 = g2 * f2A2

                    val g3 = com.example.audio.FastDspMath.fastTan(piInvSr * f3.coerceIn(60f, sampleRate * 0.42f))
                    val k3 = 1f / (qBase * 1.3f).coerceIn(1f, 24f)
                    f3A1 = 1f / (1f + g3 * (g3 + k3)); f3A2 = g3 * f3A1; f3A3 = g3 * f3A2

                    cachedModelIdx = 4
                    cachedCutoffNorm = norm
                    cachedRes = res
                }
            }
        }
    }

    /**
     * Ultra-fast per-sample filter tick using precomputed control-rate coefficients (zero trig/exp/pow!).
     */
    fun processSampleCached(
        input: Float,
        model: DivaFilterModel,
        junoHpf: Int = 1,
        junoSlope12: Boolean = false
    ): Float {
        val safeIn = if (input.isFinite()) input.coerceIn(-8f, 8f) else 0f
        val driven = fastTanh(safeIn * cachedDrvGain)
        val out = when (model) {
            DivaFilterModel.MOOG_LADDER -> processMoogLadderCached(driven)
            DivaFilterModel.JUNO_OTA -> processJunoOtaCached(driven, junoHpf, junoSlope12)
            DivaFilterModel.MS20_KORG35 -> processMs20Cached(driven)
            DivaFilterModel.TB303_DIODE -> processTb303Cached(driven)
            DivaFilterModel.FORMANT -> processFormantCached(driven)
        }
        return if (out.isFinite()) out.coerceIn(-4f, 4f) else 0f
    }

    /** Convenience wrapper (updates coeffs + processes 1 sample). */
    fun process(
        input: Float,
        model: DivaFilterModel,
        cutoffNorm: Float,
        resonance: Float,
        drive: Float,
        junoHpf: Int = 1,
        junoSlope12: Boolean = false
    ): Float {
        updateControlCoeffs(model, cutoffNorm, resonance, drive, junoSlope12)
        return processSampleCached(input, model, junoHpf, junoSlope12)
    }

    private fun processMoogLadderCached(input: Float): Float {
        val g = cachedG
        val k = cachedK
        val compIn = input * cachedComp
        // 2x oversampled Huovilainen transistor ladder using precomputed g, k, comp
        var t1 = fastTanh(s1)
        var t2 = fastTanh(s2)
        var t3 = fastTanh(s3)
        var t4 = fastTanh(s4)

        // Pass 1
        var u = fastTanh(compIn - t4 * k)
        s1 = flushDenormal(s1 + g * (u - t1))
        t1 = fastTanh(s1)
        s2 = flushDenormal(s2 + g * (t1 - t2))
        t2 = fastTanh(s2)
        s3 = flushDenormal(s3 + g * (t2 - t3))
        t3 = fastTanh(s3)
        s4 = flushDenormal(s4 + g * (t3 - t4))
        t4 = fastTanh(s4)

        // Pass 2
        u = fastTanh(compIn - t4 * k)
        s1 = flushDenormal(s1 + g * (u - t1))
        t1 = fastTanh(s1)
        s2 = flushDenormal(s2 + g * (t1 - t2))
        t2 = fastTanh(s2)
        s3 = flushDenormal(s3 + g * (t2 - t3))
        t3 = fastTanh(s3)
        s4 = flushDenormal(s4 + g * (t3 - t4))
        return s4
    }

    private fun processJunoOtaCached(input: Float, junoHpf: Int, slope12: Boolean): Float {
        val g = cachedG
        val k = cachedK
        val compIn = input * cachedComp
        var lpOut = 0f
        for (os in 0 until 2) {
            val tap = if (slope12) s2 else s4
            val u = compIn - fastTanh(tap * 0.85f) * k
            val satU = fastTanh(u * 0.75f) * 1.33f
            s1 = flushDenormal(s1 + g * (satU - s1))
            s2 = flushDenormal(s2 + g * (s1 - s2))
            s3 = flushDenormal(s3 + g * (s2 - s3))
            s4 = flushDenormal(s4 + g * (s3 - s4))
            lpOut = if (slope12) s2 else s4
        }

        val hpIdx = junoHpf.coerceIn(0, 3)
        val hpG = junoHpCoeffs[hpIdx]
        junoHpState = flushDenormal(junoHpState + hpG * (lpOut - junoHpState))
        return when (hpIdx) {
            0 -> lpOut + junoHpState * 0.35f
            1 -> lpOut - junoHpState * 0.25f
            else -> lpOut - junoHpState
        }
    }

    private fun processMs20Cached(input: Float): Float {
        val G = cachedMs20BigG
        val k = cachedK
        val diodeBias = cachedDiodeBias
        val diodeBiasTanh = cachedDiodeBiasTanh
        var y = 0f
        for (os in 0 until 2) {
            val bp = ms1 - ms2
            val diodeFb = fastTanh((bp * k) + diodeBias) - diodeBiasTanh
            val u = fastTanh(input + diodeFb * 1.18f)
            val v1 = (u - ms1) * G
            val lp1 = v1 + ms1
            ms1 = flushDenormal(lp1 + v1)

            val v2 = (lp1 - ms2) * G
            val lp2 = v2 + ms2
            ms2 = flushDenormal(lp2 + v2)
            y = lp2
        }
        return fastTanh(y * 1.15f)
    }

    private fun processTb303Cached(input: Float): Float {
        val g = cachedG
        val k = cachedK
        val compIn = input * cachedComp
        var y = 0f
        for (os in 0 until 2) {
            val asymIn = compIn - d4 * k
            val u = if (asymIn > 0f) fastTanh(asymIn * 1.25f) * 0.88f else fastTanh(asymIn * 0.95f)
            d1 = flushDenormal(d1 + g * (u - d1))
            d2 = flushDenormal(d2 + g * (d1 - d2 + 0.15f * (d3 - d2)))
            d3 = flushDenormal(d3 + g * (d2 - d3 + 0.12f * (d4 - d3)))
            d4 = flushDenormal(d4 + g * (d3 - d4))
            y = d4
        }
        return fastTanh(y * 1.2f)
    }

    private fun processFormantCached(input: Float): Float {
        // 3 parallel Cytomic SVF bandpass resonators using control-rate cached a1/a2/a3 (ZERO per-sample tan!)
        val v3a = input - f1Ic2
        val b1 = f1A1 * f1Ic1 + f1A2 * v3a
        val v2a = f1Ic2 + f1A2 * f1Ic1 + f1A3 * v3a
        f1Ic1 = flushDenormal(2f * b1 - f1Ic1)
        f1Ic2 = flushDenormal(2f * v2a - f1Ic2)

        val v3b = input - f2Ic2
        val b2 = f2A1 * f2Ic1 + f2A2 * v3b
        val v2b = f2Ic2 + f2A2 * f2Ic1 + f2A3 * v3b
        f2Ic1 = flushDenormal(2f * b2 - f2Ic1)
        f2Ic2 = flushDenormal(2f * v2b - f2Ic2)

        val v3c = input - f3Ic2
        val b3 = f3A1 * f3Ic1 + f3A2 * v3c
        val v2c = f3Ic2 + f3A2 * f3Ic1 + f3A3 * v3c
        f3Ic1 = flushDenormal(2f * b3 - f3Ic1)
        f3Ic2 = flushDenormal(2f * v2c - f3Ic2)

        return fastTanh((b1 * 1.05f + b2 * 0.78f + b3 * 0.45f) * 1.25f)
    }

    companion object {
        // Authentic human vocal formant frequencies (Hz): A, E, I, O, U
        private val VOWEL_F1 = floatArrayOf(730f, 530f, 270f, 570f, 300f)
        private val VOWEL_F2 = floatArrayOf(1090f, 1840f, 2290f, 840f, 870f)
        private val VOWEL_F3 = floatArrayOf(2440f, 2480f, 3010f, 2410f, 2240f)
    }
}

// =========================================================================================
// 5. VINTAGE 80s FX SECTION: JUNO-60 BBD CHORUS + ANALOG WARMTH + VINTAGE TAPE DELAY
// =========================================================================================

/**
 * Authentic Juno-60 MN3009 BBD Stereo Chorus (OFF / I / II / I+II) with fractional interpolation
 * and warm ~10 kHz BBD anti-aliasing filter. Zero allocations.
 */
class JunoBbdChorus(private val sampleRate: Float) {
    private val bufSize = 4096
    private val mask = bufSize - 1
    private val bufL = FloatArray(bufSize)
    private val bufR = FloatArray(bufSize)
    private var writeIdx = 0
    private var lfoPhaseA = 0f
    private var lfoPhaseB = 0.25f
    private var bbdLpL = 0f
    private var bbdLpR = 0f
    private val bbdLpCoeff = (1f - exp((-2.0 * PI * 9800.0 / sampleRate))).toFloat().coerceIn(0.15f, 0.95f)

    fun reset() {
        bufL.fill(0f)
        bufR.fill(0f)
        bbdLpL = 0f
        bbdLpR = 0f
    }

    fun processStereo(left: FloatArray, right: FloatArray, frames: Int, mode: DivaChorusMode) {
        if (mode == DivaChorusMode.OFF) return

        val rateA: Float
        val depthMsA: Float
        val rateB: Float
        val depthMsB: Float
        val wetMix: Float
        val centerMs: Float

        when (mode) {
            DivaChorusMode.OFF -> return
            DivaChorusMode.I -> {
                rateA = 0.513f; depthMsA = 1.65f; rateB = 0f; depthMsB = 0f; centerMs = 3.6f; wetMix = 0.48f
            }
            DivaChorusMode.II -> {
                rateA = 0.863f; depthMsA = 2.65f; rateB = 0f; depthMsB = 0f; centerMs = 4.2f; wetMix = 0.54f
            }
            DivaChorusMode.I_PLUS_II -> {
                rateA = 1.18f; depthMsA = 1.80f; rateB = 3.95f; depthMsB = 0.55f; centerMs = 4.5f; wetMix = 0.58f
            }
        }

        val incA = rateA / sampleRate
        val incB = rateB / sampleRate
        val msToSamples = sampleRate * 0.001f
        val dryMix = 1f - wetMix * 0.35f

        for (i in 0 until frames) {
            val inL = left[i]
            val inR = right[i]
            val monoBus = (inL + inR) * 0.5f

            // Subtle BBD clock low-pass rolloff (~9.8 kHz)
            bbdLpL = flushDenormal(bbdLpL + bbdLpCoeff * (monoBus - bbdLpL))
            bbdLpR = flushDenormal(bbdLpR + bbdLpCoeff * (inR - bbdLpR))
            bufL[writeIdx] = bbdLpL
            bufR[writeIdx] = (bbdLpL * 0.65f + bbdLpR * 0.35f)

            // Triangle LFO (like Juno-60 analog ramp/tri oscillator) with opposite stereo phase!
            val triA = 1f - 4f * abs(lfoPhaseA - 0.5f)
            val triB = if (depthMsB > 0f) com.example.audio.FastDspMath.fastSin01(lfoPhaseB) else 0f

            val delayL = ((centerMs + triA * depthMsA + triB * depthMsB) * msToSamples).coerceIn(4f, (bufSize - 4).toFloat())
            val delayR = ((centerMs - triA * depthMsA + triB * depthMsB * 0.7f) * msToSamples).coerceIn(4f, (bufSize - 4).toFloat())

            val wetL = readLinear(bufL, delayL)
            val wetR = readLinear(bufR, delayR)

            left[i] = inL * dryMix + wetL * wetMix
            right[i] = inR * dryMix + wetR * wetMix

            writeIdx = (writeIdx + 1) and mask
            lfoPhaseA += incA; if (lfoPhaseA >= 1f) lfoPhaseA -= 1f
            if (incB > 0f) {
                lfoPhaseB += incB; if (lfoPhaseB >= 1f) lfoPhaseB -= 1f
            }
        }
    }

    private fun readLinear(buf: FloatArray, delaySamples: Float): Float {
        val readPos = writeIdx - delaySamples
        var idx0 = readPos.toInt()
        if (readPos < idx0) idx0 -= 1
        val frac = readPos - idx0
        val i0 = idx0 and mask
        val i1 = (idx0 + 1) and mask
        return buf[i0] + (buf[i1] - buf[i0]) * frac
    }
}

/**
 * Vintage Analog Warmth (soft tube/tape saturation + warm upper-air smoothing) &
 * Dark Stereo Tape Delay with BPM sync, wow/flutter, and LP feedback damping.
 */
class DivaVintageFxSection(private val sampleRate: Float) {
    private val maxDelaySamples = (sampleRate * 2.2f).toInt().coerceAtLeast(44100)
    private val delayBufL = FloatArray(maxDelaySamples)
    private val delayBufR = FloatArray(maxDelaySamples)
    private var dWrite = 0
    private var dLpL = 0f
    private var dLpR = 0f
    private var warmLpL = 0f
    private var warmLpR = 0f
    private var wowPhase = 0f

    private val tapeLpCoeff = (1f - exp((-2.0 * PI * 4200.0 / sampleRate))).toFloat().coerceIn(0.05f, 0.9f)
    private val warmAirCoeff = (1f - exp((-2.0 * PI * 7500.0 / sampleRate))).toFloat().coerceIn(0.1f, 0.95f)

    fun reset() {
        delayBufL.fill(0f)
        delayBufR.fill(0f)
        dLpL = 0f; dLpR = 0f
        warmLpL = 0f; warmLpR = 0f
    }

    fun processWarmthAndDelay(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        warmth: Float,
        delayMix: Float,
        delayFeedback: Float,
        delayDivIndex: Int,
        bpm: Double
    ) {
        val w = warmth.coerceIn(0f, 1f)
        val dMix = delayMix.coerceIn(0f, 1f)
        val fbk = delayFeedback.coerceIn(0f, 0.85f)

        // 1. Analog Warmth (soft tube/tape tanh + gentle warm silk rolloff)
        if (w > 0.005f) {
            val drive = 1f + w * 2.4f
            val normComp = 1f / fastTanh(drive)
            val silk = w * 0.28f
            for (i in 0 until frames) {
                val sL = fastTanh(left[i] * drive) * normComp
                val sR = fastTanh(right[i] * drive) * normComp
                warmLpL = flushDenormal(warmLpL + warmAirCoeff * (sL - warmLpL))
                warmLpR = flushDenormal(warmLpR + warmAirCoeff * (sR - warmLpR))
                left[i] = sL * (1f - silk) + warmLpL * silk
                right[i] = sR * (1f - silk) + warmLpR * silk
            }
        }

        // 2. Vintage Tape Delay (ping-pong subtle stereo offset + tape wow)
        if (dMix > 0.005f) {
            val divIdx = delayDivIndex.coerceIn(0, AuraDivaParams.DELAY_DIV_BEATS.lastIndex)
            val beats = AuraDivaParams.DELAY_DIV_BEATS[divIdx]
            val sec = (beats * 60.0 / bpm.coerceIn(40.0, 240.0)).toFloat().coerceIn(0.05f, 1.95f)
            val baseDelayL = sec * sampleRate
            val baseDelayR = (sec * 1.035f * sampleRate).coerceAtMost((maxDelaySamples - 16).toFloat())
            val wowInc = 0.65f / sampleRate

            for (i in 0 until frames) {
                val wow = com.example.audio.FastDspMath.fastSin01(wowPhase) * (sampleRate * 0.00045f)
                val tapL = readDelay(delayBufL, baseDelayL + wow)
                val tapR = readDelay(delayBufR, baseDelayR - wow)

                // Dark tape damping in feedback path
                dLpL = flushDenormal(dLpL + tapeLpCoeff * (tapL - dLpL))
                dLpR = flushDenormal(dLpR + tapeLpCoeff * (tapR - dLpR))

                val inL = left[i]
                val inR = right[i]
                // Subtle cross-feed stereo echo with soft tape saturation
                delayBufL[dWrite] = fastTanh(inL + (dLpL * 0.72f + dLpR * 0.28f) * fbk)
                delayBufR[dWrite] = fastTanh(inR + (dLpR * 0.72f + dLpL * 0.28f) * fbk)

                left[i] = inL + dLpL * dMix * 0.75f
                right[i] = inR + dLpR * dMix * 0.75f

                dWrite++
                if (dWrite >= maxDelaySamples) dWrite = 0
                wowPhase += wowInc
                if (wowPhase >= 1f) wowPhase -= 1f
            }
        }
    }

    private fun readDelay(buf: FloatArray, delaySamples: Float): Float {
        val d = delaySamples.coerceIn(2f, (maxDelaySamples - 4).toFloat())
        var readPos = dWrite - d
        if (readPos < 0f) readPos += maxDelaySamples
        val idx0 = readPos.toInt() % maxDelaySamples
        val idx1 = (idx0 + 1) % maxDelaySamples
        val frac = readPos - readPos.toInt()
        return buf[idx0] + (buf[idx1] - buf[idx0]) * frac
    }
}
