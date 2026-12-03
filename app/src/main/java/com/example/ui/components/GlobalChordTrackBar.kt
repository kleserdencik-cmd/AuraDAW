package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordAnalyzer
import com.example.audio.ChordProgressionPreset
import com.example.data.ChordItemEntity
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.ProjectEntity
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule

/**
 * Collapsible Logic Pro Global Tracks Area (Signature Track + Chord Track, Guide pp. 150-163).
 */
@Composable
fun GlobalChordTrackBar(
    project: ProjectEntity,
    chords: List<ChordItemEntity>,
    selectedChordIds: Set<Long>,
    showSignatureTrack: Boolean,
    showChordsTrack: Boolean,
    headerWidthDp: Dp,
    pixelsPerBeat: Float,
    timelineScrollState: ScrollState,
    playheadBeat: Double,
    onOpenSignaturesDialog: () -> Unit,
    onAddChordAtPlayhead: () -> Unit,
    onSelectChord: (Long, Boolean) -> Unit,
    onEditChord: (Long) -> Unit,
    onPreviewChord: (ChordItemEntity) -> Unit,
    onApplyProgression: (ChordProgressionPreset) -> Unit,
    onGroupSelectedChords: () -> Unit,
    onUngroupSelectedChords: () -> Unit,
    onScaleRhythm: (Double) -> Unit,
    onAnalyzeKeySignature: () -> Unit,
    onDeleteSelectedChords: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showChordMenu by remember { mutableStateOf(false) }
    val beatsPerBar = project.timeSigNumerator.coerceIn(2, 12)
    val totalBeats = (project.projectEndBars.coerceIn(16, 128) * beatsPerBar).toFloat()
    val totalWidthDp = (totalBeats * pixelsPerBeat / 2.5f).coerceAtLeast(800f).dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioObsidian)
            .border(0.5.dp, StudioBorder)
    ) {
        // 1. Global Signature Track (Key & Time Signature)
        if (showSignatureTrack) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(StudioGraphite),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .width(headerWidthDp)
                        .fillMaxHeight()
                        .background(StudioPanel)
                        .border(0.5.dp, StudioBorder)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Signature", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = StudioTextSecondary)
                    Text(
                        "${project.timeSigNumerator}/${project.timeSigDenominator} • ${MUSICAL_KEY_ROOTS[project.keyRoot.mod(12)]}${if (project.keyIsMinor) "m" else ""}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = StudioCyan
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onOpenSignaturesDialog() }
                        .padding(horizontal = 10.dp)
                        .testTag("global_signature_lane"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        "Размер ${project.timeSigNumerator}/${project.timeSigDenominator}   |   Тональность ${MUSICAL_KEY_ROOTS[project.keyRoot.mod(12)]} ${if (project.keyIsMinor) "Minor" else "Major"}  (нажмите для изменения)",
                        fontSize = 10.sp,
                        color = StudioTextSecondary
                    )
                }
            }
        }

        // 2. Global Chord Track (Guide pp. 152-163)
        if (showChordsTrack) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(Color(0xFF141820)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Chord Track Header
                Row(
                    modifier = Modifier
                        .width(headerWidthDp)
                        .fillMaxHeight()
                        .background(StudioPanel)
                        .border(0.5.dp, StudioBorder)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Chords", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioLoopIndigo)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(StudioCyan.copy(alpha = 0.25f))
                                .clickable { onAddChordAtPlayhead() }
                                .testTag("global_chord_add_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Добавить аккорд", tint = StudioCyan, modifier = Modifier.size(14.dp))
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(StudioPanelHigh)
                                    .clickable { showChordMenu = true }
                                    .testTag("global_chord_menu_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MoreHoriz, contentDescription = "Меню Chord Track", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                            }
                            StudioGlassDropdownMenu(
                                expanded = showChordMenu,
                                onDismissRequest = { showChordMenu = false },
                                title = "Chord Track",
                                accentRim = StudioCyan
                            ) {
                                Text(
                                    "Прогрессии аккордов",
                                    fontSize = 10.sp,
                                    color = StudioTextMuted,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                                ChordAnalyzer.PROGRESSIONS.forEach { preset ->
                                    DropdownMenuItem(
                                        text = { Text(preset.label, fontSize = 12.sp, color = StudioTextPrimary) },
                                        onClick = { showChordMenu = false; onApplyProgression(preset) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Группировать выбранные", fontSize = 12.sp, color = StudioCyan) },
                                    onClick = { showChordMenu = false; onGroupSelectedChords() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Разгруппировать", fontSize = 12.sp, color = StudioTextSecondary) },
                                    onClick = { showChordMenu = false; onUngroupSelectedChords() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Ускорить ритм (÷2)", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showChordMenu = false; onScaleRhythm(0.5) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Замедлить ритм (×2)", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { showChordMenu = false; onScaleRhythm(2.0) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Определить тональность по аккордам", fontSize = 12.sp, color = StudioPlayGreen) },
                                    onClick = { showChordMenu = false; onAnalyzeKeySignature() }
                                )
                                if (selectedChordIds.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Удалить выбранные", fontSize = 12.sp, color = StudioDangerRed) },
                                        onClick = { showChordMenu = false; onDeleteSelectedChords() }
                                    )
                                }
                            }
                        }
                    }
                }

                // Scrollable Chord Timeline synced with ArrangerTimelineCanvas scroll!
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(timelineScrollState)
                ) {
                    Box(modifier = Modifier.width(totalWidthDp).fillMaxHeight()) {
                        if (chords.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 12.dp)
                                    .clickable { onAddChordAtPlayhead() },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    "Нажмите + чтобы добавить аккорд на Chord Track или выберите прогрессию в меню •••",
                                    fontSize = 11.sp,
                                    color = StudioTextMuted
                                )
                            }
                        } else {
                            // Convert beats to dp approximating pixelsPerBeat (density ~2.5)
                            val dpPerBeat = (pixelsPerBeat / 2.5f).coerceAtLeast(16f)
                            chords.forEach { chord ->
                                val isSelected = chord.id in selectedChordIds
                                val leftDp = (chord.startBeat.toFloat() * dpPerBeat).dp
                                val widthDp = (chord.lengthBeats.toFloat() * dpPerBeat).coerceAtLeast(36f).dp
                                val grouped = chord.groupId != null
                                Box(
                                    modifier = Modifier
                                        .offset(x = leftDp)
                                        .width(widthDp)
                                        .fillMaxHeight()
                                        .padding(vertical = 3.dp, horizontal = 1.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(
                                            when {
                                                isSelected -> StudioCyan.copy(alpha = 0.45f)
                                                grouped -> StudioAapPurple.copy(alpha = 0.30f)
                                                else -> StudioPanelHigh
                                            }
                                        )
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) StudioCyan else if (grouped) StudioAapPurple else StudioBorder,
                                            shape = RoundedCornerShape(5.dp)
                                        )
                                        .clickable {
                                            if (isSelected) {
                                                onEditChord(chord.id)
                                            } else {
                                                onSelectChord(chord.id, false)
                                                onPreviewChord(chord)
                                            }
                                        }
                                        .padding(horizontal = 6.dp)
                                        .testTag("global_chord_tile_${chord.id}"),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = chord.displaySymbol,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = StudioTextPrimary,
                                            maxLines = 1
                                        )
                                        if (chord.loopTotalBeats > chord.lengthBeats) {
                                            Text("↻", fontSize = 10.sp, color = StudioLoopIndigo)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Logic Pro Edit Chord Dialog (Guide pp. 154-156):
 * Text input (e.g. Cmaj7/G), Root/Quality/Extensions/Bass pickers, Preview & Use MIDI Input toggle.
 */
@Composable
fun EditChordDialog(
    chord: ChordItemEntity,
    midiCaptureActive: Boolean,
    onToggleMidiCapture: () -> Unit,
    onPreview: (ChordItemEntity) -> Unit,
    onSave: (ChordItemEntity) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var symbolText by remember(chord.id, chord.rootPitch, chord.quality, chord.extensions, chord.bassPitch) {
        mutableStateOf(chord.displaySymbol)
    }
    var root by remember(chord.id, chord.rootPitch) { mutableIntStateOf(chord.rootPitch) }
    var quality by remember(chord.id, chord.quality) { mutableStateOf(chord.quality) }
    var extension by remember(chord.id, chord.extensions) { mutableStateOf(chord.extensions) }
    var bass by remember(chord.id, chord.bassPitch) { mutableStateOf(chord.bassPitch) }
    var lengthBeats by remember(chord.id) { mutableStateOf(chord.lengthBeats) }

    val draft = chord.copy(
        rootPitch = root,
        quality = quality,
        extensions = extension,
        bassPitch = bass,
        lengthBeats = lengthBeats
    )

    val qualities = listOf("Maj", "Min", "Dim", "Aug", "Sus4", "Sus2", "5")
    val extensions = listOf("", "7", "maj7", "6", "9", "add9", "11", "13")

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 500.dp,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Аккорд: ${draft.displaySymbol}", color = StudioTextPrimary, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = midiCaptureActive, accent = StudioPlayGreen)
                        .appleBouncyClick { onToggleMidiCapture() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("edit_chord_midi_input_toggle")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Piano, contentDescription = null, tint = if (midiCaptureActive) StudioPlayGreen else StudioTextSecondary, modifier = Modifier.size(14.dp))
                        Text("MIDI Input", fontSize = 11.sp, color = if (midiCaptureActive) StudioPlayGreen else StudioTextSecondary)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = symbolText,
                    onValueChange = { input ->
                        symbolText = input
                        val parsed = ChordAnalyzer.parseChordSymbol(input)
                        if (parsed != null) {
                            root = parsed.rootPitch
                            quality = parsed.quality
                            extension = parsed.extensions
                            bass = parsed.bassPitch
                        }
                    },
                    label = { Text("Символ аккорда (напр. Dm7, Cmaj7/G, F#9)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_chord_symbol_input")
                )

                Text("Тоника", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items((0..11).toList()) { r ->
                        val sel = root == r
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick {
                                    root = r
                                    symbolText = draft.copy(rootPitch = r).displaySymbol
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(MUSICAL_KEY_ROOTS[r], fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }

                Text("Качество / Надстройка", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(qualities) { q ->
                        val sel = quality == q
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioAapPurple)
                                .appleBouncyClick {
                                    quality = q
                                    symbolText = draft.copy(quality = q).displaySymbol
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(q, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(extensions) { ext ->
                        val sel = extension == ext
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioLoopIndigo)
                                .appleBouncyClick {
                                    extension = ext
                                    symbolText = draft.copy(extensions = ext).displaySymbol
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(if (ext.isEmpty()) "Тризвучие" else ext, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }

                Text("Бас (/Slash) и длительность", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item {
                        val sel = bass == null
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick { bass = null; symbolText = draft.copy(bassPitch = null).displaySymbol }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Без слэша", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                    items((0..11).toList()) { b ->
                        val sel = bass == b
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick { bass = b; symbolText = draft.copy(bassPitch = b).displaySymbol }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("/${MUSICAL_KEY_ROOTS[b]}", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1.0 to "1 доля", 2.0 to "2 доли", 4.0 to "1 такт", 8.0 to "2 такта").forEach { (len, lbl) ->
                        val sel = lengthBeats == len
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioPlayGreen)
                                .appleBouncyClick { lengthBeats = len }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onPreview(draft) }) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = StudioPlayGreen, modifier = Modifier.size(16.dp))
                    Text("Звук", color = StudioPlayGreen)
                }
                Button(onClick = { onSave(draft) }, colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)) {
                    Text("Применить")
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Удалить", color = StudioDangerRed) }
                TextButton(onClick = onDismiss) { Text("Закрыть", color = StudioTextSecondary) }
            }
        }
    )
}
