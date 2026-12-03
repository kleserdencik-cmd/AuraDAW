package com.example.plugins.effects.verb

import com.example.plugins.AuraPluginPreset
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

/**
 * Parameter IDs, enums, 12 calibrated presets, Dattorro Plate engine,
 * and 8×8 Fast Walsh-Hadamard FDN engine (with +12st granular Shimmer & Freeze)
 * for **AuraVerb** (`aura_verb`).
 *
 * Strictly zero heap allocations inside per-sample / per-block processing.
 */

enum class AuraVerbMode(val index: Int, val label: String, val badge: String, val desc: String) {
    PLATE(0, "Plate", "PLATE", "Dattorro Plate — шелковистый винтажный хвост для вокала, рояля и снейра"),
    HALL(1, "Hall", "HALL", "8×8 Hadamard FDN — широкий концертный зал с плотным объёмом"),
    ROOM(2, "Room", "ROOM", "Короткая естественная студийная комната для джаза и барабанов"),
    NOIR_DARK(3, "Noir Dark", "NOIR", "Тёмный 70s реверб со срезом верха ~3.5 кГц и мягкой сатурацией хвоста"),
    SHIMMER(4, "Shimmer", "SHIMMER", "8×8 FDN + гранулярный +12 полутонов октавный шиммер в петле");

