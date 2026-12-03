package com.example.plugins

import java.util.Locale
import kotlin.math.roundToInt

enum class PluginKind(val label: String) {
    INSTRUMENT("Инструменты"),
    EFFECT("Эффекты")
}

enum class PluginCategory(val label: String, val kind: PluginKind) {
    // Instrument categories
    SYNTH("Синтезаторы", PluginKind.INSTRUMENT),
    SAMPLER("Сэмплеры (.sf2 / .sfz)", PluginKind.INSTRUMENT),
    DRUMS("Ударные", PluginKind.INSTRUMENT),
    LIVE("Живые", PluginKind.INSTRUMENT),

    // Effect categories
    EQ("EQ", PluginKind.EFFECT),
    DYNAMICS("Динамика", PluginKind.EFFECT),
    SPACE("Пространство", PluginKind.EFFECT),
    SATURATION_LOFI("Сатурация / Lo-Fi", PluginKind.EFFECT),
    MODULATION("Модуляция", PluginKind.EFFECT),
    VOCAL("Вокал", PluginKind.EFFECT),
    MASTERING("Мастеринг", PluginKind.EFFECT);

    companion object {
        fun forKind(kind: PluginKind): List<PluginCategory> = entries.filter { it.kind == kind }
    }
}

data class PluginParamSpec(
    val id: String,
    val name: String,
    val min: Float = 0f,
    val max: Float = 1f,
    val defaultValue: Float = 0.5f,
    val unit: String = "",
    val valueLabels: List<String> = emptyList(),
    val formatter: ((Float) -> String)? = null
) {
    fun normalize(raw: Float): Float {
        val span = (max - min).takeIf { it > 0.00001f } ?: 1f
        return ((raw - min) / span).coerceIn(0f, 1f)
    }

    fun denormalize(norm: Float): Float =
        (min + norm.coerceIn(0f, 1f) * (max - min)).coerceIn(min, max)

    fun formatValue(raw: Float): String {
        val clamped = raw.coerceIn(min, max)
        formatter?.let { return it(clamped) }
        if (valueLabels.isNotEmpty()) {
            val idx = ((normalize(clamped) * (valueLabels.size - 1)).roundToInt()).coerceIn(0, valueLabels.lastIndex)
            return valueLabels[idx]
        }
        return when {
            unit == "%" -> "${(normalize(clamped) * 100f).roundToInt()}%"
            unit.isNotEmpty() -> String.format(Locale.US, "%.1f %s", clamped, unit)
            else -> "${(normalize(clamped) * 100f).roundToInt()}%"
        }
    }
}

data class AuraPluginPreset(
    val id: String,
    val name: String,
    val params: Map<String, Float>
)

data class AuraPluginDescriptor(
    val id: String,
    val name: String,
    val shortDescription: String,
    val kind: PluginKind,
    val category: PluginCategory,
    val badge: String,
    val accentColor: Long,
    val supportsExternalLibraries: Boolean = false,
    val supportedExtensions: List<String> = emptyList(),
    val parameters: List<PluginParamSpec>,
    val quickTileParamIds: List<String>,
    val presets: List<AuraPluginPreset> = emptyList(),
    val isDrumInstrument: Boolean = false
) {
    fun defaultParams(): Map<String, Float> = parameters.associate { it.id to it.defaultValue }

    fun quickTileParams(): List<PluginParamSpec> {
        val byId = parameters.associateBy { it.id }
        val resolved = quickTileParamIds.mapNotNull { byId[it] }
        return if (resolved.isNotEmpty()) resolved else parameters.take(4)
    }
}

/**
 * RT-safe Instrument DSP contract.
 * Implementations MUST pre-allocate all voices/buffers and perform ZERO allocations inside [renderStereo].
 */
interface AuraInstrumentInstance {
    val pluginId: String
    fun noteOn(pitch: Int, velocity: Float)
    fun noteOff(pitch: Int)
    fun noteOn(noteId: Long, pitch: Int, velocity: Float) = noteOn(pitch, velocity)
    fun noteOff(noteId: Long, pitch: Int) = noteOff(pitch)
    fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {}
    fun allNotesOff()
    fun setParameter(paramId: String, value: Float)
    fun setPitchBend(semitones: Float) {}
    fun setSustain(pressed: Boolean) {}
    fun setControlChange(cc: Int, value01: Float) {}
    fun setTuningOffsetCents(cents: Float) {}
    fun setBpm(bpm: Double) {}
    fun loadLibraryAsset(path: String?, bank: Int = 0, preset: Int = 0) {}
    fun loadLibraryAssetSync(path: String?, bank: Int = 0, preset: Int = 0) = loadLibraryAsset(path, bank, preset)
    fun getActiveVoiceCount(): Int = 0
    fun renderStereo(left: FloatArray, right: FloatArray, frames: Int)
}

