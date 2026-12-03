package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.audio.AutomationEngine
import com.example.audio.ChordProgressionPreset
import com.example.audio.MASTER_BUS_ID
import com.example.audio.StereoPeakLevel
import com.example.data.AutomationMode
import com.example.data.AutomationParams
import com.example.data.AutomationTarget
import com.example.data.AutomationTool
import com.example.data.CellQuantizeStart
import com.example.data.ChordItemEntity
import com.example.data.DefaultRegionType
import com.example.data.FreezeMode
import com.example.data.GlobalMarkerEntity
import com.example.data.GlobalTimeSignatureEntity
import com.example.data.GlobalTrackType
import com.example.data.LiveLoopCellEntity
import com.example.data.MidiClipEntity
import com.example.data.MoveAutomationWithRegions
import com.example.data.ProjectSnapshot
import com.example.data.TrackEntity
import com.example.data.TrackStackType
import com.example.data.TrackWithDetails
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGlassMenuDefaults
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.CatchPlayheadMode
import com.example.viewmodel.LiveLoopsMode
import com.example.viewmodel.MainWorkspaceView
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.TrackHeaderConfig
import com.example.viewmodel.TracksFunctionMode
import com.example.viewmodel.TracksSnapAutoMode
import com.example.viewmodel.TracksSnapValue
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

internal val ARRANGER_TRACK_HEADER_WIDTH = 178.dp
internal val ARRANGER_TRACK_ROW_HEIGHT = 80.dp
internal val ARRANGER_RULER_HEIGHT = 36.dp

/**
 * Callbacks bundle for Global Tracks & Live Loops inside ArrangerView.
 */