    companion object {
        fun fromParam(v: Float): AuraVerbMode = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AuraVerbQuality(val index: Int, val label: String, val badge: String) {
    ECO_22K(0, "Eco 22k", "ECO 22k"),
    ECO_44K(1, "Eco 44k", "ECO 44k"),
    HQ_44K(2, "HQ 44k", "HQ 44k");

    companion object {
        fun fromParam(v: Float): AuraVerbQuality = entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

object AuraVerbParams {
    const val MODE = "mode"                // 0..4
    const val MIX = "mix"                  // 0..1
    const val DECAY = "decay"              // 0.2..20.0 s
    const val PREDELAY = "predelay"        // 0..250 ms
    const val SIZE = "size"                // 0.4..1.5
    const val MOD_DEPTH = "mod_depth"      // 0..1
    const val MOD_RATE = "mod_rate"        // 0.05..4.0 Hz
    const val LOW_CUT = "low_cut"          // 0..1 (20..800 Hz log)
    const val HIGH_CUT = "high_cut"        // 0..1 (1500..18000 Hz log)
    const val DAMPING = "damping"          // 0..1
    const val SHIMMER_AMT = "shimmer_amt"  // 0..1
    const val FREEZE = "freeze"            // 0 or 1
    const val QUALITY = "quality"          // 0 = Eco 22k (2x Downsampled), 1 = Eco 44k (4x4), 2 = HQ 44k (8x8)

    fun lowCutNormToHz(norm: Float): Float =
        (20.0 * (40.0).pow(norm.coerceIn(0f, 1f).toDouble())).toFloat() // 20..800 Hz

    fun hzToLowCutNorm(hz: Float): Float =
        (ln(hz.coerceIn(20f, 800f) / 20.0) / ln(40.0)).toFloat().coerceIn(0f, 1f)

    fun highCutNormToHz(norm: Float): Float =
        (1500.0 * (12.0).pow(norm.coerceIn(0f, 1f).toDouble())).toFloat() // 1500..18000 Hz

    fun hzToHighCutNorm(hz: Float): Float =
        (ln(hz.coerceIn(1500f, 18000f) / 1500.0) / ln(12.0)).toFloat().coerceIn(0f, 1f)

    fun formatFreqHz(hz: Float): String =
        if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else "${hz.roundToInt()} Hz"

    fun formatDecay(sec: Float): String =
        if (sec < 10f) String.format(Locale.US, "%.2f с", sec) else String.format(Locale.US, "%.1f с", sec)

    val allSpecs: List<PluginParamSpec> = listOf(
        // Quick tile 4: Mix, Decay, PreDelay, HighCut
        PluginParamSpec(MIX, "Mix", 0f, 1f, 0.34f, "%"),
        PluginParamSpec(DECAY, "Decay", 0.2f, 20.0f, 2.8f, formatter = { formatDecay(it) }),
        PluginParamSpec(PREDELAY, "PreDelay", 0f, 250f, 24f, formatter = { "${it.roundToInt()} мс" }),
        PluginParamSpec(HIGH_CUT, "HighCut", 0f, 1f, hzToHighCutNorm(9500f), formatter = { formatFreqHz(highCutNormToHz(it)) }),

        // Mode & secondary DSP controls
        PluginParamSpec(MODE, "Режим", 0f, 4f, AuraVerbMode.HALL.index.toFloat(), valueLabels = AuraVerbMode.entries.map { it.label }),
        PluginParamSpec(SIZE, "Size", 0.4f, 1.5f, 1.0f, formatter = { "${(it * 100f).roundToInt()}%" }),
        PluginParamSpec(MOD_DEPTH, "Mod Depth", 0f, 1f, 0.32f, "%"),
        PluginParamSpec(MOD_RATE, "Mod Rate", 0.05f, 4.0f, 0.65f, formatter = { String.format(Locale.US, "%.2f Hz", it) }),
        PluginParamSpec(LOW_CUT, "LowCut", 0f, 1f, hzToLowCutNorm(110f), formatter = { formatFreqHz(lowCutNormToHz(it)) }),
        PluginParamSpec(DAMPING, "Damping", 0f, 1f, 0.38f, "%"),
        PluginParamSpec(SHIMMER_AMT, "Shimmer", 0f, 1f, 0.42f, "%"),
        PluginParamSpec(FREEZE, "Freeze", 0f, 1f, 0f, valueLabels = listOf("Off", "Freeze")),
        PluginParamSpec(QUALITY, "Quality", 0f, 2f, 0f, valueLabels = AuraVerbQuality.entries.map { it.label })
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}

/**
 * Musical reverb mutator for AuraVerb ("Mutate" button): explores curated acoustic spaces
 * while keeping current Quality and Freeze settings intact.
 */
object AuraVerbMutator {
    private val rng = kotlin.random.Random(System.currentTimeMillis())

    fun mutate(current: Map<String, Float>): Map<String, Float> {
        val out = LinkedHashMap(AuraVerbParams.defaultParams())
        out.putAll(current)
        val modes = AuraVerbMode.entries
        val nextMode = modes[rng.nextInt(modes.size)]
        out[AuraVerbParams.MODE] = nextMode.index.toFloat()

        when (nextMode) {
            AuraVerbMode.ROOM -> {
                out[AuraVerbParams.DECAY] = (0.45f + rng.nextFloat() * 1.45f)
                out[AuraVerbParams.SIZE] = (0.48f + rng.nextFloat() * 0.45f)
                out[AuraVerbParams.PREDELAY] = (4f + rng.nextFloat() * 28f)
                out[AuraVerbParams.MIX] = (0.18f + rng.nextFloat() * 0.24f)
                out[AuraVerbParams.DAMPING] = (0.35f + rng.nextFloat() * 0.40f)
                out[AuraVerbParams.SHIMMER_AMT] = 0f
            }
            AuraVerbMode.PLATE -> {
                out[AuraVerbParams.DECAY] = (1.1f + rng.nextFloat() * 3.6f)
                out[AuraVerbParams.SIZE] = (0.72f + rng.nextFloat() * 0.55f)
                out[AuraVerbParams.PREDELAY] = (10f + rng.nextFloat() * 48f)
                out[AuraVerbParams.MIX] = (0.24f + rng.nextFloat() * 0.30f)
                out[AuraVerbParams.DAMPING] = (0.20f + rng.nextFloat() * 0.45f)
                out[AuraVerbParams.SHIMMER_AMT] = 0f
            }
            AuraVerbMode.NOIR_DARK -> {
                out[AuraVerbParams.DECAY] = (2.2f + rng.nextFloat() * 6.5f)
                out[AuraVerbParams.SIZE] = (0.85f + rng.nextFloat() * 0.58f)
                out[AuraVerbParams.PREDELAY] = (18f + rng.nextFloat() * 65f)
                out[AuraVerbParams.MIX] = (0.28f + rng.nextFloat() * 0.34f)
                out[AuraVerbParams.DAMPING] = (0.52f + rng.nextFloat() * 0.35f)
                out[AuraVerbParams.HIGH_CUT] = AuraVerbParams.hzToHighCutNorm(2200f + rng.nextFloat() * 2200f)
                out[AuraVerbParams.SHIMMER_AMT] = 0f
            }
            AuraVerbMode.SHIMMER -> {
                out[AuraVerbParams.DECAY] = (4.0f + rng.nextFloat() * 10.5f)
                out[AuraVerbParams.SIZE] = (1.0f + rng.nextFloat() * 0.48f)
                out[AuraVerbParams.PREDELAY] = (20f + rng.nextFloat() * 75f)
                out[AuraVerbParams.MIX] = (0.32f + rng.nextFloat() * 0.34f)
                out[AuraVerbParams.DAMPING] = (0.22f + rng.nextFloat() * 0.36f)
                out[AuraVerbParams.SHIMMER_AMT] = (0.28f + rng.nextFloat() * 0.52f)
            }
            AuraVerbMode.HALL -> {
                out[AuraVerbParams.DECAY] = (1.8f + rng.nextFloat() * 5.8f)
                out[AuraVerbParams.SIZE] = (0.85f + rng.nextFloat() * 0.60f)
                out[AuraVerbParams.PREDELAY] = (16f + rng.nextFloat() * 58f)
                out[AuraVerbParams.MIX] = (0.24f + rng.nextFloat() * 0.32f)
                out[AuraVerbParams.DAMPING] = (0.24f + rng.nextFloat() * 0.42f)
                out[AuraVerbParams.SHIMMER_AMT] = 0f
            }
        }
        out[AuraVerbParams.MOD_DEPTH] = (0.14f + rng.nextFloat() * 0.62f)
        out[AuraVerbParams.MOD_RATE] = (0.22f + rng.nextFloat() * 1.45f)
        out[AuraVerbParams.LOW_CUT] = AuraVerbParams.hzToLowCutNorm(65f + rng.nextFloat() * 240f)
        if (nextMode != AuraVerbMode.NOIR_DARK) {
            out[AuraVerbParams.HIGH_CUT] = AuraVerbParams.hzToHighCutNorm(5200f + rng.nextFloat() * 9800f)
        }
        // Preserve quality & disable freeze so mutated space rings freshly
        out[AuraVerbParams.FREEZE] = 0f
        return out
    }
}

object AuraVerbPresets {

    private fun build(overrides: Map<String, Float>): Map<String, Float> {
        val m = LinkedHashMap(AuraVerbParams.defaultParams())
        m[AuraVerbParams.FREEZE] = 0f
        m[AuraVerbParams.SHIMMER_AMT] = 0f
        m.putAll(overrides)
        return m
    }

    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "verb_concert_hall",
            name = "Concert Hall",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.HALL.index.toFloat(),
                AuraVerbParams.MIX to 0.36f,
                AuraVerbParams.DECAY to 3.4f,
                AuraVerbParams.PREDELAY to 32f,
                AuraVerbParams.SIZE to 1.18f,
                AuraVerbParams.MOD_DEPTH to 0.30f,
                AuraVerbParams.MOD_RATE to 0.55f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(120f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(11000f),
                AuraVerbParams.DAMPING to 0.34f
            ))
        ),
        AuraPluginPreset(
            id = "verb_vocal_silk_plate",
            name = "Vocal Silk Plate",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.PLATE.index.toFloat(),
                AuraVerbParams.MIX to 0.28f,
                AuraVerbParams.DECAY to 2.2f,
                AuraVerbParams.PREDELAY to 38f,
                AuraVerbParams.SIZE to 0.96f,
                AuraVerbParams.MOD_DEPTH to 0.35f,
                AuraVerbParams.MOD_RATE to 0.85f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(210f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(12500f),
                AuraVerbParams.DAMPING to 0.28f
            ))
        ),
        AuraPluginPreset(
            id = "verb_jazz_club_room",
            name = "Jazz Club Room",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.ROOM.index.toFloat(),
                AuraVerbParams.MIX to 0.24f,
                AuraVerbParams.DECAY to 0.95f,
                AuraVerbParams.PREDELAY to 14f,
                AuraVerbParams.SIZE to 0.64f,
                AuraVerbParams.MOD_DEPTH to 0.16f,
                AuraVerbParams.MOD_RATE to 0.40f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(95f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(6800f),
                AuraVerbParams.DAMPING to 0.52f
            ))
        ),
        AuraPluginPreset(
            id = "verb_noir_rainy_alley",
            name = "Noir Rainy Alley",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.NOIR_DARK.index.toFloat(),
                AuraVerbParams.MIX to 0.44f,
                AuraVerbParams.DECAY to 4.8f,
                AuraVerbParams.PREDELAY to 48f,
                AuraVerbParams.SIZE to 1.24f,
                AuraVerbParams.MOD_DEPTH to 0.42f,
                AuraVerbParams.MOD_RATE to 0.35f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(160f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(3600f),
                AuraVerbParams.DAMPING to 0.64f
            ))
        ),
        AuraPluginPreset(
            id = "verb_blade_runner_infinite",
            name = "Blade Runner Infinite",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.HALL.index.toFloat(),
                AuraVerbParams.MIX to 0.56f,
                AuraVerbParams.DECAY to 14.5f,
                AuraVerbParams.PREDELAY to 65f,
                AuraVerbParams.SIZE to 1.46f,
                AuraVerbParams.MOD_DEPTH to 0.52f,
                AuraVerbParams.MOD_RATE to 0.42f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(140f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(6400f),
                AuraVerbParams.DAMPING to 0.46f
            ))
        ),
        AuraPluginPreset(
            id = "verb_angelic_shimmer",
            name = "Angelic Shimmer",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.SHIMMER.index.toFloat(),
                AuraVerbParams.MIX to 0.48f,
                AuraVerbParams.DECAY to 8.2f,
                AuraVerbParams.PREDELAY to 42f,
                AuraVerbParams.SIZE to 1.32f,
                AuraVerbParams.MOD_DEPTH to 0.45f,
                AuraVerbParams.MOD_RATE to 0.62f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(220f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(13500f),
                AuraVerbParams.DAMPING to 0.24f,
                AuraVerbParams.SHIMMER_AMT to 0.56f
            ))
        ),
        AuraPluginPreset(
            id = "verb_tight_snare_plate",
            name = "Tight Snare Plate",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.PLATE.index.toFloat(),
                AuraVerbParams.MIX to 0.26f,
                AuraVerbParams.DECAY to 1.15f,
                AuraVerbParams.PREDELAY to 18f,
                AuraVerbParams.SIZE to 0.78f,
                AuraVerbParams.MOD_DEPTH to 0.18f,
                AuraVerbParams.MOD_RATE to 1.10f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(260f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(10500f),
                AuraVerbParams.DAMPING to 0.36f
            ))
        ),
        AuraPluginPreset(
            id = "verb_dreamcore_wash",
            name = "Dreamcore Wash",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.SHIMMER.index.toFloat(),
                AuraVerbParams.MIX to 0.62f,
                AuraVerbParams.DECAY to 10.5f,
                AuraVerbParams.PREDELAY to 55f,
                AuraVerbParams.SIZE to 1.38f,
                AuraVerbParams.MOD_DEPTH to 0.68f,
                AuraVerbParams.MOD_RATE to 0.75f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(180f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(7800f),
                AuraVerbParams.DAMPING to 0.44f,
                AuraVerbParams.SHIMMER_AMT to 0.34f
            ))
        ),
        AuraPluginPreset(
            id = "verb_dark_piano_cavern",
            name = "Dark Piano Cavern",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.NOIR_DARK.index.toFloat(),
                AuraVerbParams.MIX to 0.40f,
                AuraVerbParams.DECAY to 6.4f,
                AuraVerbParams.PREDELAY to 36f,
                AuraVerbParams.SIZE to 1.35f,
                AuraVerbParams.MOD_DEPTH to 0.28f,
                AuraVerbParams.MOD_RATE to 0.28f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(130f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(3200f),
                AuraVerbParams.DAMPING to 0.68f
            ))
        ),
        AuraPluginPreset(
            id = "verb_vintage_70s_dark",
            name = "Vintage 70s Dark",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.NOIR_DARK.index.toFloat(),
                AuraVerbParams.MIX to 0.34f,
                AuraVerbParams.DECAY to 2.9f,
                AuraVerbParams.PREDELAY to 22f,
                AuraVerbParams.SIZE to 0.94f,
                AuraVerbParams.MOD_DEPTH to 0.38f,
                AuraVerbParams.MOD_RATE to 0.68f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(175f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(3800f),
                AuraVerbParams.DAMPING to 0.58f
            ))
        ),
        AuraPluginPreset(
            id = "verb_ambient_freeze_cloud",
            name = "Ambient Freeze Cloud",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.SHIMMER.index.toFloat(),
                AuraVerbParams.MIX to 0.68f,
                AuraVerbParams.DECAY to 16.0f,
                AuraVerbParams.PREDELAY to 45f,
                AuraVerbParams.SIZE to 1.44f,
                AuraVerbParams.MOD_DEPTH to 0.58f,
                AuraVerbParams.MOD_RATE to 0.45f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(160f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(9200f),
                AuraVerbParams.DAMPING to 0.32f,
                AuraVerbParams.SHIMMER_AMT to 0.45f,
                AuraVerbParams.FREEZE to 0f
            ))
        ),
        AuraPluginPreset(
            id = "verb_subtle_studio_glue",
            name = "Subtle Studio Glue",
            params = build(mapOf(
                AuraVerbParams.MODE to AuraVerbMode.ROOM.index.toFloat(),
                AuraVerbParams.MIX to 0.16f,
                AuraVerbParams.DECAY to 0.65f,
                AuraVerbParams.PREDELAY to 10f,
                AuraVerbParams.SIZE to 0.55f,
                AuraVerbParams.MOD_DEPTH to 0.14f,
                AuraVerbParams.MOD_RATE to 0.50f,
                AuraVerbParams.LOW_CUT to AuraVerbParams.hzToLowCutNorm(150f),
                AuraVerbParams.HIGH_CUT to AuraVerbParams.hzToHighCutNorm(8800f),
                AuraVerbParams.DAMPING to 0.45f
            ))
        )
    )
}

