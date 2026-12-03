package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.viewmodel.MusicalScale
import com.example.viewmodel.NoteRepeatRate
import com.example.viewmodel.SideControlMode
import com.example.viewmodel.VelocityInputMode
import kotlin.math.floor

/**
 * Logic Pro Play Surfaces Side Controls Strip (Guide pp. 94-97):
 * Toggleable between Pitch Bend + Mod Wheels and Note Repeat (Rate + Gate), plus Velocity control.
 */
@Composable
fun PlaySurfaceSideControlsStrip(
    sideMode: SideControlMode,
    pitchBend: Float,
    modWheel: Float,
    noteRepeatRate: NoteRepeatRate,
    noteRepeatGate: Float,
    velocityMode: VelocityInputMode,
    fixedVelocity: Int,
    accentColor: Color,
    onSideModeChange: (SideControlMode) -> Unit,
    onPitchBendChange: (Float) -> Unit,
    onModWheelChange: (Float) -> Unit,
    onNoteRepeatRateChange: (NoteRepeatRate) -> Unit,
    onNoteRepeatGateChange: (Float) -> Unit,
    onVelocityModeChange: (VelocityInputMode) -> Unit,
    onFixedVelocityChange: (Int) -> Unit,
    spotEraseActive: Boolean = false,
    onToggleSpotErase: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(126.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioGraphite)
            .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
            .padding(6.dp)
            .testTag("play_surface_side_controls"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Mode switcher: Pitch/Mod vs Note Repeat
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            SideControlMode.entries.forEach { m ->
                val active = sideMode == m
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (active) StudioCyan.copy(alpha = 0.24f) else StudioObsidian)
                        .border(1.dp, if (active) StudioCyan else StudioBorder, RoundedCornerShape(5.dp))
                        .clickable { onSideModeChange(m) }
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (m == SideControlMode.PITCH_MOD) "P/M" else "RPT",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (active) StudioCyanBright else StudioTextSecondary
                    )
                }
            }
        }

        if (sideMode == SideControlMode.PITCH_MOD) {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Spring-return Pitch Bend Wheel
                VerticalWheelControl(
                    label = "PITCH",
                    normalizedValue = (pitchBend + 1f) / 2f,
                    accentColor = StudioCyan,
                    springReturnCenter = true,
                    onNormalizedChange = { n -> onPitchBendChange(n * 2f - 1f) },
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                // Mod Wheel (CC#1)
                VerticalWheelControl(
                    label = "MOD",
                    normalizedValue = modWheel,
                    accentColor = StudioLoopIndigo,
                    springReturnCenter = false,
                    onNormalizedChange = onModWheelChange,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
        } else {
            // Note Repeat Controls
            Column(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("RATE", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioLoopIndigo)
                NoteRepeatRate.entries.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        pair.forEach { rate ->
                            val active = noteRepeatRate == rate
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (active) StudioLoopIndigo.copy(alpha = 0.25f) else StudioObsidian)
                                    .border(1.dp, if (active) StudioLoopIndigo else StudioBorder, RoundedCornerShape(4.dp))
                                    .clickable { onNoteRepeatRateChange(rate) }
                                    .padding(vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(rate.label, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextPrimary)
                            }
                        }
                    }
                }
                Text("GATE ${(noteRepeatGate * 100).toInt()}%", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
                Slider(
                    value = noteRepeatGate,
                    onValueChange = onNoteRepeatGateChange,
                    valueRange = 0.15f..0.95f,
                    modifier = Modifier.height(22.dp),
                    colors = SliderDefaults.colors(thumbColor = StudioLoopIndigo, activeTrackColor = StudioLoopIndigo)
                )
                // Spot Erase toggle (Guide p. 113)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (spotEraseActive) Color(0xFFFF453A).copy(alpha = 0.28f) else StudioObsidian)
                        .border(1.dp, if (spotEraseActive) Color(0xFFFF453A) else StudioBorder, RoundedCornerShape(5.dp))
                        .clickable(onClick = onToggleSpotErase)
                        .padding(vertical = 4.dp)
                        .testTag("play_surface_spot_erase"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (spotEraseActive) "♪× ERASE ON" else "♪× Spot Erase",
                        style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                        color = if (spotEraseActive) Color(0xFFFF453A) else StudioTextSecondary
                    )
                }
            }
        }

        // Velocity Mode Mini Bar
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("VEL", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
                Text(
                    text = if (velocityMode == VelocityInputMode.FIXED) "$fixedVelocity" else velocityMode.label,
                    style = MonoReadoutSmall.copy(fontSize = 8.sp),
                    color = accentColor,
                    modifier = Modifier.clickable {
                        val all = VelocityInputMode.entries
                        onVelocityModeChange(all[(all.indexOf(velocityMode) + 1) % all.size])
                    }
                )
            }
            if (velocityMode == VelocityInputMode.FIXED) {
                Slider(
                    value = fixedVelocity.toFloat(),
                    onValueChange = { onFixedVelocityChange(it.toInt()) },
                    valueRange = 24f..127f,
                    modifier = Modifier.height(20.dp),
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                )
            }
        }
    }
}

