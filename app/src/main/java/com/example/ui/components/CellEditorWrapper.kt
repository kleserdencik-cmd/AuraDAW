package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LiveLoopCellEntity
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

/**
 * Logic Pro for iPad Cell Editor Wrapper (Guide pp. 206-210):
 * - Header bar identifying Live Loops Cell Editor with Preview Play/Stop, Automation toggle, & Close back to Region Editor
 * - Graphical Start / Loop Start / Loop End / End markers bar (tap or drag markers to adjust cell offsets)
 * - Optional Cell Automation curve editor strip
 * - Inner editor content (Audio / Piano Roll / Session Player / Step Sequencer)
 */
@Composable
fun CellEditorWrapper(
    cell: LiveLoopCellEntity,
    isCellPlaying: Boolean,
    automationView: Boolean,
    automationParam: String,
    onToggleCellPlay: () -> Unit,
    onToggleAutomationView: () -> Unit,
    onUpdateCell: (LiveLoopCellEntity) -> Unit,
    onExitCellEditor: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("cell_editor_wrapper")
    ) {
        // Cell Editor Top Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StudioPanel)
                .border(0.5.dp, StudioBorder)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.GridView, contentDescription = null, tint = StudioPlayGreen, modifier = Modifier.size(16.dp))
            Text(
                "Cell Editor • ${cell.name} (${cell.regionTypeEnum.label})",
                color = StudioTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Audition/Trigger cell
            EditorIconChip(
                icon = if (isCellPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                label = if (isCellPlaying) "Stop Cell" else "Preview Cell",
                selected = isCellPlaying,
                activeColor = StudioPlayGreen,
                onClick = onToggleCellPlay,
                testTag = "cell_editor_preview_btn"
            )

            // Cell Automation View toggle
            EditorChipButton(
                label = if (automationView) "Cell Auto: $automationParam" else "Cell Auto",
                selected = automationView,
                activeColor = StudioSoloAmber,
                onClick = onToggleAutomationView,
                testTag = "cell_editor_auto_btn"
            )

            Spacer(Modifier.weight(1f))

            Text(
                "Start: ${"%.1f".format(cell.startOffsetBeats)} | Loop: ${"%.1f".format(cell.loopStartBeats)}..${"%.1f".format(cell.loopStartBeats + cell.loopLengthBeats)} / ${"%.1f".format(cell.cellLengthBeats)}b",
                color = StudioTextSecondary,
                fontSize = 10.sp
            )

            IconButton(onClick = onExitCellEditor, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close Cell Editor", tint = StudioTextSecondary, modifier = Modifier.size(15.dp))
            }
        }

        // Graphical Start / Loop Start / Loop End / End Marker Bar (Guide p. 208)
        CellMarkerTimelineBar(
            cell = cell,
            onUpdateCell = onUpdateCell,
            onDoubleTapPlay = onToggleCellPlay
        )

        // Optional Cell Automation Strip (Guide p. 209)
        if (automationView) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(StudioGraphite)
                    .border(0.5.dp, StudioBorder)
                    .pointerInput(cell) {
                        detectTapGestures { pos ->
                            val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (1f - pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onUpdateCell(cell.copy(cellAutomationJson = appendAutomationPoint(cell.cellAutomationJson, nx, ny)))
                        }
                    }
            ) {
                val pts = parseAutomationPoints(cell.cellAutomationJson)
                val path = Path()
                pts.forEachIndexed { idx, (nx, ny) ->
                    val px = nx * size.width
                    val py = 8f + (1f - ny) * (size.height - 16f)
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    drawCircle(StudioSoloAmber, radius = 4.5f, center = Offset(px, py))
                }
                drawPath(path, StudioSoloAmber, style = Stroke(width = 2f))
            }
        }

        // Inner Editor
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun CellMarkerTimelineBar(
    cell: LiveLoopCellEntity,
    onUpdateCell: (LiveLoopCellEntity) -> Unit,
    onDoubleTapPlay: () -> Unit
) {
    val totalLen = cell.cellLengthBeats.coerceAtLeast(1.0)
    var activeHandle by remember { mutableStateOf<String?>(null) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .background(StudioPanelHigh)
            .border(0.5.dp, StudioBorder)
            .pointerInput(cell) {
                detectTapGestures(onDoubleTap = { onDoubleTapPlay() })
            }
            .pointerInput(cell) {
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        val frac = (pos.x / size.width.coerceAtLeast(1)).toDouble()
                        val beat = frac * totalLen
                        val dStart = kotlin.math.abs(beat - cell.startOffsetBeats)
                        val dLoopS = kotlin.math.abs(beat - cell.loopStartBeats)
                        val dLoopE = kotlin.math.abs(beat - (cell.loopStartBeats + cell.loopLengthBeats))
                        activeHandle = when {
                            dLoopE <= dStart && dLoopE <= dLoopS -> "LOOP_END"
                            dLoopS <= dStart -> "LOOP_START"
                            else -> "START"
                        }
                    },
                    onDragEnd = { activeHandle = null },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val deltaBeats = (dragAmount / size.width.coerceAtLeast(1)) * totalLen
                        when (activeHandle) {
                            "START" -> {
                                val next = (cell.startOffsetBeats + deltaBeats).coerceIn(0.0, (totalLen - 0.5).coerceAtLeast(0.0))
                                onUpdateCell(cell.copy(startOffsetBeats = next))
                            }
                            "LOOP_START" -> {
                                val nextS = (cell.loopStartBeats + deltaBeats).coerceIn(0.0, (totalLen - 0.5).coerceAtLeast(0.0))
                                val nextLen = (cell.loopLengthBeats - (nextS - cell.loopStartBeats)).coerceIn(0.5, totalLen - nextS)
                                onUpdateCell(cell.copy(loopStartBeats = nextS, loopLengthBeats = nextLen))
                            }
                            "LOOP_END" -> {
                                val nextLen = (cell.loopLengthBeats + deltaBeats).coerceIn(0.5, totalLen - cell.loopStartBeats)
                                onUpdateCell(cell.copy(loopLengthBeats = nextLen))
                            }
                        }
                    }
                )
            }
            .testTag("cell_marker_timeline_bar")
    ) {
        val w = size.width
        val h = size.height
        val startX = ((cell.startOffsetBeats / totalLen) * w).toFloat().coerceIn(0f, w)
        val loopStartX = ((cell.loopStartBeats / totalLen) * w).toFloat().coerceIn(0f, w)
        val loopEndX = (((cell.loopStartBeats + cell.loopLengthBeats) / totalLen) * w).toFloat().coerceIn(loopStartX, w)

        // Loop span bar (Logic yellow)
        if (cell.isLooped) {
            drawRect(
                color = StudioSoloAmber.copy(alpha = 0.28f),
                topLeft = Offset(loopStartX, 2f),
                size = Size((loopEndX - loopStartX).coerceAtLeast(4f), h - 4f)
            )
            drawLine(StudioSoloAmber, Offset(loopStartX, 2f), Offset(loopEndX, 2f), strokeWidth = 3f)
        }

        // Start marker (green triangle)
        val startTri = Path().apply {
            moveTo(startX, h)
            lineTo(startX, 4f)
            lineTo(startX + 10f, h * 0.5f)
            close()
        }
        drawPath(startTri, StudioPlayGreen)

        // Loop Start & End brackets
        drawLine(StudioSoloAmber, Offset(loopStartX, 0f), Offset(loopStartX, h), strokeWidth = 2.5f)
        drawLine(StudioCyanBright, Offset(loopEndX, 0f), Offset(loopEndX, h), strokeWidth = 2.5f)
    }
}