internal inline fun verbFastTanh(x: Float): Float {
    val c = x.coerceIn(-3.0f, 3.0f)
    val x2 = c * c
    return c * (27f + x2) / (27f + 9f * x2)
}

/** Branch-predicted soft limiter: 100% linear (0 divisions) below 0.90f, smooth tanh ceiling above. */
internal inline fun verbSoftClipHot(x: Float): Float =
    if (x > 0.90f || x < -0.90f) verbFastTanh(x) else x

/** Strict denormal & NaN/Infinity flush (`|x| < 1e-15f -> 0f`). */
internal inline fun verbFlush(x: Float): Float =
    if (x > -1e-15f && x < 1e-15f) 0f else if (x.isFinite()) x else 0f

/** Returns smallest power-of-two capacity >= [minSize]. */
internal fun nextPowerOfTwo(minSize: Int): Int {
    var p = 64
    val target = minSize.coerceAtLeast(64)
    while (p < target) p = p shl 1
    return p
}

/** Fast `2^x` approximation for control-rate RT60 & filter coefficients (zero Math.exp/pow in audio loop). */
internal fun verbFastPow2(x: Float): Float {
    val xc = x.coerceIn(-12f, 12f)
    val i = kotlin.math.floor(xc).toInt()
    val f = xc - i
    val frac = 1f + f * (0.6931472f + f * (0.2402265f + f * 0.0666263f))
    return java.lang.Float.intBitsToFloat(((i + 127) shl 23)) * frac
}

/** Fast `exp(x)` for negative `x <= 0`. */
internal fun verbFastExpNeg(x: Float): Float {
    if (x >= 0f) return 1f
    if (x < -20f) return 0f
    return verbFastPow2(x * 1.442695f)
}

// =========================================================================================
// 1. DATTORRO PLATE REVERB ENGINE (Power-of-Two Bitmask + ART JIT Hoisted Inlined Loop)
// =========================================================================================

internal class DattorroPlateEngine(private val sampleRate: Float) {
    private val srScale = (sampleRate / 29761.0f).coerceIn(0.35f, 3.5f)
    // Preserve mutually odd/coprime integer delay lengths at both 44.1kHz and 22.05kHz half-rate
    private fun scaled(base: Int): Int {
        val raw = (base * srScale).roundToInt().coerceAtLeast(9)
        return if ((raw and 1) == 0) raw + 1 else raw
    }
    private val bwCoeff: Float = (1f - verbFastExpNeg(-(2.0 * PI).toFloat() * minOf(7800f, sampleRate * 0.42f) / sampleRate)).coerceIn(0.25f, 0.92f)
    private val dcCoeff: Float = verbFastExpNeg(-(2.0 * PI).toFloat() * 18f / sampleRate).coerceIn(0.96f, 0.998f)

    // 4 Input All-Pass diffusers (Power-of-Two lengths -> & mask, ZERO % divisions!)
    private val ap1Delay = scaled(142); private val ap1Cap = nextPowerOfTwo(ap1Delay + 4); private val ap1Mask = ap1Cap - 1; private val ap1 = FloatArray(ap1Cap); private var ap1Idx = 0
    private val ap2Delay = scaled(107); private val ap2Cap = nextPowerOfTwo(ap2Delay + 4); private val ap2Mask = ap2Cap - 1; private val ap2 = FloatArray(ap2Cap); private var ap2Idx = 0
    private val ap3Delay = scaled(379); private val ap3Cap = nextPowerOfTwo(ap3Delay + 4); private val ap3Mask = ap3Cap - 1; private val ap3 = FloatArray(ap3Cap); private var ap3Idx = 0
    private val ap4Delay = scaled(277); private val ap4Cap = nextPowerOfTwo(ap4Delay + 4); private val ap4Mask = ap4Cap - 1; private val ap4 = FloatArray(ap4Cap); private var ap4Idx = 0

    // Tank A (Left side) — all Power-of-Two capacities!
    private val modApACap = nextPowerOfTwo(scaled(672) + 96); private val modApAMask = modApACap - 1
    private val modApA = FloatArray(modApACap); private var modApAIdx = 0
    private val dlyA1Cap = nextPowerOfTwo((scaled(4453) * 1.55f).roundToInt() + 128); private val dlyA1Mask = dlyA1Cap - 1
    private val dlyA1 = FloatArray(dlyA1Cap); private var dlyA1Idx = 0
    private val apA2Delay = scaled(1800); private val apA2Cap = nextPowerOfTwo(apA2Delay + 64); private val apA2Mask = apA2Cap - 1
    private val apA2 = FloatArray(apA2Cap); private var apA2Idx = 0
    private val dlyA2Cap = nextPowerOfTwo((scaled(3720) * 1.55f).roundToInt() + 128); private val dlyA2Mask = dlyA2Cap - 1
    private val dlyA2 = FloatArray(dlyA2Cap); private var dlyA2Idx = 0
    private var dampStateA = 0f
    private var dcAX = 0f; private var dcAY = 0f

    // Tank B (Right side) — all Power-of-Two capacities!
    private val modApBCap = nextPowerOfTwo(scaled(908) + 96); private val modApBMask = modApBCap - 1
    private val modApB = FloatArray(modApBCap); private var modApBIdx = 0
    private val dlyB1Cap = nextPowerOfTwo((scaled(4217) * 1.55f).roundToInt() + 128); private val dlyB1Mask = dlyB1Cap - 1
    private val dlyB1 = FloatArray(dlyB1Cap); private var dlyB1Idx = 0
    private val apB2Delay = scaled(2656); private val apB2Cap = nextPowerOfTwo(apB2Delay + 64); private val apB2Mask = apB2Cap - 1
    private val apB2 = FloatArray(apB2Cap); private var apB2Idx = 0
    private val dlyB2Cap = nextPowerOfTwo((scaled(3163) * 1.55f).roundToInt() + 128); private val dlyB2Mask = dlyB2Cap - 1
    private val dlyB2 = FloatArray(dlyB2Cap); private var dlyB2Idx = 0
    private var dampStateB = 0f
    private var dcBX = 0f; private var dcBY = 0f

