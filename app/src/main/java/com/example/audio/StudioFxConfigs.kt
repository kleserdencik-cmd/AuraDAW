package com.example.audio

import com.example.data.EffectType

/**
 * Clean, focused parameter configs for AuraDAW's Golden Ten studio effects.
 */
sealed interface ExtendedFxConfig

// ==================== 1. CHANNEL EQ (8-Band + FFT Analyzer) ====================

enum class EqBandKind(val label: String, val colorHex: Long) {
    HPF("HPF", 0xFFFF5252),
    LOW_SHELF("Low Shelf", 0xFFFF9800),
    PEAK_1("Low Mid", 0xFFFFD600),
    PEAK_2("Mid", 0xFF4CAF50),
    PEAK_3("High Mid", 0xFF00E5FF),
    PEAK_4("Presence", 0xFF448AFF),
    HIGH_SHELF("High Shelf", 0xFFAB47BC),
    LPF("LPF", 0xFFF06292)
}

data class ChannelEqBand(
    val kind: EqBandKind,
    val enabled: Boolean = true,
    val freqHz: Float,
    val gainDb: Float = 0f,
    val q: Float = 0.71f,
    val slopeDbOct: Int = 18
)

enum class EqChannelMode(val label: String) {
    STEREO("Stereo"), MID("Mid"), SIDE("Side")
}

data class ChannelEqConfig(
    val bands: List<ChannelEqBand> = listOf(
        ChannelEqBand(EqBandKind.HPF, enabled = false, freqHz = 36f, slopeDbOct = 18),
        ChannelEqBand(EqBandKind.LOW_SHELF, enabled = true, freqHz = 95f, gainDb = 0f, q = 0.71f),
        ChannelEqBand(EqBandKind.PEAK_1, enabled = true, freqHz = 240f, gainDb = 0f, q = 1.0f),
        ChannelEqBand(EqBandKind.PEAK_2, enabled = true, freqHz = 680f, gainDb = 0f, q = 1.0f),
        ChannelEqBand(EqBandKind.PEAK_3, enabled = true, freqHz = 2200f, gainDb = 0f, q = 1.0f),
        ChannelEqBand(EqBandKind.PEAK_4, enabled = true, freqHz = 5200f, gainDb = 0f, q = 1.0f),
        ChannelEqBand(EqBandKind.HIGH_SHELF, enabled = true, freqHz = 10000f, gainDb = 0f, q = 0.71f),
        ChannelEqBand(EqBandKind.LPF, enabled = false, freqHz = 18000f, slopeDbOct = 18)
    ),
    val selectedBandIndex: Int = 3,
    val masterGainDb: Float = 0f,
    val analyzerEnabled: Boolean = true,
    val gainQCoupling: Boolean = false,
    val channelMode: EqChannelMode = EqChannelMode.STEREO
) : ExtendedFxConfig

// ==================== 2. COMPRESSOR (Clean / FET / Opto + Sidechain) ====================

enum class CompressorCircuit(val label: String) {
    CLEAN("Clean"),
    FET("FET"),
    OPTO("Opto")
}

data class ProCompressorConfig(
    val circuit: CompressorCircuit = CompressorCircuit.CLEAN,
    val thresholdDb: Float = -20f,
    val ratio: Float = 3.0f,
    val makeUpDb: Float = 0f,
    val autoGain: Boolean = false,
    val knee: Float = 0.5f,
    val attackMs: Float = 15f,
    val releaseMs: Float = 80f,
    val autoRelease: Boolean = false,
    val limiterEnabled: Boolean = false,
    val mix: Float = 1.0f
) : ExtendedFxConfig

// ==================== 3. STEREO / TAPE DELAY ====================

enum class DelayNoteGrid(val label: String, val beats: Double) {
    N_1_2("1/2", 2.0),
    N_1_4("1/4", 1.0),
    N_1_4D("1/4d", 1.5),
    N_1_8("1/8", 0.5),
    N_1_8D("1/8d", 0.75),
    N_1_8T("1/8T", 1.0 / 3.0),
    N_1_16("1/16", 0.25),
    N_1_16D("1/16d", 0.375)
}

