package com.example.viewmodel

import com.example.audio.AudioEngine
import com.example.audio.AutomationEngine
import com.example.audio.AutomationPoint
import com.example.data.AutomationMode
import com.example.data.AutomationParams
import com.example.data.AutomationTarget
import com.example.data.AutomationTool
import com.example.data.AuxBusEntity
import com.example.data.BusInsertFxSlot
import com.example.data.ChannelSendSlot
import com.example.data.DawRepository
import com.example.data.EffectType
import com.example.data.GlobalKeySigEvent
import com.example.data.GlobalMarkerEntity
import com.example.data.GlobalTempoEvent
import com.example.data.GlobalTimeSignatureEntity
import com.example.data.GlobalTrackType
import com.example.data.MidiClipEntity
import com.example.data.MidiFxSlot
import com.example.data.MidiFxType
import com.example.data.MixerViewMode
import com.example.data.MoveAutomationWithRegions
import com.example.data.PluginAreaViewMode
import com.example.data.PluginControlSize
import com.example.data.SendMode
import com.example.data.TrackAutomationLaneEntity
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.PluginParamsJson
import com.example.plugins.effects.StudioEffectPlugins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * Controller for Logic Pro for iPad Guide pp. 318-400:
 * - Plug-ins Area (Track / Sends / Output) & Plug-in Details View
 * - Mixer (Mix / Setup, Filters, Meter Bridge, Sends, Aux/Bus Subgroups, Multi-Out, 64 Mixer Groups)
 * - Track, Region & Cell Automation (Read/Touch/Latch, Absolute/Relative, Curve/S-Curve/Stepped)
 * - Global Tracks (Marker, Tempo, Time Signature, Key Signature, Chord)
 */