    // Multi-tap output offsets (Jon Dattorro 1997 Table 2)
    private val tapL1 = minOf(scaled(266), dlyB1Cap - 2)
    private val tapL2 = minOf(scaled(2974), dlyB1Cap - 2)
    private val tapL3 = minOf(scaled(1913), apB2Cap - 2)
    private val tapL4 = minOf(scaled(1996), dlyB2Cap - 2)
    private val tapL5 = minOf(scaled(1990), dlyA1Cap - 2)
    private val tapL6 = minOf(scaled(187), apA2Cap - 2)
    private val tapL7 = minOf(scaled(1066), dlyA2Cap - 2)

    private val tapR1 = minOf(scaled(353), dlyA1Cap - 2)
    private val tapR2 = minOf(scaled(3627), dlyA1Cap - 2)
    private val tapR3 = minOf(scaled(1228), apA2Cap - 2)
    private val tapR4 = minOf(scaled(2673), dlyA2Cap - 2)
    private val tapR5 = minOf(scaled(2111), dlyB1Cap - 2)
    private val tapR6 = minOf(scaled(335), apB2Cap - 2)
    private val tapR7 = minOf(scaled(121), dlyB2Cap - 2)

    private var bwState = 0f
    private var lfoPhaseA = 0f
    private var lfoPhaseB = 0.37f
    private var curModDelayA = scaled(672).toFloat()
    private var curModDelayB = scaled(908).toFloat()
    private var tankOutA = 0f
    private var tankOutB = 0f
    private var lastFreezeBlend = 0f

    // Control-rate precomputed coefficients
    private var blkRt60Gain = 0.85f
    private var blkDampBase = 0.25f
    private var blkLfoInc = 0.00001f
    private var blkModExcursion = 0f
    private var blkBaseModA = scaled(672).toFloat()
    private var blkBaseModB = scaled(908).toFloat()
    private var blkLenA1 = scaled(4453)
    private var blkLenA2 = scaled(3720)
    private var blkLenB1 = scaled(4217)
    private var blkLenB2 = scaled(3163)
    private var smoothSize = 1.0f

    fun reset() {
        ap1.fill(0f); ap2.fill(0f); ap3.fill(0f); ap4.fill(0f)
        modApA.fill(0f); dlyA1.fill(0f); apA2.fill(0f); dlyA2.fill(0f)
        modApB.fill(0f); dlyB1.fill(0f); apB2.fill(0f); dlyB2.fill(0f)
        dampStateA = 0f; dampStateB = 0f; bwState = 0f
        dcAX = 0f; dcAY = 0f; dcBX = 0f; dcBY = 0f
        tankOutA = 0f; tankOutB = 0f
        lastFreezeBlend = 0f
    }

    fun prepareSubBlock(
        decaySec: Float,
        size: Float,
        damping: Float,
        modDepth: Float,
        modRateHz: Float
    ) {
        val targetSize = size.coerceIn(0.4f, 1.5f)
        smoothSize += (targetSize - smoothSize) * 0.14f
        val avgLoopSec = (0.31f * smoothSize).coerceAtLeast(0.12f)
        blkRt60Gain = verbFastExpNeg(-6.907755f * avgLoopSec / decaySec.coerceIn(0.2f, 20f))
            .coerceIn(0.18f, 0.958f)
        // Frequency-matched 1-pole damping so 22.05kHz half-rate matches 44.1kHz timbre identically
        val d = damping.coerceIn(0f, 0.92f)
        val dampCutHz = minOf(1200f + (1f - d) * (1f - d) * 14500f, sampleRate * 0.44f)
        blkDampBase = verbFastExpNeg(-(2.0 * PI).toFloat() * dampCutHz / sampleRate).coerceIn(0.02f, 0.86f)
        blkLfoInc = modRateHz.coerceIn(0.05f, 4f) / sampleRate
        blkModExcursion = modDepth.coerceIn(0f, 1f) * 16f * srScale
        blkBaseModA = (scaled(672) * smoothSize).coerceIn(16f, (modApACap - 28).toFloat())
        blkBaseModB = (scaled(908) * smoothSize).coerceIn(16f, (modApBCap - 28).toFloat())
        blkLenA1 = (scaled(4453) * smoothSize).roundToInt().coerceIn(32, dlyA1Cap - 4)
        blkLenA2 = (scaled(3720) * smoothSize).roundToInt().coerceIn(32, dlyA2Cap - 4)
        blkLenB1 = (scaled(4217) * smoothSize).roundToInt().coerceIn(32, dlyB1Cap - 4)
        blkLenB2 = (scaled(3163) * smoothSize).roundToInt().coerceIn(32, dlyB2Cap - 4)
    }

