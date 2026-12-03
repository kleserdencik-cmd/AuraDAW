package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.AUX_BUS_ID_BASE
import com.example.audio.MASTER_BUS_ID
import com.example.audio.StereoPeakLevel
import com.example.data.AudioChannelFormat
import com.example.data.AutomationMode
import com.example.data.AuxBusEntity
import com.example.data.BusInsertFxSlot
import com.example.data.ChannelSendSlot
import com.example.data.EffectType
import com.example.data.MidiFxSlot
import com.example.data.MixerViewMode
import com.example.data.PanMode
import com.example.data.ProjectSnapshot
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.VuOrange
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.PluginDetailsTarget

/**
 * Full Logic Pro for iPad Mixer (Guide pp. 330-353):
 * - Mix vs Setup mode, Quick On/Off bypass, Toggleable Level Meter Bridge
 * - Left Type Filter (Audio, Instrument, Aux, Output, Master, Utility) & Right Component Filter
 * - Input Format (Stereo/Mono/L/R), Input Monitoring (I), Record Arm (R), MIDI FX, Inst, Audio FX, Sends, Output Bus Subgroups
 * - Balance vs Stereo Pan (orange ring when spread < 0 inverts L/R), Peak Hold readout + Clipping + Reset All Peaks
 * - Multi-Select + Batch Rename, Multi-Out '+' Aux spawning, Pinned Send Destination Aux, 64 Mixer Groups + Global Active toggle
 */
