package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ClipWithNotes
import com.example.data.FreezeMode
import com.example.data.MidiClipEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioGridBarLine
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.TracksFunctionMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

@Composable
internal fun TimelineMeasureRuler(
    totalBeats: Int,
    beatsPerBar: Int,
    projectEndBars: Int,
    beatWidthDp: Dp,
    timelineWidthDp: Dp,
    playheadBeatProvider: () -> Double,
    loopStartBeat: Double,
    loopEndBeat: Double,
    isLoopEnabled: Boolean,
    horizontalScroll: ScrollState,
    textMeasurer: TextMeasurer,
    onSeekToBeat: (Double) -> Unit,
    onUpdateLoopRange: (Double, Double) -> Unit,
    onUpdateProjectEndBars: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.toPx() }
    val labelStyle = remember { TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = StudioTextSecondary) }

    val currentLoopStart by rememberUpdatedState(loopStartBeat)
    val currentLoopEnd by rememberUpdatedState(loopEndBeat)
    val currentProjectEndBeat by rememberUpdatedState((projectEndBars * beatsPerBar).toDouble())
    val currentOnSeek by rememberUpdatedState(onSeekToBeat)
    val currentOnUpdateLoop by rememberUpdatedState(onUpdateLoopRange)
    val currentOnUpdateEnd by rememberUpdatedState(onUpdateProjectEndBars)

    Box(modifier = modifier.horizontalScroll(horizontalScroll).background(StudioGraphite)) {
        Canvas(
            modifier = Modifier
                .width(timelineWidthDp)
                .fillMaxHeight()
                .pointerInput(beatPx) {
                    detectTapGestures { offset -> currentOnSeek((offset.x / beatPx).toDouble().coerceAtLeast(0.0)) }
                }
                .pointerInput(beatPx) {
                    var dragMode = 0 // 0=playhead, 1=loopStart, 2=loopEnd, 3=projectEnd
                    var startL = 0.0
                    var startR = 16.0
                    detectDragGestures(
                        onDragStart = { pos ->
                            val xBeat = (pos.x / beatPx).toDouble()
                            startL = currentLoopStart
                            startR = currentLoopEnd
                            dragMode = when {
                                abs(xBeat - currentProjectEndBeat) < 1.0 -> 3
                                pos.y < size.height * 0.44f && abs(xBeat - startL) < 0.85 -> 1
                                pos.y < size.height * 0.44f && abs(xBeat - startR) < 0.85 -> 2
                                else -> 0
                            }
                            if (dragMode == 0) currentOnSeek(xBeat)
                        },
                        onDrag = { change, _ ->
                            val xBeat = (change.position.x / beatPx).toDouble().coerceAtLeast(0.0)
                            when (dragMode) {
                                0 -> currentOnSeek(xBeat)
                                1 -> currentOnUpdateLoop(round(xBeat).coerceIn(0.0, startR - 2.0), startR)
                                2 -> currentOnUpdateLoop(startL, round(xBeat).coerceAtLeast(startL + 2.0))
                                3 -> currentOnUpdateEnd(round(xBeat / beatsPerBar).toInt().coerceIn(8, 128))
                            }
                        }
                    )
                }
        ) {
            val loopX1 = (loopStartBeat * beatPx).toFloat()
            val loopX2 = (loopEndBeat * beatPx).toFloat()
            val loopW = (loopX2 - loopX1).coerceAtLeast(4f)
            val cycleH = size.height * 0.36f
            val loopColor = if (isLoopEnabled) StudioLoopIndigo else StudioTextMuted.copy(alpha = 0.4f)
            drawRect(loopColor.copy(alpha = 0.28f), Offset(loopX1, 0f), Size(loopW, cycleH))
            drawLine(loopColor, Offset(loopX1, cycleH), Offset(loopX2, cycleH), strokeWidth = 2.dp.toPx())
            drawRect(loopColor, Offset(loopX1, 0f), Size(6.dp.toPx(), cycleH))
            drawRect(loopColor, Offset(loopX2 - 6.dp.toPx(), 0f), Size(6.dp.toPx(), cycleH))

            for (beat in 0..totalBeats) {
                val x = beat * beatPx
                val isBar = beat % beatsPerBar == 0
                drawLine(
                    color = if (isBar) StudioGridBarLine else StudioGridLine,
                    start = Offset(x, if (isBar) size.height * 0.38f else size.height * 0.68f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isBar) 1.2.dp.toPx() else 0.7.dp.toPx()
                )
                if (isBar && beat < totalBeats) {
                    drawText(textMeasurer, "${(beat / beatsPerBar) + 1}", Offset(x + 4.dp.toPx(), size.height * 0.40f), labelStyle)
                }
            }

            // Draggable Project End Marker (Guide p. 38)
            val endX = (projectEndBars * beatsPerBar * beatPx)
            drawLine(StudioRecordCrimson, Offset(endX, 0f), Offset(endX, size.height), strokeWidth = 2.dp.toPx())
            val endFlag = Path().apply {
                moveTo(endX - 8.dp.toPx(), 0f)
                lineTo(endX, 0f)
                lineTo(endX, 12.dp.toPx())
                lineTo(endX - 8.dp.toPx(), 6.dp.toPx())
                close()
            }
            drawPath(endFlag, color = StudioRecordCrimson)

            drawLine(StudioBorder, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1.dp.toPx())

            val phX = (playheadBeatProvider() * beatPx).toFloat()
            val tri = Path().apply {
                moveTo(phX - 6.dp.toPx(), size.height - 10.dp.toPx())
                lineTo(phX + 6.dp.toPx(), size.height - 10.dp.toPx())
                lineTo(phX, size.height)
                close()
            }
            drawPath(tri, color = StudioCyan)
        }
    }
}

