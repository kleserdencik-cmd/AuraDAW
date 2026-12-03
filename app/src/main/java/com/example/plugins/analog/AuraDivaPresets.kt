package com.example.plugins.analog

import com.example.plugins.AuraPluginPreset
import com.example.plugins.analog.AuraDivaParams.hzToCutoffNorm
import kotlin.random.Random

enum class AuraDivaPresetCategory(val label: String) {
    CLASSICS("Классика"),
    NOIR_JAZZ("Нуар / Джаз"),
    MODERN("Современные"),
    BASS("Басы"),
    LEADS("Лиды"),
    PADS("Пэды")
}

data class AuraDivaPresetEntry(
    val preset: AuraPluginPreset,
    val primaryCategory: AuraDivaPresetCategory,
    val categories: Set<AuraDivaPresetCategory>,
    val subtitle: String
)

/**
 * 20 calibrated flagship virtual-analog presets for **AuraDiva**:
 * - 10 Vintage Classics (Minimoog, Juno-106, Prophet-5, OB-Xa, SH-101, MS-20, TB-303, CS-80, Solina, Formant)
 * - 10 Noir / Jazz / Modern Analog (Rainy Jazz, Neo-Soul, Stranger Rolling, Indie Warped, Midnight Dark, etc.)
 */
object AuraDivaPresets {

    private fun buildParams(overrides: Map<String, Float>): Map<String, Float> {
        val out = LinkedHashMap(AuraDivaParams.defaultParams())
        // Clean baseline so unspecified osc/fx stay off unless explicitly configured
        out[AuraDivaParams.OSC1_LEVEL] = 0.85f
        out[AuraDivaParams.OSC2_LEVEL] = 0f
        out[AuraDivaParams.OSC3_LEVEL] = 0f
        out[AuraDivaParams.SUB_LEVEL] = 0f
        out[AuraDivaParams.NOISE_LEVEL] = 0f
        out[AuraDivaParams.CHORUS_MODE] = DivaChorusMode.OFF.index.toFloat()
        out[AuraDivaParams.WARMTH] = 0.15f
        out[AuraDivaParams.DELAY_MIX] = 0f
        out[AuraDivaParams.LFO1_TARGET] = DivaLfoTarget.NONE.index.toFloat()
        out[AuraDivaParams.LFO1_AMT] = 0f
        out[AuraDivaParams.LFO1_DELAY] = 0f
        out[AuraDivaParams.LFO2_TARGET] = DivaLfoTarget.NONE.index.toFloat()
        out[AuraDivaParams.LFO2_AMT] = 0f
        out[AuraDivaParams.LFO2_DELAY] = 0f
        out[AuraDivaParams.FILTER_ENV_AMT] = 0f
        out[AuraDivaParams.FILTER_DRIVE] = 0.12f
        out[AuraDivaParams.GLIDE_MS] = 0f
        out[AuraDivaParams.VOICE_MODE] = DivaVoiceMode.POLY.index.toFloat()
        out[AuraDivaParams.MASTER_GAIN] = 0.85f
        out.putAll(overrides)
        return out
    }