@Composable
fun ConsoleMixerView(
    tracks: List<TrackWithDetails>,
    selectedTrackId: Long?,
    masterVolume: Float,
    meterLevels: Map<Long, StereoPeakLevel>,
    onSelectTrack: (Long) -> Unit,
    onUpdateTrack: (Long, (TrackEntity) -> TrackEntity) -> Unit,
    onSetMasterVolume: (Float) -> Unit,
    onOpenFxForTrack: (Long) -> Unit,
    // Part 4 Mixer parameters (pp. 330-353)
    snapshot: ProjectSnapshot? = null,
    peakHoldLevels: Map<Long, StereoPeakLevel> = emptyMap(),
    mixerViewMode: MixerViewMode = MixerViewMode.MIX,
    mixerOnOffQuickMode: Boolean = false,
    mixerShowMeterBridge: Boolean = false,
    mixerTypeFilter: Set<String> = setOf("Audio", "Instrument", "Aux", "Output", "Master", "Utility"),
    mixerComponentFilter: Set<String> = setOf("MIDI FX", "Input/Inst", "Output", "Audio FX", "Sends", "Auto", "Pan", "Fader", "R/I"),
    mixerSelectedStripIds: Set<Long> = emptySet(),
    mixerMultiSelectMode: Boolean = false,
    mixerPinnedAuxBus: Int? = null,
    mixerMiniViewTarget: PluginDetailsTarget? = null,
    onSetMixerViewMode: (MixerViewMode) -> Unit = {},
    onToggleOnOffQuickMode: () -> Unit = {},
    onToggleMeterBridge: () -> Unit = {},
    onToggleTypeFilter: (String) -> Unit = {},
    onToggleComponentFilter: (String) -> Unit = {},
    onToggleMultiSelectMode: () -> Unit = {},
    onToggleStripSelection: (Long) -> Unit = {},
    onBatchRenameStrips: (String) -> Unit = {},
    onResetAllPeakHolds: () -> Unit = {},
    onAddSend: (Long, Int) -> Unit = { _, _ -> },
    onPinAuxBus: (Int?) -> Unit = {},
    onSetTrackOutputBus: (Long, Int) -> Unit = { _, _ -> },
    onSetAutomationMode: (Long, AutomationMode) -> Unit = { _, _ -> },
    onUpdateAuxBus: (Int, (AuxBusEntity) -> AuxBusEntity) -> Unit = { _, _ -> },
    onAddAuxFx: (Int, EffectType) -> Unit = { _, _ -> },
    onUpdateAuxFx: (Int, BusInsertFxSlot) -> Unit = { _, _ -> },
    onCreateTrackForAux: (Int) -> Unit = {},
    onDeleteAuxBus: (Int) -> Unit = {},
    onOpenMiniView: (PluginDetailsTarget?) -> Unit = {},
    onOpenPluginDetails: (PluginDetailsTarget) -> Unit = {},
    onUpdateTrackEffect: (TrackEffectEntity) -> Unit = {},
    onUpdateMidiFx: (Long, MidiFxSlot) -> Unit = { _, _ -> },
    onUpdateOutputFx: (BusInsertFxSlot) -> Unit = {},
    onOpenOutputView: () -> Unit = {},
    onOpenOutputFxLibrary: () -> Unit = {},
    onToggleMetronome: () -> Unit = {},
    masteringEnabled: Boolean = false,
    onOpenMasteringAssistant: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showTypeFilterMenu by remember { mutableStateOf(false) }
    var showCompFilterMenu by remember { mutableStateOf(false) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var panEditorTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var panEditorAux by remember { mutableStateOf<AuxBusEntity?>(null) }

    val auxBuses = snapshot?.auxBuses.orEmpty().sortedBy { it.busIndex }
    val outputFxSlots = remember(snapshot?.project?.outputFxJson) {
        BusInsertFxSlot.parseList(snapshot?.project?.outputFxJson)
    }

    val filteredTracks = remember(tracks, mixerTypeFilter) {
        tracks.filter { tw ->
            val isAudio = tw.track.isAudioTrack
            (isAudio && "Audio" in mixerTypeFilter) || (!isAudio && "Instrument" in mixerTypeFilter)
        }
    }

    val liveMonoLevels = remember(meterLevels) { meterLevels.mapValues { maxOf(it.value.left, it.value.right) } }
    val peakMonoLevels = remember(peakHoldLevels) { peakHoldLevels.mapValues { maxOf(it.value.left, it.value.right) } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("console_mixer_view")
    ) {
        // Top Mixer Control Bar (Guide pp. 330-336)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioCyan)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Left Type Filter
            Box {
                MixerBarChip(
                    label = "Типы (${mixerTypeFilter.size})",
                    active = mixerTypeFilter.size < 6,
                    color = StudioCyan,
                    tag = "mixer_type_filter_btn",
                    onClick = { showTypeFilterMenu = true }
                )
                MixerTypeFilterMenu(
                    expanded = showTypeFilterMenu,
                    selectedTypes = mixerTypeFilter,
                    onToggleType = onToggleTypeFilter,
                    onDismiss = { showTypeFilterMenu = false }
                )
            }

            // Mix / Setup Segmented Mode
            LiquidSlidingPillRow(
                options = MixerViewMode.entries,
                selectedIndex = MixerViewMode.entries.indexOf(mixerViewMode).coerceAtLeast(0),
                onSelect = { _, vm -> onSetMixerViewMode(vm) },
                accent = StudioCyan,
                pillHeight = 26.dp,
                equalWidth = false
            ) { _, vm, active ->
                Text(
                    text = vm.label,
                    fontSize = 10.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) StudioCyan else StudioTextSecondary,
                    modifier = Modifier.testTag("mixer_mode_${vm.name.lowercase()}")
                )
            }

            // Quick On/Off FX & Sends Bypass Mode
            MixerBarChip(
                label = "Вкл/Выкл",
                active = mixerOnOffQuickMode,
                color = StudioPlayGreen,
                tag = "mixer_onoff_mode_btn",
                onClick = onToggleOnOffQuickMode
            )

            // Level Meter Bridge Toggle
            MixerBarChip(
                label = "Индикаторы",
                active = mixerShowMeterBridge,
                color = StudioCyan,
                tag = "mixer_meter_bridge_btn",
                onClick = onToggleMeterBridge
            )

            // Multi-Select & Batch Rename
            MixerBarChip(
                label = if (mixerMultiSelectMode) "Мульти (${mixerSelectedStripIds.size})" else "Мульти",
                active = mixerMultiSelectMode,
                color = StudioSoloAmber,
                tag = "mixer_multiselect_btn",
                onClick = onToggleMultiSelectMode
            )
            if (mixerMultiSelectMode && mixerSelectedStripIds.isNotEmpty()) {
                MixerBarChip(
                    label = "Переименовать (${mixerSelectedStripIds.size})",
                    active = true,
                    color = StudioCyan,
                    tag = "mixer_batch_rename_btn",
                    onClick = { showBatchRenameDialog = true }
                )
            }

            // Reset All Peak Holds
            MixerBarChip(
                label = "Сброс пиков",
                active = false,
                color = StudioDangerRed,
                tag = "mixer_reset_peaks_btn",
                onClick = onResetAllPeakHolds
            )

            // Right Component Filter
            Box {
                MixerBarChip(
                    label = "Вид (${mixerComponentFilter.size})",
                    active = mixerComponentFilter.size < 9,
                    color = StudioPlayGreen,
                    tag = "mixer_comp_filter_btn",
                    onClick = { showCompFilterMenu = true }
                )
                MixerComponentFilterMenu(
                    expanded = showCompFilterMenu,
                    selectedComponents = mixerComponentFilter,
                    onToggleComponent = onToggleComponentFilter,
                    onDismiss = { showCompFilterMenu = false }
                )
            }
        }

        // Optional Level Meter Bridge (Guide p. 336)
        if (mixerShowMeterBridge) {
            MixerMeterBridgeStrip(
                tracks = filteredTracks,
                auxBuses = if ("Aux" in mixerTypeFilter) auxBuses else emptyList(),
                liveLevels = liveMonoLevels,
                peakHolds = peakMonoLevels,
                onResetAllPeakHolds = onResetAllPeakHolds
            )
        }

        // Optional Mixer Plug-in Mini-View Banner (Guide p. 340)
        if (mixerMiniViewTarget != null && snapshot != null) {
            MixerPluginMiniViewBanner(
                target = mixerMiniViewTarget,
                snapshot = snapshot,
                onUpdateTrackFx = onUpdateTrackEffect,
                onUpdateMidiFx = onUpdateMidiFx,
                onUpdateAuxFx = onUpdateAuxFx,
                onUpdateOutputFx = onUpdateOutputFx,
                onOpenFullDetails = onOpenPluginDetails,
                onClose = { onOpenMiniView(null) }
            )
        }

        // Main Channel Strips Area + Sticky Stereo Out / Master
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1. Track Strips (Audio / Instrument)
                filteredTracks.forEach { trackDetails ->
                    val track = trackDetails.track
                    val isMultiSelected = track.id in mixerSelectedStripIds
                    MixerChannelStrip(
                        trackDetails = trackDetails,
                        isSelected = track.id == selectedTrackId || isMultiSelected,
                        isMultiSelectHighlight = mixerMultiSelectMode && isMultiSelected,
                        meterLevel = meterLevels[track.id] ?: StereoPeakLevel(),
                        peakHold = peakHoldLevels[track.id] ?: StereoPeakLevel(),
                        viewMode = mixerViewMode,
                        onOffQuickMode = mixerOnOffQuickMode,
                        components = mixerComponentFilter,
                        auxBuses = auxBuses,
                        onSelect = {
                            if (mixerMultiSelectMode) onToggleStripSelection(track.id)
                            else onSelectTrack(track.id)
                        },
                        onVolumeChange = { vol -> onUpdateTrack(track.id) { it.copy(volume = vol) } },
                        onOpenPanEditor = { panEditorTrack = track },
                        onToggleMute = { onUpdateTrack(track.id) { it.copy(isMuted = !it.isMuted) } },
                        onToggleSolo = { onUpdateTrack(track.id) { it.copy(isSolo = !it.isSolo) } },
                        onToggleRecordArm = { onUpdateTrack(track.id) { it.copy(isRecordArmed = !it.isRecordArmed) } },
                        onToggleInputMon = { onUpdateTrack(track.id) { it.copy(isInputMonitoring = !it.isInputMonitoring) } },
                        onCycleInputFormat = {
                            val all = AudioChannelFormat.entries
                            val next = all[(all.indexOf(track.channelFormatEnum) + 1) % all.size]
                            onUpdateTrack(track.id) { it.copy(audioChannelFormat = next.name) }
                        },
                        onOpenFx = { onOpenFxForTrack(track.id) },
                        onTapAudioFx = { fx ->
                            if (mixerOnOffQuickMode) onUpdateTrackEffect(fx.copy(isBypassed = !fx.isBypassed))
                            else onOpenMiniView(PluginDetailsTarget.TrackAudioFx(track.id, fx.id))
                        },
                        onTapMidiFx = { mfx ->
                            if (mixerOnOffQuickMode) onUpdateMidiFx(track.id, mfx.copy(isEnabled = !mfx.isEnabled))
                            else onOpenMiniView(PluginDetailsTarget.TrackMidiFx(track.id, mfx.id))
                        },
                        onTapInstrument = { onOpenPluginDetails(PluginDetailsTarget.TrackInstrument(track.id)) },
                        onAddSend = { busIdx -> onAddSend(track.id, busIdx) },
                        onPinAux = { busIdx -> onPinAuxBus(busIdx) },
                        onSetOutputBus = { busIdx -> onSetTrackOutputBus(track.id, busIdx) },
                        onCycleAutomationMode = {
                            val all = AutomationMode.entries
                            val next = all[(all.indexOf(track.automationModeEnum) + 1) % all.size]
                            onSetAutomationMode(track.id, next)
                        },
                        onResetPeakHolds = onResetAllPeakHolds
                    )
                }

                // 2. Aux Bus Channel Strips (Guide pp. 345-348)
                if ("Aux" in mixerTypeFilter) {
                    val orderedAux = if (mixerPinnedAuxBus != null) {
                        auxBuses.sortedByDescending { it.busIndex == mixerPinnedAuxBus }
                    } else auxBuses
                    orderedAux.forEach { bus ->
                        val meterKey = AUX_BUS_ID_BASE - bus.busIndex
                        AuxBusChannelStrip(
                            bus = bus,
                            isPinned = mixerPinnedAuxBus == bus.busIndex,
                            meterLevel = meterLevels[meterKey] ?: StereoPeakLevel(),
                            peakHold = peakHoldLevels[meterKey] ?: StereoPeakLevel(),
                            onOffQuickMode = mixerOnOffQuickMode,
                            onVolumeChange = { v -> onUpdateAuxBus(bus.busIndex) { it.copy(volume = v) } },
                            onOpenPanEditor = { panEditorAux = bus },
                            onToggleMute = { onUpdateAuxBus(bus.busIndex) { it.copy(isMuted = !it.isMuted) } },
                            onToggleSolo = { onUpdateAuxBus(bus.busIndex) { it.copy(isSolo = !it.isSolo) } },
                            onAddAuxFx = { et -> onAddAuxFx(bus.busIndex, et) },
                            onTapAuxFx = { slot ->
                                if (mixerOnOffQuickMode) onUpdateAuxFx(bus.busIndex, slot.copy(isEnabled = !slot.isEnabled))
                                else onOpenMiniView(PluginDetailsTarget.AuxAudioFx(bus.busIndex, slot.id))
                            },
                            onCreateTrack = { onCreateTrackForAux(bus.busIndex) },
                            onDeleteBus = { onDeleteAuxBus(bus.busIndex) },
                            onResetPeakHolds = onResetAllPeakHolds
                        )
                    }
                }

                // 3. Utility Click / Preview Strip (Guide p. 333)
                if ("Utility" in mixerTypeFilter) {
                    val metOn = snapshot?.project?.isMetronomeEnabled == true
                    UtilityClickChannelStrip(
                        metronomeEnabled = metOn,
                        onToggleMetronome = onToggleMetronome
                    )
                }
            }

            // Glowing Divider before Sticky Output / Master
            if ("Output" in mixerTypeFilter || "Master" in mixerTypeFilter) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                listOf(StudioCyan.copy(alpha = 0.7f), StudioBorder, StudioCyan.copy(alpha = 0.4f))
                            )
                        )
                )
            }

            // 4. Sticky Stereo Out Bus Strip
            if ("Output" in mixerTypeFilter) {
                MasterChannelStrip(
                    title = stringResource(R.string.mixer_stereo_out),
                    subtitle = "OUTPUT 1-2",
                    outputFxSlots = outputFxSlots,
                    onOffQuickMode = mixerOnOffQuickMode,
                    masteringEnabled = masteringEnabled,
                    masterVolume = masterVolume,
                    meterLevel = meterLevels[MASTER_BUS_ID] ?: StereoPeakLevel(),
                    peakHold = peakHoldLevels[MASTER_BUS_ID] ?: StereoPeakLevel(),
                    onMasterVolumeChange = onSetMasterVolume,
                    onOpenMasteringAssistant = onOpenMasteringAssistant,
                    onTapOutputFx = { slot ->
                        if (mixerOnOffQuickMode) onUpdateOutputFx(slot.copy(isEnabled = !slot.isEnabled))
                        else onOpenPluginDetails(PluginDetailsTarget.OutputAudioFx(slot.id))
                    },
                    onOpenOutputFxLibrary = onOpenOutputFxLibrary,
                    onOpenOutputView = onOpenOutputView,
                    onResetPeakHolds = onResetAllPeakHolds,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }

    // Stereo Pan / Balance Editor Dialog for Track
    panEditorTrack?.let { tr ->
        StereoPanEditorDialog(
            title = tr.name,
            initialPan = tr.pan,
            initialMode = tr.panModeEnum,
            initialSpread = tr.stereoPanSpread,
            onApply = { pan, mode, spread ->
                onUpdateTrack(tr.id) { it.copy(pan = pan, panMode = mode.name, stereoPanSpread = spread) }
            },
            onDismiss = { panEditorTrack = null }
        )
    }

    // Stereo Pan / Balance Editor Dialog for Aux Bus
    panEditorAux?.let { bus ->
        StereoPanEditorDialog(
            title = bus.name,
            initialPan = bus.pan,
            initialMode = bus.panModeEnum,
            initialSpread = bus.stereoPanSpread,
            onApply = { pan, mode, spread ->
                onUpdateAuxBus(bus.busIndex) { it.copy(pan = pan, panMode = mode.name, stereoPanSpread = spread) }
            },
            onDismiss = { panEditorAux = null }
        )
    }

    // Batch Rename Selected Strips Dialog
    if (showBatchRenameDialog) {
        BatchRenameStripsDialog(
            selectedCount = mixerSelectedStripIds.size,
            onRename = onBatchRenameStrips,
            onDismiss = { showBatchRenameDialog = false }
        )
    }
}

