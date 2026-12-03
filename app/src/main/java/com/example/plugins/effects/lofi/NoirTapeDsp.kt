package com.example.plugins.effects.lofi

import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Parameter IDs, enums, 10 calibrated retro/noir presets, and 6 zero-allocation DSP modules
 * for **NoirTape** (`aura_noir_tape`) — inspired by XLN Audio RC-20 Retro Color.
 */

enum class NoirNoiseType(val index: Int, val label: String, val shortLabel: String) {
    VINYL_CRACKLE(0, "Vinyl Crackle", "Vinyl"),
    RAIN_WINDOW(1, "Rain Window", "Rain"),
    TAPE_HISS(2, "Tape Hiss", "Hiss");

    companion object {
        fun fromParam(v: Float): NoirNoiseType = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class NoirDistortType(val index: Int, val label: String) {
    TUBE(0, "Tube"),
    TAPE(1, "Tape"),
    CRUNCH(2, "Crunch");

    companion object {
        fun fromParam(v: Float): NoirDistortType = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

object NoirTapeParams {
    // Master Strip
    const val MAGNITUDE = "magnitude"          // 0..1 (global macro scaler for all 6 modules)
    const val TONE_LOW_CUT = "tone_low_cut"    // 0..1 (20..1200 Hz log)
    const val TONE_HIGH_CUT = "tone_high_cut"  // 0..1 (1200..20000 Hz log)
    const val OUTPUT_GAIN = "output_gain"      // 0..1.5

    // Module 1: NOISE (Procedural Vinyl / Rain / Tape Hiss + Follow)
    const val NOISE_ON = "noise_on"            // 0/1
    const val NOISE_AMT = "noise_amt"          // 0..1
    const val NOISE_TYPE = "noise_type"        // 0..2
    const val NOISE_FOLLOW = "noise_follow"    // 0/1

    // Module 2: WOBBLE (Wow + Flutter)
    const val WOBBLE_ON = "wobble_on"          // 0/1
    const val WOBBLE_AMT = "wobble_amt"        // 0..1
    const val WOBBLE_FLUTTER = "wobble_flutter" // 0..1 (balance Wow <-> Flutter)
    const val WOBBLE_STEREO = "wobble_stereo"  // 0/1

    // Module 3: DISTORT (Tube / Tape / Crunch)
    const val DISTORT_ON = "distort_on"        // 0/1
    const val DISTORT_AMT = "distort_amt"      // 0..1
    const val DISTORT_TYPE = "distort_type"    // 0..2

    // Module 4: DIGITAL (Sample-rate + Bit-depth + Smooth LP)
    const val DIGITAL_ON = "digital_on"        // 0/1
    const val DIGITAL_AMT = "digital_amt"      // 0..1
    const val DIGITAL_SMOOTH = "digital_smooth" // 0..1

    // Module 5: SPACE (Compact dark spring/room reverb)
    const val SPACE_ON = "space_on"            // 0/1
    const val SPACE_AMT = "space_amt"          // 0..1
    const val SPACE_STEREO = "space_stereo"    // 0=Mono, 1=Stereo

    // Module 6: MAGNETIC (Tape Wear / Dropouts)
    const val MAGNETIC_ON = "magnetic_on"      // 0/1
    const val MAGNETIC_AMT = "magnetic_amt"    // 0..1
    const val MAGNETIC_WEAR = "magnetic_wear"  // 0..1 (dropout rate/intensity)

    fun lowCutNormToHz(norm: Float): Float =
        (20.0 * (60.0).pow(norm.coerceIn(0f, 1f).toDouble())).toFloat() // 20..1200 Hz

    fun hzToLowCutNorm(hz: Float): Float =
        (ln(hz.coerceIn(20f, 1200f) / 20.0) / ln(60.0)).toFloat().coerceIn(0f, 1f)

    fun highCutNormToHz(norm: Float): Float =
        (1200.0 * (16.6667).pow(norm.coerceIn(0f, 1f).toDouble())).toFloat() // 1200..20000 Hz

    fun hzToHighCutNorm(hz: Float): Float =
        (ln(hz.coerceIn(1200f, 20000f) / 1200.0) / ln(16.6667)).toFloat().coerceIn(0f, 1f)

    fun formatFreqHz(hz: Float): String =
        if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else "${hz.roundToInt()} Hz"

    val allSpecs: List<PluginParamSpec> = listOf(
        // Quick tile 4: Magnitude, Wobble, Noise, Distort
        PluginParamSpec(MAGNITUDE, "Magnitude", 0f, 1f, 0.78f, "%"),
        PluginParamSpec(WOBBLE_AMT, "Wobble", 0f, 1f, 0.34f, "%"),
        PluginParamSpec(NOISE_AMT, "Noise", 0f, 1f, 0.28f, "%"),
        PluginParamSpec(DISTORT_AMT, "Distort", 0f, 1f, 0.26f, "%"),

        // Module toggles & sub-params
        PluginParamSpec(NOISE_ON, "Noise Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(NOISE_TYPE, "Тип шума", 0f, 2f, 0f, valueLabels = NoirNoiseType.entries.map { it.shortLabel }),
        PluginParamSpec(NOISE_FOLLOW, "Noise Follow", 0f, 1f, 1f, valueLabels = listOf("Const", "Follow")),

        PluginParamSpec(WOBBLE_ON, "Wobble Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(WOBBLE_FLUTTER, "Flutter", 0f, 1f, 0.35f, "%"),
        PluginParamSpec(WOBBLE_STEREO, "Wobble Stereo", 0f, 1f, 1f, valueLabels = listOf("Mono", "Stereo")),

        PluginParamSpec(DISTORT_ON, "Distort Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(DISTORT_TYPE, "Тип сатурации", 0f, 2f, 1f, valueLabels = NoirDistortType.entries.map { it.label }),

        PluginParamSpec(DIGITAL_ON, "Digital Вкл", 0f, 1f, 0f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(DIGITAL_AMT, "Digital", 0f, 1f, 0.25f, "%"),
        PluginParamSpec(DIGITAL_SMOOTH, "Smooth", 0f, 1f, 0.65f, "%"),

        PluginParamSpec(SPACE_ON, "Space Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(SPACE_AMT, "Space", 0f, 1f, 0.22f, "%"),
        PluginParamSpec(SPACE_STEREO, "Space Width", 0f, 1f, 1f, valueLabels = listOf("Mono", "Stereo")),

        PluginParamSpec(MAGNETIC_ON, "Magnetic Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")),
        PluginParamSpec(MAGNETIC_AMT, "Magnetic", 0f, 1f, 0.24f, "%"),
        PluginParamSpec(MAGNETIC_WEAR, "Wear", 0f, 1f, 0.35f, "%"),

        // Master Tone & Output
        PluginParamSpec(TONE_LOW_CUT, "LowCut", 0f, 1f, hzToLowCutNorm(65f), formatter = { formatFreqHz(lowCutNormToHz(it)) }),
        PluginParamSpec(TONE_HIGH_CUT, "HighCut", 0f, 1f, hzToHighCutNorm(11500f), formatter = { formatFreqHz(highCutNormToHz(it)) }),
        PluginParamSpec(OUTPUT_GAIN, "Output", 0f, 1.5f, 1.0f, "%")
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}

object NoirTapePresets {

    private fun build(overrides: Map<String, Float>): Map<String, Float> {
        val m = LinkedHashMap(NoirTapeParams.defaultParams())
        // Start modules clean unless enabled by preset
        m[NoirTapeParams.NOISE_ON] = 0f
        m[NoirTapeParams.WOBBLE_ON] = 0f
        m[NoirTapeParams.DISTORT_ON] = 0f
        m[NoirTapeParams.DIGITAL_ON] = 0f
        m[NoirTapeParams.SPACE_ON] = 0f
        m[NoirTapeParams.MAGNETIC_ON] = 0f
        m[NoirTapeParams.MAGNITUDE] = 0.85f
        m[NoirTapeParams.TONE_LOW_CUT] = NoirTapeParams.hzToLowCutNorm(45f)
        m[NoirTapeParams.TONE_HIGH_CUT] = NoirTapeParams.hzToHighCutNorm(14000f)
        m[NoirTapeParams.OUTPUT_GAIN] = 1.0f
        m.putAll(overrides)
        return m
    }

    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "noir_1948_detective",
            name = "Noir 1948 Detective",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.88f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.VINYL_CRACKLE.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.36f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.34f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.30f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TUBE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.32f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.28f,
                NoirTapeParams.SPACE_STEREO to 0f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.34f,
                NoirTapeParams.MAGNETIC_WEAR to 0.42f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(180f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(4600f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_vinyl_piano_warmth",
            name = "Vinyl Piano Warmth",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.80f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.VINYL_CRACKLE.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.28f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.22f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.20f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TUBE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.24f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.20f,
                NoirTapeParams.SPACE_STEREO to 1f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(65f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(9200f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_midnight_rain_lofi",
            name = "Midnight Rain Lo-Fi",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.90f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.RAIN_WINDOW.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.44f,
                NoirTapeParams.NOISE_FOLLOW to 0f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.40f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.28f,
                NoirTapeParams.WOBBLE_STEREO to 1f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TAPE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.22f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.34f,
                NoirTapeParams.SPACE_STEREO to 1f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.26f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(95f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(5400f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_vhs_dreamcore",
            name = "VHS Dreamcore",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.92f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.TAPE_HISS.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.32f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.68f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.55f,
                NoirTapeParams.WOBBLE_STEREO to 1f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TAPE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.36f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.42f,
                NoirTapeParams.SPACE_STEREO to 1f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.54f,
                NoirTapeParams.MAGNETIC_WEAR to 0.62f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(120f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(6200f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_jazz_club_cassette",
            name = "Jazz Club Cassette",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.82f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.TAPE_HISS.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.24f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.26f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.42f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TAPE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.34f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.26f,
                NoirTapeParams.SPACE_STEREO to 1f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.20f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(75f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(8400f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_broken_radio_intro",
            name = "Broken Radio Intro",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.95f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.VINYL_CRACKLE.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.42f,
                NoirTapeParams.NOISE_FOLLOW to 0f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.30f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.CRUNCH.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.56f,
                NoirTapeParams.DIGITAL_ON to 1f,
                NoirTapeParams.DIGITAL_AMT to 0.35f,
                NoirTapeParams.DIGITAL_SMOOTH to 0.55f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.62f,
                NoirTapeParams.MAGNETIC_WEAR to 0.72f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(420f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(2400f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_warm_tape_glue",
            name = "Warm Tape Glue",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.65f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.12f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.25f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TAPE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.32f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.12f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(32f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(14500f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_dusty_hiphop_drums",
            name = "Dusty Hip-Hop Drums",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.86f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.VINYL_CRACKLE.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.34f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.CRUNCH.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.44f,
                NoirTapeParams.DIGITAL_ON to 1f,
                NoirTapeParams.DIGITAL_AMT to 0.42f,
                NoirTapeParams.DIGITAL_SMOOTH to 0.68f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.18f,
                NoirTapeParams.SPACE_STEREO to 0f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(50f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(8800f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_synthwave_analog_age",
            name = "Synthwave Analog Age",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.80f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.TAPE_HISS.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.18f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.36f,
                NoirTapeParams.WOBBLE_FLUTTER to 0.45f,
                NoirTapeParams.WOBBLE_STEREO to 1f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TUBE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.30f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.25f,
                NoirTapeParams.SPACE_STEREO to 1f,
                NoirTapeParams.MAGNETIC_ON to 1f,
                NoirTapeParams.MAGNETIC_AMT to 0.24f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(55f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(11000f)
            ))
        ),
        AuraPluginPreset(
            id = "noir_subtle_vintage_polish",
            name = "Subtle Vintage Polish",
            params = build(mapOf(
                NoirTapeParams.MAGNITUDE to 0.50f,
                NoirTapeParams.NOISE_ON to 1f,
                NoirTapeParams.NOISE_TYPE to NoirNoiseType.TAPE_HISS.index.toFloat(),
                NoirTapeParams.NOISE_AMT to 0.12f,
                NoirTapeParams.NOISE_FOLLOW to 1f,
                NoirTapeParams.WOBBLE_ON to 1f,
                NoirTapeParams.WOBBLE_AMT to 0.14f,
                NoirTapeParams.WOBBLE_STEREO to 1f,
                NoirTapeParams.DISTORT_ON to 1f,
                NoirTapeParams.DISTORT_TYPE to NoirDistortType.TUBE.index.toFloat(),
                NoirTapeParams.DISTORT_AMT to 0.20f,
                NoirTapeParams.SPACE_ON to 1f,
                NoirTapeParams.SPACE_AMT to 0.14f,
                NoirTapeParams.TONE_LOW_CUT to NoirTapeParams.hzToLowCutNorm(36f),
                NoirTapeParams.TONE_HIGH_CUT to NoirTapeParams.hzToHighCutNorm(15500f)
            ))
        )
    )
}

internal fun noirFastTanh(x: Float): Float {
    val c = x.coerceIn(-3.0f, 3.0f)
    val x2 = c * c
    return c * (27f + x2) / (27f + 9f * x2)
}

internal fun noirFlush(x: Float): Float =
    if (!x.isFinite() || abs(x) < 1e-18f) 0f else x

// =========================================================================================
// MODULE 1: PROCEDURAL NOISE GENERATOR (Vinyl Crackle / Rain Window / Tape Hiss + Follow)
// =========================================================================================

internal class NoirNoiseModule(private val sampleRate: Float) {
    private var rngL = 0x2468ACE1
    private var rngR = 0x9E3779B9.toInt()
    private var envFollow = 0f

    // Pink / shaping filter states
    private var dustLpL = 0f; private var dustLpR = 0f
    private var crackleDecayL = 0f; private var crackleDecayR = 0f
    private var rainLpL = 0f; private var rainLpR = 0f
    private var rainHpL = 0f; private var rainHpR = 0f
    private var dropResL = 0f; private var dropResR = 0f
    private var hissHpL = 0f; private var hissHpR = 0f
    private var hissLpL = 0f; private var hissLpR = 0f

    private val envAtk = (1f - exp((-1.0 / (0.015 * sampleRate)))).toFloat()
    private val envRel = (1f - exp((-1.0 / (0.28 * sampleRate)))).toFloat()
    private val rainLpCoeff = (1f - exp((-2.0 * PI * 1950.0 / sampleRate))).toFloat()
    private val rainHpCoeff = (1f - exp((-2.0 * PI * 310.0 / sampleRate))).toFloat()
    private val hissHpCoeff = (1f - exp((-2.0 * PI * 2400.0 / sampleRate))).toFloat()
    private val hissLpCoeff = (1f - exp((-2.0 * PI * 11500.0 / sampleRate))).toFloat()

    fun reset() {
        envFollow = 0f
        dustLpL = 0f; dustLpR = 0f
        crackleDecayL = 0f; crackleDecayR = 0f
        rainLpL = 0f; rainLpR = 0f; rainHpL = 0f; rainHpR = 0f
        dropResL = 0f; dropResR = 0f
        hissHpL = 0f; hissHpR = 0f; hissLpL = 0f; hissLpR = 0f
    }

    fun nextStereo(
        inL: Float,
        inR: Float,
        type: NoirNoiseType,
        amount: Float,
        follow: Boolean,
        outPair: FloatArray
    ): Float {
        val inEnv = maxOf(abs(inL), abs(inR))
        val c = if (inEnv > envFollow) envAtk else envRel
        envFollow = noirFlush(envFollow + c * (inEnv - envFollow))

        val followGain = if (follow) {
            (envFollow * 4.2f).coerceIn(0f, 1f)
        } else {
            1f
        }
        val gain = amount * followGain
        if (gain <= 0.0005f) {
            outPair[0] = 0f; outPair[1] = 0f
            return 0f
        }

        val wL = nextRandL()
        val wR = nextRandR()

        val nL: Float
        val nR: Float
        when (type) {
            NoirNoiseType.VINYL_CRACKLE -> {
                // Soft warm surface dust
                dustLpL = noirFlush(dustLpL + 0.14f * (wL - dustLpL))
                dustLpR = noirFlush(dustLpR + 0.14f * (wR - dustLpR))
                // Rare stochastic needle crackle & soft vinyl pops
                val rPop = abs(nextRandL())
                if (rPop > 0.9992f) {
                    val popAmp = (0.35f + (rPop - 0.9992f) * 750f).coerceAtMost(0.95f) * if (wL >= 0f) 1f else -1f
                    crackleDecayL += popAmp
                    crackleDecayR += popAmp * 0.72f
                } else if (rPop > 0.9975f) {
                    crackleDecayR += (if (wR >= 0f) 0.18f else -0.18f)
                }
                crackleDecayL = noirFlush(crackleDecayL * 0.76f)
                crackleDecayR = noirFlush(crackleDecayR * 0.76f)
                nL = (dustLpL * 0.09f + crackleDecayL * 0.42f)
                nR = (dustLpR * 0.09f + crackleDecayR * 0.42f)
            }

            NoirNoiseType.RAIN_WINDOW -> {
                // Soft stereo filtered night rain patter + occasional window droplets
                rainLpL = noirFlush(rainLpL + rainLpCoeff * (wL - rainLpL))
                rainLpR = noirFlush(rainLpR + rainLpCoeff * (wR - rainLpR))
                rainHpL = noirFlush(rainHpL + rainHpCoeff * (rainLpL - rainHpL))
                rainHpR = noirFlush(rainHpR + rainHpCoeff * (rainLpR - rainHpR))
                val rDrop = abs(nextRandR())
                if (rDrop > 0.9985f) {
                    dropResL += wL * 0.25f
                } else if (rDrop > 0.9972f) {
                    dropResR += wR * 0.25f
                }
                dropResL = noirFlush(dropResL * 0.92f)
                dropResR = noirFlush(dropResR * 0.92f)
                nL = (rainLpL - rainHpL) * 0.24f + dropResL * 0.18f
                nR = (rainLpR - rainHpR) * 0.24f + dropResR * 0.18f
            }

            NoirNoiseType.TAPE_HISS -> {
                hissHpL = noirFlush(hissHpL + hissHpCoeff * (wL - hissHpL))
                hissHpR = noirFlush(hissHpR + hissHpCoeff * (wR - hissHpR))
                hissLpL = noirFlush(hissLpL + hissLpCoeff * ((wL - hissHpL) - hissLpL))
                hissLpR = noirFlush(hissLpR + hissLpCoeff * ((wR - hissHpR) - hissLpR))
                nL = hissLpL * 0.14f
                nR = hissLpR * 0.14f
            }
        }

        val outL = nL * gain
        val outR = nR * gain
        outPair[0] = outL
        outPair[1] = outR
        return maxOf(abs(outL), abs(outR))
    }

    private fun nextRandL(): Float {
        var x = rngL
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rngL = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }

    private fun nextRandR(): Float {
        var x = rngR
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rngR = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }
}

// =========================================================================================
// MODULE 2: WOBBLE (Analog Tape Wow 0.4–1.4 Hz + Flutter 4–8 Hz Fractional Delay)
// =========================================================================================

internal class NoirWobbleModule(private val sampleRate: Float) {
    private val bufSize = 2048
    private val mask = bufSize - 1
    private val bufL = FloatArray(bufSize)
    private val bufR = FloatArray(bufSize)
    private var wIdx = 0

    private var wowPhase = 0f
    private var flutterPhase = 0f
    private var driftPhase = 0.27f

    fun reset() {
        bufL.fill(0f); bufR.fill(0f); wIdx = 0
    }

    fun processSample(
        inL: Float,
        inR: Float,
        amount: Float,
        flutterBalance: Float,
        stereo: Boolean,
        outPair: FloatArray
    ): Float {
        bufL[wIdx] = inL
        bufR[wIdx] = inR

        // Organic slightly drifting Wow (0.5..1.25 Hz) + Flutter (4.8..7.6 Hz)
        val drift = sin(driftPhase * (2.0 * PI)).toFloat()
        val wowHz = 0.72f + drift * 0.28f
        val flutterHz = 5.8f + drift * 1.1f

        wowPhase += wowHz / sampleRate; if (wowPhase >= 1f) wowPhase -= 1f
        flutterPhase += flutterHz / sampleRate; if (flutterPhase >= 1f) flutterPhase -= 1f
        driftPhase += 0.13f / sampleRate; if (driftPhase >= 1f) driftPhase -= 1f

        if (amount <= 0.001f) {
            wIdx = (wIdx + 1) and mask
            outPair[0] = inL; outPair[1] = inR
            return 0f
        }

        val wowDepthMs = amount * (1f - flutterBalance * 0.55f) * 4.8f
        val flutterDepthMs = amount * (0.25f + flutterBalance * 0.75f) * 1.15f
        val centerMs = 7.5f
        val msToSamples = sampleRate * 0.001f

        val modL = sin(wowPhase * (2.0 * PI)).toFloat() * wowDepthMs +
            sin(flutterPhase * (2.0 * PI)).toFloat() * flutterDepthMs
        val stereoShift = if (stereo) 0.28f else 0f
        val modR = sin(((wowPhase + stereoShift) % 1f) * (2.0 * PI)).toFloat() * wowDepthMs +
            sin(((flutterPhase + stereoShift * 1.3f) % 1f) * (2.0 * PI)).toFloat() * flutterDepthMs

        val dL = ((centerMs + modL) * msToSamples).coerceIn(2f, (bufSize - 4).toFloat())
        val dR = ((centerMs + modR) * msToSamples).coerceIn(2f, (bufSize - 4).toFloat())

        outPair[0] = readLinear(bufL, dL)
        outPair[1] = readLinear(bufR, dR)
        wIdx = (wIdx + 1) and mask
        return (abs(modL) / 6f).coerceIn(0f, 1f)
    }

    private fun readLinear(buf: FloatArray, delay: Float): Float {
        val pos = wIdx - delay
        var i0 = pos.toInt()
        if (pos < i0) i0 -= 1
        val frac = pos - i0
        val a = buf[i0 and mask]
        val b = buf[(i0 + 1) and mask]
        return a + (b - a) * frac
    }
}

// =========================================================================================
// MODULE 3: DISTORT (Tube / Tape / Crunch) + MODULE 4: DIGITAL (SR + Bit + Smooth LP)
// =========================================================================================

internal class NoirDistortAndDigitalModule(private val sampleRate: Float) {
    private var dcPrevInL = 0f; private var dcPrevOutL = 0f
    private var dcPrevInR = 0f; private var dcPrevOutR = 0f

    // Digital crusher state
    private var holdCounter = 0f
    private var heldL = 0f; private var heldR = 0f
    private var smoothLpL = 0f; private var smoothLpR = 0f

    fun reset() {
        dcPrevInL = 0f; dcPrevOutL = 0f; dcPrevInR = 0f; dcPrevOutR = 0f
        holdCounter = 0f; heldL = 0f; heldR = 0f; smoothLpL = 0f; smoothLpR = 0f
    }

    fun processDistort(
        inL: Float,
        inR: Float,
        amount: Float,
        type: NoirDistortType,
        outPair: FloatArray
    ): Float {
        if (amount <= 0.001f) {
            outPair[0] = inL; outPair[1] = inR
            return 0f
        }
        val drive = 1f + amount * when (type) {
            NoirDistortType.TUBE -> 3.6f
            NoirDistortType.TAPE -> 4.2f
            NoirDistortType.CRUNCH -> 7.5f
        }

        fun shape(x: Float): Float = when (type) {
            NoirDistortType.TUBE -> {
                // Soft even-harmonic vacuum tube curve
                val d = x * drive
                noirFastTanh(d + 0.16f * amount * d * d) * (1f / (1f + amount * 0.45f))
            }
            NoirDistortType.TAPE -> {
                // Warm asymmetric magnetic tape saturation
                val d = x * drive + 0.08f * amount
                (noirFastTanh(d) - noirFastTanh(0.08f * amount)) * (1f / (1f + amount * 0.35f))
            }
            NoirDistortType.CRUNCH -> {
                // Vintage preamp crunch
                val d = x * drive
                val hard = d.coerceIn(-1.25f, 1.25f)
                noirFastTanh(hard * 1.15f) * (1f / (1f + amount * 0.55f))
            }
        }

        val sL = shape(inL)
        val sR = shape(inR)

        // Tiny DC blocker to clean up asymmetric Tube/Tape bias
        val cL = noirFlush(sL - dcPrevInL + 0.995f * dcPrevOutL); dcPrevInL = sL; dcPrevOutL = cL
        val cR = noirFlush(sR - dcPrevInR + 0.995f * dcPrevOutR); dcPrevInR = sR; dcPrevOutR = cR

        outPair[0] = inL * (1f - amount) + cL * amount
        outPair[1] = inR * (1f - amount) + cR * amount
        return (amount * maxOf(abs(cL), abs(cR))).coerceIn(0f, 1f)
    }

    fun processDigital(
        inL: Float,
        inR: Float,
        amount: Float,
        smooth: Float,
        outPair: FloatArray
    ): Float {
        if (amount <= 0.001f) {
            outPair[0] = inL; outPair[1] = inR
            return 0f
        }
        // Musical sample-rate reduction (44.1 kHz down to ~2.4 kHz)
        val srStep = 1f + amount * amount * 16f
        holdCounter += 1f
        if (holdCounter >= srStep) {
            holdCounter -= srStep
            // Soft bit-depth quantization (16-bit down to ~4.5-bit)
            val bits = 16f - amount * 11.2f
            val levels = 2.0.pow((bits - 1.0).toDouble()).toFloat().coerceAtLeast(6f)
            heldL = (inL * levels).roundToInt() / levels
            heldR = (inR * levels).roundToInt() / levels
        }

        // Musical anti-aliasing LP smoothing filter (Smooth knob tames harsh digital edge)
        val cutHz = (16000f - smooth.coerceIn(0f, 1f) * 13200f).coerceIn(1800f, 16500f)
        val lpCoeff = (1f - exp((-2.0 * PI * cutHz / sampleRate))).toFloat().coerceIn(0.06f, 0.98f)
        smoothLpL = noirFlush(smoothLpL + lpCoeff * (heldL - smoothLpL))
        smoothLpR = noirFlush(smoothLpR + lpCoeff * (heldR - smoothLpR))

        outPair[0] = inL * (1f - amount) + smoothLpL * amount
        outPair[1] = inR * (1f - amount) + smoothLpR * amount
        return (amount * maxOf(abs(smoothLpL), abs(smoothLpR))).coerceIn(0f, 1f)
    }
}

// =========================================================================================
// MODULE 5: SPACE (Compact Dark Vintage Spring/Room Reverb)
// =========================================================================================

internal class NoirSpaceModule(private val sampleRate: Float) {
    private val bufSize = 4096
    private val mask = bufSize - 1
    private val lines = Array(4) { FloatArray(bufSize) }
    private val wIdx = IntArray(4)
    private val lp = FloatArray(4)
    private val delays = intArrayOf(
        (0.0173f * sampleRate).roundToInt().coerceIn(64, bufSize - 8),
        (0.0239f * sampleRate).roundToInt().coerceIn(64, bufSize - 8),
        (0.0317f * sampleRate).roundToInt().coerceIn(64, bufSize - 8),
        (0.0419f * sampleRate).roundToInt().coerceIn(64, bufSize - 8)
    )
    private val lpCoeff = (1f - exp((-2.0 * PI * 3200.0 / sampleRate))).toFloat().coerceIn(0.08f, 0.85f)

    fun reset() {
        for (i in 0 until 4) {
            lines[i].fill(0f); wIdx[i] = 0; lp[i] = 0f
        }
    }

    fun processSample(
        inL: Float,
        inR: Float,
        amount: Float,
        stereo: Boolean,
        outPair: FloatArray
    ): Float {
        if (amount <= 0.001f) {
            outPair[0] = inL; outPair[1] = inR
            return 0f
        }
        val fb = 0.56f + amount * 0.24f
        val monoIn = (inL + inR) * 0.5f

        val t0 = lines[0][(wIdx[0] - delays[0]) and mask]
        val t1 = lines[1][(wIdx[1] - delays[1]) and mask]
        val t2 = lines[2][(wIdx[2] - delays[2]) and mask]
        val t3 = lines[3][(wIdx[3] - delays[3]) and mask]

        lp[0] = noirFlush(lp[0] + lpCoeff * (t0 - lp[0]))
        lp[1] = noirFlush(lp[1] + lpCoeff * (t1 - lp[1]))
        lp[2] = noirFlush(lp[2] + lpCoeff * (t2 - lp[2]))
        lp[3] = noirFlush(lp[3] + lpCoeff * (t3 - lp[3]))

        // 4×4 Householder / Hadamard mixing (norm = 0.5)
        val a0 = (lp[0] + lp[1] + lp[2] + lp[3]) * 0.5f
        val a1 = (lp[0] - lp[1] + lp[2] - lp[3]) * 0.5f
        val a2 = (lp[0] + lp[1] - lp[2] - lp[3]) * 0.5f
        val a3 = (lp[0] - lp[1] - lp[2] + lp[3]) * 0.5f

        lines[0][wIdx[0]] = noirFlush(noirFastTanh(monoIn * 0.55f + a0 * fb))
        lines[1][wIdx[1]] = noirFlush(noirFastTanh(inL * 0.55f + a1 * fb))
        lines[2][wIdx[2]] = noirFlush(noirFastTanh(inR * 0.55f + a2 * fb))
        lines[3][wIdx[3]] = noirFlush(noirFastTanh(-monoIn * 0.55f + a3 * fb))

        for (i in 0 until 4) wIdx[i] = (wIdx[i] + 1) and mask

        val wetL = (lp[0] + lp[2]) * 0.55f
        val wetR = (lp[1] - lp[3]) * 0.55f
        val finalWL = if (stereo) wetL else (wetL + wetR) * 0.5f
        val finalWR = if (stereo) wetR else (wetL + wetR) * 0.5f

        outPair[0] = inL + finalWL * amount * 0.85f
        outPair[1] = inR + finalWR * amount * 0.85f
        return (amount * maxOf(abs(finalWL), abs(finalWR))).coerceIn(0f, 1f)
    }
}

// =========================================================================================
// MODULE 6: MAGNETIC (Tape Wear / Soft Dropouts + Output Radio Tone LowCut / HighCut)
// =========================================================================================

internal class NoirMagneticAndToneModule(private val sampleRate: Float) {
    private var rng = 0x51A7BEEF
    private var dropTargetL = 1f
    private var dropTargetR = 1f
    private var dropSmoothL = 1f
    private var dropSmoothR = 1f
    private var dropHoldSamples = 0
    private var slowPhase = 0f

    // 2-stage cascaded Tone LowCut & HighCut for crisp vintage radio / vinyl rolloff
    private var hp1L = 0f; private var hp2L = 0f
    private var hp1R = 0f; private var hp2R = 0f
    private var lp1L = 0f; private var lp2L = 0f
    private var lp1R = 0f; private var lp2R = 0f

    fun reset() {
        dropTargetL = 1f; dropTargetR = 1f; dropSmoothL = 1f; dropSmoothR = 1f; dropHoldSamples = 0
        hp1L = 0f; hp2L = 0f; hp1R = 0f; hp2R = 0f
        lp1L = 0f; lp2L = 0f; lp1R = 0f; lp2R = 0f
    }

    fun processMagnetic(
        inL: Float,
        inR: Float,
        amount: Float,
        wear: Float,
        outPair: FloatArray
    ): Float {
        if (amount <= 0.001f) {
            outPair[0] = inL; outPair[1] = inR
            return 0f
        }
        slowPhase += 0.31f / sampleRate; if (slowPhase >= 1f) slowPhase -= 1f
        val gentleBreath = 1f - amount * 0.12f * (0.5f + 0.5f * sin(slowPhase * (2.0 * PI)).toFloat())

        if (dropHoldSamples > 0) {
            dropHoldSamples--
            if (dropHoldSamples == 0) {
                dropTargetL = 1f
                dropTargetR = 1f
            }
        } else {
            val r = abs(nextRand())
            val threshold = 0.99975f - wear.coerceIn(0f, 1f) * 0.00055f
            if (r > threshold) {
                val depth = (0.18f + wear * 0.48f) * amount
                val stereoBias = nextRand()
                dropTargetL = (1f - depth * (0.7f + 0.3f * stereoBias)).coerceIn(0.28f, 1f)
                dropTargetR = (1f - depth * (0.7f - 0.3f * stereoBias)).coerceIn(0.28f, 1f)
                dropHoldSamples = ((0.025f + abs(nextRand()) * 0.09f) * sampleRate).roundToInt()
            }
        }

        val slew = 0.0025f
        dropSmoothL += (dropTargetL - dropSmoothL) * slew
        dropSmoothR += (dropTargetR - dropSmoothR) * slew

        val gL = (dropSmoothL * gentleBreath).coerceIn(0.22f, 1f)
        val gR = (dropSmoothR * gentleBreath).coerceIn(0.22f, 1f)
        outPair[0] = inL * gL
        outPair[1] = inR * gR
        return (1f - minOf(gL, gR)).coerceIn(0f, 1f)
    }

    fun processMasterTone(
        inL: Float,
        inR: Float,
        lowCutHz: Float,
        highCutHz: Float,
        magnitude: Float,
        outPair: FloatArray
    ) {
        if (magnitude <= 0.001f) {
            outPair[0] = inL; outPair[1] = inR
            return
        }
        val hpC = (1f - exp((-2.0 * PI * lowCutHz.coerceIn(20f, 1200f) / sampleRate))).toFloat().coerceIn(0.001f, 0.35f)
        val lpC = (1f - exp((-2.0 * PI * highCutHz.coerceIn(1200f, 20000f) / sampleRate))).toFloat().coerceIn(0.04f, 0.995f)

        // 2-pole HPF (12 dB/oct)
        hp1L = noirFlush(hp1L + hpC * (inL - hp1L))
        val h1L = inL - hp1L
        hp2L = noirFlush(hp2L + hpC * (h1L - hp2L))
        val h2L = h1L - hp2L

        hp1R = noirFlush(hp1R + hpC * (inR - hp1R))
        val h1R = inR - hp1R
        hp2R = noirFlush(hp2R + hpC * (h1R - hp2R))
        val h2R = h1R - hp2R

        // 2-pole LPF (12 dB/oct)
        lp1L = noirFlush(lp1L + lpC * (h2L - lp1L))
        lp2L = noirFlush(lp2L + lpC * (lp1L - lp2L))
        lp1R = noirFlush(lp1R + lpC * (h2R - lp1R))
        lp2R = noirFlush(lp2R + lpC * (lp1R - lp2R))

        // Blend smoothly with Magnitude so Magnitude = 0 is 100% pure clean bypass!
        val m = magnitude.coerceIn(0f, 1f)
        outPair[0] = inL * (1f - m) + lp2L * m
        outPair[1] = inR * (1f - m) + lp2R * m
    }

    private fun nextRand(): Float {
        var x = rng
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rng = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }
}
