package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordAnalyzer
import com.example.audio.CustomChordSpec
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule

/**
 * Upgraded Logic Pro Chord Strips & Guitar Strips Play Surfaces (Guide pp. 101-103):
 * - Chord Strips: multi-touch upper voicing zones + lower bass note zone + Sustain Lock + Edit Custom Chords
 * - Guitar Strips: 6 vertical strings with individual tap, vertical strum gesture, top full chord,
 *   left/right mute edges, and shared Custom Chord editing
 */
@Composable
fun ChordStripsPlaySurface(
    strips: List<CustomChordSpec>,
    editMode: Boolean,
    sustainActive: Boolean,
    sustainLocked: Boolean,
    onToggleEditMode: () -> Unit,
    onUpdateStrip: (Int, CustomChordSpec) -> Unit,
    onResetStripsToKey: () -> Unit,
    onSustainChange: (Boolean) -> Unit,
    onToggleSustainLock: () -> Unit,
    onTriggerChord: (List<Int>, Long) -> Unit,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header strip: Sustain + Edit Chords + Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sustainActive) StudioCyan else StudioPanelHigh)
                        .border(1.dp, if (sustainActive) StudioCyan else StudioBorder, RoundedCornerShape(6.dp))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                onSustainChange(true)
                                do {
                                    val ev = awaitPointerEvent()
                                } while (ev.changes.any { it.pressed })
                                onSustainChange(false)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("chord_strips_sustain_button")
                ) {
                    Text(
                        "Sustain",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (sustainActive) Color.White else StudioTextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sustainLocked) StudioSoloAmber.copy(alpha = 0.25f) else StudioPanelHigh)
                        .border(1.dp, if (sustainLocked) StudioSoloAmber else StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onToggleSustainLock() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("chord_strips_sustain_lock")
                ) {
                    Icon(
                        if (sustainLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Закрепить Sustain",
                        tint = if (sustainLocked) StudioSoloAmber else StudioTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioPanelHigh)
                        .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onResetStripsToKey() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("chord_strips_reset_key")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = StudioTextSecondary, modifier = Modifier.size(13.dp))
                        Text("По тональности", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (editMode) StudioCyan else StudioPanelHigh)
                        .border(1.dp, if (editMode) StudioCyan else StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onToggleEditMode() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("chord_strips_edit_mode")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Редактировать аккорды",
                            tint = if (editMode) Color.White else StudioTextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            if (editMode) "Готово" else "Править",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (editMode) Color.White else StudioTextSecondary
                        )
                    }
                }
            }
        }

        // 8 Chord Strips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            strips.forEachIndexed { idx, spec ->
                val isEmpty = spec.isEmpty
                var pressedZone by remember { mutableIntStateOf(-1) }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isEmpty) StudioGraphite.copy(alpha = 0.45f) else StudioPanel)
                        .border(
                            width = if (editMode) 1.5.dp else 1.dp,
                            color = when {
                                editMode -> StudioCyan
                                pressedZone >= 0 -> StudioPlayGreen
                                else -> StudioBorder
                            },
                            shape = RoundedCornerShape(8.dp)
                        )
                        .testTag("chord_strip_$idx")
                ) {
                    // Header label
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (editMode) StudioCyan.copy(alpha = 0.2f) else StudioPanelHigh)
                            .clickable(enabled = editMode) { editingIndex = idx }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isEmpty) (if (editMode) "+ Аккорд" else "—") else spec.displaySymbol,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isEmpty) StudioTextMuted else StudioTextPrimary,
                            maxLines = 1
                        )
                    }

                    if (editMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { editingIndex = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.height(4.dp))
                                Text("Настроить", fontSize = 10.sp, color = StudioCyan)
                            }
                        }
                    } else if (!isEmpty) {
                        // Upper Chord Voicing area (3 subtle height zones: High / Mid / Low inversion)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.68f)
                                .pointerInput(spec) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val normY = (down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val zone = if (normY < 0.33f) 2 else if (normY < 0.66f) 1 else 0
                                        pressedZone = zone
                                        val baseOctave = 48 + zone * 6
                                        val notes = ChordAnalyzer.specToVoicing(spec, baseOctave)
                                        onTriggerChord(notes, 0L)
                                        do {
                                            val ev = awaitPointerEvent()
                                        } while (ev.changes.any { it.pressed })
                                        pressedZone = -1
                                    }
                                }
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            if (pressedZone == 2) StudioCyan.copy(alpha = 0.35f) else StudioPanelHigh.copy(alpha = 0.6f),
                                            if (pressedZone == 1) StudioCyan.copy(alpha = 0.35f) else StudioPanel,
                                            if (pressedZone == 0) StudioCyan.copy(alpha = 0.35f) else StudioGraphite
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("Hi", fontSize = 9.sp, color = StudioTextMuted)
                                Text("Mid", fontSize = 9.sp, color = StudioTextSecondary)
                                Text("Low", fontSize = 9.sp, color = StudioTextMuted)
                            }
                        }

                        // Divider
                        Box(Modifier.fillMaxWidth().height(1.dp).background(StudioBorder))

                        // Lower Bass Note area (multi-touch ready)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.32f)
                                .background(if (pressedZone == 9) StudioLoopIndigo.copy(alpha = 0.35f) else StudioObsidian.copy(alpha = 0.7f))
                                .pointerInput(spec) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        pressedZone = 9
                                        val bassMidi = ChordAnalyzer.specToBassMidi(spec)
                                        onNoteOn(bassMidi, 108)
                                        do {
                                            val ev = awaitPointerEvent()
                                        } while (ev.changes.any { it.pressed })
                                        pressedZone = -1
                                        if (!sustainLocked && !sustainActive) onNoteOff(bassMidi)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val bassLabel = MUSICAL_KEY_ROOTS[(spec.bassPitch ?: spec.rootPitch).mod(12)]
                            Text(
                                "Bass $bassLabel",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StudioLoopIndigo
                            )
                        }
                    }
                }
            }
        }
    }

    editingIndex?.let { idx ->
        val current = strips.getOrNull(idx) ?: return@let
        CustomChordStripEditorDialog(
            index = idx,
            spec = current,
            onDismiss = { editingIndex = null },
            onPreview = { s -> onTriggerChord(ChordAnalyzer.specToVoicing(s, 54), 18L) },
            onSave = { updated ->
                onUpdateStrip(idx, updated)
                editingIndex = null
            }
        )
    }
}

