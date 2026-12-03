package com.example.plugins.wavetable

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
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Parameter IDs, metadata specs, formatting helpers, and LFO curve generators for AuraWave.
 */
object AuraWaveParams {
    // Oscillator 1
    const val OSC1_ON = "osc1_on"
    const val OSC1_WT = "osc1_wt"
    const val OSC1_POS = "osc1_pos"
    const val OSC1_OCT = "osc1_oct"
    const val OSC1_SEMI = "osc1_semi"
    const val OSC1_UNI = "osc1_uni"
    const val OSC1_DETUNE = "osc1_detune"
    const val OSC1_SPREAD = "osc1_spread"
    const val OSC1_WARP_MODE = "osc1_warp_mode"
    const val OSC1_WARP = "osc1_warp"
    const val OSC1_LEVEL = "osc1_level"
    const val OSC1_PAN = "osc1_pan"

    // Oscillator 2
    const val OSC2_ON = "osc2_on"
    const val OSC2_WT = "osc2_wt"
    const val OSC2_POS = "osc2_pos"
    const val OSC2_OCT = "osc2_oct"
    const val OSC2_SEMI = "osc2_semi"
    const val OSC2_FINE = "osc2_fine"
    const val OSC2_UNI = "osc2_uni"
    const val OSC2_DETUNE = "osc2_detune"
    const val OSC2_SPREAD = "osc2_spread"
    const val OSC2_WARP_MODE = "osc2_warp_mode"
    const val OSC2_WARP = "osc2_warp"
    const val OSC2_LEVEL = "osc2_level"
    const val OSC2_PAN = "osc2_pan"

    // Sub & Noise
    const val SUB_SHAPE = "sub_shape"
    const val SUB_OCT = "sub_oct"
    const val SUB_LEVEL = "sub_level"
    const val NOISE_TYPE = "noise_type"
    const val NOISE_LEVEL = "noise_level"

    // Cytomic ZDF SVF Filter
    const val FLT_TYPE = "flt_type"
    const val CUTOFF = "cutoff"
    const val RESONANCE = "resonance"
    const val FLT_DRIVE = "flt_drive"
    const val FLT_KEYTRACK = "flt_keytrack"
    const val FLT_ENV2 = "flt_env2"

    // Envelopes 1 (Amp) & 2 (Mod)
    const val ENV1_ATK = "env1_atk"
    const val ENV1_DEC = "env1_dec"
    const val ENV1_SUS = "env1_sus"
    const val ENV1_REL = "env1_rel"

    const val ENV2_ATK = "env2_atk"
    const val ENV2_DEC = "env2_dec"
    const val ENV2_SUS = "env2_sus"
    const val ENV2_REL = "env2_rel"

    // LFO 1 & 2
    const val LFO1_SHAPE = "lfo1_shape"
    const val LFO1_SYNC = "lfo1_sync"
    const val LFO1_RATE = "lfo1_rate"
    const val LFO1_TRIG = "lfo1_trig"
    const val LFO1_MOD = "lfo1_mod"

    const val LFO2_SHAPE = "lfo2_shape"
    const val LFO2_SYNC = "lfo2_sync"
    const val LFO2_RATE = "lfo2_rate"
    const val LFO2_TRIG = "lfo2_trig"
    const val LFO2_MOD = "lfo2_mod"

    // Play mode
    const val MONO_MODE = "mono_mode"
    const val GLIDE = "glide"

    // Built-in FX Rack
    const val HYPER_MIX = "hyper_mix"
    const val HYPER_DETUNE = "hyper_detune"
    const val HYPER_DIM = "hyper_dim"
    const val DIST_TYPE = "dist_type"
    const val DIST_DRIVE = "dist_drive"
    const val DIST_MIX = "dist_mix"

    const val MASTER_GAIN = "master_gain"

    const val MOD_SLOT_COUNT = 6

    fun modSrcKey(slot: Int): String = "mod${slot}_src"
    fun modDstKey(slot: Int): String = "mod${slot}_dst"
    fun modAmtKey(slot: Int): String = "mod${slot}_amt"
    fun lfoPointKey(lfoNum: Int, idx: Int): String = "lfo${lfoNum}_p$idx"

    val WARP_MODES = listOf("Off", "Bend +/-", "Sync", "PWM", "FM 2→1")
    val SUB_SHAPES = listOf("Sine", "Tri", "Saw", "Square")
    val NOISE_TYPES = listOf("White", "Pink", "Vinyl Dust")
    val FILTER_TYPES = listOf("LP 12", "LP 24", "BP 12", "HP 12", "Notch")
    val LFO_SHAPES = listOf("Sine", "Tri", "Ramp Down", "Pluck", "Wobble", "Step", "Custom")
    val LFO_SYNC_LABELS = listOf("1/1", "1/2", "1/4", "1/8", "1/8T", "1/16", "1/16T", "1/32")
    val LFO_SYNC_BEATS = floatArrayOf(4f, 2f, 1f, 0.5f, 1f / 3f, 0.25f, 1f / 6f, 0.125f)
    val MOD_SOURCES = listOf("Off", "LFO 1", "LFO 2", "Env 2", "Velocity")
    val MOD_DESTINATIONS = listOf(
        "Osc1 Pos",
        "Osc2 Pos",
        "Osc1 Warp",
        "Cutoff",
        "Resonance",
        "Pitch",
        "Pan",
        "Level"
    )
    val DIST_TYPES = listOf("Soft Tube", "Hard Clip", "Wavefold")

    fun cutoffNormToHz(norm: Float): Float {
        val n = norm.coerceIn(0f, 1f)
        return (28f * (18500f / 28f).pow(n)).coerceIn(28f, 18500f)
    }

    fun cutoffHzToNorm(hz: Float): Float {
        val c = hz.coerceIn(28f, 18500f)
        return (ln((c / 28f).toDouble()) / ln((18500f / 28f).toDouble())).toFloat().coerceIn(0f, 1f)
    }

    fun formatCutoffHz(norm: Float): String {
        val hz = cutoffNormToHz(norm)
        return if (hz >= 1000f) String.format(Locale.US, "%.1fk Hz", hz / 1000f) else "${hz.roundToInt()} Hz"
    }

    fun envNormToSec(norm: Float, minSec: Float = 0.001f, maxSec: Float = 6.0f): Float {
        val n = norm.coerceIn(0f, 1f)
        return minSec + (maxSec - minSec) * (n * n * n)
    }

    fun envSecToNorm(sec: Float, minSec: Float = 0.001f, maxSec: Float = 6.0f): Float {
        val frac = ((sec.coerceIn(minSec, maxSec) - minSec) / (maxSec - minSec)).coerceIn(0f, 1f)
        return frac.pow(1f / 3f).coerceIn(0f, 1f)
    }

    fun glideMsToNorm(ms: Float): Float {
        if (ms <= 5f) return 0f
        val sec = (ms / 1000f).coerceIn(0.005f, 0.855f)
        return sqrt(((sec - 0.005f) / 0.85f).coerceIn(0f, 1f))
    }

    fun formatEnvTime(norm: Float, maxSec: Float = 6.0f): String {
        val sec = envNormToSec(norm, 0.001f, maxSec)
        return if (sec < 1f) "${(sec * 1000f).roundToInt()} ms" else String.format(Locale.US, "%.2f s", sec)
    }

    fun lfoRateToHz(sync: Float, rateNorm: Float, bpm: Double): Float {
        val n = rateNorm.coerceIn(0f, 1f)
        return if (sync >= 0.5f) {
            val idx = (n * (LFO_SYNC_BEATS.size - 1)).roundToInt().coerceIn(0, LFO_SYNC_BEATS.lastIndex)
            val beats = LFO_SYNC_BEATS[idx]
            val bps = (bpm.coerceIn(30.0, 300.0) / 60.0).toFloat()
            (bps / beats).coerceIn(0.05f, 32f)
        } else {
            (0.08f * (22f / 0.08f).pow(n)).coerceIn(0.08f, 22f)
        }
    }

    fun lfoHzToNorm(hz: Float): Float {
        val c = hz.coerceIn(0.08f, 22f)
        return (ln((c / 0.08f).toDouble()) / ln((22f / 0.08f).toDouble())).toFloat().coerceIn(0f, 1f)
    }

    fun lfoSyncToNorm(label: String): Float {
        val idx = LFO_SYNC_LABELS.indexOf(label).coerceAtLeast(0)
        return idx.toFloat() / (LFO_SYNC_LABELS.size - 1).coerceAtLeast(1)
    }