data class TapeDelayConfig(
    val sync: Boolean = true,
    val noteGrid: DelayNoteGrid = DelayNoteGrid.N_1_8D,
    val delayMs: Float = 375f,
    val pingPong: Boolean = true,
    val stereoSpread: Float = 0.35f,
    val lowCutHz: Float = 220f,
    val highCutHz: Float = 4200f,
    val feedback: Float = 0.48f,
    val freeze: Boolean = false,
    val wowIntensity: Float = 0.22f,
    val flutterIntensity: Float = 0.12f,
    val dry: Float = 0.90f,
    val wet: Float = 0.32f
) : ExtendedFxConfig

// ==================== 4. MODULATION FX (Chorus / Flanger / Phaser / Tremolo) ====================

enum class ModulationMode(val label: String) {
    CHORUS("Chorus"),
    FLANGER("Flanger"),
    PHASER("Phaser"),
    TREMOLO("Tremolo")
}

data class ModulationFxConfig(
    val mode: ModulationMode = ModulationMode.CHORUS,
    val rateHz: Float = 1.2f,
    val depth: Float = 0.55f,
    val feedback: Float = 0.30f,
    val mix: Float = 0.45f
) : ExtendedFxConfig

// ==================== 5. AUTOFILTER ====================

enum class AutoFilterMode(val label: String) {
    LP_24("LP 24dB"), LP_12("LP 12dB"), BP("Bandpass"), HP("Highpass")
}

enum class FilterLfoWave(val label: String) {
    SINE("Sine"), TRIANGLE("Triangle"), SAW_DOWN("Saw"), PULSE("Pulse")
}

data class AutoFilterConfig(
    val cutoff: Float = 0.65f,
    val resonance: Float = 0.30f,
    val filterMode: AutoFilterMode = AutoFilterMode.LP_24,
    val drive: Float = 0.18f,
    val envOn: Boolean = true,
    val envCutoffMod: Float = 0.35f,
    val envAttackMs: Float = 10f,
    val envReleaseMs: Float = 120f,
    val lfoOn: Boolean = true,
    val lfoSync: Boolean = true,
    val lfoCutoffMod: Float = 0.25f,
    val lfoRateHz: Float = 1.5f,
    val lfoNoteGrid: DelayNoteGrid = DelayNoteGrid.N_1_8,
    val lfoWave: FilterLfoWave = FilterLfoWave.TRIANGLE,
    val drySignal: Float = 0.15f
) : ExtendedFxConfig

// ==================== 6. COMPACT AMP SIM (4 Models: Clean / Crunch / High-Gain / Bass) ====================

enum class CompactAmpModel(val label: String) {
    CLEAN("Clean"),
    CRUNCH("Crunch"),
    HIGH_GAIN("High-Gain"),
    BASS("Bass")
}

data class CompactAmpSimConfig(
    val model: CompactAmpModel = CompactAmpModel.CLEAN,
    val gain: Float = 0.50f,
    val bass: Float = 0.52f,
    val mid: Float = 0.50f,
    val treble: Float = 0.56f,
    val master: Float = 0.72f,
    val reverb: Float = 0.18f
) : ExtendedFxConfig

fun defaultExtendedConfigFor(type: EffectType): ExtendedFxConfig? = when (type) {
    EffectType.EQ_3BAND -> ChannelEqConfig()
    EffectType.COMPRESSOR -> ProCompressorConfig()
    EffectType.TAPE_DELAY -> TapeDelayConfig()
    EffectType.MODULATION -> ModulationFxConfig()
    EffectType.AUTO_FILTER -> AutoFilterConfig()
    EffectType.AMP_SIM -> CompactAmpSimConfig()
    else -> null
}
