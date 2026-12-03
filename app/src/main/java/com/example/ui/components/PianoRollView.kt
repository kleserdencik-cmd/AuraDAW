package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.ChordStampCatalog
import com.example.audio.ScaleCatalog
import com.example.audio.SketchBrushMode
import com.example.audio.SketchHarmonyLayer
import com.example.audio.SketchedNoteDraft
import com.example.data.ClipWithNotes
import com.example.data.MidiNoteEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.LocalStudioUiPrefs
import com.example.ui.theme.LocalStudioUiPrefsStore
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.tactilePressScale
import com.example.ui.theme.tick
import com.example.ui.theme.trackColorForIndex
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal const val PIANO_ROLL_MIN_PITCH = 0  // C-1
internal const val PIANO_ROLL_MAX_PITCH = 96 // C7
private val PITCH_RANGE = (PIANO_ROLL_MAX_PITCH downTo PIANO_ROLL_MIN_PITCH).toList()
private val DRUM_PITCHES = listOf(47, 46, 43, 42, 39, 38, 37, 36)
private val KEYBOARD_WIDTH = 68.dp

internal fun isBlackKey(pitch: Int): Boolean =
    (pitch % 12) in setOf(1, 3, 6, 8, 10)

internal fun pitchToLabel(pitch: Int, isDrum: Boolean): String {
    if (isDrum) {
        return when (pitch) {
            36 -> "KICK"
            37 -> "RIM"
            38 -> "SNARE"
            39 -> "CLAP"
            42 -> "CHH"
            43 -> "TOM L"
            46 -> "OHH"
            47 -> "TOM M"
            else -> "P$pitch"
        }
    }
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val octave = (pitch / 12) - 1
    return "${names[pitch % 12]}$octave"
}

data class PianoRollConfig(
    val tool: com.example.viewmodel.PianoRollTool,
    val quantizeGrid: com.example.viewmodel.QuantizeGrid,
    val zoomX: Float,
    val zoomY: Float,
    val selectedNoteIds: Set<Long> = emptySet(),
    val selectMode: Boolean = false,
    val noteColorMode: com.example.data.NoteColorMode = com.example.data.NoteColorMode.VELOCITY,
    val showNoteLabels: Boolean = true,
    val hasNoteClipboard: Boolean = false,
    val ghostNotes: List<GhostNoteVisual> = emptyList(),
    val bpm: Double = 120.0
)

data class PianoRollCallbacks(
    val onBackToArranger: () -> Unit,
    val onSelectTool: (com.example.viewmodel.PianoRollTool) -> Unit,
    val onSelectQuantize: (com.example.viewmodel.QuantizeGrid) -> Unit,
    val onApplyQuantize: () -> Unit,
    val onZoomChange: (Float?, Float?) -> Unit,
    val onAddNote: (Int, Double, Double?) -> Unit,
    val onMoveNote: (MidiNoteEntity, Int, Double) -> Unit,
    val onMoveNotes: (Map<Long, Pair<Int, Double>>) -> Unit = {},
    val onResizeNote: (MidiNoteEntity, Double) -> Unit,
    val onDeleteNote: (MidiNoteEntity) -> Unit,
    val onDeleteSelectedNotes: () -> Unit = {},
    val onSetVelocity: (MidiNoteEntity, Int) -> Unit,
    val onAuditionOn: (Long, Int) -> Unit,
    val onAuditionOff: (Long, Int) -> Unit,
    val onToggleSelectMode: () -> Unit = {},
    val onCycleNoteColorMode: () -> Unit = {},
    val onToggleNoteLabels: () -> Unit = {},
    val onSelectNote: (Long, Boolean) -> Unit = { _, _ -> },
    val onSetSelectedNoteIds: (Set<Long>) -> Unit = {},
    val onConditionalSelectNotes: (com.example.viewmodel.NoteConditionalSelect) -> Unit = {},
    val onCopyNotes: (Boolean) -> Unit = {},
    val onPasteNotes: () -> Unit = {},
    val onRepeatNotes: () -> Unit = {},
    val onForceLegato: () -> Unit = {},
    val onRemoveOverlaps: (com.example.viewmodel.NoteOverlapMode) -> Unit = {},
    val onTransposeNotes: (Int) -> Unit = {},
    val onToggleMuteSelectedNotes: () -> Unit = {},
    val onAddChordNotes: (List<Int>, Double, Double?) -> Unit = { pitches, b, d -> pitches.forEach { onAddNote(it, b, d) } },
    val onApplyStrum: (Float, Boolean) -> Unit = { _, _ -> },
    val onApplyHumanize: (Int, Int) -> Unit = { _, _ -> },
    val onSyncScaleToPlaySurface: (Int, String) -> Unit = { _, _ -> },
    val onResizeDrawerDelta: (Float) -> Unit = {},
    val onSeekToBeat: (Double) -> Unit = {},
    val onCommitSketchedNotes: (List<SketchedNoteDraft>, String?) -> Unit = { _, _ -> },
    val onUpdateNotePitchCurve: (Long, String?) -> Unit = { _, _ -> }
)

