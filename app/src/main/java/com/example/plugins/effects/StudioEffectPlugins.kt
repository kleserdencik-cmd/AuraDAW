package com.example.plugins.effects

import com.example.audio.ExtendedFxConfig
import com.example.audio.InsertFxSpec
import com.example.audio.StereoEffectProcessor
import com.example.audio.createEffectProcessor
import com.example.data.EffectType
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec

/**
 * Curated "Golden Ten + Noise Gate" built-in studio effects exposed as modular
 * [AuraEffectPlugin] cartridges for [com.example.plugins.AuraPluginRegistry].
 */
object StudioEffectPlugins {

    fun pluginIdForEffectType(type: EffectType): String = when (type) {
        EffectType.EQ_3BAND -> AuraPluginIds.CHANNEL_EQ
        EffectType.COMPRESSOR -> AuraPluginIds.COMPRESSOR
        EffectType.LIMITER -> AuraPluginIds.LIMITER
        EffectType.NOISE_GATE -> AuraPluginIds.NOISE_GATE
        EffectType.REVERB -> AuraPluginIds.STUDIO_REVERB
        EffectType.TAPE_DELAY -> AuraPluginIds.TAPE_DELAY
        EffectType.CHROMA_GLOW -> AuraPluginIds.CHROMA_GLOW
        EffectType.BITCRUSHER -> AuraPluginIds.BITCRUSHER
        EffectType.MODULATION -> AuraPluginIds.MODULATION_FX
        EffectType.AUTO_FILTER -> AuraPluginIds.AUTO_FILTER
        EffectType.AMP_SIM -> AuraPluginIds.AMP_SIM
    }

    fun effectTypeForPluginId(pluginId: String): EffectType = when (pluginId) {
        AuraPluginIds.CHANNEL_EQ -> EffectType.EQ_3BAND
        AuraPluginIds.COMPRESSOR -> EffectType.COMPRESSOR
        AuraPluginIds.LIMITER -> EffectType.LIMITER
        AuraPluginIds.NOISE_GATE -> EffectType.NOISE_GATE
        AuraPluginIds.STUDIO_REVERB -> EffectType.REVERB
        AuraPluginIds.TAPE_DELAY -> EffectType.TAPE_DELAY
        AuraPluginIds.CHROMA_GLOW -> EffectType.CHROMA_GLOW
        AuraPluginIds.BITCRUSHER -> EffectType.BITCRUSHER
        AuraPluginIds.MODULATION_FX -> EffectType.MODULATION
        AuraPluginIds.AUTO_FILTER -> EffectType.AUTO_FILTER
        AuraPluginIds.AMP_SIM -> EffectType.AMP_SIM
        else -> EffectType.fromName(pluginId)
    }

