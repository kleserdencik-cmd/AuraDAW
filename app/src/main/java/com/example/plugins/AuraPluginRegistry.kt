package com.example.plugins

import com.example.data.EffectType
import com.example.plugins.effects.StudioEffectPlugins
import com.example.plugins.effects.lofi.NoirTapePlugin
import com.example.plugins.effects.mastering.AuraMasterPlugin
import com.example.plugins.effects.mastering.AuraOTTPlugin
import com.example.plugins.effects.mastering.AuraQPlugin
import com.example.plugins.effects.mastering.DuckBoxPlugin
import com.example.plugins.effects.verb.AuraVerbPlugin
import com.example.plugins.effects.vocal.AuraDeEsserPlugin
import com.example.plugins.effects.vocal.AuraDoublerPlugin
import com.example.plugins.effects.vocal.AuraTunePlugin
import com.example.plugins.effects.vocal.VocalRiderPlugin
import com.example.plugins.instruments.AuraBasicDrumsPlugin
import com.example.plugins.instruments.AuraInitSynthPlugin
import com.example.plugins.analog.AuraDivaPlugin
import com.example.plugins.alchemy.AuraAlchemyPlugin
import com.example.plugins.bass808.Aura808Plugin
import com.example.plugins.fm.AuraDxPlugin
import com.example.plugins.sampler.AuraSamplerPlugin
import com.example.plugins.slice.AuraSlicePlugin
import com.example.plugins.wavetable.AuraWavePlugin

/**
 * Central modular Plugin Host Registry for AuraDAW.
 *
 * Adding any future flagship synth, sampler (.sf2/.sfz/.vital/.syx), or studio FX requires ONLY:
 * 1. Implementing [AuraInstrumentPlugin] or [AuraEffectPlugin] in its own file.
 * 2. Adding ONE line to [instrumentPlugins] or [effectPlugins] below.
 * No Room database migrations and no StudioUiState changes are required.
 */
object AuraPluginRegistry {

    private val instrumentPlugins: List<AuraInstrumentPlugin> = listOf(
        AuraWavePlugin,
        AuraDivaPlugin,
        AuraDxPlugin,
        AuraAlchemyPlugin,
        Aura808Plugin,
        AuraSlicePlugin,
        AuraInitSynthPlugin,
        AuraBasicDrumsPlugin,
        AuraSamplerPlugin
    )

    private val effectPlugins: List<AuraEffectPlugin> = listOf(
        AuraQPlugin,
        DuckBoxPlugin,
        AuraOTTPlugin,
        AuraMasterPlugin,
        AuraVerbPlugin,
        NoirTapePlugin,
        AuraTunePlugin,
        AuraDeEsserPlugin,
        VocalRiderPlugin,
        AuraDoublerPlugin
    ) + StudioEffectPlugins.allEffectPlugins

    private val instrumentsById: Map<String, AuraInstrumentPlugin> =
        instrumentPlugins.associateBy { it.descriptor.id }

    private val effectsById: Map<String, AuraEffectPlugin> =
        effectPlugins.associateBy { it.descriptor.id }

    val instruments: List<AuraPluginDescriptor> = instrumentPlugins.map { it.descriptor }
    val effects: List<AuraPluginDescriptor> = effectPlugins.map { it.descriptor }
    val allDescriptors: List<AuraPluginDescriptor> = instruments + effects

    fun byKind(kind: PluginKind): List<AuraPluginDescriptor> =
        if (kind == PluginKind.INSTRUMENT) instruments else effects

    fun getDescriptor(pluginId: String?): AuraPluginDescriptor? {
        if (pluginId.isNullOrBlank()) return null
        return instrumentsById[pluginId]?.descriptor
            ?: effectsById[pluginId]?.descriptor
            ?: effectsById[resolveEffectId(pluginId)]?.descriptor
    }

    fun getInstrumentDescriptor(pluginId: String?): AuraPluginDescriptor =
        instrumentsById[resolveInstrumentId(pluginId)]?.descriptor ?: AuraInitSynthPlugin.descriptor

    fun getEffectDescriptor(pluginId: String?): AuraPluginDescriptor =
        effectsById[resolveEffectId(pluginId)]?.descriptor ?: effectPlugins.first().descriptor

