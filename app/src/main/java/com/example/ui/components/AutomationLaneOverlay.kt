package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AutomationEngine
import com.example.audio.AutomationPoint
import com.example.data.AutomationMode
import com.example.data.AutomationParams
import com.example.data.AutomationTarget
import com.example.data.AutomationTool
import com.example.data.MoveAutomationWithRegions
import com.example.data.TrackEntity
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Tracks Area Automation Toolbar (Logic Pro for iPad Guide pp. 363-390):
 * - 4 Tools: Move, Pencil, Brush, Curve
 * - 3 Modifiers: Select, Copy, Stepped
 * - Snap picker, Move Track Automation with Regions (Never / Always / Ask)
 * - Create 2 Points at Region Borders, Cut / Copy / Paste, Delete Visible / Track / All
 */
@Composable
fun AutomationToolbarBar(
    activeTool: AutomationTool,
    selectMode: Boolean,
    copyMode: Boolean,
    steppedMode: Boolean,
    snapBeats: Double,
    moveWithRegions: MoveAutomationWithRegions,
    hasClipboard: Boolean,
    hasSelectedClip: Boolean,
    onSelectTool: (AutomationTool) -> Unit,
    onToggleSelectMode: () -> Unit,
    onToggleCopyMode: () -> Unit,
    onToggleSteppedMode: () -> Unit,
    onSetSnapBeats: (Double) -> Unit,
    onSetMoveWithRegions: (MoveAutomationWithRegions) -> Unit,
    onCreateBorderPoints: () -> Unit,
    onCutPoints: () -> Unit,
    onCopyPoints: () -> Unit,
    onPastePoints: () -> Unit,
    onDeleteVisible: () -> Unit,
    onDeleteTrack: () -> Unit,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSnapMenu by remember { mutableStateOf(false) }
    var showMoveMenu by remember { mutableStateOf(false) }
    var showDeleteMenu by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioObsidian)
            .border(1.dp, StudioSoloAmber.copy(alpha = 0.45f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("automation_toolbar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("AUTO", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = StudioSoloAmber)

        // 4 Automation Tools
        AutomationTool.entries.forEach { tool ->
            val selected = tool == activeTool
            val icon = when (tool) {
                AutomationTool.MOVE -> Icons.Default.OpenWith
                AutomationTool.PENCIL -> Icons.Default.Edit
                AutomationTool.BRUSH -> Icons.Default.Brush
                AutomationTool.CURVE -> Icons.Default.Timeline
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (selected) StudioSoloAmber.copy(alpha = 0.28f) else StudioGraphite)
                    .border(1.dp, if (selected) StudioSoloAmber else StudioBorder, RoundedCornerShape(5.dp))
                    .clickable { onSelectTool(tool) }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
                    .testTag("auto_tool_${tool.name}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(icon, contentDescription = tool.label, tint = if (selected) StudioSoloAmber else Color(0xFFCBD5E1), modifier = Modifier.size(13.dp))
                Text(tool.label, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) StudioSoloAmber else Color(0xFFCBD5E1))
            }
        }

        // 3 Modifiers
        AutoMiniToggleChip("Выбор", selectMode, StudioCyan, "auto_mod_select", onToggleSelectMode)
        AutoMiniToggleChip("Копия", copyMode, StudioCyan, "auto_mod_copy", onToggleCopyMode)
        AutoMiniToggleChip("Шаг", steppedMode, StudioPlayGreen, "auto_mod_stepped", onToggleSteppedMode)

        // Snap selector
        Box {
            val snapLabel = when {
                snapBeats <= 0.0 -> "Сетка: Выкл"
                snapBeats >= 3.9 -> "Сетка: Такт"
                snapBeats >= 0.9 -> "Сетка: 1/4"
                snapBeats >= 0.45 -> "Сетка: 1/8"
                else -> "Сетка: 1/16"
            }
            AutoActionChip(snapLabel, Color(0xFFCBD5E1), "auto_snap_btn") { showSnapMenu = true }
            StudioGlassDropdownMenu(
                expanded = showSnapMenu,
                onDismissRequest = { showSnapMenu = false },
                title = "Привязка автоматизации",
                accentRim = StudioSoloAmber
            ) {
                listOf("Выкл" to 0.0, "1/16" to 0.25, "1/8" to 0.5, "1/4" to 1.0, "1 такт" to 4.0).forEach { (lbl, v) ->
                    DropdownMenuItem(text = { Text(lbl, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                        onSetSnapBeats(v); showSnapMenu = false
                    })
                }
            }
        }

        // Move Automation with Regions (Never / Always / Ask)
        Box {
            AutoActionChip("С рег.: ${moveWithRegions.label}", Color(0xFFCBD5E1), "auto_move_regions_btn") { showMoveMenu = true }
            StudioGlassDropdownMenu(
                expanded = showMoveMenu,
                onDismissRequest = { showMoveMenu = false },
                title = "Перенос с регионами",
                accentRim = StudioSoloAmber
            ) {
                MoveAutomationWithRegions.entries.forEach { m ->
                    DropdownMenuItem(text = { Text(m.label, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                        onSetMoveWithRegions(m); showMoveMenu = false
                    })
                }
            }
        }

        // Create 2 Points at Region Borders
        if (hasSelectedClip) {
            AutoActionChip("2 точки по краям", StudioCyan, "auto_border_pts_btn", onCreateBorderPoints)
        }

        // Cut / Copy / Paste
        Icon(
            Icons.Default.ContentCut,
            contentDescription = "Вырезать автоматизацию",
            tint = Color(0xFFCBD5E1),
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(StudioGraphite)
                .clickable { onCutPoints() }
                .padding(5.dp)
                .testTag("auto_cut_btn")
        )
        Icon(
            Icons.Default.ContentCopy,
            contentDescription = "Копировать автоматизацию",
            tint = Color(0xFFCBD5E1),
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(StudioGraphite)
                .clickable { onCopyPoints() }
                .padding(5.dp)
                .testTag("auto_copy_btn")
        )
        if (hasClipboard) {
            Icon(
                Icons.Default.ContentPaste,
                contentDescription = "Вставить автоматизацию",
                tint = StudioPlayGreen,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioPlayGreen.copy(alpha = 0.2f))
                    .clickable { onPastePoints() }
                    .padding(5.dp)
                    .testTag("auto_paste_btn")
            )
        }

        // Delete menu
        Box {
            Icon(
                Icons.Default.DeleteOutline,
                contentDescription = "Удалить автоматизацию",
                tint = StudioDangerRed,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioDangerRed.copy(alpha = 0.16f))
                    .clickable { showDeleteMenu = true }
                    .padding(5.dp)
                    .testTag("auto_delete_menu_btn")
            )
            StudioGlassDropdownMenu(
                expanded = showDeleteMenu,
                onDismissRequest = { showDeleteMenu = false },
                title = "Удалить автоматизацию",
                accentRim = StudioDangerRed
            ) {
                DropdownMenuItem(text = { Text("Удалить видимую автоматизацию", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                    onDeleteVisible(); showDeleteMenu = false
                })
                DropdownMenuItem(text = { Text("Удалить всю автоматизацию дорожки", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                    onDeleteTrack(); showDeleteMenu = false
                })
                DropdownMenuItem(text = { Text("Удалить всю автоматизацию проекта", fontSize = 12.sp, color = StudioDangerRed) }, onClick = {
                    onDeleteAll(); showDeleteMenu = false
                })
            }
        }
    }
}

@Composable
private fun AutoMiniToggleChip(label: String, active: Boolean, color: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (active) color.copy(alpha = 0.25f) else StudioGraphite)
            .border(1.dp, if (active) color else StudioBorder, RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        Text(label, fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) color else Color(0xFF94A3B8))
    }
}

