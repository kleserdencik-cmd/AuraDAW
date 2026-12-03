package com.example.plugins.fm

import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Parameter IDs, specifications, formatting helpers, and Edisyn-style musical Mutator
 * for **AuraDX** (`aura_dx`).
 */
object AuraDxParams {
    // 4 Quick-Tile Studio Macros + Warm Tone + Master
    const val FM_BRIGHT = "fm_bright"         // -1..+1 (-100%..+100% modulator output scaling)
    const val MACRO_ATTACK = "macro_attack"   // -1..+1 (-100%..+100% R1 attack scaling)
    const val MACRO_DECAY = "macro_decay"     // -1..+1 (-100%..+100% R2/R4 tail scaling)
    const val CHORUS = "chorus"               // 0..1 (80s stereo chorus wet mix)
    const val WARM_TONE = "warm_tone"         // 0..1 (1.5 kHz .. 18 kHz log LP filter)
    const val MASTER_GAIN = "master_gain"     // 0..1.5

    // Global DX7 patch parameters
    const val ALGORITHM = "algorithm"         // 0..31 (Alg 1..32)
    const val FEEDBACK = "feedback"           // 0..7
    const val OSC_SYNC = "osc_sync"           // 0 or 1
    const val TRANSPOSE = "transpose"         // -24..+24 semitones

    // Pitch Envelope (PR1..PR4, PL1..PL4, 0..99, 50 = center pitch)
    const val PEG_R1 = "peg_r1"
    const val PEG_R2 = "peg_r2"
    const val PEG_R3 = "peg_r3"
    const val PEG_R4 = "peg_r4"
    const val PEG_L1 = "peg_l1"
    const val PEG_L2 = "peg_l2"
    const val PEG_L3 = "peg_l3"
    const val PEG_L4 = "peg_l4"

    // LFO
    const val LFO_SPEED = "lfo_speed"         // 0..99
    const val LFO_DELAY = "lfo_delay"         // 0..99
    const val LFO_PMD = "lfo_pmd"             // 0..99
    const val LFO_AMD = "lfo_amd"             // 0..99
    const val LFO_SYNC = "lfo_sync"           // 0 or 1
    const val LFO_WAVE = "lfo_wave"           // 0..5
    const val LFO_PMS = "lfo_pms"             // 0..7

    val LFO_WAVE_LABELS = listOf("Triangle", "Saw Down", "Saw Up", "Square", "Sine", "S&H")

    fun opKey(op1Based: Int, suffix: String): String = "op${op1Based}_$suffix"

    fun warmToneNormToHz(norm: Float): Float =
        (1500.0 * (12.0).pow(norm.coerceIn(0f, 1f).toDouble())).toFloat() // 1500..18000 Hz

    fun hzToWarmToneNorm(hz: Float): Float =
        (ln(hz.coerceIn(1500f, 18000f) / 1500.0) / ln(12.0)).toFloat().coerceIn(0f, 1f)

    fun formatWarmTone(norm: Float): String {
        val hz = warmToneNormToHz(norm)
        return if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else "${hz.roundToInt()} Hz"
    }

    fun formatSignedPercent(v: Float): String {
        val pct = (v.coerceIn(-1f, 1f) * 100f).roundToInt()
        return if (pct > 0) "+$pct%" else "$pct%"
    }

    /** DX7 Ratio mode frequency multiplier from coarse (0..31) & fine (0..99). */
    fun computeRatio(coarse: Int, fine: Int): Float {
        val base = if (coarse <= 0) 0.5f else coarse.coerceIn(1, 31).toFloat()
        return base * (1f + fine.coerceIn(0, 99) * 0.01f)
    }

    /** DX7 Fixed frequency (Hz) from coarse (0..31 -> decade 10^(c mod 4)) & fine (0..99). */
    fun computeFixedHz(coarse: Int, fine: Int): Float {
        val decade = 10.0.pow((coarse and 0x03).toDouble())
        val fineMult = 10.0.pow(fine.coerceIn(0, 99) / 100.0)
        return (decade * fineMult).toFloat().coerceIn(1f, 12000f)
    }