    fun resolveInstrumentId(rawId: String?): String {
        if (rawId != null && rawId in instrumentsById) return rawId
        return when (rawId?.uppercase()) {
            "DRUM_KIT", "AURA_DRUMS_BASIC", "DRUMS" -> AuraPluginIds.DRUMS_BASIC
            "AURAWAVE", "AURA_WAVE", "WAVETABLE" -> AuraPluginIds.AURA_WAVE
            "AURADIVA", "AURA_DIVA", "ANALOG", "DIVA" -> AuraPluginIds.AURA_DIVA
            "AURADX", "AURA_DX", "DX7", "FM" -> AuraPluginIds.AURA_DX
            "AURAALCHEMY", "AURA_ALCHEMY", "ALCHEMY", "GRANULAR", "MODAL" -> AuraPluginIds.AURA_ALCHEMY
            "AURA808", "AURA_808", "808", "SUBLAB", "KICK", "KICK3" -> AuraPluginIds.AURA_808
            "AURASLICE", "AURA_SLICE", "SLICE", "SLICER", "CHOPPER", "SERATO", "KOALA", "SLICEX" -> AuraPluginIds.AURA_SLICE
            else -> AuraPluginIds.INIT_SYNTH
        }
    }

    fun resolveEffectId(rawId: String?): String {
        if (rawId != null && rawId in effectsById) return rawId
        if (rawId.isNullOrBlank()) return AuraPluginIds.CHANNEL_EQ
        return when (rawId.uppercase()) {
            "AURAVERB", "AURA_VERB", "VALHALLA" -> AuraPluginIds.AURA_VERB
            "NOIRTAPE", "NOIR_TAPE", "AURA_NOIR_TAPE", "RC20" -> AuraPluginIds.AURA_NOIR_TAPE
            "AURATUNE", "AURA_TUNE", "AUTOTUNE", "PITCH" -> AuraPluginIds.AURA_TUNE
            "AURADEESSER", "AURA_DEESSER", "DEESSER", "DE_ESSER" -> AuraPluginIds.AURA_DEESSER
            "VOCALRIDER", "VOCAL_RIDER", "AURA_VOCAL_RIDER", "RIDER" -> AuraPluginIds.AURA_VOCAL_RIDER
            "AURADOUBLER", "AURA_DOUBLER", "DOUBLER", "MICROSHIFT" -> AuraPluginIds.AURA_DOUBLER
            "AURAQ", "AURA_Q", "PROQ", "PRO_Q", "DYNAMIC_EQ" -> AuraPluginIds.AURA_Q
            "DUCKBOX", "DUCK_BOX", "AURA_DUCK_BOX", "KICKSTART", "SHAPERBOX" -> AuraPluginIds.AURA_DUCK_BOX
            "AURAOTT", "AURA_OTT", "OTT", "MULTIBAND_OTT" -> AuraPluginIds.AURA_OTT
            "AURAMASTER", "AURA_MASTER", "MASTERING", "OZONE" -> AuraPluginIds.AURA_MASTER
            else -> StudioEffectPlugins.pluginIdForEffectType(EffectType.fromName(rawId))
        }
    }

    fun isDrumInstrument(pluginId: String?): Boolean =
        getInstrumentDescriptor(pluginId).isDrumInstrument

    fun createInstrument(pluginId: String?, sampleRate: Float): AuraInstrumentInstance {
        val resolved = resolveInstrumentId(pluginId)
        return (instrumentsById[resolved] ?: AuraInitSynthPlugin).createInstance(sampleRate)
    }

    fun createEffect(pluginId: String?, sampleRate: Float): AuraEffectInstance {
        val resolved = resolveEffectId(pluginId)
        return (effectsById[resolved] ?: effectPlugins.first()).createInstance(sampleRate)
    }

    fun search(
        kind: PluginKind,
        query: String = "",
        category: PluginCategory? = null,
        favoritesOnly: Boolean = false,
        favoriteIds: Set<String> = emptySet()
    ): List<AuraPluginDescriptor> {
        val base = if (kind == PluginKind.INSTRUMENT) instruments else effects
        val q = query.trim()
        return base.filter { d ->
            val matchCat = category == null || d.category == category
            val matchFav = !favoritesOnly || d.id in favoriteIds
            val matchQuery = q.isEmpty() ||
                d.name.contains(q, ignoreCase = true) ||
                d.shortDescription.contains(q, ignoreCase = true) ||
                d.badge.contains(q, ignoreCase = true) ||
                d.category.label.contains(q, ignoreCase = true)
            matchCat && matchFav && matchQuery
        }
    }
}