/**
 * Logic Pro for iPad Bounce Cells in Place Dialog (Guide p. 205).
 */
@Composable
fun BounceCellsInPlaceDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (
        destinationNewTrack: Boolean,
        sourceAction: String,
        includeFx: Boolean,
        secondLoopPass: Boolean,
        includeAudioTail: Boolean,
        normalize: Boolean
    ) -> Unit
) {
    var destNewTrack by remember { mutableStateOf(true) }
    var sourceAction by remember { mutableStateOf("MUTE") } // MUTE, DELETE, LEAVE
    var includeFx by remember { mutableStateOf(true) }
    var secondLoopPass by remember { mutableStateOf(false) }
    var includeTail by remember { mutableStateOf(true) }
    var normalize by remember { mutableStateOf(false) }

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 460.dp,
        title = { Text("Сведение ячеек на месте ($selectedCount)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = StudioTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Назначение:", color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LiquidSlidingPillRow(
                    options = listOf(true, false),
                    selectedIndex = if (destNewTrack) 0 else 1,
                    onSelect = { _, v -> destNewTrack = v },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, v, sel ->
                    Text(if (v) "Новая дорожка" else "Текущая дорожка", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }

                Text("Исходная ячейка:", color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                val srcOpts = listOf("MUTE" to "Заглушить", "DELETE" to "Удалить", "LEAVE" to "Оставить")
                LiquidSlidingPillRow(
                    options = srcOpts,
                    selectedIndex = srcOpts.indexOfFirst { it.first == sourceAction }.coerceAtLeast(0),
                    onSelect = { _, pair -> sourceAction = pair.first },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, pair, sel ->
                    Text(pair.second, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeFx = !includeFx }) {
                    Checkbox(checked = includeFx, onCheckedChange = { includeFx = it })
                    Text("Включить инструмент и Audio FX", fontSize = 12.sp, color = StudioTextPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { secondLoopPass = !secondLoopPass }) {
                    Checkbox(checked = secondLoopPass, onCheckedChange = { secondLoopPass = it })
                    Text("Записать 2-й проход цикла", fontSize = 12.sp, color = StudioTextPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeTail = !includeTail }) {
                    Checkbox(checked = includeTail, onCheckedChange = { includeTail = it })
                    Text("Включить аудио-хвост", fontSize = 12.sp, color = StudioTextPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { normalize = !normalize }) {
                    Checkbox(checked = normalize, onCheckedChange = { normalize = it })
                    Text("Нормализовать аудио", fontSize = 12.sp, color = StudioTextPrimary)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        destNewTrack = true; sourceAction = "MUTE"; includeFx = true
                        secondLoopPass = false; includeTail = true; normalize = false
                    }
                ) { Text("Сброс", color = StudioTextSecondary) }
                Button(
                    onClick = { onConfirm(destNewTrack, sourceAction, includeFx, secondLoopPass, includeTail, normalize) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
                ) { Text("Свести") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextSecondary) }
        }
    )
}