    val allEffectPlugins: List<AuraEffectPlugin> = listOf(
        // 1. Channel EQ (8-band graphical EQ + FFT analyzer)
        StudioEffectCartridge(
            effectType = EffectType.EQ_3BAND,
            p1Id = "low", p2Id = "mid", p3Id = "high",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.CHANNEL_EQ,
                name = "Channel EQ",
                shortDescription = "Графический 8-полосный эквалайзер с FFT-анализатором",
                kind = PluginKind.EFFECT,
                category = PluginCategory.EQ,
                badge = "EQ",
                accentColor = 0xFF38BDF8,
                parameters = listOf(
                    PluginParamSpec("low", "Low", 0f, 1f, 0.50f, formatter = { "${((it - 0.5f) * 24f).toInt()} dB" }),
                    PluginParamSpec("mid", "Mid", 0f, 1f, 0.50f, formatter = { "${((it - 0.5f) * 24f).toInt()} dB" }),
                    PluginParamSpec("high", "High", 0f, 1f, 0.50f, formatter = { "${((it - 0.5f) * 24f).toInt()} dB" })
                ),
                quickTileParamIds = listOf("low", "mid", "high"),
                presets = listOf(
                    AuraPluginPreset("eq_air", "Air & Presence", mapOf("low" to 0.48f, "mid" to 0.54f, "high" to 0.72f)),
                    AuraPluginPreset("eq_warm", "Warm Low Shelf", mapOf("low" to 0.70f, "mid" to 0.48f, "high" to 0.45f)),
                    AuraPluginPreset("eq_lofi", "Telephone Lo-Fi", mapOf("low" to 0.15f, "mid" to 0.78f, "high" to 0.20f))
                )
            )
        ),
        // 2. Compressor (Clean / FET / Opto + Sidechain)
        StudioEffectCartridge(
            effectType = EffectType.COMPRESSOR,
            p1Id = "threshold", p2Id = "ratio", p3Id = "makeup",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.COMPRESSOR,
                name = "Compressor",
                shortDescription = "Студийный компрессор Clean / FET / Opto с Sidechain",
                kind = PluginKind.EFFECT,
                category = PluginCategory.DYNAMICS,
                badge = "DYN",
                accentColor = 0xFFF59E0B,
                parameters = listOf(
                    PluginParamSpec("threshold", "Thresh", 0f, 1f, 0.55f, formatter = { "${(-36f + it * 34f).toInt()} dB" }),
                    PluginParamSpec("ratio", "Ratio", 0f, 1f, 0.45f, formatter = { String.format(java.util.Locale.US, "%.1f:1", 1f + it * 11f) }),
                    PluginParamSpec("makeup", "Makeup", 0f, 1f, 0.35f, formatter = { "+${(it * 18f).toInt()} dB" })
                ),
                quickTileParamIds = listOf("threshold", "ratio", "makeup"),
                presets = listOf(
                    AuraPluginPreset("cmp_vocal", "Vocal Leveler", mapOf("threshold" to 0.45f, "ratio" to 0.38f, "makeup" to 0.52f)),
                    AuraPluginPreset("cmp_drums", "Drum Bus Punch", mapOf("threshold" to 0.35f, "ratio" to 0.62f, "makeup" to 0.65f)),
                    AuraPluginPreset("cmp_glue", "Master Glue", mapOf("threshold" to 0.58f, "ratio" to 0.25f, "makeup" to 0.48f))
                )
            )
        ),
        // 3. Limiter
        StudioEffectCartridge(
            effectType = EffectType.LIMITER,
            p1Id = "gain", p2Id = "ceiling", p3Id = "release",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.LIMITER,
                name = "Limiter",
                shortDescription = "Канальный и мастер-лимитер с контролем потолка",
                kind = PluginKind.EFFECT,
                category = PluginCategory.MASTERING,
                badge = "MASTER",
                accentColor = 0xFFA855F7,
                parameters = listOf(
                    PluginParamSpec("gain", "Gain", 0f, 1f, 0.30f, "%"),
                    PluginParamSpec("ceiling", "Ceiling", 0f, 1f, 0.95f, "%"),
                    PluginParamSpec("release", "Release", 0f, 1f, 0.35f, "%")
                ),
                quickTileParamIds = listOf("gain", "ceiling", "release"),
                presets = listOf(
                    AuraPluginPreset("lim_trans", "Transparent Brickwall", mapOf("gain" to 0.30f, "ceiling" to 0.92f, "release" to 0.45f)),
                    AuraPluginPreset("lim_loud", "Loud Master Push", mapOf("gain" to 0.58f, "ceiling" to 0.96f, "release" to 0.35f)),
                    AuraPluginPreset("lim_soft", "Soft Peak Catch", mapOf("gain" to 0.22f, "ceiling" to 0.85f, "release" to 0.60f))
                )
            )
        ),
        // 4. Studio Reverb
        StudioEffectCartridge(
            effectType = EffectType.REVERB,
            p1Id = "room", p2Id = "damp", p3Id = "mix",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.STUDIO_REVERB,
                name = "Studio Reverb",
                shortDescription = "Пространственный стерео-ревербератор (Room / Hall)",
                kind = PluginKind.EFFECT,
                category = PluginCategory.SPACE,
                badge = "SPACE",
                accentColor = 0xFF6366F1,
                parameters = listOf(
                    PluginParamSpec("room", "Room", 0f, 1f, 0.62f, "%"),
                    PluginParamSpec("damp", "Damp", 0f, 1f, 0.45f, "%"),
                    PluginParamSpec("mix", "Mix", 0f, 1f, 0.26f, "%")
                ),
                quickTileParamIds = listOf("room", "damp", "mix"),
                presets = listOf(
                    AuraPluginPreset("rev_room", "Warm Studio Room", mapOf("room" to 0.35f, "damp" to 0.55f, "mix" to 0.22f)),
                    AuraPluginPreset("rev_hall", "Concert Hall", mapOf("room" to 0.78f, "damp" to 0.42f, "mix" to 0.36f)),
                    AuraPluginPreset("rev_cath", "Shimmer Cathedral", mapOf("room" to 0.92f, "damp" to 0.25f, "mix" to 0.48f))
                )
            )
        ),
        // 5. Stereo / Tape Delay
        StudioEffectCartridge(
            effectType = EffectType.TAPE_DELAY,
            p1Id = "time", p2Id = "feedback", p3Id = "wet",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.TAPE_DELAY,
                name = "Stereo / Tape Delay",
                shortDescription = "Стерео и ленточный дилей с Beat Sync, Ping-Pong и Flutter",
                kind = PluginKind.EFFECT,
                category = PluginCategory.SPACE,
                badge = "SPACE",
                accentColor = 0xFF06B6D4,
                parameters = listOf(
                    PluginParamSpec("time", "Time", 0f, 1f, 0.42f, "%"),
                    PluginParamSpec("feedback", "Feedback", 0f, 1f, 0.48f, "%"),
                    PluginParamSpec("wet", "Wet", 0f, 1f, 0.32f, "%")
                ),
                quickTileParamIds = listOf("time", "feedback", "wet"),
                presets = listOf(
                    AuraPluginPreset("dly_pp", "Warm 1/8d Ping-Pong", mapOf("time" to 0.42f, "feedback" to 0.52f, "wet" to 0.34f)),
                    AuraPluginPreset("dly_slap", "Lo-Fi Flutter Slap", mapOf("time" to 0.22f, "feedback" to 0.30f, "wet" to 0.28f)),
                    AuraPluginPreset("dly_space", "Space Tape Dub", mapOf("time" to 0.62f, "feedback" to 0.80f, "wet" to 0.45f))
                )
            )
        ),
        // 6. ChromaGlow / Overdrive
        StudioEffectCartridge(
            effectType = EffectType.CHROMA_GLOW,
            p1Id = "mode", p2Id = "drive", p3Id = "mix",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.CHROMA_GLOW,
                name = "ChromaGlow / Overdrive",
                shortDescription = "Аналоговый сатуратор с режимами Tube / Tape / Drive",
                kind = PluginKind.EFFECT,
                category = PluginCategory.SATURATION_LOFI,
                badge = "LOFI",
                accentColor = 0xFFF97316,
                parameters = listOf(
                    PluginParamSpec("mode", "Mode", 0f, 1f, 0.0f, valueLabels = listOf("Tube", "Tape", "Drive")),
                    PluginParamSpec("drive", "Drive", 0f, 1f, 0.45f, "%"),
                    PluginParamSpec("mix", "Mix", 0f, 1f, 0.65f, "%")
                ),
                quickTileParamIds = listOf("mode", "drive", "mix"),
                presets = listOf(
                    AuraPluginPreset("glow_tube", "Warm Tube Saturation", mapOf("mode" to 0.0f, "drive" to 0.48f, "mix" to 0.65f)),
                    AuraPluginPreset("glow_tape", "Magnetic Tape Glue", mapOf("mode" to 0.5f, "drive" to 0.52f, "mix" to 0.70f)),
                    AuraPluginPreset("glow_drive", "Punchy Analog Drive", mapOf("mode" to 1.0f, "drive" to 0.68f, "mix" to 0.78f))
                )
            )
        ),
        // 7. Bitcrusher
        StudioEffectCartridge(
            effectType = EffectType.BITCRUSHER,
            p1Id = "bits", p2Id = "downsample", p3Id = "mix",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.BITCRUSHER,
                name = "Bitcrusher",
                shortDescription = "Лоу-фай снижение разрядности и частоты дискретизации",
                kind = PluginKind.EFFECT,
                category = PluginCategory.SATURATION_LOFI,
                badge = "LOFI",
                accentColor = 0xFFEC4899,
                parameters = listOf(
                    PluginParamSpec("bits", "Bits", 0f, 1f, 0.35f, "%"),
                    PluginParamSpec("downsample", "Downsmp", 0f, 1f, 0.25f, "%"),
                    PluginParamSpec("mix", "Mix", 0f, 1f, 0.50f, "%")
                ),
                quickTileParamIds = listOf("bits", "downsample", "mix"),
                presets = listOf(
                    AuraPluginPreset("crush_12bit", "12-Bit Vintage Sampler", mapOf("bits" to 0.68f, "downsample" to 0.75f, "mix" to 0.50f)),
                    AuraPluginPreset("crush_8bit", "8-Bit Chiptune Crunch", mapOf("bits" to 0.38f, "downsample" to 0.42f, "mix" to 0.75f)),
                    AuraPluginPreset("crush_grit", "Subtle Lo-Fi Grit", mapOf("bits" to 0.82f, "downsample" to 0.85f, "mix" to 0.32f))
                )
            )
        ),
        // 8. Modulation FX
        StudioEffectCartridge(
            effectType = EffectType.MODULATION,
            p1Id = "rate", p2Id = "depth", p3Id = "mix",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.MODULATION_FX,
                name = "Modulation FX",
                shortDescription = "Универсальный модуль Chorus / Flanger / Phaser / Tremolo",
                kind = PluginKind.EFFECT,
                category = PluginCategory.MODULATION,
                badge = "MOD",
                accentColor = 0xFF10B981,
                parameters = listOf(
                    PluginParamSpec("rate", "Rate", 0f, 1f, 0.32f, "%"),
                    PluginParamSpec("depth", "Depth", 0f, 1f, 0.55f, "%"),
                    PluginParamSpec("mix", "Mix", 0f, 1f, 0.45f, "%")
                ),
                quickTileParamIds = listOf("rate", "depth", "mix"),
                presets = listOf(
                    AuraPluginPreset("mod_chorus", "Vintage Stereo Chorus", mapOf("rate" to 0.30f, "depth" to 0.60f, "mix" to 0.45f)),
                    AuraPluginPreset("mod_flanger", "Jet Flanger Sweep", mapOf("rate" to 0.22f, "depth" to 0.75f, "mix" to 0.55f)),
                    AuraPluginPreset("mod_phaser", "Classic 4-Stage Phaser", mapOf("rate" to 0.36f, "depth" to 0.68f, "mix" to 0.50f))
                )
            )
        ),
        // 9. AutoFilter
        StudioEffectCartridge(
            effectType = EffectType.AUTO_FILTER,
            p1Id = "cutoff", p2Id = "resonance", p3Id = "mod",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.AUTO_FILTER,
                name = "AutoFilter",
                shortDescription = "Динамический резонансный фильтр с огибающей и LFO",
                kind = PluginKind.EFFECT,
                category = PluginCategory.MODULATION,
                badge = "MOD",
                accentColor = 0xFF14B8A6,
                parameters = listOf(
                    PluginParamSpec("cutoff", "Cutoff", 0f, 1f, 0.65f, "%"),
                    PluginParamSpec("resonance", "Reso", 0f, 1f, 0.30f, "%"),
                    PluginParamSpec("mod", "Mod", 0f, 1f, 0.40f, "%")
                ),
                quickTileParamIds = listOf("cutoff", "resonance", "mod"),
                presets = listOf(
                    AuraPluginPreset("af_wah", "Funky Env Wah", mapOf("cutoff" to 0.45f, "resonance" to 0.58f, "mod" to 0.65f)),
                    AuraPluginPreset("af_pulse", "1/8 Pulsing Synth", mapOf("cutoff" to 0.60f, "resonance" to 0.42f, "mod" to 0.55f)),
                    AuraPluginPreset("af_warm", "Warm Sweep LP24", mapOf("cutoff" to 0.72f, "resonance" to 0.25f, "mod" to 0.35f))
                )
            )
        ),
        // 10. Compact Amp Sim
        StudioEffectCartridge(
            effectType = EffectType.AMP_SIM,
            p1Id = "gain", p2Id = "tone", p3Id = "master",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.AMP_SIM,
                name = "Compact Amp Sim",
                shortDescription = "Компактный усилитель: Clean / Crunch / High-Gain / Bass",
                kind = PluginKind.EFFECT,
                category = PluginCategory.SATURATION_LOFI,
                badge = "LOFI",
                accentColor = 0xFFEF4444,
                parameters = listOf(
                    PluginParamSpec("gain", "Gain", 0f, 1f, 0.50f, "%"),
                    PluginParamSpec("tone", "Tone", 0f, 1f, 0.55f, "%"),
                    PluginParamSpec("master", "Master", 0f, 1f, 0.72f, "%")
                ),
                quickTileParamIds = listOf("gain", "tone", "master"),
                presets = listOf(
                    AuraPluginPreset("amp_clean", "Clean Studio Combo", mapOf("gain" to 0.28f, "tone" to 0.62f, "master" to 0.70f)),
                    AuraPluginPreset("amp_crunch", "British Crunch", mapOf("gain" to 0.58f, "tone" to 0.58f, "master" to 0.72f)),
                    AuraPluginPreset("amp_metal", "High-Gain Lead Stack", mapOf("gain" to 0.86f, "tone" to 0.72f, "master" to 0.68f))
                )
            )
        ),
        // 11. Noise Gate (for mic recording)
        StudioEffectCartridge(
            effectType = EffectType.NOISE_GATE,
            p1Id = "threshold", p2Id = "reduction", p3Id = "release",
            descriptor = AuraPluginDescriptor(
                id = AuraPluginIds.NOISE_GATE,
                name = "Noise Gate",
                shortDescription = "Шумоподавитель для чистой записи вокала и микрофона",
                kind = PluginKind.EFFECT,
                category = PluginCategory.VOCAL,
                badge = "VOCAL",
                accentColor = 0xFF22C55E,
                parameters = listOf(
                    PluginParamSpec("threshold", "Thresh", 0f, 1f, 0.28f, "%"),
                    PluginParamSpec("reduction", "Reduction", 0f, 1f, 0.80f, "%"),
                    PluginParamSpec("release", "Release", 0f, 1f, 0.35f, "%")
                ),
                quickTileParamIds = listOf("threshold", "reduction", "release"),
                presets = listOf(
                    AuraPluginPreset("gate_vocal", "Vocal Mic Clean", mapOf("threshold" to 0.30f, "reduction" to 0.85f, "release" to 0.22f)),
                    AuraPluginPreset("gate_snare", "Tight Snare Gate", mapOf("threshold" to 0.48f, "reduction" to 0.95f, "release" to 0.15f)),
                    AuraPluginPreset("gate_room", "Gentle Room Cut", mapOf("threshold" to 0.20f, "reduction" to 0.65f, "release" to 0.40f))
                )
            )
        )
    )
}