@Composable
fun PianoRollView(
    selectedPair: Pair<TrackWithDetails, ClipWithNotes>?,
    playheadBeatProvider: () -> Double,
    config: PianoRollConfig,
    callbacks: PianoRollCallbacks,
    modifier: Modifier = Modifier
) {
    val tool = config.tool
    val quantizeGrid = config.quantizeGrid
    val zoomX = config.zoomX
    val zoomY = config.zoomY
    val selectedNoteIds = config.selectedNoteIds
    val selectMode = config.selectMode
    val noteColorMode = config.noteColorMode
    val showNoteLabels = config.showNoteLabels
    val hasNoteClipboard = config.hasNoteClipboard
    val ghostNotes = config.ghostNotes

    val onBackToArranger = callbacks.onBackToArranger
    val onSelectTool = callbacks.onSelectTool
    val onSelectQuantize = callbacks.onSelectQuantize
    val onApplyQuantize = callbacks.onApplyQuantize
    val onZoomChange = callbacks.onZoomChange
    val onAddNote = callbacks.onAddNote
    val onMoveNote = callbacks.onMoveNote
    val onMoveNotes = callbacks.onMoveNotes
    val onResizeNote = callbacks.onResizeNote
    val onDeleteNote = callbacks.onDeleteNote
    val onDeleteSelectedNotes = callbacks.onDeleteSelectedNotes
    val onSetVelocity = callbacks.onSetVelocity
    val onAuditionOn = callbacks.onAuditionOn
    val onAuditionOff = callbacks.onAuditionOff
    val onToggleSelectMode = callbacks.onToggleSelectMode
    val onCycleNoteColorMode = callbacks.onCycleNoteColorMode
    val onToggleNoteLabels = callbacks.onToggleNoteLabels
    val onSelectNote = callbacks.onSelectNote
    val onSetSelectedNoteIds = callbacks.onSetSelectedNoteIds
    val onConditionalSelectNotes = callbacks.onConditionalSelectNotes
    val onCopyNotes = callbacks.onCopyNotes
    val onPasteNotes = callbacks.onPasteNotes
    val onRepeatNotes = callbacks.onRepeatNotes
    val onForceLegato = callbacks.onForceLegato
    val onRemoveOverlaps = callbacks.onRemoveOverlaps
    val onTransposeNotes = callbacks.onTransposeNotes
    val onToggleMuteSelectedNotes = callbacks.onToggleMuteSelectedNotes
    val onAddChordNotes = callbacks.onAddChordNotes
    val onApplyStrum = callbacks.onApplyStrum
    val onApplyHumanize = callbacks.onApplyHumanize
    val onSyncScaleToPlaySurface = callbacks.onSyncScaleToPlaySurface
    val onResizeDrawerDelta = callbacks.onResizeDrawerDelta
    val onSeekToBeat = callbacks.onSeekToBeat
    val onCommitSketchedNotes = callbacks.onCommitSketchedNotes
    val onUpdateNotePitchCurve = callbacks.onUpdateNotePitchCurve

    if (selectedPair == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(StudioObsidian),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.piano_roll_no_clip),
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioTextSecondary
                )
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = true, accent = StudioCyan, shape = RoundedCornerShape(12.dp))
                        .appleBouncyClick(glowColor = StudioCyan, onClick = onBackToArranger)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_back_arranger),
                        style = MaterialTheme.typography.labelLarge,
                        color = StudioTextPrimary
                    )
                }
            }
        }
        return
    }

    val prefsStore = LocalStudioUiPrefsStore.current
    val uiPrefs by prefsStore.state.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    val activeScale = remember(uiPrefs.scaleId) { ScaleCatalog.findById(uiPrefs.scaleId) }
    val activeChordStamp = remember(uiPrefs.chordStampId, uiPrefs.scaleLockEnabled) {
        val raw = ChordStampCatalog.findById(uiPrefs.chordStampId)
        if (raw.isDiatonic && !uiPrefs.scaleLockEnabled) ChordStampCatalog.SINGLE_NOTE else raw
    }

    val (trackWithDetails, clipWithNotes) = selectedPair
    val track = trackWithDetails.track
    val clip = clipWithNotes.clip
    val notes = clipWithNotes.notes
    val isDrum = track.isDrumTrack
    val rows = if (isDrum) DRUM_PITCHES else PITCH_RANGE
    val accent = trackColorForIndex(track.colorIndex)

    val rowHeightDp = (if (isDrum) 40f else 23f * zoomY).dp
    val beatWidthDp = (88f * zoomX).dp
    val totalClipBeats = clip.lengthBeats.coerceAtLeast(4.0)
    val gridWidthDp = beatWidthDp * totalClipBeats.toFloat()
    val gridHeightDp = rowHeightDp * rows.size

    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val scrollScope = rememberCoroutineScope()

    val currentZoomX by rememberUpdatedState(zoomX)
    val currentZoomY by rememberUpdatedState(zoomY)
    val currentIsDrum by rememberUpdatedState(isDrum)
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)

    LaunchedEffect(clip.id, isDrum) {
        if (!isDrum) {
            val c4Index = rows.indexOf(64).coerceAtLeast(0)
            val targetPx = with(density) { (rowHeightDp * (c4Index - 4).coerceAtLeast(0)).toPx().toInt() }
            verticalScroll.scrollTo(targetPx)
        }
    }

    var lassoMode by remember { mutableStateOf(false) }
    var showNoteActionsMenu by remember { mutableStateOf(false) }
    var longPressedNote by remember { mutableStateOf<MidiNoteEntity?>(null) }
    var showSelectNotesMenu by remember { mutableStateOf(false) }
    var showRemoveOverlapsDialog by remember { mutableStateOf(false) }
    var showScalePicker by remember { mutableStateOf(false) }
    var showChordPicker by remember { mutableStateOf(false) }
    var showStrumHumanize by remember { mutableStateOf(false) }

    // Local Cymatics SKETCH / MIDISketch / Hum-to-MIDI state (zero StudioUiState bloat!)
    var sketchBrushMode by remember { mutableStateOf(SketchBrushMode.MELODY) }
    var sketchHarmonyLayer by remember { mutableStateOf(SketchHarmonyLayer.SINGLE) }
    var bendSnapSemitones by remember { mutableStateOf(true) }
    var selectedBendSegmentIdx by remember { mutableIntStateOf(0) }
    var showHumRecorder by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showHumRecorder = true
    }

    val selectedBendNote = remember(notes, selectedNoteIds) {
        notes.firstOrNull { it.id in selectedNoteIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
    ) {
        PianoRollToolbar(
            clipName = "${track.name} · ${clip.name}",
            trackColor = accent,
            isDrum = isDrum,
            tool = tool,
            quantizeGrid = quantizeGrid,
            lassoMode = lassoMode,
            selectedCount = selectedNoteIds.size,
            noteColorMode = noteColorMode,
            showNoteLabels = showNoteLabels,
            scaleRoot = uiPrefs.scaleRoot,
            activeScaleLabel = activeScale.shortLabel,
            isScaleActive = activeScale.id != ScaleCatalog.CHROMATIC.id,
            scaleLockEnabled = uiPrefs.scaleLockEnabled,
            ghostNotesEnabled = uiPrefs.ghostNotesEnabled,
            chordStampLabel = activeChordStamp.shortLabel,
            isChordMode = activeChordStamp.id != ChordStampCatalog.SINGLE_NOTE.id,
            isHumRecording = showHumRecorder,
            onBack = onBackToArranger,
            onSelectTool = {
                haptic.tick()
                if (lassoMode) {
                    lassoMode = false
                    if (selectMode) onToggleSelectMode()
                } else if (it == com.example.viewmodel.PianoRollTool.BEND && selectMode) {
                    onToggleSelectMode()
                }
                onSelectTool(it)
            },
            onSelectQuantize = {
                haptic.tick()
                onSelectQuantize(it)
            },
            onApplyQuantize = {
                haptic.tick()
                onApplyQuantize()
            },
            onToggleLasso = {
                haptic.tick()
                lassoMode = !lassoMode
                if (lassoMode != selectMode) onToggleSelectMode()
            },
            onTriggerHumToMidi = {
                haptic.tick()
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    showHumRecorder = true
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onOpenScalePicker = { showScalePicker = true },
            onToggleScaleLock = {
                haptic.tick()
                prefsStore.toggleScaleLock()
            },
            onToggleGhostNotes = {
                haptic.tick()
                prefsStore.toggleGhostNotes()
            },
            onOpenChordPicker = { showChordPicker = true },
            onOpenStrumHumanize = { showStrumHumanize = true },
            onCycleNoteColorMode = onCycleNoteColorMode,
            onToggleNoteLabels = onToggleNoteLabels,
            onOpenSelectMenu = { showSelectNotesMenu = true },
            onOpenActionsMenu = {
                longPressedNote = null
                showNoteActionsMenu = true
            },
            onZoomIn = { onZoomChange(zoomX + 0.25f, null) },
            onZoomOut = { onZoomChange(zoomX - 0.25f, null) }
        )

        // Compact Cymatics SKETCH sub-mode strip (shown ONLY when ✏️ Рисовать is active)
        if (!lassoMode && tool == com.example.viewmodel.PianoRollTool.SKETCH) {
            SketchModeSubBar(
                brushMode = sketchBrushMode,
                harmonyLayer = sketchHarmonyLayer,
                scaleLabel = "${ScaleCatalog.rootName(uiPrefs.scaleRoot)} ${activeScale.shortLabel}",
                onSelectBrushMode = {
                    haptic.tick()
                    sketchBrushMode = it
                },
                onSelectHarmonyLayer = {
                    haptic.tick()
                    sketchHarmonyLayer = it
                }
            )
        }

        // Compact Hum-to-MIDI (🎙️ Напеть) live recording overlay
        if (showHumRecorder) {
            val localPh = (playheadBeatProvider() - clip.startBeat).coerceIn(0.0, (totalClipBeats - 0.5).coerceAtLeast(0.0))
            HumToMidiRecorderDialog(
                bpm = config.bpm,
                scaleRoot = uiPrefs.scaleRoot,
                activeScale = activeScale,
                scaleLockEnabled = uiPrefs.scaleLockEnabled,
                gridStepBeats = quantizeGrid.stepBeats.coerceAtLeast(0.125),
                insertStartBeat = localPh,
                maxClipBeats = totalClipBeats,
                onDismiss = { showHumRecorder = false },
                onCommitNotes = { drafts ->
                    showHumRecorder = false
                    onCommitSketchedNotes(drafts, "Напето в MIDI: ${drafts.size} нот")
                }
            )
        }

        // Note Conditional Select & Actions Liquid Glass Popover Menus
        Box {
            StudioGlassDropdownMenu(
                expanded = showSelectNotesMenu,
                onDismissRequest = { showSelectNotesMenu = false },
                title = "Выбор нот",
                accentRim = StudioCyan
            ) {
                com.example.viewmodel.NoteConditionalSelect.entries.forEach { m ->
                    val labelRu = when (m) {
                        com.example.viewmodel.NoteConditionalSelect.ALL -> "Выбрать все"
                        com.example.viewmodel.NoteConditionalSelect.INVERT -> "Инвертировать выбор"
                        com.example.viewmodel.NoteConditionalSelect.ALL_FOLLOWING -> "Все последующие"
                        com.example.viewmodel.NoteConditionalSelect.SAME_SUBPOSITION -> "Та же доля такта"
                        com.example.viewmodel.NoteConditionalSelect.SAME_PITCH -> "Та же высота"
                        com.example.viewmodel.NoteConditionalSelect.OVERLAPPED -> "Пересекающиеся"
                        com.example.viewmodel.NoteConditionalSelect.MUTED -> "Заглушённые"
                    }
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(labelRu, color = StudioTextPrimary) },
                        onClick = { onConditionalSelectNotes(m); showSelectNotesMenu = false }
                    )
                }
            }
            StudioGlassDropdownMenu(
                expanded = showNoteActionsMenu,
                onDismissRequest = {
                    showNoteActionsMenu = false
                    longPressedNote = null
                },
                title = "Действия с нотами",
                accentRim = StudioCyan
            ) {
                val canDelete = longPressedNote != null || selectedNoteIds.isNotEmpty()
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        val delLabel = if (selectedNoteIds.size > 1) "Удалить (${selectedNoteIds.size})" else "Удалить"
                        Text(delLabel, color = if (canDelete) StudioMuteRed else StudioTextMuted, fontWeight = FontWeight.SemiBold)
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Удалить",
                            tint = if (canDelete) StudioMuteRed else StudioTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    enabled = canDelete,
                    onClick = {
                        val target = longPressedNote
                        if (selectedNoteIds.size > 1 || (target == null && selectedNoteIds.isNotEmpty())) {
                            onDeleteSelectedNotes()
                        } else if (target != null) {
                            onDeleteNote(target)
                        }
                        showNoteActionsMenu = false
                        longPressedNote = null
                    }
                )
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("〰️ Редактировать бенд (MPE)", color = BendNeonAccent, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = {
                        Icon(Icons.Default.Gesture, contentDescription = "Бенд", tint = BendNeonAccent, modifier = Modifier.size(18.dp))
                    },
                    enabled = longPressedNote != null || selectedNoteIds.isNotEmpty(),
                    onClick = {
                        val target = longPressedNote
                        if (target != null) {
                            onSetSelectedNoteIds(setOf(target.id))
                        }
                        if (lassoMode) {
                            lassoMode = false
                            if (selectMode) onToggleSelectMode()
                        } else if (selectMode) {
                            onToggleSelectMode()
                        }
                        onSelectTool(com.example.viewmodel.PianoRollTool.BEND)
                        showNoteActionsMenu = false
                        longPressedNote = null
                    }
                )
                androidx.compose.material3.DropdownMenuItem(text = { Text("Вырезать", color = StudioTextPrimary) }, onClick = { onCopyNotes(true); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Копировать", color = StudioTextPrimary) }, onClick = { onCopyNotes(false); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Вставить по курсору", color = if (hasNoteClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasNoteClipboard, onClick = { onPasteNotes(); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Повторить ноты", color = StudioTextPrimary) }, onClick = { onRepeatNotes(); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Сделать легато", color = StudioTextPrimary) }, onClick = { onForceLegato(); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Убрать наложения…", color = StudioTextPrimary) }, onClick = { showNoteActionsMenu = false; longPressedNote = null; showRemoveOverlapsDialog = true })
                androidx.compose.material3.DropdownMenuItem(text = { Text("На октаву вверх (+12)", color = StudioTextPrimary) }, onClick = { onTransposeNotes(12); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("На октаву вниз (−12)", color = StudioTextPrimary) }, onClick = { onTransposeNotes(-12); showNoteActionsMenu = false; longPressedNote = null })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Заглушить / включить", color = StudioTextPrimary) }, onClick = { onToggleMuteSelectedNotes(); showNoteActionsMenu = false; longPressedNote = null })
            }
        }

        // Synchronized Beat Ruler with Draggable Playhead Handle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .background(StudioGraphite)
        ) {
            Box(
                modifier = Modifier
                    .width(KEYBOARD_WIDTH)
                    .fillMaxHeight()
                    .background(StudioPanel)
                    .border(0.5.dp, StudioBorder),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ТАКТ",
                    style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                    color = StudioTextMuted
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(horizontalScroll)
            ) {
                PianoRollRulerCanvas(
                    clipStartBeat = clip.startBeat,
                    clipLengthBeats = totalClipBeats,
                    beatWidthDp = beatWidthDp,
                    gridWidthDp = gridWidthDp,
                    textMeasurer = textMeasurer,
                    playheadBeatProvider = playheadBeatProvider,
                    onSeekToBeat = onSeekToBeat
                )
            }
        }

        // Upper Area: Interactive Piano Keys + MIDI Note Grid Canvas (with axis-aware 2-finger pinch-to-zoom)
        Row(
            modifier = Modifier
                .weight(0.76f)
                .fillMaxWidth()
        ) {
            val useScaleHighlight = !isDrum && activeScale.id != ScaleCatalog.CHROMATIC.id
            Column(
                modifier = Modifier
                    .width(KEYBOARD_WIDTH)
                    .fillMaxHeight()
                    .background(StudioGraphite)
                    .verticalScroll(verticalScroll)
            ) {
                rows.forEach { pitch ->
                    val black = !isDrum && isBlackKey(pitch)
                    val isC = !isDrum && pitch % 12 == 0
                    val inScale = if (useScaleHighlight) ScaleCatalog.isPitchInScale(pitch, uiPrefs.scaleRoot, activeScale) else true
                    val isTonic = useScaleHighlight && ScaleCatalog.isTonic(pitch, uiPrefs.scaleRoot)
                    var pressed by remember { mutableStateOf(false) }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeightDp)
                            .background(
                                when {
                                    pressed -> accent
                                    isDrum -> StudioPanel
                                    isTonic -> if (black) Color(0xFF1A4352) else Color(0xFFC8F3FF)
                                    useScaleHighlight && !inScale -> if (black) Color(0xFF5A2538) else Color(0xFFD8A7B6)
                                    black -> Color(0xFF141821)
                                    else -> Color(0xFFE2E8F0)
                                }
                            )
                            .border(0.5.dp, StudioBorder)
                            .pointerInput(track.id, pitch) {
                                detectTapGestures(
                                    onPress = {
                                        pressed = true
                                        onAuditionOn(track.id, pitch)
                                        tryAwaitRelease()
                                        pressed = false
                                        onAuditionOff(track.id, pitch)
                                    }
                                )
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (useScaleHighlight && inScale) {
                                Box(
                                    Modifier
                                        .size(if (isTonic) 6.dp else 4.dp)
                                        .clip(CircleShape)
                                        .background(if (isTonic) StudioCyan else StudioPlayGreen.copy(alpha = 0.85f))
                                )
                            }
                            Text(
                                text = pitchToLabel(pitch, isDrum),
                                style = MonoReadoutSmall.copy(
                                    fontSize = if (isDrum) 10.sp else if (isC || isTonic) 9.5.sp else 8.5.sp,
                                    fontWeight = if (isDrum || isC || isTonic || pressed) FontWeight.Bold else FontWeight.SemiBold
                                ),
                                color = when {
                                    pressed -> Color.Black
                                    isDrum -> accent
                                    isTonic && black -> StudioCyanBright
                                    isTonic -> Color(0xFF005B7F)
                                    useScaleHighlight && !inScale -> if (black) Color(0xFFF5CFD9) else Color(0xFF4A1828)
                                    isC && !black -> Color(0xFF0F172A)
                                    black -> Color(0xFFE2E8F0)
                                    else -> Color(0xFF1E293B)
                                }
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            var prevDx = 0f
                            var prevDy = 0f
                            var prevDist = 0f
                            var wasPinching = false

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) {
                                    val p1 = pressed[0].position
                                    val p2 = pressed[1].position
                                    val dx = abs(p1.x - p2.x)
                                    val dy = abs(p1.y - p2.y)
                                    val dist = hypot(dx, dy)

                                    if (wasPinching && prevDist > 24f && dist > 24f) {
                                        val oldX = currentZoomX
                                        val oldY = currentZoomY
                                        var nextX = oldX
                                        var nextY = oldY

                                        if (dx > dy * 1.35f) {
                                            if (prevDx > 32f && dx > 32f) {
                                                nextX = (oldX * (dx / prevDx).coerceIn(0.85f, 1.18f)).coerceIn(0.55f, 3.0f)
                                            }
                                        } else if (!currentIsDrum && dy > dx * 1.35f) {
                                            if (prevDy > 32f && dy > 32f) {
                                                nextY = (oldY * (dy / prevDy).coerceIn(0.85f, 1.18f)).coerceIn(0.65f, 2.2f)
                                            }
                                        } else {
                                            val factor = (dist / prevDist).coerceIn(0.85f, 1.18f)
                                            nextX = (oldX * factor).coerceIn(0.55f, 3.0f)
                                            if (!currentIsDrum) {
                                                nextY = (oldY * factor).coerceIn(0.65f, 2.2f)
                                            }
                                        }

                                        val changedX = abs(nextX - oldX) > 0.002f
                                        val changedY = abs(nextY - oldY) > 0.002f
                                        if (changedX || changedY) {
                                            val midX = (p1.x + p2.x) * 0.5f
                                            val midY = (p1.y + p2.y) * 0.5f
                                            val targetScrollX = ((horizontalScroll.value + midX) * (nextX / oldX) - midX)
                                                .roundToInt().coerceAtLeast(0)
                                            val targetScrollY = ((verticalScroll.value + midY) * (nextY / oldY) - midY)
                                                .roundToInt().coerceAtLeast(0)

                                            currentOnZoomChange(
                                                if (changedX) nextX else null,
                                                if (changedY) nextY else null
                                            )
                                            scrollScope.launch {
                                                if (changedX) horizontalScroll.scrollTo(targetScrollX)
                                                if (changedY) verticalScroll.scrollTo(targetScrollY)
                                            }
                                        }
                                    }

                                    prevDx = dx
                                    prevDy = dy
                                    prevDist = dist
                                    wasPinching = true
                                    event.changes.forEach { it.consume() }
                                } else if (wasPinching) {
                                    event.changes.forEach { it.consume() }
                                    if (pressed.isEmpty()) {
                                        wasPinching = false
                                        prevDx = 0f
                                        prevDy = 0f
                                        prevDist = 0f
                                    }
                                }
                            }
                        }
                    }
                    .verticalScroll(verticalScroll)
                    .horizontalScroll(horizontalScroll)
            ) {
                MidiGridCanvas(
                    config = MidiGridRenderConfig(
                        trackId = track.id,
                        clipStartBeat = clip.startBeat,
                        clipLengthBeats = totalClipBeats,
                        notes = notes,
                        rows = rows,
                        isDrum = isDrum,
                        accentColor = accent,
                        tool = tool,
                        quantizeGrid = quantizeGrid,
                        beatWidthDp = beatWidthDp,
                        rowHeightDp = rowHeightDp,
                        gridWidthDp = gridWidthDp,
                        gridHeightDp = gridHeightDp,
                        textMeasurer = textMeasurer,
                        selectedNoteIds = selectedNoteIds,
                        selectMode = selectMode,
                        noteColorMode = noteColorMode,
                        showNoteLabels = showNoteLabels,
                        ghostNotes = ghostNotes,
                        showGhostNotes = uiPrefs.ghostNotesEnabled,
                        scaleRoot = uiPrefs.scaleRoot,
                        activeScale = activeScale,
                        scaleLockEnabled = uiPrefs.scaleLockEnabled,
                        chordStamp = activeChordStamp,
                        lassoMode = lassoMode,
                        sketchBrushMode = sketchBrushMode,
                        sketchHarmonyLayer = sketchHarmonyLayer,
                        bendSnapSemitones = bendSnapSemitones,
                        bpm = config.bpm
                    ),
                    playheadBeatProvider = playheadBeatProvider,
                    callbacks = MidiGridCallbacks(
                        onAddNote = onAddNote,
                        onAddChordNotes = onAddChordNotes,
                        onMoveNote = onMoveNote,
                        onMoveNotes = onMoveNotes,
                        onResizeNote = onResizeNote,
                        onDeleteNote = onDeleteNote,
                        onAuditionOn = onAuditionOn,
                        onAuditionOff = onAuditionOff,
                        onSelectNote = onSelectNote,
                        onSetSelectedNoteIds = onSetSelectedNoteIds,
                        onNoteLongPress = { note ->
                            longPressedNote = note
                            showNoteActionsMenu = true
                        },
                        onSeekToBeat = onSeekToBeat,
                        onCommitSketchedNotes = { drafts ->
                            val lbl = if (sketchBrushMode == SketchBrushMode.SLIDE_LINE) {
                                "Слайд-линия MPE добавлена"
                            } else {
                                "Нарисовано нот: ${drafts.size}"
                            }
                            onCommitSketchedNotes(drafts, lbl)
                        },
                        onUpdateNotePitchCurve = onUpdateNotePitchCurve,
                        onSelectBendSegment = { seg -> selectedBendSegmentIdx = seg }
                    )
                )
            }
        }

        // MIDISketch Quick Bend Presets & Vibrato Bar (shown ONLY when 〰️ Бенд is active)
        if (!lassoMode && tool == com.example.viewmodel.PianoRollTool.BEND) {
            BendPresetAndVibratoBar(
                selectedNote = selectedBendNote,
                snapSemitones = bendSnapSemitones,
                selectedSegmentIdx = selectedBendSegmentIdx,
                onToggleSnap = {
                    haptic.tick()
                    bendSnapSemitones = !bendSnapSemitones
                },
                onApplyCurve = { nextCurve ->
                    val target = selectedBendNote ?: return@BendPresetAndVibratoBar
                    haptic.tick()
                    val json = if (nextCurve == null || nextCurve.isFlat) null else nextCurve.toJson()
                    onUpdateNotePitchCurve(target.id, json)
                }
            )
        }

        // Divider before Velocity Lane
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(StudioCyan.copy(alpha = 0.45f))
        )

        // Lower Area: Synchronized Velocity Lane
        Row(
            modifier = Modifier
                .weight(0.24f)
                .fillMaxWidth()
                .background(StudioGraphite)
        ) {
            Column(
                modifier = Modifier
                    .width(KEYBOARD_WIDTH)
                    .fillMaxHeight()
                    .background(StudioPanel)
                    .border(0.5.dp, StudioBorder)
                    .padding(6.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("VEL", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioCyan)
                Text("127", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                Text("64", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                Text("0", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(horizontalScroll)
            ) {
                VelocityLaneCanvas(
                    notes = notes,
                    clipLengthBeats = totalClipBeats,
                    beatWidthDp = beatWidthDp,
                    gridWidthDp = gridWidthDp,
                    accentColor = accent,
                    onSetVelocity = onSetVelocity
                )
            }
        }
        Box(modifier = Modifier.height(64.dp).fillMaxWidth().background(StudioObsidian))
    }

    if (showScalePicker) {
        ScalePickerPopover(
            scaleRoot = uiPrefs.scaleRoot,
            selectedScaleId = uiPrefs.scaleId,
            scaleLockEnabled = uiPrefs.scaleLockEnabled,
            onSelectRoot = { r ->
                prefsStore.setScaleRoot(r)
                onSyncScaleToPlaySurface(r, uiPrefs.scaleId)
            },
            onSelectScale = { sc ->
                prefsStore.setScaleId(sc.id)
                onSyncScaleToPlaySurface(uiPrefs.scaleRoot, sc.id)
            },
            onToggleScaleLock = { prefsStore.toggleScaleLock() },
            onDismiss = { showScalePicker = false }
        )
    }

    if (showChordPicker) {
        ChordStampPopover(
            selectedStampId = activeChordStamp.id,
            scaleLockEnabled = uiPrefs.scaleLockEnabled,
            activeScale = activeScale,
            scaleRoot = uiPrefs.scaleRoot,
            onSelectStamp = { st -> prefsStore.setChordStampId(st.id) },
            onDismiss = { showChordPicker = false }
        )
    }

    if (showStrumHumanize) {
        StrumHumanizePopover(
            initialStrumMs = uiPrefs.strumMs,
            initialStrumUp = uiPrefs.strumUp,
            initialVelRange = uiPrefs.humanizeVelocity,
            initialTimingTicks = uiPrefs.humanizeTimingTicks,
            selectedCount = selectedNoteIds.size,
            onSaveSettings = { ms, up, v, t -> prefsStore.updateStrumHumanize(ms, up, v, t) },
            onApplyStrum = onApplyStrum,
            onApplyHumanize = onApplyHumanize,
            onDismiss = { showStrumHumanize = false }
        )
    }

    if (showRemoveOverlapsDialog) {
        StudioGlassAlertDialog(
            onDismissRequest = { showRemoveOverlapsDialog = false },
            accentRim = StudioCyan,
            title = { Text("Убрать наложения (аккорды)", color = StudioTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = { Text("Как обработать одновременные ноты аккордов?", color = StudioTextSecondary, fontSize = 12.sp) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorChipButton("Оставить", true, StudioPlayGreen, onClick = { onRemoveOverlaps(com.example.viewmodel.NoteOverlapMode.KEEP); showRemoveOverlapsDialog = false })
                    EditorChipButton("Укоротить", true, StudioCyan, onClick = { onRemoveOverlaps(com.example.viewmodel.NoteOverlapMode.SHORTEN); showRemoveOverlapsDialog = false })
                    EditorChipButton("Удалить", true, StudioMuteRed, onClick = { onRemoveOverlaps(com.example.viewmodel.NoteOverlapMode.DELETE); showRemoveOverlapsDialog = false })
                }
            },
            dismissButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick { showRemoveOverlapsDialog = false }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Отмена", color = StudioTextSecondary, fontSize = 12.sp)
                }
            }
        )
    }
}

@Composable
private fun PianoRollToolbar(
    clipName: String,
    trackColor: Color,
    isDrum: Boolean,
    tool: com.example.viewmodel.PianoRollTool,
    quantizeGrid: com.example.viewmodel.QuantizeGrid,
    lassoMode: Boolean,
    selectedCount: Int,
    noteColorMode: com.example.data.NoteColorMode,
    showNoteLabels: Boolean,
    scaleRoot: Int,
    activeScaleLabel: String,
    isScaleActive: Boolean,
    scaleLockEnabled: Boolean,
    ghostNotesEnabled: Boolean,
    chordStampLabel: String,
    isChordMode: Boolean,
    isHumRecording: Boolean,
    onBack: () -> Unit,
    onSelectTool: (com.example.viewmodel.PianoRollTool) -> Unit,
    onSelectQuantize: (com.example.viewmodel.QuantizeGrid) -> Unit,
    onApplyQuantize: () -> Unit,
    onToggleLasso: () -> Unit,
    onTriggerHumToMidi: () -> Unit,
    onOpenScalePicker: () -> Unit,
    onToggleScaleLock: () -> Unit,
    onToggleGhostNotes: () -> Unit,
    onOpenChordPicker: () -> Unit,
    onOpenStrumHumanize: () -> Unit,
    onCycleNoteColorMode: () -> Unit,
    onToggleNoteLabels: () -> Unit,
    onOpenSelectMenu: () -> Unit,
    onOpenActionsMenu: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .liquidGlassBar(enabled = true)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                .appleBouncyClick(glowColor = StudioCyan, onClick = onBack)
                .padding(horizontal = 9.dp)
                .testTag("piano_roll_back_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = StudioCyan, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.action_back_arranger), style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(trackColor))
            Text(clipName, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
        }

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        // Smart Gesture Mode + Cymatics SKETCH + MIDISketch Bend + Classic Tools
        val toolIcons = mapOf(
            com.example.viewmodel.PianoRollTool.DRAW to Icons.Default.Brush,
            com.example.viewmodel.PianoRollTool.SKETCH to Icons.Default.Draw,
            com.example.viewmodel.PianoRollTool.BEND to Icons.Default.Gesture,
            com.example.viewmodel.PianoRollTool.MOVE to Icons.Default.OpenWith,
            com.example.viewmodel.PianoRollTool.RESIZE to Icons.Default.Straighten,
            com.example.viewmodel.PianoRollTool.ERASE to Icons.Default.Delete
        )
        com.example.viewmodel.PianoRollTool.entries.forEach { t ->
            if (isDrum && t == com.example.viewmodel.PianoRollTool.BEND) return@forEach
            val selected = !lassoMode && t == tool
            val activeCol = when (t) {
                com.example.viewmodel.PianoRollTool.SKETCH -> SketchNeonAccent
                com.example.viewmodel.PianoRollTool.BEND -> BendNeonAccent
                com.example.viewmodel.PianoRollTool.ERASE -> StudioMuteRed
                else -> StudioCyan
            }
            val label = when (t) {
                com.example.viewmodel.PianoRollTool.DRAW -> "Ноты"
                com.example.viewmodel.PianoRollTool.SKETCH -> "Рисовать"
                com.example.viewmodel.PianoRollTool.BEND -> "Бенд"
                else -> t.label
            }
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = selected, accent = activeCol, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = activeCol) { onSelectTool(t) }
                    .padding(horizontal = 8.dp)
                    .testTag("piano_tool_${t.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(toolIcons[t]!!, contentDescription = label, tint = if (selected) activeCol else StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) StudioTextPrimary else StudioTextSecondary)
            }
        }

        // Hum-to-MIDI (🎙️ Напеть) button for melodic tracks
        if (!isDrum) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = isHumRecording, accent = StudioMuteRed, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = StudioMuteRed, onClick = onTriggerHumToMidi)
                    .padding(horizontal = 8.dp)
                    .testTag("piano_roll_hum_to_midi_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Default.Mic,
                    contentDescription = "Напеть в MIDI",
                    tint = if (isHumRecording) StudioMuteRed else SketchNeonAccent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Напеть",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isHumRecording) StudioTextPrimary else StudioTextSecondary
                )
            }
        }

        // Lasso Box-Select Toggle
        Row(
            modifier = Modifier
                .height(30.dp)
                .liquidGlassCapsule(active = lassoMode, accent = StudioCyan, shape = RoundedCornerShape(10.dp))
                .appleBouncyClick(glowColor = StudioCyan, onClick = onToggleLasso)
                .padding(horizontal = 8.dp)
                .testTag("piano_roll_lasso_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.CropFree, contentDescription = "Лассо", tint = if (lassoMode) StudioCyanBright else StudioTextSecondary, modifier = Modifier.size(14.dp))
            Text(if (lassoMode && selectedCount > 0) "Лассо ($selectedCount)" else "Лассо", style = MaterialTheme.typography.labelMedium, color = if (lassoMode) StudioTextPrimary else StudioTextSecondary)
        }

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        // Scale Picker + Scale Lock (melodic tracks)
        if (!isDrum) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = isScaleActive, accent = StudioCyan, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = StudioCyan, onClick = onOpenScalePicker)
                    .padding(horizontal = 8.dp)
                    .testTag("piano_roll_scale_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Piano, contentDescription = "Лад", tint = if (isScaleActive) StudioCyanBright else StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text(
                    text = if (isScaleActive) "${ScaleCatalog.rootName(scaleRoot)} $activeScaleLabel ▾" else "Лад ▾",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (isScaleActive) StudioCyanBright else StudioTextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .liquidGlassCapsule(active = scaleLockEnabled, accent = StudioPlayGreen, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = StudioPlayGreen, onClick = onToggleScaleLock)
                    .testTag("piano_roll_scale_lock_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (scaleLockEnabled) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Scale Lock",
                    tint = if (scaleLockEnabled) StudioPlayGreen else StudioTextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            // Chord Stamp Picker (Нота / Аккорд)
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = isChordMode, accent = StudioAapPurple, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = StudioAapPurple, onClick = onOpenChordPicker)
                    .padding(horizontal = 8.dp)
                    .testTag("piano_roll_chord_stamp_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = "Аккорд", tint = if (isChordMode) StudioAapPurple else StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text(
                    text = if (isChordMode) "Акк: $chordStampLabel ▾" else "Нота ▾",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (isChordMode) Color.White else StudioTextSecondary
                )
            }
        }

        // Ghost Notes Toggle
        Row(
            modifier = Modifier
                .height(30.dp)
                .liquidGlassCapsule(active = ghostNotesEnabled, accent = StudioLoopIndigo, shape = RoundedCornerShape(10.dp))
                .appleBouncyClick(glowColor = StudioLoopIndigo, onClick = onToggleGhostNotes)
                .padding(horizontal = 8.dp)
                .testTag("piano_roll_ghost_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.Layers, contentDescription = "Фоновые ноты", tint = if (ghostNotesEnabled) StudioCyanBright else StudioTextSecondary, modifier = Modifier.size(14.dp))
            Text("Фон", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (ghostNotesEnabled) StudioTextPrimary else StudioTextSecondary)
        }

        // Strum & Humanize Popover Trigger
        Row(
            modifier = Modifier
                .height(30.dp)
                .liquidGlassCapsule(active = true, accent = StudioPlayGreen, shape = RoundedCornerShape(10.dp))
                .appleBouncyClick(glowColor = StudioPlayGreen, onClick = onOpenStrumHumanize)
                .padding(horizontal = 8.dp)
                .testTag("piano_roll_strum_humanize_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = "Перебор и оживление", tint = StudioPlayGreen, modifier = Modifier.size(14.dp))
            Text("Перебор", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioPlayGreen)
        }

        Box(Modifier.width(1.dp).height(20.dp).background(StudioBorder))

        // Compact Note Size / Grid Division Dropdown Button (1/1, 1/2, 1/4, 1/8, 1/16, 1/32, 1/8T, Выкл)
        var showGridMenu by remember { mutableStateOf(false) }
        Box {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(
                        active = quantizeGrid != com.example.viewmodel.QuantizeGrid.OFF,
                        accent = StudioLoopIndigo,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .appleBouncyClick(glowColor = StudioLoopIndigo) { showGridMenu = true }
                    .padding(horizontal = 9.dp)
                    .testTag("piano_roll_grid_dropdown_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (quantizeGrid == com.example.viewmodel.QuantizeGrid.OFF) "Сетка: Выкл ▾" else "Нота: ${quantizeGrid.label} ▾",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (quantizeGrid != com.example.viewmodel.QuantizeGrid.OFF) StudioTextPrimary else StudioTextSecondary
                )
            }
            StudioGlassDropdownMenu(
                expanded = showGridMenu,
                onDismissRequest = { showGridMenu = false },
                title = "Размер ноты / Сетка",
                accentRim = StudioLoopIndigo
            ) {
                com.example.viewmodel.QuantizeGrid.entries.forEach { q ->
                    val selected = q == quantizeGrid
                    val desc = when (q) {
                        com.example.viewmodel.QuantizeGrid.Q_1_1 -> "1/1 · Целая"
                        com.example.viewmodel.QuantizeGrid.Q_1_2 -> "1/2 · Половинная"
                        com.example.viewmodel.QuantizeGrid.Q_1_4 -> "1/4 · Четверть"
                        com.example.viewmodel.QuantizeGrid.Q_1_8 -> "1/8 · Восьмая"
                        com.example.viewmodel.QuantizeGrid.Q_1_16 -> "1/16 · Шестнадцатая"
                        com.example.viewmodel.QuantizeGrid.Q_1_32 -> "1/32 · Тридцать вторая"
                        com.example.viewmodel.QuantizeGrid.Q_1_8T -> "1/8T · Триоль"
                        com.example.viewmodel.QuantizeGrid.OFF -> "Выкл · Свободно"
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (selected) "✓ $desc" else "   $desc",
                                style = MonoReadoutSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (selected) StudioCyanBright else StudioTextPrimary
                            )
                        },
                        onClick = {
                            showGridMenu = false
                            onSelectQuantize(q)
                        },
                        modifier = Modifier.testTag("quantize_chip_${q.label}")
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .height(30.dp)
                .liquidGlassCapsule(active = true, accent = StudioPlayGreen, shape = RoundedCornerShape(10.dp))
                .appleBouncyClick(glowColor = StudioPlayGreen, onClick = onApplyQuantize)
                .padding(horizontal = 8.dp)
                .testTag("piano_roll_quantize_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.AutoFixHigh, contentDescription = "Применить квантизацию", tint = StudioPlayGreen, modifier = Modifier.size(14.dp))
            Text("Q", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioPlayGreen)
        }

        EditorChipButton(
            label = "Выбор ▾",
            selected = false,
            onClick = onOpenSelectMenu,
            testTag = "piano_roll_cond_select_btn"
        )
        EditorChipButton(
            label = "Ноты ▾",
            selected = selectedCount > 0,
            activeColor = StudioPlayGreen,
            onClick = onOpenActionsMenu,
            testTag = "piano_roll_note_actions_btn"
        )
        EditorChipButton(
            label = "Цвет: ${noteColorMode.label.take(4)}",
            selected = noteColorMode != com.example.data.NoteColorMode.REGION,
            activeColor = StudioLoopIndigo,
            onClick = onCycleNoteColorMode
        )
        EditorChipButton(
            label = "Подписи",
            selected = showNoteLabels,
            activeColor = StudioCyan,
            onClick = onToggleNoteLabels
        )

        Box(
            modifier = Modifier
                .size(30.dp)
                .liquidGlassCapsule(shape = CircleShape)
                .appleBouncyClick(onClick = onZoomOut),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ZoomOut, contentDescription = "Уменьшить", tint = StudioTextSecondary, modifier = Modifier.size(17.dp))
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .liquidGlassCapsule(shape = CircleShape)
                .appleBouncyClick(onClick = onZoomIn),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ZoomIn, contentDescription = "Увеличить", tint = StudioTextSecondary, modifier = Modifier.size(17.dp))
        }
    }
}