@Composable
private fun VerticalWheelControl(
    label: String,
    normalizedValue: Float,
    accentColor: Color,
    springReturnCenter: Boolean,
    onNormalizedChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val curVal by rememberUpdatedState(normalizedValue)
    val curCb by rememberUpdatedState(onNormalizedChange)

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(StudioObsidian)
                .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                .pointerInput(springReturnCenter) {
                    var dragNorm = curVal
                    detectVerticalDragGestures(
                        onDragStart = { dragNorm = curVal },
                        onVerticalDrag = { _, dragAmount ->
                            dragNorm = (dragNorm - dragAmount / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            curCb(dragNorm)
                        },
                        onDragEnd = { if (springReturnCenter) curCb(0.5f) },
                        onDragCancel = { if (springReturnCenter) curCb(0.5f) }
                    )
                }
        ) {
            val cy = size.height * (1f - curVal.coerceIn(0f, 1f))
            if (springReturnCenter) {
                val midY = size.height / 2f
                drawLine(StudioBorder, Offset(4f, midY), Offset(size.width - 4f, midY), strokeWidth = 1.dp.toPx())
                val top = minOf(midY, cy)
                val h = kotlin.math.abs(cy - midY)
                drawRect(accentColor.copy(alpha = 0.35f), Offset(4f, top), Size(size.width - 8f, h))
            } else {
                drawRect(accentColor.copy(alpha = 0.35f), Offset(4f, cy), Size(size.width - 8f, size.height - cy))
            }
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(3.dp.toPx(), (cy - 7.dp.toPx()).coerceIn(2f, size.height - 14.dp.toPx())),
                size = Size(size.width - 6.dp.toPx(), 14.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
        }
        Text(label, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
    }
}

/**
 * Multi-Touch Fretboard Play Surface (Guide p. 100):
 * Supports Guitar, Bass, Ukulele, Drop D, custom string tunings, transpose, fretless mode,
 * and vertical string pitch bend.
 */
@Composable
fun MultiTouchFretboardSurface(
    openStringsMidi: List<Int>,
    transpose: Int,
    rootNote: Int,
    scale: MusicalScale,
    fretless: Boolean,
    accentColor: Color,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    onPitchBendChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val fretCount = 13 // Open (0) + 12 frets
    val activePointers = remember { mutableStateMapOf<PointerId, Pair<Int, Float>>() } // id -> (pitch, startY)
    val curStrings by rememberUpdatedState(openStringsMidi)
    val curTranspose by rememberUpdatedState(transpose)
    val curNoteOn by rememberUpdatedState(onNoteOn)
    val curNoteOff by rememberUpdatedState(onNoteOff)
    val curBend by rememberUpdatedState(onPitchBendChange)

    val labelPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(230, 235, 240, 250)
            textSize = 24f
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1A1614))
            .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
            .testTag("fretboard_surface")
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val strCount = curStrings.size.coerceAtLeast(1)
                        val rowH = size.height / strCount.toFloat()
                        val fretW = size.width / fretCount.toFloat()
                        val stillDown = HashSet<PointerId>()
                        var maxBend = 0f

                        for (change in event.changes) {
                            val id = change.id
                            if (change.pressed) {
                                stillDown.add(id)
                                val strIdx = floor(change.position.y / rowH).toInt().coerceIn(0, strCount - 1)
                                val fretIdx = floor(change.position.x / fretW).toInt().coerceIn(0, fretCount - 1)
                                val pitch = (curStrings[strIdx] + fretIdx + curTranspose).coerceIn(24, 96)
                                val prev = activePointers[id]
                                if (prev == null) {
                                    activePointers[id] = pitch to change.position.y
                                    curNoteOn(pitch, 108)
                                } else {
                                    if (prev.first != pitch && !fretless) {
                                        curNoteOff(prev.first)
                                        activePointers[id] = pitch to change.position.y
                                        curNoteOn(pitch, 106)
                                    } else {
                                        // Vertical string pitch bend
                                        val deltaY = prev.second - change.position.y
                                        val bend = (deltaY / (rowH * 1.4f)).coerceIn(-1f, 1f)
                                        if (kotlin.math.abs(bend) > kotlin.math.abs(maxBend)) maxBend = bend
                                    }
                                }
                                change.consume()
                            }
                        }

                        val released = activePointers.keys.filter { it !in stillDown }
                        released.forEach { id ->
                            activePointers.remove(id)?.let { (p, _) -> curNoteOff(p) }
                        }
                        curBend(if (activePointers.isEmpty()) 0f else maxBend)
                        if (stillDown.isEmpty()) break
                    }
                }
            }
    ) {
        val strCount = openStringsMidi.size.coerceAtLeast(1)
        val rowH = size.height / strCount.toFloat()
        val fretW = size.width / fretCount.toFloat()
        val activePitches = activePointers.values.map { it.first }.toSet()

        // Nut (open string column)
        drawRect(color = Color(0xFF2B241E), topLeft = Offset.Zero, size = Size(fretW, size.height))
        drawLine(Color(0xFFD6C7A9), Offset(fretW, 0f), Offset(fretW, size.height), strokeWidth = 4.dp.toPx())

        // Frets + inlay markers (3, 5, 7, 9, 12)
        for (f in 1 until fretCount) {
            val x = f * fretW
            drawLine(
                color = if (fretless) StudioBorder.copy(alpha = 0.25f) else Color(0xFF6B7280),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (fretless) 1f else 2.dp.toPx()
            )
            if (f in listOf(3, 5, 7, 9, 12)) {
                val cx = (f + 0.5f) * fretW
                if (f == 12) {
                    drawCircle(Color(0xFF3E3834), 6.dp.toPx(), Offset(cx, size.height * 0.32f))
                    drawCircle(Color(0xFF3E3834), 6.dp.toPx(), Offset(cx, size.height * 0.68f))
                } else {
                    drawCircle(Color(0xFF3E3834), 6.dp.toPx(), Offset(cx, size.height * 0.5f))
                }
            }
        }

        // Strings & Scale Dots
        for (s in 0 until strCount) {
            val y = (s + 0.5f) * rowH
            val thickness = (1.5f + s * 0.55f).dp.toPx()
            drawLine(Color(0xFFC2B59B), Offset(0f, y), Offset(size.width, y), strokeWidth = thickness)

            for (f in 0 until fretCount) {
                val pitch = openStringsMidi[s] + f + transpose
                val rel = (((pitch - rootNote) % 12) + 12) % 12
                val inScale = scale == MusicalScale.CHROMATIC || rel in scale.intervals
                val isActive = pitch in activePitches
                val cx = (f + 0.5f) * fretW
                if (isActive || (inScale && (f == 0 || rel == 0 || scale != MusicalScale.CHROMATIC))) {
                    drawCircle(
                        color = when {
                            isActive -> accentColor
                            rel == 0 -> StudioCyan.copy(alpha = 0.7f)
                            else -> StudioPanelHigh.copy(alpha = 0.85f)
                        },
                        radius = if (isActive) 13.dp.toPx() else 9.dp.toPx(),
                        center = Offset(cx, y)
                    )
                    if (isActive || f == 0 || rel == 0) {
                        val noteName = MUSICAL_KEY_ROOTS[((pitch % 12) + 12) % 12]
                        drawContext.canvas.nativeCanvas.drawText(noteName, cx, y + 8f, labelPaint)
                    }
                }
            }
        }
    }
}