    fun formatLfoRate(sync: Float, rateNorm: Float): String {
        val n = rateNorm.coerceIn(0f, 1f)
        return if (sync >= 0.5f) {
            val idx = (n * (LFO_SYNC_LABELS.size - 1)).roundToInt().coerceIn(0, LFO_SYNC_LABELS.lastIndex)
            LFO_SYNC_LABELS[idx]
        } else {
            val hz = 0.08f * (22f / 0.08f).pow(n)
            String.format(Locale.US, "%.2f Hz", hz)
        }
    }

    /**
     * Fills a 64-point LFO curve (`0f..1f`) for one of the 6 built-in LFO shapes.
     */
    fun fillLfoPresetCurve(shapeIndex: Int, out: FloatArray) {
        val n = out.size
        for (i in 0 until n) {
            val t = i.toFloat() / (n - 1).coerceAtLeast(1)
            val v = when (shapeIndex.coerceIn(0, 5)) {
                0 -> 0.5f + 0.5f * sin(2.0 * PI * t).toFloat() // Sine
                1 -> 1f - abs(2f * t - 1f) // Triangle
                2 -> 1f - t // Ramp Down
                3 -> exp(-5.2f * t) // Pluck
                4 -> { // Wobble (double-peak dubstep/DnB curve)
                    val s = sin(PI * t).toFloat()
                    (s * s * (0.65f + 0.35f * sin(4.0 * PI * t).toFloat())).coerceIn(0f, 1f)
                }
                else -> { // Step (8-step rhythmic stutter sequence)
                    val step = (t * 8f).toInt().coerceIn(0, 7)
                    when (step) {
                        0 -> 1.0f
                        1 -> 0.12f
                        2 -> 0.90f
                        3 -> 0.10f
                        4 -> 0.96f
                        5 -> 0.25f
                        6 -> 0.85f
                        else -> 0.08f
                    }
                }
            }
            out[i] = v.coerceIn(0f, 1f)
        }
    }

