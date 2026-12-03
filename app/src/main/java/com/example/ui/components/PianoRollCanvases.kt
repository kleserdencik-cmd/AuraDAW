package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordStampCatalog
import com.example.audio.ChordStampDefinition
import com.example.audio.NotePitchCurve
import com.example.audio.PianoRollSketchEngine
import com.example.audio.PitchPoint
import com.example.audio.RawStrokeSample
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleDefinition
import com.example.audio.SketchBrushMode
import com.example.audio.SketchHarmonyLayer
import com.example.audio.SketchedNoteDraft
import com.example.data.MidiNoteEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioGridBarLine
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.confirm
import com.example.ui.theme.tick
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

data class GhostNoteVisual(
    val pitch: Int,
    val localStartBeat: Double,
    val durationBeats: Double,
    val trackColor: Color
)

internal data class MidiGridRenderConfig(
    val trackId: Long,
    val clipStartBeat: Double,
    val clipLengthBeats: Double,
    val notes: List<MidiNoteEntity>,
    val rows: List<Int>,
    val isDrum: Boolean,
    val accentColor: Color,
    val tool: com.example.viewmodel.PianoRollTool,
    val quantizeGrid: com.example.viewmodel.QuantizeGrid,
    val beatWidthDp: Dp,
    val rowHeightDp: Dp,
    val gridWidthDp: Dp,
    val gridHeightDp: Dp,
    val textMeasurer: TextMeasurer,
    val selectedNoteIds: Set<Long> = emptySet(),
    val selectMode: Boolean = false,
    val noteColorMode: com.example.data.NoteColorMode = com.example.data.NoteColorMode.VELOCITY,
    val showNoteLabels: Boolean = true,
    val ghostNotes: List<GhostNoteVisual> = emptyList(),
    val showGhostNotes: Boolean = false,
    val scaleRoot: Int = 0,
    val activeScale: ScaleDefinition = ScaleCatalog.CHROMATIC,
    val scaleLockEnabled: Boolean = false,
    val chordStamp: ChordStampDefinition = ChordStampCatalog.SINGLE_NOTE,
    val lassoMode: Boolean = false,
    val sketchBrushMode: SketchBrushMode = SketchBrushMode.MELODY,
    val sketchHarmonyLayer: SketchHarmonyLayer = SketchHarmonyLayer.SINGLE,
    val bendSnapSemitones: Boolean = true,
    val bpm: Double = 120.0
)

internal data class MidiGridCallbacks(
    val onAddNote: (Int, Double, Double?) -> Unit,
    val onAddChordNotes: (List<Int>, Double, Double?) -> Unit,
    val onMoveNote: (MidiNoteEntity, Int, Double) -> Unit,
    val onMoveNotes: (Map<Long, Pair<Int, Double>>) -> Unit = {},
    val onResizeNote: (MidiNoteEntity, Double) -> Unit,
    val onDeleteNote: (MidiNoteEntity) -> Unit,
    val onAuditionOn: (Long, Int) -> Unit,
    val onAuditionOff: (Long, Int) -> Unit,
    val onSelectNote: (Long, Boolean) -> Unit = { _, _ -> },
    val onSetSelectedNoteIds: (Set<Long>) -> Unit = {},
    val onNoteLongPress: (MidiNoteEntity) -> Unit = {},
    val onSeekToBeat: (Double) -> Unit = {},
    val onCommitSketchedNotes: (List<SketchedNoteDraft>) -> Unit = {},
    val onUpdateNotePitchCurve: (Long, String?) -> Unit = { _, _ -> },
    val onSelectBendSegment: (Int) -> Unit = {}
)

