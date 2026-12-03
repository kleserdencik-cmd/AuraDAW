package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CellQuantizeStart
import com.example.data.DefaultRegionType
import com.example.data.LiveLoopCellEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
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
import com.example.viewmodel.LiveLoopsMode

/**
 * Full Logic Pro Live Loops Grid + Divider Column + Scene Triggers + Mode Bar (Guide pp. 180-200).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveLoopsGridView(
    tracks: List<TrackWithDetails>,
    cells: List<LiveLoopCellEntity>,
    rowHeightDp: Dp,
    verticalScrollState: ScrollState,
    liveLoopsMode: LiveLoopsMode,
    quantizeStart: CellQuantizeStart,
    smartPickup: Boolean,
    activeCellsByTrack: Map<Long, Pair<Long, Double>>,
    queuedCellsByTrack: Map<Long, Long>,
    tracksUsingLiveLoops: Set<Long>,
    recordingCellId: Long?,
    selectedCellIds: Set<Long>,
    cellProgress: Map<Long, Float>,
    showDividerColumn: Boolean,
    onSetMode: (LiveLoopsMode) -> Unit,
    onSetQuantizeStart: (CellQuantizeStart) -> Unit,
    onToggleSmartPickup: () -> Unit,
    onTriggerCell: (LiveLoopCellEntity) -> Unit,
    onCreateEmptyCell: (Long, Int, DefaultRegionType) -> Unit,
    onConvertCellToMidi: (LiveLoopCellEntity) -> Unit,
    onDeleteCell: (Long) -> Unit,
    onTriggerScene: (Int) -> Unit,
    onCopySceneToPlayhead: (Int, Boolean) -> Unit,
    onTriggerAllQueued: () -> Unit,
    onStopTrackCell: (Long) -> Unit,
    onStopAllCells: () -> Unit,
    onToggleTrackActivation: (Long) -> Unit,
    onToggleAllTracksActivation: () -> Unit,
    modifier: Modifier = Modifier,
    multiSelectMode: Boolean = false,
    selectedSceneIndices: Set<Int> = emptySet(),
    hasCellClipboard: Boolean = false,
    onToggleMultiSelect: () -> Unit = {},
    onConditionalSelectCells: (com.example.viewmodel.CellConditionalSelect) -> Unit = {},
    onCopyCells: (Boolean) -> Unit = {},
    onPasteCellsAt: (Long, Int) -> Unit = { _, _ -> },
    onMuteSelectedCells: () -> Unit = {},
    onNormalizeSelectedCells: () -> Unit = {},
    onOpenBounceCellsDialog: () -> Unit = {},
    onOpenCellInEditor: (Long) -> Unit = {},
    onSelectScene: (Int) -> Unit = {},
    onCopyPlayingCellsToScene: (Int) -> Unit = {},
    onReorderScene: (Int, Int) -> Unit = { _, _ -> },
    onDuplicateScene: (Int) -> Unit = {},
    onInsertEmptyScene: (Int) -> Unit = {},
    onDeleteScene: (Int) -> Unit = {}
) {
    val sceneCount = maxOf(8, (cells.maxOfOrNull { it.sceneIndex } ?: 0) + 2).coerceAtMost(16)
    val horizontalScroll = rememberScrollState()
    var showQMenu by remember { mutableStateOf(false) }
    var showCondSelMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
    ) {
        // Live Loops Top Mode Bar (Trigger / Queue / Record / Edit + Quantize Start + Smart Pickup)
        val activeModeAccent = when (liveLoopsMode) {
            LiveLoopsMode.TRIGGER -> StudioPlayGreen
            LiveLoopsMode.QUEUE -> StudioSoloAmber
            LiveLoopsMode.RECORD -> StudioRecordCrimson
            LiveLoopsMode.EDIT -> StudioCyan
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .liquidGlassBar(accentTint = activeModeAccent)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LiquidSlidingPillRow(
                options = LiveLoopsMode.entries,
                selectedIndex = LiveLoopsMode.entries.indexOf(liveLoopsMode).coerceAtLeast(0),
                onSelect = { _, mode -> onSetMode(mode) },
                accent = activeModeAccent,
                pillHeight = 26.dp,
                equalWidth = false
            ) { _, mode, selected ->
                val modeColor = when (mode) {
                    LiveLoopsMode.TRIGGER -> StudioPlayGreen
                    LiveLoopsMode.QUEUE -> StudioSoloAmber
                    LiveLoopsMode.RECORD -> StudioRecordCrimson
                    LiveLoopsMode.EDIT -> StudioCyan
                }
                Text(
                    mode.label,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) modeColor else StudioTextSecondary,
                    modifier = Modifier.testTag("live_loops_mode_${mode.name.lowercase()}")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (liveLoopsMode == LiveLoopsMode.EDIT) {
                    EditorChipButton(
                        label = if (multiSelectMode) "Мульти (${selectedCellIds.size})" else "Мульти",
                        selected = multiSelectMode,
                        activeColor = StudioCyan,
                        onClick = onToggleMultiSelect,
                        testTag = "live_loops_multi_select"
                    )
                    Box {
                        EditorChipButton("Выбор ▾", false, StudioCyan, onClick = { showCondSelMenu = true })
                        StudioGlassDropdownMenu(
                            expanded = showCondSelMenu,
                            onDismissRequest = { showCondSelMenu = false },
                            title = "Выбор ячеек",
                            accentRim = StudioCyan
                        ) {
                            com.example.viewmodel.CellConditionalSelect.entries.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, fontSize = 11.sp, color = StudioTextPrimary) },
                                    onClick = { onConditionalSelectCells(m); showCondSelMenu = false }
                                )
                            }
                        }
                    }
                    if (selectedCellIds.isNotEmpty()) {
                        EditorChipButton("Свести", true, StudioSoloAmber, onClick = onOpenBounceCellsDialog, testTag = "live_loops_bounce_cells_btn")
                    }
                }
                if (queuedCellsByTrack.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = true, accent = StudioSoloAmber, shape = RoundedCornerShape(10.dp))
                            .appleBouncyClick(glowColor = StudioSoloAmber) { onTriggerAllQueued() }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                            .testTag("live_loops_launch_queued")
                    ) {
                        Text("Запуск очереди (${queuedCellsByTrack.size})", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioSoloAmber)
                    }
                }

                Box {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                            .appleBouncyClick(glowColor = StudioCyan) { showQMenu = true }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                            .testTag("live_loops_quantize_menu")
                    ) {
                        Text("Q: ${quantizeStart.label}", fontSize = 10.sp, color = StudioCyan, fontWeight = FontWeight.SemiBold)
                    }
                    StudioGlassDropdownMenu(
                        expanded = showQMenu,
                        onDismissRequest = { showQMenu = false },
                        title = "Квантизация старта",
                        accentRim = StudioCyan
                    ) {
                        CellQuantizeStart.entries.filter { it != CellQuantizeStart.GLOBAL }.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(q.label, fontSize = 12.sp, color = if (quantizeStart == q) StudioCyan else StudioTextPrimary) },
                                onClick = { showQMenu = false; onSetQuantizeStart(q) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Smart Pickup: ${if (smartPickup) "ВКЛ" else "ВЫКЛ"}", fontSize = 12.sp, color = StudioPlayGreen) },
                            onClick = { showQMenu = false; onToggleSmartPickup() }
                        )
                    }
                }
            }
        }

        // Main Grid + Divider Column
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Scrollable Cell Matrix + Scene Footer
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(horizontalScroll)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(verticalScrollState)
                ) {
                    tracks.forEach { tw ->
                        val trackColor = trackColorForIndex(tw.track.colorIndex)
                        val trackCells = cells.filter { it.trackId == tw.track.id }.associateBy { it.sceneIndex }
                        val activeCellId = activeCellsByTrack[tw.track.id]?.first
                        val queuedCellId = queuedCellsByTrack[tw.track.id]

                        Row(
                            modifier = Modifier
                                .height(rowHeightDp)
                                .border(0.5.dp, StudioBorder.copy(alpha = 0.5f)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (sceneIdx in 0 until sceneCount) {
                                val cell = trackCells[sceneIdx]
                                val isPlayingCell = cell != null && activeCellId == cell.id
                                val isQueuedCell = cell != null && queuedCellId == cell.id
                                val isRecordingCell = cell != null && recordingCellId == cell.id
                                val isSelectedCell = cell != null && cell.id in selectedCellIds
                                val progress = cell?.let { cellProgress[it.id] } ?: 0f
                                var showCellMenu by remember { mutableStateOf(false) }

                                Box(
                                    modifier = Modifier
                                        .width(84.dp)
                                        .fillMaxHeight()
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(
                                            when {
                                                cell == null -> StudioGraphite.copy(alpha = 0.55f)
                                                isRecordingCell -> StudioRecordCrimson.copy(alpha = 0.35f)
                                                isPlayingCell -> trackColor.copy(alpha = 0.42f)
                                                cell.isMuted -> StudioPanel.copy(alpha = 0.5f)
                                                else -> trackColor.copy(alpha = 0.22f)
                                            }
                                        )
                                        .border(
                                            width = if (isSelectedCell || isPlayingCell || isQueuedCell || isRecordingCell) 1.5.dp else 0.75.dp,
                                            color = when {
                                                isRecordingCell -> StudioRecordCrimson
                                                isQueuedCell -> StudioSoloAmber
                                                isSelectedCell -> Color.White
                                                isPlayingCell -> trackColor
                                                cell != null -> trackColor.copy(alpha = 0.6f)
                                                else -> StudioBorder.copy(alpha = 0.6f)
                                            },
                                            shape = RoundedCornerShape(7.dp)
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                if (cell != null) {
                                                    onTriggerCell(cell)
                                                } else if (liveLoopsMode == LiveLoopsMode.EDIT || liveLoopsMode == LiveLoopsMode.RECORD) {
                                                    onCreateEmptyCell(tw.track.id, sceneIdx, DefaultRegionType.MIDI)
                                                }
                                            },
                                            onLongClick = { showCellMenu = true }
                                        )
                                        .padding(5.dp)
                                        .testTag("live_cell_${tw.track.id}_$sceneIdx")
                                ) {
                                    if (cell != null) {
                                        Column(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = cell.name,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (cell.isMuted) StudioTextMuted else StudioTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                // Circular progress ring when playing (Guide p. 183)
                                                Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                                    if (isPlayingCell) {
                                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                                            drawArc(
                                                                color = Color.White.copy(alpha = 0.2f),
                                                                startAngle = -90f,
                                                                sweepAngle = 360f,
                                                                useCenter = false,
                                                                style = Stroke(width = 2.5.dp.toPx())
                                                            )
                                                            drawArc(
                                                                color = Color.White,
                                                                startAngle = -90f,
                                                                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                                                                useCenter = false,
                                                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                                                            )
                                                        }
                                                    }
                                                    Icon(
                                                        imageVector = when {
                                                            isRecordingCell -> Icons.Default.FiberManualRecord
                                                            isPlayingCell -> Icons.Default.Stop
                                                            else -> Icons.Default.PlayArrow
                                                        },
                                                        contentDescription = null,
                                                        tint = if (isRecordingCell) StudioRecordCrimson else Color.White,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                 Text(
                                                    "${if (cell.cellAutomationJson.isNotBlank()) "📈 " else ""}${cell.cellLengthBeats.toInt()}b",
                                                    fontSize = 9.sp,
                                                    color = if (cell.cellAutomationJson.isNotBlank()) StudioSoloAmber else StudioTextSecondary
                                                )
                                            }
                                        }
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            if (liveLoopsMode == LiveLoopsMode.EDIT || liveLoopsMode == LiveLoopsMode.RECORD) {
                                                Icon(Icons.Default.Add, contentDescription = "Создать ячейку", tint = StudioTextMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }

                                    // Cell Context Menu (Guide pp. 201-208)
                                    StudioGlassDropdownMenu(
                                        expanded = showCellMenu,
                                        onDismissRequest = { showCellMenu = false },
                                        title = cell?.name ?: "Ячейка · Сцена ${sceneIdx + 1}",
                                        accentRim = trackColor
                                    ) {
                                        if (cell == null) {
                                            if (hasCellClipboard) {
                                                DropdownMenuItem(
                                                    text = { Text("Вставить ячейки сюда", fontSize = 12.sp, color = StudioPlayGreen) },
                                                    onClick = { showCellMenu = false; onPasteCellsAt(tw.track.id, sceneIdx) }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Создать MIDI-ячейку", fontSize = 12.sp, color = StudioTextPrimary) },
                                                onClick = { showCellMenu = false; onCreateEmptyCell(tw.track.id, sceneIdx, DefaultRegionType.MIDI) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Создать Pattern-ячейку", fontSize = 12.sp, color = StudioTextPrimary) },
                                                onClick = { showCellMenu = false; onCreateEmptyCell(tw.track.id, sceneIdx, DefaultRegionType.PATTERN) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Создать ячейку генератора", fontSize = 12.sp, color = StudioCyan) },
                                                onClick = { showCellMenu = false; onCreateEmptyCell(tw.track.id, sceneIdx, DefaultRegionType.SESSION_PLAYER) }
                                            )
                                        } else {
                                            DropdownMenuItem(
                                                text = { Text("Открыть в редакторе...", fontSize = 12.sp, color = StudioCyan) },
                                                onClick = { showCellMenu = false; onOpenCellInEditor(cell.id) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(if (isPlayingCell) "Остановить ячейку" else "Запустить ячейку", fontSize = 12.sp, color = StudioPlayGreen) },
                                                onClick = { showCellMenu = false; onTriggerCell(cell) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Копировать ячейки", fontSize = 12.sp, color = StudioTextPrimary) },
                                                onClick = { showCellMenu = false; onCopyCells(false) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Вырезать ячейки", fontSize = 12.sp, color = StudioTextPrimary) },
                                                onClick = { showCellMenu = false; onCopyCells(true) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(if (cell.isMuted) "Включить ячейки" else "Заглушить ячейки", fontSize = 12.sp, color = StudioTextPrimary) },
                                                onClick = { showCellMenu = false; onMuteSelectedCells() }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Свести ячейки на месте...", fontSize = 12.sp, color = StudioSoloAmber) },
                                                onClick = { showCellMenu = false; onOpenBounceCellsDialog() }
                                            )
                                            if (cell.regionTypeEnum != DefaultRegionType.MIDI) {
                                                DropdownMenuItem(
                                                    text = { Text("Конвертировать в MIDI", fontSize = 12.sp, color = StudioTextPrimary) },
                                                    onClick = { showCellMenu = false; onConvertCellToMidi(cell) }
                                                )
                                            }
                                            if (!cell.audioFilePath.isNullOrBlank()) {
                                                DropdownMenuItem(
                                                    text = { Text("Нормализовать громкость", fontSize = 12.sp, color = StudioTextPrimary) },
                                                    onClick = { showCellMenu = false; onNormalizeSelectedCells() }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Удалить ячейку", fontSize = 12.sp, color = StudioDangerRed) },
                                                onClick = { showCellMenu = false; onDeleteCell(cell.id) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Scene Trigger Row (Guide pp. 184, 198)
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .background(StudioPanel)
                        .border(0.5.dp, StudioBorder),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (sceneIdx in 0 until sceneCount) {
                        var showSceneMenu by remember { mutableStateOf(false) }
                        val isSceneSelected = sceneIdx in selectedSceneIndices
                        Box(
                            modifier = Modifier
                                .width(84.dp)
                                .fillMaxHeight()
                                .padding(horizontal = 3.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (isSceneSelected) StudioCyan.copy(alpha = 0.30f) else StudioPanelHigh)
                                .border(if (isSceneSelected) 1.5.dp else 0.5.dp, if (isSceneSelected) StudioCyan else StudioBorder, RoundedCornerShape(5.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (liveLoopsMode == LiveLoopsMode.EDIT) onSelectScene(sceneIdx)
                                        else onTriggerScene(sceneIdx)
                                    },
                                    onLongClick = { onSelectScene(sceneIdx); showSceneMenu = true }
                                )
                                .testTag("live_scene_trigger_$sceneIdx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = StudioPlayGreen, modifier = Modifier.size(14.dp))
                                Text("${sceneIdx + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                            }
                            StudioGlassDropdownMenu(
                                expanded = showSceneMenu,
                                onDismissRequest = { showSceneMenu = false },
                                title = "Сцена ${sceneIdx + 1}",
                                accentRim = StudioPlayGreen
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Запустить сцену ${sceneIdx + 1}", fontSize = 12.sp, color = StudioPlayGreen) },
                                    onClick = { showSceneMenu = false; onTriggerScene(sceneIdx) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Выбрать сцену (Инспектор)", fontSize = 12.sp, color = StudioCyan) },
                                    onClick = { showSceneMenu = false; onSelectScene(sceneIdx) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Копировать играющие ячейки сюда", fontSize = 12.sp, color = StudioSoloAmber) },
                                    onClick = { showSceneMenu = false; onCopyPlayingCellsToScene(sceneIdx) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Сдвинуть влево / вправо", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showSceneMenu = false; onReorderScene(sceneIdx, 1) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Дублировать сцену", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showSceneMenu = false; onDuplicateScene(sceneIdx) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Вставить пустую сцену", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showSceneMenu = false; onInsertEmptyScene(sceneIdx) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Копировать сцену на Playhead", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showSceneMenu = false; onCopySceneToPlayhead(sceneIdx, false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Вставить сцену со сдвигом (Insert)", fontSize = 12.sp, color = StudioCyan) },
                                    onClick = { showSceneMenu = false; onCopySceneToPlayhead(sceneIdx, true) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Удалить сцену", fontSize = 12.sp, color = StudioDangerRed) },
                                    onClick = { showSceneMenu = false; onDeleteScene(sceneIdx) }
                                )
                            }
                        }
                    }
                }
            }

            // Right Divider Column (Per-Track Stop + Track Activation + Global Stop, Guide pp. 181, 198-199)
            if (showDividerColumn) {
                Column(
                    modifier = Modifier
                        .width(42.dp)
                        .fillMaxHeight()
                        .background(StudioPanel)
                        .border(0.5.dp, StudioBorder),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Global Track Activation Toggle
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .background(StudioPanelHigh)
                            .clickable { onToggleAllTracksActivation() }
                            .testTag("live_divider_global_activation"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (tracksUsingLiveLoops.isNotEmpty()) "◀" else "▶",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (tracksUsingLiveLoops.isNotEmpty()) StudioPlayGreen else StudioCyan
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(verticalScrollState)
                    ) {
                        tracks.forEach { tw ->
                            val isUsingGrid = tw.track.id in tracksUsingLiveLoops
                            val isPlayingTrackCell = activeCellsByTrack.containsKey(tw.track.id)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeightDp)
                                    .border(0.5.dp, StudioBorder.copy(alpha = 0.5f)),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // Stop cell on this track
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .liquidGlassCapsule(active = isPlayingTrackCell, accent = StudioDangerRed, shape = CircleShape)
                                        .appleBouncyClick(glowColor = StudioDangerRed) { onStopTrackCell(tw.track.id) }
                                        .testTag("live_divider_stop_${tw.track.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Stop,
                                        contentDescription = "Стоп дорожки",
                                        tint = if (isPlayingTrackCell) StudioDangerRed else StudioTextMuted,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                // Track Activation button (◀ Grid vs ▶ Tracks Area)
                                Box(
                                    modifier = Modifier
                                        .liquidGlassCapsule(active = true, accent = if (isUsingGrid) StudioPlayGreen else StudioCyan, shape = RoundedCornerShape(6.dp))
                                        .appleBouncyClick(glowColor = if (isUsingGrid) StudioPlayGreen else StudioCyan) { onToggleTrackActivation(tw.track.id) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("live_divider_activate_${tw.track.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (isUsingGrid) "◀" else "▶",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isUsingGrid) StudioPlayGreen else StudioCyan
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Grid Stop Button (■)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .background(StudioDangerRed.copy(alpha = 0.22f))
                            .appleBouncyClick(glowColor = StudioDangerRed) { onStopAllCells() }
                            .testTag("live_divider_grid_stop"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Остановить все ячейки", tint = StudioDangerRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