    val paramSpecs: List<PluginParamSpec> = buildList {
        // Quick tile friendly core specs
        add(PluginParamSpec(OSC1_POS, "Osc1 Pos", 0f, 1f, 0.15f, "%"))
        add(PluginParamSpec(CUTOFF, "Cutoff", 0f, 1f, cutoffHzToNorm(1400f), formatter = ::formatCutoffHz))
        add(PluginParamSpec(LFO1_MOD, "LFO Mod", 0f, 1f, 1.0f, "%"))
        add(PluginParamSpec(ENV1_REL, "Release", 0f, 1f, envSecToNorm(0.40f, 0.006f, 6f), formatter = { formatEnvTime(it, 6f) }))

        // Osc 1 full specs
        add(PluginParamSpec(OSC1_ON, "Osc1 On", 0f, 1f, 1f))
        add(PluginParamSpec(OSC1_WT, "Osc1 Table", 0f, (AuraWavetableBank.BUILTIN_COUNT - 1).toFloat(), AuraWavetableBank.WT_ANALOG_SAW.toFloat(), valueLabels = AuraWavetableBank.BUILTIN_NAMES))
        add(PluginParamSpec(OSC1_OCT, "Osc1 Oct", -2f, 2f, 0f, formatter = { "${it.roundToInt()} oct" }))
        add(PluginParamSpec(OSC1_SEMI, "Osc1 Semi", -12f, 12f, 0f, formatter = { "${it.roundToInt()} st" }))
        add(PluginParamSpec(OSC1_UNI, "Osc1 Unison", 1f, 7f, 1f, formatter = { "${it.roundToInt()}v" }))
        add(PluginParamSpec(OSC1_DETUNE, "Osc1 Detune", 0f, 1f, 0.18f, "%"))
        add(PluginParamSpec(OSC1_SPREAD, "Osc1 Spread", 0f, 1f, 0.70f, "%"))
        add(PluginParamSpec(OSC1_WARP_MODE, "Osc1 Warp Mode", 0f, 4f, 0f, valueLabels = WARP_MODES))
        add(PluginParamSpec(OSC1_WARP, "Osc1 Warp", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(OSC1_LEVEL, "Osc1 Level", 0f, 1f, 0.80f, "%"))
        add(PluginParamSpec(OSC1_PAN, "Osc1 Pan", -1f, 1f, 0f, formatter = { v ->
            when {
                abs(v) < 0.04f -> "C"
                v < 0f -> "L${(-v * 100f).roundToInt()}"
                else -> "R${(v * 100f).roundToInt()}"
            }
        }))

        // Osc 2 full specs
        add(PluginParamSpec(OSC2_ON, "Osc2 On", 0f, 1f, 0f))
        add(PluginParamSpec(OSC2_WT, "Osc2 Table", 0f, (AuraWavetableBank.BUILTIN_COUNT - 1).toFloat(), AuraWavetableBank.WT_SINE.toFloat(), valueLabels = AuraWavetableBank.BUILTIN_NAMES))
        add(PluginParamSpec(OSC2_POS, "Osc2 Pos", 0f, 1f, 0.10f, "%"))
        add(PluginParamSpec(OSC2_OCT, "Osc2 Oct", -2f, 2f, 0f, formatter = { "${it.roundToInt()} oct" }))
        add(PluginParamSpec(OSC2_SEMI, "Osc2 Semi", -12f, 12f, 0f, formatter = { "${it.roundToInt()} st" }))
        add(PluginParamSpec(OSC2_FINE, "Osc2 Fine", -50f, 50f, 0f, formatter = { "${it.roundToInt()} ct" }))
        add(PluginParamSpec(OSC2_UNI, "Osc2 Unison", 1f, 7f, 1f, formatter = { "${it.roundToInt()}v" }))
        add(PluginParamSpec(OSC2_DETUNE, "Osc2 Detune", 0f, 1f, 0.16f, "%"))
        add(PluginParamSpec(OSC2_SPREAD, "Osc2 Spread", 0f, 1f, 0.65f, "%"))
        add(PluginParamSpec(OSC2_WARP_MODE, "Osc2 Warp Mode", 0f, 4f, 0f, valueLabels = WARP_MODES))
        add(PluginParamSpec(OSC2_WARP, "Osc2 Warp", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(OSC2_LEVEL, "Osc2 Level", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(OSC2_PAN, "Osc2 Pan", -1f, 1f, 0f))

        // Sub & Noise
        add(PluginParamSpec(SUB_SHAPE, "Sub Shape", 0f, 3f, 0f, valueLabels = SUB_SHAPES))
        add(PluginParamSpec(SUB_OCT, "Sub Oct", -2f, 0f, -1f, formatter = { "${it.roundToInt()} oct" }))
        add(PluginParamSpec(SUB_LEVEL, "Sub Level", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(NOISE_TYPE, "Noise Type", 0f, 2f, 0f, valueLabels = NOISE_TYPES))
        add(PluginParamSpec(NOISE_LEVEL, "Noise Level", 0f, 1f, 0f, "%"))

        // Filter
        add(PluginParamSpec(FLT_TYPE, "Filter Type", 0f, 4f, 1f, valueLabels = FILTER_TYPES))
        add(PluginParamSpec(RESONANCE, "Resonance", 0f, 0.96f, 0.15f, "%"))
        add(PluginParamSpec(FLT_DRIVE, "Filter Drive", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(FLT_KEYTRACK, "Key Track", 0f, 1f, 0.25f, "%"))
        add(PluginParamSpec(FLT_ENV2, "Env2 → Cut", -1f, 1f, 0f, formatter = { "${(it * 100f).roundToInt()}%" }))

        // Env 1 & Env 2
        add(PluginParamSpec(ENV1_ATK, "Env1 Atk", 0f, 1f, envSecToNorm(0.008f, 0.001f, 4f), formatter = { formatEnvTime(it, 4f) }))
        add(PluginParamSpec(ENV1_DEC, "Env1 Dec", 0f, 1f, envSecToNorm(0.40f, 0.004f, 5f), formatter = { formatEnvTime(it, 5f) }))
        add(PluginParamSpec(ENV1_SUS, "Env1 Sus", 0f, 1f, 0.80f, "%"))

        add(PluginParamSpec(ENV2_ATK, "Env2 Atk", 0f, 1f, envSecToNorm(0.005f, 0.001f, 4f), formatter = { formatEnvTime(it, 4f) }))
        add(PluginParamSpec(ENV2_DEC, "Env2 Dec", 0f, 1f, envSecToNorm(0.30f, 0.004f, 5f), formatter = { formatEnvTime(it, 5f) }))
        add(PluginParamSpec(ENV2_SUS, "Env2 Sus", 0f, 1f, 0.15f, "%"))
        add(PluginParamSpec(ENV2_REL, "Env2 Rel", 0f, 1f, envSecToNorm(0.20f, 0.006f, 6f), formatter = { formatEnvTime(it, 6f) }))

        // LFO 1 & 2
        add(PluginParamSpec(LFO1_SHAPE, "LFO1 Shape", 0f, 6f, 0f, valueLabels = LFO_SHAPES))
        add(PluginParamSpec(LFO1_SYNC, "LFO1 Sync", 0f, 1f, 0f))
        add(PluginParamSpec(LFO1_RATE, "LFO1 Rate", 0f, 1f, lfoHzToNorm(1.0f), "%"))
        add(PluginParamSpec(LFO1_TRIG, "LFO1 Trig", 0f, 1f, 1f))

        add(PluginParamSpec(LFO2_SHAPE, "LFO2 Shape", 0f, 6f, 0f, valueLabels = LFO_SHAPES))
        add(PluginParamSpec(LFO2_SYNC, "LFO2 Sync", 0f, 1f, 0f))
        add(PluginParamSpec(LFO2_RATE, "LFO2 Rate", 0f, 1f, lfoHzToNorm(0.5f), "%"))
        add(PluginParamSpec(LFO2_TRIG, "LFO2 Trig", 0f, 1f, 0f))
        add(PluginParamSpec(LFO2_MOD, "LFO2 Depth", 0f, 1f, 1.0f, "%"))

        // 6-slot Mod Matrix (clean neutral defaults so presets only route what they need)
        for (slot in 1..MOD_SLOT_COUNT) {
            add(PluginParamSpec(modSrcKey(slot), "Mod$slot Src", 0f, 4f, 0f, valueLabels = MOD_SOURCES))
            add(PluginParamSpec(modDstKey(slot), "Mod$slot Dst", 0f, 7f, 3f, valueLabels = MOD_DESTINATIONS))
            add(PluginParamSpec(modAmtKey(slot), "Mod$slot Amt", -1f, 1f, 0f, formatter = { "${(it * 100f).roundToInt()}%" }))
        }

        // Play Mode & Glide
        add(PluginParamSpec(MONO_MODE, "Mono Legato", 0f, 1f, 0f))
        add(PluginParamSpec(GLIDE, "Glide", 0f, 1f, 0f, "%"))

        // Mini FX Rack
        add(PluginParamSpec(HYPER_MIX, "Hyper Mix", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(HYPER_DETUNE, "Hyper Detune", 0f, 1f, 0.30f, "%"))
        add(PluginParamSpec(HYPER_DIM, "Dimension", 0f, 1f, 0f, "%"))

        add(PluginParamSpec(DIST_TYPE, "Dist Type", 0f, 2f, 0f, valueLabels = DIST_TYPES))
        add(PluginParamSpec(DIST_DRIVE, "Dist Drive", 0f, 1f, 0f, "%"))
        add(PluginParamSpec(DIST_MIX, "Dist Mix", 0f, 1f, 0f, "%"))

        add(PluginParamSpec(MASTER_GAIN, "Master", 0f, 1f, 0.72f, "%"))
    }

    private val cachedDefaults: Map<String, Float> by lazy {
        paramSpecs.associate { it.id to it.defaultValue }
    }

    fun defaultParams(): Map<String, Float> = cachedDefaults
}

/**
 * Filterable preset categories matching both Collection (`Классика` / `TikTok / Тренды`)
 * and Sound Type (`Басы`, `Лиды`, `Пэды / Нуар`, `Клавиши / Плаки`).
 */
enum class AuraWavePresetCategory(val label: String) {
    CLASSICS("Классика"),
    TIKTOK("TikTok / Тренды"),
    BASS("Басы"),
    LEADS("Лиды"),
    PADS("Пэды / Нуар"),
    KEYS("Клавиши / Плаки")
}

data class AuraWavePresetEntry(
    val collection: AuraWavePresetCategory,
    val primaryType: AuraWavePresetCategory,
    val categories: Set<AuraWavePresetCategory>,
    val typeBadge: String,
    val description: String,
    val preset: AuraPluginPreset
)

/**
 * 30 studio-crafted, loudness-calibrated factory presets for AuraWave:
 * - 10 «Золотая классика»
 * - 20 «Тренды TikTok 2026»
 */
object AuraWavePresets {
    private val P = AuraWaveParams
    private val WT = AuraWavetableBank

    // Short readable helpers for exact musical recipes
    private fun hz(f: Float) = P.cutoffHzToNorm(f)
    private fun atk(sec: Float) = P.envSecToNorm(sec, 0.001f, 4f)
    private fun dec(sec: Float) = P.envSecToNorm(sec, 0.004f, 5f)
    private fun rel(sec: Float) = P.envSecToNorm(sec, 0.006f, 6f)
    private fun glideMs(ms: Float) = P.glideMsToNorm(ms)
    private fun lfoHz(f: Float) = P.lfoHzToNorm(f)
    private fun lfoSync(div: String) = P.lfoSyncToNorm(div)

    // Mod sources: 0=Off, 1=LFO1, 2=LFO2, 3=Env2, 4=Velocity
    private const val SRC_LFO1 = 1f
    private const val SRC_LFO2 = 2f
    private const val SRC_ENV2 = 3f
    private const val SRC_VEL = 4f

    // Mod destinations: 0=Osc1Pos, 1=Osc2Pos, 2=Osc1Warp, 3=Cutoff, 4=Reso, 5=Pitch, 6=Pan, 7=Level
    private const val DST_OSC1_POS = 0f
    private const val DST_OSC1_WARP = 2f
    private const val DST_CUTOFF = 3f
    private const val DST_PITCH = 5f
    private const val DST_PAN = 6f
    private const val DST_LEVEL = 7f

    // Warp modes: 0=Off, 1=Bend, 2=Sync, 3=PWM, 4=FM 2->1
    private const val WARP_BEND = 1f
    private const val WARP_SYNC = 2f
    private const val WARP_PWM = 3f
    private const val WARP_FM = 4f

    // Filter types: 0=LP12, 1=LP24, 2=BP12, 3=HP12, 4=Notch
    private const val FLT_LP12 = 0f
    private const val FLT_LP24 = 1f
    private const val FLT_BP12 = 2f

    // LFO shapes: 0=Sine, 1=Tri, 2=Ramp Down, 3=Pluck, 4=Wobble, 5=Step
    private const val LFO_SINE = 0f
    private const val LFO_RAMP = 2f
    private const val LFO_WOBBLE = 4f
    private const val LFO_STEP = 5f

    // Distortion types: 0=Soft Tube, 1=Hard Clip, 2=Wavefold
    private const val DIST_TUBE = 0f
    private const val DIST_HARD = 1f
    private const val DIST_FOLD = 2f

    private fun preset(
        id: String,
        name: String,
        collection: AuraWavePresetCategory,
        primaryType: AuraWavePresetCategory,
        typeBadge: String,
        description: String,
        extraCategories: Set<AuraWavePresetCategory> = emptySet(),
        overrides: Map<String, Float>
    ): AuraWavePresetEntry {
        val merged = LinkedHashMap<String, Float>(P.defaultParams())
        merged.putAll(overrides)
        return AuraWavePresetEntry(
            collection = collection,
            primaryType = primaryType,
            categories = setOf(collection, primaryType) + extraCategories,
            typeBadge = typeBadge,
            description = description,
            preset = AuraPluginPreset(id, name, merged)
        )
    }

    val categorizedPresets: List<AuraWavePresetEntry> = listOf(
        // =========================================================================
        // ЧАСТЬ 1: 10 ПРЕСЕТОВ «ЗОЛОТАЯ КЛАССИКА»
        // =========================================================================

        // 1. Blade Runner Brass
        preset(
            id = "aw_classic_blade_runner_brass",
            name = "Blade Runner Brass",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.PADS,
            typeBadge = "Пэд-Брасс",
            description = "Культовый нуарный синт Vangelis с аналоговым дрейфом",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.12f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.18f, P.OSC1_SPREAD to 0.80f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC2_POS to 0.16f,
                P.OSC2_OCT to 0f, P.OSC2_FINE to 7f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.14f, P.OSC2_LEVEL to 0.65f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(750f), P.RESONANCE to 0.25f,
                P.ENV2_ATK to atk(0.45f), P.ENV2_DEC to dec(1.8f), P.ENV2_SUS to 0.55f, P.ENV2_REL to rel(1.6f),
                P.FLT_ENV2 to 0.48f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.35f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.015f,
                P.ENV1_ATK to atk(0.35f), P.ENV1_DEC to dec(1.0f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(1.8f),
                P.HYPER_MIX to 0.35f, P.HYPER_DIM to 0.35f,
                P.MASTER_GAIN to 0.78f
            )
        ),

        // 2. Moog Classic Sub
        preset(
            id = "aw_classic_moog_sub",
            name = "Moog Classic Sub",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Жирный плотный аналоговый бас с мягким слайдом",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(45f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.08f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 1f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_TRIANGLE.toFloat(), P.OSC2_POS to 0.05f,
                P.OSC2_OCT to -1f, P.OSC2_UNI to 1f, P.OSC2_LEVEL to 0.55f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.70f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(320f), P.RESONANCE to 0.20f, P.FLT_DRIVE to 0.25f,
                P.ENV2_ATK to atk(0.003f), P.ENV2_DEC to dec(0.22f), P.ENV2_SUS to 0.15f, P.ENV2_REL to rel(0.10f),
                P.FLT_ENV2 to 0.42f,
                P.ENV1_ATK to atk(0.004f), P.ENV1_DEC to dec(0.30f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(0.08f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.24f, P.DIST_MIX to 0.22f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.50f
            )
        ),

        // 3. TB-303 Acid Squelch
        preset(
            id = "aw_classic_tb303_acid",
            name = "TB-303 Acid Squelch",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Легендарный резонансный кислотный бас 303",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(60f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ACID.toFloat(), P.OSC1_POS to 0.28f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 1f, P.OSC1_LEVEL to 0.85f,
                P.OSC2_ON to 0f, P.SUB_LEVEL to 0f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(280f), P.RESONANCE to 0.72f, P.FLT_DRIVE to 0.45f,
                P.ENV2_ATK to atk(0.002f), P.ENV2_DEC to dec(0.18f), P.ENV2_SUS to 0.05f, P.ENV2_REL to rel(0.08f),
                P.FLT_ENV2 to 0.78f,
                P.ENV1_ATK to atk(0.002f), P.ENV1_DEC to dec(0.25f), P.ENV1_SUS to 0.35f, P.ENV1_REL to rel(0.06f),
                P.DIST_TYPE to DIST_HARD, P.DIST_DRIVE to 0.42f, P.DIST_MIX to 0.42f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.56f
            )
        ),

        // 4. Dark Reese Bass
        preset(
            id = "aw_classic_dark_reese",
            name = "Dark Reese Bass",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Широкий плавающий бас для DnB, Dark R&B и Киберпанка",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(80f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.14f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.38f, P.OSC1_SPREAD to 0.75f, P.OSC1_LEVEL to 0.76f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC2_POS to 0.18f,
                P.OSC2_OCT to -1f, P.OSC2_FINE to 12f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.30f, P.OSC2_LEVEL to 0.70f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.65f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(420f), P.RESONANCE to 0.28f, P.FLT_DRIVE to 0.35f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.25f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_CUTOFF, P.modAmtKey(1) to 0.22f,
                P.ENV1_ATK to atk(0.03f), P.ENV1_DEC to dec(0.40f), P.ENV1_SUS to 0.90f, P.ENV1_REL to rel(0.25f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.34f, P.DIST_MIX to 0.30f,
                P.HYPER_MIX to 0f, P.HYPER_DIM to 0f,
                P.MASTER_GAIN to 0.56f
            )
        ),

        // 5. Juno-60 Warm Keys
        preset(
            id = "aw_classic_juno60_keys",
            name = "Juno-60 Warm Keys",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Клавиши",
            description = "Тёплые хорусные клавиши 80-х для синтвейва и джаз-хопа",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC1_POS to 0.08f,
                P.OSC1_WARP_MODE to WARP_PWM, P.OSC1_WARP to 0.35f,
                P.OSC1_UNI to 2f, P.OSC1_DETUNE to 0.08f, P.OSC1_SPREAD to 0.55f, P.OSC1_LEVEL to 0.72f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC2_POS to 0.10f, P.OSC2_LEVEL to 0.45f,
                P.SUB_SHAPE to 3f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.25f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.60f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_WARP, P.modAmtKey(1) to 0.30f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(1400f), P.RESONANCE to 0.18f,
                P.ENV2_ATK to atk(0.005f), P.ENV2_DEC to dec(0.45f), P.ENV2_SUS to 0.30f, P.ENV2_REL to rel(0.40f),
                P.FLT_ENV2 to 0.38f,
                P.ENV1_ATK to atk(0.006f), P.ENV1_DEC to dec(0.60f), P.ENV1_SUS to 0.55f, P.ENV1_REL to rel(0.55f),
                P.HYPER_MIX to 0.55f, P.HYPER_DETUNE to 0.32f, P.HYPER_DIM to 0.55f,
                P.MASTER_GAIN to 0.84f
            )
        ),

        // 6. Classic FM Rhodes
        preset(
            id = "aw_classic_fm_rhodes",
            name = "Classic FM Rhodes",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Клавиши",
            description = "Мягкое стеклянное FM-электропиано для джаза и нуара",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_SINE.toFloat(), P.OSC1_POS to 0f,
                P.OSC1_WARP_MODE to WARP_FM, P.OSC1_WARP to 0.20f, P.OSC1_UNI to 1f, P.OSC1_LEVEL to 0.85f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_SINE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_OCT to 2f, P.OSC2_LEVEL to 0f,
                P.ENV2_ATK to atk(0.002f), P.ENV2_DEC to dec(0.12f), P.ENV2_SUS to 0.04f, P.ENV2_REL to rel(0.10f),
                P.modSrcKey(1) to SRC_ENV2, P.modDstKey(1) to DST_OSC1_WARP, P.modAmtKey(1) to 0.46f,
                P.modSrcKey(2) to SRC_VEL, P.modDstKey(2) to DST_CUTOFF, P.modAmtKey(2) to 0.50f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(4200f), P.RESONANCE to 0.10f,
                P.ENV1_ATK to atk(0.004f), P.ENV1_DEC to dec(1.4f), P.ENV1_SUS to 0.25f, P.ENV1_REL to rel(0.65f),
                P.HYPER_MIX to 0.25f, P.HYPER_DIM to 0.25f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.82f
            )
        ),

        // 7. M1 House Organ
        preset(
            id = "aw_classic_m1_organ",
            name = "M1 House Organ",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.KEYS,
            extraCategories = setOf(AuraWavePresetCategory.BASS),
            typeBadge = "Клавиши-Бас",
            description = "Культовый перкуссивный орган 90-х для хауса и гэриджа",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ORGAN_HARMONICS.toFloat(), P.OSC1_POS to 0.22f,
                P.OSC1_UNI to 1f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_SINE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_OCT to 1f, P.OSC2_SEMI to 7f, P.OSC2_LEVEL to 0.42f, // +19 st = октава + квинта
                P.SUB_SHAPE to 0f, P.SUB_OCT to 0f, P.SUB_LEVEL to 0.50f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(2400f), P.RESONANCE to 0.12f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.14f), P.ENV2_SUS to 0.10f, P.ENV2_REL to rel(0.08f),
                P.FLT_ENV2 to 0.45f,
                P.ENV1_ATK to atk(0.002f), P.ENV1_DEC to dec(0.28f), P.ENV1_SUS to 0.20f, P.ENV1_REL to rel(0.12f),
                P.HYPER_MIX to 0.20f, P.HYPER_DIM to 0.20f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.92f
            )
        ),

        // 8. Euphoric Supersaw
        preset(
            id = "aw_classic_euphoric_supersaw",
            name = "Euphoric Supersaw",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Широкая стена звука из 12 пил для аккордов и EDM",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.15f,
                P.OSC1_UNI to 7f, P.OSC1_DETUNE to 0.32f, P.OSC1_SPREAD to 0.95f, P.OSC1_LEVEL to 0.76f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC2_POS to 0.20f,
                P.OSC2_OCT to 1f, P.OSC2_UNI to 5f, P.OSC2_DETUNE to 0.28f, P.OSC2_SPREAD to 0.85f, P.OSC2_LEVEL to 0.55f,
                P.NOISE_TYPE to 0f, P.NOISE_LEVEL to 0.12f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(6500f), P.RESONANCE to 0.12f,
                P.ENV2_ATK to atk(0.005f), P.ENV2_DEC to dec(0.25f), P.ENV2_SUS to 0.65f, P.ENV2_REL to rel(0.30f),
                P.FLT_ENV2 to 0.25f,
                P.ENV1_ATK to atk(0.008f), P.ENV1_DEC to dec(0.40f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(0.45f),
                P.HYPER_MIX to 0.50f, P.HYPER_DETUNE to 0.42f, P.HYPER_DIM to 0.50f,
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.18f, P.DIST_MIX to 0.15f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.80f
            )
        ),

        // 9. Progressive Pluck
        preset(
            id = "aw_classic_progressive_pluck",
            name = "Progressive Pluck",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Плак",
            description = "Чистый капельный плак в духе Deadmau5",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.10f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.16f, P.OSC1_SPREAD to 0.65f, P.OSC1_LEVEL to 0.80f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.05f, P.OSC2_LEVEL to 0.30f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(260f), P.RESONANCE to 0.22f,
                P.ENV2_ATK to atk(0.002f), P.ENV2_DEC to dec(0.22f), P.ENV2_SUS to 0.0f, P.ENV2_REL to rel(0.18f),
                P.FLT_ENV2 to 0.62f,
                P.ENV1_ATK to atk(0.002f), P.ENV1_DEC to dec(0.32f), P.ENV1_SUS to 0.05f, P.ENV1_REL to rel(0.24f),
                P.HYPER_MIX to 0.30f, P.HYPER_DIM to 0.30f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 1.00f
            )
        ),

        // 10. Noir Mono Lead
        preset(
            id = "aw_classic_noir_mono_lead",
            name = "Noir Mono Lead",
            collection = AuraWavePresetCategory.CLASSICS,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Певучий винтажный моно-лид с экспрессивным вибрато",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(55f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.12f,
                P.OSC1_UNI to 2f, P.OSC1_DETUNE to 0.06f, P.OSC1_SPREAD to 0.45f, P.OSC1_LEVEL to 0.80f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_TRIANGLE.toFloat(), P.OSC2_POS to 0.10f,
                P.OSC2_OCT to -1f, P.OSC2_LEVEL to 0.35f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(1600f), P.RESONANCE to 0.32f, P.FLT_DRIVE to 0.22f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(5.4f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.038f,
                P.ENV2_ATK to atk(0.04f), P.ENV2_DEC to dec(0.40f), P.ENV2_SUS to 0.50f, P.ENV2_REL to rel(0.30f),
                P.FLT_ENV2 to 0.32f,
                P.ENV1_ATK to atk(0.025f), P.ENV1_DEC to dec(0.30f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(0.30f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.28f, P.DIST_MIX to 0.25f,
                P.MASTER_GAIN to 0.68f
            )
        ),

        // =========================================================================
        // ЧАСТЬ 2: 20 ВИРУСНЫХ ПРЕСЕТОВ «ТРЕНДЫ TIKTOK 2026»
        // =========================================================================

        // 11. Phonk 808 Cowbell
        preset(
            id = "aw_tiktok_phonk_cowbell",
            name = "Phonk 808 Cowbell",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Главный металлический звук дрифт-фонка и Montagem",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_METALLIC_BELL.toFloat(), P.OSC1_POS to 0.35f,
                P.OSC1_UNI to 1f, P.OSC1_WARP_MODE to WARP_FM, P.OSC1_WARP to 0.38f, P.OSC1_LEVEL to 0.88f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_SEMI to 7f, P.OSC2_LEVEL to 0.55f,
                P.FLT_TYPE to FLT_BP12, P.CUTOFF to hz(1100f), P.RESONANCE to 0.42f, P.FLT_DRIVE to 0.25f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.24f), P.ENV1_SUS to 0.0f, P.ENV1_REL to rel(0.16f),
                P.DIST_TYPE to DIST_HARD, P.DIST_DRIVE to 0.58f, P.DIST_MIX to 0.58f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.72f
            )
        ),

        // 12. Montagem Funk Sub
        preset(
            id = "aw_tiktok_montagem_sub",
            name = "Montagem Funk Sub",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Рвущий перегруженный бас бразильского фанка с питч-панчем",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_SINE.toFloat(), P.OSC1_POS to 0.05f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 1f, P.OSC1_LEVEL to 0.88f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_OCT to -1f, P.OSC2_LEVEL to 0.28f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.055f), P.ENV2_SUS to 0.0f, P.ENV2_REL to rel(0.05f),
                P.modSrcKey(1) to SRC_ENV2, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.45f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(900f), P.RESONANCE to 0.14f, P.FLT_DRIVE to 0.65f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.45f), P.ENV1_SUS to 0.60f, P.ENV1_REL to rel(0.12f),
                P.DIST_TYPE to DIST_FOLD, P.DIST_DRIVE to 0.72f, P.DIST_MIX to 0.72f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.44f
            )
        ),