data class ArrangerWorkspaceActions(
    val onSetWorkspaceView: (MainWorkspaceView) -> Unit = {},
    val onToggleGlobalTracks: () -> Unit = {},
    val onOpenSignaturesDialog: () -> Unit = {},
    val onAddChordAtPlayhead: () -> Unit = {},
    val onSelectChord: (Long, Boolean) -> Unit = { _, _ -> },
    val onEditChord: (Long) -> Unit = {},
    val onPreviewChord: (ChordItemEntity) -> Unit = {},
    val onApplyChordProgression: (ChordProgressionPreset) -> Unit = {},
    val onGroupSelectedChords: () -> Unit = {},
    val onUngroupSelectedChords: () -> Unit = {},
    val onScaleChordRhythm: (Double) -> Unit = {},
    val onAnalyzeKeySignature: () -> Unit = {},
    val onDeleteSelectedChords: () -> Unit = {},
    val onSetSnapToGrid: (Boolean) -> Unit = {},
    val onSetSnapAutoMode: (TracksSnapAutoMode) -> Unit = {},
    val onSetSnapManualValue: (TracksSnapValue) -> Unit = {},
    val onRowHeightChange: (Float) -> Unit = {},
    val onSetLiveLoopsMode: (LiveLoopsMode) -> Unit = {},
    val onSetLiveLoopsQuantizeStart: (CellQuantizeStart) -> Unit = {},
    val onToggleLiveLoopsSmartPickup: () -> Unit = {},
    val onTriggerCell: (LiveLoopCellEntity) -> Unit = {},
    val onCreateEmptyCell: (Long, Int, DefaultRegionType) -> Unit = { _, _, _ -> },
    val onConvertCellToMidi: (LiveLoopCellEntity) -> Unit = {},
    val onDeleteCell: (Long) -> Unit = {},
    val onTriggerScene: (Int) -> Unit = {},
    val onCopySceneToPlayhead: (Int, Boolean) -> Unit = { _, _ -> },
    val onTriggerAllQueued: () -> Unit = {},
    val onStopTrackCell: (Long) -> Unit = {},
    val onStopAllCells: () -> Unit = {},
    val onToggleTrackActivation: (Long) -> Unit = {},
    val onToggleAllTracksActivation: () -> Unit = {},
    // Live Loops pp. 201-210 Cell & Scene editing callbacks
    val onToggleLiveLoopsMultiSelect: () -> Unit = {},
    val onConditionalSelectCells: (com.example.viewmodel.CellConditionalSelect) -> Unit = {},
    val onCopyCells: (Boolean) -> Unit = {},
    val onPasteCellsAt: (Long, Int) -> Unit = { _, _ -> },
    val onMuteSelectedCells: () -> Unit = {},
    val onNormalizeSelectedCells: () -> Unit = {},
    val onOpenBounceCellsDialog: () -> Unit = {},
    val onOpenCellInEditor: (Long) -> Unit = {},
    val onSelectScene: (Int) -> Unit = {},
    val onCopyPlayingCellsToScene: (Int) -> Unit = {},
    val onReorderScene: (Int, Int) -> Unit = { _, _ -> },
    val onDuplicateScene: (Int) -> Unit = {},
    val onInsertEmptyScene: (Int) -> Unit = {},
    val onDeleteScene: (Int) -> Unit = {},
    // Part 4: Track/Region Automation View & Toolbar (pp. 354-395)
    val onToggleTrackAutomationView: () -> Unit = {},
    val onSetAutomationTool: (AutomationTool) -> Unit = {},
    val onToggleAutomationSelectMode: () -> Unit = {},
    val onToggleAutomationCopyMode: () -> Unit = {},
    val onToggleAutomationSteppedMode: () -> Unit = {},
    val onSetAutomationSnapBeats: (Double) -> Unit = {},
    val onSetMoveAutomationWithRegions: (MoveAutomationWithRegions) -> Unit = {},
    val onCreate2PointsAtBorders: () -> Unit = {},
    val onCopyAutomationPoints: (Boolean) -> Unit = {},
    val onPasteAutomationPoints: () -> Unit = {},
    val onDeleteVisibleAutomation: () -> Unit = {},
    val onDeleteTrackAutomation: () -> Unit = {},
    val onDeleteAllAutomation: () -> Unit = {},
    val onToggleTrackAutoTarget: (Long, AutomationTarget) -> Unit = { _, _ -> },
    val onSetTrackAutoMode: (Long, AutomationMode) -> Unit = { _, _ -> },
    val onSetTrackAutoParam: (Long, String) -> Unit = { _, _ -> },
    val onAddOrMoveAutoPoint: (Long, Long?, String, Double, Float) -> Unit = { _, _, _, _, _ -> },
    val onMoveAutoPointById: (Long, Long?, String, String, Double, Float) -> Unit = { _, _, _, _, _, _ -> },
    val onAdjustAutoCurve: (Long, Long?, String, String, Float, Float) -> Unit = { _, _, _, _, _, _ -> },
    val onSelectAutoPoint: (Long, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    // Part 4: Full 5-Track Global Tracks (pp. 396-400)
    val onToggleGlobalSingleMode: () -> Unit = {},
    val onSetGlobalSingleTrack: (GlobalTrackType) -> Unit = {},
    val onToggleGlobalVisibleTrack: (GlobalTrackType) -> Unit = {},
    val onAddMarker: () -> Unit = {},
    val onSelectMarker: (Long) -> Unit = {},
    val onSetCycleToMarker: (GlobalMarkerEntity, Boolean) -> Unit = { _, _ -> },
    val onDeleteMarker: (Long) -> Unit = {},
    val onAddTempoEvent: (Double) -> Unit = {},
    val onDeleteTempoEvent: (String) -> Unit = {},
    val onAddTimeSig: (Int, Int) -> Unit = { _, _ -> },
    val onDeleteTimeSig: (GlobalTimeSignatureEntity) -> Unit = {},
    val onAddKeySig: (Int, Boolean) -> Unit = { _, _ -> },
    val onDeleteKeySig: (String) -> Unit = {},
    // Tempo Track Curves, Average & Extend Left
    val onReplaceTempoByAverage: () -> Unit = {},
    val onExtendTempoLeft: () -> Unit = {},
    val onCycleTempoCurve: (String) -> Unit = {}
)

data class ArrangerViewState(
    val snapshot: ProjectSnapshot,
    val isPlaying: Boolean,
    val selectedTrackId: Long?,
    val selectedClipId: Long?,
    val zoomX: Float,
    val meterLevels: Map<Long, StereoPeakLevel>,
    val headerConfig: TrackHeaderConfig,
    val functionMode: TracksFunctionMode,
    val isCopyModifierActive: Boolean,
    val selectedTrackIds: Set<Long>,
    val anyTrackSoloed: Boolean,
    val hasSavedSolo: Boolean,
    val showOutputTrack: Boolean,
    val catchPlayheadMode: CatchPlayheadMode,
    val catchNowPulse: Long,
    val uiState: StudioUiState = StudioUiState(),
    val cellProgress: Map<Long, Float> = emptyMap()
)

data class ArrangerTrackClipActions(
    val onAddTrackClick: () -> Unit,
    val onSelectTrack: (Long) -> Unit,
    val onToggleTrackMultiSelect: (Long) -> Unit,
    val onSelectAllTracks: (Boolean) -> Unit,
    val onInvertTrackSelection: () -> Unit,
    val onUpdateTrack: (Long, (TrackEntity) -> TrackEntity) -> Unit,
    val onDuplicateTrack: (Long, Boolean) -> Unit,
    val onReorderTrack: (Long, Boolean) -> Unit,
    val onDeleteTrack: (Long) -> Unit,
    val onCreateTrackStack: (TrackStackType) -> Unit,
    val onConvertFolderToSumming: (Long) -> Unit,
    val onFlattenTrackStack: (Long) -> Unit,
    val onSaveCustomPatch: (String) -> Unit,
    val onClearOrRecallSolo: () -> Unit,
    val onUpdateHeaderConfig: ((TrackHeaderConfig) -> TrackHeaderConfig) -> Unit,
    val onSetFunctionMode: (TracksFunctionMode) -> Unit,
    val onSetCopyModifier: (Boolean) -> Unit,
    val onToggleShowOutputTrack: () -> Unit,
    val onSetCatchPlayheadMode: (CatchPlayheadMode) -> Unit,
    val onCatchPlayheadNow: () -> Unit,
    val onOpenTrackSearch: () -> Unit,
    val onSelectClip: (Long, Long) -> Unit,
    val onOpenClipInPianoRoll: (Long, Long) -> Unit,
    val onCreateClip: (Long, Double) -> Unit,
    val onMoveClip: (MidiClipEntity, Double) -> Unit,
    val onResizeClip: (MidiClipEntity, Double) -> Unit,
    val onSplitClipAtBeat: (MidiClipEntity, Double) -> Unit,
    val onDuplicateSelectedClip: () -> Unit,
    val onSplitSelectedClip: () -> Unit,
    val onDeleteSelectedClip: () -> Unit,
    val onCycleClipColor: (MidiClipEntity) -> Unit = {},
    val onSetClipColor: (MidiClipEntity, Int) -> Unit = { _, _ -> },
    val onSeekToBeat: (Double) -> Unit,
    val onUpdateLoopRange: (Double, Double) -> Unit,
    val onUpdateProjectEndBars: (Int) -> Unit,
    val onZoomChange: (Float) -> Unit,
    val waveformProvider: (String) -> FloatArray? = { null },
    val onOpenVocalPitchEditor: (Long) -> Unit = {},
    val onToggleFreezeTrack: (Long) -> Unit = {}
)

@Composable
fun ArrangerView(
    state: ArrangerViewState,
    playheadBeatProvider: () -> Double,
    actions: ArrangerTrackClipActions,
    workspaceActions: ArrangerWorkspaceActions = ArrangerWorkspaceActions(),
    regionActions: ArrangerRegionActions = ArrangerRegionActions(),
    topBarClearanceDp: Dp = 66.dp,
    bottomBarClearanceDp: Dp = 74.dp,
    modifier: Modifier = Modifier
) {
    val snapshot = state.snapshot
    val isPlaying = state.isPlaying
    val selectedTrackId = state.selectedTrackId
    val selectedClipId = state.selectedClipId
    val zoomX = state.zoomX
    val meterLevels = state.meterLevels
    val headerConfig = state.headerConfig
    val functionMode = state.functionMode
    val isCopyModifierActive = state.isCopyModifierActive
    val selectedTrackIds = state.selectedTrackIds
    val anyTrackSoloed = state.anyTrackSoloed
    val hasSavedSolo = state.hasSavedSolo
    val showOutputTrack = state.showOutputTrack
    val catchPlayheadMode = state.catchPlayheadMode
    val catchNowPulse = state.catchNowPulse
    val uiState = state.uiState
    val cellProgress = state.cellProgress

    val onAddTrackClick = actions.onAddTrackClick
    val onSelectTrack = actions.onSelectTrack
    val onToggleTrackMultiSelect = actions.onToggleTrackMultiSelect
    val onSelectAllTracks = actions.onSelectAllTracks
    val onInvertTrackSelection = actions.onInvertTrackSelection
    val onUpdateTrack = actions.onUpdateTrack
    val onDuplicateTrack = actions.onDuplicateTrack
    val onReorderTrack = actions.onReorderTrack
    val onDeleteTrack = actions.onDeleteTrack
    val onCreateTrackStack = actions.onCreateTrackStack
    val onConvertFolderToSumming = actions.onConvertFolderToSumming
    val onFlattenTrackStack = actions.onFlattenTrackStack
    val onSaveCustomPatch = actions.onSaveCustomPatch
    val onClearOrRecallSolo = actions.onClearOrRecallSolo
    val onUpdateHeaderConfig = actions.onUpdateHeaderConfig
    val onSetFunctionMode = actions.onSetFunctionMode
    val onSetCopyModifier = actions.onSetCopyModifier
    val onToggleShowOutputTrack = actions.onToggleShowOutputTrack
    val onSetCatchPlayheadMode = actions.onSetCatchPlayheadMode
    val onCatchPlayheadNow = actions.onCatchPlayheadNow
    val onOpenTrackSearch = actions.onOpenTrackSearch
    val onSelectClip = actions.onSelectClip
    val onOpenClipInPianoRoll = actions.onOpenClipInPianoRoll
    val onCreateClip = actions.onCreateClip
    val onMoveClip = actions.onMoveClip
    val onResizeClip = actions.onResizeClip
    val onSplitClipAtBeat = actions.onSplitClipAtBeat
    val onDuplicateSelectedClip = actions.onDuplicateSelectedClip
    val onSplitSelectedClip = actions.onSplitSelectedClip
    val onDeleteSelectedClip = actions.onDeleteSelectedClip
    val onCycleClipColor = actions.onCycleClipColor
    val onSetClipColor = actions.onSetClipColor
    val onSeekToBeat = actions.onSeekToBeat
    val onUpdateLoopRange = actions.onUpdateLoopRange
    val onUpdateProjectEndBars = actions.onUpdateProjectEndBars
    val onZoomChange = actions.onZoomChange
    val waveformProvider = actions.waveformProvider

    val beatsPerBar = snapshot.project.timeSigNumerator.coerceAtLeast(2)
    val totalBars = maxOf(24, snapshot.project.projectEndBars + 8)
    val totalBeats = totalBars * beatsPerBar
    val beatWidthDp: Dp = (36f * zoomX).dp
    val timelineWidthDp: Dp = beatWidthDp * totalBeats
    val rowHeightDp: Dp = uiState.trackRowHeightDp.dp
    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.toPx() }

    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()
    val textMeasurer = rememberTextMeasurer()
    val scrollScope = rememberCoroutineScope()

    val currentZoomX by rememberUpdatedState(zoomX)
    val currentRowHeight by rememberUpdatedState(uiState.trackRowHeightDp)
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)
    val currentOnRowHeightChange by rememberUpdatedState(workspaceActions.onRowHeightChange)

    // Filter out child tracks of collapsed stacks
    val collapsedStackIds = remember(snapshot.tracks) {
        snapshot.tracks.filter { it.track.isStackMaster && it.track.isStackCollapsed }.map { it.track.id }.toSet()
    }
    val visibleTracks = remember(snapshot.tracks, collapsedStackIds) {
        snapshot.tracks.filter { it.track.stackParentId == null || it.track.stackParentId !in collapsedStackIds }
    }

    // Automatic & Manual Catch Playhead (Guide pp. 28-29)
    LaunchedEffect(isPlaying, catchPlayheadMode, catchNowPulse) {
        if (catchNowPulse > 0L) {
            val phPx = (playheadBeatProvider() * beatPx).toInt()
            horizontalScroll.scrollTo((phPx - 140).coerceAtLeast(0))
        }
        if (isPlaying && catchPlayheadMode == CatchPlayheadMode.AUTOMATIC) {
            while (true) {
                val phPx = (playheadBeatProvider() * beatPx).toInt()
                val cur = horizontalScroll.value
                if (phPx < cur || phPx > cur + 520) {
                    horizontalScroll.scrollTo((phPx - 140).coerceAtLeast(0))
                }
                kotlinx.coroutines.delay(90)
            }
        }
    }

    var showCustomizeHeadersDialog by remember { mutableStateOf(false) }
    var renameTrackId by remember { mutableStateOf<Long?>(null) }
    var contextMenuClip by remember { mutableStateOf<MidiClipEntity?>(null) }
    var radialMenuTarget by remember { mutableStateOf<Triple<Long, MidiClipEntity, androidx.compose.ui.geometry.Offset>?>(null) }
    var radialHoveredSector by remember { mutableStateOf<RadialClipAction?>(null) }
    var radialColorSubmenuOpen by remember { mutableStateOf(false) }
    var emptyTrackMenuTarget by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    val arrangerHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    val snapLabel = remember(uiState.tracksSnapToGrid, uiState.tracksSnapAuto, uiState.tracksSnapAutoMode, uiState.tracksSnapManualValue) {
        when {
            !uiState.tracksSnapToGrid -> "Off"
            uiState.tracksSnapAuto -> "Auto"
            else -> uiState.tracksSnapManualValue.label
        }
    }

    var topStickyHeaderHeightPx by remember { mutableStateOf(0) }
    var timelineBoxRootOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val topContentSpacerDp = remember(topStickyHeaderHeightPx, topBarClearanceDp, density) {
        if (topStickyHeaderHeightPx > 0) {
            topBarClearanceDp + with(density) { topStickyHeaderHeightPx.toDp() }
        } else {
            topBarClearanceDp + 78.dp
        }
    }

    Box(modifier = modifier.fillMaxSize().background(StudioObsidian)) {
        // Full-bleed Track List + Live Loops Grid / Timeline Canvas (slides visibly underneath top & bottom glass bars!)
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(ARRANGER_TRACK_HEADER_WIDTH)
                    .fillMaxHeight()
                    .background(StudioGraphite)
                    .verticalScroll(verticalScroll)
            ) {
                Spacer(modifier = Modifier.height(topContentSpacerDp))
                if (uiState.mainWorkspaceView == MainWorkspaceView.LIVE_LOOPS) {
                    // Spacer matching Live Loops top mode toolbar height
                    Box(
                        modifier = Modifier.fillMaxWidth().height(34.dp).background(StudioPanel).border(0.5.dp, StudioBorder).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("LIVE LOOPS (${visibleTracks.size})", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                    }
                }
                visibleTracks.forEach { trackDetails ->
                    val tr = trackDetails.track
                    val targetClipIdForHeader = if (tr.automationTargetEnum == AutomationTarget.REGION) {
                        trackDetails.clips.firstOrNull { it.clip.id == selectedClipId }?.clip?.id
                            ?: trackDetails.clips.firstOrNull()?.clip?.id
                    } else null
                    val autoValAtPlayhead = remember(snapshot.automationLanes, tr.id, targetClipIdForHeader, tr.visibleAutomationParam, uiState.isTrackAutomationView) {
                        if (!uiState.isTrackAutomationView) {
                            AutomationParams.defaultNormalizedValue(tr.visibleAutomationParam)
                        } else {
                            val lane = snapshot.automationLanes.firstOrNull {
                                it.trackId == tr.id && it.clipId == targetClipIdForHeader && it.parameterId == tr.visibleAutomationParam
                            }
                            val pts = AutomationEngine.parsePoints(lane?.pointsJson)
                            AutomationEngine.evaluatePointsAtBeat(pts, playheadBeatProvider())
                                ?: AutomationParams.defaultNormalizedValue(tr.visibleAutomationParam)
                        }
                    }
                    ArrangerTrackHeader(
                        trackDetails = trackDetails,
                        rowHeightDp = rowHeightDp,
                        isSelected = tr.id == selectedTrackId,
                        isSelectMode = functionMode == TracksFunctionMode.SELECT,
                        isMultiSelected = tr.id in selectedTrackIds,
                        headerConfig = headerConfig,
                        meterLevel = meterLevels[tr.id] ?: StereoPeakLevel(),
                        isTrackAutomationView = uiState.isTrackAutomationView,
                        autoValueAtPlayhead = autoValAtPlayhead,
                        onToggleAutoTarget = {
                            val next = if (tr.automationTargetEnum == AutomationTarget.TRACK) AutomationTarget.REGION else AutomationTarget.TRACK
                            workspaceActions.onToggleTrackAutoTarget(tr.id, next)
                        },
                        onSetAutoMode = { m -> workspaceActions.onSetTrackAutoMode(tr.id, m) },
                        onSetAutoParam = { p -> workspaceActions.onSetTrackAutoParam(tr.id, p) },
                        onSelect = {
                            if (functionMode == TracksFunctionMode.SELECT) onToggleTrackMultiSelect(tr.id)
                            else onSelectTrack(tr.id)
                        },
                        onUpdateTrack = { fn -> onUpdateTrack(tr.id, fn) },
                        onToggleFreeze = { actions.onToggleFreezeTrack(tr.id) },
                        onRename = { renameTrackId = tr.id },
                        onDuplicate = { withContent -> onDuplicateTrack(tr.id, withContent) },
                        onMoveUp = { onReorderTrack(tr.id, true) },
                        onMoveDown = { onReorderTrack(tr.id, false) },
                        onConvertToSumming = { onConvertFolderToSumming(tr.id) },
                        onFlattenStack = { onFlattenTrackStack(tr.id) },
                        onSavePatch = { onSelectTrack(tr.id); onSaveCustomPatch("${tr.name} Patch") },
                        onDelete = { onDeleteTrack(tr.id) }
                    )
                }

                // Optional Output Track Header (Guide p. 51)
                if (showOutputTrack && uiState.mainWorkspaceView != MainWorkspaceView.LIVE_LOOPS) {
                    val mLvl = meterLevels[MASTER_BUS_ID] ?: StereoPeakLevel()
                    Row(
                        modifier = Modifier.fillMaxWidth().height(rowHeightDp).background(StudioObsidian)
                            .border(0.8.dp, StudioCyan.copy(alpha = 0.6f)).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Stereo Out", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
                            Text("Master Output", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                        }
                        Box(Modifier.width(34.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(StudioPanel)) {
                            Box(Modifier.fillMaxWidth(maxOf(mLvl.left, mLvl.right).coerceIn(0f, 1f)).fillMaxHeight().background(StudioCyan))
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp + bottomBarClearanceDp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onLongPress = {
                                    arrangerHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    onAddTrackClick()
                                }
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 14.dp)
                        .testTag("empty_tracks_long_press_area"),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Text(
                        text = "Зажмите, чтобы создать дорожку",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp),
                        color = StudioTextMuted.copy(alpha = 0.65f)
                    )
                }
            }

            // Live Loops Grid Pane (full width in LIVE_LOOPS mode, 45% width in SPLIT mode)
            if (uiState.mainWorkspaceView == MainWorkspaceView.LIVE_LOOPS || uiState.mainWorkspaceView == MainWorkspaceView.SPLIT) {
                LiveLoopsGridView(
                    tracks = visibleTracks,
                    cells = snapshot.liveLoopCells,
                    rowHeightDp = rowHeightDp,
                    verticalScrollState = verticalScroll,
                    liveLoopsMode = uiState.liveLoopsMode,
                    quantizeStart = uiState.liveLoopsQuantizeStart,
                    smartPickup = uiState.liveLoopsSmartPickup,
                    activeCellsByTrack = uiState.activeLiveCellsByTrack,
                    queuedCellsByTrack = uiState.queuedLiveCellsByTrack,
                    tracksUsingLiveLoops = uiState.tracksUsingLiveLoops,
                    recordingCellId = uiState.recordingLiveCellId,
                    selectedCellIds = uiState.selectedLiveCellIds,
                    cellProgress = cellProgress,
                    showDividerColumn = uiState.mainWorkspaceView == MainWorkspaceView.SPLIT,
                    onSetMode = workspaceActions.onSetLiveLoopsMode,
                    onSetQuantizeStart = workspaceActions.onSetLiveLoopsQuantizeStart,
                    onToggleSmartPickup = workspaceActions.onToggleLiveLoopsSmartPickup,
                    onTriggerCell = workspaceActions.onTriggerCell,
                    onCreateEmptyCell = workspaceActions.onCreateEmptyCell,
                    onConvertCellToMidi = workspaceActions.onConvertCellToMidi,
                    onDeleteCell = workspaceActions.onDeleteCell,
                    onTriggerScene = workspaceActions.onTriggerScene,
                    onCopySceneToPlayhead = workspaceActions.onCopySceneToPlayhead,
                    onTriggerAllQueued = workspaceActions.onTriggerAllQueued,
                    onStopTrackCell = workspaceActions.onStopTrackCell,
                    onStopAllCells = workspaceActions.onStopAllCells,
                    onToggleTrackActivation = workspaceActions.onToggleTrackActivation,
                    onToggleAllTracksActivation = workspaceActions.onToggleAllTracksActivation,
                    multiSelectMode = uiState.liveLoopsMultiSelectMode,
                    selectedSceneIndices = uiState.selectedLiveSceneIndices,
                    hasCellClipboard = uiState.liveCellMultiClipboard.isNotEmpty() || uiState.liveCellClipboard != null,
                    onToggleMultiSelect = workspaceActions.onToggleLiveLoopsMultiSelect,
                    onConditionalSelectCells = workspaceActions.onConditionalSelectCells,
                    onCopyCells = workspaceActions.onCopyCells,
                    onPasteCellsAt = workspaceActions.onPasteCellsAt,
                    onMuteSelectedCells = workspaceActions.onMuteSelectedCells,
                    onNormalizeSelectedCells = workspaceActions.onNormalizeSelectedCells,
                    onOpenBounceCellsDialog = workspaceActions.onOpenBounceCellsDialog,
                    onOpenCellInEditor = workspaceActions.onOpenCellInEditor,
                    onSelectScene = workspaceActions.onSelectScene,
                    onCopyPlayingCellsToScene = workspaceActions.onCopyPlayingCellsToScene,
                    onReorderScene = workspaceActions.onReorderScene,
                    onDuplicateScene = workspaceActions.onDuplicateScene,
                    onInsertEmptyScene = workspaceActions.onInsertEmptyScene,
                    onDeleteScene = workspaceActions.onDeleteScene,
                    modifier = Modifier
                        .weight(if (uiState.mainWorkspaceView == MainWorkspaceView.SPLIT) 0.45f else 1f)
                        .fillMaxHeight()
                        .padding(top = topContentSpacerDp)
                )
            }

            // Tracks Timeline Pane (full width in TRACKS mode, 55% width in SPLIT mode)
            if (uiState.mainWorkspaceView == MainWorkspaceView.TRACKS || uiState.mainWorkspaceView == MainWorkspaceView.SPLIT) {
                fun executeRadialClipAction(trackId: Long, clip: MidiClipEntity, action: RadialClipAction) {
                    if (action == RadialClipAction.COLOR) {
                        radialHoveredSector = null
                        radialColorSubmenuOpen = true
                        return
                    }
                    radialMenuTarget = null
                    radialHoveredSector = null
                    radialColorSubmenuOpen = false
                    when (action) {
                        RadialClipAction.EDIT -> onOpenClipInPianoRoll(trackId, clip.id)
                        RadialClipAction.VOCAL_PITCH -> actions.onOpenVocalPitchEditor(clip.id)
                        RadialClipAction.DUPLICATE -> onDuplicateSelectedClip()
                        RadialClipAction.SPLIT -> onSplitSelectedClip()
                        RadialClipAction.MUTE -> regionActions.onToggleMuteSelected()
                        RadialClipAction.COLOR -> {}
                        RadialClipAction.DELETE -> onDeleteSelectedClip()
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(if (uiState.mainWorkspaceView == MainWorkspaceView.SPLIT) 0.55f else 1f)
                        .fillMaxHeight()
                        .onGloballyPositioned { coords ->
                            timelineBoxRootOffset = coords.positionInRoot()
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    var prevDx = 0f; var prevDy = 0f; var prevSpan = 0f; var wasPinching = false
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.size >= 2) {
                                            val p1 = pressed[0].position; val p2 = pressed[1].position
                                            val dx = abs(p1.x - p2.x)
                                            val dy = abs(p1.y - p2.y)
                                            val span = hypot(dx, dy)
                                            if (wasPinching && prevSpan > 24f && span > 24f) {
                                                if (dy > dx * 1.35f && prevDy > 18f) {
                                                    val vFactor = (dy / prevDy).coerceIn(0.88f, 1.14f)
                                                    currentOnRowHeightChange((currentRowHeight * vFactor).coerceIn(58f, 150f))
                                                } else {
                                                    val factor = (span / prevSpan).coerceIn(0.85f, 1.18f)
                                                    val oldZoom = currentZoomX
                                                    val newZoom = (oldZoom * factor).coerceIn(0.45f, 3.0f)
                                                    if (abs(newZoom - oldZoom) > 0.002f) {
                                                        val midX = (p1.x + p2.x) * 0.5f
                                                        val target = ((horizontalScroll.value + midX) * (newZoom / oldZoom) - midX).roundToInt().coerceAtLeast(0)
                                                        currentOnZoomChange(newZoom)
                                                        scrollScope.launch { horizontalScroll.scrollTo(target) }
                                                    }
                                                }
                                            }
                                            prevDx = dx; prevDy = dy; prevSpan = span; wasPinching = true
                                            event.changes.forEach { it.consume() }
                                        } else if (wasPinching) {
                                            event.changes.forEach { it.consume() }
                                            if (pressed.isEmpty()) { wasPinching = false; prevSpan = 0f; prevDx = 0f; prevDy = 0f }
                                        }
                                    }
                                }
                            }
                            .verticalScroll(verticalScroll)
                            .horizontalScroll(horizontalScroll)
                    ) {
                        Column(modifier = Modifier.width(timelineWidthDp)) {
                            Spacer(modifier = Modifier.height(topContentSpacerDp))
                            Box(modifier = Modifier.width(timelineWidthDp)) {
                                TimelineLanesCanvas(
                                    tracks = visibleTracks,
                                    totalBeats = totalBeats,
                                    beatsPerBar = beatsPerBar,
                                    projectEndBars = snapshot.project.projectEndBars,
                                    beatWidthDp = beatWidthDp,
                                    timelineWidthDp = timelineWidthDp,
                                    playheadBeatProvider = playheadBeatProvider,
                                    loopStartBeat = snapshot.project.loopStartBeat,
                                    loopEndBeat = snapshot.project.loopEndBeat,
                                    isLoopEnabled = snapshot.project.isLoopEnabled,
                                    selectedClipId = selectedClipId,
                                    functionMode = functionMode,
                                    isCopyModifierActive = isCopyModifierActive,
                                    showOutputTrack = showOutputTrack,
                                    textMeasurer = textMeasurer,
                                    onSelectClip = onSelectClip,
                                    onOpenClipInPianoRoll = onOpenClipInPianoRoll,
                                    onCreateClip = onCreateClip,
                                    onMoveClip = onMoveClip,
                                    onResizeClip = onResizeClip,
                                    onSplitClipAtBeat = onSplitClipAtBeat,
                                    rowHeightDp = rowHeightDp,
                                    selectedClipIds = uiState.selectedClipIds,
                                    waveformProvider = waveformProvider,
                                    onLongPressClip = { tid, clip, canvasPos ->
                                        val topOffsetPx = with(density) { topContentSpacerDp.toPx() }
                                        val viewportPos = androidx.compose.ui.geometry.Offset(
                                            x = canvasPos.x - horizontalScroll.value,
                                            y = canvasPos.y + topOffsetPx - verticalScroll.value
                                        )
                                        radialHoveredSector = null
                                        radialColorSubmenuOpen = false
                                        radialMenuTarget = Triple(tid, clip, timelineBoxRootOffset + viewportPos)
                                    },
                                    onRadialDragSectorChange = { sector -> radialHoveredSector = sector },
                                    onRadialDragRelease = { sector ->
                                        val target = radialMenuTarget
                                        if (target != null && sector != null) {
                                            executeRadialClipAction(target.first, target.second, sector)
                                        }
                                    },
                                    onLongPressEmptyTrack = { tid, beat -> emptyTrackMenuTarget = tid to beat },
                                    onLongPressEmptyArea = {
                                        arrangerHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        onAddTrackClick()
                                    }
                                )

                                // Transparent Interactive Automation Curves Overlay (Logic Pro Guide pp. 363-384)
                                if (uiState.isTrackAutomationView) {
                                    Column(modifier = Modifier.width(timelineWidthDp)) {
                                        visibleTracks.forEach { trackDetails ->
                                            val tr = trackDetails.track
                                            val paramId = tr.visibleAutomationParam
                                            val targetClipId = if (tr.automationTargetEnum == AutomationTarget.REGION) {
                                                trackDetails.clips.firstOrNull { it.clip.id == selectedClipId }?.clip?.id
                                                    ?: trackDetails.clips.firstOrNull()?.clip?.id
                                            } else null
                                            val lane = snapshot.automationLanes.firstOrNull {
                                                it.trackId == tr.id && it.clipId == targetClipId && it.parameterId == paramId
                                            }
                                            val pts = remember(lane?.pointsJson) { AutomationEngine.parsePoints(lane?.pointsJson) }
                                            val laneColor = if (tr.automationTargetEnum == AutomationTarget.REGION) StudioSoloAmber else trackColorForIndex(tr.colorIndex)
                                            Box(modifier = Modifier.fillMaxWidth().height(rowHeightDp)) {
                                                AutomationCurveCanvas(
                                                    trackId = tr.id,
                                                    paramId = paramId,
                                                    points = pts,
                                                    selectedPointIds = if (uiState.activeAutomationLaneTrackId == tr.id && uiState.activeAutomationLaneParam == paramId) uiState.selectedAutomationPointIds else emptySet(),
                                                    activeTool = uiState.automationTool,
                                                    beatWidthDp = beatWidthDp,
                                                    totalBeats = totalBeats,
                                                    accentColor = laneColor,
                                                    onAddOrMovePoint = { beat, normVal ->
                                                        workspaceActions.onAddOrMoveAutoPoint(tr.id, targetClipId, paramId, beat, normVal)
                                                    },
                                                    onMovePointById = { pid, beat, normVal ->
                                                        workspaceActions.onMoveAutoPointById(tr.id, targetClipId, paramId, pid, beat, normVal)
                                                    },
                                                    onAdjustCurve = { pid, cDelta, sDelta ->
                                                        workspaceActions.onAdjustAutoCurve(tr.id, targetClipId, paramId, pid, cDelta, sDelta)
                                                    },
                                                    onSelectPoint = { pid ->
                                                        workspaceActions.onSelectAutoPoint(tr.id, paramId, pid, uiState.automationSelectMode)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(bottomBarClearanceDp))
                        }
                    }

                    // Bitwig-Style Liquid Glass 6-Sector Radial Menu Overlay (hoisted to Layer 2 sibling!)
                    radialMenuTarget?.let { (tid, clip, anchorPx) ->
                        TimelineRadialMenuOverlay(
                            clip = clip,
                            anchorInContainerPx = anchorPx,
                            activeDragSector = radialHoveredSector,
                            showColorSubmenu = radialColorSubmenuOpen,
                            liquidGlassEnabled = uiState.appSettings.liquidGlassEnabled,
                            onExecuteAction = { action -> executeRadialClipAction(tid, clip, action) },
                            onOpenColorSubmenu = {
                                radialHoveredSector = null
                                radialColorSubmenuOpen = true
                            },
                            onCloseColorSubmenu = {
                                radialColorSubmenuOpen = false
                            },
                            onSelectClipColor = { colorIndex ->
                                onSetClipColor(clip, colorIndex)
                                radialColorSubmenuOpen = false
                                radialMenuTarget = null
                                radialHoveredSector = null
                            },
                            onDismiss = {
                                radialColorSubmenuOpen = false
                                radialMenuTarget = null
                                radialHoveredSector = null
                            }
                        )
                    }
                }
            }
        }

        // Translucent Top Sticky Controls positioned cleanly below floating TopTransportBar so scrolled tracks slide behind both!
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topBarClearanceDp)
                .onGloballyPositioned { coords ->
                    if (coords.size.height != topStickyHeaderHeightPx) {
                        topStickyHeaderHeightPx = coords.size.height
                    }
                }
        ) {
            ArrangerSubToolbar(
                workspaceView = uiState.mainWorkspaceView,
                showGlobalTracks = uiState.showGlobalTracks,
                snapLabel = snapLabel,
                tracksSnapToGrid = uiState.tracksSnapToGrid,
                tracksSnapAuto = uiState.tracksSnapAuto,
                tracksSnapAutoMode = uiState.tracksSnapAutoMode,
                tracksSnapManualValue = uiState.tracksSnapManualValue,
                hasSelectedClip = selectedClipId != null,
                functionMode = functionMode,
                isCopyModifierActive = isCopyModifierActive,
                selectedTrackCount = selectedTrackIds.size,
                showOutputTrack = showOutputTrack,
                catchPlayheadMode = catchPlayheadMode,
                onSetWorkspaceView = workspaceActions.onSetWorkspaceView,
                onToggleGlobalTracks = workspaceActions.onToggleGlobalTracks,
                onSetSnapToGrid = workspaceActions.onSetSnapToGrid,
                onSetSnapAutoMode = workspaceActions.onSetSnapAutoMode,
                onSetSnapManualValue = workspaceActions.onSetSnapManualValue,
                onAddTrackClick = onAddTrackClick,
                onCreateClipOnSelected = {
                    val tid = selectedTrackId ?: visibleTracks.firstOrNull()?.track?.id
                    if (tid != null) onCreateClip(tid, floor(playheadBeatProvider()))
                },
                onOpenSelectedClip = {
                    val sel = snapshot.tracks.firstNotNullOfOrNull { t ->
                        t.clips.firstOrNull { it.clip.id == selectedClipId }?.let { t.track.id to it.clip.id }
                    }
                    if (sel != null) onOpenClipInPianoRoll(sel.first, sel.second)
                },
                onSetFunctionMode = onSetFunctionMode,
                onSetCopyModifier = onSetCopyModifier,
                onSelectAllTracks = onSelectAllTracks,
                onInvertTrackSelection = onInvertTrackSelection,
                onCreateStack = onCreateTrackStack,
                onDuplicateClip = onDuplicateSelectedClip,
                onSplitClip = onSplitSelectedClip,
                onDeleteClip = onDeleteSelectedClip,
                onCatchModeChange = onSetCatchPlayheadMode,
                onCatchNow = onCatchPlayheadNow,
                onOpenCustomizeHeaders = { showCustomizeHeadersDialog = true },
                onOpenTrackSearch = onOpenTrackSearch,
                onToggleShowOutputTrack = onToggleShowOutputTrack,
                regionActions = regionActions,
                isTrackAutomationView = uiState.isTrackAutomationView,
                onToggleTrackAutomationView = workspaceActions.onToggleTrackAutomationView,
                onZoomIn = { onZoomChange(zoomX + 0.25f) },
                onZoomOut = { onZoomChange(zoomX - 0.25f) }
            )

            // Tracks Area Automation Toolbar when Automation View ('A') is active
            if (uiState.isTrackAutomationView && uiState.mainWorkspaceView != MainWorkspaceView.LIVE_LOOPS) {
                AutomationToolbarBar(
                    activeTool = uiState.automationTool,
                    selectMode = uiState.automationSelectMode,
                    copyMode = uiState.automationCopyMode,
                    steppedMode = uiState.automationSteppedMode,
                    snapBeats = uiState.automationSnapBeats,
                    moveWithRegions = uiState.moveAutomationWithRegions,
                    hasClipboard = uiState.automationClipboard.isNotEmpty(),
                    hasSelectedClip = selectedClipId != null,
                    onSelectTool = workspaceActions.onSetAutomationTool,
                    onToggleSelectMode = workspaceActions.onToggleAutomationSelectMode,
                    onToggleCopyMode = workspaceActions.onToggleAutomationCopyMode,
                    onToggleSteppedMode = workspaceActions.onToggleAutomationSteppedMode,
                    onSetSnapBeats = workspaceActions.onSetAutomationSnapBeats,
                    onSetMoveWithRegions = workspaceActions.onSetMoveAutomationWithRegions,
                    onCreateBorderPoints = workspaceActions.onCreate2PointsAtBorders,
                    onCutPoints = { workspaceActions.onCopyAutomationPoints(true) },
                    onCopyPoints = { workspaceActions.onCopyAutomationPoints(false) },
                    onPastePoints = workspaceActions.onPasteAutomationPoints,
                    onDeleteVisible = workspaceActions.onDeleteVisibleAutomation,
                    onDeleteTrack = workspaceActions.onDeleteTrackAutomation,
                    onDeleteAll = workspaceActions.onDeleteAllAutomation
                )
            }

            // Sticky Ruler Row + Clear/Recall Solo button (translucent so scrolled tracks glow beneath)
            if (uiState.mainWorkspaceView != MainWorkspaceView.LIVE_LOOPS) {
                Row(modifier = Modifier.fillMaxWidth().height(ARRANGER_RULER_HEIGHT).background(Color(0xD20C121D))) {
                    Row(
                        modifier = Modifier.width(ARRANGER_TRACK_HEADER_WIDTH).fillMaxHeight().background(Color(0xD8111826))
                            .border(0.5.dp, StudioBorder).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("ДОРОЖКИ (${visibleTracks.size})", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                        if (anyTrackSoloed || hasSavedSolo) {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(4.dp))
                                    .background(if (anyTrackSoloed) StudioSoloAmber else StudioObsidian)
                                    .border(1.dp, StudioSoloAmber, RoundedCornerShape(4.dp))
                                    .clickable(onClick = onClearOrRecallSolo)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("clear_recall_solo_btn")
                            ) {
                                Text(
                                    text = if (anyTrackSoloed) "S ×" else "S ↺",
                                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = if (anyTrackSoloed) Color.Black else StudioSoloAmber
                                )
                            }
                        }
                    }

                    TimelineMeasureRuler(
                        totalBeats = totalBeats,
                        beatsPerBar = beatsPerBar,
                        projectEndBars = snapshot.project.projectEndBars,
                        beatWidthDp = beatWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        playheadBeatProvider = playheadBeatProvider,
                        loopStartBeat = snapshot.project.loopStartBeat,
                        loopEndBeat = snapshot.project.loopEndBeat,
                        isLoopEnabled = snapshot.project.isLoopEnabled,
                        horizontalScroll = horizontalScroll,
                        textMeasurer = textMeasurer,
                        onSeekToBeat = onSeekToBeat,
                        onUpdateLoopRange = onUpdateLoopRange,
                        onUpdateProjectEndBars = onUpdateProjectEndBars,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }

                // Collapsible Logic Pro 5-Track Global Tracks Area
                if (uiState.showGlobalTracks) {
                    GlobalTracksPanel(
                        project = snapshot.project,
                        markers = snapshot.markers,
                        selectedMarkerId = uiState.selectedMarkerId,
                        timeSignatures = snapshot.timeSignatures,
                        chords = snapshot.chords,
                        selectedChordIds = uiState.selectedChordIds,
                        singleMode = uiState.globalTracksSingleMode,
                        activeSingleTrack = uiState.activeSingleGlobalTrack,
                        visibleTracks = uiState.visibleGlobalTracks,
                        headerWidthDp = ARRANGER_TRACK_HEADER_WIDTH,
                        beatWidthDp = beatWidthDp,
                        totalBeats = totalBeats,
                        horizontalScroll = horizontalScroll,
                        onToggleSingleMode = workspaceActions.onToggleGlobalSingleMode,
                        onSetActiveSingleTrack = workspaceActions.onSetGlobalSingleTrack,
                        onToggleVisibleTrack = workspaceActions.onToggleGlobalVisibleTrack,
                        onAddMarker = workspaceActions.onAddMarker,
                        onSelectMarker = workspaceActions.onSelectMarker,
                        onSetCycleToMarker = workspaceActions.onSetCycleToMarker,
                        onDeleteMarker = workspaceActions.onDeleteMarker,
                        onAddTempoEvent = workspaceActions.onAddTempoEvent,
                        onDeleteTempoEvent = workspaceActions.onDeleteTempoEvent,
                        onAddTimeSignature = workspaceActions.onAddTimeSig,
                        onDeleteTimeSignature = workspaceActions.onDeleteTimeSig,
                        onAddKeySignature = workspaceActions.onAddKeySig,
                        onDeleteKeySignature = workspaceActions.onDeleteKeySig,
                        onAddChordAtPlayhead = workspaceActions.onAddChordAtPlayhead,
                        onTapChord = { ch ->
                            workspaceActions.onSelectChord(ch.id, false)
                            workspaceActions.onEditChord(ch.id)
                        },
                        onReplaceTempoByAverage = workspaceActions.onReplaceTempoByAverage,
                        onExtendTempoLeft = workspaceActions.onExtendTempoLeft,
                        onCycleTempoCurve = workspaceActions.onCycleTempoCurve
                    )
                }
            }
        }
    }

    if (showCustomizeHeadersDialog) {
        CustomizeTrackHeaderDialog(config = headerConfig, onUpdate = onUpdateHeaderConfig, onDismiss = { showCustomizeHeadersDialog = false })
    }

    contextMenuClip?.let { clip ->
        RegionContextMenuDialog(
            clip = clip,
            hasClipboard = uiState.clipClipboard.isNotEmpty(),
            actions = regionActions,
            onDismiss = { contextMenuClip = null }
        )
    }

    emptyTrackMenuTarget?.let { (tid, beat) ->
        EmptyTrackContextMenuDialog(
            trackId = tid,
            beat = beat,
            hasClipboard = uiState.clipClipboard.isNotEmpty(),
            actions = regionActions,
            onDismiss = { emptyTrackMenuTarget = null }
        )
    }

    renameTrackId?.let { tid ->
        val idx = snapshot.tracks.indexOfFirst { it.track.id == tid }
        val tr = snapshot.tracks.getOrNull(idx)?.track
        if (tr != null) {
            var draft by remember(tid) { mutableStateOf(tr.name) }
            StudioGlassAlertDialog(
                onDismissRequest = { renameTrackId = null },
                accentRim = StudioCyan,
                title = { Text("Переименовать дорожку (#${idx + 1})") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = idx > 0,
                                onClick = {
                                    if (draft.isNotBlank()) onUpdateTrack(tid) { it.copy(name = draft.trim()) }
                                    renameTrackId = snapshot.tracks[idx - 1].track.id
                                }
                            ) { Text("← Пред.") }
                            OutlinedButton(
                                enabled = idx < snapshot.tracks.lastIndex,
                                onClick = {
                                    if (draft.isNotBlank()) onUpdateTrack(tid) { it.copy(name = draft.trim()) }
                                    renameTrackId = snapshot.tracks[idx + 1].track.id
                                }
                            ) { Text("След. →") }
                        }
                    }
                },
                confirmButton = { Button(onClick = { if (draft.isNotBlank()) onUpdateTrack(tid) { it.copy(name = draft.trim()) }; renameTrackId = null }) { Text("Готово") } },
                dismissButton = { OutlinedButton(onClick = { renameTrackId = null }) { Text("Отмена") } }
            )
        }
    }
}

