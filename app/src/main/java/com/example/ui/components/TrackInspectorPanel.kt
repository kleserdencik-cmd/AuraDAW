package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.StereoPeakLevel
import com.example.data.CellQuantizeStart
import com.example.data.CellTriggerMode
import com.example.data.ChordItemEntity
import com.example.data.ClipWithNotes
import com.example.data.DefaultRegionType
import com.example.data.FreezeMode
import com.example.data.LiveLoopCellEntity
import com.example.data.LiveLoopSceneEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.data.TrackWithDetails
import com.example.plugins.PluginKind
import com.example.viewmodel.CellDefaultsConfig
import com.example.viewmodel.InspectorLevel
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TrackColorPalette
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.trackColorForIndex
import java.util.Locale

private enum class InspectorNumericTarget { TRANSPOSE, VELOCITY_OFFSET, DELAY_MS }

/**
 * Logic Pro for iPad Track & Region Inspector (Guide pp. 45, 49-50, 60-62):
 * - Level Switcher (Track / Region) + Pin button
 * - Editable Track Name, Track Icon selector, Color Palette, Default Region Type, Save Custom Patch
 * - MIDI & More section: Transpose, Velocity Offset, Key Limit Low/High, Delay ms, Freeze Mode, No Transpose, No Reset
 * - Full Channel, Synth/LFO, Insert FX Rack, and AAP Binding sections
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackInspectorPanel(
    trackWithDetails: TrackWithDetails?,
    selectedClip: ClipWithNotes?,
    meterLevel: StereoPeakLevel,
    inspectorLevelIsRegion: Boolean,
    isPinned: Boolean,
    onSetLevelRegion: (Boolean) -> Unit,
    onTogglePin: () -> Unit,
    onUpdateTrack: ((TrackEntity) -> TrackEntity) -> Unit,
    onSaveCustomPatch: (String) -> Unit,
    onDeleteTrack: (Long) -> Unit,
    onRenameClip: (MidiClipEntity, String) -> Unit,
    onResizeClip: (MidiClipEntity, Double) -> Unit,
    onAddFxClick: () -> Unit,
    onUpdateEffect: (TrackEffectEntity) -> Unit,
    onDeleteEffect: (Long) -> Unit,
    onOpenPluginLibrary: (PluginKind) -> Unit,
    onOpenInstrumentDetails: (Long) -> Unit,
    onUpdateInstrumentParam: (Long, String, Float) -> Unit,
    onAuditionDrumPitch: (Long, Int) -> Unit,
    // Extended Logic Pro pp. 101-200 Inspector parameters
    inspectorLevel: InspectorLevel = if (inspectorLevelIsRegion) InspectorLevel.REGION else InspectorLevel.TRACK,
    onSetInspectorLevel: (InspectorLevel) -> Unit = { onSetLevelRegion(it == InspectorLevel.REGION) },
    selectedClips: List<ClipWithNotes> = listOfNotNull(selectedClip),
    selectedLiveCell: LiveLoopCellEntity? = null,
    selectedChord: ChordItemEntity? = null,
    cellDefaults: CellDefaultsConfig = CellDefaultsConfig(),
    copiedPositionBeat: Double? = null,
    copiedLengthBeats: Double? = null,
    onUpdateSelectedClips: ((MidiClipEntity) -> MidiClipEntity) -> Unit = {},
    onCopyPosLen: (MidiClipEntity) -> Unit = {},
    onApplyGlobalChords: (Long) -> Unit = {},
    onOpenBounceInPlace: () -> Unit = {},
    onOpenNormalizeGain: () -> Unit = {},
    onUpdateLiveCell: (LiveLoopCellEntity) -> Unit = {},
    onEditChord: (Long) -> Unit = {},
    onPreviewChord: (ChordItemEntity) -> Unit = {},
    onUpdateChord: (ChordItemEntity) -> Unit = {},
    onUpdateCellDefaults: ((CellDefaultsConfig) -> CellDefaultsConfig) -> Unit = {},
    // Note & Scene Inspector parameters
    selectedNotes: List<MidiNoteEntity> = emptyList(),
    scaleQuantizeRoot: Int = 9,
    scaleQuantizeName: String = "Natural Minor (Aeolian)",
    onQuantizeNotesTime: (Double, Int) -> Unit = { _, _ -> },
    onQuantizeNotesScale: (Int, String) -> Unit = { _, _ -> },
    onUpdateSelectedNotes: ((MidiNoteEntity) -> MidiNoteEntity) -> Unit = {},
    selectedSceneIndex: Int = 0,
    selectedScene: LiveLoopSceneEntity? = null,
    onRenameScenes: (String) -> Unit = {},
    onUpdateSceneSettings: (Int, CellTriggerMode?, CellQuantizeStart?) -> Unit = { _, _, _ -> },
    onCopyPlayingCellsHere: (Int) -> Unit = {},
    onReorderScene: (Int, Int) -> Unit = { _, _ -> },
    onDuplicateScene: (Int) -> Unit = {},
    onInsertEmptyScene: (Int) -> Unit = {},
    onDeleteScene: (Int) -> Unit = {},
    // Automation Point, Marker & Step Sequencer Inspector parameters
    activeAutomationParam: String = com.example.data.AutomationParams.VOLUME,
    selectedAutomationPoint: com.example.audio.AutomationPoint? = null,
    selectedAutomationPointCount: Int = 0,
    onUpdateAutomationPointNumeric: (Double?, Float?, Float?, Float?, Boolean?) -> Unit = { _, _, _, _, _ -> },
    onCopyAutomationPoints: (Boolean) -> Unit = {},
    onDeleteAutomationPoints: () -> Unit = {},
    selectedMarker: com.example.data.GlobalMarkerEntity? = null,
    onAddMarkerAtPlayhead: () -> Unit = {},
    onUpdateMarker: (com.example.data.GlobalMarkerEntity) -> Unit = {},
    onSetCycleToMarker: (com.example.data.GlobalMarkerEntity, Boolean) -> Unit = { _, _ -> },
    onDeleteMarker: (Long) -> Unit = {},
    activeStepPattern: com.example.audio.StepPatternConfig? = null,
    stepSelectedRowId: String? = null,
    stepSelectedCoord: Pair<String, Int>? = null,
    stepInspectorTab: Int = 0,
    onSelectStepInspectorTab: (Int) -> Unit = {},
    onUpdateStepPattern: ((com.example.audio.StepPatternConfig) -> com.example.audio.StepPatternConfig) -> Unit = {},
    onCopyStepRow: (com.example.audio.StepRowConfig) -> Unit = {},
    onPasteStepRow: (String, Boolean) -> Unit = { _, _ -> },
    onCopyStepCell: () -> Unit = {},
    onPasteStepCell: () -> Unit = {},
    audioInputPeak: Float = 0f,
    isRecording: Boolean = false,
    onRecordAudioClick: () -> Unit = {},
    onImportVocalAudio: (Long) -> Unit = {},
    onOpenVocalPitchEditor: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (trackWithDetails == null) {
        Box(modifier = modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.inspector_no_track), style = MaterialTheme.typography.bodyMedium, color = StudioTextMuted)
        }
        return
    }

    val track = trackWithDetails.track
    val trackColor = trackColorForIndex(track.colorIndex)

    var expandChannel by remember { mutableStateOf(true) }
    var expandMidiMore by remember { mutableStateOf(true) }
    var expandSynth by remember { mutableStateOf(true) }
    var expandInserts by remember { mutableStateOf(true) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showSavePatchDialog by remember { mutableStateOf(false) }
    var numericTarget by remember { mutableStateOf<InspectorNumericTarget?>(null) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Logic Pro 6-Level Inspector Switcher + Pin (Apple iOS 26 Liquid Sliding Pill)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidSlidingPillRow(
                    selectedIndex = InspectorLevel.entries.indexOf(inspectorLevel),
                    itemCount = InspectorLevel.entries.size,
                    accentColor = StudioCyan,
                    pillHeight = 28.dp,
                    itemSpacing = 2.dp
                ) { registerTab ->
                    InspectorLevel.entries.forEachIndexed { idx, lvl ->
                        val active = inspectorLevel == lvl
                        Box(
                            modifier = registerTab(idx)
                                .clip(CircleShape)
                                .appleBouncyClick { onSetInspectorLevel(lvl) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("inspector_level_${lvl.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                lvl.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) StudioTextPrimary else StudioTextSecondary
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .liquidGlassCapsule(active = isPinned, accent = StudioCyan, shape = CircleShape)
                    .appleBouncyClick(onClick = onTogglePin),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PushPin, contentDescription = "Закрепить инспектор", tint = if (isPinned) StudioCyan else StudioTextMuted, modifier = Modifier.size(14.dp))
            }
        }

        when (inspectorLevel) {
            InspectorLevel.REGION -> {
                RegionInspectorSection(
                    selectedClips = selectedClips,
                    copiedPositionBeat = copiedPositionBeat,
                    copiedLengthBeats = copiedLengthBeats,
                    onUpdateSelectedClips = onUpdateSelectedClips,
                    onCopyPosLen = onCopyPosLen,
                    onApplyGlobalChords = onApplyGlobalChords,
                    onOpenBounceInPlace = onOpenBounceInPlace,
                    onOpenNormalizeGain = onOpenNormalizeGain,
                    onOpenVocalPitchEditor = onOpenVocalPitchEditor
                )
                return
            }
            InspectorLevel.CELL -> {
                CellInspectorSection(selectedLiveCell, onUpdateLiveCell)
                return
            }
            InspectorLevel.CELL_DEFAULTS -> {
                CellDefaultsInspectorSection(cellDefaults, onUpdateCellDefaults)
                return
            }
            InspectorLevel.CHORD -> {
                ChordInspectorSection(selectedChord, onEditChord, onPreviewChord, onUpdateChord)
                return
            }
            InspectorLevel.NOTE -> {
                NoteInspectorSection(
                    selectedNotes = selectedNotes,
                    scaleRoot = scaleQuantizeRoot,
                    scaleName = scaleQuantizeName,
                    onQuantizeTime = onQuantizeNotesTime,
                    onQuantizeScale = onQuantizeNotesScale,
                    onUpdateNotes = onUpdateSelectedNotes
                )
                return
            }
            InspectorLevel.SCENE -> {
                SceneInspectorSection(
                    sceneIndex = selectedSceneIndex,
                    scene = selectedScene,
                    onRenameScenes = onRenameScenes,
                    onUpdateSceneSettings = onUpdateSceneSettings,
                    onCopyPlayingCellsHere = onCopyPlayingCellsHere,
                    onReorderScene = onReorderScene,
                    onDuplicateScene = onDuplicateScene,
                    onInsertEmptyScene = onInsertEmptyScene,
                    onDeleteScene = onDeleteScene
                )
                return
            }
            InspectorLevel.AUTOMATION_POINT -> {
                AutomationPointInspectorSection(
                    paramId = activeAutomationParam,
                    selectedPoint = selectedAutomationPoint,
                    selectedCount = selectedAutomationPointCount,
                    onUpdateNumeric = onUpdateAutomationPointNumeric,
                    onCopyPoints = onCopyAutomationPoints,
                    onDeletePoints = onDeleteAutomationPoints
                )
                return
            }
            InspectorLevel.MARKER -> {
                MarkerInspectorSection(
                    marker = selectedMarker,
                    onAddMarkerAtPlayhead = onAddMarkerAtPlayhead,
                    onUpdateMarker = onUpdateMarker,
                    onSetCycle = onSetCycleToMarker,
                    onDeleteMarker = onDeleteMarker
                )
                return
            }
            InspectorLevel.STEP_SEQ -> {
                if (activeStepPattern != null) {
                    StepSequencerInspectorSection(
                        pattern = activeStepPattern,
                        selectedRowId = stepSelectedRowId,
                        selectedStepCoord = stepSelectedCoord,
                        activeTab = stepInspectorTab,
                        onSelectTab = onSelectStepInspectorTab,
                        onUpdatePattern = onUpdateStepPattern,
                        onCopyRow = onCopyStepRow,
                        onPasteRow = onPasteStepRow,
                        onCopyStep = onCopyStepCell,
                        onPasteStep = onPasteStepCell
                    )
                } else {
                    Text(
                        "Выберите паттерн-регион (Step Sequencer), чтобы открыть инспектор Pattern / Row / Step.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextMuted,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                return
            }
            InspectorLevel.TRACK -> Unit
        }

        // Track Identity Card + Icon Picker + Save Patch
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioPanel)
                .border(1.dp, trackColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f).clickable { showRenameDialog = true }) {
                    Box(Modifier.width(5.dp).height(28.dp).clip(RoundedCornerShape(3.dp)).background(trackColor))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(track.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.Edit, contentDescription = "Переименовать", tint = StudioTextMuted, modifier = Modifier.size(12.dp))
                        }
                        Text("${track.iconType.label} · ${track.instrumentShortLabel}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = trackColor)
                    }
                }
                Row {
                    IconButton(onClick = { showSavePatchDialog = true }, modifier = Modifier.size(30.dp).testTag("inspector_save_patch")) {
                        Icon(Icons.Default.Save, contentDescription = "Сохранить как патч", tint = StudioCyan, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { onDeleteTrack(track.id) }, modifier = Modifier.size(30.dp).testTag("inspector_delete_track")) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.inspector_delete_track), tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // R / M / S + Color Swatches
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TactileBadgeButton("R", track.isRecordArmed, StudioRecordCrimson, { onUpdateTrack { it.copy(isRecordArmed = !it.isRecordArmed) } }, "inspector_rec_button")
                    TactileBadgeButton("M", track.isMuted, StudioMuteRed, { onUpdateTrack { it.copy(isMuted = !it.isMuted) } }, "inspector_mute_button")
                    TactileBadgeButton("S", track.isSolo, StudioSoloAmber, { onUpdateTrack { it.copy(isSolo = !it.isSolo) } }, "inspector_solo_button")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TrackColorPalette.forEachIndexed { idx, swatch ->
                        Box(
                            modifier = Modifier.size(16.dp).clip(CircleShape).background(swatch)
                                .border(if (track.colorIndex == idx) 2.dp else 0.dp, Color.White, CircleShape)
                                .clickable { onUpdateTrack { it.copy(colorIndex = idx) } }
                        )
                    }
                }
            }

            // Track Icon Picker
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TrackIconType.entries.forEach { ic ->
                    val act = track.iconType == ic
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(5.dp))
                            .background(if (act) trackColor.copy(alpha = 0.25f) else StudioObsidian)
                            .border(1.dp, if (act) trackColor else StudioBorder, RoundedCornerShape(5.dp))
                            .clickable { onUpdateTrack { it.copy(iconKey = ic.key) } }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(ic.label, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = if (act) StudioTextPrimary else StudioTextSecondary)
                    }
                }
            }
        }

        // Audio / Vocal Track Input Meter, Mic Recording & WAV Import Card
        if (track.isAudioTrack) {
            val pinkAccent = Color(0xFFEC4899)
            val normPeak = audioInputPeak.coerceIn(0f, 1f)
            val meterColor = when {
                normPeak > 0.85f -> StudioRecordCrimson
                normPeak > 0.60f -> StudioSoloAmber
                else -> com.example.ui.theme.StudioPlayGreen
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioPanel)
                    .border(1.dp, pinkAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Default.Mic, contentDescription = null, tint = if (isRecording) StudioRecordCrimson else pinkAccent, modifier = Modifier.size(14.dp))
                        Text("ВОКАЛ И ЗАПИСЬ", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = pinkAccent)
                    }
                    Text(
                        text = if (isRecording) "REC ●" else "Вход: ${(normPeak * 100).toInt()}%",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (isRecording) StudioRecordCrimson else StudioTextSecondary
                    )
                }

                // Live microphone input level meter bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(StudioObsidian)
                        .border(0.5.dp, StudioBorder, RoundedCornerShape(4.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(normPeak.coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(meterColor)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isRecording) StudioRecordCrimson.copy(alpha = 0.28f) else StudioObsidian)
                            .border(1.dp, if (isRecording) StudioRecordCrimson else StudioBorder, RoundedCornerShape(7.dp))
                            .clickable(onClick = onRecordAudioClick)
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .testTag("audio_track_record_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = "Запись с микрофона", tint = StudioRecordCrimson, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isRecording) "Стоп" else "Запись", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(StudioCyan.copy(alpha = 0.14f))
                            .border(1.dp, StudioCyan.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                            .clickable { onImportVocalAudio(track.id) }
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .testTag("audio_track_import_wav_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = "Импорт WAV вокала", tint = StudioCyan, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Импорт .wav", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioCyan)
                    }
                }

                val firstAudioClip = trackWithDetails.clips.firstOrNull {
                    it.clip.id == selectedClip?.clip?.id && !it.clip.audioFilePath.isNullOrBlank()
                }?.clip ?: trackWithDetails.clips.firstOrNull { !it.clip.audioFilePath.isNullOrBlank() }?.clip
                if (firstAudioClip != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(pinkAccent.copy(alpha = 0.18f))
                            .border(1.dp, pinkAccent.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                            .clickable { onOpenVocalPitchEditor(firstAudioClip.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("audio_track_open_melodyne_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Правка вокала (AuraTune) • ${firstAudioClip.name}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF472B6),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Section 1: Channel Volume & Pan
        InspectorAccordionCard(stringResource(R.string.inspector_section_channel), Icons.Default.Tune, expandChannel, { expandChannel = !expandChannel }) {
            HorizontalStereoMeter(level = meterLevel)
            Spacer(Modifier.height(6.dp))
            StudioParamSlider("Громкость", track.volume, 0f..1.25f, formatDb(track.volume), trackColor) { v -> onUpdateTrack { it.copy(volume = v) } }
            StudioParamSlider("Панорама", track.pan, -1f..1f, formatPan(track.pan), StudioCyan) { p -> onUpdateTrack { it.copy(pan = p) } }
        }



        // Section 2: MIDI & More (Logic Pro Track Parameters, Guide pp. 60-62)
        InspectorAccordionCard("MIDI и Дополнительно", Icons.Default.Tune, expandMidiMore, { expandMidiMore = !expandMidiMore }) {
            InspectorValueRow("Транспонирование", "${if (track.transpose >= 0) "+" else ""}${track.transpose} st") { numericTarget = InspectorNumericTarget.TRANSPOSE }
            InspectorValueRow("Сдвиг Velocity", "${if (track.velocityOffset >= 0) "+" else ""}${track.velocityOffset}") { numericTarget = InspectorNumericTarget.VELOCITY_OFFSET }
            InspectorValueRow("Задержка (Delay)", "${track.delayMs} ms") { numericTarget = InspectorNumericTarget.DELAY_MS }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Диапазон клавиш", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                Text("MIDI ${track.keyLimitLow}..${track.keyLimitHigh}", style = MonoReadoutSmall, color = StudioCyan)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Режим заморозки", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioObsidian).border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
                        .clickable {
                            val next = if (track.freezeModeEnum == FreezeMode.SOURCE_ONLY) FreezeMode.PRE_FADER else FreezeMode.SOURCE_ONLY
                            onUpdateTrack { it.copy(freezeMode = next.name) }
                        }.padding(horizontal = 7.dp, vertical = 3.dp)
                ) { Text(track.freezeModeEnum.label, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Тип региона по умолч.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioObsidian).border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
                        .clickable {
                            val all = DefaultRegionType.entries
                            val next = all[(all.indexOf(track.regionType) + 1) % all.size]
                            onUpdateTrack { it.copy(defaultRegionType = next.name) }
                        }.padding(horizontal = 7.dp, vertical = 3.dp)
                ) { Text(track.regionType.label, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioLoopIndigo) }
            }
            InspectorToggleRow("Без транспонирования", track.noTranspose) { onUpdateTrack { it.copy(noTranspose = !it.noTranspose) } }
            InspectorToggleRow("Без сброса (No Reset)", track.noReset) { onUpdateTrack { it.copy(noReset = !it.noReset) } }
            InspectorToggleRow("Защита от Solo", track.isSoloSafe) { onUpdateTrack { it.copy(isSoloSafe = !it.isSoloSafe) } }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("MIDI-вход (канал)", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioObsidian).border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
                        .clickable { onUpdateTrack { it.copy(midiInChannel = (it.midiInChannel + 1) % 17) } }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(if (track.midiInChannel == 0) "Все" else "Кан. ${track.midiInChannel}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                }
            }
        }

        // Section 3: Modular Instrument Plugin
        InspectorAccordionCard(stringResource(R.string.inspector_section_instrument), Icons.Default.GraphicEq, expandSynth, { expandSynth = !expandSynth }) {
            val instDesc = track.instrumentDescriptor()
            val instParams = track.instrumentParamsMap()
            val instAccent = Color(instDesc.accentColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioObsidian)
                    .border(1.dp, instAccent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(instDesc.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${instDesc.badge} · ${instDesc.category.label}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = instAccent)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(instAccent.copy(alpha = 0.18f))
                                .border(1.dp, instAccent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .clickable { onOpenInstrumentDetails(track.id) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("inspector_open_instrument_btn")
                        ) {
                            Text("Открыть", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = instAccent)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(StudioPanelHigh)
                                .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                                .clickable { onOpenPluginLibrary(PluginKind.INSTRUMENT) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("inspector_change_instrument_btn")
                        ) {
                            Text("Сменить", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextPrimary)
                        }
                    }
                }
                Text(instDesc.shortDescription, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = StudioTextSecondary)
            }

            Spacer(Modifier.height(6.dp))
            if (track.isDrumTrack) {
                val pads = listOf("KICK" to 36, "SNARE" to 38, "CLAP" to 39, "CHH" to 42, "OHH" to 46, "TOM" to 43, "CRASH" to 49, "PERC" to 51)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    pads.forEach { (padName, pitch) ->
                        Box(
                            modifier = Modifier.width(64.dp).height(32.dp).clip(RoundedCornerShape(6.dp)).background(StudioPanelHigh)
                                .border(1.dp, trackColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .clickable { onAuditionDrumPitch(track.id, pitch) },
                            contentAlignment = Alignment.Center
                        ) { Text(padName, style = MonoReadoutSmall, color = StudioTextPrimary) }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            instDesc.parameters.forEach { spec ->
                val raw = instParams[spec.id] ?: spec.defaultValue
                if (spec.valueLabels.isNotEmpty()) {
                    Text(spec.name, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                    Spacer(Modifier.height(3.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val lastIdx = (spec.valueLabels.size - 1).coerceAtLeast(1)
                        val activeIdx = (spec.normalize(raw) * lastIdx).toInt().coerceIn(0, spec.valueLabels.lastIndex)
                        spec.valueLabels.forEachIndexed { idx, lbl ->
                            val active = idx == activeIdx
                            Box(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(5.dp))
                                    .background(if (active) instAccent.copy(alpha = 0.24f) else StudioObsidian)
                                    .border(1.dp, if (active) instAccent else StudioBorder, RoundedCornerShape(5.dp))
                                    .clickable {
                                        val norm = idx.toFloat() / lastIdx.toFloat()
                                        onUpdateInstrumentParam(track.id, spec.id, spec.denormalize(norm))
                                    }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = if (active) instAccent else StudioTextSecondary)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                } else {
                    StudioParamSlider(
                        label = spec.name,
                        value = raw,
                        valueRange = spec.min..spec.max,
                        displayValue = spec.formatValue(raw),
                        accentColor = instAccent,
                        onValueChange = { v -> onUpdateInstrumentParam(track.id, spec.id, v) }
                    )
                }
            }
        }

        // Section 4: Insert Effects Rack (up to 8 modular slots)
        InspectorAccordionCard("${stringResource(R.string.inspector_section_inserts)} (${trackWithDetails.effects.size}/8)", Icons.Default.Tune, expandInserts, { expandInserts = !expandInserts }) {
            if (trackWithDetails.effects.isEmpty()) {
                Text("Нет активных эффектов", style = MaterialTheme.typography.bodySmall, color = StudioTextMuted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    trackWithDetails.effects.forEach { fx -> InsertEffectSlotCard(fx, onUpdateEffect, { onDeleteEffect(fx.id) }) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .liquidGlassCapsule(active = true, accent = StudioCyan, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(onClick = onAddFxClick)
                    .testTag("inspector_add_fx_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.inspector_add_fx), style = MaterialTheme.typography.labelLarge, color = StudioCyan)
            }
        }

        // Section 5: Quick access to Modular Plugin Library
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .liquidGlassCapsule(active = true, accent = StudioCyan, shape = RoundedCornerShape(12.dp))
                .appleBouncyClick { onOpenPluginLibrary(PluginKind.INSTRUMENT) }
                .testTag("inspector_open_plugin_library_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Extension, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Библиотека плагинов", style = MaterialTheme.typography.labelLarge, color = StudioCyan)
        }
    }

    if (showRenameDialog) {
        var draft by remember(track.id) { mutableStateOf(track.name) }
        StudioGlassAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Переименовать дорожку") },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true) },
            confirmButton = { Button(onClick = { if (draft.isNotBlank()) onUpdateTrack { it.copy(name = draft.trim()) }; showRenameDialog = false }) { Text("Сохранить") } },
            dismissButton = { OutlinedButton(onClick = { showRenameDialog = false }) { Text("Отмена") } }
        )
    }

    if (showSavePatchDialog) {
        var patchName by remember(track.id) { mutableStateOf("${track.name} Custom") }
        StudioGlassAlertDialog(
            onDismissRequest = { showSavePatchDialog = false },
            title = { Text("Сохранить в «Мои звуки»") },
            text = { OutlinedTextField(value = patchName, onValueChange = { patchName = it }, singleLine = true) },
            confirmButton = { Button(onClick = { onSaveCustomPatch(patchName); showSavePatchDialog = false }) { Text("Сохранить") } },
            dismissButton = { OutlinedButton(onClick = { showSavePatchDialog = false }) { Text("Отмена") } }
        )
    }

    numericTarget?.let { target ->
        when (target) {
            InspectorNumericTarget.TRANSPOSE -> NumericInputDialog(
                title = "Транспонирование (полутоны)",
                initialValue = track.transpose.toDouble(),
                minValue = -24.0,
                maxValue = 24.0,
                step = 1.0,
                unitSuffix = "st",
                onDismiss = { numericTarget = null },
                onConfirm = { v -> onUpdateTrack { it.copy(transpose = v.toInt()) }; numericTarget = null }
            )
            InspectorNumericTarget.VELOCITY_OFFSET -> NumericInputDialog(
                title = "Сдвиг Velocity",
                initialValue = track.velocityOffset.toDouble(),
                minValue = -64.0,
                maxValue = 64.0,
                step = 1.0,
                onDismiss = { numericTarget = null },
                onConfirm = { v -> onUpdateTrack { it.copy(velocityOffset = v.toInt()) }; numericTarget = null }
            )
            InspectorNumericTarget.DELAY_MS -> NumericInputDialog(
                title = "MIDI Delay (мс)",
                initialValue = track.delayMs.toDouble(),
                minValue = -50.0,
                maxValue = 100.0,
                step = 5.0,
                unitSuffix = "ms",
                onDismiss = { numericTarget = null },
                onConfirm = { v -> onUpdateTrack { it.copy(delayMs = v.toFloat()) }; numericTarget = null }
            )
        }
    }
}

@Composable
private fun InspectorValueRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCapsule(active = false, accent = StudioCyan, shape = RoundedCornerShape(9.dp))
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
        Text(value, style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioCyan)
    }
}

@Composable
private fun InspectorToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .appleBouncyClick(pressedScale = 0.96f, onClick = onToggle),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}