@Composable
private fun AutoActionChip(label: String, color: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(StudioGraphite)
            .border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        Text(label, fontSize = 10.sp, color = color, maxLines = 1)
    }
}

/**
 * Compact Automation Controls rendered inside each Track Header when Automation View ('A') is active (Guide pp. 363-366).
 * Displays T:/R: target toggle, Mode (Off/Read/Touch/Latch), Parameter dropdown, and live formatted value.
 */
@Composable
fun TrackHeaderAutomationControls(
    track: TrackEntity,
    currentValueAtPlayhead: Float,
    onToggleTarget: () -> Unit,
    onSetMode: (AutomationMode) -> Unit,
    onSetParam: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showModeMenu by remember { mutableStateOf(false) }
    var showParamMenu by remember { mutableStateOf(false) }
    val mode = track.automationModeEnum
    val target = track.automationTargetEnum
    val modeColor = when (mode) {
        AutomationMode.OFF -> Color(0xFF64748B)
        AutomationMode.READ -> StudioPlayGreen
        AutomationMode.TOUCH -> StudioSoloAmber
        AutomationMode.LATCH -> StudioDangerRed
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // T: / R: target badge
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(if (target == AutomationTarget.TRACK) StudioCyan.copy(alpha = 0.25f) else StudioSoloAmber.copy(alpha = 0.25f))
                .border(1.dp, if (target == AutomationTarget.TRACK) StudioCyan else StudioSoloAmber, RoundedCornerShape(3.dp))
                .clickable { onToggleTarget() }
                .padding(horizontal = 4.dp, vertical = 1.dp)
                .testTag("track_auto_target_${track.id}")
        ) {
            Text(
                text = "${target.prefix}:",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = if (target == AutomationTarget.TRACK) StudioCyan else StudioSoloAmber
            )
        }

        // Mode selector
        Box {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(modeColor.copy(alpha = 0.2f))
                    .border(1.dp, modeColor, RoundedCornerShape(3.dp))
                    .clickable { showModeMenu = true }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("track_auto_mode_${track.id}")
            ) {
                Text(mode.shortLabel, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = modeColor)
            }
            StudioGlassDropdownMenu(
                expanded = showModeMenu,
                onDismissRequest = { showModeMenu = false },
                title = "Режим автоматизации",
                accentRim = modeColor
            ) {
                AutomationMode.entries.forEach { m ->
                    DropdownMenuItem(text = { Text(m.label, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                        onSetMode(m); showModeMenu = false
                    })
                }
            }
        }

        // Parameter selector
        Box(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .background(StudioLcdBg)
                    .border(1.dp, StudioBorder, RoundedCornerShape(3.dp))
                    .clickable { showParamMenu = true }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("track_auto_param_${track.id}")
            ) {
                Text(
                    text = track.visibleAutomationParam,
                    fontSize = 9.sp,
                    color = Color(0xFFE2E8F0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StudioGlassDropdownMenu(
                expanded = showParamMenu,
                onDismissRequest = { showParamMenu = false },
                title = "Параметр автоматизации",
                accentRim = StudioSoloAmber
            ) {
                AutomationParams.MAIN_TRACK_PARAMS.forEach { param ->
                    DropdownMenuItem(text = { Text(param, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                        onSetParam(param); showParamMenu = false
                    })
                }
            }
        }

        // Live formatted readout
        Text(
            text = AutomationParams.formatValue(track.visibleAutomationParam, currentValueAtPlayhead),
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            color = StudioSoloAmber,
            maxLines = 1
        )
    }
}

/**
 * Interactive transparent Automation Curve overlay drawn over a Track's clip lane (Guide pp. 365-384).
 * Supports default horizontal anchor line, Move / Pencil / Brush / Curve (vertical exp + horizontal S-curve),
 * Stepped lines, and point selection.
 */
@Composable
fun AutomationCurveCanvas(
    trackId: Long,
    paramId: String,
    points: List<AutomationPoint>,
    selectedPointIds: Set<String>,
    activeTool: AutomationTool,
    beatWidthDp: Dp,
    totalBeats: Int,
    accentColor: Color,
    onAddOrMovePoint: (beat: Double, value: Float) -> Unit,
    onMovePointById: (pointId: String, beat: Double, value: Float) -> Unit,
    onAdjustCurve: (pointId: String, curveDelta: Float, sCurveDelta: Float) -> Unit,
    onSelectPoint: (pointId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val defaultNorm = remember(paramId) { AutomationParams.defaultNormalizedValue(paramId) }
    var draggingPointId by remember(trackId, paramId) { mutableStateOf<String?>(null) }
    var curvePointId by remember(trackId, paramId) { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian.copy(alpha = 0.42f))
            .testTag("automation_lane_canvas_$trackId")
            .pointerInput(trackId, paramId, activeTool, points, beatWidthDp) {
                val beatPx = beatWidthDp.toPx().coerceAtLeast(8f)
                detectTapGestures { pos ->
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val padY = 6.dp.toPx()
                    val usableH = (h - padY * 2f).coerceAtLeast(1f)
                    val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                    val normVal = (1f - ((pos.y - padY) / usableH)).coerceIn(0f, 1f)

                    // Hit-test existing point first
                    val hit = points.minByOrNull { pt ->
                        val px = (pt.beat * beatPx).toFloat()
                        val py = padY + (1f - pt.value) * usableH
                        hypot(pos.x - px, pos.y - py)
                    }?.takeIf { pt ->
                        val px = (pt.beat * beatPx).toFloat()
                        val py = padY + (1f - pt.value) * usableH
                        hypot(pos.x - px, pos.y - py) <= 18.dp.toPx()
                    }

                    when (activeTool) {
                        AutomationTool.PENCIL, AutomationTool.BRUSH -> {
                            onAddOrMovePoint(beat, normVal)
                        }
                        AutomationTool.MOVE, AutomationTool.CURVE -> {
                            if (hit != null) onSelectPoint(hit.id)
                            else onAddOrMovePoint(beat, normVal)
                        }
                    }
                }
            }
            .pointerInput(trackId, paramId, activeTool, points, beatWidthDp) {
                val beatPx = beatWidthDp.toPx().coerceAtLeast(8f)
                detectDragGestures(
                    onDragStart = { startPos ->
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val padY = 6.dp.toPx()
                        val usableH = (h - padY * 2f).coerceAtLeast(1f)
                        when (activeTool) {
                            AutomationTool.MOVE -> {
                                val hit = points.minByOrNull { pt ->
                                    val px = (pt.beat * beatPx).toFloat()
                                    val py = padY + (1f - pt.value) * usableH
                                    hypot(startPos.x - px, startPos.y - py)
                                }?.takeIf { pt ->
                                    val px = (pt.beat * beatPx).toFloat()
                                    val py = padY + (1f - pt.value) * usableH
                                    hypot(startPos.x - px, startPos.y - py) <= 24.dp.toPx()
                                }
                                draggingPointId = hit?.id
                                if (hit != null) onSelectPoint(hit.id)
                            }
                            AutomationTool.CURVE -> {
                                val startBeat = (startPos.x / beatPx).toDouble()
                                // Find segment start point immediately before startBeat
                                val segStart = points.lastOrNull { it.beat <= startBeat }
                                curvePointId = segStart?.id
                                if (segStart != null) onSelectPoint(segStart.id)
                            }
                            AutomationTool.PENCIL, AutomationTool.BRUSH -> {
                                val beat = (startPos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                val normVal = (1f - ((startPos.y - padY) / usableH)).coerceIn(0f, 1f)
                                onAddOrMovePoint(beat, normVal)
                            }
                        }
                    },
                    onDragEnd = {
                        draggingPointId = null
                        curvePointId = null
                    },
                    onDragCancel = {
                        draggingPointId = null
                        curvePointId = null
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val padY = 6.dp.toPx()
                        val usableH = (h - padY * 2f).coerceAtLeast(1f)
                        val pos = change.position
                        when (activeTool) {
                            AutomationTool.MOVE -> {
                                val pid = draggingPointId ?: return@detectDragGestures
                                val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                val normVal = (1f - ((pos.y - padY) / usableH)).coerceIn(0f, 1f)
                                onMovePointById(pid, beat, normVal)
                            }
                            AutomationTool.CURVE -> {
                                val cid = curvePointId ?: return@detectDragGestures
                                // Vertical drag bends exponential curve, horizontal drag bends S-curve (Guide pp. 377-379)
                                val cDelta = (-dragAmount.y / usableH) * 1.4f
                                val sDelta = (dragAmount.x / (beatPx * 2f)) * 1.4f
                                onAdjustCurve(cid, cDelta, sDelta)
                            }
                            AutomationTool.PENCIL, AutomationTool.BRUSH -> {
                                val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                val normVal = (1f - ((pos.y - padY) / usableH)).coerceIn(0f, 1f)
                                onAddOrMovePoint(beat, normVal)
                            }
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val beatPx = beatWidthDp.toPx().coerceAtLeast(8f)
            val padY = 6.dp.toPx()
            val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
            val maxX = totalBeats * beatPx

            // Center dashed line for bipolar params (Pan, Relative ±)
            if (AutomationParams.isBipolar(paramId)) {
                val midY = padY + usableH * 0.5f
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(0f, midY),
                    end = Offset(maxX, midY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
            }

            if (points.isEmpty()) {
                // Default horizontal anchor line (Guide p. 365)
                val defY = padY + (1f - defaultNorm) * usableH
                drawLine(
                    color = accentColor.copy(alpha = 0.6f),
                    start = Offset(0f, defY),
                    end = Offset(maxX, defY),
                    strokeWidth = 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                )
                return@Canvas
            }

            val path = Path()
            val firstX = (points.first().beat * beatPx).toFloat()
            val firstY = padY + (1f - points.first().value) * usableH
            path.moveTo(0f, firstY)
            path.lineTo(firstX, firstY)

            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val x0 = (p0.beat * beatPx).toFloat()
                val y0 = padY + (1f - p0.value) * usableH
                val x1 = (p1.beat * beatPx).toFloat()
                val y1 = padY + (1f - p1.value) * usableH

                if (p0.isStepped) {
                    path.lineTo(x1, y0)
                    path.lineTo(x1, y1)
                } else if (abs(p0.curve) < 0.01f && abs(p0.sCurve) < 0.01f) {
                    path.lineTo(x1, y1)
                } else {
                    val steps = 16
                    for (s in 1..steps) {
                        val t = s.toFloat() / steps
                        val shaped = AutomationEngine.shapeInterpolationT(t, p0.curve, p0.sCurve)
                        val sx = x0 + (x1 - x0) * t
                        val sy = y0 + (y1 - y0) * shaped
                        path.lineTo(sx, sy)
                    }
                }
            }

            val lastY = padY + (1f - points.last().value) * usableH
            path.lineTo(maxX, lastY)

            // Semi-transparent fill under curve
            val fillPath = Path().apply {
                addPath(path)
                lineTo(maxX, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path = fillPath, color = accentColor.copy(alpha = 0.16f))
            drawPath(path = path, color = accentColor, style = Stroke(width = 2.dp.toPx()))

            // Draw automation nodes
            for (pt in points) {
                val px = (pt.beat * beatPx).toFloat()
                val py = padY + (1f - pt.value) * usableH
                val selected = pt.id in selectedPointIds
                drawCircle(
                    color = if (selected) Color.White else accentColor,
                    radius = if (selected) 5.5.dp.toPx() else 4.dp.toPx(),
                    center = Offset(px, py)
                )
                drawCircle(
                    color = StudioObsidian,
                    radius = if (selected) 2.2.dp.toPx() else 1.5.dp.toPx(),
                    center = Offset(px, py)
                )
            }
        }
    }
}