        // 13. Opium Rage Lead
        preset(
            id = "aw_tiktok_opium_rage",
            name = "Opium Rage Lead",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Злой агрессивный гипер-лид (Carti / Ken Carson / Yeat)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_HARSH_BASS.toFloat(), P.OSC1_POS to 0.30f,
                P.OSC1_UNI to 7f, P.OSC1_DETUNE to 0.36f, P.OSC1_SPREAD to 0.90f,
                P.OSC1_WARP_MODE to WARP_SYNC, P.OSC1_WARP to 0.35f, P.OSC1_LEVEL to 0.80f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.10f,
                P.OSC2_OCT to 1f, P.OSC2_UNI to 5f, P.OSC2_DETUNE to 0.28f, P.OSC2_SPREAD to 0.85f, P.OSC2_LEVEL to 0.60f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(5500f), P.RESONANCE to 0.35f, P.FLT_DRIVE to 0.40f,
                P.ENV1_ATK to atk(0.003f), P.ENV1_DEC to dec(0.20f), P.ENV1_SUS to 0.90f, P.ENV1_REL to rel(0.18f),
                P.DIST_TYPE to DIST_HARD, P.DIST_DRIVE to 0.45f, P.DIST_MIX to 0.45f,
                P.HYPER_MIX to 0.55f, P.HYPER_DIM to 0.55f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.44f
            )
        ),

        // 14. PluggnB Cloud Bell
        preset(
            id = "aw_tiktok_pluggnb_bell",
            name = "PluggnB Cloud Bell",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Клавиши",
            description = "Нежные воздушные клавиши-колокольчики PluggnB",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_GLASS_BELL.toFloat(), P.OSC1_POS to 0.38f,
                P.OSC1_UNI to 3f, P.OSC1_DETUNE to 0.10f, P.OSC1_SPREAD to 0.70f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_SINE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_OCT to 1f, P.OSC2_LEVEL to 0.45f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(3800f), P.RESONANCE to 0.10f,
                P.ENV2_ATK to atk(0.002f), P.ENV2_DEC to dec(0.35f), P.ENV2_SUS to 0.15f, P.ENV2_REL to rel(0.30f),
                P.FLT_ENV2 to 0.35f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.50f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_POS, P.modAmtKey(1) to 0.15f,
                P.ENV1_ATK to atk(0.004f), P.ENV1_DEC to dec(0.95f), P.ENV1_SUS to 0.18f, P.ENV1_REL to rel(0.85f),
                P.HYPER_MIX to 0.60f, P.HYPER_DIM to 0.60f,
                P.MASTER_GAIN to 0.98f
            )
        ),

        // 15. Stutter House Pad
        preset(
            id = "aw_tiktok_stutter_house",
            name = "Stutter House Pad",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.PADS,
            typeBadge = "Пэд",
            description = "Пульсирующий «заикающийся» 1/16 пэд (Fred again.. / BUNT.)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_VOCAL_FORMANT.toFloat(), P.OSC1_POS to 0.35f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.22f, P.OSC1_SPREAD to 0.85f, P.OSC1_LEVEL to 0.95f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC2_POS to 0.12f,
                P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.18f, P.OSC2_LEVEL to 0.72f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(1600f), P.RESONANCE to 0.18f,
                P.LFO1_SHAPE to LFO_STEP, P.LFO1_SYNC to 1f, P.LFO1_RATE to lfoSync("1/16"), P.LFO1_TRIG to 1f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_LEVEL, P.modAmtKey(1) to 0.75f,
                P.modSrcKey(2) to SRC_LFO1, P.modDstKey(2) to DST_CUTOFF, P.modAmtKey(2) to 0.45f,
                P.ENV1_ATK to atk(0.01f), P.ENV1_DEC to dec(0.50f), P.ENV1_SUS to 0.90f, P.ENV1_REL to rel(0.50f),
                P.HYPER_MIX to 0.50f, P.HYPER_DIM to 0.50f,
                P.MASTER_GAIN to 1.00f
            )
        ),

        // 16. UKG Wobble Bass
        preset(
            id = "aw_tiktok_ukg_wobble",
            name = "UKG Wobble Bass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Упругий клубный бас UK Garage / Speed Garage",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(40f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_DIGITAL_FM.toFloat(), P.OSC1_POS to 0.34f,
                P.OSC1_OCT to -1f, P.OSC1_WARP_MODE to WARP_FM, P.OSC1_WARP to 0.42f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_SINE.toFloat(), P.OSC2_OCT to -1f, P.OSC2_LEVEL to 0f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.75f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(380f), P.RESONANCE to 0.45f, P.FLT_DRIVE to 0.28f,
                P.ENV2_ATK to atk(0.008f), P.ENV2_DEC to dec(0.26f), P.ENV2_SUS to 0.12f, P.ENV2_REL to rel(0.14f),
                P.FLT_ENV2 to 0.60f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 1f, P.LFO1_RATE to lfoSync("1/8"), P.LFO1_TRIG to 1f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_CUTOFF, P.modAmtKey(1) to 0.25f,
                P.ENV1_ATK to atk(0.004f), P.ENV1_DEC to dec(0.35f), P.ENV1_SUS to 0.78f, P.ENV1_REL to rel(0.12f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.40f, P.DIST_MIX to 0.38f,
                P.MASTER_GAIN to 0.54f
            )
        ),

        // 17. Eurotrance 2026 Stab
        preset(
            id = "aw_tiktok_eurotrance_stab",
            name = "Eurotrance 2026 Stab",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид-Стаб",
            description = "Рейв-стаб в стиле Pegassi / Kettama",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.15f,
                P.OSC1_UNI to 7f, P.OSC1_DETUNE to 0.26f, P.OSC1_SPREAD to 0.90f, P.OSC1_LEVEL to 0.95f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.05f,
                P.OSC2_SEMI to 7f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.18f, P.OSC2_LEVEL to 0.72f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(1200f), P.RESONANCE to 0.32f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.16f), P.ENV2_SUS to 0.08f, P.ENV2_REL to rel(0.14f),
                P.FLT_ENV2 to 0.68f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.28f), P.ENV1_SUS to 0.15f, P.ENV1_REL to rel(0.22f),
                P.DIST_TYPE to DIST_HARD, P.DIST_DRIVE to 0.30f, P.DIST_MIX to 0.28f,
                P.HYPER_MIX to 0.45f, P.HYPER_DIM to 0.45f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 1.00f
            )
        ),

        // 18. Amapiano Log Drum
        preset(
            id = "aw_tiktok_amapiano_logdrum",
            name = "Amapiano Log Drum",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Фирменный деревянно-резиновый бас Amapiano с питч-ударом",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_SINE.toFloat(), P.OSC1_POS to 0f,
                P.OSC1_OCT to -1f, P.OSC1_WARP_MODE to WARP_FM, P.OSC1_WARP to 0.32f, P.OSC1_LEVEL to 0.90f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_TRIANGLE.toFloat(), P.OSC2_OCT to 0f, P.OSC2_LEVEL to 0f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.038f), P.ENV2_SUS to 0.0f, P.ENV2_REL to rel(0.04f),
                P.modSrcKey(1) to SRC_ENV2, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.38f,
                P.modSrcKey(2) to SRC_ENV2, P.modDstKey(2) to DST_OSC1_WARP, P.modAmtKey(2) to 0.45f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(620f), P.RESONANCE to 0.14f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.32f), P.ENV1_SUS to 0.0f, P.ENV1_REL to rel(0.12f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.36f, P.DIST_MIX to 0.32f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.96f
            )
        ),

        // 19. Hopecore Liminal Pad
        preset(
            id = "aw_tiktok_hopecore_pad",
            name = "Hopecore Liminal Pad",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.PADS,
            typeBadge = "Пэд",
            description = "Ностальгический кассетно-плывущий пэд для эдитов",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_HOLLOW_PAD.toFloat(), P.OSC1_POS to 0.30f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.24f, P.OSC1_SPREAD to 0.90f, P.OSC1_LEVEL to 0.76f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_TRIANGLE.toFloat(), P.OSC2_POS to 0.12f,
                P.OSC2_OCT to 1f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.16f, P.OSC2_LEVEL to 0.35f,
                P.NOISE_TYPE to 2f, P.NOISE_LEVEL to 0.22f, // Vinyl Dust
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(1150f), P.RESONANCE to 0.15f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.45f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.LFO2_SHAPE to LFO_SINE, P.LFO2_SYNC to 0f, P.LFO2_RATE to lfoHz(0.18f), P.LFO2_TRIG to 0f, P.LFO2_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.045f,
                P.modSrcKey(2) to SRC_LFO2, P.modDstKey(2) to DST_OSC1_POS, P.modAmtKey(2) to 0.35f,
                P.ENV1_ATK to atk(0.65f), P.ENV1_DEC to dec(1.5f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(2.2f),
                P.HYPER_MIX to 0.65f, P.HYPER_DIM to 0.65f,
                P.MASTER_GAIN to 0.78f
            )
        ),

        // 20. Hyperpop Glitch Saw
        preset(
            id = "aw_tiktok_hyperpop_glitch",
            name = "Hyperpop Glitch Saw",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Яркий цифровой wavefold-лид (2hollis / Digicore)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_DIGITAL_FM.toFloat(), P.OSC1_POS to 0.45f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.35f, P.OSC1_SPREAD to 0.85f,
                P.OSC1_WARP_MODE to WARP_SYNC, P.OSC1_WARP to 0.25f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_OCT to 1f,
                P.OSC2_WARP_MODE to WARP_PWM, P.OSC2_WARP to 0.50f, P.OSC2_LEVEL to 0.50f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(7200f), P.RESONANCE to 0.40f,
                P.LFO1_SHAPE to LFO_RAMP, P.LFO1_SYNC to 1f, P.LFO1_RATE to lfoSync("1/16"), P.LFO1_TRIG to 1f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_WARP, P.modAmtKey(1) to 0.50f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.18f), P.ENV1_SUS to 0.75f, P.ENV1_REL to rel(0.15f),
                P.DIST_TYPE to DIST_FOLD, P.DIST_DRIVE to 0.55f, P.DIST_MIX to 0.55f,
                P.HYPER_MIX to 0.50f, P.HYPER_DIM to 0.50f,
                P.MASTER_GAIN to 0.62f
            )
        ),

        // 21. Witch House Dark Aura
        preset(
            id = "aw_tiktok_witch_house",
            name = "Witch House Dark Aura",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.PADS,
            typeBadge = "Пэд",
            description = "Мрачный гудящий пэд для Slowed / Dark Aura эдитов",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.18f,
                P.OSC1_UNI to 7f, P.OSC1_DETUNE to 0.45f, P.OSC1_SPREAD to 1.0f, P.OSC1_LEVEL to 0.78f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_VOCAL_FORMANT.toFloat(), P.OSC2_POS to 0.42f,
                P.OSC2_OCT to -1f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.28f, P.OSC2_LEVEL to 0.50f,
                P.NOISE_TYPE to 2f, P.NOISE_LEVEL to 0.18f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(680f), P.RESONANCE to 0.38f, P.FLT_DRIVE to 0.45f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.28f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.055f,
                P.modSrcKey(2) to SRC_LFO1, P.modDstKey(2) to DST_CUTOFF, P.modAmtKey(2) to 0.25f,
                P.ENV1_ATK to atk(0.45f), P.ENV1_DEC to dec(1.0f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(1.8f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.42f, P.DIST_MIX to 0.42f,
                P.HYPER_MIX to 0.32f, P.HYPER_DIM to 0.40f,
                P.MASTER_GAIN to 0.48f
            )
        ),

        // 22. Bedroom Lo-Fi Keys
        preset(
            id = "aw_tiktok_lofi_keys",
            name = "Bedroom Lo-Fi Keys",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Клавиши",
            description = "Тёплые виниловые плывущие клавиши для лоу-фай и инди-попа",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_TRIANGLE.toFloat(), P.OSC1_POS to 0.15f,
                P.OSC1_UNI to 2f, P.OSC1_DETUNE to 0.12f, P.OSC1_SPREAD to 0.48f, P.OSC1_LEVEL to 0.82f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.12f, P.OSC2_LEVEL to 0.25f,
                P.NOISE_TYPE to 2f, P.NOISE_LEVEL to 0.25f, // Vinyl Dust
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(1250f), P.RESONANCE to 0.15f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.80f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.04f,
                P.ENV2_ATK to atk(0.005f), P.ENV2_DEC to dec(0.40f), P.ENV2_SUS to 0.15f, P.ENV2_REL to rel(0.30f),
                P.FLT_ENV2 to 0.28f,
                P.ENV1_ATK to atk(0.012f), P.ENV1_DEC to dec(0.80f), P.ENV1_SUS to 0.30f, P.ENV1_REL to rel(0.65f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.24f, P.DIST_MIX to 0.22f,
                P.MASTER_GAIN to 0.92f
            )
        ),

        // 23. Afterlife Techno Pluck
        preset(
            id = "aw_tiktok_afterlife_pluck",
            name = "Afterlife Techno Pluck",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Плак",
            description = "Холодный гипнотический плак для Melodic Techno (Anyma)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.20f,
                P.OSC1_UNI to 3f, P.OSC1_DETUNE to 0.14f, P.OSC1_SPREAD to 0.60f, P.OSC1_LEVEL to 0.80f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_DIGITAL_FM.toFloat(), P.OSC2_POS to 0.32f,
                P.OSC2_OCT to 1f, P.OSC2_LEVEL to 0.35f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(340f), P.RESONANCE to 0.36f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.16f), P.ENV2_SUS to 0.02f, P.ENV2_REL to rel(0.12f),
                P.FLT_ENV2 to 0.65f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.15f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_POS, P.modAmtKey(1) to 0.30f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.24f), P.ENV1_SUS to 0.0f, P.ENV1_REL to rel(0.16f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.28f, P.DIST_MIX to 0.25f,
                P.MASTER_GAIN to 0.92f
            )
        ),

        // 24. Jump Up Frog Bass
        preset(
            id = "aw_tiktok_jumpup_frog",
            name = "Jump Up Frog Bass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Злой квакающий DnB / Bass-music бас с FM и Wavefold",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(35f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_HARSH_BASS.toFloat(), P.OSC1_POS to 0.28f,
                P.OSC1_OCT to -1f, P.OSC1_WARP_MODE to WARP_FM, P.OSC1_WARP to 0.65f, P.OSC1_LEVEL to 0.82f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_SINE.toFloat(), P.OSC2_OCT to 2f, P.OSC2_LEVEL to 0f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.70f,
                P.FLT_TYPE to FLT_BP12, P.CUTOFF to hz(550f), P.RESONANCE to 0.62f, P.FLT_DRIVE to 0.35f,
                P.LFO1_SHAPE to LFO_WOBBLE, P.LFO1_SYNC to 1f, P.LFO1_RATE to lfoSync("1/8"), P.LFO1_TRIG to 1f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_POS, P.modAmtKey(1) to 0.65f,
                P.modSrcKey(2) to SRC_LFO1, P.modDstKey(2) to DST_CUTOFF, P.modAmtKey(2) to 0.55f,
                P.DIST_TYPE to DIST_FOLD, P.DIST_DRIVE to 0.68f, P.DIST_MIX to 0.68f,
                P.ENV1_ATK to atk(0.003f), P.ENV1_DEC to dec(0.30f), P.ENV1_SUS to 0.85f, P.ENV1_REL to rel(0.10f),
                P.MASTER_GAIN to 0.74f
            )
        ),

        // 25. Afro House Deep Pluck
        preset(
            id = "aw_tiktok_afro_house_pluck",
            name = "Afro House Deep Pluck",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.KEYS,
            typeBadge = "Плак",
            description = "Мягкий деревянный афро-хаус плак (Keinemusik)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ORGAN_HARMONICS.toFloat(), P.OSC1_POS to 0.24f,
                P.OSC1_UNI to 3f, P.OSC1_DETUNE to 0.12f, P.OSC1_SPREAD to 0.58f, P.OSC1_LEVEL to 0.95f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_HOLLOW_PAD.toFloat(), P.OSC2_POS to 0.28f,
                P.OSC2_OCT to 1f, P.OSC2_LEVEL to 0.48f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(450f), P.RESONANCE to 0.25f,
                P.ENV2_ATK to atk(0.002f), P.ENV2_DEC to dec(0.20f), P.ENV2_SUS to 0.05f, P.ENV2_REL to rel(0.16f),
                P.FLT_ENV2 to 0.50f,
                P.ENV1_ATK to atk(0.003f), P.ENV1_DEC to dec(0.34f), P.ENV1_SUS to 0.08f, P.ENV1_REL to rel(0.22f),
                P.HYPER_MIX to 0.32f, P.HYPER_DIM to 0.32f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 1.00f
            )
        ),

        // 26. Midnight R&B Glide Bass
        preset(
            id = "aw_tiktok_midnight_rnb_bass",
            name = "Midnight R&B Glide Bass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Мрачный глубокий бас-слайд (The Weeknd / Mike Dean)",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to glideMs(95f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.10f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.22f, P.OSC1_SPREAD to 0.72f, P.OSC1_LEVEL to 0.74f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.08f,
                P.OSC2_OCT to -1f, P.OSC2_LEVEL to 0.50f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.80f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(310f), P.RESONANCE to 0.26f, P.FLT_DRIVE to 0.42f,
                P.ENV2_ATK to atk(0.015f), P.ENV2_DEC to dec(0.35f), P.ENV2_SUS to 0.30f, P.ENV2_REL to rel(0.20f),
                P.FLT_ENV2 to 0.38f,
                P.ENV1_ATK to atk(0.010f), P.ENV1_DEC to dec(0.40f), P.ENV1_SUS to 0.88f, P.ENV1_REL to rel(0.22f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.40f, P.DIST_MIX to 0.40f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.54f
            )
        ),

        // 27. Slap Bounce Bass
        preset(
            id = "aw_tiktok_slap_bounce",
            name = "Slap Bounce Bass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.BASS,
            typeBadge = "Бас",
            description = "Резкий шлёпающий клубный бас для TikTok-ремиксов",
            overrides = mapOf(
                P.MONO_MODE to 1f, P.GLIDE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.14f,
                P.OSC1_OCT to -1f, P.OSC1_UNI to 3f, P.OSC1_DETUNE to 0.12f, P.OSC1_SPREAD to 0.52f, P.OSC1_LEVEL to 0.82f,
                P.OSC2_ON to 0f,
                P.SUB_SHAPE to 0f, P.SUB_OCT to -1f, P.SUB_LEVEL to 0.85f,
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(190f), P.RESONANCE to 0.22f, P.FLT_DRIVE to 0.25f,
                P.ENV2_ATK to atk(0.001f), P.ENV2_DEC to dec(0.13f), P.ENV2_SUS to 0.02f, P.ENV2_REL to rel(0.08f),
                P.FLT_ENV2 to 0.72f,
                P.modSrcKey(1) to SRC_ENV2, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.08f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.28f), P.ENV1_SUS to 0.12f, P.ENV1_REL to rel(0.07f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.38f, P.DIST_MIX to 0.35f,
                P.LFO1_MOD to 0f,
                P.MASTER_GAIN to 0.96f
            )
        ),

        // 28. Psych Indie Brass
        preset(
            id = "aw_tiktok_psych_indie_brass",
            name = "Psych Indie Brass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            extraCategories = setOf(AuraWavePresetCategory.KEYS),
            typeBadge = "Лид-Клавиши",
            description = "Психоделический переливающийся синт (Tame Impala / Justice)",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_ANALOG_SAW.toFloat(), P.OSC1_POS to 0.14f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.20f, P.OSC1_SPREAD to 0.80f, P.OSC1_LEVEL to 0.76f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0.08f,
                P.OSC2_WARP_MODE to WARP_BEND, P.OSC2_WARP to 0.30f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.16f, P.OSC2_LEVEL to 0.50f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(1800f), P.RESONANCE to 0.42f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.35f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_CUTOFF, P.modAmtKey(1) to 0.38f,
                P.ENV2_ATK to atk(0.03f), P.ENV2_DEC to dec(0.50f), P.ENV2_SUS to 0.45f, P.ENV2_REL to rel(0.40f),
                P.FLT_ENV2 to 0.35f,
                P.ENV1_ATK to atk(0.02f), P.ENV1_DEC to dec(0.50f), P.ENV1_SUS to 0.80f, P.ENV1_REL to rel(0.50f),
                P.DIST_TYPE to DIST_TUBE, P.DIST_DRIVE to 0.32f, P.DIST_MIX to 0.30f,
                P.HYPER_MIX to 0.45f, P.HYPER_DIM to 0.45f,
                P.MASTER_GAIN to 0.68f
            )
        ),

        // 29. Noir Midnight Glass
        preset(
            id = "aw_tiktok_noir_midnight_glass",
            name = "Noir Midnight Glass",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.PADS,
            typeBadge = "Пэд-Нуар",
            description = "Атмосферный дождливый стеклянный пэд для тёмного джаза и нуара",
            overrides = mapOf(
                P.MONO_MODE to 0f,
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_GLASS_BELL.toFloat(), P.OSC1_POS to 0.32f,
                P.OSC1_UNI to 5f, P.OSC1_DETUNE to 0.16f, P.OSC1_SPREAD to 0.90f, P.OSC1_LEVEL to 0.74f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_HOLLOW_PAD.toFloat(), P.OSC2_POS to 0.40f,
                P.OSC2_OCT to -1f, P.OSC2_UNI to 3f, P.OSC2_DETUNE to 0.18f, P.OSC2_LEVEL to 0.50f,
                P.NOISE_TYPE to 2f, P.NOISE_LEVEL to 0.20f, // Vinyl Dust
                P.FLT_TYPE to FLT_LP24, P.CUTOFF to hz(1050f), P.RESONANCE to 0.24f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(0.22f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_OSC1_POS, P.modAmtKey(1) to 0.38f,
                P.modSrcKey(2) to SRC_LFO1, P.modDstKey(2) to DST_PAN, P.modAmtKey(2) to 0.20f,
                P.ENV1_ATK to atk(0.55f), P.ENV1_DEC to dec(1.2f), P.ENV1_SUS to 0.78f, P.ENV1_REL to rel(2.0f),
                P.HYPER_MIX to 0.60f, P.HYPER_DIM to 0.60f,
                P.MASTER_GAIN to 0.78f
            )
        ),

        // 30. Retro 8-Bit Arcade
        preset(
            id = "aw_tiktok_retro_8bit_arcade",
            name = "Retro 8-Bit Arcade",
            collection = AuraWavePresetCategory.TIKTOK,
            primaryType = AuraWavePresetCategory.LEADS,
            typeBadge = "Лид",
            description = "Чистый чиптюн-лид для игровых и мемных эдитов",
            overrides = mapOf(
                P.MONO_MODE to 0f, P.GLIDE to glideMs(20f),
                P.OSC1_ON to 1f, P.OSC1_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC1_POS to 0f,
                P.OSC1_UNI to 1f, P.OSC1_WARP_MODE to WARP_PWM, P.OSC1_WARP to 0.25f, P.OSC1_LEVEL to 0.80f,
                P.OSC2_ON to 1f, P.OSC2_WT to WT.WT_PURE_SQUARE.toFloat(), P.OSC2_POS to 0f,
                P.OSC2_OCT to 1f, P.OSC2_UNI to 1f, P.OSC2_LEVEL to 0.25f,
                P.FLT_TYPE to FLT_LP12, P.CUTOFF to hz(9500f), P.RESONANCE to 0.08f,
                P.LFO1_SHAPE to LFO_SINE, P.LFO1_SYNC to 0f, P.LFO1_RATE to lfoHz(6.2f), P.LFO1_TRIG to 0f, P.LFO1_MOD to 1f,
                P.modSrcKey(1) to SRC_LFO1, P.modDstKey(1) to DST_PITCH, P.modAmtKey(1) to 0.035f,
                P.ENV1_ATK to atk(0.001f), P.ENV1_DEC to dec(0.20f), P.ENV1_SUS to 0.80f, P.ENV1_REL to rel(0.08f),
                P.HYPER_MIX to 0f, P.HYPER_DIM to 0f,
                P.MASTER_GAIN to 0.56f
            )
        )
    )

    val allPresets: List<AuraPluginPreset> = categorizedPresets.map { it.preset }

    fun filterByCategory(category: AuraWavePresetCategory?): List<AuraWavePresetEntry> =
        if (category == null) categorizedPresets else categorizedPresets.filter { category in it.categories }

    fun entryOf(presetId: String?): AuraWavePresetEntry? =
        categorizedPresets.firstOrNull { it.preset.id == presetId }
}