    /**
     * Block-level Dattorro Plate processor (`frames <= 64`).
     * All delay FloatArrays, masks, indices, and filter states are hoisted into local registers
     * for maximum ART JIT vectorization & zero `%` operations.
     */
    fun processSubBlock(
        inL: FloatArray,
        inR: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        freeze: Boolean
    ) {
        if (frames <= 0) return

        val targetFreeze = if (freeze) 1f else 0f
        lastFreezeBlend += (targetFreeze - lastFreezeBlend) * (0.002f * frames).coerceAtMost(0.25f)
        val freezeB = lastFreezeBlend
        val oneMinusFreeze = 1f - freezeB

        val decayGain = blkRt60Gain * oneMinusFreeze + 0.9965f * freezeB
        val dampCoeff = blkDampBase * (1f - freezeB * 0.90f)
        val dampInv = 1f - dampCoeff
        val dd1 = 0.68f
        val dd2 = (decayGain + 0.14f).coerceIn(0.24f, 0.48f)

        lfoPhaseA += blkLfoInc * frames; if (lfoPhaseA >= 1f) lfoPhaseA -= 1f
        lfoPhaseB += blkLfoInc * 1.13f * frames; if (lfoPhaseB >= 1f) lfoPhaseB -= 1f
        val targetModA = (blkBaseModA + verbFastSin01(lfoPhaseA) * blkModExcursion)
            .coerceIn(8f, (modApACap - 4).toFloat())
        var cosPhaseB = lfoPhaseB + 0.25f
        if (cosPhaseB >= 1f) cosPhaseB -= 1f
        val targetModB = (blkBaseModB + verbFastSin01(cosPhaseB) * blkModExcursion)
            .coerceIn(8f, (modApBCap - 4).toFloat())

        val invF = 1f / frames.toFloat()
        var modDelayA = curModDelayA
        var modDelayB = curModDelayB
        val stepModA = (targetModA - modDelayA) * invF
        val stepModB = (targetModB - modDelayB) * invF

        // Hoist all FloatArray references, masks, lengths, and indices into locals for ART JIT
        val bAp1 = ap1; val mAp1 = ap1Mask; val dAp1 = ap1Delay; var iAp1 = ap1Idx
        val bAp2 = ap2; val mAp2 = ap2Mask; val dAp2 = ap2Delay; var iAp2 = ap2Idx
        val bAp3 = ap3; val mAp3 = ap3Mask; val dAp3 = ap3Delay; var iAp3 = ap3Idx
        val bAp4 = ap4; val mAp4 = ap4Mask; val dAp4 = ap4Delay; var iAp4 = ap4Idx

        val bModA = modApA; val mModA = modApAMask; var iModA = modApAIdx
        val bDlyA1 = dlyA1; val mDlyA1 = dlyA1Mask; val lenA1 = blkLenA1; var iDlyA1 = dlyA1Idx
        val bApA2 = apA2; val mApA2 = apA2Mask; val dApA2 = apA2Delay; var iApA2 = apA2Idx
        val bDlyA2 = dlyA2; val mDlyA2 = dlyA2Mask; val lenA2 = blkLenA2; var iDlyA2 = dlyA2Idx

        val bModB = modApB; val mModB = modApBMask; var iModB = modApBIdx
        val bDlyB1 = dlyB1; val mDlyB1 = dlyB1Mask; val lenB1 = blkLenB1; var iDlyB1 = dlyB1Idx
        val bApB2 = apB2; val mApB2 = apB2Mask; val dApB2 = apB2Delay; var iApB2 = apB2Idx
        val bDlyB2 = dlyB2; val mDlyB2 = dlyB2Mask; val lenB2 = blkLenB2; var iDlyB2 = dlyB2Idx

        val tL1 = tapL1; val tL2 = tapL2; val tL3 = tapL3; val tL4 = tapL4; val tL5 = tapL5; val tL6 = tapL6; val tL7 = tapL7
        val tR1 = tapR1; val tR2 = tapR2; val tR3 = tapR3; val tR4 = tapR4; val tR5 = tapR5; val tR6 = tapR6; val tR7 = tapR7

        var bw = bwState
        var dampA = dampStateA; var dAx = dcAX; var dAy = dcAY
        var dampB = dampStateB; var dBx = dcBX; var dBy = dcBY
        var tOutA = tankOutA
        var tOutB = tankOutB

        val bwC = bwCoeff
        val dcC = dcCoeff
        for (s in 0 until frames) {
            val inMono = (inL[s] + inR[s]) * 0.5f
            val safeIn = verbSoftClipHot(inMono * 0.72f) * 0.88f
            bw += bwC * (safeIn - bw)
            val gatedInput = bw * oneMinusFreeze

            // 4-stage Input All-Pass diffusion (power-of-two bitmask, inlined)
            val del1 = bAp1[(iAp1 - dAp1) and mAp1]
            val v1 = gatedInput - 0.72f * del1
            bAp1[iAp1] = v1; iAp1 = (iAp1 + 1) and mAp1
            var x = del1 + 0.72f * v1

            val del2 = bAp2[(iAp2 - dAp2) and mAp2]
            val v2 = x - 0.72f * del2
            bAp2[iAp2] = v2; iAp2 = (iAp2 + 1) and mAp2
            x = del2 + 0.72f * v2

            val del3 = bAp3[(iAp3 - dAp3) and mAp3]
            val v3 = x - 0.60f * del3
            bAp3[iAp3] = v3; iAp3 = (iAp3 + 1) and mAp3
            x = del3 + 0.60f * v3

            val del4 = bAp4[(iAp4 - dAp4) and mAp4]
            val v4 = x - 0.60f * del4
            bAp4[iAp4] = v4; iAp4 = (iAp4 + 1) and mAp4
            x = del4 + 0.60f * v4

            // --- TANK A ---
            val inA = verbSoftClipHot((x + tOutB * decayGain) * 0.82f)
            val posA = iModA - modDelayA
            var ia0 = posA.toInt(); if (posA < ia0) ia0 -= 1
            val fa = posA - ia0
            val ma0 = bModA[ia0 and mModA]
            val tapModA = ma0 + (bModA[(ia0 + 1) and mModA] - ma0) * fa
            val vModA = inA + tapModA * dd1
            bModA[iModA] = vModA; iModA = (iModA + 1) and mModA
            val outModA = tapModA - vModA * dd1

            bDlyA1[iDlyA1] = outModA
            val outDlyA1 = bDlyA1[(iDlyA1 - lenA1) and mDlyA1]
            iDlyA1 = (iDlyA1 + 1) and mDlyA1

            dampA = outDlyA1 * dampInv + dampA * dampCoeff
            val dcNextA = dampA - dAx + dcC * dAy
            dAx = dampA; dAy = dcNextA
            val dampedA = dcNextA * decayGain

            val delA2 = bApA2[(iApA2 - dApA2) and mApA2]
            val vA2 = dampedA + dd2 * delA2
            bApA2[iApA2] = vA2; iApA2 = (iApA2 + 1) and mApA2
            val outApA2 = delA2 - dd2 * vA2

            bDlyA2[iDlyA2] = outApA2
            val newTankOutA = bDlyA2[(iDlyA2 - lenA2) and mDlyA2]
            iDlyA2 = (iDlyA2 + 1) and mDlyA2

            // --- TANK B ---
            val inB = verbSoftClipHot((x + tOutA * decayGain) * 0.82f)
            val posB = iModB - modDelayB
            var ib0 = posB.toInt(); if (posB < ib0) ib0 -= 1
            val fb = posB - ib0
            val mb0 = bModB[ib0 and mModB]
            val tapModB = mb0 + (bModB[(ib0 + 1) and mModB] - mb0) * fb
            val vModB = inB + tapModB * dd1
            bModB[iModB] = vModB; iModB = (iModB + 1) and mModB
            val outModB = tapModB - vModB * dd1

            bDlyB1[iDlyB1] = outModB
            val outDlyB1 = bDlyB1[(iDlyB1 - lenB1) and mDlyB1]
            iDlyB1 = (iDlyB1 + 1) and mDlyB1

            dampB = outDlyB1 * dampInv + dampB * dampCoeff
            val dcNextB = dampB - dBx + dcC * dBy
            dBx = dampB; dBy = dcNextB
            val dampedB = dcNextB * decayGain

            val delB2 = bApB2[(iApB2 - dApB2) and mApB2]
            val vB2 = dampedB + dd2 * delB2
            bApB2[iApB2] = vB2; iApB2 = (iApB2 + 1) and mApB2
            val outApB2 = delB2 - dd2 * vB2

            bDlyB2[iDlyB2] = outApB2
            val newTankOutB = bDlyB2[(iDlyB2 - lenB2) and mDlyB2]
            iDlyB2 = (iDlyB2 + 1) and mDlyB2

            tOutA = newTankOutA
            tOutB = newTankOutB

            // Multi-tap stereo output pickup (all power-of-two & mask!)
            val tapL = bDlyB1[(iDlyB1 - tL1) and mDlyB1] +
                bDlyB1[(iDlyB1 - tL2) and mDlyB1] -
                bApB2[(iApB2 - tL3) and mApB2] +
                bDlyB2[(iDlyB2 - tL4) and mDlyB2] -
                bDlyA1[(iDlyA1 - tL5) and mDlyA1] -
                bApA2[(iApA2 - tL6) and mApA2] -
                bDlyA2[(iDlyA2 - tL7) and mDlyA2]

            val tapR = bDlyA1[(iDlyA1 - tR1) and mDlyA1] +
                bDlyA1[(iDlyA1 - tR2) and mDlyA1] -
                bApA2[(iApA2 - tR3) and mApA2] +
                bDlyA2[(iDlyA2 - tR4) and mDlyA2] -
                bDlyB1[(iDlyB1 - tR5) and mDlyB1] -
                bApB2[(iApB2 - tR6) and mApB2] -
                bDlyB2[(iDlyB2 - tR7) and mDlyB2]

            outL[s] = tapL * 0.26f
            outR[s] = tapR * 0.26f

            modDelayA += stepModA
            modDelayB += stepModB
        }

        // Write back hoisted indices & denormal-flushed filter states once per sub-block
        ap1Idx = iAp1; ap2Idx = iAp2; ap3Idx = iAp3; ap4Idx = iAp4
        modApAIdx = iModA; dlyA1Idx = iDlyA1; apA2Idx = iApA2; dlyA2Idx = iDlyA2
        modApBIdx = iModB; dlyB1Idx = iDlyB1; apB2Idx = iApB2; dlyB2Idx = iDlyB2
        bwState = verbFlush(bw)
        dampStateA = verbFlush(dampA); dcAX = verbFlush(dAx); dcAY = verbFlush(dAy)
        dampStateB = verbFlush(dampB); dcBX = verbFlush(dBx); dcBY = verbFlush(dBy)
        tankOutA = verbFlush(tOutA); tankOutB = verbFlush(tOutB)
        curModDelayA = targetModA
        curModDelayB = targetModB
    }
}

// =========================================================================================
// 2. HADAMARD FDN ENGINE: ECO (UNROLLED 4×4 FDN) & HQ (HOISTED 8×8 FDN) + CONDITIONAL SHIMMER
// =========================================================================================