@Composable
private fun ArrangerSubToolbar(
    workspaceView: MainWorkspaceView,
    showGlobalTracks: Boolean,
    snapLabel: String,
    tracksSnapToGrid: Boolean,
    tracksSnapAuto: Boolean,
    tracksSnapAutoMode: TracksSnapAutoMode,
    tracksSnapManualValue: TracksSnapValue,
    hasSelectedClip: Boolean,
    functionMode: TracksFunctionMode,
    isCopyModifierActive: Boolean,
    selectedTrackCount: Int,
    showOutputTrack: Boolean,
    catchPlayheadMode: CatchPlayheadMode,
    onSetWorkspaceView: (MainWorkspaceView) -> Unit,
    onToggleGlobalTracks: () -> Unit,
    onSetSnapToGrid: (Boolean) -> Unit,
    onSetSnapAutoMode: (TracksSnapAutoMode) -> Unit,
    onSetSnapManualValue: (TracksSnapValue) -> Unit,
    onAddTrackClick: () -> Unit,
    onCreateClipOnSelected: () -> Unit,
    onOpenSelectedClip: () -> Unit,
    onSetFunctionMode: (TracksFunctionMode) -> Unit,
    onSetCopyModifier: (Boolean) -> Unit,
    onSelectAllTracks: (Boolean) -> Unit,
    onInvertTrackSelection: () -> Unit,
    onCreateStack: (TrackStackType) -> Unit,
    onDuplicateClip: () -> Unit,
    onSplitClip: () -> Unit,
    onDeleteClip: () -> Unit,
    onCatchModeChange: (CatchPlayheadMode) -> Unit,
    onCatchNow: () -> Unit,
    onOpenCustomizeHeaders: () -> Unit,
    onOpenTrackSearch: () -> Unit,
    onToggleShowOutputTrack: () -> Unit,
    regionActions: ArrangerRegionActions,
    isTrackAutomationView: Boolean = false,
    onToggleTrackAutomationView: () -> Unit = {},
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit
) {
    var showSelectionMenu by remember { mutableStateOf(false) }
    var showFunctionsMenu by remember { mutableStateOf(false) }
    var showSnapMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .liquidGlassBar(accentTint = StudioCyan)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Workspace View Switcher: Live Loops Grid / Tracks / Split (Guide p. 180)
        val workspaceOptions = listOf(
            MainWorkspaceView.LIVE_LOOPS to "▦ Grid",
            MainWorkspaceView.TRACKS to "≡ Tracks",
            MainWorkspaceView.SPLIT to "▦|≡"
        )
        LiquidSlidingPillRow(
            options = workspaceOptions,
            selectedIndex = workspaceOptions.indexOfFirst { it.first == workspaceView }.coerceAtLeast(1),
            onSelect = { _, pair -> onSetWorkspaceView(pair.first) },
            accent = StudioCyan,
            equalWidth = false
        ) { _, pair, active ->
            Text(
                text = pair.second,
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                color = if (active) StudioCyan else StudioTextSecondary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("workspace_${pair.first.name.lowercase()}")
            )
        }

        // Global Tracks Toggle (Marker, Tempo, Signature, Key Sig, Chord — Guide pp. 396-400)
        Box(
            modifier = Modifier
                .height(28.dp)
                .liquidGlassCapsule(selected = showGlobalTracks, accent = StudioAapPurple)
                .appleBouncyClick(onClick = onToggleGlobalTracks)
                .padding(horizontal = 9.dp)
                .testTag("toggle_global_tracks_btn"),
            contentAlignment = Alignment.Center
        ) {
            Text(if (showGlobalTracks) "▲ Global" else "▼ Global", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (showGlobalTracks) StudioAapPurple else StudioTextSecondary)
        }

        // Track/Region Automation View Toggle ('A', Guide p. 363)
        Box(
            modifier = Modifier
                .height(28.dp)
                .liquidGlassCapsule(selected = isTrackAutomationView, accent = StudioSoloAmber)
                .appleBouncyClick(onClick = onToggleTrackAutomationView)
                .padding(horizontal = 9.dp)
                .testTag("toggle_track_automation_btn"),
            contentAlignment = Alignment.Center
        ) {
            Text("Авто", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (isTrackAutomationView) StudioSoloAmber else StudioTextSecondary)
        }

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        ToolbarChip(Icons.Default.Add, stringResource(R.string.track_add), StudioCyan, onAddTrackClick, "arranger_add_track")
        ToolbarChip(Icons.Default.Add, stringResource(R.string.clip_add), StudioTextPrimary, onCreateClipOnSelected, "arranger_add_clip")

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        // Function Buttons: Выбор, Обрезка, Петля, Разрез, Растянуть, Копия
        listOf(
            TracksFunctionMode.SELECT to "Выбор",
            TracksFunctionMode.TRIM to "Обрезка",
            TracksFunctionMode.LOOP to "Петля",
            TracksFunctionMode.SPLIT to "Разрез",
            TracksFunctionMode.STRETCH to "Раст."
        ).forEach { (m, lbl) ->
            val act = functionMode == m
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .liquidGlassCapsule(selected = act, accent = StudioCyan)
                    .appleBouncyClick { onSetFunctionMode(if (act) TracksFunctionMode.NORMAL else m) }
                    .padding(horizontal = 9.dp)
                    .testTag("func_${m.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) { Text(lbl, style = MonoReadoutSmall.copy(fontSize = 10.sp), color = if (act) StudioCyan else StudioTextSecondary) }
        }

        // Copy Modifier Button
        Box(
            modifier = Modifier
                .height(28.dp)
                .liquidGlassCapsule(selected = isCopyModifierActive, accent = StudioLoopIndigo)
                .appleBouncyClick { onSetCopyModifier(!isCopyModifierActive) }
                .padding(horizontal = 9.dp)
                .testTag("func_copy_modifier"),
            contentAlignment = Alignment.Center
        ) { Text("Копия", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (isCopyModifierActive) StudioLoopIndigo else StudioTextSecondary) }

        // Snap Pop-Up Menu
        Box {
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .liquidGlassCapsule(selected = tracksSnapToGrid, accent = StudioPlayGreen)
                    .appleBouncyClick { showSnapMenu = true }
                    .padding(horizontal = 9.dp)
                    .testTag("tracks_snap_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text("🧲 $snapLabel", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = if (tracksSnapToGrid) StudioPlayGreen else StudioTextMuted)
            }
            StudioGlassDropdownMenu(
                expanded = showSnapMenu,
                onDismissRequest = { showSnapMenu = false },
                title = "Привязка к сетке",
                accentRim = StudioPlayGreen
            ) {
                DropdownMenuItem(
                    text = { Text(if (tracksSnapToGrid) "Привязка к сетке: Вкл ✓" else "Привязка к сетке: Выкл") },
                    onClick = { showSnapMenu = false; onSetSnapToGrid(!tracksSnapToGrid) }
                )
                TracksSnapAutoMode.entries.forEach { am ->
                    val cur = tracksSnapToGrid && tracksSnapAuto && tracksSnapAutoMode == am
                    DropdownMenuItem(
                        text = { Text("Авто: ${am.label}${if (cur) " ✓" else ""}") },
                        onClick = { showSnapMenu = false; onSetSnapToGrid(true); onSetSnapAutoMode(am) }
                    )
                }
                TracksSnapValue.entries.forEach { sv ->
                    val cur = tracksSnapToGrid && !tracksSnapAuto && tracksSnapManualValue == sv
                    DropdownMenuItem(
                        text = { Text("Шаг: ${sv.label}${if (cur) " ✓" else ""}") },
                        onClick = { showSnapMenu = false; onSetSnapToGrid(true); onSetSnapManualValue(sv) }
                    )
                }
            }
        }

        if (functionMode == TracksFunctionMode.SELECT) {
            Box {
                ToolbarChip(Icons.Default.CheckBox, "Выбор ($selectedTrackCount)", StudioCyan, { showSelectionMenu = true }, "selection_menu_btn")
                StudioGlassDropdownMenu(
                    expanded = showSelectionMenu,
                    onDismissRequest = { showSelectionMenu = false },
                    title = "Выбор дорожек",
                    accentRim = StudioCyan
                ) {
                    DropdownMenuItem(text = { Text("Выбрать все дорожки") }, onClick = { showSelectionMenu = false; onSelectAllTracks(true) })
                    DropdownMenuItem(text = { Text("Инвертировать выбор") }, onClick = { showSelectionMenu = false; onInvertTrackSelection() })
                    DropdownMenuItem(text = { Text("Снять выделение") }, onClick = { showSelectionMenu = false; onSelectAllTracks(false) })
                }
            }
            Box {
                ToolbarChip(Icons.Default.MoreHoriz, "Стеки / Действия", StudioPlayGreen, { showFunctionsMenu = true }, "functions_menu_btn")
                StudioGlassDropdownMenu(
                    expanded = showFunctionsMenu,
                    onDismissRequest = { showFunctionsMenu = false },
                    title = "Стеки и действия",
                    accentRim = StudioPlayGreen
                ) {
                    DropdownMenuItem(text = { Text("Создать Summing Stack (шина + FX)") }, onClick = { showFunctionsMenu = false; onCreateStack(TrackStackType.SUMMING) })
                    DropdownMenuItem(text = { Text("Создать Folder Stack (VCA)") }, onClick = { showFunctionsMenu = false; onCreateStack(TrackStackType.FOLDER) })
                }
            }
        }

        if (hasSelectedClip) {
            Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))
            ToolbarChip(Icons.Default.Edit, "MIDI", StudioPlayGreen, onOpenSelectedClip, "arranger_edit_clip")
            ToolbarChip(Icons.Default.ContentCopy, "Дубль", StudioTextPrimary, onDuplicateClip, "arranger_duplicate_clip")
            ToolbarChip(Icons.Default.ContentCut, "Разрез", StudioTextPrimary, onSplitClip, "arranger_split_clip")
            ToolbarChip(Icons.Default.DeleteOutline, "Удал.", StudioMuteRed, onDeleteClip, "arranger_delete_clip")
        }

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        // More (...) Menu: Cycle Section Edits, Batch Region Tools, Catch Playhead, Track Headers, Track Search, Output Track
        Box {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .liquidGlassCapsule()
                    .appleBouncyClick { showMoreMenu = true }
                    .testTag("arranger_more_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MoreHoriz, contentDescription = "Меню области дорожек", tint = StudioTextPrimary, modifier = Modifier.size(17.dp))
            }
            StudioGlassDropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false },
                title = "Область дорожек",
                accentRim = StudioCyan
            ) {
                DropdownMenuItem(text = { Text("Разрезать все под курсором") }, onClick = { showMoreMenu = false; regionActions.onSplitAllUnderPlayhead() })
                DropdownMenuItem(text = { Text("Склеить выделенные") }, onClick = { showMoreMenu = false; regionActions.onJoinSelected() })
                DropdownMenuItem(text = { Text("Цикл: Повторить секцию") }, onClick = { showMoreMenu = false; regionActions.onCycleSectionOp("REPEAT") })
                DropdownMenuItem(text = { Text("Цикл: Вырезать секцию") }, onClick = { showMoreMenu = false; regionActions.onCycleSectionOp("CUT") })
                DropdownMenuItem(text = { Text("Цикл: Вставить тишину") }, onClick = { showMoreMenu = false; regionActions.onCycleSectionOp("INSERT_SILENCE") })
                DropdownMenuItem(text = { Text("Цикл → в сцену Live Loops") }, onClick = { showMoreMenu = false; regionActions.onCopyCycleToLiveLoops() })
                DropdownMenuItem(
                    text = { Text("Следовать за курсором: ${if (catchPlayheadMode == CatchPlayheadMode.AUTOMATIC) "Авто ✓" else "Выкл"}") },
                    onClick = {
                        showMoreMenu = false
                        onCatchModeChange(if (catchPlayheadMode == CatchPlayheadMode.AUTOMATIC) CatchPlayheadMode.OFF else CatchPlayheadMode.AUTOMATIC)
                    }
                )
                DropdownMenuItem(text = { Text("Перейти к курсору сейчас") }, onClick = { showMoreMenu = false; onCatchNow() })
                DropdownMenuItem(text = { Text("Настроить заголовки дорожек…") }, onClick = { showMoreMenu = false; onOpenCustomizeHeaders() })
                DropdownMenuItem(text = { Text("Поиск и выбор дорожки…") }, onClick = { showMoreMenu = false; onOpenTrackSearch() })
                DropdownMenuItem(
                    text = { Text("${if (showOutputTrack) "Скрыть" else "Показать"} мастер-дорожку") },
                    onClick = { showMoreMenu = false; onToggleShowOutputTrack() }
                )
            }
        }

        Box(
            modifier = Modifier.size(28.dp).liquidGlassCapsule().appleBouncyClick(onClick = onZoomOut),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.ZoomOut, contentDescription = "Уменьшить", tint = StudioTextSecondary, modifier = Modifier.size(16.dp)) }
        Box(
            modifier = Modifier.size(28.dp).liquidGlassCapsule().appleBouncyClick(onClick = onZoomIn),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.ZoomIn, contentDescription = "Увеличить", tint = StudioTextSecondary, modifier = Modifier.size(16.dp)) }
    }
}