/**
 * Musical sound-design mutator for the `🎲 Mutate` button.
 * Perturbs wavetables, warp, filter, LFO & FX while preserving playable volume and envelope sanity.
 */
object AuraWaveMutator {
    fun mutate(current: Map<String, Float>, rng: Random = Random.Default): Map<String, Float> {
        val next = LinkedHashMap<String, Float>(AuraWaveParams.defaultParams())
        next.putAll(current)

        fun jitter(key: String, delta: Float, min: Float = 0f, max: Float = 1f) {
            val base = next[key] ?: AuraWaveParams.defaultParams()[key] ?: 0.5f
            next[key] = (base + (rng.nextFloat() * 2f - 1f) * delta).coerceIn(min, max)
        }

        if (rng.nextFloat() < 0.65f) {
            next[AuraWaveParams.OSC1_WT] = rng.nextInt(AuraWavetableBank.BUILTIN_COUNT).toFloat()
        }
        if (rng.nextFloat() < 0.55f) {
            next[AuraWaveParams.OSC2_WT] = rng.nextInt(AuraWavetableBank.BUILTIN_COUNT).toFloat()
            next[AuraWaveParams.OSC2_ON] = if (rng.nextFloat() < 0.85f) 1f else 0f
        }

        jitter(AuraWaveParams.OSC1_POS, 0.35f)
        jitter(AuraWaveParams.OSC2_POS, 0.35f)
        jitter(AuraWaveParams.OSC1_DETUNE, 0.22f, 0.05f, 0.72f)
        jitter(AuraWaveParams.OSC1_SPREAD, 0.25f, 0.2f, 1f)
        if (rng.nextFloat() < 0.5f) {
            next[AuraWaveParams.OSC1_UNI] = (1 + rng.nextInt(7)).toFloat()
        }
        if (rng.nextFloat() < 0.55f) {
            val wm = rng.nextInt(AuraWaveParams.WARP_MODES.size)
            next[AuraWaveParams.OSC1_WARP_MODE] = wm.toFloat()
            next[AuraWaveParams.OSC1_WARP] = if (wm == 0) 0f else (0.15f + rng.nextFloat() * 0.62f)
        } else {
            jitter(AuraWaveParams.OSC1_WARP, 0.28f)
        }

        if (rng.nextFloat() < 0.35f) {
            next[AuraWaveParams.FLT_TYPE] = rng.nextInt(AuraWaveParams.FILTER_TYPES.size).toFloat()
        }
        jitter(AuraWaveParams.CUTOFF, 0.26f, 0.16f, 0.94f)
        jitter(AuraWaveParams.RESONANCE, 0.22f, 0.05f, 0.68f)
        jitter(AuraWaveParams.FLT_DRIVE, 0.24f, 0f, 0.72f)
        jitter(AuraWaveParams.FLT_ENV2, 0.30f, -0.5f, 0.78f)

        if (rng.nextFloat() < 0.5f) {
            next[AuraWaveParams.LFO1_SHAPE] = rng.nextInt(6).toFloat()
        }
        jitter(AuraWaveParams.LFO1_RATE, 0.28f, 0.08f, 0.86f)
        jitter(AuraWaveParams.LFO1_MOD, 0.25f, 0.25f, 1.0f)
        if ((next[AuraWaveParams.modSrcKey(1)] ?: 0f) < 0.5f) {
            next[AuraWaveParams.modSrcKey(1)] = 1f
            next[AuraWaveParams.modDstKey(1)] = listOf(0f, 2f, 3f).random(rng)
        }
        jitter(AuraWaveParams.modAmtKey(1), 0.35f, -0.75f, 0.75f)

        jitter(AuraWaveParams.HYPER_MIX, 0.22f, 0f, 0.68f)
        jitter(AuraWaveParams.HYPER_DIM, 0.22f, 0f, 0.72f)
        if (rng.nextFloat() < 0.4f) {
            next[AuraWaveParams.DIST_TYPE] = rng.nextInt(AuraWaveParams.DIST_TYPES.size).toFloat()
        }
        jitter(AuraWaveParams.DIST_DRIVE, 0.22f, 0f, 0.68f)
        jitter(AuraWaveParams.DIST_MIX, 0.20f, 0f, 0.58f)

        next[AuraWaveParams.OSC1_ON] = 1f
        next[AuraWaveParams.OSC1_LEVEL] = (next[AuraWaveParams.OSC1_LEVEL] ?: 0.75f).coerceIn(0.45f, 0.92f)
        next[AuraWaveParams.MASTER_GAIN] = (next[AuraWaveParams.MASTER_GAIN] ?: 0.64f).coerceIn(0.50f, 0.76f)
        return next
    }
}