internal class HadamardFdnEngine(private val sampleRate: Float) {
    companion object {
        private const val CHANNELS_HQ = 8
        private const val CHANNELS_ECO = 4
        // 8192 samples @ 44.1kHz = 185.7 ms (plenty for 82.9ms * 1.5x Size + mod; half the cache footprint!)
        private const val BUF_SIZE = 8192
        private const val BUF_MASK = BUF_SIZE - 1
        private const val HADAMARD_8_NORM = 0.35355338f // 1 / sqrt(8)
        private const val HADAMARD_4_NORM = 0.5f        // 1 / sqrt(4)
        private const val TWO_PI = (2.0 * PI).toFloat()

        // First 4 delays are well-spread prime ratios for lush Eco 4×4 stereo density; all 8 for HQ 8×8
        private val BASE_DELAY_MS = floatArrayOf(
            31.3f, 43.7f, 59.3f, 76.9f, 35.9f, 49.3f, 64.7f, 82.9f
        )
        private val LFO_RATE_MULT = floatArrayOf(
            0.81f, 1.07f, 0.93f, 1.19f, 0.74f, 1.27f, 0.89f, 1.13f
        )
        private val INPUT_SIGN_L = floatArrayOf(1f, -1f, 1f, -1f, 1f, -1f, 1f, -1f)
        private val INPUT_SIGN_R = floatArrayOf(1f, 1f, -1f, -1f, 1f, 1f, -1f, -1f)

        private const val SHIMMER_BUF_SIZE = 4096
        private const val SHIMMER_BUF_MASK = SHIMMER_BUF_SIZE - 1
    }

    // 8 pre-allocated power-of-two delay lines (indices 0..3 used in Eco, 0..7 in HQ)
    private val delayLines = Array(CHANNELS_HQ) { FloatArray(BUF_SIZE) }
    private val writeIdx = IntArray(CHANNELS_HQ)
    private val dampLp = FloatArray(CHANNELS_HQ)
    private val hpState = FloatArray(CHANNELS_HQ)
    private val lfoPhase = FloatArray(CHANNELS_HQ) { it * 0.125f }

    // Control-rate interpolated delay lengths per channel (zero per-sample LFO trig!)
    private val curDelaySamples = FloatArray(CHANNELS_HQ) { BASE_DELAY_MS[it] * 0.001f * sampleRate }
    private val stepDelaySamples = FloatArray(CHANNELS_HQ)

    // Pre-allocated dual-grain +12st Shimmer pitch shifter (skipped completely when shimmer <= 0.001f!)
    private val shimmerBuf = FloatArray(SHIMMER_BUF_SIZE)
    private var shimmerWriteIdx = 0
    private var grainPhaseA = 0f
    private var grainPhaseB = 0.5f
    private val grainLenSamples = (sampleRate * 0.056f).coerceIn(512f, 2400f)
    private val invGrainLen = 1f / grainLenSamples
    private var shimmerLp = 0f

    // Freeze smooth crossfade
    private var freezeBlend = 0f

    // Control-rate precomputed per-channel delay lengths, RT60 gains & filter coeffs
    private val blkBaseSamples = FloatArray(CHANNELS_HQ)
    private val blkLineGain = FloatArray(CHANNELS_HQ)
    private val blkLfoStep = FloatArray(CHANNELS_HQ)
    private var blkLpCoeff = 0.5f
    private var blkHpCoeff = 0.01f
    private var blkModSamplesMax = 0f
    private var blkEffShimmer = 0f
    private var blkIsNoir = false
    private var smoothSizeScale = 1.0f

    fun reset() {
        for (c in 0 until CHANNELS_HQ) {
            delayLines[c].fill(0f)
            writeIdx[c] = 0
            dampLp[c] = 0f
            hpState[c] = 0f
        }
        shimmerBuf.fill(0f)
        shimmerWriteIdx = 0
        shimmerLp = 0f
        freezeBlend = 0f
    }

    fun prepareSubBlock(
        mode: AuraVerbMode,
        decaySec: Float,
        size: Float,
        damping: Float,
        lowCutHz: Float,
        highCutHz: Float,
        modDepth: Float,
        modRateHz: Float,
        shimmerAmt: Float,
        hqMode: Boolean
    ) {
        val targetSizeScale = when (mode) {
            AuraVerbMode.ROOM -> size.coerceIn(0.4f, 1.5f) * 0.52f
            else -> size.coerceIn(0.4f, 1.5f)
        }
        smoothSizeScale += (targetSizeScale - smoothSizeScale) * 0.14f

        val effHighCutHz = if (mode == AuraVerbMode.NOIR_DARK) {
            minOf(highCutHz, 3600f)
        } else {
            highCutHz
        }
        val nyquistSafe = sampleRate * 0.44f
        val dampCutHz = minOf(effHighCutHz * (1f - damping.coerceIn(0f, 0.92f) * 0.72f), nyquistSafe).coerceIn(800f, nyquistSafe)
        blkLpCoeff = (1f - verbFastExpNeg(-TWO_PI * dampCutHz / sampleRate)).coerceIn(0.02f, 0.98f)
        blkHpCoeff = (1f - verbFastExpNeg(-TWO_PI * lowCutHz.coerceIn(30f, 800f) / sampleRate)).coerceIn(0.004f, 0.28f)
        blkModSamplesMax = modDepth.coerceIn(0f, 1f) * sampleRate * 0.0020f
        val baseLfoInc = modRateHz.coerceIn(0.05f, 4f) / sampleRate
        val safeDecaySec = decaySec.coerceIn(0.2f, 20f)
        blkEffShimmer = if (mode == AuraVerbMode.SHIMMER) shimmerAmt.coerceIn(0f, 1f) else 0f
        blkIsNoir = mode == AuraVerbMode.NOIR_DARK

        val maxFeedback = if (blkEffShimmer > 0.001f) 0.945f else 0.960f
        val activeChannels = if (hqMode) CHANNELS_HQ else CHANNELS_ECO

        for (c in 0 until activeChannels) {
            val baseSamples = (BASE_DELAY_MS[c] * 0.001f * sampleRate * smoothSizeScale)
                .coerceIn(24f, (BUF_SIZE - 256).toFloat())
            blkBaseSamples[c] = baseSamples
            val delaySec = baseSamples / sampleRate
            blkLineGain[c] = verbFastExpNeg(-6.907755f * delaySec / safeDecaySec)
                .coerceIn(0.10f, maxFeedback)
            blkLfoStep[c] = baseLfoInc * LFO_RATE_MULT[c]
        }
    }

    /**
     * Dispatches to either ultra-fast unrolled **Eco 4×4 FDN** (default, ~2–3x lighter on ARM64)
     * or hoisted **HQ 8×8 FDN** (`hqMode == true`).
     */
    fun processSubBlock(
        inL: FloatArray,
        inR: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        freeze: Boolean,
        hqMode: Boolean
    ) {
        if (frames <= 0) return
        if (hqMode) {
            processSubBlockHq8(inL, inR, outL, outR, frames, freeze)
        } else {
            processSubBlockEco4(inL, inR, outL, outR, frames, freeze)
        }
    }