/**
 * RT-safe Stereo Effect DSP contract.
 * Implementations MUST pre-allocate delay lines/filters and perform ZERO allocations inside [processStereo].
 */
interface AuraEffectInstance {
    val pluginId: String
    fun setParameter(paramId: String, value: Float)
    fun setBpm(bpm: Double) {}
    fun setTransport(bpm: Double, playheadBeat: Double, isPlaying: Boolean) {
        setBpm(bpm)
    }
    fun reset()
    fun processStereo(left: FloatArray, right: FloatArray, frames: Int)
}

interface AuraInstrumentPlugin {
    val descriptor: AuraPluginDescriptor
    fun createInstance(sampleRate: Float): AuraInstrumentInstance
}

interface AuraEffectPlugin {
    val descriptor: AuraPluginDescriptor
    fun createInstance(sampleRate: Float): AuraEffectInstance
}

object AuraPluginIds {
    // Base starter instruments & flagship sampler
    const val INIT_SYNTH = "aura_init_synth"
    const val DRUMS_BASIC = "aura_drums_basic"
    const val AURA_SAMPLER = "aura_sampler"
    const val AURA_WAVE = "aura_wave"
    const val AURA_DIVA = "aura_diva"
    const val AURA_DX = "aura_dx"
    const val AURA_ALCHEMY = "aura_alchemy"
    const val AURA_808 = "aura_808"
    const val AURA_SLICE = "aura_slice"

    // Flagship studio effects
    const val AURA_VERB = "aura_verb"
    const val AURA_NOIR_TAPE = "aura_noir_tape"

    // Flagship Vocal Suite effects
    const val AURA_TUNE = "aura_tune"
    const val AURA_DEESSER = "aura_deesser"
    const val AURA_VOCAL_RIDER = "aura_vocal_rider"
    const val AURA_DOUBLER = "aura_doubler"

    // Flagship Mixing & Mastering Suite effects
    const val AURA_Q = "aura_q"
    const val AURA_DUCK_BOX = "aura_duck_box"
    const val AURA_OTT = "aura_ott"
    const val AURA_MASTER = "aura_master"

    // Curated Golden Ten + Noise Gate studio effects
    const val CHANNEL_EQ = "aura_channel_eq"
    const val COMPRESSOR = "aura_compressor"
    const val LIMITER = "aura_limiter"
    const val NOISE_GATE = "aura_noise_gate"
    const val STUDIO_REVERB = "aura_studio_reverb"
    const val TAPE_DELAY = "aura_tape_delay"
    const val CHROMA_GLOW = "aura_chroma_glow"
    const val BITCRUSHER = "aura_bitcrusher"
    const val MODULATION_FX = "aura_modulation_fx"
    const val AUTO_FILTER = "aura_auto_filter"
    const val AMP_SIM = "aura_amp_sim"
}

/**
 * Compact, dependency-free JSON serializer/parser for plugin parameter maps (`paramId -> Float`).
 */
object PluginParamsJson {
    fun serialize(params: Map<String, Float>): String {
        if (params.isEmpty()) return "{}"
        return buildString {
            append('{')
            var first = true
            for ((k, v) in params) {
                if (!v.isFinite()) continue
                if (!first) append(',')
                first = false
                append('"').append(k.replace("\"", "")).append("\":")
                append(String.format(Locale.US, "%.5f", v))
            }
            append('}')
        }
    }

    fun parse(json: String?): Map<String, Float> {
        if (json.isNullOrBlank()) return emptyMap()
        val trimmed = json.trim().removePrefix("{").removeSuffix("}").trim()
        if (trimmed.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Float>()
        for (entry in trimmed.split(',')) {
            val idx = entry.indexOf(':')
            if (idx <= 0) continue
            val key = entry.substring(0, idx).trim().removeSurrounding("\"")
            val num = entry.substring(idx + 1).trim().toFloatOrNull()
            if (key.isNotEmpty() && num != null && num.isFinite()) {
                out[key] = num
            }
        }
        return out
    }

    fun mergedWithDefaults(descriptor: AuraPluginDescriptor, json: String?): Map<String, Float> {
        val parsed = parse(json)
        val result = LinkedHashMap<String, Float>(descriptor.parameters.size)
        for (p in descriptor.parameters) {
            result[p.id] = (parsed[p.id] ?: p.defaultValue).coerceIn(p.min, p.max)
        }
        // Preserve any extra keys for forward compatibility
        for ((k, v) in parsed) {
            if (k !in result) result[k] = v
        }
        return result
    }
}