@Composable
private fun ToolbarChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, accent: Color, onClick: () -> Unit, testTag: String) {
    Row(
        modifier = Modifier
            .height(28.dp)
            .liquidGlassCapsule(selected = accent != StudioTextPrimary, accent = if (accent != StudioTextPrimary) accent else StudioCyan)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 9.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(13.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArrangerTrackHeader(
    trackDetails: TrackWithDetails,
    rowHeightDp: Dp = ARRANGER_TRACK_ROW_HEIGHT,
    isSelected: Boolean,
    isSelectMode: Boolean,
    isMultiSelected: Boolean,
    headerConfig: TrackHeaderConfig,
    meterLevel: StereoPeakLevel,
    isTrackAutomationView: Boolean = false,
    autoValueAtPlayhead: Float = 0.75f,
    onToggleAutoTarget: () -> Unit = {},
    onSetAutoMode: (AutomationMode) -> Unit = {},
    onSetAutoParam: (String) -> Unit = {},
    onSelect: () -> Unit,
    onUpdateTrack: ((TrackEntity) -> TrackEntity) -> Unit,
    onToggleFreeze: () -> Unit = {},
    onRename: () -> Unit,
    onDuplicate: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onConvertToSumming: () -> Unit,
    onFlattenStack: () -> Unit,
    onSavePatch: () -> Unit,
    onDelete: () -> Unit
) {
    val track = trackDetails.track
    val accent = if (!track.isEnabled) StudioTextMuted else trackColorForIndex(track.colorIndex)
    var showMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeightDp)
            .background(if (isSelected) StudioPanelHigh else if (track.isStackMaster) StudioObsidian else StudioPanel)
            .border(0.5.dp, if (isSelected) accent.copy(alpha = 0.7f) else StudioBorder)
            .combinedClickable(onClick = onSelect, onLongClick = { showMenu = true })
            .padding(start = if (track.stackParentId != null) 12.dp else 0.dp)
            .testTag("track_header_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (headerConfig.showColorBar) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
        }

        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isSelectMode) {
                    Icon(
                        imageVector = if (isMultiSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = "Выбрать дорожку",
                        tint = if (isMultiSelected) StudioCyan else StudioTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (track.isStackMaster) {
                    Icon(
                        imageVector = if (track.isStackCollapsed) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Свернуть стек",
                        tint = StudioLoopIndigo,
                        modifier = Modifier.size(16.dp).clickable { onUpdateTrack { it.copy(isStackCollapsed = !it.isStackCollapsed) } }
                    )
                }
                Text(
                    text = track.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (track.isEnabled) StudioTextPrimary else StudioTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Меню дорожки",
                        tint = StudioTextSecondary,
                        modifier = Modifier.size(16.dp).clickable { showMenu = true }
                    )
                    StudioGlassDropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        title = track.name,
                        accentRim = accent
                    ) {
                        DropdownMenuItem(text = { Text("Переименовать дорожку…") }, onClick = { showMenu = false; onRename() })
                        DropdownMenuItem(text = { Text("Дублировать дорожку") }, onClick = { showMenu = false; onDuplicate(false) })
                        DropdownMenuItem(text = { Text("Дублировать с контентом") }, onClick = { showMenu = false; onDuplicate(true) })
                        DropdownMenuItem(text = { Text("Переместить вверх") }, onClick = { showMenu = false; onMoveUp() })
                        DropdownMenuItem(text = { Text("Переместить вниз") }, onClick = { showMenu = false; onMoveDown() })
                        if (track.stackTypeEnum == TrackStackType.FOLDER) {
                            DropdownMenuItem(text = { Text("Преобразовать в Summing Stack") }, onClick = { showMenu = false; onConvertToSumming() })
                        }
                        if (track.isStackMaster) {
                            DropdownMenuItem(text = { Text("Расформировать стек (Flatten)") }, onClick = { showMenu = false; onFlattenStack() })
                        }
                        DropdownMenuItem(text = { Text("Сохранить патч в «Мои звуки»") }, onClick = { showMenu = false; onSavePatch() })
                        DropdownMenuItem(text = { Text("Удалить дорожку", color = StudioRecordCrimson) }, onClick = { showMenu = false; onDelete() })
                    }
                }
            }

            // Control LEDs: Power, Mute, Solo, Freeze, Record, Input Monitoring
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (headerConfig.showPower) {
                    SmallHeaderIconBadge(
                        icon = Icons.Default.PowerSettingsNew,
                        contentDescription = "Включить или выключить дорожку",
                        active = track.isEnabled,
                        activeColor = StudioCyan,
                        testTag = "track_power_${track.id}"
                    ) { onUpdateTrack { it.copy(isEnabled = !it.isEnabled) } }
                }
                SmallHeaderBadge("M", track.isMuted, StudioMuteRed) { onUpdateTrack { it.copy(isMuted = !it.isMuted) } }
                if (headerConfig.showSolo) {
                    SmallHeaderBadge("S", track.isSolo, StudioSoloAmber) { onUpdateTrack { it.copy(isSolo = !it.isSolo) } }
                }
                if (headerConfig.showFreeze && !track.isStackMaster) {
                    val freezeColor = if (track.freezeModeEnum == FreezeMode.SOURCE_ONLY) StudioPlayGreen else StudioCyan
                    SmallHeaderIconBadge(
                        icon = Icons.Default.AcUnit,
                        contentDescription = if (track.isFrozen) "Разморозить дорожку" else "Заморозить дорожку",
                        active = track.isFrozen,
                        activeColor = freezeColor,
                        testTag = "track_freeze_${track.id}"
                    ) { onToggleFreeze() }
                }
                if (headerConfig.showRecordEnable && !track.isStackMaster) {
                    SmallHeaderBadge("R", track.isRecordArmed, StudioRecordCrimson) { onUpdateTrack { it.copy(isRecordArmed = !it.isRecordArmed) } }
                }
                if (headerConfig.showInputMonitoring && !track.isStackMaster) {
                    SmallHeaderBadge("I", track.isInputMonitoring, StudioLoopIndigo) { onUpdateTrack { it.copy(isInputMonitoring = !it.isInputMonitoring) } }
                }
            }

            // Inline Automation Controls when Automation View ('A') is active, otherwise Volume Slider + Mini Meter
            if (isTrackAutomationView) {
                TrackHeaderAutomationControls(
                    track = track,
                    currentValueAtPlayhead = autoValueAtPlayhead,
                    onToggleTarget = onToggleAutoTarget,
                    onSetMode = onSetAutoMode,
                    onSetParam = onSetAutoParam
                )
            } else if (headerConfig.showVolumeSlider) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Slider(
                        value = track.volume,
                        onValueChange = { v -> onUpdateTrack { it.copy(volume = v) } },
                        valueRange = 0f..1.25f,
                        modifier = Modifier.weight(1f).height(18.dp),
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                    Box(Modifier.width(24.dp).height(5.dp).clip(RoundedCornerShape(2.dp)).background(StudioObsidian)) {
                        val lvl = maxOf(meterLevel.left, meterLevel.right).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth(lvl).fillMaxHeight().background(if (lvl > 0.85f) StudioRecordCrimson else StudioPlayGreen))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallHeaderBadge(text: String, active: Boolean, activeColor: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 22.dp, height = 19.dp)
            .liquidGlassCapsule(selected = active, accent = activeColor)
            .appleBouncyClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold), color = if (active) Color.White else StudioTextSecondary)
    }
}