    val entries: List<AuraDivaPresetEntry> = listOf(
        // ==================== 1..10: КЛАССИКА ====================
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_minimoog_funk_bass",
                name = "Minimoog Funk Bass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.LEGATO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 35f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_OCT to -1f,
                    AuraDivaParams.OSC1_LEVEL to 0.90f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_FINE to 6f,
                    AuraDivaParams.OSC2_LEVEL to 0.78f,
                    AuraDivaParams.OSC3_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC3_OCT to -2f,
                    AuraDivaParams.OSC3_LEVEL to 0.55f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(260f),
                    AuraDivaParams.RESONANCE to 0.25f,
                    AuraDivaParams.FILTER_DRIVE to 0.35f,
                    AuraDivaParams.FLT_A to 0.002f,
                    AuraDivaParams.FLT_D to 0.22f,
                    AuraDivaParams.FLT_S to 0.12f,
                    AuraDivaParams.FLT_R to 0.14f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.55f,
                    AuraDivaParams.AMP_A to 0.003f,
                    AuraDivaParams.AMP_D to 0.30f,
                    AuraDivaParams.AMP_S to 0.82f,
                    AuraDivaParams.AMP_R to 0.09f,
                    AuraDivaParams.VINTAGE to 0.25f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.OFF.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.25f,
                    AuraDivaParams.MASTER_GAIN to 0.90f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.BASS),
            subtitle = "Мощный фанк-бас Minimoog, Legato 35ms"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_juno106_lush_pad",
                name = "Juno-106 Lush Pad",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.75f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.45f,
                    AuraDivaParams.OSC2_LEVEL to 0.65f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SQUARE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.35f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.TRIANGLE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.55f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PWM.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.35f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(1100f),
                    AuraDivaParams.RESONANCE to 0.20f,
                    AuraDivaParams.JUNO_HPF to 1f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.18f,
                    AuraDivaParams.FLT_A to 0.40f,
                    AuraDivaParams.FLT_D to 1.20f,
                    AuraDivaParams.FLT_S to 0.65f,
                    AuraDivaParams.AMP_A to 0.45f,
                    AuraDivaParams.AMP_D to 0.80f,
                    AuraDivaParams.AMP_S to 0.85f,
                    AuraDivaParams.AMP_R to 1.60f,
                    AuraDivaParams.VINTAGE to 0.35f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.II.index.toFloat(),
                    AuraDivaParams.MASTER_GAIN to 0.78f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.PADS),
            subtitle = "Шелковистый пэд Roland Juno с Chorus II"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_prophet5_warm_brass",
                name = "Prophet-5 Warm Brass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.82f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_FINE to 9f,
                    AuraDivaParams.OSC2_LEVEL to 0.78f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(650f),
                    AuraDivaParams.RESONANCE to 0.22f,
                    AuraDivaParams.FILTER_DRIVE to 0.20f,
                    AuraDivaParams.FLT_A to 0.08f,
                    AuraDivaParams.FLT_D to 0.55f,
                    AuraDivaParams.FLT_S to 0.45f,
                    AuraDivaParams.FLT_R to 0.45f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.48f,
                    AuraDivaParams.AMP_A to 0.045f,
                    AuraDivaParams.AMP_D to 0.50f,
                    AuraDivaParams.AMP_S to 0.84f,
                    AuraDivaParams.AMP_R to 0.55f,
                    AuraDivaParams.VINTAGE to 0.45f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.25f,
                    AuraDivaParams.MASTER_GAIN to 0.80f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.PADS),
            subtitle = "Классический тёплый поли-брасс Prophet-5"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_obxa_jump_brass",
                name = "OB-Xa Jump Brass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.85f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_FINE to -7f,
                    AuraDivaParams.OSC2_LEVEL to 0.80f,
                    AuraDivaParams.OSC3_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC3_OCT to 1f,
                    AuraDivaParams.OSC3_LEVEL to 0.35f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.JUNO_SLOPE_12 to 1f,
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(2400f),
                    AuraDivaParams.RESONANCE to 0.18f,
                    AuraDivaParams.FILTER_DRIVE to 0.25f,
                    AuraDivaParams.FLT_A to 0.008f,
                    AuraDivaParams.FLT_D to 0.26f,
                    AuraDivaParams.FLT_S to 0.55f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.35f,
                    AuraDivaParams.AMP_A to 0.006f,
                    AuraDivaParams.AMP_D to 0.32f,
                    AuraDivaParams.AMP_S to 0.82f,
                    AuraDivaParams.AMP_R to 0.28f,
                    AuraDivaParams.VINTAGE to 0.35f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I_PLUS_II.index.toFloat(),
                    AuraDivaParams.MASTER_GAIN to 0.76f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.LEADS),
            subtitle = "Яркий 12dB стадионный брасс 80-х"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_sh101_rubber_lead",
                name = "SH-101 Rubber Lead",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.LEGATO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 55f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.82f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.42f,
                    AuraDivaParams.OSC2_LEVEL to 0.62f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SQUARE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.60f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(480f),
                    AuraDivaParams.RESONANCE to 0.52f,
                    AuraDivaParams.FILTER_DRIVE to 0.22f,
                    AuraDivaParams.FLT_A to 0.003f,
                    AuraDivaParams.FLT_D to 0.20f,
                    AuraDivaParams.FLT_S to 0.15f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.62f,
                    AuraDivaParams.AMP_A to 0.004f,
                    AuraDivaParams.AMP_D to 0.25f,
                    AuraDivaParams.AMP_S to 0.85f,
                    AuraDivaParams.AMP_R to 0.14f,
                    AuraDivaParams.VINTAGE to 0.20f,
                    AuraDivaParams.MASTER_GAIN to 0.86f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.LEADS),
            subtitle = "Упругий моно-лид Roland SH-101"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_ms20_dirty_screamer",
                name = "MS-20 Dirty Screamer",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.MONO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 40f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.88f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_SEMI to 7f,
                    AuraDivaParams.OSC2_PW to 0.35f,
                    AuraDivaParams.OSC2_LEVEL to 0.45f,
                    AuraDivaParams.NOISE_TYPE to DivaNoiseType.WHITE.index.toFloat(),
                    AuraDivaParams.NOISE_LEVEL to 0.12f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MS20_KORG35.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(720f),
                    AuraDivaParams.RESONANCE to 0.72f,
                    AuraDivaParams.FILTER_DRIVE to 0.65f,
                    AuraDivaParams.FLT_A to 0.004f,
                    AuraDivaParams.FLT_D to 0.30f,
                    AuraDivaParams.FLT_S to 0.35f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.45f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 6.0f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.02f,
                    AuraDivaParams.AMP_A to 0.005f,
                    AuraDivaParams.AMP_S to 0.88f,
                    AuraDivaParams.AMP_R to 0.16f,
                    AuraDivaParams.VINTAGE to 0.40f,
                    AuraDivaParams.WARMTH to 0.55f,
                    AuraDivaParams.MASTER_GAIN to 0.80f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.LEADS),
            subtitle = "Диодный рык Korg-35 + квинтовый Osc2"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_tb303_acid_line",
                name = "TB-303 Acid Line",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.LEGATO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 65f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_OCT to -1f,
                    AuraDivaParams.OSC1_LEVEL to 0.95f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.TB303_DIODE.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(250f),
                    AuraDivaParams.RESONANCE to 0.76f,
                    AuraDivaParams.FILTER_DRIVE to 0.55f,
                    AuraDivaParams.FLT_A to 0.002f,
                    AuraDivaParams.FLT_D to 0.17f,
                    AuraDivaParams.FLT_S to 0.04f,
                    AuraDivaParams.FLT_R to 0.12f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.78f,
                    AuraDivaParams.AMP_A to 0.002f,
                    AuraDivaParams.AMP_D to 0.28f,
                    AuraDivaParams.AMP_S to 0.72f,
                    AuraDivaParams.AMP_R to 0.08f,
                    AuraDivaParams.VINTAGE to 0.20f,
                    AuraDivaParams.WARMTH to 0.30f,
                    AuraDivaParams.MASTER_GAIN to 0.88f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.BASS),
            subtitle = "Классический кислотный сквелч TB-303"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_cs80_vangelis_brass",
                name = "CS-80 Vangelis Brass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.80f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_FINE to 11f,
                    AuraDivaParams.OSC2_LEVEL to 0.76f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SINE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.42f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(580f),
                    AuraDivaParams.RESONANCE to 0.28f,
                    AuraDivaParams.FILTER_DRIVE to 0.22f,
                    AuraDivaParams.FLT_A to 0.55f,
                    AuraDivaParams.FLT_D to 1.60f,
                    AuraDivaParams.FLT_S to 0.55f,
                    AuraDivaParams.FLT_R to 1.50f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.52f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.40f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.02f,
                    AuraDivaParams.AMP_A to 0.35f,
                    AuraDivaParams.AMP_D to 1.10f,
                    AuraDivaParams.AMP_S to 0.86f,
                    AuraDivaParams.AMP_R to 1.90f,
                    AuraDivaParams.VINTAGE to 0.55f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.II.index.toFloat(),
                    AuraDivaParams.DELAY_MIX to 0.35f,
                    AuraDivaParams.DELAY_FEEDBACK to 0.40f,
                    AuraDivaParams.WARMTH to 0.30f,
                    AuraDivaParams.MASTER_GAIN to 0.76f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.PADS, AuraDivaPresetCategory.NOIR_JAZZ),
            subtitle = "Кинематографичный брасс в духе Blade Runner"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_solina_vintage_strings",
                name = "Solina Vintage Strings",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.70f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.35f,
                    AuraDivaParams.OSC2_LEVEL to 0.55f,
                    AuraDivaParams.OSC3_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC3_OCT to 1f,
                    AuraDivaParams.OSC3_LEVEL to 0.35f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.TRIANGLE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.80f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PWM.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.40f,
                    AuraDivaParams.LFO2_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO2_RATE to 5.2f,
                    AuraDivaParams.LFO2_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO2_AMT to 0.015f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(2200f),
                    AuraDivaParams.RESONANCE to 0.14f,
                    AuraDivaParams.JUNO_HPF to 2f,
                    AuraDivaParams.AMP_A to 0.40f,
                    AuraDivaParams.AMP_D to 0.80f,
                    AuraDivaParams.AMP_S to 0.88f,
                    AuraDivaParams.AMP_R to 1.40f,
                    AuraDivaParams.VINTAGE to 0.40f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I_PLUS_II.index.toFloat(),
                    AuraDivaParams.MASTER_GAIN to 0.74f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.PADS),
            subtitle = "Винтажный ансамбль струнных с Chorus I+II"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_formant_choir_pad",
                name = "Formant Choir Pad",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.82f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_FINE to 5f,
                    AuraDivaParams.OSC2_LEVEL to 0.50f,
                    AuraDivaParams.NOISE_TYPE to DivaNoiseType.PINK.index.toFloat(),
                    AuraDivaParams.NOISE_LEVEL to 0.08f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.FORMANT.index.toFloat(),
                    AuraDivaParams.CUTOFF to 0.35f,
                    AuraDivaParams.RESONANCE to 0.45f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.22f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.CUTOFF.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.42f,
                    AuraDivaParams.AMP_A to 0.60f,
                    AuraDivaParams.AMP_D to 1.0f,
                    AuraDivaParams.AMP_S to 0.86f,
                    AuraDivaParams.AMP_R to 1.80f,
                    AuraDivaParams.VINTAGE to 0.35f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.II.index.toFloat(),
                    AuraDivaParams.DELAY_MIX to 0.22f,
                    AuraDivaParams.MASTER_GAIN to 0.82f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.CLASSICS,
            categories = setOf(AuraDivaPresetCategory.CLASSICS, AuraDivaPresetCategory.PADS),
            subtitle = "Поющий формантный хор (морфинг A→U)"
        ),

        // ==================== 11..20: НУАР / ДЖАЗ / СОВРЕМЕННЫЕ ====================
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_noir_rainy_jazz_pad",
                name = "Noir Rainy Jazz Pad",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.82f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.30f,
                    AuraDivaParams.OSC2_LEVEL to 0.50f,
                    AuraDivaParams.NOISE_TYPE to DivaNoiseType.PINK.index.toFloat(),
                    AuraDivaParams.NOISE_LEVEL to 0.14f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(820f),
                    AuraDivaParams.RESONANCE to 0.18f,
                    AuraDivaParams.FILTER_DRIVE to 0.20f,
                    AuraDivaParams.VINTAGE to 0.65f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.30f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.035f,
                    AuraDivaParams.AMP_A to 0.50f,
                    AuraDivaParams.AMP_D to 1.0f,
                    AuraDivaParams.AMP_S to 0.82f,
                    AuraDivaParams.AMP_R to 2.00f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I.index.toFloat(),
                    AuraDivaParams.DELAY_MIX to 0.30f,
                    AuraDivaParams.DELAY_FEEDBACK to 0.38f,
                    AuraDivaParams.WARMTH to 0.35f,
                    AuraDivaParams.MASTER_GAIN to 0.82f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.NOIR_JAZZ,
            categories = setOf(AuraDivaPresetCategory.NOIR_JAZZ, AuraDivaPresetCategory.PADS),
            subtitle = "Ночной дождливый джаз-пэд с винтажным дрейфом"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_neosoul_cream_chords",
                name = "Neo-Soul Cream Chords",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 45f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.86f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_LEVEL to 0.45f,
                    AuraDivaParams.OSC3_WAVE to DivaOscWave.SINE.index.toFloat(),
                    AuraDivaParams.OSC3_OCT to 1f,
                    AuraDivaParams.OSC3_LEVEL to 0.25f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(950f),
                    AuraDivaParams.RESONANCE to 0.26f,
                    AuraDivaParams.FILTER_DRIVE to 0.18f,
                    AuraDivaParams.FLT_A to 0.03f,
                    AuraDivaParams.FLT_D to 0.45f,
                    AuraDivaParams.FLT_S to 0.25f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.40f,
                    AuraDivaParams.AMP_A to 0.02f,
                    AuraDivaParams.AMP_D to 0.65f,
                    AuraDivaParams.AMP_S to 0.72f,
                    AuraDivaParams.AMP_R to 0.65f,
                    AuraDivaParams.VINTAGE to 0.50f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.35f,
                    AuraDivaParams.MASTER_GAIN to 0.82f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.NOIR_JAZZ,
            categories = setOf(AuraDivaPresetCategory.NOIR_JAZZ, AuraDivaPresetCategory.PADS),
            subtitle = "Сливочные нео-соул аккорды с мягким глайдом"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_stranger_rolling_bass",
                name = "Stranger Rolling Bass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.MONO.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_OCT to -1f,
                    AuraDivaParams.OSC1_LEVEL to 0.85f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_FINE to 10f,
                    AuraDivaParams.OSC2_LEVEL to 0.75f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SQUARE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.55f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(340f),
                    AuraDivaParams.RESONANCE to 0.28f,
                    AuraDivaParams.FILTER_DRIVE to 0.35f,
                    AuraDivaParams.FLT_A to 0.002f,
                    AuraDivaParams.FLT_D to 0.18f,
                    AuraDivaParams.FLT_S to 0.08f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.58f,
                    AuraDivaParams.AMP_A to 0.002f,
                    AuraDivaParams.AMP_D to 0.22f,
                    AuraDivaParams.AMP_S to 0.70f,
                    AuraDivaParams.AMP_R to 0.12f,
                    AuraDivaParams.VINTAGE to 0.30f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.25f,
                    AuraDivaParams.MASTER_GAIN to 0.86f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.BASS),
            subtitle = "Синтвейв-бас для 16-х арпеджио"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_indie_warped_keys",
                name = "Indie Warped Keys",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.85f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.40f,
                    AuraDivaParams.OSC2_LEVEL to 0.35f,
                    AuraDivaParams.NOISE_TYPE to DivaNoiseType.PINK.index.toFloat(),
                    AuraDivaParams.NOISE_LEVEL to 0.12f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(1350f),
                    AuraDivaParams.RESONANCE to 0.15f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.75f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.055f,
                    AuraDivaParams.VINTAGE to 0.70f,
                    AuraDivaParams.AMP_A to 0.01f,
                    AuraDivaParams.AMP_D to 0.75f,
                    AuraDivaParams.AMP_S to 0.25f,
                    AuraDivaParams.AMP_R to 0.65f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.II.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.30f,
                    AuraDivaParams.MASTER_GAIN to 0.82f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.NOIR_JAZZ,
            categories = setOf(AuraDivaPresetCategory.NOIR_JAZZ, AuraDivaPresetCategory.MODERN),
            subtitle = "Инди-клавиши с кассетным плаванием строя"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_midnight_dark_bass",
                name = "Midnight Dark Bass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.UNISON.index.toFloat(),
                    AuraDivaParams.UNISON_VOICES to 3f,
                    AuraDivaParams.UNISON_DETUNE to 0.26f,
                    AuraDivaParams.GLIDE_MS to 95f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_OCT to -1f,
                    AuraDivaParams.OSC1_LEVEL to 0.82f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_PW to 0.38f,
                    AuraDivaParams.OSC2_LEVEL to 0.65f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SINE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.75f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(290f),
                    AuraDivaParams.RESONANCE to 0.30f,
                    AuraDivaParams.FILTER_DRIVE to 0.55f,
                    AuraDivaParams.FLT_A to 0.02f,
                    AuraDivaParams.FLT_D to 0.45f,
                    AuraDivaParams.FLT_S to 0.30f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.42f,
                    AuraDivaParams.AMP_A to 0.01f,
                    AuraDivaParams.AMP_D to 0.50f,
                    AuraDivaParams.AMP_S to 0.88f,
                    AuraDivaParams.AMP_R to 0.22f,
                    AuraDivaParams.VINTAGE to 0.30f,
                    AuraDivaParams.WARMTH to 0.50f,
                    AuraDivaParams.MASTER_GAIN to 0.84f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.NOIR_JAZZ, AuraDivaPresetCategory.BASS),
            subtitle = "Тёмный унисон-бас с глубоким глайдом 95ms"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_emotional_house_chords",
                name = "Emotional House Chords",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.80f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC2_FINE to 8f,
                    AuraDivaParams.OSC2_LEVEL to 0.65f,
                    AuraDivaParams.SUB_WAVE to DivaSubWave.SINE.index.toFloat(),
                    AuraDivaParams.SUB_OCT to -1f,
                    AuraDivaParams.SUB_LEVEL to 0.40f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(900f),
                    AuraDivaParams.RESONANCE to 0.16f,
                    AuraDivaParams.FLT_A to 0.04f,
                    AuraDivaParams.FLT_D to 0.65f,
                    AuraDivaParams.FLT_S to 0.35f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.45f,
                    AuraDivaParams.AMP_A to 0.018f,
                    AuraDivaParams.AMP_D to 0.70f,
                    AuraDivaParams.AMP_S to 0.65f,
                    AuraDivaParams.AMP_R to 0.75f,
                    AuraDivaParams.VINTAGE to 0.45f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.I_PLUS_II.index.toFloat(),
                    AuraDivaParams.DELAY_MIX to 0.28f,
                    AuraDivaParams.DELAY_FEEDBACK to 0.38f,
                    AuraDivaParams.MASTER_GAIN to 0.78f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.PADS),
            subtitle = "Глубокие мелодик-хаус аккорды с Chorus I+II"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_melodic_techno_lead",
                name = "Melodic Techno Lead",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.UNISON.index.toFloat(),
                    AuraDivaParams.UNISON_VOICES to 4f,
                    AuraDivaParams.UNISON_DETUNE to 0.32f,
                    AuraDivaParams.GLIDE_MS to 45f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.85f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to 1f,
                    AuraDivaParams.OSC2_FINE to -6f,
                    AuraDivaParams.OSC2_LEVEL to 0.45f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(620f),
                    AuraDivaParams.RESONANCE to 0.38f,
                    AuraDivaParams.FILTER_DRIVE to 0.40f,
                    AuraDivaParams.FLT_A to 0.01f,
                    AuraDivaParams.FLT_D to 0.35f,
                    AuraDivaParams.FLT_S to 0.30f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.55f,
                    AuraDivaParams.AMP_A to 0.008f,
                    AuraDivaParams.AMP_D to 0.40f,
                    AuraDivaParams.AMP_S to 0.82f,
                    AuraDivaParams.AMP_R to 0.35f,
                    AuraDivaParams.VINTAGE to 0.28f,
                    AuraDivaParams.DELAY_MIX to 0.35f,
                    AuraDivaParams.DELAY_FEEDBACK to 0.42f,
                    AuraDivaParams.WARMTH to 0.30f,
                    AuraDivaParams.MASTER_GAIN to 0.80f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.LEADS),
            subtitle = "Унисон 4 голоса Afterlife / Melodic Techno"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_psych_juno_keys",
                name = "Psych Juno Keys",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.POLY.index.toFloat(),
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_LEVEL to 0.78f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_PW to 0.36f,
                    AuraDivaParams.OSC2_LEVEL to 0.62f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.JUNO_OTA.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(1650f),
                    AuraDivaParams.RESONANCE to 0.42f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 0.35f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.CUTOFF.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.38f,
                    AuraDivaParams.AMP_A to 0.012f,
                    AuraDivaParams.AMP_D to 0.65f,
                    AuraDivaParams.AMP_S to 0.58f,
                    AuraDivaParams.AMP_R to 0.55f,
                    AuraDivaParams.VINTAGE to 0.55f,
                    AuraDivaParams.CHORUS_MODE to DivaChorusMode.II.index.toFloat(),
                    AuraDivaParams.WARMTH to 0.35f,
                    AuraDivaParams.MASTER_GAIN to 0.78f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.NOIR_JAZZ),
            subtitle = "Психоделические клавиши Tame Impala / Juno"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_noir_midnight_solo",
                name = "Noir Midnight Solo",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.LEGATO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 65f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC1_PW to 0.35f,
                    AuraDivaParams.OSC1_LEVEL to 0.86f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.TRIANGLE.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_LEVEL to 0.40f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.MOOG_LADDER.index.toFloat(),
                    AuraDivaParams.CUTOFF to hzToCutoffNorm(1400f),
                    AuraDivaParams.RESONANCE to 0.28f,
                    AuraDivaParams.FILTER_DRIVE to 0.25f,
                    AuraDivaParams.FLT_A to 0.04f,
                    AuraDivaParams.FLT_D to 0.50f,
                    AuraDivaParams.FLT_S to 0.45f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.25f,
                    AuraDivaParams.LFO1_SHAPE to DivaLfoShape.SINE.index.toFloat(),
                    AuraDivaParams.LFO1_RATE to 5.3f,
                    AuraDivaParams.LFO1_DELAY to 0.45f,
                    AuraDivaParams.LFO1_TARGET to DivaLfoTarget.PITCH.index.toFloat(),
                    AuraDivaParams.LFO1_AMT to 0.038f,
                    AuraDivaParams.AMP_A to 0.025f,
                    AuraDivaParams.AMP_D to 0.40f,
                    AuraDivaParams.AMP_S to 0.85f,
                    AuraDivaParams.AMP_R to 0.45f,
                    AuraDivaParams.VINTAGE to 0.45f,
                    AuraDivaParams.DELAY_MIX to 0.30f,
                    AuraDivaParams.DELAY_FEEDBACK to 0.38f,
                    AuraDivaParams.WARMTH to 0.28f,
                    AuraDivaParams.MASTER_GAIN to 0.84f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.NOIR_JAZZ,
            categories = setOf(AuraDivaPresetCategory.NOIR_JAZZ, AuraDivaPresetCategory.LEADS),
            subtitle = "Выразительный соло-лид с отложенным вибрато"
        ),
        AuraDivaPresetEntry(
            preset = AuraPluginPreset(
                id = "diva_robot_formant_bass",
                name = "Robot Formant Bass",
                params = buildParams(mapOf(
                    AuraDivaParams.VOICE_MODE to DivaVoiceMode.LEGATO.index.toFloat(),
                    AuraDivaParams.GLIDE_MS to 40f,
                    AuraDivaParams.OSC1_WAVE to DivaOscWave.SAW.index.toFloat(),
                    AuraDivaParams.OSC1_OCT to -1f,
                    AuraDivaParams.OSC1_LEVEL to 0.90f,
                    AuraDivaParams.OSC2_WAVE to DivaOscWave.PULSE.index.toFloat(),
                    AuraDivaParams.OSC2_OCT to -1f,
                    AuraDivaParams.OSC2_PW to 0.40f,
                    AuraDivaParams.OSC2_LEVEL to 0.60f,
                    AuraDivaParams.FILTER_MODEL to DivaFilterModel.FORMANT.index.toFloat(),
                    AuraDivaParams.CUTOFF to 0.25f,
                    AuraDivaParams.RESONANCE to 0.55f,
                    AuraDivaParams.FILTER_DRIVE to 0.45f,
                    AuraDivaParams.FLT_A to 0.005f,
                    AuraDivaParams.FLT_D to 0.28f,
                    AuraDivaParams.FLT_S to 0.15f,
                    AuraDivaParams.FILTER_ENV_AMT to 0.55f,
                    AuraDivaParams.AMP_A to 0.004f,
                    AuraDivaParams.AMP_D to 0.30f,
                    AuraDivaParams.AMP_S to 0.82f,
                    AuraDivaParams.AMP_R to 0.14f,
                    AuraDivaParams.VINTAGE to 0.25f,
                    AuraDivaParams.WARMTH to 0.45f,
                    AuraDivaParams.MASTER_GAIN to 0.86f
                ))
            ),
            primaryCategory = AuraDivaPresetCategory.MODERN,
            categories = setOf(AuraDivaPresetCategory.MODERN, AuraDivaPresetCategory.BASS),
            subtitle = "Говорящий формантный бас (A→E→I→O→U)"
        )
    )

    val allPresets: List<AuraPluginPreset> = entries.map { it.preset }

    fun byCategory(category: AuraDivaPresetCategory?): List<AuraDivaPresetEntry> =
        if (category == null) entries else entries.filter { category in it.categories }

    fun entryOf(presetId: String?): AuraDivaPresetEntry? =
        entries.firstOrNull { it.preset.id == presetId }

    /**
     * Tasteful analog mutation for the 🎲 Mutate button: gently shifts filter, PWM, detune,
     * vintage warmth, chorus/delay, and envelope decay while staying musical and playable.
     */
    fun mutateAnalogParams(current: Map<String, Float>, rng: Random = Random.Default): Map<String, Float> {
        val next = LinkedHashMap(AuraDivaParams.defaultParams())
        next.putAll(current)
        fun nudge(key: String, delta: Float, min: Float, max: Float) {
            val v = next[key] ?: AuraDivaParams.defaultParams()[key] ?: 0f
            next[key] = (v + (rng.nextFloat() * 2f - 1f) * delta).coerceIn(min, max)
        }
        nudge(AuraDivaParams.CUTOFF, 0.14f, 0.12f, 0.92f)
        nudge(AuraDivaParams.RESONANCE, 0.15f, 0.05f, 0.78f)
        nudge(AuraDivaParams.FILTER_DRIVE, 0.18f, 0.0f, 0.75f)
        nudge(AuraDivaParams.FILTER_ENV_AMT, 0.22f, -0.4f, 0.85f)
        nudge(AuraDivaParams.OSC2_FINE, 10f, -24f, 24f)
        nudge(AuraDivaParams.OSC1_PW, 0.15f, 0.15f, 0.85f)
        nudge(AuraDivaParams.OSC2_PW, 0.15f, 0.15f, 0.85f)
        nudge(AuraDivaParams.VINTAGE, 0.20f, 0.10f, 0.80f)
        nudge(AuraDivaParams.WARMTH, 0.18f, 0.08f, 0.65f)
        nudge(AuraDivaParams.FLT_D, 0.18f, 0.05f, 1.8f)
        nudge(AuraDivaParams.DELAY_MIX, 0.12f, 0.0f, 0.45f)
        if (rng.nextFloat() < 0.35f) {
            next[AuraDivaParams.FILTER_MODEL] = rng.nextInt(0, DivaFilterModel.entries.size).toFloat()
        }
        if (rng.nextFloat() < 0.35f) {
            next[AuraDivaParams.CHORUS_MODE] = rng.nextInt(0, DivaChorusMode.entries.size).toFloat()
        }
        return next
    }
}
