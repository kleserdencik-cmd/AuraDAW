package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ChordItemEntity
import com.example.data.GlobalKeySigEvent
import com.example.data.GlobalMarkerEntity
import com.example.data.GlobalTempoEvent
import com.example.data.GlobalTimeSignatureEntity
import com.example.data.GlobalTrackType
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.ProjectEntity
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.trackColorForIndex

/**
 * Full 5-Track Global Tracks Panel (Logic Pro for iPad Guide pp. 396-400):
 * - Marker Track (add at playhead, non-overlapping bars, tap selects in Marker Inspector, Set Cycle / Rounded, delete)
 * - Tempo Track (BPM nodes, add at playhead, delete)
 * - Time Signature Track (add/edit/delete non-initial)
 * - Key Signature Track (add/delete key sig events)
 * - Chord Track (displays project chord progression)
 * Supports Customize menu: Show Single Track mode + visibility checkboxes for all 5 Global Tracks.
 */
@Composable
fun GlobalTracksPanel(
    project: ProjectEntity,
    markers: List<GlobalMarkerEntity>,
    selectedMarkerId: Long?,
    timeSignatures: List<GlobalTimeSignatureEntity>,
    chords: List<ChordItemEntity>,
    selectedChordIds: Set<Long>,
    singleMode: Boolean,
    activeSingleTrack: GlobalTrackType,
    visibleTracks: Set<GlobalTrackType>,
    headerWidthDp: Dp,
    beatWidthDp: Dp,
    totalBeats: Int,
    horizontalScroll: ScrollState,
    onToggleSingleMode: () -> Unit,
    onSetActiveSingleTrack: (GlobalTrackType) -> Unit,
    onToggleVisibleTrack: (GlobalTrackType) -> Unit,
    onAddMarker: () -> Unit,
    onSelectMarker: (Long) -> Unit,
    onSetCycleToMarker: (GlobalMarkerEntity, Boolean) -> Unit,
    onDeleteMarker: (Long) -> Unit,
    onAddTempoEvent: (Double) -> Unit,
    onDeleteTempoEvent: (String) -> Unit,
    onAddTimeSignature: (Int, Int) -> Unit,
    onDeleteTimeSignature: (GlobalTimeSignatureEntity) -> Unit,
    onAddKeySignature: (Int, Boolean) -> Unit,
    onDeleteKeySignature: (String) -> Unit,
    onAddChordAtPlayhead: () -> Unit,
    onTapChord: (ChordItemEntity) -> Unit,
    onReplaceTempoByAverage: () -> Unit = {},
    onExtendTempoLeft: () -> Unit = {},
    onCycleTempoCurve: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCustomizeMenu by remember { mutableStateOf(false) }
    var showTempoOpsMenu by remember { mutableStateOf(false) }
    var showAddTempoDialog by remember { mutableStateOf(false) }
    var showAddTimeSigDialog by remember { mutableStateOf(false) }
    var showAddKeySigDialog by remember { mutableStateOf(false) }

    val timelineWidthDp = beatWidthDp * totalBeats
    val tracksToShow = if (singleMode) listOf(activeSingleTrack) else GlobalTrackType.entries.filter { it in visibleTracks }
    val tempoEvents = remember(project.globalTempoJson) { GlobalTempoEvent.parseList(project.globalTempoJson) }
    val keySigEvents = remember(project.globalKeySigsJson) { GlobalKeySigEvent.parseList(project.globalKeySigsJson) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioObsidian)
            .border(1.dp, StudioBorder)
            .testTag("global_tracks_panel")
    ) {
        // Top mini strip for Customize Global Tracks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioCyan)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ГЛОБАЛЬНЫЕ ДОРОЖКИ", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = StudioCyan)
                if (singleMode) {
                    GlobalTrackType.entries.forEach { t ->
                        val active = t == activeSingleTrack
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = active, accent = StudioCyan)
                                .appleBouncyClick { onSetActiveSingleTrack(t) }
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(t.shortLabel, fontSize = 9.sp, color = if (active) StudioCyan else Color(0xFF94A3B8))
                        }
                    }
                }
            }
            Box {
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(accent = StudioCyan)
                        .appleBouncyClick { showCustomizeMenu = true }
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag("global_tracks_customize_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = "Настроить глобальные дорожки", tint = StudioCyan, modifier = Modifier.size(12.dp))
                    Text("Настроить", fontSize = 9.sp, color = Color(0xFFCBD5E1))
                }
                StudioGlassDropdownMenu(
                    expanded = showCustomizeMenu,
                    onDismissRequest = { showCustomizeMenu = false },
                    title = "Глобальные дорожки",
                    accentRim = StudioCyan
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Check, null, tint = if (singleMode) StudioSoloAmber else Color.Transparent, modifier = Modifier.size(15.dp))
                                Text("Только одна дорожка", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioTextPrimary)
                            }
                        },
                        onClick = { onToggleSingleMode() }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    GlobalTrackType.entries.forEach { t ->
                        val visible = t in visibleTracks
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.Check, null, tint = if (visible) StudioCyan else Color.Transparent, modifier = Modifier.size(15.dp))
                                    Text(t.label, fontSize = 12.sp, color = StudioTextPrimary)
                                }
                            },
                            onClick = { onToggleVisibleTrack(t) }
                        )
                    }
                }
            }
        }

        // Render each visible Global Track row aligned with timeline horizontalScroll
        tracksToShow.forEach { trackType ->
            when (trackType) {
                GlobalTrackType.MARKER -> {
                    GlobalTrackLaneRow(
                        label = "Маркеры",
                        accent = StudioSoloAmber,
                        headerWidthDp = headerWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        horizontalScroll = horizontalScroll,
                        onAddClick = onAddMarker,
                        addTag = "global_add_marker_btn"
                    ) {
                        markers.sortedBy { it.startBeat }.forEach { m ->
                            val xDp = beatWidthDp * m.startBeat.toFloat()
                            val wDp = (beatWidthDp * m.lengthBeats.toFloat()).coerceAtLeast(36.dp)
                            val c = trackColorForIndex(m.colorIndex)
                            val selected = m.id == selectedMarkerId
                            var showMenu by remember(m.id) { mutableStateOf(false) }

                            Box(
                                modifier = Modifier
                                    .offset(x = xDp)
                                    .width(wDp)
                                    .height(22.dp)
                                    .padding(vertical = 1.dp, horizontal = 1.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(c.copy(alpha = if (selected) 0.55f else 0.30f))
                                    .border(if (selected) 1.5.dp else 1.dp, if (selected) Color.White else c, RoundedCornerShape(3.dp))
                                    .clickable {
                                        onSelectMarker(m.id)
                                        showMenu = true
                                    }
                                    .padding(horizontal = 4.dp)
                                    .testTag("global_marker_${m.id}"),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(m.name, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                StudioGlassDropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false },
                                    title = "Маркер · ${m.name}",
                                    accentRim = c
                                ) {
                                    DropdownMenuItem(text = { Text("Инспектор маркера", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                                        onSelectMarker(m.id); showMenu = false
                                    })
                                    DropdownMenuItem(text = { Text("Цикл по маркеру", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                                        onSetCycleToMarker(m, false); showMenu = false
                                    })
                                    DropdownMenuItem(text = { Text("Цикл по маркеру (такт.)", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                                        onSetCycleToMarker(m, true); showMenu = false
                                    })
                                    DropdownMenuItem(text = { Text("Удалить маркер", fontSize = 12.sp, color = StudioDangerRed) }, onClick = {
                                        onDeleteMarker(m.id); showMenu = false
                                    })
                                }
                            }
                        }
                    }
                }
                GlobalTrackType.TEMPO -> {
                    GlobalTrackLaneRow(
                        label = "Темп",
                        accent = StudioCyan,
                        headerWidthDp = headerWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        horizontalScroll = horizontalScroll,
                        onAddClick = { showAddTempoDialog = true },
                        addTag = "global_add_tempo_btn",
                        extraHeaderAction = {
                            Box {
                                IconButton(
                                    onClick = { showTempoOpsMenu = true },
                                    modifier = Modifier.size(18.dp).testTag("global_tempo_ops_btn")
                                ) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Операции дорожки темпа", tint = StudioCyan, modifier = Modifier.size(12.dp))
                                }
                                StudioGlassDropdownMenu(
                                    expanded = showTempoOpsMenu,
                                    onDismissRequest = { showTempoOpsMenu = false },
                                    title = "Операции дорожки темпа",
                                    accentRim = StudioCyan
                                ) {
                                    DropdownMenuItem(text = { Text("Заменить средним темпом", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { showTempoOpsMenu = false; onReplaceTempoByAverage() })
                                    DropdownMenuItem(text = { Text("Продлить темп влево", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { showTempoOpsMenu = false; onExtendTempoLeft() })
                                }
                            }
                        }
                    ) {
                        // Draw continuous tempo curve path behind badges (Guide pp. 402-405)
                        val sortedTempo = remember(tempoEvents) { tempoEvents.sortedBy { it.startBeat } }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val pxPerBeat = if (totalBeats > 0) size.width / totalBeats.toFloat() else 16f
                            fun bpmToY(b: Double): Float {
                                val norm = ((b - 40.0) / 200.0).coerceIn(0.0, 1.0).toFloat()
                                return size.height * (0.86f - norm * 0.72f)
                            }
                            val path = Path()
                            var prevX = 0f
                            var prevY = bpmToY(project.bpm)
                            path.moveTo(prevX, prevY)
                            sortedTempo.forEach { ev ->
                                val nx = (ev.startBeat.toFloat() * pxPerBeat).coerceIn(0f, size.width)
                                val ny = bpmToY(ev.bpm)
                                if (kotlin.math.abs(ev.curve) > 0.05f) {
                                    val midX = (prevX + nx) * 0.5f
                                    val midY = ((prevY + ny) * 0.5f - ev.curve * size.height * 0.35f).coerceIn(2f, size.height - 2f)
                                    path.quadraticTo(midX, midY, nx, ny)
                                } else {
                                    path.lineTo(nx, prevY)
                                    path.lineTo(nx, ny)
                                }
                                prevX = nx
                                prevY = ny
                            }
                            path.lineTo(size.width, prevY)
                            drawPath(
                                path = path,
                                color = StudioCyan.copy(alpha = 0.75f),
                                style = Stroke(width = 1.8f)
                            )
                        }

                        // Initial project BPM badge at beat 0
                        GlobalEventBadge(
                            text = "${project.bpm.toInt()} BPM",
                            color = StudioCyan,
                            xDp = 0.dp,
                            deletable = false,
                            onDelete = {}
                        )
                        sortedTempo.forEach { ev ->
                            val curveGlyph = when {
                                ev.curve > 0.1f -> " ↗"
                                ev.curve < -0.1f -> " ↘"
                                else -> ""
                            }
                            GlobalEventBadge(
                                text = "${ev.bpm.toInt()}$curveGlyph",
                                color = StudioCyan,
                                xDp = beatWidthDp * ev.startBeat.toFloat(),
                                deletable = true,
                                onDelete = { onDeleteTempoEvent(ev.id) },
                                onTap = { onCycleTempoCurve(ev.id) }
                            )
                        }
                    }
                }
                GlobalTrackType.TIME_SIGNATURE -> {
                    GlobalTrackLaneRow(
                        label = "Размер",
                        accent = StudioPlayGreen,
                        headerWidthDp = headerWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        horizontalScroll = horizontalScroll,
                        onAddClick = { showAddTimeSigDialog = true },
                        addTag = "global_add_timesig_btn"
                    ) {
                        if (timeSignatures.isEmpty()) {
                            GlobalEventBadge(
                                text = "${project.timeSigNumerator}/${project.timeSigDenominator}",
                                color = StudioPlayGreen,
                                xDp = 0.dp,
                                deletable = false,
                                onDelete = {}
                            )
                        } else {
                            timeSignatures.sortedBy { it.startBeat }.forEach { sig ->
                                GlobalEventBadge(
                                    text = "${sig.numerator}/${sig.denominator}",
                                    color = StudioPlayGreen,
                                    xDp = beatWidthDp * sig.startBeat.toFloat(),
                                    deletable = sig.startBeat >= 0.01,
                                    onDelete = { onDeleteTimeSignature(sig) }
                                )
                            }
                        }
                    }
                }
                GlobalTrackType.KEY_SIGNATURE -> {
                    GlobalTrackLaneRow(
                        label = "Тональность",
                        accent = Color(0xFFB388FF),
                        headerWidthDp = headerWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        horizontalScroll = horizontalScroll,
                        onAddClick = { showAddKeySigDialog = true },
                        addTag = "global_add_keysig_btn"
                    ) {
                        val baseKey = "${MUSICAL_KEY_ROOTS[project.keyRoot.coerceIn(0, 11)]} ${if (project.keyIsMinor) "min" else "maj"}"
                        GlobalEventBadge(text = baseKey, color = Color(0xFFB388FF), xDp = 0.dp, deletable = false, onDelete = {})
                        keySigEvents.forEach { ks ->
                            GlobalEventBadge(
                                text = ks.label,
                                color = Color(0xFFB388FF),
                                xDp = beatWidthDp * ks.startBeat.toFloat(),
                                deletable = true,
                                onDelete = { onDeleteKeySignature(ks.id) }
                            )
                        }
                    }
                }
                GlobalTrackType.CHORD -> {
                    GlobalTrackLaneRow(
                        label = "Аккорды",
                        accent = Color(0xFFFF80AB),
                        headerWidthDp = headerWidthDp,
                        timelineWidthDp = timelineWidthDp,
                        horizontalScroll = horizontalScroll,
                        onAddClick = onAddChordAtPlayhead,
                        addTag = "global_add_chord_btn"
                    ) {
                        chords.sortedBy { it.startBeat }.forEach { ch ->
                            val xDp = beatWidthDp * ch.startBeat.toFloat()
                            val wDp = (beatWidthDp * ch.lengthBeats.toFloat()).coerceAtLeast(32.dp)
                            val sel = ch.id in selectedChordIds
                            Box(
                                modifier = Modifier
                                    .offset(x = xDp)
                                    .width(wDp)
                                    .height(22.dp)
                                    .padding(1.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xFFFF80AB).copy(alpha = if (sel) 0.45f else 0.22f))
                                    .border(1.dp, if (sel) Color.White else Color(0xFFFF80AB), RoundedCornerShape(3.dp))
                                    .clickable { onTapChord(ch) }
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(ch.displaySymbol, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = StudioBorder.copy(alpha = 0.5f))
        }
    }

    if (showAddTempoDialog) {
        var bpmText by remember { mutableStateOf(project.bpm.toInt().toString()) }
        StudioGlassAlertDialog(
            onDismissRequest = { showAddTempoDialog = false },
            accentRim = StudioCyan,
            title = { Text("Добавить событие темпа", style = MaterialTheme.typography.titleMedium, color = Color.White) },
            text = {
                OutlinedTextField(
                    value = bpmText,
                    onValueChange = { bpmText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("BPM (40–240)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = bpmText.toDoubleOrNull()?.coerceIn(40.0, 240.0) ?: project.bpm
                    onAddTempoEvent(v)
                    showAddTempoDialog = false
                }) { Text("Добавить", color = StudioCyan) }
            },
            dismissButton = { TextButton(onClick = { showAddTempoDialog = false }) { Text("Отмена", color = Color(0xFF94A3B8)) } }
        )
    }

    if (showAddTimeSigDialog) {
        var num by remember { mutableIntStateOf(4) }
        var den by remember { mutableIntStateOf(4) }
        StudioGlassAlertDialog(
            onDismissRequest = { showAddTimeSigDialog = false },
            accentRim = StudioPlayGreen,
            title = { Text("Добавить размер такта", style = MaterialTheme.typography.titleMedium, color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2 to 4, 3 to 4, 4 to 4, 5 to 4, 6 to 8, 7 to 8).forEach { (n, d) ->
                            val active = num == n && den == d
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = active, accent = StudioPlayGreen)
                                    .appleBouncyClick { num = n; den = d }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("$n/$d", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (active) StudioPlayGreen else Color.White)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddTimeSignature(num, den)
                    showAddTimeSigDialog = false
                }) { Text("Добавить", color = StudioPlayGreen) }
            },
            dismissButton = { TextButton(onClick = { showAddTimeSigDialog = false }) { Text("Отмена", color = Color(0xFF94A3B8)) } }
        )
    }

    if (showAddKeySigDialog) {
        var rootIdx by remember { mutableIntStateOf(project.keyRoot) }
        var isMinor by remember { mutableStateOf(project.keyIsMinor) }
        StudioGlassAlertDialog(
            onDismissRequest = { showAddKeySigDialog = false },
            accentRim = StudioCyan,
            title = { Text("Добавить тональность", style = MaterialTheme.typography.titleMedium, color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        (0..5).forEach { r -> KeyRootChip(r, rootIdx == r) { rootIdx = r } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        (6..11).forEach { r -> KeyRootChip(r, rootIdx == r) { rootIdx = r } }
                    }
                    LiquidSlidingPillRow(
                        options = listOf(false, true),
                        selectedIndex = if (isMinor) 1 else 0,
                        onSelect = { _, m -> isMinor = m },
                        accent = StudioCyan,
                        modifier = Modifier.fillMaxWidth()
                    ) { _, m, sel ->
                        Text(if (m) "Minor" else "Major", fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = Color.White)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddKeySignature(rootIdx, isMinor)
                    showAddKeySigDialog = false
                }) { Text("Добавить", color = StudioCyan) }
            },
            dismissButton = { TextButton(onClick = { showAddKeySigDialog = false }) { Text("Отмена", color = Color(0xFF94A3B8)) } }
        )
    }
}

@Composable
private fun KeyRootChip(rootIdx: Int, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .liquidGlassCapsule(selected = active, accent = StudioCyan)
            .appleBouncyClick { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(MUSICAL_KEY_ROOTS[rootIdx], fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun GlobalTrackLaneRow(
    label: String,
    accent: Color,
    headerWidthDp: Dp,
    timelineWidthDp: Dp,
    horizontalScroll: ScrollState,
    onAddClick: () -> Unit,
    addTag: String,
    extraHeaderAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .width(headerWidthDp)
                .fillMaxHeight()
                .background(StudioPanelHigh)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                extraHeaderAction?.invoke()
                IconButton(
                    onClick = onAddClick,
                    modifier = Modifier.size(20.dp).testTag(addTag)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить $label", tint = accent, modifier = Modifier.size(13.dp))
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(horizontalScroll)
        ) {
            Box(
                modifier = Modifier
                    .width(timelineWidthDp)
                    .fillMaxHeight()
                    .background(StudioObsidian)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun GlobalEventBadge(
    text: String,
    color: Color,
    xDp: Dp,
    deletable: Boolean,
    onDelete: () -> Unit,
    onTap: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .offset(x = xDp)
            .height(20.dp)
            .padding(top = 2.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = 0.24f))
            .border(1.dp, color, RoundedCornerShape(3.dp))
            .then(if (onTap != null) Modifier.clickable { onTap() } else Modifier)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(text, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
        if (deletable) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Удалить",
                tint = Color(0xFFFF8A80),
                modifier = Modifier
                    .size(10.dp)
                    .clickable { onDelete() }
            )
        }
    }
}