@Composable
private fun SmallHeaderIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    activeColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 22.dp, height = 19.dp)
            .liquidGlassCapsule(selected = active, accent = activeColor)
            .appleBouncyClick(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) Color.White else StudioTextSecondary,
            modifier = Modifier.size(12.dp)
        )
    }
}

@Composable
private fun CustomizeTrackHeaderDialog(
    config: TrackHeaderConfig,
    onUpdate: ((TrackHeaderConfig) -> TrackHeaderConfig) -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 24.dp,
        maxWidth = 380.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Настройка заголовков треков", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
            HeaderCheckRow("Питание трека (On/Off)", config.showPower) { onUpdate { it.copy(showPower = !it.showPower) } }
            HeaderCheckRow("Кнопка Solo (S)", config.showSolo) { onUpdate { it.copy(showSolo = !it.showSolo) } }
            HeaderCheckRow("Заморозка трека (Freeze)", config.showFreeze) { onUpdate { it.copy(showFreeze = !it.showFreeze) } }
            HeaderCheckRow("Готовность к записи (R)", config.showRecordEnable) { onUpdate { it.copy(showRecordEnable = !it.showRecordEnable) } }
            HeaderCheckRow("Мониторинг входа (I)", config.showInputMonitoring) { onUpdate { it.copy(showInputMonitoring = !it.showInputMonitoring) } }
            HeaderCheckRow("Цветовая полоса трека", config.showColorBar) { onUpdate { it.copy(showColorBar = !it.showColorBar) } }
            HeaderCheckRow("Слайдер громкости", config.showVolumeSlider) { onUpdate { it.copy(showVolumeSlider = !it.showVolumeSlider) } }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = onDismiss) { Text("Готово") }
            }
        }
    }
}

@Composable
private fun HeaderCheckRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().appleBouncyClick(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
    }
}