@Composable
internal fun MidiGridCanvas(
    config: MidiGridRenderConfig,
    playheadBeatProvider: () -> Double,
    callbacks: MidiGridCallbacks
) {
    val trackId = config.trackId
    val clipStartBeat = config.clipStartBeat
    val clipLengthBeats = config.clipLengthBeats
    val notes = config.notes
    val rows = config.rows
    val isDrum = config.isDrum
    val accentColor = config.accentColor
    val tool = config.tool
    val quantizeGrid = config.quantizeGrid
    val beatWidthDp = config.beatWidthDp
    val rowHeightDp = config.rowHeightDp
    val gridWidthDp = config.gridWidthDp
    val gridHeightDp = config.gridHeightDp
    val textMeasurer = config.textMeasurer
    val selectedNoteIds = config.selectedNoteIds
    val selectMode = config.selectMode
    val noteColorMode = config.noteColorMode
    val showNoteLabels = config.showNoteLabels
    val ghostNotes = config.ghostNotes
    val showGhostNotes = config.showGhostNotes
    val scaleRoot = config.scaleRoot
    val activeScale = config.activeScale
    val scaleLockEnabled = config.scaleLockEnabled
    val chordStamp = config.chordStamp
    val lassoMode = config.lassoMode
    val sketchBrushMode = config.sketchBrushMode
    val sketchHarmonyLayer = config.sketchHarmonyLayer
    val bendSnapSemitones = config.bendSnapSemitones
    val bpm = config.bpm

    val onAddNote = callbacks.onAddNote
    val onAddChordNotes = callbacks.onAddChordNotes
    val onMoveNote = callbacks.onMoveNote
    val onMoveNotes = callbacks.onMoveNotes
    val onResizeNote = callbacks.onResizeNote
    val onDeleteNote = callbacks.onDeleteNote
    val onAuditionOn = callbacks.onAuditionOn
    val onAuditionOff = callbacks.onAuditionOff
    val onSelectNote = callbacks.onSelectNote
    val onSetSelectedNoteIds = callbacks.onSetSelectedNoteIds
    val onNoteLongPress = callbacks.onNoteLongPress
    val onSeekToBeat = callbacks.onSeekToBeat
    val onCommitSketchedNotes = callbacks.onCommitSketchedNotes
    val onUpdateNotePitchCurve = callbacks.onUpdateNotePitchCurve
    val onSelectBendSegment = callbacks.onSelectBendSegment

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val beatPx = with(density) { beatWidthDp.toPx() }
    val rowPx = with(density) { rowHeightDp.toPx() }
    val minResizeZonePx = with(density) { 24.dp.toPx() }
    val maxResizeZonePx = with(density) { 36.dp.toPx() }
    val playheadHitPx = with(density) { 22.dp.toPx() }
    val tapForgivenessPx = with(density) { 18.dp.toPx() }
    val playheadDragSlopPx = with(density) { 6.dp.toPx() }
    val bendHandleHitPx = with(density) { 24.dp.toPx() }
    val bendDirectOverlayHitPx = min(rowPx * 0.36f, with(density) { 10.dp.toPx() })
    val bendLineHitPx = with(density) { 26.dp.toPx() }

    // Drag/Resize preview state for existing note(s)
    var activeDragNote by remember { mutableStateOf<MidiNoteEntity?>(null) }
    var activeMovePreviews by remember { mutableStateOf<Map<Long, Pair<Int, Double>>>(emptyMap()) }
    var previewPitch by remember { mutableIntStateOf(60) }
    var previewStart by remember { mutableDoubleStateOf(0.0) }
    var previewDur by remember { mutableDoubleStateOf(0.5) }

    // Smart press+drag note/chord creation preview state
    var creatingPitches by remember { mutableStateOf<List<Int>>(emptyList()) }
    var createStartBeat by remember { mutableDoubleStateOf(0.0) }
    var createDurBeats by remember { mutableDoubleStateOf(0.5) }

    // Live Cymatics SKETCH ink trail preview
    var sketchTrailPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var sketchTrailWidths by remember { mutableStateOf<List<Float>>(emptyList()) }

    // Live MIDISketch MPE Bend curve drag preview
    var bendDraftNoteId by remember { mutableStateOf<Long?>(null) }
    var bendDraftCurve by remember { mutableStateOf<NotePitchCurve?>(null) }
    var activeBendHandleIdx by remember { mutableIntStateOf(-1) }
    var lastHandleTapNoteId by remember { mutableStateOf<Long?>(null) }
    var lastHandleTapIdx by remember { mutableIntStateOf(-1) }
    var lastHandleTapMs by remember { mutableStateOf(0L) }

    // Direct playhead scrub visual state
    var isDraggingPlayhead by remember { mutableStateOf(false) }

    // Lasso box selection preview
    var lassoRect by remember { mutableStateOf<Rect?>(null) }

    // Repeat-tap deletion tracker in Smart mode
    var lastTappedNoteId by remember { mutableStateOf<Long?>(null) }

    val noteTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = Color.Black
        )
    }

    val currentNotes by rememberUpdatedState(notes)
    val currentRows by rememberUpdatedState(rows)
    val currentTool by rememberUpdatedState(tool)
    val currentQuantize by rememberUpdatedState(quantizeGrid)
    val currentTrackId by rememberUpdatedState(trackId)
    val currentIsDrum by rememberUpdatedState(isDrum)
    val currentClipStart by rememberUpdatedState(clipStartBeat)
    val currentClipLength by rememberUpdatedState(clipLengthBeats)
    val currentOnAddNote by rememberUpdatedState(onAddNote)
    val currentOnAddChordNotes by rememberUpdatedState(onAddChordNotes)
    val currentOnMoveNote by rememberUpdatedState(onMoveNote)
    val currentOnMoveNotes by rememberUpdatedState(onMoveNotes)
    val currentOnResizeNote by rememberUpdatedState(onResizeNote)
    val currentOnDeleteNote by rememberUpdatedState(onDeleteNote)
    val currentOnAuditionOn by rememberUpdatedState(onAuditionOn)
    val currentOnAuditionOff by rememberUpdatedState(onAuditionOff)
    val currentSelectedIds by rememberUpdatedState(selectedNoteIds)
    val currentSelectMode by rememberUpdatedState(selectMode)
    val currentOnSelectNote by rememberUpdatedState(onSelectNote)
    val currentOnSetSelectedIds by rememberUpdatedState(onSetSelectedNoteIds)
    val currentOnNoteLongPress by rememberUpdatedState(onNoteLongPress)
    val currentOnSeekToBeat by rememberUpdatedState(onSeekToBeat)
    val currentPlayheadProvider by rememberUpdatedState(playheadBeatProvider)
    val currentScaleRoot by rememberUpdatedState(scaleRoot)
    val currentScale by rememberUpdatedState(activeScale)
    val currentScaleLock by rememberUpdatedState(scaleLockEnabled)
    val currentChordStamp by rememberUpdatedState(chordStamp)
    val currentLassoMode by rememberUpdatedState(lassoMode)
    val currentSketchBrushMode by rememberUpdatedState(sketchBrushMode)
    val currentSketchHarmonyLayer by rememberUpdatedState(sketchHarmonyLayer)
    val currentBendSnapSemitones by rememberUpdatedState(bendSnapSemitones)
    val currentOnCommitSketchedNotes by rememberUpdatedState(onCommitSketchedNotes)
    val currentOnUpdateNotePitchCurve by rememberUpdatedState(onUpdateNotePitchCurve)
    val currentOnSelectBendSegment by rememberUpdatedState(onSelectBendSegment)

    fun hitTestNote(noteList: List<MidiNoteEntity>, rowList: List<Int>, pos: Offset): MidiNoteEntity? {
        val rowIdx = (pos.y / rowPx).toInt()
        if (rowIdx !in rowList.indices) return null
        val pitch = rowList[rowIdx]
        val x = pos.x
        // Exact bounds check first so tapping an adjacent empty grid cell never accidentally hits a neighbor note
        noteList.firstOrNull { n ->
            if (n.pitch != pitch) return@firstOrNull false
            val left = (n.startBeat * beatPx).toFloat()
            val right = ((n.startBeat + n.durationBeats) * beatPx).toFloat()
            x in left..right
        }?.let { return it }
        // Tiny 3px fallback ONLY for very narrow notes so thin 1/32 notes stay clickable
        return noteList.firstOrNull { n ->
            if (n.pitch != pitch) return@firstOrNull false
            val left = (n.startBeat * beatPx).toFloat()
            val right = ((n.startBeat + n.durationBeats) * beatPx).toFloat()
            val pad = if (right - left < 24f) 3f else 0f
            x >= left - pad && x <= right + pad
        }
    }

    fun isInRightResizeZone(note: MidiNoteEntity, posX: Float): Boolean {
        val noteLeftPx = (note.startBeat * beatPx).toFloat()
        val noteRightPx = ((note.startBeat + note.durationBeats) * beatPx).toFloat()
        val noteWidthPx = (noteRightPx - noteLeftPx).coerceAtLeast(12f)
        val handleWidthPx = (noteWidthPx * 0.36f).coerceIn(minResizeZonePx.coerceAtMost(noteWidthPx * 0.6f), maxResizeZonePx)
        return posX >= noteRightPx - handleWidthPx && posX <= noteRightPx + 10f
    }

    fun resolveSnappedPitch(rawPitch: Int): Int {
        return if (!currentIsDrum && currentScaleLock) {
            ScaleCatalog.snapPitchToScale(rawPitch, currentScaleRoot, currentScale)
        } else {
            rawPitch
        }
    }

    fun resolvePlacementPitches(rawPitch: Int): List<Int> {
        if (currentIsDrum) return listOf(rawPitch)
        return ChordStampCatalog.resolvePitches(
            basePitch = rawPitch,
            stamp = currentChordStamp,
            scaleRoot = currentScaleRoot,
            scale = currentScale,
            scaleLockEnabled = currentScaleLock
        )
    }

    fun snapStartBeat(rawBeat: Double): Double {
        val step = currentQuantize.stepBeats.coerceAtLeast(0.125)
        val raw = rawBeat.coerceIn(0.0, (currentClipLength - 0.125).coerceAtLeast(0.0))
        return if (currentQuantize == com.example.viewmodel.QuantizeGrid.OFF) raw
        else (floor(raw / step) * step).coerceIn(0.0, (currentClipLength - step).coerceAtLeast(0.0))
    }

    fun placeNoteAt(pos: Offset) {
        val rowIdx = (pos.y / rowPx).toInt().coerceIn(0, currentRows.lastIndex)
        val rawPitch = currentRows[rowIdx]
        val beat = (pos.x / beatPx).toDouble().coerceIn(0.0, (currentClipLength - 0.0625).coerceAtLeast(0.0))
        lastTappedNoteId = null
        val pitches = resolvePlacementPitches(rawPitch)
        haptic.tick()
        if (pitches.size == 1) {
            currentOnAddNote(pitches[0], beat, null)
        } else {
            currentOnAddChordNotes(pitches, beat, null)
        }
    }

    fun seekToGridX(posX: Float) {
        val localBeat = (posX / beatPx).toDouble().coerceIn(0.0, currentClipLength)
        currentOnSeekToBeat((currentClipStart + localBeat).coerceAtLeast(0.0))
    }

    Canvas(
        modifier = Modifier
            .width(gridWidthDp)
            .height(gridHeightDp)
            .testTag("piano_roll_grid_canvas")
            // Single unified gesture engine: eliminates competing pointerInput blocks so taps place notes effortlessly,
            // playhead line drags smoothly, notes move/resize/erase/long-press cleanly, and scrolling stays fluid.
            .pointerInput(beatPx, rowPx) {
                val systemSlop = viewConfiguration.touchSlop
                val tapSlop = max(systemSlop, tapForgivenessPx)
                val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis.coerceIn(380L, 520L)

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)

                    // 1) Explicit Lasso Box-Selection Mode
                    if (currentLassoMode) {
                        var moved = false
                        var dragStarted = false
                        val anchor = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.count { it.pressed } > 1) {
                                lassoRect = null
                                break
                            }
                            if (!change.pressed) {
                                if (!dragStarted && !change.isConsumed) {
                                    val tapHit = hitTestNote(currentNotes, currentRows, down.position)
                                    if (tapHit != null) {
                                        change.consume()
                                        haptic.tick()
                                        currentOnSelectNote(tapHit.id, true)
                                    }
                                }
                                break
                            }
                            val dist = hypot(change.position.x - anchor.x, change.position.y - anchor.y)
                            if (!dragStarted && dist > systemSlop) {
                                dragStarted = true
                                moved = true
                            }
                            if (dragStarted) {
                                change.consume()
                                val p = change.position
                                lassoRect = Rect(
                                    min(anchor.x, p.x),
                                    min(anchor.y, p.y),
                                    max(anchor.x, p.x),
                                    max(anchor.y, p.y)
                                )
                            }
                        }
                        val finalBox = lassoRect
                        lassoRect = null
                        if (moved && finalBox != null) {
                            val selected = currentNotes.filter { n ->
                                val rIdx = currentRows.indexOf(n.pitch)
                                if (rIdx < 0) return@filter false
                                val nRect = Rect(
                                    (n.startBeat * beatPx).toFloat(),
                                    rIdx * rowPx,
                                    ((n.startBeat + n.durationBeats) * beatPx).toFloat(),
                                    (rIdx + 1) * rowPx
                                )
                                nRect.overlaps(finalBox)
                            }.map { it.id }.toSet()
                            haptic.tick()
                            currentOnSetSelectedIds(selected)
                        }
                        return@awaitEachGesture
                    }

                    val activeTool = currentTool

                    // 1b) Cymatics SKETCH Mode (✏️ Рисовать): 1-finger glowing neon ink stroke -> Melody or MPE Slide-Line
                    if (activeTool == com.example.viewmodel.PianoRollTool.SKETCH) {
                        val topPitch = currentRows.firstOrNull()?.toFloat() ?: 84f
                        val minRowPitch = currentRows.minOrNull() ?: 24
                        val maxRowPitch = currentRows.maxOrNull() ?: 96

                        fun yToContinuousMidi(y: Float): Float {
                            if (currentIsDrum) {
                                val rIdx = (y / rowPx).toInt().coerceIn(0, currentRows.lastIndex)
                                return currentRows[rIdx].toFloat()
                            }
                            return (topPitch - (y / rowPx - 0.5f)).coerceIn(minRowPitch.toFloat(), maxRowPitch.toFloat())
                        }

                        down.consume()
                        val rawSamples = ArrayList<RawStrokeSample>(64)
                        val visPts = ArrayList<Offset>(64)
                        val visWidths = ArrayList<Float>(64)

                        val startTimeMs = System.currentTimeMillis()
                        val startBeat = (down.position.x / beatPx).toDouble().coerceIn(0.0, currentClipLength)
                        val startMidi = yToContinuousMidi(down.position.y)
                        rawSamples.add(RawStrokeSample(startBeat, startMidi, startTimeMs))
                        visPts.add(down.position)
                        visWidths.add(5.5f)
                        sketchTrailPoints = visPts.toList()
                        sketchTrailWidths = visWidths.toList()

                        var liveAuditionPitch = if (!currentIsDrum && (currentSketchBrushMode == SketchBrushMode.MELODY || currentScaleLock)) {
                            ScaleCatalog.snapPitchToScale(startMidi.roundToInt(), currentScaleRoot, currentScale, minRowPitch, maxRowPitch)
                        } else {
                            startMidi.roundToInt().coerceIn(minRowPitch, maxRowPitch)
                        }
                        currentOnAuditionOn(currentTrackId, liveAuditionPitch)
                        haptic.tick()

                        var abortedByMultiTouch = false
                        var prevPos = down.position
                        var prevMs = startTimeMs
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) {
                                    abortedByMultiTouch = true
                                    break
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                val nowMs = System.currentTimeMillis()
                                val p = change.position
                                val distPx = hypot(p.x - prevPos.x, p.y - prevPos.y)
                                if (distPx >= 3f) {
                                    val dt = (nowMs - prevMs).coerceAtLeast(4L)
                                    val speedPxPerMs = distPx / dt
                                    val strokeW = (4.5f + (speedPxPerMs * 4.5f).coerceIn(0f, 7.5f))
                                    val bNow = (p.x / beatPx).toDouble().coerceIn(0.0, currentClipLength)
                                    val mNow = yToContinuousMidi(p.y)
                                    rawSamples.add(RawStrokeSample(bNow, mNow, nowMs))
                                    visPts.add(p)
                                    visWidths.add(strokeW)
                                    sketchTrailPoints = visPts.toList()
                                    sketchTrailWidths = visWidths.toList()

                                    val nextAudPitch = if (!currentIsDrum && (currentSketchBrushMode == SketchBrushMode.MELODY || currentScaleLock)) {
                                        ScaleCatalog.snapPitchToScale(mNow.roundToInt(), currentScaleRoot, currentScale, minRowPitch, maxRowPitch)
                                    } else {
                                        mNow.roundToInt().coerceIn(minRowPitch, maxRowPitch)
                                    }
                                    if (nextAudPitch != liveAuditionPitch) {
                                        currentOnAuditionOff(currentTrackId, liveAuditionPitch)
                                        currentOnAuditionOn(currentTrackId, nextAudPitch)
                                        liveAuditionPitch = nextAudPitch
                                    }
                                    prevPos = p
                                    prevMs = nowMs
                                }
                                if (!change.pressed) break
                            }
                        } finally {
                            currentOnAuditionOff(currentTrackId, liveAuditionPitch)
                            sketchTrailPoints = emptyList()
                            sketchTrailWidths = emptyList()
                        }

                        if (!abortedByMultiTouch && rawSamples.isNotEmpty()) {
                            val gridStep = if (currentQuantize == com.example.viewmodel.QuantizeGrid.OFF) 0.25 else currentQuantize.stepBeats
                            val drafts = when (currentSketchBrushMode) {
                                SketchBrushMode.MELODY -> PianoRollSketchEngine.convertStrokeToMelodyNotes(
                                    samples = rawSamples,
                                    scaleRoot = currentScaleRoot,
                                    scale = if (currentIsDrum) ScaleCatalog.CHROMATIC else currentScale,
                                    gridStepBeats = gridStep,
                                    harmonyLayer = if (currentIsDrum) SketchHarmonyLayer.SINGLE else currentSketchHarmonyLayer,
                                    clipLengthBeats = currentClipLength,
                                    minPitch = minRowPitch,
                                    maxPitch = maxRowPitch
                                )
                                SketchBrushMode.SLIDE_LINE -> listOfNotNull(
                                    PianoRollSketchEngine.convertStrokeToSlideNote(
                                        samples = rawSamples,
                                        scaleRoot = currentScaleRoot,
                                        scale = if (currentIsDrum) ScaleCatalog.CHROMATIC else currentScale,
                                        scaleLockEnabled = !currentIsDrum && currentScaleLock,
                                        gridStepBeats = currentQuantize.stepBeats,
                                        clipLengthBeats = currentClipLength,
                                        minPitch = minRowPitch,
                                        maxPitch = maxRowPitch
                                    )
                                )
                            }
                            if (drafts.isNotEmpty()) {
                                haptic.confirm()
                                currentOnCommitSketchedNotes(drafts)
                            }
                        }
                        return@awaitEachGesture
                    }

                    // 1c) MIDISketch BEND Mode (〰️ Бенд): interactive per-note MPE pitch points & Bezier curvature
                    if (activeTool == com.example.viewmodel.PianoRollTool.BEND) {
                        val activeNote = currentNotes.firstOrNull { it.id in currentSelectedIds }
                        val tappedNote = hitTestNote(currentNotes, currentRows, down.position)

                        val activeRowIdx = if (activeNote != null) currentRows.indexOf(activeNote.pitch) else -1
                        val switchTarget: MidiNoteEntity? = when {
                            activeNote == null || activeRowIdx < 0 -> tappedNote
                            tappedNote != null && tappedNote.id != activeNote.id -> {
                                val aStartX = (activeNote.startBeat * beatPx).toFloat()
                                val aWidthPx = (activeNote.durationBeats * beatPx).toFloat().coerceAtLeast(12f)
                                val aCenterY = (activeRowIdx + 0.5f) * rowPx
                                val aCurve = (NotePitchCurve.fromJson(activeNote.pitchCurveJson) ?: NotePitchCurve.flat()).normalized()
                                val directlyOnBentHandle = aCurve.points.any { pt ->
                                    abs(pt.semitones) > 0.35f &&
                                        hypot(
                                            down.position.x - (aStartX + pt.t * aWidthPx),
                                            down.position.y - (aCenterY - pt.semitones * rowPx)
                                        ) <= bendDirectOverlayHitPx
                                }
                                if (directlyOnBentHandle) null else tappedNote
                            }
                            else -> null
                        }

                        if (switchTarget != null) {
                            down.consume()
                            lastHandleTapNoteId = null
                            lastHandleTapIdx = -1
                            currentOnSetSelectedIds(setOf(switchTarget.id))
                            currentOnSelectBendSegment(0)
                            haptic.tick()

                            val targetRowIdx = currentRows.indexOf(switchTarget.pitch)
                            if (targetRowIdx >= 0) {
                                var startedDrag = false
                                var dragStartPos = down.position
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (event.changes.count { it.pressed } > 1) break
                                    change.consume()
                                    if (!change.pressed) break
                                    val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                                    if (dist > systemSlop) {
                                        startedDrag = true
                                        dragStartPos = change.position
                                        break
                                    }
                                }
                                if (startedDrag) {
                                    val tStartX = (switchTarget.startBeat * beatPx).toFloat()
                                    val tWidthPx = (switchTarget.durationBeats * beatPx).toFloat().coerceAtLeast(12f)
                                    val tCenterY = (targetRowIdx + 0.5f) * rowPx
                                    val baseTargetCurve = (NotePitchCurve.fromJson(switchTarget.pitchCurveJson) ?: NotePitchCurve.flat()).normalized()

                                    var dragHandleIdx = -1
                                    var bestDist = bendHandleHitPx
                                    baseTargetCurve.points.forEachIndexed { idx, pt ->
                                        val hx = tStartX + pt.t * tWidthPx
                                        val hy = tCenterY - pt.semitones * rowPx
                                        val d = hypot(down.position.x - hx, down.position.y - hy)
                                        if (d < bestDist) {
                                            bestDist = d
                                            dragHandleIdx = idx
                                        }
                                    }

                                    var workingCurve: NotePitchCurve
                                    val editIdx: Int
                                    if (dragHandleIdx >= 0) {
                                        workingCurve = baseTargetCurve
                                        editIdx = dragHandleIdx
                                    } else {
                                        val tapT = ((down.position.x - tStartX) / tWidthPx).coerceIn(0.02f, 0.98f)
                                        val rawSt = ((tCenterY - dragStartPos.y) / rowPx)
                                            .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
                                        val initSt = if (currentBendSnapSemitones) round(rawSt) else rawSt
                                        workingCurve = baseTargetCurve.withInsertedPoint(tapT, initSt)
                                        editIdx = workingCurve.points.indexOfFirst { abs(it.t - tapT) < 0.005f }
                                            .coerceIn(1, (workingCurve.points.size - 2).coerceAtLeast(1))
                                    }

                                    fun applyBendDragPos(pos: Offset, prevHaptic: Int): Int {
                                        val isEndpoint = editIdx == 0 || editIdx == workingCurve.points.lastIndex
                                        val tNew = ((pos.x - tStartX) / tWidthPx).coerceIn(if (isEndpoint) 0f else 0.015f, if (isEndpoint) 1f else 0.985f)
                                        val rawSt = ((tCenterY - pos.y) / rowPx)
                                            .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
                                        val finalSt = if (currentBendSnapSemitones) round(rawSt) else rawSt
                                        val intSemi = finalSt.roundToInt()
                                        if (intSemi != prevHaptic) haptic.tick()
                                        workingCurve = workingCurve.withUpdatedPoint(editIdx, tNew, finalSt)
                                        bendDraftCurve = workingCurve
                                        return intSemi
                                    }

                                    bendDraftNoteId = switchTarget.id
                                    activeBendHandleIdx = editIdx
                                    var lastHapticSemi = workingCurve.points[editIdx].semitones.roundToInt()
                                    lastHapticSemi = applyBendDragPos(dragStartPos, lastHapticSemi)

                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (event.changes.count { it.pressed } > 1) break
                                            change.consume()
                                            lastHapticSemi = applyBendDragPos(change.position, lastHapticSemi)
                                            if (!change.pressed) break
                                        }
                                    } finally {
                                        bendDraftNoteId = null
                                        bendDraftCurve = null
                                        activeBendHandleIdx = -1
                                    }
                                    currentOnSelectBendSegment(editIdx.coerceAtMost((workingCurve.points.size - 2).coerceAtLeast(0)))
                                    currentOnUpdateNotePitchCurve(switchTarget.id, if (workingCurve.isFlat) null else workingCurve.toJson())
                                }
                            }
                            return@awaitEachGesture
                        }

                        if (activeNote == null || activeRowIdx < 0) return@awaitEachGesture

                        val noteStartX = (activeNote.startBeat * beatPx).toFloat()
                        val noteWidthPx = (activeNote.durationBeats * beatPx).toFloat().coerceAtLeast(12f)
                        val noteCenterY = (activeRowIdx + 0.5f) * rowPx
                        val baseCurve = (NotePitchCurve.fromJson(activeNote.pitchCurveJson) ?: NotePitchCurve.flat()).normalized()

                        fun pointOffset(pt: PitchPoint): Offset = Offset(
                            x = noteStartX + pt.t * noteWidthPx,
                            y = noteCenterY - pt.semitones * rowPx
                        )

                        // A) Hit-test existing PitchPoint anchor handles
                        var hitHandleIdx = -1
                        var bestHandleDist = bendHandleHitPx
                        baseCurve.points.forEachIndexed { idx, pt ->
                            val d = hypot(down.position.x - pointOffset(pt).x, down.position.y - pointOffset(pt).y)
                            if (d < bestHandleDist) {
                                bestHandleDist = d
                                hitHandleIdx = idx
                            }
                        }

                        if (hitHandleIdx >= 0) {
                            down.consume()
                            if (currentSelectedIds.size != 1 || activeNote.id !in currentSelectedIds) {
                                currentOnSetSelectedIds(setOf(activeNote.id))
                            }
                            currentOnSelectBendSegment(hitHandleIdx.coerceAtMost((baseCurve.points.size - 2).coerceAtLeast(0)))

                            // Check double-tap on interior point -> delete point
                            val nowMs = System.currentTimeMillis()
                            val isDoubleTap = lastHandleTapNoteId == activeNote.id &&
                                lastHandleTapIdx == hitHandleIdx &&
                                (nowMs - lastHandleTapMs) <= 340L &&
                                hitHandleIdx > 0 && hitHandleIdx < baseCurve.points.lastIndex

                            var moved = false
                            var workingCurve = baseCurve
                            var lastHapticSemi = baseCurve.points[hitHandleIdx].semitones.roundToInt()
                            bendDraftNoteId = activeNote.id
                            bendDraftCurve = workingCurve
                            activeBendHandleIdx = hitHandleIdx

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (event.changes.count { it.pressed } > 1) break
                                    change.consume()
                                    val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                                    if (!moved && dist > 6f) moved = true
                                    if (moved) {
                                        val tNew = ((change.position.x - noteStartX) / noteWidthPx).coerceIn(0f, 1f)
                                        val rawSt = ((noteCenterY - change.position.y) / rowPx)
                                            .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
                                        val finalSt = if (currentBendSnapSemitones) round(rawSt) else rawSt
                                        val intSemi = finalSt.roundToInt()
                                        if (intSemi != lastHapticSemi) {
                                            lastHapticSemi = intSemi
                                            haptic.tick()
                                        }
                                        workingCurve = workingCurve.withUpdatedPoint(hitHandleIdx, tNew, finalSt)
                                        bendDraftCurve = workingCurve
                                    }
                                    if (!change.pressed) break
                                }
                            } finally {
                                bendDraftNoteId = null
                                bendDraftCurve = null
                                activeBendHandleIdx = -1
                            }

                            if (!moved && isDoubleTap) {
                                haptic.confirm()
                                lastHandleTapIdx = -1
                                val afterDel = baseCurve.withRemovedPoint(hitHandleIdx)
                                currentOnUpdateNotePitchCurve(activeNote.id, if (afterDel.isFlat) null else afterDel.toJson())
                            } else if (moved) {
                                lastHandleTapIdx = -1
                                currentOnUpdateNotePitchCurve(activeNote.id, if (workingCurve.isFlat) null else workingCurve.toJson())
                            } else {
                                lastHandleTapNoteId = activeNote.id
                                lastHandleTapIdx = hitHandleIdx
                                lastHandleTapMs = nowMs
                            }
                            return@awaitEachGesture
                        }

                        // B) Hit-test segment midpoint diamonds -> adjust Bezier curvature (-1..+1)
                        var hitSegIdx = -1
                        var bestSegDist = bendHandleHitPx * 0.9f
                        for (si in 0 until baseCurve.points.size - 1) {
                            val p0 = baseCurve.points[si]
                            val p1 = baseCurve.points[si + 1]
                            val midT = (p0.t + p1.t) * 0.5f
                            val midSt = baseCurve.evaluateSemitones(midT, 0f)
                            val midOff = Offset(noteStartX + midT * noteWidthPx, noteCenterY - midSt * rowPx)
                            val d = hypot(down.position.x - midOff.x, down.position.y - midOff.y)
                            if (d < bestSegDist) {
                                bestSegDist = d
                                hitSegIdx = si
                            }
                        }

                        if (hitSegIdx >= 0) {
                            down.consume()
                            if (currentSelectedIds.size != 1 || activeNote.id !in currentSelectedIds) {
                                currentOnSetSelectedIds(setOf(activeNote.id))
                            }
                            currentOnSelectBendSegment(hitSegIdx)
                            val initialCurveVal = baseCurve.points[hitSegIdx].curve
                            val deltaStSign = if (baseCurve.points[hitSegIdx + 1].semitones >= baseCurve.points[hitSegIdx].semitones) 1f else -1f
                            var workingCurve = baseCurve
                            var dragged = false
                            bendDraftNoteId = activeNote.id
                            bendDraftCurve = workingCurve
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (event.changes.count { it.pressed } > 1) break
                                    change.consume()
                                    val dy = change.position.y - down.position.y
                                    if (abs(dy) > 4f) {
                                        dragged = true
                                        val nextCurv = (initialCurveVal + (dy / (rowPx * 3.5f)) * deltaStSign).coerceIn(-1f, 1f)
                                        workingCurve = workingCurve.withUpdatedSegmentCurve(hitSegIdx, nextCurv)
                                        bendDraftCurve = workingCurve
                                    }
                                    if (!change.pressed) break
                                }
                            } finally {
                                bendDraftNoteId = null
                                bendDraftCurve = null
                            }
                            if (dragged) {
                                haptic.tick()
                                currentOnUpdateNotePitchCurve(activeNote.id, if (workingCurve.isFlat) null else workingCurve.toJson())
                            }
                            return@awaitEachGesture
                        }

                        // C) Tap along active note's horizontal range near its MPE line or body -> insert PitchPoint & drag!
                        val withinX = down.position.x >= noteStartX - 8f && down.position.x <= noteStartX + noteWidthPx + 8f
                        val tapT = ((down.position.x - noteStartX) / noteWidthPx).coerceIn(0.02f, 0.98f)
                        val evalY = noteCenterY - baseCurve.evaluateSemitones(tapT, 0f) * rowPx
                        val nearLineOrBody = abs(down.position.y - evalY) <= bendLineHitPx || abs(down.position.y - noteCenterY) <= rowPx * 0.85f
                        if (withinX && nearLineOrBody) {
                            down.consume()
                            if (currentSelectedIds.size != 1 || activeNote.id !in currentSelectedIds) {
                                currentOnSetSelectedIds(setOf(activeNote.id))
                            }
                            val rawSt = ((noteCenterY - down.position.y) / rowPx)
                                .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
                            val initSt = if (currentBendSnapSemitones) round(rawSt) else rawSt
                            var workingCurve = baseCurve.withInsertedPoint(tapT, initSt)
                            val insertedIdx = workingCurve.points.indexOfFirst { abs(it.t - tapT) < 0.005f }
                                .coerceIn(1, (workingCurve.points.size - 2).coerceAtLeast(1))
                            var lastHapticSemi = initSt.roundToInt()
                            haptic.tick()
                            bendDraftNoteId = activeNote.id
                            bendDraftCurve = workingCurve
                            activeBendHandleIdx = insertedIdx
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (event.changes.count { it.pressed } > 1) break
                                    change.consume()
                                    val tNew = ((change.position.x - noteStartX) / noteWidthPx).coerceIn(0.015f, 0.985f)
                                    val stNewRaw = ((noteCenterY - change.position.y) / rowPx)
                                        .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
                                    val stNew = if (currentBendSnapSemitones) round(stNewRaw) else stNewRaw
                                    if (stNew.roundToInt() != lastHapticSemi) {
                                        lastHapticSemi = stNew.roundToInt()
                                        haptic.tick()
                                    }
                                    workingCurve = workingCurve.withUpdatedPoint(insertedIdx, tNew, stNew)
                                    bendDraftCurve = workingCurve
                                    if (!change.pressed) break
                                }
                            } finally {
                                bendDraftNoteId = null
                                bendDraftCurve = null
                                activeBendHandleIdx = -1
                            }
                            currentOnSelectBendSegment(insertedIdx.coerceAtMost((workingCurve.points.size - 2).coerceAtLeast(0)))
                            currentOnUpdateNotePitchCurve(activeNote.id, if (workingCurve.isFlat) null else workingCurve.toJson())
                            return@awaitEachGesture
                        }
                        return@awaitEachGesture
                    }

                    val hit = hitTestNote(currentNotes, currentRows, down.position)

                    // 2) ERASE Mode on an EXISTING Note -> Instant single-tap erase + continuous swipe-to-erase
                    if (activeTool == com.example.viewmodel.PianoRollTool.ERASE) {
                        if (hit != null) {
                            down.consume()
                            val erasedIds = mutableSetOf(hit.id)
                            lastTappedNoteId = null
                            haptic.tick()
                            currentOnDeleteNote(hit)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChange() != Offset.Zero) {
                                    change.consume()
                                }
                                val nextHit = hitTestNote(currentNotes, currentRows, change.position)
                                if (nextHit != null && erasedIds.add(nextHit.id)) {
                                    haptic.tick()
                                    currentOnDeleteNote(nextHit)
                                }
                            }
                        }
                        return@awaitEachGesture
                    }

                    // 3) Direct Playhead Scrubbing: press/hold or press+drag on the playhead line
                    val localPlayhead = currentPlayheadProvider() - currentClipStart
                    val phX = (localPlayhead * beatPx).toFloat()
                    val onPlayheadLine = localPlayhead in -0.25..(currentClipLength + 0.25) &&
                        abs(down.position.x - phX) <= playheadHitPx

                    if (onPlayheadLine && hit == null) {
                        var enterScrub = false
                        var releasedQuickly = false
                        var maxDist = 0f
                        var yieldedToVerticalScroll = false
                        var scrubStartX = down.position.x

                        val outcome = withTimeoutOrNull(145L) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "cancelled"
                                if (event.changes.count { it.pressed } > 1) return@withTimeoutOrNull "cancelled"
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                maxDist = max(maxDist, hypot(dx, dy))
                                if (!change.pressed) {
                                    releasedQuickly = true
                                    return@withTimeoutOrNull "up"
                                }
                                if (abs(dx) >= playheadDragSlopPx && abs(dx) >= abs(dy) * 0.8f) {
                                    change.consume()
                                    scrubStartX = change.position.x
                                    enterScrub = true
                                    return@withTimeoutOrNull "scrub"
                                }
                                if (abs(dy) >= systemSlop * 1.15f && abs(dy) > abs(dx) * 1.25f) {
                                    yieldedToVerticalScroll = true
                                    return@withTimeoutOrNull "vscroll"
                                }
                            }
                        }
                        if (outcome == null) {
                            // Held on the playhead line >= 145ms -> activate scrubbing!
                            enterScrub = true
                        }
                        if (enterScrub) {
                            isDraggingPlayhead = true
                            haptic.tick()
                            seekToGridX(scrubStartX)
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    seekToGridX(change.position.x)
                                }
                            } finally {
                                isDraggingPlayhead = false
                            }
                            return@awaitEachGesture
                        }
                        if (yieldedToVerticalScroll) return@awaitEachGesture
                        if (releasedQuickly && maxDist <= tapSlop && !currentSelectMode) {
                            placeNoteAt(down.position)
                            return@awaitEachGesture
                        }
                        return@awaitEachGesture
                    }

                    // 4) Touch on an EXISTING Note -> Tap (Select / Repeat-Tap Delete), Long-Press Menu, Resize, or Move
                    if (hit != null) {
                        var movedBeyondSlop = false
                        var released = false
                        var lastPos = down.position
                        var multiTouch = false

                        val waitResult = withTimeoutOrNull(longPressTimeoutMs) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "cancel"
                                if (event.changes.count { it.pressed } > 1) {
                                    multiTouch = true
                                    return@withTimeoutOrNull "multi"
                                }
                                lastPos = change.position
                                if (!change.pressed) {
                                    released = true
                                    change.consume()
                                    return@withTimeoutOrNull "tap"
                                }
                                val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                                if (dist > systemSlop) {
                                    change.consume()
                                    movedBeyondSlop = true
                                    return@withTimeoutOrNull "drag"
                                }
                            }
                        }

                        if (multiTouch) return@awaitEachGesture

                        // 4a) Quick Tap on Note
                        if (released && !movedBeyondSlop) {
                            if (currentSelectMode) {
                                haptic.tick()
                                currentOnSelectNote(hit.id, true)
                            } else if (activeTool == com.example.viewmodel.PianoRollTool.DRAW) {
                                if (hit.id in currentSelectedIds || hit.id == lastTappedNoteId) {
                                    haptic.tick()
                                    currentOnDeleteNote(hit)
                                    lastTappedNoteId = null
                                } else {
                                    lastTappedNoteId = hit.id
                                    haptic.tick()
                                    currentOnSelectNote(hit.id, false)
                                    currentOnAuditionOn(currentTrackId, hit.pitch)
                                    currentOnAuditionOff(currentTrackId, hit.pitch)
                                }
                            } else {
                                lastTappedNoteId = hit.id
                                haptic.tick()
                                currentOnSelectNote(hit.id, false)
                                currentOnAuditionOn(currentTrackId, hit.pitch)
                                currentOnAuditionOff(currentTrackId, hit.pitch)
                            }
                            return@awaitEachGesture
                        }

                        // 4b) Long Press on Note -> Context Menu (with "Удалить", Copy, Transpose, etc.)
                        if (waitResult == null && !movedBeyondSlop) {
                            if (hit.id !in currentSelectedIds) currentOnSelectNote(hit.id, false)
                            haptic.confirm()
                            currentOnNoteLongPress(hit)
                            // Drain remaining pointer events until finger up
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                            }
                            return@awaitEachGesture
                        }

                        // 4c) Drag on Note -> Smart Right-Edge Resize or Body Move
                        if (movedBeyondSlop) {
                            val isResizing = activeTool == com.example.viewmodel.PianoRollTool.RESIZE ||
                                (activeTool == com.example.viewmodel.PianoRollTool.DRAW && isInRightResizeZone(hit, down.position.x))

                            activeDragNote = hit
                            previewPitch = hit.pitch
                            previewStart = hit.startBeat
                            previewDur = hit.durationBeats

                            if (isResizing) {
                                fun updateResize(posX: Float) {
                                    val step = currentQuantize.stepBeats.coerceAtLeast(0.125)
                                    val beat = (posX / beatPx).toDouble()
                                    val rawDur = (beat - hit.startBeat).coerceAtLeast(step)
                                    previewDur = if (currentQuantize == com.example.viewmodel.QuantizeGrid.OFF) {
                                        rawDur
                                    } else {
                                        (round(rawDur / step) * step).coerceAtLeast(step)
                                    }
                                }

                                updateResize(lastPos.x)
                                var completed = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (event.changes.count { it.pressed } > 1) break
                                    change.consume()
                                    if (!change.pressed) {
                                        completed = true
                                        break
                                    }
                                    updateResize(change.position.x)
                                }
                                if (completed) {
                                    currentOnResizeNote(hit, previewDur)
                                }
                                activeDragNote = null
                            } else {
                                val movingNotes = if (hit.id in currentSelectedIds && currentSelectedIds.size > 1) {
                                    currentNotes.filter { it.id in currentSelectedIds }.ifEmpty { listOf(hit) }
                                } else {
                                    listOf(hit)
                                }
                                val offsetBeats = (down.position.x / beatPx).toDouble() - hit.startBeat
                                val minDeltaBeat = movingNotes.maxOf { -it.startBeat }
                                val maxDeltaBeat = movingNotes.minOf { n ->
                                    val maxStart = (currentClipLength - n.durationBeats).coerceAtLeast(0.0)
                                    maxStart - n.startBeat
                                }.coerceAtLeast(minDeltaBeat)

                                val anchorRowIdx = currentRows.indexOf(hit.pitch).coerceIn(0, currentRows.lastIndex)
                                val movingRowIndices = if (currentIsDrum) {
                                    movingNotes.associate { n -> n.id to currentRows.indexOf(n.pitch).coerceIn(0, currentRows.lastIndex) }
                                } else {
                                    emptyMap()
                                }
                                val minDeltaRow = if (currentIsDrum) movingRowIndices.values.maxOf { -it } else 0
                                val maxDeltaRow = if (currentIsDrum) {
                                    movingRowIndices.values.minOf { currentRows.lastIndex - it }.coerceAtLeast(minDeltaRow)
                                } else 0

                                val minRowPitch = currentRows.minOrNull() ?: PIANO_ROLL_MIN_PITCH
                                val maxRowPitch = currentRows.maxOrNull() ?: PIANO_ROLL_MAX_PITCH
                                val minDeltaPitch = if (!currentIsDrum) movingNotes.maxOf { minRowPitch - it.pitch } else 0
                                val maxDeltaPitch = if (!currentIsDrum) {
                                    movingNotes.minOf { maxRowPitch - it.pitch }.coerceAtLeast(minDeltaPitch)
                                } else 0

                                var latestPreviews: Map<Long, Pair<Int, Double>> = movingNotes.associate { it.id to (it.pitch to it.startBeat) }
                                activeMovePreviews = latestPreviews

                                fun updateMove(pos: Offset) {
                                    val step = currentQuantize.stepBeats.coerceAtLeast(0.125)
                                    val beat = (pos.x / beatPx).toDouble()
                                    val rawAnchorStart = beat - offsetBeats
                                    val snappedAnchorStart = if (currentQuantize == com.example.viewmodel.QuantizeGrid.OFF) {
                                        rawAnchorStart
                                    } else {
                                        round(rawAnchorStart / step) * step
                                    }
                                    val deltaBeat = (snappedAnchorStart - hit.startBeat).coerceIn(minDeltaBeat, maxDeltaBeat)

                                    val rIdx = (pos.y / rowPx).toInt().coerceIn(0, currentRows.lastIndex)
                                    val nextPreviews = HashMap<Long, Pair<Int, Double>>(movingNotes.size)
                                    val nextAnchorPitch: Int
                                    if (currentIsDrum) {
                                        val deltaRow = (rIdx - anchorRowIdx).coerceIn(minDeltaRow, maxDeltaRow)
                                        nextAnchorPitch = currentRows[(anchorRowIdx + deltaRow).coerceIn(0, currentRows.lastIndex)]
                                        movingNotes.forEach { n ->
                                            val baseRow = movingRowIndices[n.id] ?: anchorRowIdx
                                            val newP = currentRows[(baseRow + deltaRow).coerceIn(0, currentRows.lastIndex)]
                                            val newB = (n.startBeat + deltaBeat).coerceAtLeast(0.0)
                                            nextPreviews[n.id] = newP to newB
                                        }
                                    } else {
                                        val rawAnchorPitch = resolveSnappedPitch(currentRows[rIdx])
                                        val deltaPitch = (rawAnchorPitch - hit.pitch).coerceIn(minDeltaPitch, maxDeltaPitch)
                                        nextAnchorPitch = (hit.pitch + deltaPitch).coerceIn(minRowPitch, maxRowPitch)
                                        movingNotes.forEach { n ->
                                            val shifted = (n.pitch + deltaPitch).coerceIn(minRowPitch, maxRowPitch)
                                            val newP = if (movingNotes.size == 1) resolveSnappedPitch(shifted) else shifted
                                            val newB = (n.startBeat + deltaBeat).coerceAtLeast(0.0)
                                            nextPreviews[n.id] = newP to newB
                                        }
                                    }

                                    if (nextAnchorPitch != previewPitch) {
                                        currentOnAuditionOn(currentTrackId, nextAnchorPitch)
                                        currentOnAuditionOff(currentTrackId, nextAnchorPitch)
                                    }
                                    previewPitch = nextAnchorPitch
                                    previewStart = (hit.startBeat + deltaBeat).coerceAtLeast(0.0)
                                    latestPreviews = nextPreviews
                                    activeMovePreviews = nextPreviews
                                }

                                var completed = false
                                try {
                                    updateMove(lastPos)
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (event.changes.count { it.pressed } > 1) break
                                        change.consume()
                                        if (!change.pressed) {
                                            completed = true
                                            break
                                        }
                                        updateMove(change.position)
                                    }
                                } finally {
                                    activeMovePreviews = emptyMap()
                                    activeDragNote = null
                                }
                                if (completed) {
                                    if (movingNotes.size > 1) {
                                        currentOnMoveNotes(latestPreviews)
                                    } else {
                                        currentOnMoveNote(hit, previewPitch, previewStart)
                                    }
                                }
                            }
                        }
                        return@awaitEachGesture
                    }

                    // 5) Touch on EMPTY Cell:
                    // - Any tap (up to 260ms, forgiving 18dp thumb wobble) IMMEDIATELY places a note at down.position!
                    // - Intentional swipe (> 18dp) is never consumed so native H/V scrolling stays smooth.
                    // - Press & hold >= 260ms in Smart/DRAW mode enters custom-length drag-create (and still commits on lift!).
                    var maxDist = 0f
                    var releasedCleanly = false
                    var abortedByScrollOrMulti = false

                    val waitOutcome = withTimeoutOrNull(260L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "cancel"
                            if (event.changes.count { it.pressed } > 1) {
                                abortedByScrollOrMulti = true
                                return@withTimeoutOrNull "multi"
                            }
                            val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                            if (dist > maxDist) maxDist = dist
                            if (!change.pressed) {
                                if (maxDist <= tapSlop && !change.isConsumed) {
                                    change.consume()
                                    releasedCleanly = true
                                }
                                return@withTimeoutOrNull "up"
                            }
                            if (maxDist > tapSlop) {
                                // User swiped to scroll -> yield completely to parent ScrollModifiers
                                abortedByScrollOrMulti = true
                                return@withTimeoutOrNull "scroll"
                            }
                        }
                    }

                    if (releasedCleanly) {
                        if (!currentSelectMode) {
                            placeNoteAt(down.position)
                        }
                        return@awaitEachGesture
                    }

                    if (waitOutcome != null || abortedByScrollOrMulti) return@awaitEachGesture

                    // Held >= 260ms without moving -> enter custom-length note creation in DRAW mode
                    if (activeTool != com.example.viewmodel.PianoRollTool.DRAW || currentSelectMode) {
                        return@awaitEachGesture
                    }

                    val startRowIdx = (down.position.y / rowPx).toInt().coerceIn(0, currentRows.lastIndex)
                    val initialPitches = resolvePlacementPitches(currentRows[startRowIdx])
                    val snappedStart = snapStartBeat((down.position.x / beatPx).toDouble())
                    val defaultStep = currentQuantize.stepBeats.coerceAtLeast(0.25)

                    creatingPitches = initialPitches
                    createStartBeat = snappedStart
                    createDurBeats = defaultStep
                    haptic.tick()
                    initialPitches.forEach { p ->
                        currentOnAuditionOn(currentTrackId, p)
                    }

                    var lastPreviewPitches = initialPitches
                    var finishedCleanly = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.count { it.pressed } > 1) {
                                finishedCleanly = false
                                break
                            }
                            if (!change.pressed) {
                                change.consume()
                                finishedCleanly = true
                                break
                            }
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                            }
                            val curBeat = (change.position.x / beatPx).toDouble()
                            val step = currentQuantize.stepBeats.coerceAtLeast(0.125)
                            val rawDur = (curBeat - snappedStart).coerceAtLeast(defaultStep)
                            createDurBeats = if (currentQuantize == com.example.viewmodel.QuantizeGrid.OFF) {
                                rawDur
                            } else {
                                (round(rawDur / step) * step).coerceAtLeast(step)
                            }
                            val curRowIdx = (change.position.y / rowPx).toInt().coerceIn(0, currentRows.lastIndex)
                            val nextPitches = resolvePlacementPitches(currentRows[curRowIdx])
                            if (nextPitches != lastPreviewPitches) {
                                lastPreviewPitches.forEach { p -> currentOnAuditionOff(currentTrackId, p) }
                                nextPitches.forEach { p -> currentOnAuditionOn(currentTrackId, p) }
                                lastPreviewPitches = nextPitches
                                creatingPitches = nextPitches
                            }
                        }
                    } finally {
                        lastPreviewPitches.forEach { p -> currentOnAuditionOff(currentTrackId, p) }
                        val commitPitches = creatingPitches
                        val commitStart = createStartBeat
                        val commitDur = createDurBeats
                        creatingPitches = emptyList()
                        if (finishedCleanly && commitPitches.isNotEmpty()) {
                            if (commitPitches.size == 1) {
                                currentOnAddNote(commitPitches[0], commitStart, commitDur)
                            } else {
                                currentOnAddChordNotes(commitPitches, commitStart, commitDur)
                            }
                        }
                    }
                }
            }
    ) {
        val useScaleHighlight = !isDrum && activeScale.id != ScaleCatalog.CHROMATIC.id

        // Horizontal Pitch Rows Shading with Scale Highlighting & Crisp Note Dividers
        rows.forEachIndexed { idx, pitch ->
            val y = idx * rowPx
            val inScale = if (useScaleHighlight) ScaleCatalog.isPitchInScale(pitch, scaleRoot, activeScale) else true
            val tonic = useScaleHighlight && ScaleCatalog.isTonic(pitch, scaleRoot)
            val bg = when {
                isDrum && idx % 2 == 1 -> Color(0xFF111621)
                isDrum -> Color(0xFF151C28)
                tonic -> Color(0xFF172C3A)
                useScaleHighlight && !inScale -> if (isBlackKey(pitch)) Color(0xFF2E1420) else Color(0xFF3E1E2B)
                isBlackKey(pitch) -> Color(0xFF0F141E)
                else -> Color(0xFF161E2B)
            }
            drawRect(color = bg, topLeft = Offset(0f, y), size = Size(size.width, rowPx))
            if (tonic) {
                drawRect(color = StudioCyan.copy(alpha = 0.28f), topLeft = Offset(0f, y), size = Size(4.dp.toPx(), rowPx))
            } else if (useScaleHighlight && !inScale) {
                drawRect(color = Color(0xFFB55A74).copy(alpha = 0.55f), topLeft = Offset(0f, y), size = Size(3.dp.toPx(), rowPx))
            }
            val isOctaveBoundary = !isDrum && pitch % 12 == 0
            drawLine(
                color = StudioGridBarLine,
                start = Offset(0f, y + rowPx),
                end = Offset(size.width, y + rowPx),
                strokeWidth = if (isOctaveBoundary) 1.4.dp.toPx() else 1.dp.toPx()
            )
        }

        // Vertical Subdivision / Beat / Bar Grid
        val step = quantizeGrid.stepBeats.coerceAtLeast(0.125)
        var b = 0.0
        while (b <= clipLengthBeats + 0.001) {
            val x = (b * beatPx).toFloat()
            val isBar = abs(b % 4.0) < 0.001
            val isBeat = abs(b % 1.0) < 0.001
            drawLine(
                color = when {
                    isBar -> StudioGridBarLine
                    isBeat -> StudioBorder.copy(alpha = 0.7f)
                    else -> StudioGridLine
                },
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = when {
                    isBar -> 1.4.dp.toPx()
                    isBeat -> 0.9.dp.toPx()
                    else -> 0.5.dp.toPx()
                }
            )
            b += step
        }

        // Ghost Notes from other tracks (alpha = 0.22f fill + thin track-colored border, non-clickable)
        if (showGhostNotes && ghostNotes.isNotEmpty()) {
            ghostNotes.forEach { gn ->
                val rowIdx = rows.indexOf(gn.pitch)
                if (rowIdx < 0) return@forEach
                val gx = (gn.localStartBeat * beatPx).toFloat() + 1.dp.toPx()
                val gw = (gn.durationBeats * beatPx).toFloat() - 2.dp.toPx()
                val gy = rowIdx * rowPx + 2.dp.toPx()
                val gh = rowPx - 4.dp.toPx()
                drawRoundRect(
                    color = gn.trackColor.copy(alpha = 0.22f),
                    topLeft = Offset(gx, gy),
                    size = Size(gw.coerceAtLeast(5f), gh.coerceAtLeast(4f)),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
                drawRoundRect(
                    color = gn.trackColor.copy(alpha = 0.48f),
                    topLeft = Offset(gx, gy),
                    size = Size(gw.coerceAtLeast(5f), gh.coerceAtLeast(4f)),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = Stroke(width = 0.85.dp.toPx())
                )
            }
        }

        // Active Clip MIDI Notes
        notes.forEach { note ->
            val movePreview = activeMovePreviews[note.id]
            val isResizingThis = activeDragNote?.id == note.id && activeMovePreviews.isEmpty()
            val isDragged = movePreview != null || isResizingThis
            val isSelected = note.id in selectedNoteIds
            val nPitch = movePreview?.first ?: if (isResizingThis) previewPitch else note.pitch
            val nStart = movePreview?.second ?: if (isResizingThis) previewStart else note.startBeat
            val nDur = if (isResizingThis) previewDur else note.durationBeats
            val rowIdx = rows.indexOf(nPitch)
            if (rowIdx < 0) return@forEach

            val x = (nStart * beatPx).toFloat() + 1.dp.toPx()
            val w = (nDur * beatPx).toFloat() - 2.dp.toPx()
            val y = rowIdx * rowPx + 1.5.dp.toPx()
            val h = rowPx - 3.dp.toPx()
            val velFrac = (note.velocity / 127f).coerceIn(0.05f, 1f)

            val noteColor = when {
                note.isMuted -> Color(0xFF5A606E)
                noteColorMode == com.example.data.NoteColorMode.VELOCITY -> when {
                    velFrac < 0.35f -> Color(0xFF38BDF8)
                    velFrac < 0.62f -> Color(0xFF30D158)
                    velFrac < 0.84f -> Color(0xFFFFD60A)
                    else -> Color(0xFFFF453A)
                }
                noteColorMode == com.example.data.NoteColorMode.MIDI_CHANNEL ->
                    com.example.ui.theme.trackColorForIndex((note.midiChannel - 1).coerceAtLeast(0))
                else -> accentColor
            }

            val safeW = w.coerceAtLeast(6f)
            drawRoundRect(
                color = noteColor.copy(alpha = if (note.isMuted) 0.55f else 0.92f),
                topLeft = Offset(x, y),
                size = Size(safeW, h),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
            // Inside-bar horizontal Velocity bar
            val velLineW = (safeW - 6f).coerceAtLeast(2f) * velFrac
            drawLine(
                color = Color.Black.copy(alpha = 0.50f),
                start = Offset(x + 3f, y + h * 0.52f),
                end = Offset(x + 3f + velLineW, y + h * 0.52f),
                strokeWidth = 1.6.dp.toPx()
            )
            // Subtle right-edge resize grip indicator
            if (safeW > 18.dp.toPx()) {
                val gripX = x + safeW - 4.dp.toPx()
                drawLine(
                    color = Color.White.copy(alpha = if (isSelected) 0.85f else 0.38f),
                    start = Offset(gripX, y + 3.dp.toPx()),
                    end = Offset(gripX, y + h - 3.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            drawRoundRect(
                color = when {
                    isDragged || isSelected -> Color.White
                    else -> Color.White.copy(alpha = 0.35f)
                },
                topLeft = Offset(x, y),
                size = Size(safeW, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
                style = Stroke(width = if (isDragged || isSelected) 1.8.dp.toPx() else 0.8.dp.toPx())
            )

            if (showNoteLabels && safeW > 18.dp.toPx() && h > 11.dp.toPx()) {
                drawText(
                    textMeasurer = textMeasurer,
                    text = if (note.isMuted) "×${pitchToLabel(nPitch, isDrum)}" else pitchToLabel(nPitch, isDrum),
                    topLeft = Offset(x + 3.dp.toPx(), y + 1.5.dp.toPx()),
                    style = noteTextStyle,
                    maxLines = 1
                )
            }
        }

        // Always-Visible MPE Pitch Curves (1 grid row = 1 semitone, up to ±48 st + Vibrato wave!)
        val isBendMode = tool == com.example.viewmodel.PianoRollTool.BEND
        val activeBendNoteId = if (isBendMode) {
            bendDraftNoteId ?: notes.firstOrNull { it.id in selectedNoteIds }?.id
        } else null
        val secPerBeat = 60.0 / bpm.coerceIn(40.0, 240.0)

        notes.forEach { note ->
            val isActiveBendNote = note.id == activeBendNoteId
            val curveToDraw = when {
                bendDraftNoteId == note.id && bendDraftCurve != null -> bendDraftCurve
                !note.pitchCurveJson.isNullOrBlank() -> NotePitchCurve.fromJson(note.pitchCurveJson)
                isActiveBendNote -> NotePitchCurve.flat()
                else -> null
            } ?: return@forEach

            val movePreview = activeMovePreviews[note.id]
            val curvePitch = movePreview?.first ?: note.pitch
            val curveStart = movePreview?.second ?: note.startBeat
            val rowIdx = rows.indexOf(curvePitch)
            if (rowIdx < 0) return@forEach

            val noteStartX = (curveStart * beatPx).toFloat()
            val noteWidthPx = (note.durationBeats * beatPx).toFloat().coerceAtLeast(8f)
            val noteCenterY = (rowIdx + 0.5f) * rowPx
            val noteDurationSec = (note.durationBeats * secPerBeat).toFloat()

            val sampleSteps = if (curveToDraw.vibratoDepthSt > 0.01f) 56 else 36
            val path = Path()
            for (s in 0..sampleSteps) {
                val u = s.toFloat() / sampleSteps.toFloat()
                val semi = curveToDraw.evaluateSemitones(u, u * noteDurationSec)
                val px = noteStartX + u * noteWidthPx
                val py = noteCenterY - semi * rowPx
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }

            val curveColor = if (isActiveBendNote) BendNeonAccent else SketchNeonAccent
            // Outer neon halo
            drawPath(
                path = path,
                color = curveColor.copy(alpha = if (isActiveBendNote) 0.36f else 0.24f),
                style = Stroke(width = if (isActiveBendNote) 7.dp.toPx() else 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Crisp glowing MPE core line
            drawPath(
                path = path,
                color = if (isActiveBendNote) Color.White else curveColor,
                style = Stroke(width = if (isActiveBendNote) 2.4.dp.toPx() else 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Interactive PitchPoint circular handles + Bezier curvature midpoint diamonds in 〰️ Бенд mode
            if (isActiveBendNote) {
                val pts = curveToDraw.points
                // Midpoint curvature diamonds
                for (si in 0 until pts.size - 1) {
                    val p0 = pts[si]
                    val p1 = pts[si + 1]
                    val midT = (p0.t + p1.t) * 0.5f
                    val midSt = curveToDraw.evaluateSemitones(midT, 0f)
                    val mx = noteStartX + midT * noteWidthPx
                    val my = noteCenterY - midSt * rowPx
                    val r = 4.2.dp.toPx()
                    val diamond = Path().apply {
                        moveTo(mx, my - r)
                        lineTo(mx + r, my)
                        lineTo(mx, my + r)
                        lineTo(mx - r, my)
                        close()
                    }
                    drawPath(diamond, color = StudioObsidian.copy(alpha = 0.9f))
                    drawPath(diamond, color = StudioSoloAmber, style = Stroke(width = 1.4.dp.toPx()))
                }
                // Anchor PitchPoint handles
                pts.forEachIndexed { idx, pt ->
                    val hx = noteStartX + pt.t * noteWidthPx
                    val hy = noteCenterY - pt.semitones * rowPx
                    val isDraggingThis = idx == activeBendHandleIdx && bendDraftNoteId == note.id
                    val rad = if (isDraggingThis) 8.dp.toPx() else 6.2.dp.toPx()
                    drawCircle(
                        color = BendNeonAccent.copy(alpha = 0.35f),
                        radius = rad + 4.dp.toPx(),
                        center = Offset(hx, hy)
                    )
                    drawCircle(
                        color = if (isDraggingThis) StudioSoloAmber else Color.White,
                        radius = rad,
                        center = Offset(hx, hy)
                    )
                    drawCircle(
                        color = BendNeonAccent,
                        radius = rad,
                        center = Offset(hx, hy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        // Live Glowing Cymatics SKETCH Neon Ink Ribbon
        if (sketchTrailPoints.size >= 2) {
            val trailColor = if (sketchBrushMode == SketchBrushMode.SLIDE_LINE) BendNeonAccent else SketchNeonAccent
            val inkPath = Path().apply {
                moveTo(sketchTrailPoints[0].x, sketchTrailPoints[0].y)
                for (i in 1 until sketchTrailPoints.size) {
                    lineTo(sketchTrailPoints[i].x, sketchTrailPoints[i].y)
                }
            }
            val avgWidth = if (sketchTrailWidths.isNotEmpty()) sketchTrailWidths.average().toFloat() else 6f
            // Wide soft neon glow
            drawPath(
                path = inkPath,
                color = trailColor.copy(alpha = 0.28f),
                style = Stroke(width = (avgWidth * 2.4f).dp.toPx().coerceIn(10f, 28f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Mid saturated ribbon
            drawPath(
                path = inkPath,
                brush = Brush.horizontalGradient(listOf(StudioCyan, trailColor, StudioSoloAmber)),
                style = Stroke(width = avgWidth.dp.toPx().coerceIn(4f, 12f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Hot bright core
            drawPath(
                path = inkPath,
                color = Color.White.copy(alpha = 0.92f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val tip = sketchTrailPoints.last()
            drawCircle(color = trailColor.copy(alpha = 0.4f), radius = 12.dp.toPx(), center = tip)
            drawCircle(color = Color.White, radius = 4.5.dp.toPx(), center = tip)
        }

        // Live Press+Drag Note/Chord Creation Preview
        if (creatingPitches.isNotEmpty()) {
            val x = (createStartBeat * beatPx).toFloat() + 1.dp.toPx()
            val w = (createDurBeats * beatPx).toFloat() - 2.dp.toPx()
            creatingPitches.forEach { p ->
                val rowIdx = rows.indexOf(p)
                if (rowIdx >= 0) {
                    val y = rowIdx * rowPx + 1.5.dp.toPx()
                    val h = rowPx - 3.dp.toPx()
                    drawRoundRect(
                        color = StudioCyanBright.copy(alpha = 0.52f),
                        topLeft = Offset(x, y),
                        size = Size(w.coerceAtLeast(8f), h),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(x, y),
                        size = Size(w.coerceAtLeast(8f), h),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
            }
        }

        // Lasso Selection Rectangle
        lassoRect?.let { rect ->
            drawRect(
                color = StudioCyan.copy(alpha = 0.18f),
                topLeft = rect.topLeft,
                size = rect.size
            )
            drawRect(
                color = StudioCyanBright,
                topLeft = rect.topLeft,
                size = rect.size,
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                )
            )
        }

        // Local Clip Playhead Line (read strictly in draw phase for 60-120 FPS!)
        val localPlayhead = playheadBeatProvider() - clipStartBeat
        if (localPlayhead in 0.0..clipLengthBeats) {
            val phX = (localPlayhead * beatPx).toFloat()
            if (isDraggingPlayhead) {
                drawRect(
                    color = StudioCyan.copy(alpha = 0.16f),
                    topLeft = Offset(phX - 10.dp.toPx(), 0f),
                    size = Size(20.dp.toPx(), size.height)
                )
            }
            drawLine(
                color = if (isDraggingPlayhead) StudioCyanBright else StudioCyan,
                start = Offset(phX, 0f),
                end = Offset(phX, size.height),
                strokeWidth = if (isDraggingPlayhead) 3.dp.toPx() else 2.dp.toPx()
            )
        }
    }
}

@Composable
internal fun PianoRollRulerCanvas(
    clipStartBeat: Double,
    clipLengthBeats: Double,
    beatWidthDp: Dp,
    gridWidthDp: Dp,
    textMeasurer: TextMeasurer,
    playheadBeatProvider: () -> Double,
    onSeekToBeat: (Double) -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val beatPx = with(density) { beatWidthDp.toPx() }
    val currentClipStart by rememberUpdatedState(clipStartBeat)
    val currentClipLength by rememberUpdatedState(clipLengthBeats)
    val currentOnSeek by rememberUpdatedState(onSeekToBeat)
    var scrubbing by remember { mutableStateOf(false) }

    val barLabelStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = StudioTextSecondary
        )
    }

    fun seekAtX(x: Float) {
        val localBeat = (x / beatPx).toDouble().coerceIn(0.0, currentClipLength)
        currentOnSeek((currentClipStart + localBeat).coerceAtLeast(0.0))
    }

    Canvas(
        modifier = Modifier
            .width(gridWidthDp)
            .fillMaxHeight()
            .testTag("piano_roll_beat_ruler")
            .pointerInput(beatPx) {
                detectTapGestures { pos ->
                    haptic.tick()
                    seekAtX(pos.x)
                }
            }
            .pointerInput(beatPx) {
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        scrubbing = true
                        haptic.tick()
                        seekAtX(pos.x)
                    },
                    onDragEnd = { scrubbing = false },
                    onDragCancel = { scrubbing = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        seekAtX(change.position.x)
                    }
                )
            }
    ) {
        drawRect(color = StudioGraphite, topLeft = Offset.Zero, size = size)

        val totalBeatsInt = floor(clipLengthBeats).toInt()
        for (b in 0..totalBeatsInt) {
            val x = b * beatPx
            val absBeat = clipStartBeat + b
            val isBar = b % 4 == 0
            drawLine(
                color = if (isBar) StudioGridBarLine else StudioBorder.copy(alpha = 0.7f),
                start = Offset(x, if (isBar) 0f else size.height * 0.55f),
                end = Offset(x, size.height),
                strokeWidth = if (isBar) 1.2.dp.toPx() else 0.8.dp.toPx()
            )
            if (isBar) {
                val barNumber = floor(absBeat / 4.0).toInt() + 1
                drawText(
                    textMeasurer = textMeasurer,
                    text = "$barNumber",
                    topLeft = Offset(x + 4.dp.toPx(), 4.dp.toPx()),
                    style = barLabelStyle,
                    maxLines = 1
                )
            }
        }

        // Bottom divider
        drawLine(
            color = StudioBorder,
            start = Offset(0f, size.height - 0.5.dp.toPx()),
            end = Offset(size.width, size.height - 0.5.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )

        // Draggable Playhead Cap & Pointer
        val localPlayhead = playheadBeatProvider() - clipStartBeat
        if (localPlayhead in 0.0..clipLengthBeats) {
            val phX = (localPlayhead * beatPx).toFloat()
            val halfW = if (scrubbing) 8.dp.toPx() else 6.5.dp.toPx()
            val headColor = if (scrubbing) StudioCyanBright else StudioCyan
            val capPath = Path().apply {
                moveTo(phX - halfW, 2.dp.toPx())
                lineTo(phX + halfW, 2.dp.toPx())
                lineTo(phX + halfW, size.height * 0.52f)
                lineTo(phX, size.height - 1.dp.toPx())
                lineTo(phX - halfW, size.height * 0.52f)
                close()
            }
            drawPath(path = capPath, color = headColor)
        }
    }
}

@Composable
internal fun VelocityLaneCanvas(
    notes: List<MidiNoteEntity>,
    clipLengthBeats: Double,
    beatWidthDp: Dp,
    gridWidthDp: Dp,
    accentColor: Color,
    onSetVelocity: (MidiNoteEntity, Int) -> Unit
) {
    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.toPx() }

    val currentNotes by rememberUpdatedState(notes)
    val currentOnSetVelocity by rememberUpdatedState(onSetVelocity)

    fun findNearestNote(posX: Float): MidiNoteEntity? {
        val targetBeat = (posX / beatPx).toDouble()
        val nearest = currentNotes.minByOrNull { abs(it.startBeat - targetBeat) } ?: return null
        return if (abs(nearest.startBeat - targetBeat) < 0.45) nearest else null
    }

    fun applyVelocityToNote(note: MidiNoteEntity, posY: Float, height: Float) {
        if (height <= 0f) return
        val norm = (1f - (posY / height)).coerceIn(0.05f, 1f)
        val newVel = (norm * 127f).toInt().coerceIn(8, 127)
        currentOnSetVelocity(note, newVel)
    }

    Canvas(
        modifier = Modifier
            .width(gridWidthDp)
            .fillMaxHeight()
            .testTag("piano_roll_velocity_lane")
            .pointerInput(beatPx) {
                detectTapGestures { pos ->
                    findNearestNote(pos.x)?.let { note ->
                        applyVelocityToNote(note, pos.y, size.height.toFloat())
                    }
                }
            }
            .pointerInput(beatPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val targetNote = findNearestNote(down.position.x) ?: return@awaitEachGesture
                    val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    } ?: return@awaitEachGesture

                    applyVelocityToNote(targetNote, dragStart.position.y, size.height.toFloat())
                    drag(dragStart.id) { change ->
                        change.consume()
                        applyVelocityToNote(targetNote, change.position.y, size.height.toFloat())
                    }
                }
            }
    ) {
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = size.height * frac
            drawLine(StudioGridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.6.dp.toPx())
        }

        val totalBeatsInt = floor(clipLengthBeats).toInt()
        for (b in 0..totalBeatsInt) {
            val x = b * beatPx
            drawLine(
                color = if (b % 4 == 0) StudioGridBarLine else StudioGridLine,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 0.7.dp.toPx()
            )
        }

        notes.forEach { n ->
            val x = (n.startBeat * beatPx).toFloat() + 6.dp.toPx()
            val norm = (n.velocity / 127f).coerceIn(0.05f, 1f)
            val topY = size.height * (1f - norm)
            val barColor = when {
                n.velocity >= 110 -> StudioMuteRed
                n.velocity >= 85 -> StudioSoloAmber
                else -> accentColor
            }
            drawRoundRect(
                color = barColor.copy(alpha = 0.85f),
                topLeft = Offset(x - 3.dp.toPx(), topY),
                size = Size(6.dp.toPx(), (size.height - topY).coerceAtLeast(3f)),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
            drawCircle(
                color = Color.White,
                radius = 3.5.dp.toPx(),
                center = Offset(x, topY)
            )
        }
    }
}