private class StudioEffectCartridge(
    private val effectType: EffectType,
    private val p1Id: String,
    private val p2Id: String,
    private val p3Id: String,
    override val descriptor: AuraPluginDescriptor
) : AuraEffectPlugin {
    override fun createInstance(sampleRate: Float): AuraEffectInstance =
        StudioEffectAdapterInstance(
            pluginId = descriptor.id,
            effectType = effectType,
            p1Id = p1Id,
            p2Id = p2Id,
            p3Id = p3Id,
            processor = createEffectProcessor(effectType),
            defaultP1 = effectType.defaultP1,
            defaultP2 = effectType.defaultP2,
            defaultP3 = effectType.defaultP3
        )
}

/**
 * RT-safe adapter bridging [AuraEffectInstance] to the existing [StereoEffectProcessor] DSP engine.
 * Caches [InsertFxSpec] and updates it only when parameters change — zero allocations in [processStereo].
 */
class StudioEffectAdapterInstance(
    override val pluginId: String,
    private val effectType: EffectType,
    private val p1Id: String,
    private val p2Id: String,
    private val p3Id: String,
    private val processor: StereoEffectProcessor,
    defaultP1: Float,
    defaultP2: Float,
    defaultP3: Float
) : AuraEffectInstance {

    private var p1 = defaultP1
    private var p2 = defaultP2
    private var p3 = defaultP3
    private var bpm = 120.0
    private var extConfig: ExtendedFxConfig? = null
    private var cachedSpec = InsertFxSpec(
        id = 0L,
        pluginId = pluginId,
        type = effectType,
        isEnabled = true,
        param1 = p1,
        param2 = p2,
        param3 = p3,
        extConfig = null
    )
    private var dirty = false

    fun setExtendedConfig(config: ExtendedFxConfig?) {
        if (extConfig !== config) {
            extConfig = config
            dirty = true
        }
    }

    override fun setParameter(paramId: String, value: Float) {
        val v = value.coerceIn(0f, 1f)
        when (paramId) {
            p1Id, "param1" -> if (p1 != v) { p1 = v; dirty = true }
            p2Id, "param2" -> if (p2 != v) { p2 = v; dirty = true }
            p3Id, "param3" -> if (p3 != v) { p3 = v; dirty = true }
        }
    }

    override fun setBpm(bpm: Double) {
        this.bpm = bpm.coerceIn(40.0, 240.0)
    }

    override fun reset() {
        processor.reset()
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (dirty) {
            cachedSpec = cachedSpec.copy(param1 = p1, param2 = p2, param3 = p3, extConfig = extConfig)
            dirty = false
        }
        processor.process(left, right, frames, cachedSpec, bpm)
    }
}