@Composable
internal fun TimelineLanesCanvas(
    tracks: List<TrackWithDetails>,
    totalBeats: Int,
    beatsPerBar: Int,
    projectEndBars: Int,
    beatWidthDp: Dp,
    timelineWidthDp: Dp,
    playheadBeatProvider: () -> Double,
    loopStartBeat: Double,
    loopEndBeat: Double,
    isLoopEnabled: Boolean,
    selectedClipId: Long?,
    functionMode: TracksFunctionMode,
    isCopyModifierActive: Boolean,
    showOutputTrack: Boolean,
    textMeasurer: TextMeasurer,
    onSelectClip: (Long, Long) -> Unit,
    onOpenClipInPianoRoll: (Long, Long) -> Unit,
    onCreateClip: (Long, Double) -> Unit,
    onMoveClip: (MidiClipEntity, Double) -> Unit,
    onResizeClip: (MidiClipEntity, Double) -> Unit,
    onSplitClipAtBeat: (MidiClipEntity, Double) -> Unit,
    rowHeightDp: Dp = ARRANGER_TRACK_ROW_HEIGHT,
    selectedClipIds: Set<Long> = emptySet(),
    waveformProvider: (String) -> FloatArray? = { null },
    onLongPressClip: (Long, MidiClipEntity, Offset) -> Unit = { _, _, _ -> },
    onRadialDragSectorChange: (RadialClipAction?) -> Unit = {},
    onRadialDragRelease: (RadialClipAction?) -> Unit = {},
    onLongPressEmptyTrack: (Long, Double) -> Unit = { _, _ -> },
    onLongPressEmptyArea: () -> Unit = {}
) {
    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.toPx() }
    val rowPx = with(density) { rowHeightDp.toPx() }
    val radialDeadzonePx = with(density) { 36.dp.toPx() }
    val extraRows = if (showOutputTrack) 1 else 0
    val totalHeightDp = rowHeightDp * (tracks.size + extraRows) + 180.dp

    var draggingClip by remember { mutableStateOf<MidiClipEntity?>(null) }
    var dragPreviewStart by remember { mutableDoubleStateOf(0.0) }
    var dragPreviewLength by remember { mutableDoubleStateOf(4.0) }

    val clipTitleStyle = remember { TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White) }

    val currentTracks by rememberUpdatedState(tracks)
    val currentSelectedClipId by rememberUpdatedState(selectedClipId)
    val currentSelectedClipIds by rememberUpdatedState(selectedClipIds)
    val currentFunctionMode by rememberUpdatedState(functionMode)
    val currentOnSelectClip by rememberUpdatedState(onSelectClip)
    val currentOnOpenClip by rememberUpdatedState(onOpenClipInPianoRoll)
    val currentOnCreateClip by rememberUpdatedState(onCreateClip)
    val currentOnMoveClip by rememberUpdatedState(onMoveClip)
    val currentOnResizeClip by rememberUpdatedState(onResizeClip)
    val currentOnSplitClip by rememberUpdatedState(onSplitClipAtBeat)
    val currentOnLongPressClip by rememberUpdatedState(onLongPressClip)
    val currentOnRadialDragSectorChange by rememberUpdatedState(onRadialDragSectorChange)
    val currentOnRadialDragRelease by rememberUpdatedState(onRadialDragRelease)
    val currentOnLongPressEmpty by rememberUpdatedState(onLongPressEmptyTrack)
    val currentOnLongPressEmptyArea by rememberUpdatedState(onLongPressEmptyArea)

    fun findHitClip(trackList: List<TrackWithDetails>, offset: Offset): Pair<TrackWithDetails, ClipWithNotes>? {
        val rowIdx = (offset.y / rowPx).toInt()
        if (rowIdx !in trackList.indices) return null
        val track = trackList[rowIdx]
        val beat = (offset.x / beatPx).toDouble()
        val hit = track.clips.firstOrNull {
            val endB = it.clip.effectiveEndBeat
            beat >= it.clip.startBeat && beat <= endB
        }
        return hit?.let { track to it }
    }

    Canvas(
        modifier = Modifier
            .width(timelineWidthDp)
            .height(totalHeightDp)
            .testTag("arranger_timeline_canvas")
            .pointerInput(beatPx, rowPx) {
                detectTapGestures(
                    onTap = { pos ->
                        val hit = findHitClip(currentTracks, pos)
                        if (hit != null) {
                            val clip = hit.second.clip
                            if (currentFunctionMode == TracksFunctionMode.SPLIT && !hit.first.track.isFrozen) {
                                val beat = round((pos.x / beatPx).toDouble() * 2.0) / 2.0
                                currentOnSplitClip(clip, beat)
                            } else {
                                currentOnSelectClip(hit.first.track.id, clip.id)
                            }
                        }
                    },
                    onDoubleTap = { pos ->
                        val hit = findHitClip(currentTracks, pos)
                        if (hit != null) {
                            currentOnOpenClip(hit.first.track.id, hit.second.clip.id)
                        } else {
                            val rowIdx = (pos.y / rowPx).toInt()
                            if (rowIdx in currentTracks.indices) {
                                currentOnCreateClip(currentTracks[rowIdx].track.id, floor((pos.x / beatPx).toDouble()))
                            }
                        }
                    },
                    onLongPress = { pos ->
                        val hit = findHitClip(currentTracks, pos)
                        if (hit == null) {
                            val rowIdx = (pos.y / rowPx).toInt()
                            if (rowIdx in currentTracks.indices) {
                                currentOnLongPressEmpty(currentTracks[rowIdx].track.id, floor((pos.x / beatPx).toDouble()).coerceAtLeast(0.0))
                            } else {
                                currentOnLongPressEmptyArea()
                            }
                        }
                    }
                )
            }
            // Bitwig-style Long-Press + Drag-to-Sector Radial Menu on clips (100% scroll-safe!)
            .pointerInput(beatPx, rowPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val hit = findHitClip(currentTracks, down.position) ?: return@awaitEachGesture
                    val touchSlop = viewConfiguration.touchSlop
                    var longPressed = false
                    var movedOrReleased = false
                    try {
                        withTimeout(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed || ev.changes.count { it.pressed } > 1) {
                                    movedOrReleased = true
                                    break
                                }
                                val d = ch.position - down.position
                                if (kotlin.math.hypot(d.x, d.y) > touchSlop) {
                                    movedOrReleased = true
                                    break
                                }
                            }
                        }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        longPressed = true
                    }

                    if (!longPressed || movedOrReleased) return@awaitEachGesture

                    currentOnSelectClip(hit.first.track.id, hit.second.clip.id)
                    currentOnLongPressClip(hit.first.track.id, hit.second.clip, down.position)

                    var lastSector: RadialClipAction? = null
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            ch.consume()
                            currentOnRadialDragRelease(lastSector)
                            break
                        }
                        if (ch.positionChange() != Offset.Zero) {
                            ch.consume()
                        }
                        val delta = ch.position - down.position
                        val sector = hitTestRadialSector(delta, radialDeadzonePx, radialActionsForClip(hit.second.clip))
                        if (sector != lastSector) {
                            lastSector = sector
                            currentOnRadialDragSectorChange(sector)
                        }
                    }
                }
            }
            .pointerInput(beatPx, rowPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val hit = findHitClip(currentTracks, down.position)
                    val clip = hit?.second?.clip
                    if (clip == null || hit.first.track.isFrozen) return@awaitEachGesture
                    val allowDirect = currentFunctionMode == TracksFunctionMode.TRIM ||
                        currentFunctionMode == TracksFunctionMode.LOOP ||
                        currentFunctionMode == TracksFunctionMode.STRETCH
                    if (!allowDirect && clip.id != currentSelectedClipId && clip.id !in currentSelectedClipIds) return@awaitEachGesture

                    val clipRightPx = ((clip.startBeat + clip.lengthBeats) * beatPx).toFloat()
                    val resizing = allowDirect || abs(down.position.x - clipRightPx) < 24.dp.toPx()
                    val initialOffsetBeats = (down.position.x / beatPx).toDouble() - clip.startBeat

                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    draggingClip = clip
                    dragPreviewStart = clip.startBeat
                    dragPreviewLength = clip.lengthBeats

                    fun updatePreview(posX: Float) {
                        val cursorBeat = (posX / beatPx).toDouble()
                        if (resizing) {
                            dragPreviewLength = round((cursorBeat - clip.startBeat).coerceAtLeast(0.5) * 2.0) / 2.0
                        } else {
                            dragPreviewStart = round((cursorBeat - initialOffsetBeats).coerceAtLeast(0.0) * 4.0) / 4.0
                        }
                    }

                    updatePreview(dragStart.position.x)
                    val completed = drag(dragStart.id) { change -> change.consume(); updatePreview(change.position.x) }
                    if (completed) {
                        if (resizing) currentOnResizeClip(clip, dragPreviewLength) else currentOnMoveClip(clip, dragPreviewStart)
                    }
                    draggingClip = null
                }
            }
    ) {
        val totalBars = totalBeats / beatsPerBar
        for (bar in 0 until totalBars) {
            val x = bar * beatsPerBar * beatPx
            val w = beatsPerBar * beatPx
            if (bar % 2 == 1) drawRect(Color(0xFF111620), Offset(x, 0f), Size(w, size.height))
        }

        // Shade beyond Project End Marker
        val endX = projectEndBars * beatsPerBar * beatPx
        if (endX < size.width) {
            drawRect(Color.Black.copy(alpha = 0.35f), Offset(endX, 0f), Size(size.width - endX, size.height))
        }

        if (isLoopEnabled) {
            val lx1 = (loopStartBeat * beatPx).toFloat()
            val lx2 = (loopEndBeat * beatPx).toFloat()
            drawRect(StudioLoopIndigo.copy(alpha = 0.05f), Offset(lx1, 0f), Size((lx2 - lx1).coerceAtLeast(2f), size.height))
        }

        for (beat in 0..totalBeats) {
            val x = beat * beatPx
            val isBar = beat % beatsPerBar == 0
            drawLine(if (isBar) StudioGridBarLine else StudioGridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = if (isBar) 1.dp.toPx() else 0.5.dp.toPx())
        }

        tracks.forEachIndexed { rowIdx, trackDetails ->
            val topY = rowIdx * rowPx
            val tr = trackDetails.track
            val baseTrackColor = if (!tr.isEnabled) StudioTextMuted else trackColorForIndex(tr.colorIndex)

            if (tr.isFrozen) {
                val ice = if (tr.freezeModeEnum == FreezeMode.SOURCE_ONLY) StudioPlayGreen else StudioCyan
                drawRect(ice.copy(alpha = 0.06f), Offset(0f, topY), Size(size.width, rowPx))
            }

            drawLine(StudioBorder, Offset(0f, topY + rowPx), Offset(size.width, topY + rowPx), strokeWidth = 0.8.dp.toPx())

            trackDetails.clips.forEach { clipWithNotes ->
                val clip = clipWithNotes.clip
                val isDragged = draggingClip?.id == clip.id
                val startB = if (isDragged) dragPreviewStart else clip.startBeat
                val baseLenB = if (isDragged) dragPreviewLength else clip.lengthBeats
                val effectiveLenB = if (clip.isLooped && !isDragged) {
                    (clip.effectiveEndBeat - startB).coerceAtLeast(baseLenB)
                } else baseLenB
                val isSelected = clip.id == selectedClipId || clip.id in selectedClipIds
                val regionColor = if (tr.isFrozen) StudioCyan else (clip.colorIndex?.let { trackColorForIndex(it) } ?: baseTrackColor)
                val muteAlpha = if (clip.isMuted) 0.42f else 1f

                val x = (startB * beatPx).toFloat() + 1.dp.toPx()
                val w = (effectiveLenB * beatPx).toFloat() - 2.dp.toPx()
                val y = topY + 4.dp.toPx()
                val h = rowPx - 8.dp.toPx()
                val headerH = 18.dp.toPx()

                drawRoundRect(regionColor.copy(alpha = (if (isSelected) 0.28f else 0.18f) * muteAlpha), Offset(x, y), Size(w.coerceAtLeast(8f), h), CornerRadius(6.dp.toPx()))
                drawRoundRect(regionColor.copy(alpha = (if (isSelected) 0.92f else 0.72f) * muteAlpha), Offset(x, y), Size(w.coerceAtLeast(8f), headerH), CornerRadius(5.dp.toPx()))

                val titleOffsetX = x + 5.dp.toPx()
                if (w > 28.dp.toPx()) {
                    val prefix = buildString {
                        if (isDragged && isCopyModifierActive) append("+ ")
                        if (tr.isFrozen) append("❄ ")
                        if (clip.isMuted) append("🔇 ")
                        if (clip.isPositionLocked) append("🔒 ")
                        if (clip.isLooped) append("↻ ")
                        if (clip.hasVocalPitchEdits) append("♪ ")
                    }
                    drawText(textMeasurer, (prefix + clip.name).take(22), Offset(titleOffsetX, y + 2.dp.toPx()), clipTitleStyle, maxLines = 1)
                }

                val bodyTop = y + headerH + 3.dp.toPx()
                val bodyH = (h - headerH - 6.dp.toPx()).coerceAtLeast(6f)
                val baseW = (baseLenB * beatPx).toFloat()

                // Audio waveform rendering OR MIDI note bars (automatically uses frozenAudioPath or tunedAudioPath when present)
                val audioPath = if (tr.isFrozen && !tr.frozenAudioPath.isNullOrBlank()) {
                    tr.frozenAudioPath
                } else {
                    clip.effectiveAudioFilePath
                }
                if (audioPath != null && w > 12f) {
                    val peaks = waveformProvider(audioPath)
                    if (peaks != null && peaks.isNotEmpty()) {
                        val centerY = bodyTop + bodyH * 0.5f
                        val barCount = ((baseW / 3.dp.toPx()).toInt()).coerceIn(8, peaks.size)
                        val stepX = baseW / barCount.toFloat()
                        for (i in 0 until barCount) {
                            val peakIdx = ((i.toFloat() / barCount) * peaks.size).toInt().coerceIn(0, peaks.lastIndex)
                            val amp = (peaks[peakIdx] * 0.92f).coerceIn(0.05f, 1f)
                            val halfH = amp * bodyH * 0.48f
                            val bx = x + i * stepX
                            drawLine(
                                color = regionColor.copy(alpha = 0.92f * muteAlpha),
                                start = Offset(bx, centerY - halfH),
                                end = Offset(bx, centerY + halfH),
                                strokeWidth = (stepX * 0.72f).coerceAtLeast(1.5f)
                            )
                        }
                    } else {
                        val centerY = bodyTop + bodyH * 0.5f
                        drawLine(regionColor.copy(alpha = 0.6f * muteAlpha), Offset(x + 4f, centerY), Offset(x + w - 4f, centerY), strokeWidth = 1.5.dp.toPx())
                    }
                } else {
                    val notes = clipWithNotes.notes
                    if (notes.isNotEmpty() && w > 12f) {
                        val minPitch = (notes.minOf { it.pitch } - 2).coerceAtLeast(24)
                        val maxPitch = (notes.maxOf { it.pitch } + 2).coerceAtLeast(minPitch + 12)
                        val pitchSpan = (maxPitch - minPitch).coerceAtLeast(1)
                        notes.forEach { n ->
                            if (n.startBeat < baseLenB) {
                                val nx = x + (n.startBeat * beatPx).toFloat()
                                val nw = ((n.durationBeats.coerceAtMost(baseLenB - n.startBeat)) * beatPx).toFloat().coerceAtLeast(3f)
                                val ny = bodyTop + (1f - ((n.pitch - minPitch).toFloat() / pitchSpan)) * (bodyH - 3.dp.toPx())
                                drawRoundRect(regionColor.copy(alpha = 0.95f * muteAlpha), Offset(nx, ny), Size(nw, 3.dp.toPx()), CornerRadius(1.dp.toPx()))
                            }
                        }
                    }
                }

                // Loop repetition dividers (Guide p. 139)
                if (clip.isLooped && baseLenB > 0.25 && effectiveLenB > baseLenB) {
                    var rep = baseLenB
                    while (rep < effectiveLenB - 0.05) {
                        val rx = x + (rep * beatPx).toFloat()
                        drawLine(Color.White.copy(alpha = 0.45f), Offset(rx, y + headerH), Offset(rx, y + h), strokeWidth = 1.dp.toPx())
                        rep += baseLenB
                    }
                }

                // Fade In / Fade Out visual triangles (Guide pp. 173-175)
                if (clip.fadeInMs > 5f) {
                    val fadeW = ((clip.fadeInMs / 1000f) * beatPx * 2f).coerceIn(8f, w * 0.45f)
                    val fadePath = Path().apply {
                        moveTo(x, y + headerH)
                        lineTo(x + fadeW, y + headerH)
                        lineTo(x, y + h)
                        close()
                    }
                    drawPath(fadePath, Color.Black.copy(alpha = 0.42f))
                    drawLine(Color.White.copy(alpha = 0.75f), Offset(x, y + h), Offset(x + fadeW, y + headerH), strokeWidth = 1.2.dp.toPx())
                }
                if (clip.fadeOutMs > 5f) {
                    val fadeW = ((clip.fadeOutMs / 1000f) * beatPx * 2f).coerceIn(8f, w * 0.45f)
                    val fadePath = Path().apply {
                        moveTo(x + w, y + headerH)
                        lineTo(x + w - fadeW, y + headerH)
                        lineTo(x + w, y + h)
                        close()
                    }
                    drawPath(fadePath, Color.Black.copy(alpha = 0.42f))
                    drawLine(Color.White.copy(alpha = 0.75f), Offset(x + w - fadeW, y + headerH), Offset(x + w, y + h), strokeWidth = 1.2.dp.toPx())
                }

                drawRoundRect(
                    color = if (isSelected) Color.White else regionColor.copy(alpha = 0.75f * muteAlpha),
                    topLeft = Offset(x, y),
                    size = Size(w.coerceAtLeast(8f), h),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(width = if (isSelected) 1.6.dp.toPx() else 0.9.dp.toPx())
                )
            }
        }

        // Optional Output Track lane
        if (showOutputTrack) {
            val outY = tracks.size * rowPx
            drawRect(StudioCyan.copy(alpha = 0.06f), Offset(0f, outY), Size(size.width, rowPx))
            drawLine(StudioCyan.copy(alpha = 0.5f), Offset(0f, outY), Offset(size.width, outY), strokeWidth = 1.dp.toPx())
            drawLine(StudioCyan.copy(alpha = 0.5f), Offset(0f, outY + rowPx), Offset(size.width, outY + rowPx), strokeWidth = 1.dp.toPx())
        }

        // Project End vertical marker line
        drawLine(StudioRecordCrimson.copy(alpha = 0.8f), Offset(endX, 0f), Offset(endX, size.height), strokeWidth = 1.5.dp.toPx())

        // Playhead Line (read strictly in draw phase for 60-120 FPS!)
        val phX = (playheadBeatProvider() * beatPx).toFloat()
        drawLine(StudioCyan, Offset(phX, 0f), Offset(phX, size.height), strokeWidth = 2.dp.toPx())
    }
}