class MixerAndAutomationController(
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val showToast: (String) -> Unit,
    private val pushGraphUpdate: () -> Unit
) {

    // ==================== PLUG-INS AREA & DETAILS VIEW (pp. 318-329) ====================

    fun setPluginAreaView(view: PluginAreaViewMode) =
        uiState.update { it.copy(pluginAreaView = view) }

    fun togglePluginAreaEditMode() =
        uiState.update { it.copy(pluginAreaEditMode = !it.pluginAreaEditMode) }

    fun openPluginDetails(target: PluginDetailsTarget, fromMixer: Boolean = false) =
        uiState.update {
            it.copy(
                pluginDetailsTarget = target,
                pluginDetailsFromMixer = fromMixer,
                mixerMiniViewTarget = null
            )
        }

    fun closePluginDetails() =
        uiState.update { it.copy(pluginDetailsTarget = null, pluginSectionOverlayVisible = false) }

    fun setPluginControlSize(size: PluginControlSize) =
        uiState.update { it.copy(pluginControlSize = size) }

    fun togglePluginAdaptiveLayout() =
        uiState.update { it.copy(pluginAdaptiveLayout = !it.pluginAdaptiveLayout) }

    fun togglePluginSectionOverlay() =
        uiState.update { it.copy(pluginSectionOverlayVisible = !it.pluginSectionOverlayVisible) }

    fun addAudioFxAt(trackId: Long, effectType: EffectType, insertAtIndex: Int? = null) {
        val snap = uiState.value.activeSnapshot ?: return
        val tw = snap.tracks.firstOrNull { it.track.id == trackId } ?: return
        if (tw.effects.size >= 8) {
            showToast("Максимум 8 Audio FX на дорожке")
            return
        }
        val list = tw.effects.sortedBy { it.slotIndex }.toMutableList()
        val pluginId = StudioEffectPlugins.pluginIdForEffectType(effectType)
        val newFx = TrackEffectEntity(
            trackId = trackId,
            slotIndex = insertAtIndex ?: list.size,
            pluginId = pluginId,
            isBypassed = false,
            paramsJson = PluginParamsJson.serialize(
                mapOf(
                    "p1" to effectType.defaultP1,
                    "p2" to effectType.defaultP2,
                    "p3" to effectType.defaultP3
                )
            )
        )
        val idx = (insertAtIndex ?: list.size).coerceIn(0, list.size)
        list.add(idx, newFx)
        scope.launch {
            repository.replaceTrackEffects(trackId, list)
            uiState.update { it.copy(showPluginLibrarySheet = false) }
        }
    }

    fun replaceAudioFx(trackId: Long, effectId: Long, newType: EffectType) {
        val snap = uiState.value.activeSnapshot ?: return
        val fx = snap.tracks.firstOrNull { it.track.id == trackId }?.effects?.firstOrNull { it.id == effectId } ?: return
        val pluginId = StudioEffectPlugins.pluginIdForEffectType(newType)
        scope.launch {
            repository.updateEffect(
                fx.copy(
                    pluginId = pluginId,
                    isBypassed = false,
                    paramsJson = PluginParamsJson.serialize(
                        mapOf(
                            "p1" to newType.defaultP1,
                            "p2" to newType.defaultP2,
                            "p3" to newType.defaultP3
                        )
                    ),
                    presetName = "Default"
                )
            )
            showToast("Плагин заменён на ${newType.displayName}")
        }
    }

    fun reorderAudioFx(trackId: Long, fromIdx: Int, toIdx: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val list = snap.tracks.firstOrNull { it.track.id == trackId }?.effects?.sortedBy { it.slotIndex }?.toMutableList() ?: return
        if (fromIdx !in list.indices || toIdx !in list.indices || fromIdx == toIdx) return
        val item = list.removeAt(fromIdx)
        list.add(toIdx, item)
        scope.launch { repository.replaceTrackEffects(trackId, list) }
    }

    fun copyAudioFx(fx: TrackEffectEntity) {
        uiState.update {
            it.copy(
                pluginClipboard = BusInsertFxSlot(
                    id = "cp_${System.nanoTime()}",
                    type = fx.type,
                    isEnabled = fx.isEnabled,
                    param1 = fx.param1,
                    param2 = fx.param2,
                    param3 = fx.param3,
                    presetName = fx.presetName,
                    sideChainSourceTrackId = fx.sideChainSourceTrackId
                )
            )
        }
        showToast("Плагин ${fx.type.displayName} скопирован")
    }

    fun pasteAudioFxAt(trackId: Long, insertAtIndex: Int? = null) {
        val clip = uiState.value.pluginClipboard ?: return
        val snap = uiState.value.activeSnapshot ?: return
        val tw = snap.tracks.firstOrNull { it.track.id == trackId } ?: return
        val list = tw.effects.sortedBy { it.slotIndex }.toMutableList()
        val idx = (insertAtIndex ?: list.size).coerceIn(0, list.size)
        list.add(
            idx,
            TrackEffectEntity(
                trackId = trackId,
                slotIndex = idx,
                pluginId = StudioEffectPlugins.pluginIdForEffectType(clip.type),
                isBypassed = !clip.isEnabled,
                paramsJson = PluginParamsJson.serialize(
                    mapOf("p1" to clip.param1, "p2" to clip.param2, "p3" to clip.param3)
                ),
                presetName = clip.presetName,
                sideChainSourceTrackId = clip.sideChainSourceTrackId
            )
        )
        scope.launch {
            repository.replaceTrackEffects(trackId, list)
            showToast("Вставлен плагин ${clip.type.displayName}")
        }
    }

    fun setAudioFxSideChain(fx: TrackEffectEntity, sourceTrackId: Long?, sourceBus: Int) {
        scope.launch {
            repository.updateEffect(fx.copy(sideChainSourceTrackId = sourceTrackId, sideChainSourceBus = sourceBus))
            showToast(if (sourceTrackId == null && sourceBus == 0) "Side Chain отключён" else "Side Chain назначен")
        }
    }

    fun applyAudioFxPreset(fx: TrackEffectEntity, presetName: String, p1: Float, p2: Float, p3: Float) {
        scope.launch {
            repository.updateEffect(
                fx.withParams(mapOf("p1" to p1, "p2" to p2, "p3" to p3)).copy(presetName = presetName)
            )
            showToast("Пресет «$presetName» загружен")
        }
    }

    fun copyPresetParams(p1: Float, p2: Float, p3: Float) {
        uiState.update { it.copy(presetClipboard = Triple(p1, p2, p3)) }
        showToast("Параметры пресета скопированы")
    }

    fun pastePresetToTarget(target: PluginDetailsTarget) {
        val (p1, p2, p3) = uiState.value.presetClipboard ?: return
        val snap = uiState.value.activeSnapshot ?: return
        when (target) {
            is PluginDetailsTarget.TrackAudioFx -> {
                val fx = snap.tracks.firstOrNull { it.track.id == target.trackId }?.effects?.firstOrNull { it.id == target.effectId } ?: return
                scope.launch {
                    repository.updateEffect(
                        fx.withParams(mapOf("p1" to p1, "p2" to p2, "p3" to p3)).copy(presetName = "Pasted")
                    )
                }
            }
            is PluginDetailsTarget.TrackMidiFx -> {
                val tr = snap.tracks.firstOrNull { it.track.id == target.trackId }?.track ?: return
                val slots = MidiFxSlot.parseList(tr.midiFxJson).map { if (it.id == target.midiFxId) it.copy(param1 = p1, param2 = p2, param3 = p3, presetName = "Pasted") else it }
                scope.launch { repository.updateTrack(tr.copy(midiFxJson = MidiFxSlot.toJsonString(slots))) }
            }
            is PluginDetailsTarget.AuxAudioFx -> {
                val bus = snap.auxBuses.firstOrNull { it.busIndex == target.busIndex } ?: return
                val slots = BusInsertFxSlot.parseList(bus.effectsJson).map { if (it.id == target.slotId) it.copy(param1 = p1, param2 = p2, param3 = p3, presetName = "Pasted") else it }
                scope.launch { repository.updateAuxBus(bus.copy(effectsJson = BusInsertFxSlot.toJsonString(slots))) }
            }
            is PluginDetailsTarget.OutputAudioFx -> {
                val slots = BusInsertFxSlot.parseList(snap.project.outputFxJson).map { if (it.id == target.slotId) it.copy(param1 = p1, param2 = p2, param3 = p3, presetName = "Pasted") else it }
                scope.launch { repository.updateProject(snap.project.copy(outputFxJson = BusInsertFxSlot.toJsonString(slots))) }
            }
            is PluginDetailsTarget.TrackInstrument -> {
                val tr = snap.tracks.firstOrNull { it.track.id == target.trackId }?.track ?: return
                val desc = tr.instrumentDescriptor()
                val params = desc.parameters
                val updates = buildMap<String, Float> {
                    params.getOrNull(0)?.let { put(it.id, p1) }
                    params.getOrNull(1)?.let { put(it.id, p2) }
                    params.getOrNull(2)?.let { put(it.id, p3) }
                }
                val merged = tr.instrumentParamsMap() + updates
                scope.launch {
                    repository.updateTrack(tr.copy(instrumentParamsJson = PluginParamsJson.serialize(merged)))
                }
            }
        }
        showToast("Параметры пресета вставлены")
    }

    // --- MIDI FX CRUD ---

    fun addMidiFx(trackId: Long, type: MidiFxType, insertAtIndex: Int? = null) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val list = MidiFxSlot.parseList(tr.midiFxJson).toMutableList()
        if (list.size >= 4) { showToast("Максимум 4 MIDI FX"); return }
        val idx = (insertAtIndex ?: list.size).coerceIn(0, list.size)
        list.add(idx, MidiFxSlot(id = "mfx_${System.nanoTime()}", type = type))
        scope.launch { repository.updateTrack(tr.copy(midiFxJson = MidiFxSlot.toJsonString(list))) }
    }

    fun updateMidiFx(trackId: Long, updated: MidiFxSlot) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val list = MidiFxSlot.parseList(tr.midiFxJson).map { if (it.id == updated.id) updated else it }
        scope.launch { repository.updateTrack(tr.copy(midiFxJson = MidiFxSlot.toJsonString(list))) }
    }

    fun removeMidiFx(trackId: Long, slotId: String) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val list = MidiFxSlot.parseList(tr.midiFxJson).filterNot { it.id == slotId }
        scope.launch { repository.updateTrack(tr.copy(midiFxJson = MidiFxSlot.toJsonString(list))) }
    }

    fun reorderMidiFx(trackId: Long, fromIdx: Int, toIdx: Int) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val list = MidiFxSlot.parseList(tr.midiFxJson).toMutableList()
        if (fromIdx !in list.indices || toIdx !in list.indices || fromIdx == toIdx) return
        val item = list.removeAt(fromIdx)
        list.add(toIdx, item)
        scope.launch { repository.updateTrack(tr.copy(midiFxJson = MidiFxSlot.toJsonString(list))) }
    }

    // --- Output Mastering FX CRUD ---

    fun addOutputFx(type: EffectType) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = BusInsertFxSlot.parseList(proj.outputFxJson).toMutableList()
        if (list.size >= 4) { showToast("Максимум 4 слота Insert FX на Master Stereo Out"); return }
        list.add(BusInsertFxSlot(id = "ofx_${System.nanoTime()}", type = type))
        scope.launch { repository.updateProject(proj.copy(outputFxJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun addOutputFxPlugin(descriptor: AuraPluginDescriptor): String {
        val proj = uiState.value.activeSnapshot?.project ?: return "Нет активного проекта"
        val list = BusInsertFxSlot.parseList(proj.outputFxJson).toMutableList()
        if (list.size >= 4) {
            return "Максимум 4 слота Insert FX на Master Stereo Out"
        }
        val slot = BusInsertFxSlot.fromDescriptor(
            id = "ofx_${System.nanoTime()}",
            descriptor = descriptor
        )
        list.add(slot)
        scope.launch {
            repository.updateProject(proj.copy(outputFxJson = BusInsertFxSlot.toJsonString(list)))
        }
        return "Добавлен на Master Out: ${descriptor.name}"
    }

    fun updateOutputFx(slot: BusInsertFxSlot) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = BusInsertFxSlot.parseList(proj.outputFxJson).map { if (it.id == slot.id) slot else it }
        scope.launch { repository.updateProject(proj.copy(outputFxJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun removeOutputFx(slotId: String) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = BusInsertFxSlot.parseList(proj.outputFxJson).filterNot { it.id == slotId }
        scope.launch { repository.updateProject(proj.copy(outputFxJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun reorderOutputFx(fromIdx: Int, toIdx: Int) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = BusInsertFxSlot.parseList(proj.outputFxJson).toMutableList()
        if (fromIdx !in list.indices || toIdx !in list.indices || fromIdx == toIdx) return
        list.add(toIdx, list.removeAt(fromIdx))
        scope.launch { repository.updateProject(proj.copy(outputFxJson = BusInsertFxSlot.toJsonString(list))) }
    }

    // --- Channel Strip Menu Actions (pp. 321, 344) ---

    fun copyChannelStripSettings(trackId: Long) {
        val tw = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId } ?: return
        val audioFx = tw.effects.sortedBy { it.slotIndex }.map {
            BusInsertFxSlot(id = "cs_${it.id}", type = it.type, isEnabled = it.isEnabled, param1 = it.param1, param2 = it.param2, param3 = it.param3, presetName = it.presetName)
        }
        uiState.update {
            it.copy(
                channelStripClipboard = ChannelStripClipboard(
                    midiFx = MidiFxSlot.parseList(tw.track.midiFxJson),
                    audioFx = audioFx,
                    sends = ChannelSendSlot.parseList(tw.track.sendsJson),
                    volume = tw.track.volume,
                    pan = tw.track.pan
                )
            )
        }
        showToast("Настройки канала «${tw.track.name}» скопированы")
    }

    fun pasteChannelStripSettings(trackId: Long, mode: String = "ALL") {
        val clip = uiState.value.channelStripClipboard ?: return
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch {
            if (mode == "ALL" || mode == "PLUGINS") {
                val fxEntities = clip.audioFx.mapIndexed { idx, s ->
                    TrackEffectEntity(
                        trackId = trackId,
                        slotIndex = idx,
                        pluginId = StudioEffectPlugins.pluginIdForEffectType(s.type),
                        isBypassed = !s.isEnabled,
                        paramsJson = PluginParamsJson.serialize(
                            mapOf("p1" to s.param1, "p2" to s.param2, "p3" to s.param3)
                        ),
                        presetName = s.presetName
                    )
                }
                repository.replaceTrackEffects(trackId, fxEntities)
            }
            val nextTrack = when (mode) {
                "PLUGINS" -> tr.copy(midiFxJson = MidiFxSlot.toJsonString(clip.midiFx))
                "SENDS" -> tr.copy(sendsJson = ChannelSendSlot.toJsonString(clip.sends))
                else -> tr.copy(
                    midiFxJson = MidiFxSlot.toJsonString(clip.midiFx),
                    sendsJson = ChannelSendSlot.toJsonString(clip.sends),
                    volume = clip.volume,
                    pan = clip.pan
                )
            }
            repository.updateTrack(nextTrack)
            showToast("Настройки канала вставлены ($mode)")
        }
    }

    fun switchOffAllFx(trackId: Long) {
        val tw = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId } ?: return
        scope.launch {
            val disabledAudio = tw.effects.map { it.copy(isBypassed = true) }
            repository.replaceTrackEffects(trackId, disabledAudio)
            val disabledMidi = MidiFxSlot.parseList(tw.track.midiFxJson).map { it.copy(isEnabled = false) }
            repository.updateTrack(tw.track.copy(midiFxJson = MidiFxSlot.toJsonString(disabledMidi)))
            showToast("Все эффекты отключены")
        }
    }

    fun removeInactiveFx(trackId: Long) {
        val tw = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId } ?: return
        scope.launch {
            repository.replaceTrackEffects(trackId, tw.effects.filter { it.isEnabled })
            val keptMidi = MidiFxSlot.parseList(tw.track.midiFxJson).filter { it.isEnabled }
            repository.updateTrack(tw.track.copy(midiFxJson = MidiFxSlot.toJsonString(keptMidi)))
            showToast("Неактивные эффекты удалены")
        }
    }

    fun removeAllFx(trackId: Long) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch {
            repository.replaceTrackEffects(trackId, emptyList())
            repository.updateTrack(tr.copy(midiFxJson = "[]"))
            showToast("Все эффекты удалены")
        }
    }

    fun removeAllSends(trackId: Long) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch {
            repository.updateTrack(tr.copy(sendsJson = "[]"))
            showToast("Все посылы (Sends) удалены")
        }
    }

    fun resetChannelStrip(trackId: Long) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch {
            repository.replaceTrackEffects(trackId, emptyList())
            repository.updateTrack(
                tr.copy(
                    volume = 0.80f,
                    pan = 0f,
                    panMode = com.example.data.PanMode.BALANCE.name,
                    stereoPanSpread = 1f,
                    isMuted = false,
                    isSolo = false,
                    midiFxJson = "[]",
                    sendsJson = "[]",
                    outputBusIndex = 0
                )
            )
            showToast("Channel Strip сброшен")
        }
    }

    // ==================== SENDS, AUX BUSES, SUBGROUPS & MULTI-OUT (pp. 342-348) ====================

    private suspend fun ensureAuxBusExists(projectId: Long, busIndex: Int, defaultName: String? = null): AuxBusEntity {
        val snap = uiState.value.activeSnapshot
        val existing = snap?.auxBuses?.firstOrNull { it.busIndex == busIndex }
        if (existing != null) return existing
        val created = AuxBusEntity(
            projectId = projectId,
            busIndex = busIndex.coerceIn(1, 8),
            name = defaultName ?: "Aux $busIndex",
            colorIndex = (busIndex + 2) % 6
        )
        val id = repository.addAuxBus(created)
        return created.copy(id = id)
    }

    fun addSendToTrack(trackId: Long, busIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val sends = ChannelSendSlot.parseList(tr.sendsJson).toMutableList()
        if (sends.size >= 4) { showToast("Максимум 4 посыла (Sends)"); return }
        sends.add(ChannelSendSlot(slotIndex = sends.size, busIndex = busIndex.coerceIn(1, 8), level = 0.35f))
        scope.launch {
            ensureAuxBusExists(snap.project.id, busIndex)
            repository.updateTrack(tr.copy(sendsJson = ChannelSendSlot.toJsonString(sends)))
            showToast("Добавлен посыл на Bus $busIndex")
        }
    }

    fun updateSend(trackId: Long, slotIndex: Int, transform: (ChannelSendSlot) -> ChannelSendSlot) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val oldList = ChannelSendSlot.parseList(tr.sendsJson)
        if (slotIndex !in oldList.indices) return
        val oldSlot = oldList[slotIndex]
        val newSlot = transform(oldSlot)
        val newList = oldList.mapIndexed { idx, s -> if (idx == slotIndex) newSlot else s }

        // Real-time Touch/Latch recording for Send 1..4
        if (abs(newSlot.level - oldSlot.level) > 0.002f) {
            val sendParam = when (slotIndex) {
                0 -> AutomationParams.SEND_1
                1 -> AutomationParams.SEND_2
                2 -> AutomationParams.SEND_3
                else -> AutomationParams.SEND_4
            }
            recordLiveTouchLatchPoint(trackId, sendParam, (newSlot.level / 1.25f).coerceIn(0f, 1f))
        }

        scope.launch {
            if (newSlot.busIndex != oldSlot.busIndex) {
                ensureAuxBusExists(snap.project.id, newSlot.busIndex)
            }
            repository.updateTrack(tr.copy(sendsJson = ChannelSendSlot.toJsonString(newList)))
        }
    }

    fun copyFaderToSend(trackId: Long, slotIndex: Int) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        updateSend(trackId, slotIndex) { it.copy(level = tr.volume.coerceIn(0f, 1.25f)) }
        showToast("Уровень фейдера скопирован в Send ${slotIndex + 1}")
    }

    fun removeSend(trackId: Long, slotIndex: Int) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val list = ChannelSendSlot.parseList(tr.sendsJson).filterIndexed { idx, _ -> idx != slotIndex }
        scope.launch { repository.updateTrack(tr.copy(sendsJson = ChannelSendSlot.toJsonString(list))) }
    }

    fun setTrackOutputBus(trackId: Long, busIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val clamped = busIndex.coerceIn(0, 8)
        scope.launch {
            if (clamped in 1..8) ensureAuxBusExists(snap.project.id, clamped, "Subgroup Bus $clamped")
            repository.updateTrack(tr.copy(outputBusIndex = clamped))
            showToast(if (clamped == 0) "Выход → Stereo Out" else "Выход → Bus $clamped")
        }
    }

    fun updateAuxBus(busIndex: Int, transform: (AuxBusEntity) -> AuxBusEntity) {
        val bus = uiState.value.activeSnapshot?.auxBuses?.firstOrNull { it.busIndex == busIndex } ?: return
        scope.launch { repository.updateAuxBus(transform(bus)) }
    }

    fun addAuxFx(busIndex: Int, type: EffectType) {
        val bus = uiState.value.activeSnapshot?.auxBuses?.firstOrNull { it.busIndex == busIndex } ?: return
        val list = BusInsertFxSlot.parseList(bus.effectsJson).toMutableList()
        if (list.size >= 6) { showToast("Максимум 6 эффектов на Aux"); return }
        list.add(BusInsertFxSlot(id = "afx_${System.nanoTime()}", type = type))
        scope.launch { repository.updateAuxBus(bus.copy(effectsJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun updateAuxFx(busIndex: Int, slot: BusInsertFxSlot) {
        val bus = uiState.value.activeSnapshot?.auxBuses?.firstOrNull { it.busIndex == busIndex } ?: return
        val list = BusInsertFxSlot.parseList(bus.effectsJson).map { if (it.id == slot.id) slot else it }
        scope.launch { repository.updateAuxBus(bus.copy(effectsJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun removeAuxFx(busIndex: Int, slotId: String) {
        val bus = uiState.value.activeSnapshot?.auxBuses?.firstOrNull { it.busIndex == busIndex } ?: return
        val list = BusInsertFxSlot.parseList(bus.effectsJson).filterNot { it.id == slotId }
        scope.launch { repository.updateAuxBus(bus.copy(effectsJson = BusInsertFxSlot.toJsonString(list))) }
    }

    fun deleteAuxBus(busIndex: Int) {
        val bus = uiState.value.activeSnapshot?.auxBuses?.firstOrNull { it.busIndex == busIndex } ?: return
        scope.launch {
            repository.deleteAuxBus(bus.id)
            if (uiState.value.mixerPinnedAuxBus == busIndex) uiState.update { it.copy(mixerPinnedAuxBus = null) }
            showToast("Шина ${bus.name} удалена")
        }
    }

    fun createTrackForAuxBus(busIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val bus = snap.auxBuses.firstOrNull { it.busIndex == busIndex } ?: return
        if (bus.hasTrack) { showToast("Дорожка для ${bus.name} уже существует"); return }
        scope.launch {
            repository.addTrack(
                TrackEntity(
                    projectId = snap.project.id,
                    orderIndex = snap.tracks.size,
                    name = "${bus.name} (Bus $busIndex)",
                    colorIndex = bus.colorIndex,
                    iconKey = TrackIconType.FX.key,
                    isAuxTrack = true,
                    auxBusIndex = busIndex,
                    volume = bus.volume,
                    pan = bus.pan
                )
            )
            repository.updateAuxBus(bus.copy(hasTrack = true))
            showToast("Создана дорожка для автоматизации ${bus.name}")
        }
    }

    // ==================== MIXER UI STATE ====================

    fun setMixerViewMode(mode: MixerViewMode) = uiState.update { it.copy(mixerViewMode = mode) }
    fun toggleMixerOnOffQuickMode() = uiState.update { it.copy(mixerOnOffQuickMode = !it.mixerOnOffQuickMode) }
    fun toggleMixerMeterBridge() = uiState.update { it.copy(mixerShowMeterBridge = !it.mixerShowMeterBridge) }
    fun toggleMixerAutoscroll() = uiState.update { it.copy(mixerAutoscroll = !it.mixerAutoscroll) }
    fun toggleMixerMultiSelectMode() = uiState.update {
        it.copy(
            mixerMultiSelectMode = !it.mixerMultiSelectMode,
            mixerSelectedStripIds = if (it.mixerMultiSelectMode) emptySet() else it.mixerSelectedStripIds
        )
    }
    fun toggleMixerStripSelection(stripId: Long) = uiState.update { s ->
        val next = if (stripId in s.mixerSelectedStripIds) s.mixerSelectedStripIds - stripId else s.mixerSelectedStripIds + stripId
        s.copy(mixerSelectedStripIds = next)
    }
    fun pinAuxBus(busIndex: Int?) = uiState.update { it.copy(mixerPinnedAuxBus = if (it.mixerPinnedAuxBus == busIndex) null else busIndex) }
    fun openMixerMiniView(target: PluginDetailsTarget?) = uiState.update { it.copy(mixerMiniViewTarget = target) }

    fun toggleMixerTypeFilter(type: String) = uiState.update { s ->
        val next = if (type in s.mixerTypeFilter) s.mixerTypeFilter - type else s.mixerTypeFilter + type
        s.copy(mixerTypeFilter = next.ifEmpty { setOf(type) })
    }

    fun toggleMixerComponentFilter(comp: String) = uiState.update { s ->
        val next = if (comp in s.mixerComponentFilter) s.mixerComponentFilter - comp else s.mixerComponentFilter + comp
        s.copy(mixerComponentFilter = next)
    }

    fun batchRenameSelectedMixerStrips(baseName: String) {
        if (baseName.isBlank()) return
        val snap = uiState.value.activeSnapshot ?: return
        val selectedIds = uiState.value.mixerSelectedStripIds
        val targets = snap.tracks.map { it.track }.filter { it.id in selectedIds }
        if (targets.isEmpty()) return
        scope.launch {
            val renamed = targets.mapIndexed { idx, t ->
                t.copy(name = if (targets.size > 1) "${baseName.trim()} ${idx + 1}" else baseName.trim())
            }
            repository.updateTracks(renamed)
            showToast("Переименовано каналов: ${renamed.size}")
        }
    }

    // ==================== TRACK, REGION & CELL AUTOMATION ====================

    fun toggleTrackAutomationView() = uiState.update { it.copy(isTrackAutomationView = !it.isTrackAutomationView) }
    fun setAutomationTool(tool: AutomationTool) = uiState.update { it.copy(automationTool = tool) }
    fun toggleAutomationSelectMode() = uiState.update { it.copy(automationSelectMode = !it.automationSelectMode) }
    fun toggleAutomationCopyMode() = uiState.update { it.copy(automationCopyMode = !it.automationCopyMode) }
    fun toggleAutomationSteppedMode() = uiState.update { it.copy(automationSteppedMode = !it.automationSteppedMode) }
    fun setAutomationSnapBeats(beats: Double) = uiState.update { it.copy(automationSnapBeats = beats.coerceAtLeast(0.0)) }
    fun setMoveAutomationWithRegions(mode: MoveAutomationWithRegions) = uiState.update { it.copy(moveAutomationWithRegions = mode) }

    fun setTrackAutomationMode(trackId: Long, mode: AutomationMode) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch { repository.updateTrack(tr.copy(automationMode = mode.name)) }
    }

    fun setTrackAutomationTarget(trackId: Long, target: AutomationTarget) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        scope.launch { repository.updateTrack(tr.copy(automationTarget = target.name)) }
    }

    fun setTrackVisibleAutomationParam(trackId: Long, paramId: String) {
        val tr = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        uiState.update { it.copy(activeAutomationLaneTrackId = trackId, activeAutomationLaneParam = paramId) }
        scope.launch { repository.updateTrack(tr.copy(visibleAutomationParam = paramId)) }
    }

    fun addOrMoveAutomationPoint(
        trackId: Long,
        clipId: Long?,
        paramId: String,
        beat: Double,
        value: Float,
        defaultAnchorValue: Float = AutomationParams.defaultNormalizedValue(paramId)
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val snapStep = uiState.value.automationSnapBeats
        val alignedBeat = if (snapStep > 0.0) round(beat.coerceAtLeast(0.0) / snapStep) * snapStep else beat.coerceAtLeast(0.0)
        val clampedVal = if (AutomationParams.isBooleanParam(paramId)) { if (value >= 0.5f) 1f else 0f } else value.coerceIn(0f, 1f)
        val existingLane = snap.automationLanes.firstOrNull {
            it.trackId == trackId && it.clipId == clipId && it.parameterId == paramId
        }
        val oldPts = AutomationEngine.parsePoints(existingLane?.pointsJson)
        val newPts = AutomationEngine.insertPointWithAnchor(
            existing = oldPts,
            beat = alignedBeat,
            value = clampedVal,
            defaultAnchorValue = defaultAnchorValue,
            anchorBeat = 0.0,
            isStepped = uiState.value.automationSteppedMode || AutomationParams.isBooleanParam(paramId)
        )
        val json = AutomationEngine.serializePoints(newPts)
        scope.launch {
            if (existingLane != null) {
                repository.updateAutomationLane(existingLane.copy(pointsJson = json, isActive = true))
            } else {
                repository.upsertAutomationLane(
                    TrackAutomationLaneEntity(
                        projectId = snap.project.id,
                        trackId = trackId,
                        clipId = clipId,
                        parameterId = paramId,
                        isActive = true,
                        pointsJson = json
                    )
                )
            }
            pushGraphUpdate()
        }
    }

    fun moveAutomationPointById(
        trackId: Long,
        clipId: Long?,
        paramId: String,
        pointId: String,
        newBeat: Double,
        newValue: Float
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val lane = snap.automationLanes.firstOrNull { it.trackId == trackId && it.clipId == clipId && it.parameterId == paramId } ?: return
        val snapStep = uiState.value.automationSnapBeats
        val alignedBeat = if (snapStep > 0.0) round(newBeat.coerceAtLeast(0.0) / snapStep) * snapStep else newBeat.coerceAtLeast(0.0)
        val clampedVal = if (AutomationParams.isBooleanParam(paramId)) { if (newValue >= 0.5f) 1f else 0f } else newValue.coerceIn(0f, 1f)
        val pts = AutomationEngine.parsePoints(lane.pointsJson).map { pt ->
            if (pt.id == pointId) pt.copy(beat = alignedBeat, value = clampedVal) else pt
        }.sortedBy { it.beat }
        scope.launch {
            repository.updateAutomationLane(lane.copy(pointsJson = AutomationEngine.serializePoints(pts)))
            pushGraphUpdate()
        }
    }

    fun adjustSegmentCurve(
        trackId: Long,
        clipId: Long?,
        paramId: String,
        pointId: String,
        curveDelta: Float,
        sCurveDelta: Float
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val lane = snap.automationLanes.firstOrNull { it.trackId == trackId && it.clipId == clipId && it.parameterId == paramId } ?: return
        val pts = AutomationEngine.parsePoints(lane.pointsJson).map { pt ->
            if (pt.id == pointId) {
                pt.copy(
                    curve = (pt.curve + curveDelta).coerceIn(-1f, 1f),
                    sCurve = (pt.sCurve + sCurveDelta).coerceIn(-1f, 1f)
                )
            } else pt
        }
        scope.launch {
            repository.updateAutomationLane(lane.copy(pointsJson = AutomationEngine.serializePoints(pts)))
            pushGraphUpdate()
        }
    }

    fun selectAutomationPoint(trackId: Long, paramId: String, pointId: String, additive: Boolean = false) {
        uiState.update { s ->
            val next = if (additive || s.automationSelectMode) {
                if (pointId in s.selectedAutomationPointIds) s.selectedAutomationPointIds - pointId else s.selectedAutomationPointIds + pointId
            } else setOf(pointId)
            s.copy(
                activeAutomationLaneTrackId = trackId,
                activeAutomationLaneParam = paramId,
                selectedAutomationPointIds = next,
                inspectorLevel = if (next.isNotEmpty()) InspectorLevel.AUTOMATION_POINT else s.inspectorLevel
            )
        }
    }

    fun updateSelectedAutomationPointNumeric(
        beat: Double? = null,
        value: Float? = null,
        curve: Float? = null,
        sCurve: Float? = null,
        isStepped: Boolean? = null
    ) {
        val state = uiState.value
        val snap = state.activeSnapshot ?: return
        val tid = state.activeAutomationLaneTrackId ?: state.selectedTrackId ?: return
        val paramId = state.activeAutomationLaneParam
        val selIds = state.selectedAutomationPointIds
        if (selIds.isEmpty()) return
        val lane = snap.automationLanes.firstOrNull { it.trackId == tid && it.parameterId == paramId } ?: return
        val pts = AutomationEngine.parsePoints(lane.pointsJson).map { pt ->
            if (pt.id in selIds) {
                pt.copy(
                    beat = (beat ?: pt.beat).coerceAtLeast(0.0),
                    value = (value ?: pt.value).coerceIn(0f, 1f),
                    curve = (curve ?: pt.curve).coerceIn(-1f, 1f),
                    sCurve = (sCurve ?: pt.sCurve).coerceIn(-1f, 1f),
                    isStepped = isStepped ?: pt.isStepped
                )
            } else pt
        }.sortedBy { it.beat }
        scope.launch {
            repository.updateAutomationLane(lane.copy(pointsJson = AutomationEngine.serializePoints(pts)))
            pushGraphUpdate()
        }
    }

    fun deleteSelectedAutomationPoints() {
        val state = uiState.value
        val snap = state.activeSnapshot ?: return
        val tid = state.activeAutomationLaneTrackId ?: state.selectedTrackId ?: return
        val selIds = state.selectedAutomationPointIds
        if (selIds.isEmpty()) return
        val lane = snap.automationLanes.firstOrNull { it.trackId == tid && it.parameterId == state.activeAutomationLaneParam } ?: return
        val remaining = AutomationEngine.parsePoints(lane.pointsJson).filterNot { it.id in selIds }
        scope.launch {
            repository.updateAutomationLane(lane.copy(pointsJson = AutomationEngine.serializePoints(remaining)))
            uiState.update { it.copy(selectedAutomationPointIds = emptySet()) }
            pushGraphUpdate()
        }
    }

    fun copySelectedAutomationPoints(cut: Boolean = false) {
        val state = uiState.value
        val snap = state.activeSnapshot ?: return
        val tid = state.activeAutomationLaneTrackId ?: state.selectedTrackId ?: return
        val lane = snap.automationLanes.firstOrNull { it.trackId == tid && it.parameterId == state.activeAutomationLaneParam } ?: return
        val allPts = AutomationEngine.parsePoints(lane.pointsJson)
        val chosen = allPts.filter { it.id in state.selectedAutomationPointIds }.ifEmpty { allPts }
        if (chosen.isEmpty()) return
        val minBeat = chosen.minOf { it.beat }
        uiState.update { it.copy(automationClipboard = chosen.map { p -> p.copy(beat = p.beat - minBeat) }) }
        if (cut) {
            val remaining = allPts.filterNot { it.id in state.selectedAutomationPointIds }
            scope.launch {
                repository.updateAutomationLane(lane.copy(pointsJson = AutomationEngine.serializePoints(remaining)))
                uiState.update { it.copy(selectedAutomationPointIds = emptySet()) }
            }
            showToast("Вырезано точек автоматизации: ${chosen.size}")
        } else {
            showToast("Скопировано точек автоматизации: ${chosen.size}")
        }
    }

    fun pasteAutomationPointsAtPlayhead(trackId: Long, paramId: String) {
        val clip = uiState.value.automationClipboard
        if (clip.isEmpty()) return
        val snap = uiState.value.activeSnapshot ?: return
        val baseBeat = audioEngine.playheadBeat.value
        val existingLane = snap.automationLanes.firstOrNull { it.trackId == trackId && it.clipId == null && it.parameterId == paramId }
        val existing = AutomationEngine.parsePoints(existingLane?.pointsJson)
        val pasted = clip.map { it.copy(id = "pt_${System.nanoTime()}", beat = baseBeat + it.beat) }
        val merged = (existing + pasted).sortedBy { it.beat }
        val json = AutomationEngine.serializePoints(merged)
        scope.launch {
            if (existingLane != null) repository.updateAutomationLane(existingLane.copy(pointsJson = json, isActive = true))
            else repository.upsertAutomationLane(TrackAutomationLaneEntity(projectId = snap.project.id, trackId = trackId, parameterId = paramId, pointsJson = json))
            showToast("Вставлено точек автоматизации: ${pasted.size}")
        }
    }

    fun create2PointsAtRegionBorders(clip: MidiClipEntity) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == clip.trackId }?.track ?: return
        val paramId = tr.visibleAutomationParam
        val existingLane = snap.automationLanes.firstOrNull { it.trackId == tr.id && it.clipId == null && it.parameterId == paramId }
        val existingPts = AutomationEngine.parsePoints(existingLane?.pointsJson)
        val nextPts = AutomationEngine.createRegionBorderPoints(
            existing = existingPts,
            regionStartBeat = clip.startBeat,
            regionEndBeat = clip.effectiveEndBeat,
            defaultValue = AutomationParams.defaultNormalizedValue(paramId)
        )
        val json = AutomationEngine.serializePoints(nextPts)
        scope.launch {
            if (existingLane != null) repository.updateAutomationLane(existingLane.copy(pointsJson = json, isActive = true))
            else repository.upsertAutomationLane(TrackAutomationLaneEntity(projectId = snap.project.id, trackId = tr.id, parameterId = paramId, pointsJson = json))
            showToast("Созданы точки автоматизации на границах региона")
        }
    }

    fun deleteVisibleAutomation(trackId: Long) {
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val lane = snap.automationLanes.firstOrNull { it.trackId == trackId && it.clipId == null && it.parameterId == tr.visibleAutomationParam } ?: return
        scope.launch {
            repository.deleteAutomationLane(lane.id)
            showToast("Удалена видимая автоматизация (${tr.visibleAutomationParam})")
        }
    }

    fun deleteAllTrackAutomation(trackId: Long) {
        scope.launch {
            repository.deleteAllTrackAutomationForTrack(trackId)
            showToast("Вся автоматизация дорожки удалена")
        }
    }

    fun deleteAllProjectAutomation() {
        val pid = uiState.value.activeSnapshot?.project?.id ?: return
        scope.launch {
            repository.deleteAllTrackAutomationForProject(pid)
            showToast("Вся автоматизация проекта удалена")
        }
    }

    /**
     * Real-time Touch / Latch automation recording when adjusting parameters during playback (Guide p. 356).
     */
    fun recordLiveTouchLatchPoint(trackId: Long, paramId: String, normalizedValue: Float) {
        if (!audioEngine.isPlaying.value) return
        val snap = uiState.value.activeSnapshot ?: return
        val tr = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val mode = tr.automationModeEnum
        if (mode != AutomationMode.TOUCH && mode != AutomationMode.LATCH) return
        val beat = audioEngine.playheadBeat.value
        addOrMoveAutomationPoint(trackId, null, paramId, beat, normalizedValue)
    }

    /**
     * Move Track Automation with Regions when a region is moved (Guide p. 387).
     */
    fun shiftTrackAutomationWithClipMove(trackId: Long, oldStart: Double, oldEnd: Double, deltaBeats: Double) {
        if (uiState.value.moveAutomationWithRegions == MoveAutomationWithRegions.NEVER || abs(deltaBeats) < 1e-4) return
        val snap = uiState.value.activeSnapshot ?: return
        val lanes = snap.automationLanes.filter { it.trackId == trackId && it.clipId == null }
        if (lanes.isEmpty()) return
        val updatedLanes = lanes.mapNotNull { lane ->
            val pts = AutomationEngine.parsePoints(lane.pointsJson)
            var changed = false
            val moved = pts.map { pt ->
                if (pt.beat >= oldStart - 0.01 && pt.beat <= oldEnd + 0.01) {
                    changed = true
                    pt.copy(beat = (pt.beat + deltaBeats).coerceAtLeast(0.0))
                } else pt
            }.sortedBy { it.beat }
            if (changed) lane.copy(pointsJson = AutomationEngine.serializePoints(moved)) else null
        }
        if (updatedLanes.isNotEmpty()) {
            scope.launch { repository.updateAutomationLanes(updatedLanes) }
        }
    }

    // ==================== GLOBAL TRACKS (pp. 396-400) ====================

    fun toggleGlobalTracksSingleMode() = uiState.update { it.copy(globalTracksSingleMode = !it.globalTracksSingleMode) }
    fun setActiveSingleGlobalTrack(type: GlobalTrackType) = uiState.update { it.copy(activeSingleGlobalTrack = type) }
    fun toggleVisibleGlobalTrack(type: GlobalTrackType) = uiState.update { s ->
        val next = if (type in s.visibleGlobalTracks) s.visibleGlobalTracks - type else s.visibleGlobalTracks + type
        s.copy(visibleGlobalTracks = next.ifEmpty { setOf(type) })
    }

    fun addMarkerAtPlayhead(customName: String? = null) {
        val snap = uiState.value.activeSnapshot ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val beat = floor(audioEngine.playheadBeat.value).coerceAtLeast(0.0)
        val sorted = snap.markers.sortedBy { it.startBeat }
        val nextMarker = sorted.firstOrNull { it.startBeat > beat + 0.05 }
        val defaultLen = nextMarker?.let { (it.startBeat - beat).coerceIn(1.0, barLen * 4) } ?: (barLen * 4)
        val markerNum = snap.markers.size + 1
        scope.launch {
            // Auto-shorten previous marker if overlapping (Guide p. 398)
            val prev = sorted.lastOrNull { it.startBeat < beat && it.startBeat + it.lengthBeats > beat }
            if (prev != null) {
                repository.updateGlobalMarker(prev.copy(lengthBeats = (beat - prev.startBeat).coerceAtLeast(0.5)))
            }
            val newId = repository.addGlobalMarker(
                GlobalMarkerEntity(
                    projectId = snap.project.id,
                    name = customName?.takeIf { it.isNotBlank() } ?: "Marker $markerNum",
                    startBeat = beat,
                    lengthBeats = defaultLen,
                    colorIndex = markerNum % 6
                )
            )
            uiState.update { it.copy(selectedMarkerId = newId, inspectorLevel = InspectorLevel.MARKER, showGlobalTracks = true) }
            showToast("Добавлен маркер «Marker $markerNum»")
        }
    }

    fun selectMarker(markerId: Long) {
        uiState.update { it.copy(selectedMarkerId = markerId, inspectorLevel = InspectorLevel.MARKER) }
    }

    fun updateMarker(updated: GlobalMarkerEntity) {
        val snap = uiState.value.activeSnapshot ?: return
        val clamped = updated.copy(startBeat = updated.startBeat.coerceAtLeast(0.0), lengthBeats = updated.lengthBeats.coerceAtLeast(0.5))
        val others = snap.markers.filter { it.id != clamped.id }.sortedBy { it.startBeat }
        val batch = mutableListOf(clamped)
        // Enforce non-overlapping markers (Guide p. 398)
        others.firstOrNull { it.startBeat > clamped.startBeat }?.let { next ->
            if (clamped.startBeat + clamped.lengthBeats > next.startBeat) {
                batch[0] = clamped.copy(lengthBeats = (next.startBeat - clamped.startBeat).coerceAtLeast(0.5))
            }
        }
        others.lastOrNull { it.startBeat < clamped.startBeat }?.let { prev ->
            if (prev.startBeat + prev.lengthBeats > clamped.startBeat) {
                batch.add(prev.copy(lengthBeats = (clamped.startBeat - prev.startBeat).coerceAtLeast(0.5)))
            }
        }
        scope.launch { repository.updateGlobalMarkers(batch) }
    }

    fun deleteMarker(markerId: Long) {
        scope.launch {
            repository.deleteGlobalMarker(markerId)
            uiState.update { if (it.selectedMarkerId == markerId) it.copy(selectedMarkerId = null) else it }
        }
    }

    fun setCycleToMarker(marker: GlobalMarkerEntity, rounded: Boolean = false) {
        val snap = uiState.value.activeSnapshot ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val s = if (rounded) floor(marker.startBeat / barLen) * barLen else marker.startBeat
        val e = if (rounded) ceil((marker.startBeat + marker.lengthBeats) / barLen) * barLen else (marker.startBeat + marker.lengthBeats)
        scope.launch {
            repository.updateProject(snap.project.copy(isLoopEnabled = true, loopStartBeat = s.coerceAtLeast(0.0), loopEndBeat = e.coerceAtLeast(s + 1.0)))
            showToast(if (rounded) "Цикл по маркеру (округлено до тактов)" else "Цикл по маркеру «${marker.name}»")
        }
    }

    fun addTimeSignatureAtPlayhead(numerator: Int, denominator: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val alignedBeat = (round(audioEngine.playheadBeat.value / barLen) * barLen).coerceAtLeast(0.0)
        scope.launch {
            val id = repository.addGlobalTimeSignature(
                GlobalTimeSignatureEntity(
                    projectId = snap.project.id,
                    startBeat = alignedBeat,
                    numerator = numerator.coerceIn(2, 12),
                    denominator = denominator
                )
            )
            if (alignedBeat < 0.01) {
                repository.updateProject(snap.project.copy(timeSigNumerator = numerator.coerceIn(2, 12), timeSigDenominator = denominator))
            }
            uiState.update { it.copy(selectedTimeSigId = id, showGlobalTracks = true) }
            showToast("Размер $numerator/$denominator добавлен")
        }
    }

    fun updateTimeSignature(sig: GlobalTimeSignatureEntity) {
        val snap = uiState.value.activeSnapshot ?: return
        scope.launch {
            repository.updateGlobalTimeSignature(sig)
            if (sig.startBeat < 0.01) {
                repository.updateProject(snap.project.copy(timeSigNumerator = sig.numerator, timeSigDenominator = sig.denominator))
            }
        }
    }

    fun deleteTimeSignature(sig: GlobalTimeSignatureEntity) {
        if (sig.startBeat < 0.01) {
            showToast("Нельзя удалить начальный размер проекта на такте 1")
            return
        }
        scope.launch {
            repository.deleteGlobalTimeSignature(sig.id)
            uiState.update { if (it.selectedTimeSigId == sig.id) it.copy(selectedTimeSigId = null) else it }
        }
    }

    fun addKeySignatureAtPlayhead(keyRoot: Int, isMinor: Boolean) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val beat = floor(audioEngine.playheadBeat.value).coerceAtLeast(0.0)
        val list = GlobalKeySigEvent.parseList(proj.globalKeySigsJson).filterNot { abs(it.startBeat - beat) < 0.25 } +
            GlobalKeySigEvent(id = "ks_${System.nanoTime()}", startBeat = beat, keyRoot = keyRoot.coerceIn(0, 11), isMinor = isMinor)
        scope.launch {
            repository.updateProject(proj.copy(globalKeySigsJson = GlobalKeySigEvent.toJsonString(list)))
            showToast("Тональность добавлена на такте ${(beat / proj.timeSigNumerator).toInt() + 1}")
        }
    }

    fun deleteKeySignature(eventId: String) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = GlobalKeySigEvent.parseList(proj.globalKeySigsJson).filterNot { it.id == eventId }
        scope.launch { repository.updateProject(proj.copy(globalKeySigsJson = GlobalKeySigEvent.toJsonString(list))) }
    }

    fun addTempoEventAtPlayhead(bpm: Double) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val beat = floor(audioEngine.playheadBeat.value).coerceAtLeast(0.0)
        val list = GlobalTempoEvent.parseList(proj.globalTempoJson).filterNot { abs(it.startBeat - beat) < 0.25 } +
            GlobalTempoEvent(id = "tp_${System.nanoTime()}", startBeat = beat, bpm = bpm.coerceIn(40.0, 240.0))
        scope.launch {
            repository.updateProject(proj.copy(globalTempoJson = GlobalTempoEvent.toJsonString(list)))
            showToast("Темп ${bpm.toInt()} BPM добавлен")
        }
    }

    fun deleteTempoEvent(eventId: String) {
        val proj = uiState.value.activeSnapshot?.project ?: return
        val list = GlobalTempoEvent.parseList(proj.globalTempoJson).filterNot { it.id == eventId }
        scope.launch { repository.updateProject(proj.copy(globalTempoJson = GlobalTempoEvent.toJsonString(list))) }
    }
}
