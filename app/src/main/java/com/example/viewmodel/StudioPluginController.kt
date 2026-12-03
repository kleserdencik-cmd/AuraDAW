package com.example.viewmodel

import com.example.data.DawRepository
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.data.TrackWithDetails
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginParamsJson

/**
 * Modular Plugin Host controller for loading instruments, effects, and presets
 * from AuraPluginRegistry into Room-backed TrackEntity / TrackEffectEntity slots.
 */
class StudioPluginController(
    private val repository: DawRepository
) {
    suspend fun assignInstrumentPlugin(
        track: TrackEntity,
        descriptor: AuraPluginDescriptor
    ): String {
        val defaultJson = PluginParamsJson.serialize(descriptor.defaultParams())
        val nextIcon = when {
            descriptor.id == AuraPluginIds.DRUMS_BASIC || descriptor.category == PluginCategory.DRUMS ->
                TrackIconType.DRUMS.key
            track.iconKey == TrackIconType.DRUMS.key ->
                TrackIconType.SYNTH.key
            else -> track.iconKey
        }
        repository.updateTrack(
            track.copy(
                instrumentPluginId = descriptor.id,
                instrumentParamsJson = defaultJson,
                instrumentLibraryPath = null,
                instrumentPresetId = descriptor.presets.firstOrNull()?.id,
                iconKey = nextIcon
            )
        )
        repository.markBrowserItemUsed("plugin:${descriptor.id}")
        return "Загружен инструмент: ${descriptor.name}"
    }

    suspend fun addOrReplaceEffectPlugin(
        track: TrackWithDetails,
        descriptor: AuraPluginDescriptor,
        replaceFxId: Long? = null
    ): String {
        val defaultJson = PluginParamsJson.serialize(descriptor.defaultParams())
        val defaultPresetName = descriptor.presets.firstOrNull()?.name ?: "Default"

        if (replaceFxId != null) {
            val existing = track.effects.firstOrNull { it.id == replaceFxId }
            if (existing != null) {
                repository.updateEffect(
                    existing.copy(
                        pluginId = descriptor.id,
                        isBypassed = false,
                        paramsJson = defaultJson,
                        presetName = defaultPresetName
                    )
                )
                repository.markBrowserItemUsed("plugin:${descriptor.id}")
                return "Эффект заменён на ${descriptor.name}"
            }
        }

        if (track.effects.size >= 8) {
            return "Максимум 8 эффектов на дорожке"
        }
        val nextSlot = (track.effects.maxOfOrNull { it.slotIndex } ?: -1) + 1
        repository.addEffect(
            TrackEffectEntity(
                trackId = track.track.id,
                slotIndex = nextSlot,
                pluginId = descriptor.id,
                isBypassed = false,
                paramsJson = defaultJson,
                presetName = defaultPresetName
            )
        )
        repository.markBrowserItemUsed("plugin:${descriptor.id}")
        return "Добавлен эффект: ${descriptor.name}"
    }

    suspend fun applyInstrumentPreset(
        track: TrackEntity,
        preset: AuraPluginPreset
    ): String {
        val merged = track.instrumentParamsMap().toMutableMap()
        merged.putAll(preset.params)
        val isSampler = track.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER
        val clearedLibraryPath = when {
            track.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_DX -> null
            track.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_ALCHEMY && preset.id != "alchemy_live_mic" -> null
            track.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SLICE -> null
            else -> track.instrumentLibraryPath
        }
        val nextPresetId = if (isSampler) track.instrumentPresetId else preset.id
        repository.updateTrack(
            track.copy(
                instrumentParamsJson = PluginParamsJson.serialize(merged),
                instrumentPresetId = nextPresetId,
                instrumentLibraryPath = clearedLibraryPath
            )
        )
        return "Пресет «${preset.name}» загружен"
    }

    suspend fun applyEffectPreset(
        effect: TrackEffectEntity,
        preset: AuraPluginPreset
    ): String {
        val merged = effect.paramsMap().toMutableMap()
        merged.putAll(preset.params)
        repository.updateEffect(
            effect.copy(
                paramsJson = PluginParamsJson.serialize(merged),
                presetName = preset.name
            )
        )
        return "Пресет эффекта «${preset.name}» загружен"
    }
}
