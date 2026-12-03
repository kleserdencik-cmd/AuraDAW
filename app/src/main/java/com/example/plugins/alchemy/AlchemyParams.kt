package com.example.plugins.alchemy

import com.example.plugins.PluginParamSpec
import com.example.plugins.effects.vocal.VocalScaleSnapper
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

enum class AlchemyPlayMode(val index: Int, val label: String) {
    CLOUD(0, "Cloud"),
    BOW(1, "Bow"),
    MORPH(2, "Morph"),
    ARP(3, "Arp");

    companion object {
        fun fromParam(v: Float): AlchemyPlayMode =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemyGrainWindow(val index: Int, val label: String) {
    HANN(0, "Hann"),
    TUKEY(1, "Tukey"),
    SHARP_PLUCK(2, "Pluck");

    companion object {
        fun fromParam(v: Float): AlchemyGrainWindow =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemyModalMaterial(val index: Int, val label: String) {
    STRING(0, "String"),
    GLASS(1, "Glass"),
    MARIMBA(2, "Marimba"),
    BELL(3, "Bell"),
    TUBE(4, "Tube");

    companion object {
        fun fromParam(v: Float): AlchemyModalMaterial =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemyModalExciter(val index: Int, val label: String) {
    MALLET(0, "Mallet"),
    BOW(1, "Bow"),
    GRAIN_FEED(2, "Grain Feed");

    companion object {
        fun fromParam(v: Float): AlchemyModalExciter =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemyFilterType(val index: Int, val label: String) {
    LP(0, "LP"),
    BP(1, "BP"),
    HP(2, "HP");

    companion object {
        fun fromParam(v: Float): AlchemyFilterType =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemyArpRate(val index: Int, val label: String, val beatsPerStep: Double) {
    QUARTER(0, "1/4", 1.0),
    EIGHTH(1, "1/8", 0.5),
    SIXTEENTH(2, "1/16", 0.25);

    companion object {
        fun fromParam(v: Float): AlchemyArpRate =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

enum class AlchemySourceId(val index: Int, val label: String, val defaultRootMidi: Int) {
    ANGELIC_CHOIR(0, "Angelic Choir", 60),
    NOIR_RAIN_PIANO(1, "Noir Rain & Piano", 60),
    BOWED_GLASS_CELLO(2, "Bowed Glass Cello", 48),
    CRYSTAL_SINGING_BOWL(3, "Crystal Singing Bowl", 60),
    MIDNIGHT_RHODES_WASH(4, "Midnight Rhodes Wash", 60),
    DARK_BRASS_SWELL(5, "Dark Brass Swell", 48),
    KALIMBA_WOOD(6, "Kalimba & Wood", 60),
    METALLIC_CATHEDRAL(7, "Metallic Cathedral", 60),
    VOCAL_BREATH(8, "Vocal Breath", 60),
    ANALOG_TAPE_DRONE(9, "Analog Tape Drone", 48),
    HARP_SHIMMER(10, "Harp Shimmer", 60),
    CYBER_GLITCH_SPARKS(11, "Cyber Glitch Sparks", 60);

    companion object {
        fun fromParam(v: Float): AlchemySourceId =
            entries[v.roundToInt().coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Lock-free visual telemetry bus published by [AuraAlchemyInstance] (zero allocations!)
 * and read at ~30–60 FPS by the interactive waveform Canvas in `AuraAlchemyCanvas.kt`.
 */
object AlchemyParticleBus {
    const val MAX_PARTICLES = 32
    const val KIND_NORMAL = 0
    const val KIND_REVERSE = 1
    const val KIND_SHIMMER = 2
    const val KIND_SUB = 3

    val pos = FloatArray(MAX_PARTICLES)   // 0..1 normalized waveform position
    val age = FloatArray(MAX_PARTICLES)   // 0..1 grain lifecycle progress
    val amp = FloatArray(MAX_PARTICLES)   // 0..1 envelope amplitude
    val pan = FloatArray(MAX_PARTICLES)   // -1..+1 stereo position
    val kind = IntArray(MAX_PARTICLES)    // KIND_*
    @Volatile var activeCount: Int = 0
    @Volatile var scanPos: Float = 0.25f
    @Volatile var activeArpHandle: Int = 0 // 0=A, 1=B, 2=C
    @Volatile var outputLevel: Float = 0f
}

/**
 * Parameter IDs, specifications, formatting helpers, and Dawesome-style `🎲 INSPIRE` generator
 * for **AuraAlchemy** (`aura_alchemy`).
 */
object AlchemyParams {
    // 4 Main Pigments 7-style Colored Macros (Quick-Tile parameters!)
    const val MACRO_ATMOSPHERE = "macro_atmosphere" // 0..1 (Cyan)
    const val MACRO_MOTION = "macro_motion"         // 0..1 (Purple)
    const val MACRO_SPARKLE = "macro_sparkle"       // 0..1 (Gold)
    const val MACRO_DARKNESS = "macro_darkness"     // 0..1 (Crimson-Amber)

    // Source & Granular Handles (Sample Alchemy style)
    const val SOURCE_ID = "source_id"               // 0..11 (12 built-in procedural sources)
    const val PLAY_MODE = "play_mode"               // 0..3 (Cloud, Bow, Morph, Arp)
    const val HANDLE_A_X = "handle_a_x"             // 0..1
    const val HANDLE_A_Y = "handle_a_y"             // 0..1
    const val HANDLE_B_X = "handle_b_x"             // 0..1
    const val HANDLE_B_Y = "handle_b_y"             // 0..1
    const val HANDLE_C_X = "handle_c_x"             // 0..1
    const val HANDLE_C_Y = "handle_c_y"             // 0..1

    // Granular Engine A
    const val GRAIN_SIZE_MS = "grain_size_ms"       // 15..350 ms
    const val DENSITY = "density"                   // 2..36 grains/sec
    const val SPRAY = "spray"                       // 0..1
    const val REVERSE_CHANCE = "reverse_chance"     // 0..1
    const val PITCH_SPRAY = "pitch_spray"           // 0..1 (0..35 cents subtle detune/drift)
    const val SHIMMER_UP = "shimmer_up"             // 0..1 (+12 st probability)
    const val SUB_DOWN = "sub_down"                 // 0..1 (-12 st probability)
    const val STEREO_SPREAD = "stereo_spread"       // 0..1
    const val SCAN_SPEED = "scan_speed"             // 0.05..4.0 Hz
    const val ARP_RATE = "arp_rate"                 // 0..2 (1/4, 1/8, 1/16)
    const val GRAIN_WINDOW = "grain_window"         // 0..2 (Hann, Tukey, Pluck)
    const val ROOT_NOTE = "root_note"               // 24..96 (default 60 = C4)

    // Modal Physical Engine B & Blend
    const val ENGINE_BLEND = "engine_blend"         // 0 = 100% Grain .. 1 = 100% Modal
    const val MODAL_MATERIAL = "modal_material"     // 0..4 (String, Glass, Marimba, Bell, Tube)
    const val MODAL_EXCITER = "modal_exciter"       // 0..2 (Mallet, Bow, Grain Feed)
    const val MODAL_DECAY = "modal_decay"           // 0.1..6.0 sec
    const val MODAL_BRIGHT = "modal_bright"         // 0..1
    const val MODAL_INHARM = "modal_inharm"         // 0..1

    // Shared Filter / Amp ADSR / LFO / Space / Master
    const val FILTER_TYPE = "filter_type"           // 0..2 (LP, BP, HP)
    const val FILTER_CUTOFF = "filter_cutoff"       // 0..1 (80 Hz .. 18 kHz log)
    const val FILTER_RES = "filter_res"             // 0..1
    const val ENV_ATTACK = "env_attack"             // 0.002..3.5 sec
    const val ENV_DECAY = "env_decay"               // 0.02..4.0 sec
    const val ENV_SUSTAIN = "env_sustain"           // 0..1
    const val ENV_RELEASE = "env_release"           // 0.02..5.0 sec
    const val LFO_RATE = "lfo_rate"                 // 0.05..8.0 Hz
    const val LFO_DEPTH = "lfo_depth"               // 0..1
    const val SPACE_MIX = "space_mix"               // 0..1
    const val SATURATION = "saturation"             // 0..1
    const val MASTER_GAIN = "master_gain"           // 0..1.5

    fun cutoffNormToHz(norm: Float): Float =
        (80.0 * 225.0.pow(norm.coerceIn(0f, 1f).toDouble())).toFloat().coerceIn(80f, 18000f)

    fun hzToCutoffNorm(hz: Float): Float =
        (ln(hz.coerceIn(80f, 18000f) / 80.0) / ln(225.0)).toFloat().coerceIn(0f, 1f)

    fun formatHz(norm: Float): String {
        val hz = cutoffNormToHz(norm)
        return if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f) else "${hz.roundToInt()} Hz"
    }

    fun formatSec(sec: Float): String =
        if (sec < 1f) "${(sec * 1000f).roundToInt()} ms" else String.format(Locale.US, "%.2f s", sec)

    val allSpecs: List<PluginParamSpec> = listOf(
        // 4 Quick-Tile Macros
        PluginParamSpec(MACRO_ATMOSPHERE, "Atmosphere", 0f, 1f, 0.35f, "%"),
        PluginParamSpec(MACRO_MOTION, "Motion", 0f, 1f, 0.30f, "%"),
        PluginParamSpec(MACRO_SPARKLE, "Sparkle", 0f, 1f, 0.25f, "%"),
        PluginParamSpec(MACRO_DARKNESS, "Darkness", 0f, 1f, 0.15f, "%"),

        // Source & Handles
        PluginParamSpec(SOURCE_ID, "Источник", 0f, 11f, 0f, valueLabels = AlchemySourceId.entries.map { it.label }),
        PluginParamSpec(PLAY_MODE, "Режим", 0f, 3f, 0f, valueLabels = AlchemyPlayMode.entries.map { it.label }),
        PluginParamSpec(HANDLE_A_X, "Точка A X", 0f, 1f, 0.24f, "%"),
        PluginParamSpec(HANDLE_A_Y, "Точка A Y", 0f, 1f, 0.62f, "%"),
        PluginParamSpec(HANDLE_B_X, "Точка B X", 0f, 1f, 0.68f, "%"),
        PluginParamSpec(HANDLE_B_Y, "Точка B Y", 0f, 1f, 0.55f, "%"),
        PluginParamSpec(HANDLE_C_X, "Точка C X", 0f, 1f, 0.85f, "%"),
        PluginParamSpec(HANDLE_C_Y, "Точка C Y", 0f, 1f, 0.70f, "%"),

        // Granular Engine A
        PluginParamSpec(GRAIN_SIZE_MS, "Размер зерна", 15f, 350f, 115f, formatter = { "${it.roundToInt()} ms" }),
        PluginParamSpec(DENSITY, "Плотность", 2f, 36f, 16f, formatter = { "${it.roundToInt()}/s" }),
        PluginParamSpec(SPRAY, "Разброс", 0f, 1f, 0.18f, "%"),
        PluginParamSpec(REVERSE_CHANCE, "Реверс", 0f, 1f, 0.12f, "%"),
        PluginParamSpec(PITCH_SPRAY, "Детюн зёрен", 0f, 1f, 0.14f, "%"),
        PluginParamSpec(SHIMMER_UP, "Shimmer +12", 0f, 1f, 0.18f, "%"),
        PluginParamSpec(SUB_DOWN, "Sub -12", 0f, 1f, 0.08f, "%"),
        PluginParamSpec(STEREO_SPREAD, "Стерео", 0f, 1f, 0.65f, "%"),
        PluginParamSpec(SCAN_SPEED, "Скан Morph", 0.05f, 4.0f, 0.45f, formatter = { String.format(Locale.US, "%.2f Hz", it) }),
        PluginParamSpec(ARP_RATE, "Темп Arp", 0f, 2f, 1f, valueLabels = AlchemyArpRate.entries.map { it.label }),
        PluginParamSpec(GRAIN_WINDOW, "Окно зерна", 0f, 2f, 0f, valueLabels = AlchemyGrainWindow.entries.map { it.label }),
        PluginParamSpec(ROOT_NOTE, "Базовая нота", 24f, 96f, 60f, formatter = { VocalScaleSnapper.formatNoteName(it.roundToInt()) }),

        // Modal Engine B
        PluginParamSpec(ENGINE_BLEND, "Grain ↔ Modal", 0f, 1f, 0.22f, "%"),
        PluginParamSpec(MODAL_MATERIAL, "Материал", 0f, 4f, 1f, valueLabels = AlchemyModalMaterial.entries.map { it.label }),
        PluginParamSpec(MODAL_EXCITER, "Возбудитель", 0f, 2f, 2f, valueLabels = AlchemyModalExciter.entries.map { it.label }),
        PluginParamSpec(MODAL_DECAY, "Затухание", 0.1f, 6.0f, 1.6f, formatter = { formatSec(it) }),
        PluginParamSpec(MODAL_BRIGHT, "Яркость", 0f, 1f, 0.65f, "%"),
        PluginParamSpec(MODAL_INHARM, "Негармон.", 0f, 1f, 0.12f, "%"),

        // Shared Filter / ADSR / LFO / Space
        PluginParamSpec(FILTER_TYPE, "Тип фильтра", 0f, 2f, 0f, valueLabels = AlchemyFilterType.entries.map { it.label }),
        PluginParamSpec(FILTER_CUTOFF, "Срез", 0f, 1f, hzToCutoffNorm(12500f), formatter = { formatHz(it) }),
        PluginParamSpec(FILTER_RES, "Резонанс", 0f, 1f, 0.16f, "%"),
        PluginParamSpec(ENV_ATTACK, "Attack", 0.002f, 3.5f, 0.14f, formatter = { formatSec(it) }),
        PluginParamSpec(ENV_DECAY, "Decay", 0.02f, 4.0f, 0.85f, formatter = { formatSec(it) }),
        PluginParamSpec(ENV_SUSTAIN, "Sustain", 0f, 1f, 0.82f, "%"),
        PluginParamSpec(ENV_RELEASE, "Release", 0.02f, 5.0f, 0.95f, formatter = { formatSec(it) }),
        PluginParamSpec(LFO_RATE, "LFO Скорость", 0.05f, 8.0f, 0.55f, formatter = { String.format(Locale.US, "%.2f Hz", it) }),
        PluginParamSpec(LFO_DEPTH, "LFO Глубина", 0f, 1f, 0.22f, "%"),
        PluginParamSpec(SPACE_MIX, "Space Wash", 0f, 1f, 0.35f, "%"),
        PluginParamSpec(SATURATION, "Сатурация", 0f, 1f, 0.18f, "%"),
        PluginParamSpec(MASTER_GAIN, "Выход", 0f, 1.5f, 0.88f, "%")
    )

    fun defaultParams(): Map<String, Float> = allSpecs.associate { it.id to it.defaultValue }
}

/**
 * Dawesome-style musical `🎲 INSPIRE` patch generator.
 * Randomizes Handle A/B/C positions, grain density/size/shimmer, modal material/blend,
 * and colored macros inside curated musical sweet spots while strictly preserving `ROOT_NOTE`
 * and keeping the active user audio/mic sample intact!
 */
object AlchemyInspireGenerator {

    fun inspire(current: Map<String, Float>, rng: Random = Random.Default): Map<String, Float> {
        val defaults = AlchemyParams.defaultParams()
        val out = LinkedHashMap<String, Float>(defaults.size)
        out.putAll(defaults)
        out.putAll(current)

        val rootNote = out[AlchemyParams.ROOT_NOTE] ?: 60f
        val masterGain = out[AlchemyParams.MASTER_GAIN] ?: 0.88f

        // Pick a coherent musical archetype (Atmospheric Cloud, Morph Pad, Modal Hybrid, Rhythmic Arp)
        val archetype = rng.nextInt(4)
        val aX = (0.12f + rng.nextFloat() * 0.42f).coerceIn(0.08f, 0.88f)
        val bX = (aX + 0.18f + rng.nextFloat() * 0.34f).coerceIn(0.18f, 0.92f)
        val cX = (0.20f + rng.nextFloat() * 0.68f).coerceIn(0.12f, 0.94f)

        out[AlchemyParams.HANDLE_A_X] = aX
        out[AlchemyParams.HANDLE_A_Y] = 0.35f + rng.nextFloat() * 0.55f
        out[AlchemyParams.HANDLE_B_X] = bX
        out[AlchemyParams.HANDLE_B_Y] = 0.30f + rng.nextFloat() * 0.60f
        out[AlchemyParams.HANDLE_C_X] = cX
        out[AlchemyParams.HANDLE_C_Y] = 0.40f + rng.nextFloat() * 0.50f

        when (archetype) {
            0 -> { // Dreamy Granular Cloud
                out[AlchemyParams.PLAY_MODE] = AlchemyPlayMode.CLOUD.index.toFloat()
                out[AlchemyParams.GRAIN_SIZE_MS] = 95f + rng.nextFloat() * 175f
                out[AlchemyParams.DENSITY] = 12f + rng.nextFloat() * 16f
                out[AlchemyParams.SPRAY] = 0.12f + rng.nextFloat() * 0.28f
                out[AlchemyParams.REVERSE_CHANCE] = rng.nextFloat() * 0.45f
                out[AlchemyParams.SHIMMER_UP] = 0.15f + rng.nextFloat() * 0.40f
                out[AlchemyParams.SUB_DOWN] = rng.nextFloat() * 0.22f
                out[AlchemyParams.ENGINE_BLEND] = 0.08f + rng.nextFloat() * 0.28f
                out[AlchemyParams.ENV_ATTACK] = 0.12f + rng.nextFloat() * 0.55f
                out[AlchemyParams.ENV_RELEASE] = 0.7f + rng.nextFloat() * 1.4f
            }
            1 -> { // Morphing Cinematic Pad
                out[AlchemyParams.PLAY_MODE] = AlchemyPlayMode.MORPH.index.toFloat()
                out[AlchemyParams.SCAN_SPEED] = 0.18f + rng.nextFloat() * 0.65f
                out[AlchemyParams.GRAIN_SIZE_MS] = 130f + rng.nextFloat() * 150f
                out[AlchemyParams.DENSITY] = 14f + rng.nextFloat() * 14f
                out[AlchemyParams.SPRAY] = 0.08f + rng.nextFloat() * 0.22f
                out[AlchemyParams.REVERSE_CHANCE] = 0.10f + rng.nextFloat() * 0.35f
                out[AlchemyParams.SHIMMER_UP] = 0.10f + rng.nextFloat() * 0.35f
                out[AlchemyParams.SUB_DOWN] = 0.05f + rng.nextFloat() * 0.25f
                out[AlchemyParams.ENGINE_BLEND] = 0.18f + rng.nextFloat() * 0.32f
                out[AlchemyParams.ENV_ATTACK] = 0.20f + rng.nextFloat() * 0.75f
                out[AlchemyParams.ENV_RELEASE] = 0.9f + rng.nextFloat() * 1.6f
            }
            2 -> { // Physical Modal Hybrid (Pigments / Rings style)
                out[AlchemyParams.PLAY_MODE] = AlchemyPlayMode.CLOUD.index.toFloat()
                out[AlchemyParams.ENGINE_BLEND] = 0.45f + rng.nextFloat() * 0.42f
                out[AlchemyParams.MODAL_MATERIAL] = rng.nextInt(AlchemyModalMaterial.entries.size).toFloat()
                out[AlchemyParams.MODAL_EXCITER] = if (rng.nextBoolean()) {
                    AlchemyModalExciter.GRAIN_FEED.index.toFloat()
                } else {
                    AlchemyModalExciter.MALLET.index.toFloat()
                }
                out[AlchemyParams.MODAL_DECAY] = 0.65f + rng.nextFloat() * 2.4f
                out[AlchemyParams.MODAL_BRIGHT] = 0.45f + rng.nextFloat() * 0.45f
                out[AlchemyParams.MODAL_INHARM] = rng.nextFloat() * 0.32f
                out[AlchemyParams.ENV_ATTACK] = 0.004f + rng.nextFloat() * 0.06f
                out[AlchemyParams.ENV_RELEASE] = 0.45f + rng.nextFloat() * 1.2f
            }
            else -> { // Rhythmic BPM Arp A-B-C
                out[AlchemyParams.PLAY_MODE] = AlchemyPlayMode.ARP.index.toFloat()
                out[AlchemyParams.ARP_RATE] = (1 + rng.nextInt(2)).toFloat() // 1/8 or 1/16
                out[AlchemyParams.GRAIN_SIZE_MS] = 35f + rng.nextFloat() * 75f
                out[AlchemyParams.DENSITY] = 16f + rng.nextFloat() * 16f
                out[AlchemyParams.SPRAY] = 0.04f + rng.nextFloat() * 0.14f
                out[AlchemyParams.REVERSE_CHANCE] = rng.nextFloat() * 0.25f
                out[AlchemyParams.SHIMMER_UP] = 0.12f + rng.nextFloat() * 0.32f
                out[AlchemyParams.ENGINE_BLEND] = 0.12f + rng.nextFloat() * 0.30f
                out[AlchemyParams.ENV_ATTACK] = 0.006f + rng.nextFloat() * 0.04f
                out[AlchemyParams.ENV_RELEASE] = 0.35f + rng.nextFloat() * 0.75f
            }
        }

        // Musical macro & filter sweet spots
        out[AlchemyParams.MACRO_ATMOSPHERE] = 0.22f + rng.nextFloat() * 0.48f
        out[AlchemyParams.MACRO_MOTION] = 0.18f + rng.nextFloat() * 0.46f
        out[AlchemyParams.MACRO_SPARKLE] = 0.12f + rng.nextFloat() * 0.50f
        out[AlchemyParams.MACRO_DARKNESS] = rng.nextFloat() * 0.38f
        out[AlchemyParams.STEREO_SPREAD] = 0.45f + rng.nextFloat() * 0.45f
        out[AlchemyParams.SPACE_MIX] = 0.24f + rng.nextFloat() * 0.42f
        out[AlchemyParams.FILTER_TYPE] = 0f // Keep warm LP so it always sounds lush
        out[AlchemyParams.FILTER_CUTOFF] = AlchemyParams.hzToCutoffNorm(3200f + rng.nextFloat() * 12000f)
        out[AlchemyParams.FILTER_RES] = 0.08f + rng.nextFloat() * 0.26f

        // Strictly preserve tuning & master output
        out[AlchemyParams.ROOT_NOTE] = rootNote
        out[AlchemyParams.MASTER_GAIN] = masterGain
        return out
    }
}
