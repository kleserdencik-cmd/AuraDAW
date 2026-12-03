package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.AutomationEngine
import com.example.audio.MASTER_BUS_ID
import com.example.audio.StepPatternConfig
import com.example.audio.StereoPeakLevel
import com.example.data.BusInsertFxSlot
import com.example.data.DefaultRegionType
import com.example.data.PluginAreaViewMode
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginKind
import com.example.ui.components.AddTrackDialog
import com.example.ui.components.ArrangerRegionActions
import com.example.ui.components.ArrangerView
import com.example.ui.components.ArrangerWorkspaceActions
import com.example.ui.components.BottomViewControlBar
import com.example.ui.components.BounceCellsInPlaceDialog
import com.example.ui.components.BounceInPlaceDialog
import com.example.ui.components.ChromaticTunerDialog
import com.example.ui.components.ConsoleMixerView
import com.example.ui.components.CustomizeControlBarDialog
import com.example.ui.components.EditChordDialog
import com.example.ui.components.ExportOptionsDialog
import com.example.ui.components.LearnMidiDialog
import com.example.ui.components.MasteringAssistantDialog
import com.example.ui.components.MediaBayDialog
import com.example.ui.components.MidiSettingsDialog
import com.example.ui.components.NormalizeRegionGainDialog
import com.example.ui.components.NumericInputDialog
import com.example.ui.components.OverlappingNotesSplitDialog
import com.example.ui.components.PlaySurfacesDrawer
import com.example.ui.components.PluginDetailsView
import com.example.ui.components.PluginLibrarySheet
import com.example.ui.components.PluginTilesDrawer
import com.example.ui.components.ProjectSignaturesDialog
import com.example.ui.components.QuickFaderPanel
import com.example.ui.components.QuickHelpFloatingBanner
import com.example.ui.components.RecordingSettingsDialog
import com.example.ui.components.RemixFxDrawer
import com.example.ui.components.SettingsSheetDialog
import com.example.ui.components.SoundBrowserPanel
import com.example.ui.components.StepPatternsBrowserDialog
import com.example.ui.components.TopTransportBar
import com.example.ui.components.TrackInspectorPanel
import com.example.ui.components.TrackSearchDialog
import com.example.ui.components.UnifiedEditorDispatcher
import com.example.ui.theme.AuraDawTheme
import com.example.ui.theme.GlassOverlayController
import com.example.ui.theme.GlassOverlayHostLayer
import com.example.ui.theme.LocalGlassOverlayHost
import com.example.ui.theme.LocalStudioBackdrop
import com.example.ui.theme.LocalStudioRootOffset
import com.example.ui.theme.LocalStudioUiPrefs
import com.example.ui.theme.LocalStudioUiPrefsStore
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioMotion
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioUiPrefsStore
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassDrawerSurface
import com.example.ui.theme.liquidGlassFloatingWindow
import com.example.ui.theme.studioLiquidGlass
import com.example.viewmodel.BottomDrawerMode
import com.example.viewmodel.StudioViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val studioViewModel: StudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableMaxDisplayRefreshRate()
        setContent {
            AuraDawTheme {
                AuraDawStudioRoot(viewModel = studioViewModel)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableMaxDisplayRefreshRate()
        }
    }

    /**
     * Unlocks the display's maximum supported refresh rate (90 / 120 / 144 Hz) at the active
     * physical resolution so list scrolling, playhead motion, and touch gestures run at native max FPS.
     */
    private fun enableMaxDisplayRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val currentMode = activeDisplay.mode ?: return
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: activeDisplay.supportedModes.maxByOrNull { it.refreshRate }
                ?: return

            val attrs = window.attributes
            if (attrs.preferredDisplayModeId != bestMode.modeId ||
                attrs.preferredRefreshRate != bestMode.refreshRate
            ) {
                attrs.preferredDisplayModeId = bestMode.modeId
                attrs.preferredRefreshRate = bestMode.refreshRate
                window.attributes = attrs
            }
        }
    }

    override fun onStop() {
        super.onStop()
        studioViewModel.pauseForBackground()
    }
}

/**
 * Non-inline restartable recomposition boundary isolating high-frequency audio telemetry
 * (VU meters, peak holds, Live Loops cell progress, tuner, mic input) so the root workspace,
 * Sound Browser, Plugin Library, and Piano Roll NEVER recompose on 30 Hz meter ticks.
 */
@Composable
private fun TelemetryScope(content: @Composable () -> Unit) {
    content()
}

@Composable
fun AuraDawStudioRoot(viewModel: StudioViewModel) {
    val context = LocalContext.current
    val baseDensity = LocalDensity.current
    val uiPrefsStore = remember(context) { StudioUiPrefsStore(context) }
    val uiPrefs by uiPrefsStore.state.collectAsStateWithLifecycle()

    val scaledDensity = remember(baseDensity, uiPrefs.uiScale) {
        Density(
            density = baseDensity.density * uiPrefs.uiScale,
            fontScale = baseDensity.fontScale * uiPrefs.uiScale
        )
    }

    CompositionLocalProvider(
        LocalStudioUiPrefsStore provides uiPrefsStore,
        LocalStudioUiPrefs provides uiPrefs,
        LocalDensity provides scaledDensity
    ) {
        AuraDawStudioRootContent(viewModel = viewModel)
    }
}