    fun formatOpFreq(mode: Int, coarse: Int, fine: Int): String {
        return if (mode == 1) {
            val hz = computeFixedHz(coarse, fine)
            if (hz >= 1000f) String.format(Locale.US, "%.2f kHz", hz / 1000f)
            else String.format(Locale.US, "%.1f Hz", hz)
        } else {
            String.format(Locale.US, "×%.2f", computeRatio(coarse, fine))
        }
    }

    val allSpecs: List<PluginParamSpec> = buildList {
        // Primary 4 Quick-Tile Macros
        add(PluginParamSpec(FM_BRIGHT, "FM Bright", -1f, 1f, 0f, formatter = { formatSignedPercent(it) }))
        add(PluginParamSpec(MACRO_ATTACK, "Attack", -1f, 1f, 0f, formatter = { formatSignedPercent(it) }))
        add(PluginParamSpec(MACRO_DECAY, "Decay", -1f, 1f, 0f, formatter = { formatSignedPercent(it) }))
        add(PluginParamSpec(CHORUS, "Chorus", 0f, 1f, 0.35f, "%"))

        // Global
        add(PluginParamSpec(WARM_TONE, "Warm Tone", 0f, 1f, hzToWarmToneNorm(14000f), formatter = { formatWarmTone(it) }))
        add(PluginParamSpec(ALGORITHM, "Алгоритм", 0f, 31f, 4f, formatter = { "Alg ${it.roundToInt() + 1}" }))
        add(PluginParamSpec(FEEDBACK, "Feedback", 0f, 7f, 3f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(OSC_SYNC, "Key Sync", 0f, 1f, 1f, valueLabels = listOf("Free", "Sync")))
        add(PluginParamSpec(TRANSPOSE, "Транспон.", -24f, 24f, 0f, formatter = {
            val s = it.roundToInt()
            if (s > 0) "+$s st" else "$s st"
        }))
        add(PluginParamSpec(MASTER_GAIN, "Выход", 0f, 1.5f, 0.86f, "%"))

        // Pitch EG
        add(PluginParamSpec(PEG_R1, "PEG R1", 0f, 99f, 99f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_R2, "PEG R2", 0f, 99f, 99f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_R3, "PEG R3", 0f, 99f, 99f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_R4, "PEG R4", 0f, 99f, 99f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_L1, "PEG L1", 0f, 99f, 50f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_L2, "PEG L2", 0f, 99f, 50f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_L3, "PEG L3", 0f, 99f, 50f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(PEG_L4, "PEG L4", 0f, 99f, 50f, formatter = { "${it.roundToInt()}" }))

        // LFO
        add(PluginParamSpec(LFO_SPEED, "LFO Speed", 0f, 99f, 34f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(LFO_DELAY, "LFO Delay", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(LFO_PMD, "LFO PMD", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(LFO_AMD, "LFO AMD", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
        add(PluginParamSpec(LFO_SYNC, "LFO Sync", 0f, 1f, 0f, valueLabels = listOf("Free", "Sync")))
        add(PluginParamSpec(LFO_WAVE, "LFO Wave", 0f, 5f, 4f, valueLabels = LFO_WAVE_LABELS))
        add(PluginParamSpec(LFO_PMS, "LFO PMS", 0f, 7f, 3f, formatter = { "${it.roundToInt()}" }))

        // 6 Operators (OP1..OP6)
        for (n in 1..6) {
            val defaultLvl = if (n == 1) 99f else 0f
            add(PluginParamSpec(opKey(n, "on"), "OP$n Вкл", 0f, 1f, 1f, valueLabels = listOf("Off", "On")))
            add(PluginParamSpec(opKey(n, "mode"), "OP$n Режим", 0f, 1f, 0f, valueLabels = listOf("Ratio", "Fixed")))
            add(PluginParamSpec(opKey(n, "coarse"), "OP$n Coarse", 0f, 31f, 1f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "fine"), "OP$n Fine", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "det"), "OP$n Detune", -7f, 7f, 0f, formatter = {
                val d = it.roundToInt()
                if (d > 0) "+$d" else "$d"
            }))
            add(PluginParamSpec(opKey(n, "lvl"), "OP$n Level", 0f, 99f, defaultLvl, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "r1"), "OP$n R1", 0f, 99f, 96f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "r2"), "OP$n R2", 0f, 99f, 62f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "r3"), "OP$n R3", 0f, 99f, 48f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "r4"), "OP$n R4", 0f, 99f, 64f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "l1"), "OP$n L1", 0f, 99f, 99f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "l2"), "OP$n L2", 0f, 99f, 82f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "l3"), "OP$n L3", 0f, 99f, 72f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "l4"), "OP$n L4", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "vel"), "OP$n Vel", 0f, 7f, 2f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "ams"), "OP$n AMS", 0f, 3f, 0f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "rs"), "OP$n RS", 0f, 7f, 2f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "bp"), "OP$n BP", 0f, 99f, 39f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "ld"), "OP$n LD", 0f, 99f, 0f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "rd"), "OP$n RD", 0f, 99f, 18f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "lc"), "OP$n LC", 0f, 3f, 0f, formatter = { "${it.roundToInt()}" }))
            add(PluginParamSpec(opKey(n, "rc"), "OP$n RC", 0f, 3f, 0f, formatter = { "${it.roundToInt()}" }))
        }
    }

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}

