package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.example.audio.SessionPlayerConfig
import com.example.audio.StepPatternConfig
import com.example.data.ClipWithNotes
import com.example.data.DefaultRegionType
import com.example.data.LiveLoopCellEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.NoteColorMode
import com.example.data.ProjectSnapshot
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioTextSecondary
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.StudioViewModel

/**
 * Unified Logic Pro for iPad Editors Dispatcher (Guide pp. 206-300):
 * Automatically selects Audio Editor, Piano Roll, Session Player Editor, or Step Sequencer
 * based on the selected Region OR Live Loops Cell (wrapped in CellEditorWrapper).
 */
@Composable
fun UnifiedEditorDispatcher(
    snapshot: ProjectSnapshot,
    uiState: StudioUiState,
    playheadBeatProvider: () -> Double,
    viewModel: StudioViewModel,
    onResizeDrawerDelta: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val editingCell = uiState.editingCellInEditorId?.let { id ->
        snapshot.liveLoopCells.firstOrNull { it.id == id }
    }

    if (editingCell != null) {
        val cellTrackDetails = snapshot.tracks.firstOrNull { it.track.id == editingCell.trackId }
            ?: uiState.selectedTrack
        val isCellPlaying = uiState.activeLiveCellsByTrack[editingCell.trackId]?.first == editingCell.id

        CellEditorWrapper(
            cell = editingCell,
            isCellPlaying = isCellPlaying,
            automationView = uiState.editorAutomationView,
            automationParam = uiState.editorAutomationParam,
            onToggleCellPlay = { viewModel.liveLoopsAndChords.triggerOrQueueCell(editingCell) },
            onToggleAutomationView = { viewModel.toggleEditorAutomationView() },
            onUpdateCell = { viewModel.liveLoopsAndChords.updateLiveCell(it) },
            onExitCellEditor = { viewModel.closeCellEditorMode() },
            modifier = modifier
        ) {
            when (editingCell.regionTypeEnum) {
                DefaultRegionType.SESSION_PLAYER -> {
                    val fallbackType = viewModel.editorAndSession.inferSessionPlayerType(cellTrackDetails?.track)
                    val config = remember(editingCell.sessionPlayerJson, fallbackType) {
                        SessionPlayerConfig.fromJson(editingCell.sessionPlayerJson, fallbackType)
                    }
                    CompactPatternGeneratorView(
                        regionName = editingCell.name,
                        config = config,
                        onUpdateConfig = { viewModel.editorAndSession.updateActiveSessionPlayerConfig(it) },
                        onSwitchStyle = { viewModel.editorAndSession.switchSessionPlayerStyle(it) },
                        onConvertToMidi = { viewModel.liveLoopsAndChords.convertCellToMidi(editingCell) },
                        onResizeDrawerDelta = onResizeDrawerDelta,
                        onClose = { viewModel.closeCellEditorMode() }
                    )
                }

                DefaultRegionType.PATTERN -> {
                    val isDrum = cellTrackDetails?.track?.isDrumTrack == true
                    val pattern = remember(editingCell.patternJson, isDrum, snapshot.project.keyRoot) {
                        StepPatternConfig.fromJson(editingCell.patternJson, isDrum, snapshot.project.keyRoot)
                    }
                    StepSequencerView(
                        regionName = editingCell.name,
                        pattern = pattern,
                        isDrumTrack = isDrum,
                        playheadBeat = playheadBeatProvider(),
                        regionStartBeat = 0.0,
                        learnMode = uiState.stepSequencerLearnMode,
                        selectedRowId = uiState.stepSequencerSelectedRowId,
                        hasPageClipboard = uiState.stepSequencerPageClipboard != null,
                        liveRecord = uiState.stepSequencerLiveRecord,
                        midiIn = uiState.stepSequencerMidiIn,
                        templates = uiState.stepSequencerTemplates,
                        onUpdatePattern = { viewModel.editorAndSession.updateActiveStepPattern(it) },
                        onSetLearnMode = { viewModel.setStepSequencerLearnMode(it) },
                        onSelectRow = { viewModel.setStepSequencerSelectedRowId(it) },
                        onToggleLiveRecord = { viewModel.toggleStepSequencerLiveRecord() },
                        onToggleMidiIn = { viewModel.toggleStepSequencerMidiIn() },
                        onCopyPage = { pat, pIdx, cut -> viewModel.editorAndSession.copyStepSequencerPage(pat, pIdx, cut) },
                        onPastePage = { viewModel.editorAndSession.pasteStepSequencerPage(it) },
                        onClearPage = { viewModel.editorAndSession.clearStepSequencerPage(it) },
                        onSaveTemplate = { n, pat -> viewModel.editorAndSession.saveStepSequencerTemplate(n, pat) },
                        onConvertToMidi = { viewModel.liveLoopsAndChords.convertCellToMidi(editingCell) },
                        onSeparateByKitPiece = { viewModel.editorAndSession.separatePatternRegionByKitPiece() },
                        onResizeDrawerDelta = onResizeDrawerDelta,
                        onClose = { viewModel.closeCellEditorMode() },
                        liveRecVelocity = uiState.stepLiveRecVelocity,
                        liveRecNoteLength = uiState.stepLiveRecNoteLength,
                        liveRecQuantize = uiState.stepLiveRecQuantize,
                        liveRecMpe = uiState.stepLiveRecMpe,
                        stepSelectMode = uiState.stepSelectMode,
                        selectedStepCoord = uiState.selectedStepCoord,
                        hasStepClipboard = uiState.stepCellClipboard != null,
                        hasRowClipboard = uiState.stepRowClipboard != null,
                        midiInCursor = uiState.stepMidiInCursor,
                        verticalAutoZoom = uiState.stepVerticalAutoZoom,
                        zoomFocusedRow = uiState.stepZoomFocusedRow,
                        onOpenPatternsBrowser = { viewModel.setShowStepPatternsBrowser(true) },
                        onToggleLiveRecVelocity = { viewModel.toggleStepLiveRecVelocity() },
                        onToggleLiveRecNoteLength = { viewModel.toggleStepLiveRecNoteLength() },
                        onToggleLiveRecQuantize = { viewModel.toggleStepLiveRecQuantize() },
                        onToggleLiveRecMpe = { viewModel.toggleStepLiveRecMpe() },
                        onToggleStepSelectMode = { viewModel.toggleStepSelectMode() },
                        onSelectStepCell = { rId, sIdx -> viewModel.selectStepCell(rId, sIdx) },
                        onCopySelectedStep = { viewModel.editorAndSession.copySelectedStep(pattern) },
                        onPasteSelectedStep = { viewModel.editorAndSession.pasteToSelectedStep() },
                        onRepeatSelectedStep = { viewModel.editorAndSession.repeatSelectedStep() },
                        onClearSelectedStep = { viewModel.editorAndSession.clearSelectedStep() },
                        onCopyRow = { row -> viewModel.editorAndSession.copyStepRow(row) },
                        onPasteRow = { rId, settingsOnly -> viewModel.editorAndSession.pasteStepRow(rId, settingsOnly) },
                        onSaveTrackTemplate = { viewModel.editorAndSession.saveStepTemplateForTrack(pattern) },
                        onClearTrackTemplate = { viewModel.editorAndSession.clearStepTemplateForTrack() },
                        onToggleVerticalAutoZoom = { viewModel.toggleStepVerticalAutoZoom() },
                        onToggleZoomFocusedRow = { viewModel.toggleStepZoomFocusedRow() },
                        onOpenStepInspector = {
                            viewModel.setStepInspectorTab(if (uiState.selectedStepCoord != null) 2 else 0)
                            if (!uiState.isInspectorVisible) viewModel.toggleInspector()
                        }
                    )
                }

                DefaultRegionType.AUDIO -> {
                    val tr = cellTrackDetails?.track
                    if (tr != null) {
                        val syntheticClip = remember(editingCell) { cellToSyntheticAudioClip(editingCell) }
                        AudioEditorView(
                            track = tr,
                            clip = syntheticClip,
                            clipStore = viewModel.clipStore,
                            playheadBeat = playheadBeatProvider(),
                            beatsPerBar = snapshot.project.timeSigNumerator,
                            bpm = snapshot.project.bpm,
                            snapToGrid = uiState.tracksSnapToGrid,
                            automationView = uiState.editorAutomationView,
                            automationParam = uiState.editorAutomationParam,
                            catchPlayheadMode = uiState.editorCatchPlayheadMode,
                            onToggleSnap = { viewModel.setTracksSnapToGrid(!uiState.tracksSnapToGrid) },
                            onToggleAutomationView = { viewModel.toggleEditorAutomationView() },
                            onSelectAutomationParam = { viewModel.setEditorAutomationParam(it) },
                            onSetCatchMode = { viewModel.setEditorCatchPlayheadMode(it) },
                            onSeek = { viewModel.seekToBeat(it) },
                            onTogglePlay = { viewModel.liveLoopsAndChords.triggerOrQueueCell(editingCell) },
                            onUpdateClip = { updated ->
                                viewModel.liveLoopsAndChords.updateLiveCell(
                                    editingCell.copy(
                                        cellLengthBeats = updated.lengthBeats.coerceAtLeast(1.0),
                                        isLooped = updated.isLooped,
                                        isMuted = updated.isMuted,
                                        isReversed = updated.isReversed,
                                        gainDb = updated.gainDb,
                                        playbackSpeed = updated.playbackSpeed,
                                        cellAutomationJson = updated.regionAutomationJson
                                    )
                                )
                            },
                            onSplitAtPlayhead = {},
                            onDeleteClip = {
                                viewModel.liveLoopsAndChords.deleteLiveCell(editingCell.id)
                                viewModel.closeCellEditorMode()
                            },
                            onResizeDrawerDelta = onResizeDrawerDelta,
                            onClose = { viewModel.closeCellEditorMode() }
                        )
                    }
                }

                DefaultRegionType.MIDI -> {
                    if (cellTrackDetails != null) {
                        val cellNotes = remember(editingCell.notesSpec, editingCell.id) {
                            parseCellNotesSpec(editingCell)
                        }
                        val syntheticPair = remember(editingCell, cellNotes, cellTrackDetails) {
                            cellTrackDetails to ClipWithNotes(
                                clip = MidiClipEntity(
                                    id = -editingCell.id,
                                    trackId = editingCell.trackId,
                                    name = editingCell.name,
                                    startBeat = 0.0,
                                    lengthBeats = editingCell.cellLengthBeats.coerceAtLeast(1.0),
                                    regionType = DefaultRegionType.MIDI.name
                                ),
                                notes = cellNotes
                            )
                        }
                        val saveCellNotes: (List<MidiNoteEntity>) -> Unit = { updatedNotes ->
                            viewModel.liveLoopsAndChords.updateLiveCell(
                                editingCell.copy(notesSpec = serializeCellNotesSpec(updatedNotes))
                            )
                        }
                        PianoRollView(
                            selectedPair = syntheticPair,
                            playheadBeatProvider = { playheadBeatProvider() % editingCell.cellLengthBeats.coerceAtLeast(1.0) },
                            config = PianoRollConfig(
                                tool = uiState.pianoRollTool,
                                quantizeGrid = uiState.quantizeGrid,
                                zoomX = uiState.pianoRollZoomX,
                                zoomY = uiState.pianoRollZoomY,
                                selectedNoteIds = uiState.selectedNoteIds,
                                selectMode = uiState.pianoRollSelectMode,
                                noteColorMode = uiState.pianoRollNoteColorMode,
                                showNoteLabels = uiState.pianoRollShowNoteLabels,
                                bpm = snapshot.project.bpm
                            ),
                            callbacks = PianoRollCallbacks(
                                onBackToArranger = { viewModel.closeCellEditorMode() },
                                onSelectTool = { viewModel.setPianoRollTool(it) },
                                onSelectQuantize = { viewModel.setQuantizeGrid(it) },
                                onCommitSketchedNotes = { drafts, _ ->
                                    val baseId = (cellNotes.maxOfOrNull { it.id } ?: 0L) + 1L
                                    val added = drafts.mapIndexed { i, d ->
                                        MidiNoteEntity(
                                            id = baseId + i,
                                            clipId = -editingCell.id,
                                            pitch = d.pitch,
                                            startBeat = d.startBeat,
                                            durationBeats = d.durationBeats,
                                            velocity = d.velocity,
                                            pitchCurveJson = d.pitchCurveJson
                                        )
                                    }
                                    saveCellNotes(cellNotes + added)
                                },
                                onUpdateNotePitchCurve = { nid, json ->
                                    saveCellNotes(cellNotes.map { if (it.id == nid) it.copy(pitchCurveJson = json) else it })
                                },
                                onApplyQuantize = {
                                    val step = uiState.quantizeGrid.stepBeats.coerceAtLeast(0.125)
                                    saveCellNotes(cellNotes.map { n ->
                                        n.copy(startBeat = (kotlin.math.round(n.startBeat / step) * step).coerceAtLeast(0.0))
                                    })
                                },
                                onZoomChange = { zx, zy -> viewModel.setPianoRollZoom(zx, zy) },
                                onAddNote = { pitch, beat, dur ->
                                    val step = uiState.quantizeGrid.stepBeats.coerceAtLeast(0.25)
                                    val nextId = (cellNotes.maxOfOrNull { it.id } ?: 0L) + 1L
                                    saveCellNotes(
                                        cellNotes + MidiNoteEntity(
                                            id = nextId,
                                            clipId = -editingCell.id,
                                            pitch = pitch.coerceIn(24, 96),
                                            startBeat = beat.coerceIn(0.0, (editingCell.cellLengthBeats - 0.125).coerceAtLeast(0.0)),
                                            durationBeats = (dur ?: step).coerceAtLeast(0.125),
                                            velocity = 100
                                        )
                                    )
                                    viewModel.setSelectedNoteIds(setOf(nextId))
                                },
                                onAddChordNotes = { pitches, beat, dur ->
                                    val step = uiState.quantizeGrid.stepBeats.coerceAtLeast(0.25)
                                    var nextId = (cellNotes.maxOfOrNull { it.id } ?: 0L) + 1L
                                    val added = pitches.distinct().map { p ->
                                        MidiNoteEntity(
                                            id = nextId++,
                                            clipId = -editingCell.id,
                                            pitch = p.coerceIn(24, 96),
                                            startBeat = beat.coerceIn(0.0, (editingCell.cellLengthBeats - 0.125).coerceAtLeast(0.0)),
                                            durationBeats = (dur ?: step).coerceAtLeast(0.125),
                                            velocity = 100
                                        )
                                    }
                                    saveCellNotes(cellNotes + added)
                                    viewModel.setSelectedNoteIds(added.map { it.id }.toSet())
                                },
                                onMoveNote = { n, p, b ->
                                    saveCellNotes(cellNotes.map {
                                        if (it.id == n.id) it.copy(
                                            pitch = p.coerceIn(0, 96),
                                            startBeat = b.coerceIn(0.0, (editingCell.cellLengthBeats - it.durationBeats).coerceAtLeast(0.0))
                                        ) else it
                                    })
                                },
                                onMoveNotes = { updates ->
                                    if (updates.isNotEmpty()) {
                                        saveCellNotes(cellNotes.map { note ->
                                            val target = updates[note.id]
                                            if (target != null) {
                                                note.copy(
                                                    pitch = target.first.coerceIn(0, 96),
                                                    startBeat = target.second.coerceIn(0.0, (editingCell.cellLengthBeats - note.durationBeats).coerceAtLeast(0.0))
                                                )
                                            } else note
                                        })
                                    }
                                },
                                onResizeNote = { n, d ->
                                    saveCellNotes(cellNotes.map {
                                        if (it.id == n.id) it.copy(durationBeats = d.coerceAtLeast(0.125)) else it
                                    })
                                },
                                onDeleteNote = { n ->
                                    saveCellNotes(cellNotes.filterNot { it.id == n.id })
                                    viewModel.setSelectedNoteIds(uiState.selectedNoteIds - n.id)
                                },
                                onDeleteSelectedNotes = {
                                    val ids = uiState.selectedNoteIds
                                    if (ids.isNotEmpty()) {
                                        saveCellNotes(cellNotes.filterNot { it.id in ids })
                                        viewModel.setSelectedNoteIds(emptySet())
                                    }
                                },
                                onSetVelocity = { n, v ->
                                    saveCellNotes(cellNotes.map { if (it.id == n.id) it.copy(velocity = v.coerceIn(1, 127)) else it })
                                },
                                onAuditionOn = { tid, pitch -> viewModel.auditionNoteOn(tid, pitch) },
                                onAuditionOff = { tid, pitch -> viewModel.auditionNoteOff(tid, pitch) },
                                onToggleSelectMode = { viewModel.togglePianoRollSelectMode() },
                                onCycleNoteColorMode = {
                                    val all = NoteColorMode.entries
                                    viewModel.setPianoRollNoteColorMode(all[(all.indexOf(uiState.pianoRollNoteColorMode) + 1) % all.size])
                                },
                                onToggleNoteLabels = { viewModel.togglePianoRollNoteLabels() },
                                onSelectNote = { id, add ->
                                    val next = if (add || uiState.pianoRollSelectMode) {
                                        if (id in uiState.selectedNoteIds) uiState.selectedNoteIds - id else uiState.selectedNoteIds + id
                                    } else setOf(id)
                                    viewModel.setSelectedNoteIds(next)
                                },
                                onSetSelectedNoteIds = { viewModel.setSelectedNoteIds(it) },
                                onApplyStrum = { ms, up ->
                                    val updated = com.example.audio.MidiHumanizeEngine.applyStrumizer(
                                        notes = cellNotes,
                                        bpm = snapshot.project.bpm,
                                        strumMs = ms,
                                        strumUp = up,
                                        clipLengthBeats = editingCell.cellLengthBeats
                                    )
                                    saveCellNotes(updated)
                                },
                                onApplyHumanize = { v, t ->
                                    val updated = com.example.audio.MidiHumanizeEngine.applyHumanizer(
                                        notes = cellNotes,
                                        velocityRange = v,
                                        timingTicks = t,
                                        clipLengthBeats = editingCell.cellLengthBeats
                                    )
                                    saveCellNotes(updated)
                                },
                                onSyncScaleToPlaySurface = { root, scaleId -> viewModel.syncScaleSelection(root, scaleId) },
                                onResizeDrawerDelta = onResizeDrawerDelta,
                                onSeekToBeat = { viewModel.seekToBeat(it) }
                            )
                        )
                    }
                }
            }
        }
        return
    }

    // Standard Tracks Area Region Editor Dispatch
    val selectedPair = uiState.selectedClipWithTrack
    val selectedTrack = selectedPair?.first?.track
    val selectedClip = selectedPair?.second?.clip

    when (selectedClip?.regionTypeEnum) {
        DefaultRegionType.AUDIO -> {
            if (selectedTrack != null) {
                AudioEditorView(
                    track = selectedTrack,
                    clip = selectedClip,
                    clipStore = viewModel.clipStore,
                    playheadBeat = playheadBeatProvider(),
                    beatsPerBar = snapshot.project.timeSigNumerator,
                    bpm = snapshot.project.bpm,
                    snapToGrid = uiState.tracksSnapToGrid,
                    automationView = uiState.editorAutomationView,
                    automationParam = uiState.editorAutomationParam,
                    catchPlayheadMode = uiState.editorCatchPlayheadMode,
                    onToggleSnap = { viewModel.setTracksSnapToGrid(!uiState.tracksSnapToGrid) },
                    onToggleAutomationView = { viewModel.toggleEditorAutomationView() },
                    onSelectAutomationParam = { viewModel.setEditorAutomationParam(it) },
                    onSetCatchMode = { viewModel.setEditorCatchPlayheadMode(it) },
                    onSeek = { viewModel.seekToBeat(it) },
                    onTogglePlay = { viewModel.togglePlayPause() },
                    onUpdateClip = { updated -> viewModel.updateSelectedClips { updated } },
                    onSplitAtPlayhead = { viewModel.splitSelectedClipAtPlayhead() },
                    onDeleteClip = { viewModel.deleteSelectedClip() },
                    onResizeDrawerDelta = onResizeDrawerDelta,
                    onClose = { viewModel.closeBottomDrawer() },
                    onOpenVocalPitchEditor = { cid -> viewModel.openVocalPitchEditorForClip(cid) },
                    modifier = modifier
                )
            }
        }

        DefaultRegionType.SESSION_PLAYER -> {
            val fallbackType = viewModel.editorAndSession.inferSessionPlayerType(selectedTrack)
            val config = remember(selectedClip.sessionPlayerJson, fallbackType) {
                SessionPlayerConfig.fromJson(selectedClip.sessionPlayerJson, fallbackType)
            }
            CompactPatternGeneratorView(
                regionName = selectedClip.name,
                config = config,
                onUpdateConfig = { viewModel.editorAndSession.updateActiveSessionPlayerConfig(it) },
                onSwitchStyle = { viewModel.editorAndSession.switchSessionPlayerStyle(it) },
                onConvertToMidi = { viewModel.editorAndSession.convertSelectedClipToType(DefaultRegionType.MIDI) },
                onResizeDrawerDelta = onResizeDrawerDelta,
                onClose = { viewModel.closeBottomDrawer() },
                modifier = modifier
            )
        }

        DefaultRegionType.PATTERN -> {
            val isDrum = selectedTrack?.isDrumTrack == true
            val pattern = remember(selectedClip.patternJson, isDrum, snapshot.project.keyRoot) {
                StepPatternConfig.fromJson(selectedClip.patternJson, isDrum, snapshot.project.keyRoot)
            }
            StepSequencerView(
                regionName = selectedClip.name,
                pattern = pattern,
                isDrumTrack = isDrum,
                playheadBeat = playheadBeatProvider(),
                regionStartBeat = selectedClip.startBeat,
                learnMode = uiState.stepSequencerLearnMode,
                selectedRowId = uiState.stepSequencerSelectedRowId,
                hasPageClipboard = uiState.stepSequencerPageClipboard != null,
                liveRecord = uiState.stepSequencerLiveRecord,
                midiIn = uiState.stepSequencerMidiIn,
                templates = uiState.stepSequencerTemplates,
                onUpdatePattern = { viewModel.editorAndSession.updateActiveStepPattern(it) },
                onSetLearnMode = { viewModel.setStepSequencerLearnMode(it) },
                onSelectRow = { viewModel.setStepSequencerSelectedRowId(it) },
                onToggleLiveRecord = { viewModel.toggleStepSequencerLiveRecord() },
                onToggleMidiIn = { viewModel.toggleStepSequencerMidiIn() },
                onCopyPage = { pat, pIdx, cut -> viewModel.editorAndSession.copyStepSequencerPage(pat, pIdx, cut) },
                onPastePage = { viewModel.editorAndSession.pasteStepSequencerPage(it) },
                onClearPage = { viewModel.editorAndSession.clearStepSequencerPage(it) },
                onSaveTemplate = { n, pat -> viewModel.editorAndSession.saveStepSequencerTemplate(n, pat) },
                onConvertToMidi = { viewModel.editorAndSession.convertSelectedClipToType(DefaultRegionType.MIDI) },
                onSeparateByKitPiece = { viewModel.editorAndSession.separatePatternRegionByKitPiece() },
                onResizeDrawerDelta = onResizeDrawerDelta,
                onClose = { viewModel.closeBottomDrawer() },
                liveRecVelocity = uiState.stepLiveRecVelocity,
                liveRecNoteLength = uiState.stepLiveRecNoteLength,
                liveRecQuantize = uiState.stepLiveRecQuantize,
                liveRecMpe = uiState.stepLiveRecMpe,
                stepSelectMode = uiState.stepSelectMode,
                selectedStepCoord = uiState.selectedStepCoord,
                hasStepClipboard = uiState.stepCellClipboard != null,
                hasRowClipboard = uiState.stepRowClipboard != null,
                midiInCursor = uiState.stepMidiInCursor,
                verticalAutoZoom = uiState.stepVerticalAutoZoom,
                zoomFocusedRow = uiState.stepZoomFocusedRow,
                onOpenPatternsBrowser = { viewModel.setShowStepPatternsBrowser(true) },
                onToggleLiveRecVelocity = { viewModel.toggleStepLiveRecVelocity() },
                onToggleLiveRecNoteLength = { viewModel.toggleStepLiveRecNoteLength() },
                onToggleLiveRecQuantize = { viewModel.toggleStepLiveRecQuantize() },
                onToggleLiveRecMpe = { viewModel.toggleStepLiveRecMpe() },
                onToggleStepSelectMode = { viewModel.toggleStepSelectMode() },
                onSelectStepCell = { rId, sIdx -> viewModel.selectStepCell(rId, sIdx) },
                onCopySelectedStep = { viewModel.editorAndSession.copySelectedStep(pattern) },
                onPasteSelectedStep = { viewModel.editorAndSession.pasteToSelectedStep() },
                onRepeatSelectedStep = { viewModel.editorAndSession.repeatSelectedStep() },
                onClearSelectedStep = { viewModel.editorAndSession.clearSelectedStep() },
                onCopyRow = { row -> viewModel.editorAndSession.copyStepRow(row) },
                onPasteRow = { rId, settingsOnly -> viewModel.editorAndSession.pasteStepRow(rId, settingsOnly) },
                onSaveTrackTemplate = { viewModel.editorAndSession.saveStepTemplateForTrack(pattern) },
                onClearTrackTemplate = { viewModel.editorAndSession.clearStepTemplateForTrack() },
                onToggleVerticalAutoZoom = { viewModel.toggleStepVerticalAutoZoom() },
                onToggleZoomFocusedRow = { viewModel.toggleStepZoomFocusedRow() },
                onOpenStepInspector = {
                    viewModel.setStepInspectorTab(if (uiState.selectedStepCoord != null) 2 else 0)
                    if (!uiState.isInspectorVisible) viewModel.toggleInspector()
                },
                modifier = modifier
            )
        }

        else -> {
            val ghostNotes = remember(snapshot.tracks, selectedClip?.id, selectedClip?.startBeat, selectedClip?.lengthBeats) {
                if (selectedClip == null) emptyList()
                else {
                    val clipStart = selectedClip.startBeat
                    val clipEnd = clipStart + selectedClip.lengthBeats.coerceAtLeast(4.0)
                    buildList {
                        snapshot.tracks.forEach { twd ->
                            if (twd.track.id == selectedClip.trackId || twd.track.isDrumTrack) return@forEach
                            val tColor = com.example.ui.theme.trackColorForIndex(twd.track.colorIndex)
                            twd.clips.forEach { cw ->
                                val otherStart = cw.clip.startBeat
                                val otherEnd = otherStart + cw.clip.lengthBeats
                                if (otherEnd <= clipStart || otherStart >= clipEnd) return@forEach
                                cw.notes.forEach { n ->
                                    val absStart = otherStart + n.startBeat
                                    val absEnd = absStart + n.durationBeats
                                    if (absEnd > clipStart && absStart < clipEnd) {
                                        val clampedStart = absStart.coerceAtLeast(clipStart)
                                        val clampedEnd = absEnd.coerceAtMost(clipEnd)
                                        add(
                                            GhostNoteVisual(
                                                pitch = n.pitch,
                                                localStartBeat = clampedStart - clipStart,
                                                durationBeats = (clampedEnd - clampedStart).coerceAtLeast(0.0625),
                                                trackColor = tColor
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PianoRollView(
                selectedPair = selectedPair,
                playheadBeatProvider = playheadBeatProvider,
                config = PianoRollConfig(
                    tool = uiState.pianoRollTool,
                    quantizeGrid = uiState.quantizeGrid,
                    zoomX = uiState.pianoRollZoomX,
                    zoomY = uiState.pianoRollZoomY,
                    selectedNoteIds = uiState.selectedNoteIds,
                    selectMode = uiState.pianoRollSelectMode,
                    noteColorMode = uiState.pianoRollNoteColorMode,
                    showNoteLabels = uiState.pianoRollShowNoteLabels,
                    hasNoteClipboard = uiState.noteClipboard.isNotEmpty(),
                    ghostNotes = ghostNotes,
                    bpm = snapshot.project.bpm
                ),
                callbacks = PianoRollCallbacks(
                    onBackToArranger = { viewModel.closeBottomDrawer() },
                    onSelectTool = { viewModel.setPianoRollTool(it) },
                    onSelectQuantize = { viewModel.setQuantizeGrid(it) },
                    onApplyQuantize = { viewModel.quantizeSelectedClip() },
                    onZoomChange = { zx, zy -> viewModel.setPianoRollZoom(zx, zy) },
                    onAddNote = { pitch, beat, dur -> viewModel.addNoteInSelectedClip(pitch, beat, dur) },
                    onAddChordNotes = { pitches, beat, dur -> viewModel.addChordNotesInSelectedClip(pitches, beat, dur) },
                    onMoveNote = { n, p, b -> viewModel.moveNote(n, p, b) },
                    onMoveNotes = { updates -> viewModel.moveNotes(updates) },
                    onResizeNote = { n, d -> viewModel.resizeNote(n, d) },
                    onDeleteNote = { viewModel.deleteNote(it) },
                    onDeleteSelectedNotes = { viewModel.deleteSelectedNotes() },
                    onSetVelocity = { n, v -> viewModel.setNoteVelocity(n, v) },
                    onAuditionOn = { tid, pitch -> viewModel.auditionNoteOn(tid, pitch) },
                    onAuditionOff = { tid, pitch -> viewModel.auditionNoteOff(tid, pitch) },
                    onToggleSelectMode = { viewModel.togglePianoRollSelectMode() },
                    onCycleNoteColorMode = {
                        val all = NoteColorMode.entries
                        viewModel.setPianoRollNoteColorMode(all[(all.indexOf(uiState.pianoRollNoteColorMode) + 1) % all.size])
                    },
                    onToggleNoteLabels = { viewModel.togglePianoRollNoteLabels() },
                    onSelectNote = { id, add ->
                        val next = if (add || uiState.pianoRollSelectMode) {
                            if (id in uiState.selectedNoteIds) uiState.selectedNoteIds - id else uiState.selectedNoteIds + id
                        } else setOf(id)
                        viewModel.setSelectedNoteIds(next)
                    },
                    onSetSelectedNoteIds = { viewModel.setSelectedNoteIds(it) },
                    onConditionalSelectNotes = { viewModel.editorAndSession.selectNotesConditionally(it) },
                    onCopyNotes = { cut -> viewModel.editorAndSession.copySelectedNotes(cut) },
                    onPasteNotes = { viewModel.editorAndSession.pasteNotesAtPlayhead() },
                    onRepeatNotes = { viewModel.editorAndSession.repeatSelectedNotes() },
                    onForceLegato = { viewModel.editorAndSession.forceLegatoSelectedNotes() },
                    onRemoveOverlaps = { mode -> viewModel.editorAndSession.removeNoteOverlaps(mode) },
                    onTransposeNotes = { semi -> viewModel.editorAndSession.transposeSelectedNotes(semi) },
                    onToggleMuteSelectedNotes = {
                        viewModel.editorAndSession.updateSelectedNotes { it.copy(isMuted = !it.isMuted) }
                    },
                    onApplyStrum = { ms, up -> viewModel.applyStrumToSelectedClip(ms, up) },
                    onApplyHumanize = { v, t -> viewModel.applyHumanizeToSelectedClip(v, t) },
                    onSyncScaleToPlaySurface = { root, scaleId -> viewModel.syncScaleSelection(root, scaleId) },
                    onResizeDrawerDelta = onResizeDrawerDelta,
                    onSeekToBeat = { viewModel.seekToBeat(it) },
                    onCommitSketchedNotes = { drafts, toast -> viewModel.addSketchedNotesInSelectedClip(drafts, toast) },
                    onUpdateNotePitchCurve = { noteId, json -> viewModel.updateNotePitchCurve(noteId, json) }
                ),
                modifier = modifier
            )
        }
    }
}

private fun cellToSyntheticAudioClip(cell: LiveLoopCellEntity): MidiClipEntity =
    MidiClipEntity(
        id = -cell.id,
        trackId = cell.trackId,
        name = cell.name,
        startBeat = 0.0,
        lengthBeats = cell.cellLengthBeats.coerceAtLeast(1.0),
        regionType = DefaultRegionType.AUDIO.name,
        audioFilePath = cell.audioFilePath,
        isMuted = cell.isMuted,
        isLooped = cell.isLooped,
        gainDb = cell.gainDb,
        transpose = cell.transpose,
        fineTuneCents = cell.fineTuneCents,
        isReversed = cell.isReversed,
        playbackSpeed = cell.playbackSpeed,
        regionAutomationJson = cell.cellAutomationJson
    )

private fun parseCellNotesSpec(cell: LiveLoopCellEntity): List<MidiNoteEntity> {
    if (cell.notesSpec.isBlank()) return emptyList()
    return cell.notesSpec.split(";").mapIndexedNotNull { idx, token ->
        val p = token.split(":")
        if (p.size < 4) null else {
            val pitch = p[0].toIntOrNull() ?: return@mapIndexedNotNull null
            val start = p[1].toDoubleOrNull() ?: return@mapIndexedNotNull null
            val dur = p[2].toDoubleOrNull() ?: 0.5
            val vel = p[3].toIntOrNull() ?: 100
            MidiNoteEntity(
                id = (idx + 1).toLong(),
                clipId = -cell.id,
                pitch = pitch.coerceIn(0, 127),
                startBeat = start.coerceAtLeast(0.0),
                durationBeats = dur.coerceAtLeast(0.0625),
                velocity = vel.coerceIn(1, 127)
            )
        }
    }
}

private fun serializeCellNotesSpec(notes: List<MidiNoteEntity>): String =
    notes.joinToString(";") { "${it.pitch}:${"%.3f".format(it.startBeat)}:${"%.3f".format(it.durationBeats)}:${it.velocity}" }