    /**
     * Ultra-fast unrolled 4×4 Hadamard FDN for Eco mode:
     * - All 4 delay FloatArrays hoisted into local `val`s (zero 2D array derefs, zero inner loop).
     * - All state variables held in scalar CPU registers and written back once per 64-sample sub-block.
     * - Power-of-two `& BUF_MASK` indexing, conditional Shimmer skip (`<= 0.001f`).
     */
    private fun processSubBlockEco4(
        inL: FloatArray,
        inR: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        freeze: Boolean
    ) {
        val targetFreeze = if (freeze) 1f else 0f
        freezeBlend += (targetFreeze - freezeBlend) * (0.002f * frames).coerceAtMost(0.25f)
        val fBlend = freezeBlend
        val oneMinusFreeze = 1f - fBlend

        val lpC = blkLpCoeff * oneMinusFreeze + 0.94f * fBlend
        val hpC = blkHpCoeff * oneMinusFreeze + 0.003f * fBlend
        val invF = 1f / frames.toFloat()

        for (c in 0 until CHANNELS_ECO) {
            var p = lfoPhase[c] + blkLfoStep[c] * frames
            if (p >= 1f) p -= 1f
            lfoPhase[c] = p
            val targetD = (blkBaseSamples[c] + verbFastSin01(p) * blkModSamplesMax)
                .coerceIn(16f, (BUF_SIZE - 8).toFloat())
            stepDelaySamples[c] = (targetD - curDelaySamples[c]) * invF
        }

        val inGate = oneMinusFreeze * 0.34f
        val shimmerActive = blkEffShimmer > 0.001f
        val shimmerGain = blkEffShimmer * 0.24f * (1f - fBlend * 0.70f)
        val isNoir = blkIsNoir

        // Hoist all 4 delay buffers and scalar state into ART JIT registers
        val d0 = delayLines[0]; val d1 = delayLines[1]; val d2 = delayLines[2]; val d3 = delayLines[3]
        var w0 = writeIdx[0]; var w1 = writeIdx[1]; var w2 = writeIdx[2]; var w3 = writeIdx[3]
        var lp0 = dampLp[0]; var lp1 = dampLp[1]; var lp2 = dampLp[2]; var lp3 = dampLp[3]
        var hp0 = hpState[0]; var hp1 = hpState[1]; var hp2 = hpState[2]; var hp3 = hpState[3]
        var cd0 = curDelaySamples[0]; var cd1 = curDelaySamples[1]; var cd2 = curDelaySamples[2]; var cd3 = curDelaySamples[3]
        val sd0 = stepDelaySamples[0]; val sd1 = stepDelaySamples[1]; val sd2 = stepDelaySamples[2]; val sd3 = stepDelaySamples[3]
        val g0 = blkLineGain[0] * oneMinusFreeze + 0.9965f * fBlend
        val g1 = blkLineGain[1] * oneMinusFreeze + 0.9965f * fBlend
        val g2 = blkLineGain[2] * oneMinusFreeze + 0.9965f * fBlend
        val g3 = blkLineGain[3] * oneMinusFreeze + 0.9965f * fBlend
        val mask = BUF_MASK

        for (s in 0 until frames) {
            val safeL = verbSoftClipHot(inL[s] * 0.72f) * 0.88f
            val safeR = verbSoftClipHot(inR[s] * 0.72f) * 0.88f

            // Line 0
            cd0 += sd0
            val p0 = w0 - cd0; var i0 = p0.toInt(); if (p0 < i0) i0 -= 1
            val a0r = d0[i0 and mask]; val raw0 = a0r + (d0[(i0 + 1) and mask] - a0r) * (p0 - i0)
            lp0 += lpC * (raw0 - lp0); hp0 += hpC * (lp0 - hp0)
            val t0 = (lp0 - hp0) * g0

            // Line 1
            cd1 += sd1
            val p1 = w1 - cd1; var i1 = p1.toInt(); if (p1 < i1) i1 -= 1
            val a1r = d1[i1 and mask]; val raw1 = a1r + (d1[(i1 + 1) and mask] - a1r) * (p1 - i1)
            lp1 += lpC * (raw1 - lp1); hp1 += hpC * (lp1 - hp1)
            val t1 = (lp1 - hp1) * g1

            // Line 2
            cd2 += sd2
            val p2 = w2 - cd2; var i2 = p2.toInt(); if (p2 < i2) i2 -= 1
            val a2r = d2[i2 and mask]; val raw2 = a2r + (d2[(i2 + 1) and mask] - a2r) * (p2 - i2)
            lp2 += lpC * (raw2 - lp2); hp2 += hpC * (lp2 - hp2)
            val t2 = (lp2 - hp2) * g2

            // Line 3
            cd3 += sd3
            val p3 = w3 - cd3; var i3 = p3.toInt(); if (p3 < i3) i3 -= 1
            val a3r = d3[i3 and mask]; val raw3 = a3r + (d3[(i3 + 1) and mask] - a3r) * (p3 - i3)
            lp3 += lpC * (raw3 - lp3); hp3 += hpC * (lp3 - hp3)
            val t3 = (lp3 - hp3) * g3

            // Conditional Shimmer (100% bypassed when shimmer <= 0.001f!)
            var shimFeed = 0f
            if (shimmerActive) {
                val shifted = processOctaveUpGrain(verbSoftClipHot((t0 + t1 + t2 + t3) * 0.25f))
                shimmerLp += 0.32f * (shifted - shimmerLp)
                shimFeed = verbSoftClipHot(shimmerLp * 1.1f) * shimmerGain
            }

            // Orthogonal 4×4 Fast Walsh-Hadamard Butterfly (energy-preserving: * 0.5f)
            val h0 = t0 + t1; val h1 = t0 - t1
            val h2 = t2 + t3; val h3 = t2 - t3
            val m0 = (h0 + h2) * HADAMARD_4_NORM
            val m1 = (h1 + h3) * HADAMARD_4_NORM
            val m2 = (h0 - h2) * HADAMARD_4_NORM
            val m3 = (h1 - h3) * HADAMARD_4_NORM

            val inSum = (safeL + safeR) * inGate
            val inDiff = (safeL - safeR) * inGate

            var n0 = m0 + inSum + shimFeed
            var n1 = m1 - inDiff - shimFeed
            var n2 = m2 + inDiff + shimFeed
            var n3 = m3 - inSum - shimFeed

            if (isNoir) {
                n0 = verbFastTanh(n0 * 1.05f) * 0.92f
                n1 = verbFastTanh(n1 * 1.05f) * 0.92f
                n2 = verbFastTanh(n2 * 1.05f) * 0.92f
                n3 = verbFastTanh(n3 * 1.05f) * 0.92f
            } else {
                n0 = verbSoftClipHot(n0)
                n1 = verbSoftClipHot(n1)
                n2 = verbSoftClipHot(n2)
                n3 = verbSoftClipHot(n3)
            }

            d0[w0] = n0; w0 = (w0 + 1) and mask
            d1[w1] = n1; w1 = (w1 + 1) and mask
            d2[w2] = n2; w2 = (w2 + 1) and mask
            d3[w3] = n3; w3 = (w3 + 1) and mask

            // Wide decorrelated stereo readout
            outL[s] = (t0 + t2 - t1 * 0.35f) * 0.46f
            outR[s] = (t1 + t3 - t2 * 0.35f) * 0.46f
        }

        // Write back register states with denormal flush once per 64-sample sub-block
        writeIdx[0] = w0; writeIdx[1] = w1; writeIdx[2] = w2; writeIdx[3] = w3
        dampLp[0] = verbFlush(lp0); dampLp[1] = verbFlush(lp1); dampLp[2] = verbFlush(lp2); dampLp[3] = verbFlush(lp3)
        hpState[0] = verbFlush(hp0); hpState[1] = verbFlush(hp1); hpState[2] = verbFlush(hp2); hpState[3] = verbFlush(hp3)
        curDelaySamples[0] = cd0; curDelaySamples[1] = cd1; curDelaySamples[2] = cd2; curDelaySamples[3] = cd3
        if (shimmerActive) shimmerLp = verbFlush(shimmerLp)
    }