/**
 * Edisyn-inspired musical DX7 Patch Mutator.
 *
 * Strictly mutates ONLY:
 * - Modulator output levels (`opN_lvl` for non-carriers of the active algorithm)
 * - Envelope rates (`opN_r1..r4`) within musical bounds
 * - Global `feedback` (`0..7`)
 *
 * NEVER alters fixed frequencies, harmonic ratios, detune, transpose, or Pitch EG so the patch
 * stays 100% in tune and musical!
 */
object AuraDxMutator {

    fun mutate(current: Map<String, Float>, rng: Random = Random.Default): Map<String, Float> {
        val defaults = AuraDxParams.defaultParams()
        val out = LinkedHashMap<String, Float>(defaults.size)
        out.putAll(defaults)
        out.putAll(current)

        val algIdx = (out[AuraDxParams.ALGORITHM] ?: 4f).roundToInt().coerceIn(0, 31)
        val alg = Dx7Algorithms.get(algIdx)

        // 1. Gently mutate feedback (+/- 1..2)
        val curFb = (out[AuraDxParams.FEEDBACK] ?: 3f).roundToInt()
        val nextFb = (curFb + rng.nextInt(-2, 3)).coerceIn(0, 7)
        out[AuraDxParams.FEEDBACK] = nextFb.toFloat()

        // 2. Mutate ONLY modulator levels and operator envelope rates (R1..R4)
        for (i in 0 until 6) {
            val n = i + 1
            val isCarrier = alg.isCarrier(i)

            if (!isCarrier) {
                val lvlKey = AuraDxParams.opKey(n, "lvl")
                val curLvl = (out[lvlKey] ?: 60f).roundToInt()
                if (curLvl > 0 || rng.nextFloat() < 0.25f) {
                    val delta = rng.nextInt(-14, 15)
                    out[lvlKey] = (curLvl + delta).coerceIn(18, 96).toFloat()
                }
            }

            // Envelope rates R1..R4 (delicate deltas preserving overall playability)
            val r1Key = AuraDxParams.opKey(n, "r1")
            val r2Key = AuraDxParams.opKey(n, "r2")
            val r3Key = AuraDxParams.opKey(n, "r3")
            val r4Key = AuraDxParams.opKey(n, "r4")

            val r1 = (out[r1Key] ?: 92f).roundToInt()
            val r2 = (out[r2Key] ?: 65f).roundToInt()
            val r3 = (out[r3Key] ?: 45f).roundToInt()
            val r4 = (out[r4Key] ?: 62f).roundToInt()

            out[r1Key] = (r1 + rng.nextInt(-8, 9)).coerceIn(if (isCarrier) 38 else 42, 99).toFloat()
            out[r2Key] = (r2 + rng.nextInt(-10, 11)).coerceIn(18, 96).toFloat()
            out[r3Key] = (r3 + rng.nextInt(-10, 11)).coerceIn(12, 95).toFloat()
            out[r4Key] = (r4 + rng.nextInt(-10, 11)).coerceIn(22, 95).toFloat()
        }

        return out
    }
}