/**
 * Strummable Guitar Strips Play Surface (Guide p. 102):
 * Swipe vertically across any chord column to strum individual guitar strings in sequence.
 */
@Composable
fun GuitarStripsSurface(
    rootNote: Int,
    accentColor: Color,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    onStrumChord: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val chords = remember(rootNote) {
        val base = 48 + rootNote
        listOf(
            "${MUSICAL_KEY_ROOTS[rootNote]}m" to listOf(base - 12, base - 5, base, base + 3, base + 7, base + 12),
            "${MUSICAL_KEY_ROOTS[(rootNote + 3) % 12]}" to listOf(base - 9, base - 2, base + 3, base + 7, base + 10, base + 15),
            "${MUSICAL_KEY_ROOTS[(rootNote + 5) % 12]}m" to listOf(base - 7, base, base + 5, base + 8, base + 12, base + 17),
            "${MUSICAL_KEY_ROOTS[(rootNote + 7) % 12]}m" to listOf(base - 5, base + 2, base + 7, base + 10, base + 14, base + 19),
            "${MUSICAL_KEY_ROOTS[(rootNote + 8) % 12]}maj7" to listOf(base - 4, base + 3, base + 8, base + 12, base + 15, base + 19),
            "${MUSICAL_KEY_ROOTS[(rootNote + 10) % 12]}" to listOf(base - 2, base + 5, base + 10, base + 14, base + 17, base + 22)
        )
    }

    Row(
        modifier = modifier.fillMaxSize().testTag("guitar_strips_surface"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        chords.forEach { (label, strings) ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioPanel)
                    .border(1.dp, StudioBorder, RoundedCornerShape(8.dp)),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header tap strums full chord
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(accentColor.copy(alpha = 0.22f))
                        .clickable { onStrumChord(strings) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                }

                // 6 interactive strum strings
                var lastStrIdx = remember(label) { -1 }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(strings) {
                            awaitEachGesture {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val down = ev.changes.firstOrNull { it.pressed }
                                    if (down != null) {
                                        val sIdx = floor((down.position.y / size.height.coerceAtLeast(1)) * strings.size)
                                            .toInt().coerceIn(0, strings.lastIndex)
                                        if (sIdx != lastStrIdx) {
                                            if (lastStrIdx in strings.indices) onNoteOff(strings[lastStrIdx])
                                            lastStrIdx = sIdx
                                            onNoteOn(strings[sIdx], 102)
                                        }
                                        down.consume()
                                    } else {
                                        if (lastStrIdx in strings.indices) onNoteOff(strings[lastStrIdx])
                                        lastStrIdx = -1
                                        break
                                    }
                                }
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        strings.forEachIndexed { idx, _ ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((1.5 + (5 - idx) * 0.35).dp)
                                    .background(if (idx == 0) StudioPlayGreen.copy(alpha = 0.7f) else Color(0xFFD6C7A9).copy(alpha = 0.75f))
                            )
                        }
                    }
                }
            }
        }
    }
}