@Composable
private fun AuraDawStudioRootContent(viewModel: StudioViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playheadBeatState = viewModel.playheadBeat.collectAsStateWithLifecycle()
    val playheadBeatProvider: () -> Double = remember(playheadBeatState) { { playheadBeatState.value } }
    val pitchEditorClipId by viewModel.pitchEditorClipId.collectAsStateWithLifecycle()
    val auraChordsState by viewModel.auraChordsState.collectAsStateWithLifecycle()
    val auraOrbitState by viewModel.auraOrbitState.collectAsStateWithLifecycle()
    val freezeProgress by viewModel.freezeProgress.collectAsStateWithLifecycle()

    // Runtime RECORD_AUDIO permission launcher for Audio Track Recording
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.toggleRecord(hasAudioRecordPermission = granted)
    }

    // Zero-Permission Android SAF Launchers (Play Policy compliant)
    val importMidiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importMidiFromUri(uri)
    }
    val addSampleFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            val label = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "Sample Folder"
            viewModel.addSampleFolder(label, uri.toString())
        }
    }
    var pendingSampleImportTrackId by remember { mutableStateOf<Long?>(null) }
    val importAudioSampleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingSampleImportTrackId
        if (uri != null && tid != null) {
            viewModel.importInstrumentLibraryForTrack(tid, uri)
        }
        pendingSampleImportTrackId = null
    }
    var pendingSamplerTrackId by remember { mutableStateOf<Long?>(null) }
    val importSf2Launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingSamplerTrackId
        if (uri != null && tid != null) {
            viewModel.importSf2ForTrack(tid, uri)
        }
        pendingSamplerTrackId = null
    }
    val importSfzZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingSamplerTrackId
        if (uri != null && tid != null) {
            viewModel.importSfzZipForTrack(tid, uri)
        }
        pendingSamplerTrackId = null
    }
    val importSfzFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val tid = pendingSamplerTrackId
        if (uri != null && tid != null) {
            viewModel.importSfzFolderForTrack(tid, uri)
        }
        pendingSamplerTrackId = null
    }
    var pendingAuraWaveTrackId by remember { mutableStateOf<Long?>(null) }
    val importVitalLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingAuraWaveTrackId
        if (uri != null && tid != null) {
            viewModel.importVitalPresetForTrack(tid, uri)
        }
        pendingAuraWaveTrackId = null
    }
    val importWavetableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingAuraWaveTrackId
        if (uri != null && tid != null) {
            viewModel.importWavetableForTrack(tid, uri)
        }
        pendingAuraWaveTrackId = null
    }
    var pendingVocalImportTrackId by remember { mutableStateOf<Long?>(null) }
    val importVocalAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val tid = pendingVocalImportTrackId
        if (uri != null && tid != null) {
            viewModel.importVocalWavToAudioTrack(tid, uri)
        }
        pendingVocalImportTrackId = null
    }

    BackHandler(
        enabled = uiState.showPluginLibrarySheet ||
            uiState.showSettingsDialog ||
            uiState.showExportDialog ||
            uiState.showLearnMidiDialog ||
            uiState.pluginDetailsTarget != null ||
            uiState.isBottomDrawerExpanded ||
            uiState.bottomDrawer != BottomDrawerMode.NONE ||
            uiState.isBrowserVisible ||
            uiState.isQuickFaderVisible
    ) {
        when {
            uiState.showPluginLibrarySheet -> viewModel.closePluginLibrary()
            uiState.showSettingsDialog -> viewModel.setShowSettingsDialog(false)
            uiState.showExportDialog -> viewModel.setShowExportDialog(false)
            uiState.showLearnMidiDialog -> viewModel.setShowLearnMidiDialog(false)
            uiState.pluginDetailsTarget != null -> viewModel.mixerAndAuto.closePluginDetails()
            uiState.isBottomDrawerExpanded -> viewModel.toggleBottomDrawerExpanded()
            uiState.bottomDrawer != BottomDrawerMode.NONE -> viewModel.closeBottomDrawer()
            uiState.isQuickFaderVisible -> viewModel.toggleQuickFader()
            uiState.isBrowserVisible -> viewModel.toggleBrowser()
        }
    }

    LaunchedEffect(uiState.toastMessage) {
        if (uiState.toastMessage != null) {
            delay(2800)
            viewModel.clearToast()
        }
    }

    val workspaceActions = remember(viewModel) {
        ArrangerWorkspaceActions(
            onSetWorkspaceView = { viewModel.setMainWorkspaceView(it) },
            onToggleGlobalTracks = { viewModel.toggleShowGlobalTracks() },
            onOpenSignaturesDialog = { viewModel.setShowSignaturesDialog(true) },
            onAddChordAtPlayhead = { viewModel.liveLoopsAndChords.addChordAtPlayhead(viewModel.playheadBeat.value) },
            onSelectChord = { id, add -> viewModel.selectChord(id, add) },
            onEditChord = { viewModel.setEditingChordId(it) },
            onPreviewChord = { viewModel.liveLoopsAndChords.previewChordByEntity(it) },
            onApplyChordProgression = { viewModel.liveLoopsAndChords.applyChordProgression(it, 0.0) },
            onGroupSelectedChords = { viewModel.liveLoopsAndChords.groupSelectedChords() },
            onUngroupSelectedChords = { viewModel.liveLoopsAndChords.ungroupSelectedChords() },
            onScaleChordRhythm = { viewModel.liveLoopsAndChords.scaleChordRhythm(it) },
            onAnalyzeKeySignature = { viewModel.liveLoopsAndChords.analyzeKeySignatureFromChords() },
            onDeleteSelectedChords = { viewModel.liveLoopsAndChords.deleteSelectedChords() },
            onSetSnapToGrid = { viewModel.setTracksSnapToGrid(it) },
            onSetSnapAutoMode = { viewModel.setTracksSnapAutoMode(it) },
            onSetSnapManualValue = { viewModel.setTracksSnapManualValue(it) },
            onRowHeightChange = { viewModel.setTrackRowHeightDp(it) },
            onSetLiveLoopsMode = { viewModel.setLiveLoopsMode(it) },
            onSetLiveLoopsQuantizeStart = { viewModel.setLiveLoopsQuantizeStart(it) },
            onToggleLiveLoopsSmartPickup = { viewModel.toggleLiveLoopsSmartPickup() },
            onTriggerCell = { viewModel.liveLoopsAndChords.triggerOrQueueCell(it) },
            onCreateEmptyCell = { tid, sIdx, rt -> viewModel.liveLoopsAndChords.createEmptyCell(tid, sIdx, rt) },
            onConvertCellToMidi = { viewModel.liveLoopsAndChords.convertCellToMidi(it) },
            onDeleteCell = { viewModel.liveLoopsAndChords.deleteLiveCell(it) },
            onTriggerScene = { viewModel.liveLoopsAndChords.triggerScene(it) },
            onCopySceneToPlayhead = { sIdx, ins -> viewModel.liveLoopsAndChords.copySceneToTracksAtPlayhead(sIdx, ins) },
            onTriggerAllQueued = { viewModel.liveLoopsAndChords.triggerAllQueuedCells() },
            onStopTrackCell = { viewModel.liveLoopsAndChords.stopLiveCellOnTrack(it) },
            onStopAllCells = { viewModel.liveLoopsAndChords.stopAllLiveCells() },
            onToggleTrackActivation = { viewModel.liveLoopsAndChords.toggleTrackLiveLoopsActivation(it) },
            onToggleAllTracksActivation = { viewModel.liveLoopsAndChords.toggleAllTracksActivationToRegions() },
            onToggleLiveLoopsMultiSelect = { viewModel.toggleLiveLoopsMultiSelect() },
            onConditionalSelectCells = { viewModel.editorAndSession.selectCellsConditionally(it) },
            onCopyCells = { cut -> viewModel.editorAndSession.copySelectedCells(cut) },
            onPasteCellsAt = { tid, sIdx -> viewModel.editorAndSession.pasteCellsAt(tid, sIdx) },
            onMuteSelectedCells = { viewModel.editorAndSession.muteSelectedCells() },
            onNormalizeSelectedCells = { viewModel.editorAndSession.normalizeSelectedAudioCells() },
            onOpenBounceCellsDialog = { viewModel.setShowBounceCellsDialog(true) },
            onOpenCellInEditor = { cid -> viewModel.editorAndSession.openCellInEditor(cid) },
            onSelectScene = { sIdx -> viewModel.editorAndSession.selectScene(sIdx, uiState.liveLoopsMultiSelectMode) },
            onCopyPlayingCellsToScene = { sIdx -> viewModel.editorAndSession.copyPlayingCellsToScene(sIdx) },
            onReorderScene = { sIdx, delta -> viewModel.editorAndSession.reorderScene(sIdx, delta) },
            onDuplicateScene = { sIdx -> viewModel.editorAndSession.duplicateScene(sIdx) },
            onInsertEmptyScene = { sIdx -> viewModel.editorAndSession.insertEmptySceneAt(sIdx) },
            onDeleteScene = { sIdx -> viewModel.editorAndSession.deleteScene(sIdx) },
            // Part 4 Automation View & Toolbar (pp. 354-395)
            onToggleTrackAutomationView = { viewModel.mixerAndAuto.toggleTrackAutomationView() },
            onSetAutomationTool = { viewModel.mixerAndAuto.setAutomationTool(it) },
            onToggleAutomationSelectMode = { viewModel.mixerAndAuto.toggleAutomationSelectMode() },
            onToggleAutomationCopyMode = { viewModel.mixerAndAuto.toggleAutomationCopyMode() },
            onToggleAutomationSteppedMode = { viewModel.mixerAndAuto.toggleAutomationSteppedMode() },
            onSetAutomationSnapBeats = { viewModel.mixerAndAuto.setAutomationSnapBeats(it) },
            onSetMoveAutomationWithRegions = { viewModel.mixerAndAuto.setMoveAutomationWithRegions(it) },
            onCreate2PointsAtBorders = {
                viewModel.uiState.value.selectedClipWithTrack?.second?.clip?.let { c ->
                    viewModel.mixerAndAuto.create2PointsAtRegionBorders(c)
                }
            },
            onCopyAutomationPoints = { cut -> viewModel.mixerAndAuto.copySelectedAutomationPoints(cut) },
            onPasteAutomationPoints = {
                val s = viewModel.uiState.value
                val tid = s.activeAutomationLaneTrackId ?: s.selectedTrack?.track?.id
                if (tid != null) {
                    viewModel.mixerAndAuto.pasteAutomationPointsAtPlayhead(tid, s.activeAutomationLaneParam)
                }
            },
            onDeleteVisibleAutomation = {
                val tid = viewModel.uiState.value.selectedTrack?.track?.id
                if (tid != null) viewModel.mixerAndAuto.deleteVisibleAutomation(tid)
            },
            onDeleteTrackAutomation = {
                val tid = viewModel.uiState.value.selectedTrack?.track?.id
                if (tid != null) viewModel.mixerAndAuto.deleteAllTrackAutomation(tid)
            },
            onDeleteAllAutomation = { viewModel.mixerAndAuto.deleteAllProjectAutomation() },
            onToggleTrackAutoTarget = { tid, target -> viewModel.mixerAndAuto.setTrackAutomationTarget(tid, target) },
            onSetTrackAutoMode = { tid, mode -> viewModel.mixerAndAuto.setTrackAutomationMode(tid, mode) },
            onSetTrackAutoParam = { tid, param -> viewModel.mixerAndAuto.setTrackVisibleAutomationParam(tid, param) },
            onAddOrMoveAutoPoint = { tid, cid, param, beat, v ->
                viewModel.mixerAndAuto.addOrMoveAutomationPoint(tid, cid, param, beat, v)
            },
            onMoveAutoPointById = { tid, cid, param, pid, beat, v ->
                viewModel.mixerAndAuto.moveAutomationPointById(tid, cid, param, pid, beat, v)
            },
            onAdjustAutoCurve = { tid, cid, param, pid, cDelta, sDelta ->
                viewModel.mixerAndAuto.adjustSegmentCurve(tid, cid, param, pid, cDelta, sDelta)
            },
            onSelectAutoPoint = { tid, param, pid, add ->
                viewModel.mixerAndAuto.selectAutomationPoint(tid, param, pid, add)
            },
            // Part 4 Full 5-Track Global Tracks (pp. 396-400)
            onToggleGlobalSingleMode = { viewModel.mixerAndAuto.toggleGlobalTracksSingleMode() },
            onSetGlobalSingleTrack = { viewModel.mixerAndAuto.setActiveSingleGlobalTrack(it) },
            onToggleGlobalVisibleTrack = { viewModel.mixerAndAuto.toggleVisibleGlobalTrack(it) },
            onAddMarker = { viewModel.mixerAndAuto.addMarkerAtPlayhead() },
            onSelectMarker = { viewModel.mixerAndAuto.selectMarker(it) },
            onSetCycleToMarker = { m, rounded -> viewModel.mixerAndAuto.setCycleToMarker(m, rounded) },
            onDeleteMarker = { viewModel.mixerAndAuto.deleteMarker(it) },
            onAddTempoEvent = { bpm -> viewModel.mixerAndAuto.addTempoEventAtPlayhead(bpm) },
            onDeleteTempoEvent = { id -> viewModel.mixerAndAuto.deleteTempoEvent(id) },
            onAddTimeSig = { n, d -> viewModel.mixerAndAuto.addTimeSignatureAtPlayhead(n, d) },
            onDeleteTimeSig = { sig -> viewModel.mixerAndAuto.deleteTimeSignature(sig) },
            onAddKeySig = { root, isMin -> viewModel.mixerAndAuto.addKeySignatureAtPlayhead(root, isMin) },
            onDeleteKeySig = { id -> viewModel.mixerAndAuto.deleteKeySignature(id) },
            // Tempo Track Curves, Average & Extend Left
            onReplaceTempoByAverage = { viewModel.replaceTempoTrackByAverage() },
            onExtendTempoLeft = { viewModel.extendTempoEventLeft() },
            onCycleTempoCurve = { viewModel.cycleTempoEventCurve(it) }
        )
    }

    val regionActions = remember(viewModel) {
        ArrangerRegionActions(
            onCopyRegions = { cut -> viewModel.regionOps.copySelectedRegions(cut) },
            onPasteRegions = { tid, beat -> viewModel.regionOps.pasteRegions(tid, beat) },
            onMoveToPlayhead = { viewModel.regionOps.moveSelectedRegionsToPlayhead() },
            onShuffleRegions = { left -> viewModel.regionOps.shuffleRegions(left) },
            onTrimRegion = { mode -> viewModel.regionOps.trimSelectedRegion(mode) },
            onRepeatRegions = { viewModel.regionOps.repeatSelectedRegions() },
            onToggleMuteSelected = { viewModel.updateSelectedClips { it.copy(isMuted = !it.isMuted) } },
            onToggleLoopSelected = { viewModel.updateSelectedClips { it.copy(isLooped = !it.isLooped) } },
            onSplitAtPlayhead = { viewModel.splitSelectedClipAtPlayhead() },
            onSplitByLocators = { viewModel.regionOps.splitSelectedByLocators() },
            onSplitAllUnderPlayhead = { viewModel.regionOps.splitAllUnderPlayhead() },
            onJoinSelected = { viewModel.regionOps.joinSelectedRegions() },
            onCycleSectionOp = { op -> viewModel.regionOps.cycleSectionOperation(op) },
            onApplyGlobalChords = { cid -> viewModel.liveLoopsAndChords.applyGlobalChordsToRegion(cid) },
            onSeparateByPitch = { cid -> viewModel.regionOps.separateMidiRegionByNotePitch(cid) },
            onSeparateByKitPiece = { viewModel.editorAndSession.separatePatternRegionByKitPiece() },
            onConvertRegionType = { rt -> viewModel.editorAndSession.convertSelectedClipToType(rt) },
            onCopyRegionsToLiveLoops = { viewModel.liveLoopsAndChords.copySelectedRegionsToLiveLoopsScene() },
            onCopyCycleToLiveLoops = { viewModel.liveLoopsAndChords.copyCycleSectionToLiveLoopsScene() },
            onOpenBounceInPlace = { viewModel.setShowBounceInPlace(true) },
            onOpenNormalizeGain = { viewModel.setShowNormalizeGain(true) },
            onCreateTypedRegion = { tid, beat, rt -> viewModel.regionOps.createEmptyRegionOnTrack(tid, beat, rt) },
            onSelectAllOnTrack = { tid -> viewModel.regionOps.selectAllRegionsOnTrack(tid) },
            onSelectAllFollowing = { same -> viewModel.regionOps.selectAllFollowing(same) },
            onSelectInsideCycle = { viewModel.regionOps.selectAllInsideCycle() },
            onRenameByTracks = { viewModel.regionOps.renameRegionsByTracks() },
            onColorByTracks = { viewModel.regionOps.colorRegionsByTracks() },
            onDeleteSelected = { viewModel.deleteSelectedClip() }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val mod = ev.isCtrlPressed || ev.isMetaPressed
                val anyModalOpen = uiState.showPluginLibrarySheet || uiState.showSettingsDialog ||
                    uiState.showExportDialog || uiState.showLearnMidiDialog ||
                    uiState.showMediaBaySheet || uiState.showBpmDialog || uiState.showAddTrackDialog
                if (ev.key == Key.Escape) {
                    when {
                        uiState.showPluginLibrarySheet -> viewModel.closePluginLibrary()
                        uiState.showSettingsDialog -> viewModel.setShowSettingsDialog(false)
                        uiState.showExportDialog -> viewModel.setShowExportDialog(false)
                        uiState.showLearnMidiDialog -> viewModel.setShowLearnMidiDialog(false)
                        uiState.pluginDetailsTarget != null -> viewModel.mixerAndAuto.closePluginDetails()
                        else -> return@onPreviewKeyEvent false
                    }
                    return@onPreviewKeyEvent true
                }
                if (anyModalOpen) return@onPreviewKeyEvent false
                when {
                    ev.key == Key.Spacebar -> { viewModel.togglePlayPause(); true }
                    ev.key == Key.Enter -> { viewModel.returnToZero(); true }
                    mod && ev.isShiftPressed && ev.key == Key.Z -> { viewModel.redo(); true }
                    mod && ev.key == Key.Z -> { viewModel.undo(); true }
                    mod && ev.key == Key.T -> { viewModel.splitSelectedClipAtPlayhead(); true }
                    mod && ev.key == Key.L -> { viewModel.setShowLearnMidiDialog(true); true }
                    mod && ev.key == Key.E -> { viewModel.setShowExportDialog(true); true }
                    mod && ev.key == Key.Comma -> { viewModel.setShowSettingsDialog(true); true }
                    !mod && ev.key == Key.C -> { viewModel.toggleLoop(); true }
                    !mod && ev.key == Key.K -> { viewModel.toggleMetronome(); true }
                    !mod && ev.key == Key.M -> {
                        uiState.selectedTrack?.track?.let { t -> viewModel.updateTrackById(t.id) { it.copy(isMuted = !it.isMuted) } }
                        true
                    }
                    !mod && ev.key == Key.S -> {
                        uiState.selectedTrack?.track?.let { t -> viewModel.updateTrackById(t.id) { it.copy(isSolo = !it.isSolo) } }
                        true
                    }
                    !mod && ev.key == Key.B -> { viewModel.toggleBrowser(); true }
                    !mod && ev.key == Key.I -> { viewModel.toggleInspector(); true }
                    !mod && ev.key == Key.X -> { viewModel.toggleBottomDrawer(BottomDrawerMode.MIXER); true }
                    !mod && ev.key == Key.P -> { viewModel.toggleBottomDrawer(BottomDrawerMode.PIANO_ROLL); true }
                    !mod && ev.key == Key.E -> { viewModel.toggleBottomDrawer(BottomDrawerMode.PLUGIN_TILES); true }
                    !mod && ev.key == Key.A -> { viewModel.mixerAndAuto.toggleTrackAutomationView(); true }
                    else -> false
                }
            }
    ) {
        val snapshot = uiState.activeSnapshot
        if (uiState.isLoading || snapshot == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = StudioCyan)
            }
        } else {
            val activeStepPattern: StepPatternConfig? = remember(
                uiState.editingCellInEditorId,
                uiState.selectedClipWithTrack,
                snapshot.liveLoopCells,
                snapshot.project.keyRoot
            ) {
                val cell = uiState.editingCellInEditorId?.let { id -> snapshot.liveLoopCells.firstOrNull { it.id == id } }
                if (cell != null && cell.regionTypeEnum == DefaultRegionType.PATTERN) {
                    val isDrum = snapshot.tracks.firstOrNull { it.track.id == cell.trackId }?.track?.isDrumTrack == true
                    StepPatternConfig.fromJson(cell.patternJson, isDrum, snapshot.project.keyRoot)
                } else {
                    val pair = uiState.selectedClipWithTrack
                    if (pair != null && pair.second.clip.regionTypeEnum == DefaultRegionType.PATTERN) {
                        val isDrum = pair.first.track.isDrumTrack
                        StepPatternConfig.fromJson(pair.second.clip.patternJson, isDrum, snapshot.project.keyRoot)
                    } else null
                }
            }
            val selectedAutomationPoint = remember(
                snapshot.automationLanes,
                uiState.activeAutomationLaneTrackId,
                uiState.activeAutomationLaneParam,
                uiState.selectedAutomationPointIds
            ) {
                val tid = uiState.activeAutomationLaneTrackId ?: return@remember null
                val firstPtId = uiState.selectedAutomationPointIds.firstOrNull() ?: return@remember null
                val lane = snapshot.automationLanes.firstOrNull {
                    it.trackId == tid && it.parameterId == uiState.activeAutomationLaneParam
                } ?: return@remember null
                AutomationEngine.parsePoints(lane.pointsJson).firstOrNull { it.id == firstPtId }
            }
            val outputFxSlots = remember(snapshot.project.outputFxJson) {
                BusInsertFxSlot.parseList(snapshot.project.outputFxJson)
            }

            val handleRecordClick: () -> Unit = {
                val needsAudio = !uiState.isRecording && (
                    snapshot.tracks.any { it.track.isAudioTrack && it.track.isRecordArmed } ||
                        uiState.selectedTrack?.track?.isAudioTrack == true
                    )
                if (needsAudio) {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (granted) viewModel.toggleRecord(true)
                    else recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    viewModel.toggleRecord(true)
                }
            }

            val studioBackdrop = rememberLayerBackdrop {
                drawRect(Color(0xFF0A0D13))
                drawContent()
            }
            val glassOverlayController = remember { GlassOverlayController() }
            var rootBoxOffset by remember { mutableStateOf(Offset.Zero) }

            BackHandler(enabled = glassOverlayController.hasActiveOverlay) {
                glassOverlayController.dismiss()
            }

            CompositionLocalProvider(
                LocalGlassOverlayHost provides glassOverlayController,
                LocalStudioRootOffset provides rootBoxOffset
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0A0D13))
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            if (pos != rootBoxOffset) rootBoxOffset = pos
                        }
                ) {
                    val isWideTablet = maxWidth >= 760.dp
                    val totalHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val curDrawerFrac by rememberUpdatedState(uiState.drawerHeightFraction)

                    // === LAYER 1: MainWorkspaceLayer (fills entire screen beneath floating glass bars) ===
                    // LocalStudioBackdrop is intentionally null here so drawBackdrop is NEVER nested inside layerBackdrop!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(studioBackdrop)
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            // Left Tablet Working Areas: Browser / Inspector + Quick Fader
                            if (isWideTablet) {
                                AnimatedVisibility(
                                    visible = uiState.isBrowserVisible,
                                    enter = slideInHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeIn(StudioMotion.DrawerSpringFloat),
                                    exit = slideOutHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeOut(StudioMotion.DrawerSpringFloat)
                                ) {
                                    Row(modifier = Modifier.padding(top = 66.dp, bottom = 66.dp)) {
                                    SoundBrowserPanel(
                                        selectedTrackName = uiState.selectedTrack?.track?.name,
                                        customPatches = uiState.customPatches,
                                        favorites = uiState.browserFavorites,
                                        sampleFolders = uiState.sampleFolders,
                                        installedPacks = uiState.installedSoundPacks,
                                        replaceMode = uiState.browserReplaceMode,
                                        previewVolume = uiState.browserPreviewVolume,
                                        flatView = uiState.browserFlatView,
                                        loopChordsMode = uiState.loopChordsMode,
                                        onApplyInstrumentPreset = { pid, pr -> viewModel.applyInstrumentPresetFromBrowser(pid, pr) },
                                        onAuditionInstrumentPreset = { pid, pr -> viewModel.applyInstrumentPresetFromBrowser(pid, pr) },
                                        onApplyCustomPatch = { viewModel.applyCustomPatch(it) },
                                        onDeleteCustomPatch = { viewModel.deleteCustomPatch(it) },
                                        onToggleFavorite = { viewModel.toggleBrowserFavorite(it) },
                                        onAuditionLoop = { viewModel.auditionLoop(it) },
                                        onPlaceLoopAtPlayhead = {
                                            if (uiState.mainWorkspaceView == com.example.viewmodel.MainWorkspaceView.LIVE_LOOPS) {
                                                viewModel.liveLoopsAndChords.addBrowserLoopToLiveLoops(it)
                                            } else {
                                                viewModel.placeLoopAtPlayhead(it)
                                            }
                                        },
                                        onCreateTrackWithLoop = { viewModel.createTrackWithLoop(it) },
                                        onPlaceOneShot = { viewModel.placeOneShotAtPlayhead(it) },
                                        onToggleReplaceMode = { viewModel.toggleBrowserReplaceMode() },
                                        onPreviewVolumeChange = { viewModel.setBrowserPreviewVolume(it) },
                                        onToggleFlatView = { viewModel.toggleBrowserFlatView() },
                                        onLoopChordsModeChange = { viewModel.setLoopChordsMode(it) },
                                        onToggleSoundPack = { viewModel.toggleSoundPackInstalled(it) },
                                        onRequestAddSampleFolder = { addSampleFolderLauncher.launch(null) },
                                        onDeleteSampleFolder = { viewModel.deleteSampleFolder(it) },
                                        onRequestImportMidi = { importMidiLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                                        modifier = Modifier
                                            .width(284.dp)
                                            .liquidGlassDrawerSurface(
                                                shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
                                                cornerRadius = 20.dp,
                                                enabled = uiState.appSettings.liquidGlassEnabled
                                            )
                                    )
                                    Box(Modifier.width(1.dp).fillMaxHeight().background(StudioBorder.copy(alpha = 0.4f)))
                                }
                            }

                            AnimatedVisibility(
                                visible = uiState.isInspectorVisible,
                                enter = slideInHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeIn(StudioMotion.DrawerSpringFloat),
                                exit = slideOutHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeOut(StudioMotion.DrawerSpringFloat)
                            ) {
                                Row(modifier = Modifier.padding(top = 66.dp, bottom = 66.dp)) {
                                    TelemetryScope {
                                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                    val audioInputPeak by viewModel.audioInputPeak.collectAsStateWithLifecycle()
                                    TrackInspectorPanel(
                                        trackWithDetails = uiState.selectedTrack,
                                        selectedClip = uiState.selectedClipWithTrack?.second,
                                        meterLevel = uiState.selectedTrack?.track?.id?.let { meterLevels[it] } ?: StereoPeakLevel(),
                                        inspectorLevelIsRegion = uiState.inspectorLevelIsRegion,
                                        isPinned = uiState.isInspectorPinned,
                                        onSetLevelRegion = { viewModel.setInspectorLevelRegion(it) },
                                        onTogglePin = { viewModel.toggleInspectorPinned() },
                                        onUpdateTrack = { viewModel.updateTrack(it) },
                                        onSaveCustomPatch = { viewModel.saveSelectedTrackAsCustomPatch(it) },
                                        onDeleteTrack = { viewModel.deleteTrack(it) },
                                        onRenameClip = { c, n -> viewModel.renameClip(c, n) },
                                        onResizeClip = { c, l -> viewModel.resizeClip(c, l) },
                                        onAddFxClick = { viewModel.openPluginLibrary(PluginKind.EFFECT) },
                                        onUpdateEffect = { viewModel.updateEffect(it) },
                                        onDeleteEffect = { viewModel.deleteEffect(it) },
                                        onOpenPluginLibrary = { kind -> viewModel.openPluginLibrary(kind) },
                                        onOpenInstrumentDetails = { tid -> viewModel.mixerAndAuto.openPluginDetails(com.example.viewmodel.PluginDetailsTarget.TrackInstrument(tid), fromMixer = false) },
                                        onUpdateInstrumentParam = { tid, pid, v -> viewModel.updateTrackInstrumentParam(tid, pid, v) },
                                        onAuditionDrumPitch = { tid, pitch -> viewModel.auditionNoteOn(tid, pitch, 115) },
                                        inspectorLevel = uiState.inspectorLevel,
                                        onSetInspectorLevel = { viewModel.setInspectorLevel(it) },
                                        selectedClips = uiState.selectedClips,
                                        selectedLiveCell = uiState.selectedLiveCell,
                                        selectedChord = uiState.selectedChord,
                                        cellDefaults = uiState.cellDefaults,
                                        copiedPositionBeat = uiState.copiedPositionBeat,
                                        copiedLengthBeats = uiState.copiedLengthBeats,
                                        onUpdateSelectedClips = { viewModel.updateSelectedClips(it) },
                                        onCopyPosLen = { viewModel.copyRegionPositionAndLength(it) },
                                        onApplyGlobalChords = { viewModel.liveLoopsAndChords.applyGlobalChordsToRegion(it) },
                                        onOpenBounceInPlace = { viewModel.setShowBounceInPlace(true) },
                                        onOpenNormalizeGain = { viewModel.setShowNormalizeGain(true) },
                                        onUpdateLiveCell = { viewModel.liveLoopsAndChords.updateLiveCell(it) },
                                        onEditChord = { viewModel.setEditingChordId(it) },
                                        onPreviewChord = { viewModel.liveLoopsAndChords.previewChordByEntity(it) },
                                        onUpdateChord = { viewModel.liveLoopsAndChords.updateChord(it) },
                                        onUpdateCellDefaults = { viewModel.updateCellDefaults(it) },
                                        selectedNotes = uiState.selectedNotesInActiveClip,
                                        scaleQuantizeRoot = uiState.pianoRollScaleQuantizeRoot,
                                        scaleQuantizeName = uiState.pianoRollScaleQuantizeName,
                                        onQuantizeNotesTime = { step, str -> viewModel.editorAndSession.quantizeSelectedNotesTime(step, str) },
                                        onQuantizeNotesScale = { root, sc -> viewModel.editorAndSession.quantizeSelectedNotesToScale(root, sc) },
                                        onUpdateSelectedNotes = { fn -> viewModel.editorAndSession.updateSelectedNotes(fn) },
                                        selectedSceneIndex = uiState.selectedLiveSceneIndex ?: 0,
                                        selectedScene = uiState.selectedLiveScene,
                                        onRenameScenes = { pat -> viewModel.editorAndSession.renameSelectedScenes(pat) },
                                        onUpdateSceneSettings = { idx, tm, qs -> viewModel.editorAndSession.updateSceneSettings(idx, tm, qs) },
                                        onCopyPlayingCellsHere = { idx -> viewModel.editorAndSession.copyPlayingCellsToScene(idx) },
                                        onReorderScene = { idx, d -> viewModel.editorAndSession.reorderScene(idx, d) },
                                        onDuplicateScene = { idx -> viewModel.editorAndSession.duplicateScene(idx) },
                                        onInsertEmptyScene = { idx -> viewModel.editorAndSession.insertEmptySceneAt(idx) },
                                        onDeleteScene = { idx -> viewModel.editorAndSession.deleteScene(idx) },
                                        activeAutomationParam = uiState.activeAutomationLaneParam,
                                        selectedAutomationPoint = selectedAutomationPoint,
                                        selectedAutomationPointCount = uiState.selectedAutomationPointIds.size,
                                        onUpdateAutomationPointNumeric = { b, v, c, sc, st ->
                                            viewModel.mixerAndAuto.updateSelectedAutomationPointNumeric(b, v, c, sc, st)
                                        },
                                        onCopyAutomationPoints = { cut -> viewModel.mixerAndAuto.copySelectedAutomationPoints(cut) },
                                        onDeleteAutomationPoints = { viewModel.mixerAndAuto.deleteSelectedAutomationPoints() },
                                        selectedMarker = uiState.selectedMarker,
                                        onAddMarkerAtPlayhead = { viewModel.mixerAndAuto.addMarkerAtPlayhead() },
                                        onUpdateMarker = { viewModel.mixerAndAuto.updateMarker(it) },
                                        onSetCycleToMarker = { m, r -> viewModel.mixerAndAuto.setCycleToMarker(m, r) },
                                        onDeleteMarker = { viewModel.mixerAndAuto.deleteMarker(it) },
                                        activeStepPattern = activeStepPattern,
                                        stepSelectedRowId = uiState.stepSequencerSelectedRowId,
                                        stepSelectedCoord = uiState.selectedStepCoord,
                                        stepInspectorTab = uiState.stepInspectorTab,
                                        onSelectStepInspectorTab = { viewModel.setStepInspectorTab(it) },
                                        onUpdateStepPattern = { viewModel.editorAndSession.updateActiveStepPattern(it) },
                                        onCopyStepRow = { viewModel.editorAndSession.copyStepRow(it) },
                                        onPasteStepRow = { rid, so -> viewModel.editorAndSession.pasteStepRow(rid, so) },
                                        onCopyStepCell = { activeStepPattern?.let { viewModel.editorAndSession.copySelectedStep(it) } },
                                        onPasteStepCell = { viewModel.editorAndSession.pasteToSelectedStep() },
                                        audioInputPeak = audioInputPeak,
                                        isRecording = uiState.isRecording,
                                        onRecordAudioClick = handleRecordClick,
                                        onImportVocalAudio = { tid ->
                                            pendingVocalImportTrackId = tid
                                            importVocalAudioLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*", "*/*"))
                                        },
                                        onOpenVocalPitchEditor = { cid -> viewModel.openVocalPitchEditorForClip(cid) },
                                        modifier = Modifier
                                            .width(278.dp)
                                            .liquidGlassDrawerSurface(
                                                shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
                                                cornerRadius = 20.dp,
                                                enabled = uiState.appSettings.liquidGlassEnabled
                                            )
                                    )
                                    }
                                    Box(Modifier.width(1.dp).fillMaxHeight().background(StudioBorder.copy(alpha = 0.4f)))
                                }
                            }

                            AnimatedVisibility(
                                visible = uiState.isQuickFaderVisible,
                                enter = slideInHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeIn(StudioMotion.DrawerSpringFloat),
                                exit = slideOutHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } + fadeOut(StudioMotion.DrawerSpringFloat)
                            ) {
                                Row(modifier = Modifier.padding(top = 66.dp, bottom = 66.dp)) {
                                    TelemetryScope {
                                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                    QuickFaderPanel(
                                        trackWithDetails = uiState.selectedTrack,
                                        masterVolume = snapshot.project.masterVolume,
                                        meterLevels = meterLevels,
                                        showSecondFader = uiState.showSecondFader,
                                        onToggleSecondFader = { viewModel.toggleSecondFader() },
                                        onUpdateTrack = { viewModel.updateTrack(it) },
                                        onMasterVolumeChange = { viewModel.setMasterVolume(it) },
                                        onOpenFullMixer = { viewModel.toggleBottomDrawer(BottomDrawerMode.MIXER) },
                                        modifier = Modifier.liquidGlassDrawerSurface(
                                            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
                                            cornerRadius = 20.dp,
                                            enabled = uiState.appSettings.liquidGlassEnabled
                                        )
                                    )
                                    }
                                    Box(Modifier.width(1.dp).fillMaxHeight().background(StudioBorder.copy(alpha = 0.4f)))
                                }
                            }
                        }

                        // Right Studio Column: Tracks/Live Loops Area + Resizable Bottom Drawer
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            val showTracksArea = !uiState.isBottomDrawerExpanded || uiState.bottomDrawer == BottomDrawerMode.NONE
                            if (showTracksArea) {
                                val tracksWeight = if (uiState.bottomDrawer == BottomDrawerMode.NONE) 1f else (1f - uiState.drawerHeightFraction).coerceIn(0.28f, 0.74f)
                                Box(modifier = Modifier.weight(tracksWeight).fillMaxWidth()) {
                                    TelemetryScope {
                                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                    val cellProgress by viewModel.cellProgress.collectAsStateWithLifecycle()
                                    ArrangerView(
                                        state = com.example.ui.components.ArrangerViewState(
                                            snapshot = snapshot,
                                            isPlaying = isPlaying,
                                            selectedTrackId = uiState.selectedTrack?.track?.id,
                                            selectedClipId = uiState.selectedClipId,
                                            zoomX = uiState.arrangerZoomX,
                                            meterLevels = meterLevels,
                                            headerConfig = uiState.trackHeaderConfig,
                                            functionMode = uiState.tracksFunctionMode,
                                            isCopyModifierActive = uiState.isCopyModifierActive,
                                            selectedTrackIds = uiState.selectedTrackIds,
                                            anyTrackSoloed = uiState.anyTrackSoloed,
                                            hasSavedSolo = uiState.savedSoloTrackIds.isNotEmpty(),
                                            showOutputTrack = uiState.showOutputTrack,
                                            catchPlayheadMode = uiState.catchPlayheadMode,
                                            catchNowPulse = uiState.catchNowPulse,
                                            uiState = uiState,
                                            cellProgress = cellProgress
                                        ),
                                        playheadBeatProvider = playheadBeatProvider,
                                        actions = com.example.ui.components.ArrangerTrackClipActions(
                                            onAddTrackClick = { viewModel.setShowAddTrackDialog(true) },
                                            onSelectTrack = { viewModel.selectTrack(it) },
                                            onToggleTrackMultiSelect = { viewModel.toggleTrackMultiSelect(it) },
                                            onSelectAllTracks = { viewModel.selectAllTracks(it) },
                                            onInvertTrackSelection = { viewModel.invertTrackSelection() },
                                            onUpdateTrack = { id, fn -> viewModel.updateTrackById(id, fn) },
                                            onDuplicateTrack = { id, withContent -> viewModel.duplicateTrack(id, withContent) },
                                            onReorderTrack = { id, up -> viewModel.reorderTrack(id, up) },
                                            onDeleteTrack = { viewModel.deleteTrack(it) },
                                            onCreateTrackStack = { viewModel.createTrackStackFromSelection(it) },
                                            onConvertFolderToSumming = { viewModel.convertFolderToSumming(it) },
                                            onFlattenTrackStack = { viewModel.flattenTrackStack(it) },
                                            onSaveCustomPatch = { viewModel.saveSelectedTrackAsCustomPatch(it) },
                                            onClearOrRecallSolo = { viewModel.clearOrRecallSolo() },
                                            onUpdateHeaderConfig = { viewModel.updateTrackHeaderConfig(it) },
                                            onSetFunctionMode = { viewModel.setTracksFunctionMode(it) },
                                            onSetCopyModifier = { viewModel.setCopyModifierActive(it) },
                                            onToggleShowOutputTrack = { viewModel.toggleShowOutputTrack() },
                                            onSetCatchPlayheadMode = { viewModel.setCatchPlayheadMode(it) },
                                            onCatchPlayheadNow = { viewModel.triggerCatchPlayheadNow() },
                                            onOpenTrackSearch = { viewModel.setShowTrackSearch(true) },
                                            onSelectClip = { tid, cid -> viewModel.selectClip(tid, cid) },
                                            onOpenClipInPianoRoll = { tid, cid -> viewModel.openClipInPianoRoll(tid, cid) },
                                            onCreateClip = { tid, beat -> viewModel.createClipOnTrack(tid, beat) },
                                            onMoveClip = { clip, beat -> viewModel.moveClip(clip, beat) },
                                            onResizeClip = { clip, len -> viewModel.resizeClip(clip, len) },
                                            onSplitClipAtBeat = { clip, beat -> viewModel.splitClipAtBeat(clip, beat) },
                                            onDuplicateSelectedClip = { viewModel.duplicateSelectedClip() },
                                            onSplitSelectedClip = { viewModel.splitSelectedClipAtPlayhead() },
                                            onDeleteSelectedClip = { viewModel.deleteSelectedClip() },
                                            onCycleClipColor = { viewModel.cycleClipColor(it) },
                                            onSetClipColor = { clip, colorIdx -> viewModel.setClipColor(clip, colorIdx) },
                                            onSeekToBeat = { viewModel.seekToBeat(it) },
                                            onUpdateLoopRange = { l, r -> viewModel.updateLoopRange(l, r) },
                                            onUpdateProjectEndBars = { viewModel.setProjectEndBars(it) },
                                            onZoomChange = { viewModel.setArrangerZoom(it) },
                                            waveformProvider = { path -> viewModel.clipStore.getPeaks(path) },
                                            onOpenVocalPitchEditor = { cid -> viewModel.openVocalPitchEditorForClip(cid) },
                                            onToggleFreezeTrack = { tid -> viewModel.toggleFreezeTrack(tid) }
                                        ),
                                        workspaceActions = workspaceActions,
                                        regionActions = regionActions
                                    )
                                    }
                                }
                            }

                            if (uiState.bottomDrawer != BottomDrawerMode.NONE) {
                                Box(
                                    modifier = Modifier
                                        .weight(if (uiState.isBottomDrawerExpanded) 1f else uiState.drawerHeightFraction.coerceIn(0.26f, 0.72f))
                                        .fillMaxWidth()
                                ) {
                                val drawerShape = if (uiState.isBottomDrawerExpanded) {
                                    RoundedCornerShape(0.dp)
                                } else {
                                    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = if (uiState.isBottomDrawerExpanded) 66.dp else 0.dp)
                                        .liquidGlassDrawerSurface(
                                            shape = drawerShape,
                                            cornerRadius = if (uiState.isBottomDrawerExpanded) 0.dp else 24.dp,
                                            accentRim = StudioCyan,
                                            enabled = uiState.appSettings.liquidGlassEnabled
                                        )
                                ) {
                                    // Resizable Liquid Glass Bottom Drawer Handle (Guide p. 28)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(16.dp)
                                            .appleBouncyClick(pressedScale = 0.96f) { viewModel.toggleBottomDrawerExpanded() }
                                            .pointerInput(totalHeightPx) {
                                                detectVerticalDragGestures { _, dragAmount ->
                                                    val deltaFrac = -dragAmount / totalHeightPx
                                                    viewModel.setDrawerHeightFraction(curDrawerFrac + deltaFrac)
                                                }
                                            }
                                            .testTag("drawer_resize_handle"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            Modifier
                                                .width(46.dp)
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(StudioCyan.copy(alpha = 0.78f))
                                        )
                                    }

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        AnimatedContent(
                                            targetState = uiState.bottomDrawer,
                                            transitionSpec = {
                                                (slideInVertically(animationSpec = StudioMotion.DrawerSpringOffset) { it / 10 } +
                                                    scaleIn(initialScale = 0.97f, animationSpec = StudioMotion.DrawerSpringFloat) +
                                                    fadeIn(animationSpec = StudioMotion.DrawerSpringFloat))
                                                    .togetherWith(
                                                        slideOutVertically(animationSpec = StudioMotion.DrawerSpringOffset) { -it / 12 } +
                                                            scaleOut(targetScale = 0.97f, animationSpec = StudioMotion.DrawerSpringFloat) +
                                                            fadeOut(animationSpec = StudioMotion.DrawerSpringFloat)
                                                    )
                                            },
                                            label = "bottom_drawer_mode_content"
                                        ) { drawerMode ->
                                        when (drawerMode) {
                                            BottomDrawerMode.PLUGIN_TILES -> PluginTilesDrawer(
                                                modifier = Modifier.fillMaxSize().padding(bottom = 64.dp),
                                                trackDetails = uiState.selectedTrack,
                                                onUpdateTrack = { viewModel.updateTrack(it) },
                                                onUpdateEffect = { viewModel.updateEffect(it) },
                                                onDeleteEffect = { viewModel.deleteEffect(it) },
                                                onAddFxClick = { viewModel.openPluginLibrary(PluginKind.EFFECT) },
                                                onOpenInstrumentLibrary = { tid -> viewModel.openPluginLibrary(PluginKind.INSTRUMENT, tid) },
                                                onOpenEffectLibrary = { tid, fxId -> viewModel.openPluginLibrary(PluginKind.EFFECT, tid, fxId) },
                                                onUpdateInstrumentParam = { tid, pid, v -> viewModel.updateTrackInstrumentParam(tid, pid, v) },
                                                onUpdateEffectParam = { fx, pid, v -> viewModel.updateEffectParam(fx, pid, v) },
                                                viewMode = uiState.pluginAreaView,
                                                editMode = uiState.pluginAreaEditMode,
                                                auxBuses = snapshot.auxBuses,
                                                outputFxSlots = outputFxSlots,
                                                hasPluginClipboard = uiState.pluginClipboard != null,
                                                hasChannelStripClipboard = uiState.channelStripClipboard != null,
                                                onSetViewMode = { viewModel.mixerAndAuto.setPluginAreaView(it) },
                                                onToggleEditMode = { viewModel.mixerAndAuto.togglePluginAreaEditMode() },
                                                onOpenDetails = { viewModel.mixerAndAuto.openPluginDetails(it, fromMixer = false) },
                                                onAddMidiFx = { tid, type -> viewModel.mixerAndAuto.addMidiFx(tid, type) },
                                                onUpdateMidiFx = { tid, slot -> viewModel.mixerAndAuto.updateMidiFx(tid, slot) },
                                                onRemoveMidiFx = { tid, id -> viewModel.mixerAndAuto.removeMidiFx(tid, id) },
                                                onReorderMidiFx = { tid, f, t -> viewModel.mixerAndAuto.reorderMidiFx(tid, f, t) },
                                                onAddAudioFxAt = { tid, et, idx -> viewModel.mixerAndAuto.addAudioFxAt(tid, et, idx) },
                                                onReplaceAudioFx = { tid, eid, et -> viewModel.mixerAndAuto.replaceAudioFx(tid, eid, et) },
                                                onReorderAudioFx = { tid, f, t -> viewModel.mixerAndAuto.reorderAudioFx(tid, f, t) },
                                                onCopyAudioFx = { fx -> viewModel.mixerAndAuto.copyAudioFx(fx) },
                                                onPasteAudioFxAt = { tid, idx -> viewModel.mixerAndAuto.pasteAudioFxAt(tid, idx) },
                                                onAddSend = { tid, bus -> viewModel.mixerAndAuto.addSendToTrack(tid, bus) },
                                                onUpdateSend = { tid, idx, fn -> viewModel.mixerAndAuto.updateSend(tid, idx, fn) },
                                                onCopyFaderToSend = { tid, idx -> viewModel.mixerAndAuto.copyFaderToSend(tid, idx) },
                                                onRemoveSend = { tid, idx -> viewModel.mixerAndAuto.removeSend(tid, idx) },
                                                onAddAuxFx = { bus, et -> viewModel.mixerAndAuto.addAuxFx(bus, et) },
                                                onUpdateAuxFx = { bus, slot -> viewModel.mixerAndAuto.updateAuxFx(bus, slot) },
                                                onRemoveAuxFx = { bus, sid -> viewModel.mixerAndAuto.removeAuxFx(bus, sid) },
                                                onAddOutputFx = { et -> viewModel.mixerAndAuto.addOutputFx(et) },
                                                onOpenOutputFxLibrary = { viewModel.openPluginLibrary(PluginKind.EFFECT, MASTER_BUS_ID) },
                                                onUpdateOutputFx = { slot -> viewModel.mixerAndAuto.updateOutputFx(slot) },
                                                onRemoveOutputFx = { sid -> viewModel.mixerAndAuto.removeOutputFx(sid) },
                                                onReorderOutputFx = { f, t -> viewModel.mixerAndAuto.reorderOutputFx(f, t) },
                                                onSetAutomationMode = { tid, m -> viewModel.mixerAndAuto.setTrackAutomationMode(tid, m) },
                                                onCopyChannelStrip = { tid -> viewModel.mixerAndAuto.copyChannelStripSettings(tid) },
                                                onPasteChannelStrip = { tid, mode -> viewModel.mixerAndAuto.pasteChannelStripSettings(tid, mode) },
                                                onSwitchOffAllFx = { tid -> viewModel.mixerAndAuto.switchOffAllFx(tid) },
                                                onRemoveInactiveFx = { tid -> viewModel.mixerAndAuto.removeInactiveFx(tid) },
                                                onRemoveAllFx = { tid -> viewModel.mixerAndAuto.removeAllFx(tid) },
                                                onRemoveAllSends = { tid -> viewModel.mixerAndAuto.removeAllSends(tid) },
                                                onResetChannelStrip = { tid -> viewModel.mixerAndAuto.resetChannelStrip(tid) },
                                                onUpdateAuraChordsMidiFx = { tid, fn -> viewModel.auraChords.updateTrackMidiFxConfig(tid, fn) },
                                                onOpenAuraChords = { tid -> viewModel.openAuraChordsForTrack(tid) },
                                                onUpdateAuraOrbitMidiFx = { tid, fn -> viewModel.auraOrbit.updateTrackOrbitConfig(tid, fn) },
                                                onOpenAuraOrbit = { tid -> viewModel.openAuraOrbitForTrack(tid) }
                                            )
                                            BottomDrawerMode.PLAY_SURFACES -> PlaySurfacesDrawer(
                                                track = uiState.selectedTrack?.track,
                                                uiState = uiState,
                                                onSelectMode = { viewModel.setPlaySurfaceMode(it) },
                                                onToggleLock = { viewModel.togglePlaySurfaceLock() },
                                                onToggleSideControls = { viewModel.toggleSideControls() },
                                                onSideControlModeChange = { viewModel.setSideControlMode(it) },
                                                onPitchBendChange = { viewModel.setPitchBend(it) },
                                                onModWheelChange = { viewModel.setModWheel(it) },
                                                onNoteRepeatRateChange = { viewModel.setNoteRepeatRate(it) },
                                                onNoteRepeatGateChange = { viewModel.setNoteRepeatGate(it) },
                                                onVelocityModeChange = { viewModel.setVelocityMode(it) },
                                                onFixedVelocityChange = { viewModel.setFixedVelocity(it) },
                                                onShiftOctave = { viewModel.shiftPlaySurfaceOctave(it) },
                                                onSetRootNote = { viewModel.setPlaySurfaceRootNote(it) },
                                                onSelectScale = { viewModel.setPlaySurfaceScale(it) },
                                                onSetSustain = { viewModel.setSustain(it) },
                                                onToggleSustainLock = { viewModel.toggleSustainLock() },
                                                onKeyboardSizeChange = { viewModel.setKeyboardSize(it) },
                                                onToggleKeyNoteNames = { viewModel.toggleShowKeyNoteNames() },
                                                onTogglePolyPitchBend = { viewModel.togglePolyPitchBend() },
                                                onDrumPadSizeChange = { viewModel.setDrumPadSize(it) },
                                                onToggleDrumIcons = { viewModel.toggleShowDrumIcons() },
                                                onToggleGmDrumNames = { viewModel.toggleShowGmDrumNames() },
                                                onShiftDrumBank = { viewModel.shiftDrumBank(it) },
                                                onFretboardLayoutChange = { viewModel.setFretboardLayout(it) },
                                                onUpdateFretboardStringTuning = { idx, d -> viewModel.updateFretboardStringTuning(idx, d) },
                                                onShiftFretboardTranspose = { viewModel.shiftFretboardTranspose(it) },
                                                onToggleFretless = { viewModel.toggleFretlessMode() },
                                                onNoteOn = { pitch, vel -> viewModel.playSurfaceNoteOn(pitch, vel) },
                                                onNoteOff = { pitch -> viewModel.playSurfaceNoteOff(pitch) },
                                                onTriggerChord = { pitches, strumMs -> viewModel.triggerChordStrip(pitches, strumMs) },
                                                onToggleSpotErase = { viewModel.toggleSpotErase() },
                                                onToggleChordStripsEditMode = { viewModel.toggleChordStripsEditMode() },
                                                onUpdateCustomChordStrip = { idx, spec -> viewModel.updateCustomChordStrip(idx, spec) },
                                                onResetChordStripsToKey = { viewModel.resetCustomChordStripsToProjectKey() },
                                                isExpandedFullscreen = uiState.isBottomDrawerExpanded,
                                                onToggleExpandFullscreen = { viewModel.toggleBottomDrawerExpanded() },
                                                auraChordsContent = {
                                                    com.example.plugins.chords.AuraChordsView(
                                                        state = auraChordsState,
                                                        controller = viewModel.auraChords,
                                                        onSyncProjectRoot = { r -> viewModel.setPlaySurfaceRootNote(r) }
                                                    )
                                                },
                                                auraOrbitContent = {
                                                    com.example.plugins.orbit.AuraOrbitView(
                                                        state = auraOrbitState,
                                                        controller = viewModel.auraOrbit,
                                                        isPlaying = isPlaying
                                                    )
                                                }
                                            )
                                            BottomDrawerMode.PIANO_ROLL -> UnifiedEditorDispatcher(
                                                snapshot = snapshot,
                                                uiState = uiState,
                                                playheadBeatProvider = playheadBeatProvider,
                                                viewModel = viewModel,
                                                onResizeDrawerDelta = { deltaPx ->
                                                    val deltaFrac = -deltaPx / totalHeightPx
                                                    viewModel.setDrawerHeightFraction(curDrawerFrac + deltaFrac)
                                                }
                                            )
                                            BottomDrawerMode.MIXER -> TelemetryScope {
                                                val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                                val peakHoldLevels by viewModel.peakHoldLevels.collectAsStateWithLifecycle()
                                                ConsoleMixerView(
                                                    tracks = snapshot.tracks,
                                                    selectedTrackId = uiState.selectedTrack?.track?.id,
                                                    masterVolume = snapshot.project.masterVolume,
                                                    meterLevels = meterLevels,
                                                    onSelectTrack = { viewModel.selectTrack(it) },
                                                    onUpdateTrack = { id, fn -> viewModel.updateTrackById(id, fn) },
                                                    onSetMasterVolume = { viewModel.setMasterVolume(it) },
                                                    onOpenFxForTrack = { tid -> viewModel.selectTrack(tid); viewModel.toggleBottomDrawer(BottomDrawerMode.PLUGIN_TILES) },
                                                    snapshot = snapshot,
                                                    peakHoldLevels = peakHoldLevels,
                                                    mixerViewMode = uiState.mixerViewMode,
                                                    mixerOnOffQuickMode = uiState.mixerOnOffQuickMode,
                                                    mixerShowMeterBridge = uiState.mixerShowMeterBridge,
                                                    mixerTypeFilter = uiState.mixerTypeFilter,
                                                    mixerComponentFilter = uiState.mixerComponentFilter,
                                                    mixerSelectedStripIds = uiState.mixerSelectedStripIds,
                                                    mixerMultiSelectMode = uiState.mixerMultiSelectMode,
                                                    mixerPinnedAuxBus = uiState.mixerPinnedAuxBus,
                                                    mixerMiniViewTarget = uiState.mixerMiniViewTarget,
                                                    onSetMixerViewMode = { viewModel.mixerAndAuto.setMixerViewMode(it) },
                                                    onToggleOnOffQuickMode = { viewModel.mixerAndAuto.toggleMixerOnOffQuickMode() },
                                                    onToggleMeterBridge = { viewModel.mixerAndAuto.toggleMixerMeterBridge() },
                                                    onToggleTypeFilter = { viewModel.mixerAndAuto.toggleMixerTypeFilter(it) },
                                                    onToggleComponentFilter = { viewModel.mixerAndAuto.toggleMixerComponentFilter(it) },
                                                    onToggleMultiSelectMode = { viewModel.mixerAndAuto.toggleMixerMultiSelectMode() },
                                                    onToggleStripSelection = { viewModel.mixerAndAuto.toggleMixerStripSelection(it) },
                                                    onBatchRenameStrips = { viewModel.mixerAndAuto.batchRenameSelectedMixerStrips(it) },
                                                    onResetAllPeakHolds = { viewModel.resetAllPeakHolds() },
                                                    onAddSend = { tid, bus -> viewModel.mixerAndAuto.addSendToTrack(tid, bus) },
                                                    onPinAuxBus = { viewModel.mixerAndAuto.pinAuxBus(it) },
                                                    onSetTrackOutputBus = { tid, bus -> viewModel.mixerAndAuto.setTrackOutputBus(tid, bus) },
                                                    onSetAutomationMode = { tid, m -> viewModel.mixerAndAuto.setTrackAutomationMode(tid, m) },
                                                    onUpdateAuxBus = { bus, fn -> viewModel.mixerAndAuto.updateAuxBus(bus, fn) },
                                                    onAddAuxFx = { bus, et -> viewModel.mixerAndAuto.addAuxFx(bus, et) },
                                                    onUpdateAuxFx = { bus, slot -> viewModel.mixerAndAuto.updateAuxFx(bus, slot) },
                                                    onCreateTrackForAux = { bus -> viewModel.mixerAndAuto.createTrackForAuxBus(bus) },
                                                    onDeleteAuxBus = { bus -> viewModel.mixerAndAuto.deleteAuxBus(bus) },
                                                    onOpenMiniView = { viewModel.mixerAndAuto.openMixerMiniView(it) },
                                                    onOpenPluginDetails = { viewModel.mixerAndAuto.openPluginDetails(it, fromMixer = true) },
                                                    onUpdateTrackEffect = { viewModel.updateEffect(it) },
                                                    onUpdateMidiFx = { tid, slot -> viewModel.mixerAndAuto.updateMidiFx(tid, slot) },
                                                    onUpdateOutputFx = { slot -> viewModel.mixerAndAuto.updateOutputFx(slot) },
                                                    onOpenOutputView = {
                                                        viewModel.mixerAndAuto.setPluginAreaView(PluginAreaViewMode.OUTPUT)
                                                        viewModel.toggleBottomDrawer(BottomDrawerMode.PLUGIN_TILES)
                                                    },
                                                    onOpenOutputFxLibrary = { viewModel.openPluginLibrary(PluginKind.EFFECT, MASTER_BUS_ID) },
                                                    onToggleMetronome = { viewModel.toggleMetronome() },
                                                    masteringEnabled = uiState.masteringState.enabled,
                                                    onOpenMasteringAssistant = { viewModel.setShowMasteringAssistant(true) },
                                                    modifier = Modifier.fillMaxSize().padding(bottom = 64.dp)
                                                )
                                            }
                                            BottomDrawerMode.REMIX_FX -> RemixFxDrawer(
                                                state = uiState.remixFxState,
                                                bpm = snapshot.project.bpm,
                                                onUpdateState = { fn -> viewModel.updateRemixFx(fn) },
                                                onReset = { viewModel.resetRemixFx() },
                                                modifier = Modifier.fillMaxSize().padding(bottom = 64.dp)
                                            )
                                            BottomDrawerMode.NONE -> Unit
                                        }
                                        }
                                    }
                                }
                                }
                            }
                        }
                    } // end Layer 1 Row
                    } // end Layer 1 Box (.layerBackdrop)

                    // === LAYER 2: Sibling Floating Liquid Glass Chrome, Side Drawers, Modals & Overlays ===
                    // Strictly siblings of MainWorkspaceLayer — NEVER nested inside layerBackdrop!
                    CompositionLocalProvider(LocalStudioBackdrop provides studioBackdrop) {
                        // 1. Compact Screen Floating Liquid Glass Slide-Over Drawers (Real Optical Refraction + Spring)
                        val showCompactSideDrawer = !isWideTablet &&
                            (uiState.isInspectorVisible || uiState.isBrowserVisible || uiState.isQuickFaderVisible)
                        AnimatedVisibility(
                            visible = showCompactSideDrawer,
                            enter = fadeIn(animationSpec = StudioMotion.DrawerSpringFloat),
                            exit = fadeOut(animationSpec = StudioMotion.DrawerSpringFloat)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .clickable {
                                        if (uiState.isBrowserVisible) viewModel.toggleBrowser()
                                        if (uiState.isInspectorVisible) viewModel.toggleInspector()
                                        if (uiState.isQuickFaderVisible) viewModel.toggleQuickFader()
                                    }
                            )
                        }
                        AnimatedVisibility(
                            visible = showCompactSideDrawer,
                            enter = slideInHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } +
                                fadeIn(animationSpec = StudioMotion.DrawerSpringFloat),
                            exit = slideOutHorizontally(animationSpec = StudioMotion.DrawerSpringOffset) { -it } +
                                fadeOut(animationSpec = StudioMotion.DrawerSpringFloat),
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 10.dp, top = 66.dp, bottom = 66.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .liquidGlassDrawerSurface(
                                        shape = RoundedCornerShape(24.dp),
                                        cornerRadius = 24.dp,
                                        enabled = uiState.appSettings.liquidGlassEnabled
                                    )
                            ) {
                            CompositionLocalProvider(LocalStudioBackdrop provides null) {
                            Box(modifier = Modifier.fillMaxHeight().graphicsLayer()) {
                            when {
                                uiState.isQuickFaderVisible -> TelemetryScope {
                                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                    QuickFaderPanel(
                                        trackWithDetails = uiState.selectedTrack,
                                        masterVolume = snapshot.project.masterVolume,
                                        meterLevels = meterLevels,
                                        showSecondFader = uiState.showSecondFader,
                                        onToggleSecondFader = { viewModel.toggleSecondFader() },
                                        onUpdateTrack = { viewModel.updateTrack(it) },
                                        onMasterVolumeChange = { viewModel.setMasterVolume(it) },
                                        onOpenFullMixer = { viewModel.toggleQuickFader(); viewModel.toggleBottomDrawer(BottomDrawerMode.MIXER) },
                                        modifier = Modifier.fillMaxHeight()
                                    )
                                }
                                uiState.isBrowserVisible -> SoundBrowserPanel(
                                    selectedTrackName = uiState.selectedTrack?.track?.name,
                                    customPatches = uiState.customPatches,
                                    favorites = uiState.browserFavorites,
                                    sampleFolders = uiState.sampleFolders,
                                    installedPacks = uiState.installedSoundPacks,
                                    replaceMode = uiState.browserReplaceMode,
                                    previewVolume = uiState.browserPreviewVolume,
                                    flatView = uiState.browserFlatView,
                                    loopChordsMode = uiState.loopChordsMode,
                                    onApplyInstrumentPreset = { pid, pr -> viewModel.applyInstrumentPresetFromBrowser(pid, pr) },
                                    onAuditionInstrumentPreset = { pid, pr -> viewModel.applyInstrumentPresetFromBrowser(pid, pr) },
                                    onApplyCustomPatch = { viewModel.applyCustomPatch(it) },
                                    onDeleteCustomPatch = { viewModel.deleteCustomPatch(it) },
                                    onToggleFavorite = { viewModel.toggleBrowserFavorite(it) },
                                    onAuditionLoop = { viewModel.auditionLoop(it) },
                                    onPlaceLoopAtPlayhead = {
                                        if (uiState.mainWorkspaceView == com.example.viewmodel.MainWorkspaceView.LIVE_LOOPS) {
                                            viewModel.liveLoopsAndChords.addBrowserLoopToLiveLoops(it)
                                        } else {
                                            viewModel.placeLoopAtPlayhead(it)
                                        }
                                    },
                                    onCreateTrackWithLoop = { viewModel.createTrackWithLoop(it) },
                                    onPlaceOneShot = { viewModel.placeOneShotAtPlayhead(it) },
                                    onToggleReplaceMode = { viewModel.toggleBrowserReplaceMode() },
                                    onPreviewVolumeChange = { viewModel.setBrowserPreviewVolume(it) },
                                    onToggleFlatView = { viewModel.toggleBrowserFlatView() },
                                    onLoopChordsModeChange = { viewModel.setLoopChordsMode(it) },
                                    onToggleSoundPack = { viewModel.toggleSoundPackInstalled(it) },
                                    onRequestAddSampleFolder = { addSampleFolderLauncher.launch(null) },
                                    onDeleteSampleFolder = { viewModel.deleteSampleFolder(it) },
                                    onRequestImportMidi = { importMidiLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                                    modifier = Modifier
                                        .width(292.dp)
                                        .fillMaxHeight()
                                )
                                else -> TelemetryScope {
                                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                                    val audioInputPeak by viewModel.audioInputPeak.collectAsStateWithLifecycle()
                                    TrackInspectorPanel(
                                        trackWithDetails = uiState.selectedTrack,
                                        selectedClip = uiState.selectedClipWithTrack?.second,
                                        meterLevel = uiState.selectedTrack?.track?.id?.let { meterLevels[it] } ?: StereoPeakLevel(),
                                    inspectorLevelIsRegion = uiState.inspectorLevelIsRegion,
                                    isPinned = uiState.isInspectorPinned,
                                    onSetLevelRegion = { viewModel.setInspectorLevelRegion(it) },
                                    onTogglePin = { viewModel.toggleInspectorPinned() },
                                    onUpdateTrack = { viewModel.updateTrack(it) },
                                    onSaveCustomPatch = { viewModel.saveSelectedTrackAsCustomPatch(it) },
                                    onDeleteTrack = { viewModel.deleteTrack(it) },
                                    onRenameClip = { c, n -> viewModel.renameClip(c, n) },
                                    onResizeClip = { c, l -> viewModel.resizeClip(c, l) },
                                    onAddFxClick = { viewModel.openPluginLibrary(PluginKind.EFFECT) },
                                    onUpdateEffect = { viewModel.updateEffect(it) },
                                    onDeleteEffect = { viewModel.deleteEffect(it) },
                                    onOpenPluginLibrary = { kind -> viewModel.openPluginLibrary(kind) },
                                    onOpenInstrumentDetails = { tid -> viewModel.mixerAndAuto.openPluginDetails(com.example.viewmodel.PluginDetailsTarget.TrackInstrument(tid), fromMixer = false) },
                                    onUpdateInstrumentParam = { tid, pid, v -> viewModel.updateTrackInstrumentParam(tid, pid, v) },
                                    onAuditionDrumPitch = { tid, pitch -> viewModel.auditionNoteOn(tid, pitch, 115) },
                                    inspectorLevel = uiState.inspectorLevel,
                                    onSetInspectorLevel = { viewModel.setInspectorLevel(it) },
                                    selectedClips = uiState.selectedClips,
                                    selectedLiveCell = uiState.selectedLiveCell,
                                    selectedChord = uiState.selectedChord,
                                    cellDefaults = uiState.cellDefaults,
                                    copiedPositionBeat = uiState.copiedPositionBeat,
                                    copiedLengthBeats = uiState.copiedLengthBeats,
                                    onUpdateSelectedClips = { viewModel.updateSelectedClips(it) },
                                    onCopyPosLen = { viewModel.copyRegionPositionAndLength(it) },
                                    onApplyGlobalChords = { viewModel.liveLoopsAndChords.applyGlobalChordsToRegion(it) },
                                    onOpenBounceInPlace = { viewModel.setShowBounceInPlace(true) },
                                    onOpenNormalizeGain = { viewModel.setShowNormalizeGain(true) },
                                    onUpdateLiveCell = { viewModel.liveLoopsAndChords.updateLiveCell(it) },
                                    onEditChord = { viewModel.setEditingChordId(it) },
                                    onPreviewChord = { viewModel.liveLoopsAndChords.previewChordByEntity(it) },
                                    onUpdateChord = { viewModel.liveLoopsAndChords.updateChord(it) },
                                    onUpdateCellDefaults = { viewModel.updateCellDefaults(it) },
                                    selectedNotes = uiState.selectedNotesInActiveClip,
                                    scaleQuantizeRoot = uiState.pianoRollScaleQuantizeRoot,
                                    scaleQuantizeName = uiState.pianoRollScaleQuantizeName,
                                    onQuantizeNotesTime = { step, str -> viewModel.editorAndSession.quantizeSelectedNotesTime(step, str) },
                                    onQuantizeNotesScale = { root, sc -> viewModel.editorAndSession.quantizeSelectedNotesToScale(root, sc) },
                                    onUpdateSelectedNotes = { fn -> viewModel.editorAndSession.updateSelectedNotes(fn) },
                                    selectedSceneIndex = uiState.selectedLiveSceneIndex ?: 0,
                                    selectedScene = uiState.selectedLiveScene,
                                    onRenameScenes = { pat -> viewModel.editorAndSession.renameSelectedScenes(pat) },
                                    onUpdateSceneSettings = { idx, tm, qs -> viewModel.editorAndSession.updateSceneSettings(idx, tm, qs) },
                                    onCopyPlayingCellsHere = { idx -> viewModel.editorAndSession.copyPlayingCellsToScene(idx) },
                                    onReorderScene = { idx, d -> viewModel.editorAndSession.reorderScene(idx, d) },
                                    onDuplicateScene = { idx -> viewModel.editorAndSession.duplicateScene(idx) },
                                    onInsertEmptyScene = { idx -> viewModel.editorAndSession.insertEmptySceneAt(idx) },
                                    onDeleteScene = { idx -> viewModel.editorAndSession.deleteScene(idx) },
                                    activeAutomationParam = uiState.activeAutomationLaneParam,
                                    selectedAutomationPoint = selectedAutomationPoint,
                                    selectedAutomationPointCount = uiState.selectedAutomationPointIds.size,
                                    onUpdateAutomationPointNumeric = { b, v, c, sc, st ->
                                        viewModel.mixerAndAuto.updateSelectedAutomationPointNumeric(b, v, c, sc, st)
                                    },
                                    onCopyAutomationPoints = { cut -> viewModel.mixerAndAuto.copySelectedAutomationPoints(cut) },
                                    onDeleteAutomationPoints = { viewModel.mixerAndAuto.deleteSelectedAutomationPoints() },
                                    selectedMarker = uiState.selectedMarker,
                                    onAddMarkerAtPlayhead = { viewModel.mixerAndAuto.addMarkerAtPlayhead() },
                                    onUpdateMarker = { viewModel.mixerAndAuto.updateMarker(it) },
                                    onSetCycleToMarker = { m, r -> viewModel.mixerAndAuto.setCycleToMarker(m, r) },
                                    onDeleteMarker = { viewModel.mixerAndAuto.deleteMarker(it) },
                                    activeStepPattern = activeStepPattern,
                                    stepSelectedRowId = uiState.stepSequencerSelectedRowId,
                                    stepSelectedCoord = uiState.selectedStepCoord,
                                    stepInspectorTab = uiState.stepInspectorTab,
                                    onSelectStepInspectorTab = { viewModel.setStepInspectorTab(it) },
                                    onUpdateStepPattern = { viewModel.editorAndSession.updateActiveStepPattern(it) },
                                    onCopyStepRow = { viewModel.editorAndSession.copyStepRow(it) },
                                    onPasteStepRow = { rid, so -> viewModel.editorAndSession.pasteStepRow(rid, so) },
                                    onCopyStepCell = { activeStepPattern?.let { viewModel.editorAndSession.copySelectedStep(it) } },
                                    onPasteStepCell = { viewModel.editorAndSession.pasteToSelectedStep() },
                                    audioInputPeak = audioInputPeak,
                                    isRecording = uiState.isRecording,
                                    onRecordAudioClick = handleRecordClick,
                                    onImportVocalAudio = { tid ->
                                        pendingVocalImportTrackId = tid
                                        importVocalAudioLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*", "*/*"))
                                    },
                                    onOpenVocalPitchEditor = { cid -> viewModel.openVocalPitchEditorForClip(cid) },
                                    modifier = Modifier
                                        .width(288.dp)
                                        .fillMaxHeight()
                                )
                                }
                            }
                            } // end graphicsLayer scroll isolator
                            } // end CompositionLocalProvider(LocalStudioBackdrop provides null)
                            } // end outer glass Box
                        }

                        // 2. Floating Liquid Glass Top Control Bar
                        TopTransportBar(
                            state = com.example.ui.components.TopTransportState(
                                projectName = snapshot.project.name,
                                bpm = snapshot.project.bpm,
                                timeSigNumerator = snapshot.project.timeSigNumerator,
                                timeSigDenominator = snapshot.project.timeSigDenominator,
                                keySignatureLabel = snapshot.project.keySignatureLabel,
                                isPlaying = isPlaying,
                                isRecording = uiState.isRecording,
                                isLoopEnabled = snapshot.project.isLoopEnabled,
                                isMetronomeEnabled = snapshot.project.isMetronomeEnabled,
                                isCountInEnabled = uiState.isCountInEnabled,
                                countInBeatRemaining = uiState.countInBeatRemaining,
                                controlBarConfig = uiState.controlBarConfig,
                                lastMidiActivityMs = uiState.lastMidiActivityMs,
                                activeTrackCount = snapshot.tracks.count { it.track.isEnabled && !it.track.isStackMaster },
                                pluginCount = AuraPluginRegistry.allDescriptors.size,
                                canUndo = uiState.canUndo,
                                canRedo = uiState.canRedo,
                                isReplaceRecordingMode = uiState.isReplaceRecordingMode,
                                hasFlashback = uiState.hasAudioFlashback || uiState.hasMidiFlashback,
                                countInLength = uiState.countInLength,
                                metronomeBehavior = uiState.metronomeBehavior,
                                masteringEnabled = uiState.masteringState.enabled,
                                quickHelpEnabled = uiState.quickHelpEnabled,
                                liquidGlassEnabled = uiState.appSettings.liquidGlassEnabled,
                                learnMidiActive = uiState.isLearnMidiActive
                            ),
                            playheadBeatProvider = playheadBeatProvider,
                            cpuLoadFlow = viewModel.cpuLoadPercent,
                            dspTelemetryReader = viewModel::readDspTelemetry,
                            cpuProfilerReader = viewModel::readCpuProfilerSnapshot,
                            callbacks = com.example.ui.components.TopTransportCallbacks(
                                onOpenProjects = { viewModel.setShowMediaBay(true) },
                                onOpenPlugins = { viewModel.openPluginLibrary(PluginKind.INSTRUMENT) },
                                onUndo = { viewModel.undo() },
                                onRedo = { viewModel.redo() },
                                onReturnToZero = { viewModel.returnToZero() },
                                onStop = { viewModel.stopPlayback() },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onPlayFromLastStart = { viewModel.playFromLastStartPosition() },
                                onToggleRecord = handleRecordClick,
                                onToggleLoop = { viewModel.toggleLoop() },
                                onToggleCountIn = { viewModel.toggleCountIn() },
                                onToggleMetronome = { viewModel.toggleMetronome() },
                                onDragBpm = { viewModel.setBpm(it) },
                                onOpenBpmDialog = { viewModel.setShowBpmDialog(true) },
                                onOpenSignaturesDialog = { viewModel.setShowSignaturesDialog(true) },
                                onOpenTuner = { viewModel.setShowTunerDialog(true) },
                                onOpenMidiSettings = { viewModel.setShowMidiSettings(true) },
                                onOpenCustomizeControlBar = { viewModel.setShowCustomizeControlBar(true) },
                                onExportWav = { viewModel.exportCurrentProjectToWav() },
                                onToggleReplaceMode = { viewModel.toggleReplaceRecordingMode() },
                                onTriggerFlashback = { viewModel.triggerFlashbackCapture() },
                                onSetCountInLength = { viewModel.setCountInLength(it) },
                                onSetMetronomeBehavior = { viewModel.setMetronomeBehavior(it) },
                                onCopyPlayheadPosition = { viewModel.copyPlayheadPosition() },
                                onPastePlayheadPosition = { viewModel.pastePlayheadPosition() },
                                onOpenRecordingSettings = { viewModel.setShowRecordingSettings(true) },
                                onOpenMasteringAssistant = { viewModel.setShowMasteringAssistant(true) },
                                onToggleQuickHelp = { viewModel.toggleQuickHelp() },
                                onOpenLearnMidi = { viewModel.setShowLearnMidiDialog(true) },
                                onOpenSettings = { viewModel.setShowSettingsDialog(true) },
                                onOpenExport = { viewModel.setShowExportDialog(true) }
                            ),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )

                        // 3. Floating Liquid Glass Bottom View Control Bar (with Liquid Sliding Pill)
                        BottomViewControlBar(
                            isBrowserVisible = uiState.isBrowserVisible,
                            isInspectorVisible = uiState.isInspectorVisible,
                            isQuickFaderVisible = uiState.isQuickFaderVisible,
                            hasSavedHiddenLayout = uiState.savedHiddenLayout != null,
                            activeDrawer = uiState.bottomDrawer,
                            isDrawerExpanded = uiState.isBottomDrawerExpanded,
                            onToggleBrowser = { viewModel.toggleBrowser() },
                            onToggleInspector = { viewModel.toggleInspector() },
                            onToggleQuickFader = { viewModel.toggleQuickFader() },
                            onDoubleTapBar = { viewModel.toggleDoubleTapViewControlBar() },
                            onToggleDrawer = { viewModel.toggleBottomDrawer(it) },
                            onToggleExpandDrawer = { viewModel.toggleBottomDrawerExpanded() },
                            remixFxActive = uiState.remixFxState.isAnyFxEngaged,
                            liquidGlassEnabled = uiState.appSettings.liquidGlassEnabled,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )

                        // 4. All Modals, Popovers & Plugin Details inside Layer 2 for genuine Kyant0/Backdrop refraction!
            if (uiState.showMediaBaySheet) {
                MediaBayDialog(
                    projects = uiState.projects,
                    activeProjectId = snapshot.project.id,
                    quickLookProjectId = uiState.quickLookProjectId,
                    exportStatus = uiState.exportStatus,
                    onDismiss = { viewModel.dismissExportStatus(); viewModel.setShowMediaBay(false) },
                    onSelectProject = { viewModel.switchProject(it) },
                    onToggleQuickLook = { viewModel.toggleQuickLookPreview(it) },
                    onCreateEmpty = { n, b, tn, td, kr, km, sr -> viewModel.createNewEmptyProject(n, b, tn, td, kr, km, sr) },
                    onCreateDemo = { viewModel.createNewDemoProject() },
                    onRenameProject = { id, n -> viewModel.renameProject(id, n) },
                    onDuplicateProject = { viewModel.duplicateProject(it) },
                    onDeleteProject = { viewModel.deleteProject(it) },
                    onExportWav = { viewModel.exportCurrentProjectToWav() },
                    onCreateLiveLoopsStarter = { viewModel.createLiveLoopsStarterProject(it) },
                    onCreateStarterTemplate = { viewModel.createStarterTemplateProject(it) }
                )
            }
            if (uiState.showAddTrackDialog) {
                AddTrackDialog(
                    onDismiss = { viewModel.setShowAddTrackDialog(false) },
                    onCreate = { name, inst, rt, col, cnt, br, ps -> viewModel.addTracks(name, inst, rt, col, cnt, br, ps) },
                    onCreateSessionPlayer = { type, style, addChords ->
                        viewModel.editorAndSession.addSessionPlayerTrack(type, style, addChords)
                    }
                )
            }
            if (uiState.showBpmDialog) {
                NumericInputDialog(
                    title = "Темп проекта (BPM)",
                    initialValue = snapshot.project.bpm,
                    minValue = 40.0,
                    maxValue = 240.0,
                    step = 0.5,
                    unitSuffix = "BPM",
                    allowNegative = false,
                    allowDecimals = true,
                    showTapTempo = true,
                    onDismiss = { viewModel.setShowBpmDialog(false) },
                    onConfirm = { viewModel.setBpm(it); viewModel.setShowBpmDialog(false) }
                )
            }
            if (uiState.showSignaturesDialog) {
                val prefsStore = LocalStudioUiPrefsStore.current
                ProjectSignaturesDialog(
                    project = snapshot.project,
                    onSave = { n, d, kr, km, sr ->
                        prefsStore.setScaleRoot(kr)
                        prefsStore.setScaleId(if (km) "natural_minor" else "major")
                        viewModel.updateProjectSignatures(n, d, kr, km, sr)
                    },
                    onDismiss = { viewModel.setShowSignaturesDialog(false) }
                )
            }
            if (uiState.showCustomizeControlBarDialog) {
                CustomizeControlBarDialog(
                    config = uiState.controlBarConfig,
                    onUpdate = { viewModel.updateControlBarConfig(it) },
                    onDismiss = { viewModel.setShowCustomizeControlBar(false) }
                )
            }
            if (uiState.showTunerDialog) {
                TelemetryScope {
                    val tunerReading by viewModel.tunerReading.collectAsStateWithLifecycle()
                    ChromaticTunerDialog(
                        tunerEngine = viewModel.tunerEngine,
                        reading = tunerReading,
                        onDismiss = { viewModel.setShowTunerDialog(false) }
                    )
                }
            }
            if (uiState.showMidiSettingsDialog) {
                MidiSettingsDialog(
                    devices = uiState.midiDevices,
                    virtualMidiIn = uiState.virtualMidiInEnabled,
                    virtualMidiOut = uiState.virtualMidiOutEnabled,
                    sampleRate = snapshot.project.sampleRate,
                    lastMidiSummary = uiState.lastMidiNoteSummary,
                    onToggleVirtualIn = { viewModel.toggleVirtualMidiIn() },
                    onToggleVirtualOut = { viewModel.toggleVirtualMidiOut() },
                    onRefreshDevices = { viewModel.refreshMidiDevices() },
                    onDismiss = { viewModel.setShowMidiSettings(false) }
                )
            }
            if (uiState.showTrackSearchDialog) {
                TrackSearchDialog(
                    tracks = snapshot.tracks,
                    onSelectTrack = { viewModel.selectTrack(it) },
                    onDismiss = { viewModel.setShowTrackSearch(false) }
                )
            }
            // Logic Pro pp. 101-200 Modals: Edit Chord, Take Folder Comping, Bounce in Place, Normalize Gain, Stem Splitter, Recording Settings, Split Overlap
            uiState.editingChordId?.let { cid ->
                val chord = snapshot.chords.firstOrNull { it.id == cid }
                if (chord != null) {
                    EditChordDialog(
                        chord = chord,
                        midiCaptureActive = uiState.midiChordCaptureActive,
                        onToggleMidiCapture = { viewModel.toggleMidiChordCapture() },
                        onPreview = { viewModel.liveLoopsAndChords.previewChordByEntity(it) },
                        onSave = { viewModel.liveLoopsAndChords.updateChord(it); viewModel.setEditingChordId(null) },
                        onDelete = {
                            viewModel.selectChord(cid, false)
                            viewModel.liveLoopsAndChords.deleteSelectedChords()
                            viewModel.setEditingChordId(null)
                        },
                        onDismiss = { viewModel.setEditingChordId(null) }
                    )
                }
            }
            if (uiState.showBounceInPlaceDialog) {
                BounceInPlaceDialog(
                    defaultName = uiState.selectedClipWithTrack?.second?.clip?.name ?: "Region",
                    onBounce = { name, newTr, srcBeh, fx, tail, norm, includeAuto ->
                        viewModel.regionOps.bounceSelectedRegionsInPlace(name, newTr, srcBeh, fx, tail, norm, includeAuto)
                        viewModel.setShowBounceInPlace(false)
                    },
                    onDismiss = { viewModel.setShowBounceInPlace(false) }
                )
            }
            if (uiState.showBounceCellsDialog) {
                BounceCellsInPlaceDialog(
                    selectedCount = uiState.selectedLiveCellIds.size.coerceAtLeast(1),
                    onDismiss = { viewModel.setShowBounceCellsDialog(false) },
                    onConfirm = { newTr, srcAct, fx, secondPass, tail, norm ->
                        viewModel.editorAndSession.bounceSelectedCellsInPlace(newTr, srcAct, fx, secondPass, tail, norm)
                        viewModel.setShowBounceCellsDialog(false)
                    }
                )
            }
            if (uiState.showNormalizeGainDialog) {
                NormalizeRegionGainDialog(
                    onApply = { loud, lvl, eq ->
                        viewModel.regionOps.normalizeSelectedAudioRegions(loud, lvl, eq)
                        viewModel.setShowNormalizeGain(false)
                    },
                    onDismiss = { viewModel.setShowNormalizeGain(false) }
                )
            }
            if (uiState.showRecordingSettingsDialog) {
                RecordingSettingsDialog(
                    cycleOnBehavior = uiState.recordingCycleOnBehavior,
                    cycleOffBehavior = uiState.recordingCycleOffBehavior,
                    onSave = { cycOn, cycOff ->
                        viewModel.setRecordingBehaviors(cycOn, cycOff)
                    },
                    onDismiss = { viewModel.setShowRecordingSettings(false) }
                )
            }
            uiState.pendingSplitRequest?.let { req ->
                OverlappingNotesSplitDialog(
                    request = req,
                    onChoose = { mode ->
                        viewModel.regionOps.executeSplitClip(req.clipId, req.splitBeatGlobal, mode)
                        viewModel.dismissPendingSplitRequest()
                    },
                    onDismiss = { viewModel.dismissPendingSplitRequest() }
                )
            }

            // Part 4: Step Sequencer Patterns & Templates Browser Dialog (Guide pp. 304-305)
            if (uiState.showStepPatternsBrowser) {
                val fallbackPat = activeStepPattern ?: StepPatternConfig.defaultDrumPattern()
                val curTrack = uiState.selectedTrack?.track
                StepPatternsBrowserDialog(
                    currentPattern = fallbackPat,
                    projectKeyRoot = snapshot.project.keyRoot,
                    userTemplates = uiState.stepSequencerTemplates,
                    trackTemplateJson = curTrack?.stepTrackTemplateJson.orEmpty(),
                    trackName = curTrack?.name ?: "Track",
                    onLoadPattern = { loaded ->
                        viewModel.editorAndSession.updateActiveStepPattern { loaded }
                    },
                    onSaveUserTemplate = { name ->
                        viewModel.editorAndSession.saveStepSequencerTemplate(name, fallbackPat)
                    },
                    onSaveTrackTemplate = {
                        viewModel.editorAndSession.saveStepTemplateForTrack(fallbackPat)
                    },
                    onClearTrackTemplate = {
                        viewModel.editorAndSession.clearStepTemplateForTrack()
                    },
                    onDismiss = { viewModel.setShowStepPatternsBrowser(false) }
                )
            }

            // Mastering Assistant Dialog (Real DSP Analysis + Real-Time Stereo Out Mastering)
            if (uiState.showMasteringAssistantDialog) {
                TelemetryScope {
                    val meterLevels by viewModel.meterLevels.collectAsStateWithLifecycle()
                    MasteringAssistantDialog(
                        state = uiState.masteringState,
                        isAnalyzing = uiState.isAnalyzingMaster,
                        masterMeterLevel = meterLevels[MASTER_BUS_ID] ?: StereoPeakLevel(),
                        onAnalyze = { viewModel.runMasteringAnalysis() },
                        onUpdateState = { fn -> viewModel.updateMasteringState(fn) },
                        onDismiss = { viewModel.setShowMasteringAssistant(false) }
                    )
                }
            }

            // Full-Width Plug-in Details View Overlay
            uiState.pluginDetailsTarget?.let { target ->
                PluginDetailsView(
                    target = target,
                    snapshot = snapshot,
                    openedFromMixer = uiState.pluginDetailsFromMixer,
                    controlSize = uiState.pluginControlSize,
                    adaptiveLayout = uiState.pluginAdaptiveLayout,
                    sectionOverlayVisible = uiState.pluginSectionOverlayVisible,
                    hasPresetClipboard = uiState.presetClipboard != null,
                    onClose = { viewModel.mixerAndAuto.closePluginDetails() },
                    onSelectTarget = { next -> viewModel.mixerAndAuto.openPluginDetails(next, uiState.pluginDetailsFromMixer) },
                    onSetControlSize = { viewModel.mixerAndAuto.setPluginControlSize(it) },
                    onToggleAdaptiveLayout = { viewModel.mixerAndAuto.togglePluginAdaptiveLayout() },
                    onToggleSectionOverlay = { viewModel.mixerAndAuto.togglePluginSectionOverlay() },
                    onCopyPreset = { p1, p2, p3 -> viewModel.mixerAndAuto.copyPresetParams(p1, p2, p3) },
                    onPastePreset = { viewModel.mixerAndAuto.pastePresetToTarget(target) },
                    onUpdateAudioFx = { viewModel.updateEffect(it) },
                    onSetSideChain = { fx, srcTid, srcBus -> viewModel.mixerAndAuto.setAudioFxSideChain(fx, srcTid, srcBus) },
                    onUpdateMidiFx = { tid, slot -> viewModel.mixerAndAuto.updateMidiFx(tid, slot) },
                    onUpdateTrackSynth = { tid, fn -> viewModel.updateTrackById(tid, fn) },
                    onUpdateAuxFx = { bus, slot -> viewModel.mixerAndAuto.updateAuxFx(bus, slot) },
                    onUpdateOutputFx = { slot -> viewModel.mixerAndAuto.updateOutputFx(slot) },
                    onUpdateInstrumentParam = { tid, pid, v -> viewModel.updateTrackInstrumentParam(tid, pid, v) },
                    onApplyInstrumentPreset = { tid, pr -> viewModel.applyTrackInstrumentPreset(tid, pr) },
                    onUpdateEffectParam = { fx, pid, v -> viewModel.updateEffectParam(fx, pid, v) },
                    onApplyEffectPreset = { fx, pr -> viewModel.applyEffectPreset(fx, pr) },
                    onOpenPluginLibrary = { kind, tid, fxId -> viewModel.openPluginLibrary(kind, tid, fxId) },
                    onRequestImportSample = { tid ->
                        pendingSampleImportTrackId = tid
                        importAudioSampleLauncher.launch(arrayOf("*/*"))
                    },
                    sustainHoldActive = uiState.sustainLocked || uiState.sustainActive,
                    onSelectLibraryAndPreset = { tid, libPath, prId ->
                        viewModel.selectSamplerLibraryAndPreset(tid, libPath, prId)
                    },
                    onAuditionChord = { tid -> viewModel.auditionSamplerChord(tid) },
                    onAuditionNote = { tid, pitch -> viewModel.auditionSamplerNote(tid, pitch) },
                    onLiveNoteOn = { tid, pitch, vel -> viewModel.auditionNoteOn(tid, pitch, vel) },
                    onLiveNoteOff = { tid, pitch -> viewModel.auditionNoteOff(tid, pitch) },
                    onDumpMidiNotes = { tid, notes, beats, title ->
                        viewModel.dumpPluginMidiToClip(tid, notes, beats, title)
                    },
                    onToggleSustainHold = { tid, active -> viewModel.toggleSamplerSustainHold(tid, active) },
                    onRequestImportSf2 = { tid ->
                        pendingSamplerTrackId = tid
                        importSf2Launcher.launch(arrayOf("*/*"))
                    },
                    onRequestImportSfzFolder = { tid ->
                        pendingSamplerTrackId = tid
                        importSfzFolderLauncher.launch(null)
                    },
                    onRequestImportSfzZip = { tid ->
                        pendingSamplerTrackId = tid
                        importSfzZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                    },
                    onUpdateInstrumentParamsBatch = { tid, batch -> viewModel.updateTrackInstrumentParamsBatch(tid, batch) },
                    onRequestImportVital = { tid ->
                        pendingAuraWaveTrackId = tid
                        importVitalLauncher.launch(arrayOf("*/*"))
                    },
                    onRequestImportWavetable = { tid ->
                        pendingAuraWaveTrackId = tid
                        importWavetableLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*", "*/*"))
                    },
                    onOpenVocalPitchEditor = { tid -> viewModel.openVocalPitchEditorForTrack(tid) },
                    extendedFxConfigs = uiState.extendedFxConfigs,
                    onUpdateExtendedFxConfig = { fxId, fallback, fn -> viewModel.updateExtendedFxConfig(fxId, fallback, fn) }
                )
            }

            // Plugin Library Sheet rendered ABOVE PluginDetailsView so "Сменить плагин" opens on top of fullscreen plugins!
            if (uiState.showPluginLibrarySheet) {
                val isMasterTarget = uiState.pluginLibraryTargetTrackId == MASTER_BUS_ID
                val targetTrack = if (isMasterTarget) null else {
                    snapshot.tracks.firstOrNull { it.track.id == uiState.pluginLibraryTargetTrackId }
                        ?: uiState.selectedTrack
                }
                PluginLibrarySheet(
                    initialTab = uiState.pluginLibraryInitialTab,
                    targetTrackName = if (isMasterTarget) "Master Stereo Out" else targetTrack?.track?.name,
                    activeInstrumentPluginId = targetTrack?.track?.instrumentPluginId,
                    isReplacingEffect = uiState.pluginLibraryReplaceFxId != null,
                    browserFavorites = uiState.browserFavorites,
                    onSelectPlugin = { viewModel.selectPluginFromLibrary(it) },
                    onToggleFavorite = { viewModel.togglePluginFavorite(it) },
                    onDismiss = { viewModel.closePluginLibrary() }
                )
            }

            // Full-Screen AuraTune Lite-Melodyne Pitch Editor Overlay (nondestructive TD-PSOLA)
            pitchEditorClipId?.let { editClipId ->
                val targetClip = snapshot.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == editClipId }?.clip
                if (targetClip != null) {
                    com.example.plugins.effects.vocal.AuraTunePitchEditor(
                        clip = targetClip,
                        clipStore = viewModel.clipStore,
                        initialScaleRoot = snapshot.project.keyRoot,
                        initialScaleId = com.example.plugins.effects.vocal.AuraTuneProjectScaleBus.currentScaleId(),
                        onApplyTunedClip = { cid, tunedPath, editsJson ->
                            viewModel.applyVocalPitchEdits(cid, tunedPath, editsJson)
                        },
                        onResetToOriginal = { cid ->
                            viewModel.resetVocalPitchEdits(cid)
                        },
                        onClose = { viewModel.closeVocalPitchEditor() }
                    )
                }
            }

            // Unified App & Project Settings Dialog
            if (uiState.showSettingsDialog) {
                SettingsSheetDialog(
                    appSettings = uiState.appSettings,
                    klopfgeistConfig = uiState.klopfgeistConfig,
                    tuningConfig = uiState.tuningConfig,
                    sampleRate = snapshot.project.sampleRate,
                    countInLength = uiState.countInLength,
                    recordingCycleOn = uiState.recordingCycleOnBehavior,
                    recordingCycleOff = uiState.recordingCycleOffBehavior,
                    moveAutomationMode = uiState.moveAutomationWithRegions,
                    midiDevices = uiState.midiDevices,
                    virtualMidiIn = uiState.virtualMidiInEnabled,
                    virtualMidiOut = uiState.virtualMidiOutEnabled,
                    onUpdateAppSettings = { viewModel.updateAppSettings(it) },
                    onUpdateKlopfgeist = { viewModel.updateKlopfgeist(it) },
                    onUpdateTuning = { viewModel.updateTuning(it) },
                    onSetSampleRate = { viewModel.setProjectSampleRate(it) },
                    onSetCountInLength = { viewModel.setCountInLength(it) },
                    onSetRecordingCycleOn = {
                        viewModel.setRecordingBehaviors(it, uiState.recordingCycleOffBehavior)
                    },
                    onSetRecordingCycleOff = {
                        viewModel.setRecordingBehaviors(uiState.recordingCycleOnBehavior, it)
                    },
                    onSetMoveAutomationMode = { viewModel.mixerAndAuto.setMoveAutomationWithRegions(it) },
                    onToggleVirtualMidiIn = { viewModel.toggleVirtualMidiIn() },
                    onToggleVirtualMidiOut = { viewModel.toggleVirtualMidiOut() },
                    onTestMetronomeClick = { viewModel.testMetronomeClick() },
                    onDismiss = { viewModel.setShowSettingsDialog(false) }
                )
            }

            // Part 5: Full Export & Share Dialog (WAV/AIFF/M4A/MIDI/Stems ZIP — Guide pp. 409-416)
            if (uiState.showExportDialog) {
                val bpb = snapshot.project.timeSigNumerator.coerceAtLeast(1)
                val cycStartBar = (snapshot.project.loopStartBeat / bpb).toInt() + 1
                val cycEndBar = (snapshot.project.loopEndBeat / bpb).toInt().coerceAtLeast(cycStartBar)
                val maxClipBeat = snapshot.tracks.flatMap { it.clips }.maxOfOrNull { it.clip.startBeat + it.clip.lengthBeats } ?: (bpb * 4.0)
                val endBars = kotlin.math.ceil(maxClipBeat / bpb).toInt().coerceAtLeast(4)
                ExportOptionsDialog(
                    projectName = snapshot.project.name,
                    cycleStartBar = cycStartBar,
                    cycleEndBar = cycEndBar,
                    projectEndBars = endBars,
                    masteringEnabled = uiState.masteringState.enabled,
                    exportStatus = uiState.exportStatus,
                    lastCompletedExport = uiState.lastCompletedExport,
                    liquidGlassEnabled = uiState.appSettings.liquidGlassEnabled,
                    onStartExport = { cfg -> viewModel.runProjectExport(cfg) },
                    onShareExport = { res ->
                        try {
                            val shareIntent = viewModel.buildExportShareIntent(res)
                            context.startActivity(Intent.createChooser(shareIntent, "Поделиться ${res.file.name}"))
                        } catch (_: Exception) {
                        }
                    },
                    onDismiss = { viewModel.setShowExportDialog(false) }
                )
            }

            // Part 5: Learn MIDI Hardware Controller Mapping Dialog (Guide pp. 460-470)
            if (uiState.showLearnMidiDialog) {
                LearnMidiDialog(
                    assignments = uiState.learnMidiAssignments,
                    isLearning = uiState.isLearnMidiActive,
                    pendingTarget = uiState.learnMidiPendingTarget,
                    preferFocusedTrack = uiState.learnMidiPreferFocusedTrack,
                    ignoreMidiNotesWhileLearning = uiState.learnMidiIgnoreNotes,
                    lastMidiSummary = uiState.lastMidiNoteSummary,
                    liquidGlassEnabled = uiState.appSettings.liquidGlassEnabled,
                    onToggleLearning = { viewModel.toggleLearnMidiActive() },
                    onSelectPendingTarget = { viewModel.setLearnMidiPendingTarget(it) },
                    onTogglePreferFocused = { viewModel.toggleLearnMidiPreferFocused() },
                    onToggleIgnoreNotes = { viewModel.toggleLearnMidiIgnoreNotes() },
                    onAddManualAssignment = { t, cc -> viewModel.addManualLearnMidiAssignment(t, cc) },
                    onUpdateAssignment = { viewModel.updateLearnMidiAssignment(it) },
                    onDeleteAssignment = { viewModel.deleteLearnMidiAssignment(it) },
                    onDeleteProjectAssignments = { viewModel.deleteProjectLearnMidiAssignments() },
                    onDeleteAllAssignments = { viewModel.deleteAllLearnMidiAssignments() },
                    onDismiss = { viewModel.setShowLearnMidiDialog(false) }
                )
            }

            // Quick Help (?) Contextual Coaching Floating Liquid Glass Banner
            AnimatedVisibility(
                visible = uiState.quickHelpEnabled,
                enter = slideInVertically(animationSpec = StudioMotion.DrawerSpringOffset) { -it } +
                    scaleIn(initialScale = 0.90f, animationSpec = StudioMotion.PopoverSpring) +
                    fadeIn(animationSpec = StudioMotion.PopoverSpring),
                exit = slideOutVertically(animationSpec = StudioMotion.DrawerSpringOffset) { -it } +
                    fadeOut(animationSpec = StudioMotion.DrawerSpringFloat),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 66.dp)
            ) {
                QuickHelpFloatingBanner(
                    workspaceView = uiState.mainWorkspaceView,
                    bottomDrawer = uiState.bottomDrawer,
                    masteringEnabled = uiState.masteringState.enabled,
                    onDismiss = { viewModel.toggleQuickHelp() }
                )
            }

            // 5. Layer 2 Floating Glass Overlay Host (Popovers, Radial Menu & Hoisted Layer-1 Alerts)
            GlassOverlayHostLayer(
                controller = glassOverlayController,
                modifier = Modifier.fillMaxSize()
            )

            // 5.5 Compact Track Freeze Offline Render Progress Pill
            freezeProgress?.let { fp ->
                val pctInt = (fp.progress * 100f).toInt().coerceIn(0, 100)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 68.dp)
                        .widthIn(min = 240.dp, max = 340.dp)
                        .liquidGlassFloatingWindow(cornerRadius = 16.dp, accentRim = StudioCyan)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("track_freeze_progress_pill"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "❄ Заморозка «${fp.trackName}»…",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = StudioTextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "$pctInt%",
                            style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                            color = StudioCyan
                        )
                    }
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { fp.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = StudioCyan,
                        trackColor = Color.White.copy(alpha = 0.14f)
                    )
                }
            }

            // 6. Floating Liquid Glass Toast Pill Banner (Apple Spring Pop)
            var lastToast by remember { mutableStateOf("") }
            if (uiState.toastMessage != null) lastToast = uiState.toastMessage.orEmpty()
            AnimatedVisibility(
                visible = uiState.toastMessage != null,
                enter = slideInVertically(animationSpec = StudioMotion.DrawerSpringOffset) { it / 2 } +
                    scaleIn(initialScale = 0.84f, animationSpec = StudioMotion.PopoverSpring) +
                    fadeIn(animationSpec = StudioMotion.PopoverSpring),
                exit = slideOutVertically(animationSpec = StudioMotion.DrawerSpringOffset) { it / 2 } +
                    scaleOut(targetScale = 0.88f, animationSpec = StudioMotion.DrawerSpringFloat) +
                    fadeOut(animationSpec = StudioMotion.DrawerSpringFloat),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 68.dp)
            ) {
                Box(
                    modifier = Modifier
                        .studioLiquidGlass(
                            shape = CircleShape,
                            accentRim = StudioCyan,
                            accentIntensity = 0.48f,
                            blurRadius = 12.dp,
                            refractionHeight = 12.dp,
                            refractionAmount = 22.dp,
                            enabled = uiState.appSettings.liquidGlassEnabled
                        )
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(lastToast, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                }
            }
                    } // end CompositionLocalProvider(LocalStudioBackdrop)
                } // end BoxWithConstraints
            } // end CompositionLocalProvider(LocalGlassOverlayHost)
        }
    }
}