@Composable
private fun MixerBarChip(
    label: String,
    active: Boolean,
    color: Color,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .liquidGlassCapsule(active = active, accent = color, shape = RoundedCornerShape(10.dp))
            .appleBouncyClick(glowColor = color, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) color else StudioTextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun MixerChannelStrip(
    trackDetails: TrackWithDetails,
    isSelected: Boolean,
    isMultiSelectHighlight: Boolean,
    meterLevel: StereoPeakLevel,
    peakHold: StereoPeakLevel,
    viewMode: MixerViewMode,
    onOffQuickMode: Boolean,
    components: Set<String>,
    auxBuses: List<AuxBusEntity>,
    onSelect: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenPanEditor: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    onToggleRecordArm: () -> Unit,
    onToggleInputMon: () -> Unit,
    onCycleInputFormat: () -> Unit,
    onOpenFx: () -> Unit,
    onTapAudioFx: (TrackEffectEntity) -> Unit,
    onTapMidiFx: (MidiFxSlot) -> Unit,
    onTapInstrument: () -> Unit,
    onAddSend: (Int) -> Unit,
    onPinAux: (Int) -> Unit,
    onSetOutputBus: (Int) -> Unit,
    onCycleAutomationMode: () -> Unit,
    onResetPeakHolds: () -> Unit
) {
    val track = trackDetails.track
    val accent = trackColorForIndex(track.colorIndex)
    val midiFx = remember(track.midiFxJson) { MidiFxSlot.parseList(track.midiFxJson) }
    val sends = remember(track.sendsJson) { ChannelSendSlot.parseList(track.sendsJson) }
    val peakMax = maxOf(peakHold.left, peakHold.right)
    val isClipped = peakMax >= 0.99f
    val isHot = peakMax >= 0.85f && !isClipped

    var sendMenuOpen by remember { mutableStateOf(false) }
    var outMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(126.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) StudioPanelHigh else StudioPanel)
            .border(
                width = if (isMultiSelectHighlight) 2.dp else if (isSelected) 1.5.dp else 1.dp,
                color = if (isMultiSelectHighlight) StudioSoloAmber else if (isSelected) accent else StudioBorder,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onSelect)
            .padding(6.dp)
            .testTag("mixer_strip_${track.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Color Bar + Name
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(accent))
        Text(
            text = track.name,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = StudioTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Setup-mode / Component-filtered Routing & Plug-in Slots
        if (viewMode == MixerViewMode.SETUP) {
            // Input Format + Instrument slot
            if ("Input/Inst" in components) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    StripSlotPill(
                        text = track.channelFormatEnum.label,
                        accent = StudioCyan,
                        modifier = Modifier.width(34.dp),
                        onClick = onCycleInputFormat
                    )
                    StripSlotPill(
                        text = track.instrumentShortLabel,
                        accent = accent,
                        modifier = Modifier.weight(1f),
                        onClick = onTapInstrument
                    )
                }
            }
            // MIDI FX slot
            if ("MIDI FX" in components && !track.isAudioTrack) {
                val firstMfx = midiFx.firstOrNull()
                StripSlotPill(
                    text = firstMfx?.let { "M:${it.type.shortLabel}${if (midiFx.size > 1) "+${midiFx.size - 1}" else ""}" } ?: "MIDI FX",
                    accent = if (firstMfx?.isEnabled == true) StudioPlayGreen else StudioTextMuted,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (firstMfx != null) onTapMidiFx(firstMfx) else onOpenFx() }
                )
            }
        }

        // Audio FX slot pills
        if ("Audio FX" in components) {
            val sortedFx = trackDetails.effects.sortedBy { it.slotIndex }
            if (sortedFx.isEmpty()) {
                StripSlotPill(text = "+ FX", accent = StudioTextMuted, modifier = Modifier.fillMaxWidth(), onClick = onOpenFx)
            } else {
                val maxShow = if (viewMode == MixerViewMode.SETUP) 3 else 1
                sortedFx.take(maxShow).forEach { fx ->
                    StripSlotPill(
                        text = if (onOffQuickMode) "${if (fx.isEnabled) "● " else "○ "}${fx.type.shortLabel}" else fx.type.shortLabel,
                        accent = if (fx.isEnabled) StudioCyan else StudioTextMuted,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onTapAudioFx(fx) }
                    )
                }
            }
        }

        // Sends & Output Bus (Setup or when component enabled)
        if ("Sends" in components && (viewMode == MixerViewMode.SETUP || sends.isNotEmpty())) {
            Box(Modifier.fillMaxWidth()) {
                val firstSend = sends.firstOrNull()
                StripSlotPill(
                    text = firstSend?.let { "Bus ${it.busIndex} ${(it.level * 100).toInt()}%" } ?: "+ Send",
                    accent = if (firstSend?.isEnabled == true) StudioSoloAmber else StudioTextMuted,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (firstSend != null && viewMode == MixerViewMode.MIX) onPinAux(firstSend.busIndex)
                        else sendMenuOpen = true
                    }
                )
                StudioGlassDropdownMenu(
                    expanded = sendMenuOpen,
                    onDismissRequest = { sendMenuOpen = false },
                    title = "Посыл (Send)",
                    accentRim = StudioSoloAmber
                ) {
                    (1..8).forEach { bIdx ->
                        DropdownMenuItem(text = { Text("Send → Bus $bIdx", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                            onAddSend(bIdx); sendMenuOpen = false
                        })
                    }
                }
            }
        }

        // Output Bus
        if ("Output" in components && viewMode == MixerViewMode.SETUP) {
            Box(Modifier.fillMaxWidth()) {
                StripSlotPill(
                    text = if (track.outputBusIndex == 0) "St Out" else "Bus ${track.outputBusIndex}",
                    accent = if (track.outputBusIndex == 0) StudioCyan else StudioSoloAmber,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { outMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = outMenuOpen,
                    onDismissRequest = { outMenuOpen = false },
                    title = "Выход (Output Bus)",
                    accentRim = StudioCyan
                ) {
                    DropdownMenuItem(text = { Text("Stereo Out", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onSetOutputBus(0); outMenuOpen = false })
                    (1..8).forEach { bIdx ->
                        DropdownMenuItem(text = { Text("Subgroup Bus $bIdx", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onSetOutputBus(bIdx); outMenuOpen = false })
                    }
                }
            }
        }

        // Automation Mode row
        if ("Auto" in components) {
            val am = track.automationModeEnum
            val amColor = when (am) {
                AutomationMode.OFF -> StudioTextMuted
                AutomationMode.READ -> StudioPlayGreen
                AutomationMode.TOUCH -> StudioSoloAmber
                AutomationMode.LATCH -> StudioDangerRed
            }
            StripSlotPill(
                text = "Auto: ${am.shortLabel}",
                accent = amColor,
                modifier = Modifier.fillMaxWidth().testTag("mixer_auto_pill_${track.id}"),
                onClick = onCycleAutomationMode
            )
        }

        // Pan / Stereo Pan Dial (turns orange when spread < 0)
        if ("Pan" in components) {
            MixerPanDialBadge(
                pan = track.pan,
                panMode = track.panModeEnum,
                spread = track.stereoPanSpread,
                onClick = onOpenPanEditor
            )
        }

        // M / S / R / I buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TactileBadgeButton("M", track.isMuted, StudioMuteRed, onToggleMute, testTag = "mixer_mute_${track.id}")
            TactileBadgeButton("S", track.isSolo, StudioSoloAmber, onToggleSolo, testTag = "mixer_solo_${track.id}")
            if ("R/I" in components) {
                TactileBadgeButton("R", track.isRecordArmed, StudioRecordCrimson, onToggleRecordArm, testTag = "mixer_rec_${track.id}")
                TactileBadgeButton("I", track.isInputMonitoring, StudioSoloAmber, onToggleInputMon, testTag = "mixer_inmon_${track.id}")
            }
        }

        // Peak Level Readout + Clipping Indicator (tap resets all peaks)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(when { isClipped -> StudioDangerRed; isHot -> VuOrange; else -> StudioLcdBg })
                .clickable(onClick = onResetPeakHolds)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "PK ${formatPeakDb(peakMax)}",
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = if (isClipped || isHot) Color.Black else StudioTextSecondary
            )
        }

        // Vertical Fader + Dual Stereo LED VU Meter
        if ("Fader" in components) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VerticalStudioFader(
                    value = track.volume,
                    maxValue = 1.25f,
                    accentColor = accent,
                    onValueChange = onVolumeChange,
                    modifier = Modifier.width(46.dp).fillMaxHeight().testTag("mixer_fader_${track.id}")
                )
                StereoLedVuMeter(
                    level = meterLevel,
                    modifier = Modifier.width(22.dp).fillMaxHeight()
                )
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // Bottom dB LCD Pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(5.dp))
                .background(StudioObsidian)
                .padding(vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(formatDb(track.volume), style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextPrimary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AuxBusChannelStrip(
    bus: AuxBusEntity,
    isPinned: Boolean,
    meterLevel: StereoPeakLevel,
    peakHold: StereoPeakLevel,
    onOffQuickMode: Boolean,
    onVolumeChange: (Float) -> Unit,
    onOpenPanEditor: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    onAddAuxFx: (EffectType) -> Unit,
    onTapAuxFx: (BusInsertFxSlot) -> Unit,
    onCreateTrack: () -> Unit,
    onDeleteBus: () -> Unit,
    onResetPeakHolds: () -> Unit
) {
    val fxSlots = remember(bus.effectsJson) { BusInsertFxSlot.parseList(bus.effectsJson) }
    var addFxMenuOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val peakMax = maxOf(peakHold.left, peakHold.right)
    val isClipped = peakMax >= 0.99f

    Column(
        modifier = Modifier
            .width(118.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioPanel)
            .border(if (isPinned) 2.dp else 1.dp, if (isPinned) StudioSoloAmber else StudioCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(6.dp)
            .testTag("mixer_aux_strip_${bus.busIndex}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(StudioSoloAmber))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = bus.name,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = StudioSoloAmber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box {
                Text("•••", fontSize = 10.sp, color = StudioTextSecondary, modifier = Modifier.clickable { moreOpen = true }.padding(horizontal = 2.dp))
                StudioGlassDropdownMenu(
                    expanded = moreOpen,
                    onDismissRequest = { moreOpen = false },
                    title = "Aux ${bus.busIndex}",
                    accentRim = StudioSoloAmber
                ) {
                    DropdownMenuItem(text = { Text("Создать дорожку (Автоматизация)", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onCreateTrack(); moreOpen = false })
                    DropdownMenuItem(text = { Text("Удалить Aux ${bus.busIndex}", fontSize = 12.sp, color = StudioDangerRed) }, onClick = { onDeleteBus(); moreOpen = false })
                }
            }
        }
        Text("BUS ${bus.busIndex} · AUX", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)

        // Aux Insert FX
        fxSlots.take(2).forEach { slot ->
            StripSlotPill(
                text = if (onOffQuickMode) "${if (slot.isEnabled) "● " else "○ "}${slot.type.shortLabel}" else slot.type.shortLabel,
                accent = if (slot.isEnabled) StudioSoloAmber else StudioTextMuted,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onTapAuxFx(slot) }
            )
        }
        Box(Modifier.fillMaxWidth()) {
            StripSlotPill("+ Aux FX", StudioCyan, Modifier.fillMaxWidth()) { addFxMenuOpen = true }
            StudioGlassDropdownMenu(
                expanded = addFxMenuOpen,
                onDismissRequest = { addFxMenuOpen = false },
                title = "Добавить Aux FX",
                accentRim = StudioCyan
            ) {
                EffectType.entries.forEach { et ->
                    DropdownMenuItem(text = { Text(et.displayName, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onAddAuxFx(et); addFxMenuOpen = false })
                }
            }
        }

        MixerPanDialBadge(bus.pan, bus.panModeEnum, bus.stereoPanSpread, onClick = onOpenPanEditor)

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TactileBadgeButton("M", bus.isMuted, StudioMuteRed, onToggleMute)
            TactileBadgeButton("S", bus.isSolo, StudioSoloAmber, onToggleSolo)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(if (isClipped) StudioDangerRed else StudioLcdBg)
                .clickable(onClick = onResetPeakHolds)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("PK ${formatPeakDb(peakMax)}", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = if (isClipped) Color.Black else StudioTextSecondary)
        }

        Row(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VerticalStudioFader(bus.volume, 1.25f, StudioSoloAmber, onVolumeChange, Modifier.width(44.dp).fillMaxHeight())
            StereoLedVuMeter(meterLevel, Modifier.width(20.dp).fillMaxHeight())
        }

        Box(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(StudioObsidian).padding(vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) { Text(formatDb(bus.volume), style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioSoloAmber) }
    }
}

@Composable
private fun UtilityClickChannelStrip(
    metronomeEnabled: Boolean,
    onToggleMetronome: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(86.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioPanel)
            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
            .padding(6.dp)
            .testTag("mixer_utility_click_strip"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(StudioPlayGreen))
            Text("Click", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
            Text("UTILITY", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
        }
        TactileBadgeButton(
            label = if (metronomeEnabled) "ON" else "OFF",
            active = metronomeEnabled,
            activeColor = StudioPlayGreen,
            onClick = onToggleMetronome
        )
        Text("Klopfgeist", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted)
    }
}

@Composable
private fun StripSlotPill(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(20.dp)
            .liquidGlassCapsule(active = false, accent = accent, shape = RoundedCornerShape(6.dp))
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MasterChannelStrip(
    title: String,
    subtitle: String,
    outputFxSlots: List<BusInsertFxSlot>,
    onOffQuickMode: Boolean,
    masteringEnabled: Boolean,
    masterVolume: Float,
    meterLevel: StereoPeakLevel,
    peakHold: StereoPeakLevel,
    onMasterVolumeChange: (Float) -> Unit,
    onOpenMasteringAssistant: () -> Unit,
    onTapOutputFx: (BusInsertFxSlot) -> Unit,
    onOpenOutputFxLibrary: () -> Unit,
    onOpenOutputView: () -> Unit,
    onResetPeakHolds: () -> Unit,
    modifier: Modifier = Modifier
) {
    val peakMax = maxOf(peakHold.left, peakHold.right)
    val isClipped = peakMax >= 0.99f

    Column(
        modifier = modifier
            .width(132.dp)
            .fillMaxHeight()
            .liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyan, highlighted = true)
            .padding(8.dp)
            .testTag("mixer_master_strip"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(StudioCyan))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = StudioCyan, maxLines = 1)
            Text(subtitle, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
        }

        // Logic Pro Signature Mastering Assistant Slot on Stereo Out
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCapsule(active = masteringEnabled, accent = StudioAapPurple, shape = RoundedCornerShape(8.dp))
                .appleBouncyClick(glowColor = StudioAapPurple, onClick = onOpenMasteringAssistant)
                .padding(vertical = 3.dp)
                .testTag("mixer_mastering_btn"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (masteringEnabled) "✦ MASTER ON" else "✦ MASTERING",
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = StudioAapPurple
            )
        }

        // Master Stereo Out Insert FX Slots (up to 4)
        outputFxSlots.take(4).forEach { slot ->
            val desc = slot.descriptor()
            val pillAccent = if (slot.isEnabled) Color(desc.accentColor) else StudioTextMuted
            StripSlotPill(
                text = if (onOffQuickMode) "${if (slot.isEnabled) "● " else "○ "}${desc.name}" else desc.name,
                accent = pillAccent,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mixer_master_fx_slot_${slot.id}"),
                onClick = { onTapOutputFx(slot) }
            )
        }
        if (outputFxSlots.size < 4) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassCapsule(active = false, accent = StudioLoopIndigo, shape = RoundedCornerShape(7.dp))
                    .appleBouncyClick(glowColor = StudioLoopIndigo, onClick = onOpenOutputFxLibrary)
                    .padding(vertical = 3.dp)
                    .testTag("mixer_open_output_fx_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+ MASTER FX (${outputFxSlots.size}/4)",
                    style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                    color = StudioLoopIndigo
                )
            }
        } else {
            StripSlotPill(
                text = "ПЛИТКИ OUT (${outputFxSlots.size})",
                accent = StudioCyan,
                modifier = Modifier.fillMaxWidth().testTag("mixer_open_output_fx_btn"),
                onClick = onOpenOutputView
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (isClipped) StudioDangerRed else StudioLcdBg)
                .appleBouncyClick(onClick = onResetPeakHolds)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("PK ${formatPeakDb(peakMax)}", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = if (isClipped) Color.Black else StudioCyan)
        }

        Row(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VerticalStudioFader(
                value = masterVolume,
                maxValue = 1.25f,
                accentColor = StudioCyan,
                onValueChange = onMasterVolumeChange,
                modifier = Modifier.width(48.dp).fillMaxHeight().testTag("mixer_master_fader")
            )
            StereoLedVuMeter(level = meterLevel, modifier = Modifier.width(26.dp).fillMaxHeight())
        }

        Box(
            modifier = Modifier.fillMaxWidth().liquidGlassCapsule(shape = RoundedCornerShape(7.dp)).padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(formatDb(masterVolume), style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioCyan)
        }
    }
}