    /**
     * Hoisted 8×8 Hadamard FDN for HQ mode (power-of-two `& mask`, hoisted delay buffers,
     * conditional shimmer skip, hot-only soft clip).
     */
    private fun processSubBlockHq8(
        inL: FloatArray,
        inR: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        freeze: Boolean
    ) {
        val targetFreeze = if (freeze) 1f else 0f
        freezeBlend += (targetFreeze - freezeBlend) * (0.002f * frames).coerceAtMost(0.25f)
        val fBlend = freezeBlend
        val oneMinusFreeze = 1f - fBlend

        val lpC = blkLpCoeff * oneMinusFreeze + 0.94f * fBlend
        val hpC = blkHpCoeff * oneMinusFreeze + 0.003f * fBlend
        val invF = 1f / frames.toFloat()

        for (c in 0 until CHANNELS_HQ) {
            var p = lfoPhase[c] + blkLfoStep[c] * frames
            if (p >= 1f) p -= 1f
            lfoPhase[c] = p
            val targetD = (blkBaseSamples[c] + verbFastSin01(p) * blkModSamplesMax)
                .coerceIn(16f, (BUF_SIZE - 8).toFloat())
            stepDelaySamples[c] = (targetD - curDelaySamples[c]) * invF
        }

        val inGate = oneMinusFreeze * 0.25f
        val shimmerActive = blkEffShimmer > 0.001f
        val shimmerGain = blkEffShimmer * 0.24f * (1f - fBlend * 0.70f)
        val isNoir = blkIsNoir

        // Hoist all 8 delay line arrays & state arrays into locals
        val d0 = delayLines[0]; val d1 = delayLines[1]; val d2 = delayLines[2]; val d3 = delayLines[3]
        val d4 = delayLines[4]; val d5 = delayLines[5]; val d6 = delayLines[6]; val d7 = delayLines[7]
        val wArr = writeIdx
        val lpArr = dampLp
        val hpArr = hpState
        val cdArr = curDelaySamples
        val sdArr = stepDelaySamples
        val gArr = blkLineGain
        val mask = BUF_MASK

        val g0 = gArr[0] * oneMinusFreeze + 0.9965f * fBlend
        val g1 = gArr[1] * oneMinusFreeze + 0.9965f * fBlend
        val g2 = gArr[2] * oneMinusFreeze + 0.9965f * fBlend
        val g3 = gArr[3] * oneMinusFreeze + 0.9965f * fBlend
        val g4 = gArr[4] * oneMinusFreeze + 0.9965f * fBlend
        val g5 = gArr[5] * oneMinusFreeze + 0.9965f * fBlend
        val g6 = gArr[6] * oneMinusFreeze + 0.9965f * fBlend
        val g7 = gArr[7] * oneMinusFreeze + 0.9965f * fBlend

        for (s in 0 until frames) {
            val safeL = verbSoftClipHot(inL[s] * 0.72f) * 0.88f
            val safeR = verbSoftClipHot(inR[s] * 0.72f) * 0.88f

            val t0 = readAndShapeLine(d0, wArr[0], cdArr, sdArr, lpArr, hpArr, 0, lpC, hpC, g0, mask)
            val t1 = readAndShapeLine(d1, wArr[1], cdArr, sdArr, lpArr, hpArr, 1, lpC, hpC, g1, mask)
            val t2 = readAndShapeLine(d2, wArr[2], cdArr, sdArr, lpArr, hpArr, 2, lpC, hpC, g2, mask)
            val t3 = readAndShapeLine(d3, wArr[3], cdArr, sdArr, lpArr, hpArr, 3, lpC, hpC, g3, mask)
            val t4 = readAndShapeLine(d4, wArr[4], cdArr, sdArr, lpArr, hpArr, 4, lpC, hpC, g4, mask)
            val t5 = readAndShapeLine(d5, wArr[5], cdArr, sdArr, lpArr, hpArr, 5, lpC, hpC, g5, mask)
            val t6 = readAndShapeLine(d6, wArr[6], cdArr, sdArr, lpArr, hpArr, 6, lpC, hpC, g6, mask)
            val t7 = readAndShapeLine(d7, wArr[7], cdArr, sdArr, lpArr, hpArr, 7, lpC, hpC, g7, mask)

            var shimFeed = 0f
            if (shimmerActive) {
                val shifted = processOctaveUpGrain(verbSoftClipHot((t0 + t1 + t2 + t3 + t4 + t5 + t6 + t7) * 0.14f))
                shimmerLp += 0.32f * (shifted - shimmerLp)
                shimFeed = verbSoftClipHot(shimmerLp * 1.1f) * shimmerGain
            }

            // Inlined 8×8 Fast Walsh-Hadamard butterfly
            val a0 = t0 + t1; val a1 = t0 - t1
            val a2 = t2 + t3; val a3 = t2 - t3
            val a4 = t4 + t5; val a5 = t4 - t5
            val a6 = t6 + t7; val a7 = t6 - t7

            val b0 = a0 + a2; val b1 = a1 + a3; val b2 = a0 - a2; val b3 = a1 - a3
            val b4 = a4 + a6; val b5 = a5 + a7; val b6 = a4 - a6; val b7 = a5 - a7

            val inSum = (safeL + safeR) * inGate
            val inDiff = (safeL - safeR) * inGate

            writeLine(d0, wArr, 0, (b0 + b4) * HADAMARD_8_NORM + inSum + shimFeed, isNoir, mask)
            writeLine(d1, wArr, 1, (b1 + b5) * HADAMARD_8_NORM - inDiff - shimFeed, isNoir, mask)
            writeLine(d2, wArr, 2, (b2 + b6) * HADAMARD_8_NORM + inDiff + shimFeed, isNoir, mask)
            writeLine(d3, wArr, 3, (b3 + b7) * HADAMARD_8_NORM - inSum - shimFeed, isNoir, mask)
            writeLine(d4, wArr, 4, (b0 - b4) * HADAMARD_8_NORM + inSum + shimFeed, isNoir, mask)
            writeLine(d5, wArr, 5, (b1 - b5) * HADAMARD_8_NORM - inDiff - shimFeed, isNoir, mask)
            writeLine(d6, wArr, 6, (b2 - b6) * HADAMARD_8_NORM + inDiff + shimFeed, isNoir, mask)
            writeLine(d7, wArr, 7, (b3 - b7) * HADAMARD_8_NORM - inSum - shimFeed, isNoir, mask)

            outL[s] = (t0 + t2 - t4 + t6) * 0.34f
            outR[s] = (t1 - t3 + t5 + t7) * 0.34f
        }

        for (c in 0 until CHANNELS_HQ) {
            lpArr[c] = verbFlush(lpArr[c])
            hpArr[c] = verbFlush(hpArr[c])
        }
        if (shimmerActive) shimmerLp = verbFlush(shimmerLp)
    }

    private inline fun readAndShapeLine(
        buf: FloatArray,
        wIdx: Int,
        cdArr: FloatArray,
        sdArr: FloatArray,
        lpArr: FloatArray,
        hpArr: FloatArray,
        c: Int,
        lpC: Float,
        hpC: Float,
        gain: Float,
        mask: Int
    ): Float {
        val d = cdArr[c] + sdArr[c]
        cdArr[c] = d
        val pos = wIdx - d
        var i0 = pos.toInt()
        if (pos < i0) i0 -= 1
        val a = buf[i0 and mask]
        val raw = a + (buf[(i0 + 1) and mask] - a) * (pos - i0)
        val lp = lpArr[c] + lpC * (raw - lpArr[c])
        lpArr[c] = lp
        val hp = hpArr[c] + hpC * (lp - hpArr[c])
        hpArr[c] = hp
        return (lp - hp) * gain
    }

    private inline fun writeLine(
        buf: FloatArray,
        wArr: IntArray,
        c: Int,
        value: Float,
        isNoir: Boolean,
        mask: Int
    ) {
        val shaped = if (isNoir) verbFastTanh(value * 1.05f) * 0.92f else verbSoftClipHot(value)
        val w = wArr[c]
        buf[w] = shaped
        wArr[c] = (w + 1) and mask
    }

    private fun processOctaveUpGrain(input: Float): Float {
        val sBuf = shimmerBuf
        val sMask = SHIMMER_BUF_MASK
        val wIdx = shimmerWriteIdx
        sBuf[wIdx] = input

        val delayA = (1f - grainPhaseA) * grainLenSamples
        val delayB = (1f - grainPhaseB) * grainLenSamples

        var cPhaseA = grainPhaseA + 0.25f; if (cPhaseA >= 1f) cPhaseA -= 1f
        var cPhaseB = grainPhaseB + 0.25f; if (cPhaseB >= 1f) cPhaseB -= 1f
        val winA = 0.5f * (1f - verbFastSin01(cPhaseA))
        val winB = 0.5f * (1f - verbFastSin01(cPhaseB))

        val posA = wIdx - delayA; var iA = posA.toInt(); if (posA < iA) iA -= 1
        val a0 = sBuf[iA and sMask]; val sA = a0 + (sBuf[(iA + 1) and sMask] - a0) * (posA - iA)

        val posB = wIdx - delayB; var iB = posB.toInt(); if (posB < iB) iB -= 1
        val b0 = sBuf[iB and sMask]; val sB = b0 + (sBuf[(iB + 1) and sMask] - b0) * (posB - iB)

        shimmerWriteIdx = (wIdx + 1) and sMask
        grainPhaseA += invGrainLen; if (grainPhaseA >= 1f) grainPhaseA -= 1f
        grainPhaseB += invGrainLen; if (grainPhaseB >= 1f) grainPhaseB -= 1f

        return sA * winA + sB * winB
    }
}

/**
 * Fast zero-trig parabolic sine approximation for normalized phase in [0, 1).
 * Max error < 0.001, ideal for chorus LFO & Hann grain windows (~10x faster than Math.sin).
 */
internal inline fun verbFastSin01(phase01: Float): Float {
    val x = phase01 * 2f - 1f
    val y = 4f * x * (1f - abs(x))
    return -(0.225f * (y * abs(y) - y) + y)
}