@Composable
fun GuitarStripsPlaySurface(
    strips: List<CustomChordSpec>,
    editMode: Boolean,
    onToggleEditMode: () -> Unit,
    onUpdateStrip: (Int, CustomChordSpec) -> Unit,
    onResetStripsToKey: () -> Unit,
    onTriggerChord: (List<Int>, Long) -> Unit,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Гитарные полосы: тап по заголовку = аккорд • свайп по струнам = бой • края = мьют",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioPanelHigh)
                        .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onResetStripsToKey() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text("Сброс", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (editMode) StudioCyan else StudioPanelHigh)
                        .border(1.dp, if (editMode) StudioCyan else StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onToggleEditMode() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("guitar_strips_edit_mode")
                ) {
                    Text(
                        if (editMode) "Готово" else "Править",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (editMode) Color.White else StudioTextSecondary
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Left Mute area (Guide p. 102)
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioGraphite)
                    .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                    .clickable {
                        // Percussive muted palm-chuck
                        onNoteOn(40, 42)
                        onNoteOff(40)
                    }
                    .testTag("guitar_strips_mute_left"),
                contentAlignment = Alignment.Center
            ) {
                Text("M\nU\nT\nE", fontSize = 9.sp, lineHeight = 11.sp, color = StudioTextMuted, textAlign = TextAlign.Center)
            }

            // 8 Guitar Strips with 6 interactive strings each
            strips.forEachIndexed { idx, spec ->
                var lastPluckedString by remember { mutableIntStateOf(-1) }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF211812)) // Warm acoustic fretboard wood dark tint
                        .border(1.dp, if (editMode) StudioCyan else Color(0xFF4A3628), RoundedCornerShape(8.dp))
                        .testTag("guitar_strip_$idx")
                ) {
                    // Top header: Tap to strum full chord (or edit in Edit Mode)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (editMode) StudioCyan.copy(alpha = 0.25f) else Color(0xFF33241B))
                            .clickable {
                                if (editMode) {
                                    editingIndex = idx
                                } else if (!spec.isEmpty) {
                                    onTriggerChord(ChordAnalyzer.specToGuitarVoicing(spec), 24L)
                                }
                            }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (spec.isEmpty) (if (editMode) "+" else "—") else spec.displaySymbol,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (spec.isEmpty) StudioTextMuted else Color(0xFFFDE6C4),
                            maxLines = 1
                        )
                    }

                    if (!spec.isEmpty && !editMode) {
                        val guitarNotes = remember(spec) { ChordAnalyzer.specToGuitarVoicing(spec) }
                        // Interactive 6-string strum area
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(guitarNotes) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val totalStrings = guitarNotes.size.coerceAtLeast(1)
                                        fun stringIdxForY(y: Float): Int =
                                            ((y / size.height.coerceAtLeast(1)) * totalStrings).toInt().coerceIn(0, totalStrings - 1)
                                        var currentIdx = stringIdxForY(down.position.y)
                                        lastPluckedString = currentIdx
                                        onNoteOn(guitarNotes[currentIdx], 100)
                                        do {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.pressed }
                                            if (ch != null) {
                                                val nextIdx = stringIdxForY(ch.position.y)
                                                if (nextIdx != currentIdx) {
                                                    onNoteOff(guitarNotes[currentIdx])
                                                    currentIdx = nextIdx
                                                    lastPluckedString = currentIdx
                                                    onNoteOn(guitarNotes[currentIdx], 98)
                                                }
                                            }
                                        } while (ev.changes.any { it.pressed })
                                        onNoteOff(guitarNotes[currentIdx])
                                        lastPluckedString = -1
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(vertical = 6.dp),
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                guitarNotes.forEachIndexed { sIdx, _ ->
                                    val thickness = (1.2f + sIdx * 0.35f).dp
                                    val active = lastPluckedString == sIdx
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp)
                                            .height(thickness)
                                            .background(if (active) StudioLoopIndigo else Color(0xFFD6B98C).copy(alpha = 0.72f))
                                    )
                                }
                            }
                        }
                    } else if (editMode) {
                        Box(
                            modifier = Modifier.fillMaxSize().clickable { editingIndex = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Right Mute area
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioGraphite)
                    .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                    .clickable {
                        onNoteOn(40, 42)
                        onNoteOff(40)
                    }
                    .testTag("guitar_strips_mute_right"),
                contentAlignment = Alignment.Center
            ) {
                Text("M\nU\nT\nE", fontSize = 9.sp, lineHeight = 11.sp, color = StudioTextMuted, textAlign = TextAlign.Center)
            }
        }
    }

    editingIndex?.let { idx ->
        val current = strips.getOrNull(idx) ?: return@let
        CustomChordStripEditorDialog(
            index = idx,
            spec = current,
            onDismiss = { editingIndex = null },
            onPreview = { s -> onTriggerChord(ChordAnalyzer.specToGuitarVoicing(s), 22L) },
            onSave = { updated ->
                onUpdateStrip(idx, updated)
                editingIndex = null
            }
        )
    }
}

@Composable
fun CustomChordStripEditorDialog(
    index: Int,
    spec: CustomChordSpec,
    onDismiss: () -> Unit,
    onPreview: (CustomChordSpec) -> Unit,
    onSave: (CustomChordSpec) -> Unit
) {
    var root by remember { mutableIntStateOf(spec.rootPitch) }
    var quality by remember { mutableStateOf(spec.quality) }
    var extension by remember { mutableStateOf(spec.extension) }
    var bass by remember { mutableStateOf(spec.bassPitch) }
    var isEmpty by remember { mutableStateOf(spec.isEmpty) }

    val draft = CustomChordSpec(root, quality, extension, bass, isEmpty)
    val qualities = listOf("Maj", "Min", "Dim", "Aug", "Sus4", "Sus2", "5")
    val extensions = listOf("", "7", "maj7", "6", "9", "add9", "11", "13")

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 480.dp,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = StudioCyan)
                Text(
                    "Полоса аккорда #${index + 1}: ${if (isEmpty) "Пусто" else draft.displaySymbol}",
                    color = StudioTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Пустая полоса (Empty Chord)", color = StudioTextSecondary, style = MaterialTheme.typography.bodySmall)
                    Switch(checked = isEmpty, onCheckedChange = { isEmpty = it })
                }

                if (!isEmpty) {
                    Text("Тоника (Root)", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items((0..11).toList()) { r ->
                            val sel = root == r
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                    .appleBouncyClick { root = r }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(MUSICAL_KEY_ROOTS[r], fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.White else StudioTextSecondary)
                            }
                        }
                    }

                    Text("Тип (Quality)", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(qualities) { q ->
                            val sel = quality == q
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioLoopIndigo)
                                    .appleBouncyClick { quality = q }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(q, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                            }
                        }
                    }

                    Text("Надстройка (Extension)", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(extensions) { ext ->
                            val sel = extension == ext
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioSoloAmber)
                                    .appleBouncyClick { extension = ext }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(if (ext.isEmpty()) "None" else ext, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                            }
                        }
                    }

                    Text("Басовая нота (Slash Bass)", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        item {
                            val sel = bass == null
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                    .appleBouncyClick { bass = null }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Root", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                            }
                        }
                        items((0..11).toList()) { b ->
                            val sel = bass == b
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                    .appleBouncyClick { bass = b }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("/${MUSICAL_KEY_ROOTS[b]}", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isEmpty) {
                    TextButton(onClick = { onPreview(draft) }) {
                        Text("Прослушать", color = StudioPlayGreen)
                    }
                }
                Button(
                    onClick = { onSave(draft) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
                ) {
                    Text("Сохранить")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextSecondary) }
        }
    )
}
