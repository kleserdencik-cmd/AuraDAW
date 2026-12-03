package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordAnalyzer
import com.example.data.CellQuantizeStart
import com.example.data.CellTriggerMode
import com.example.data.LiveLoopSceneEntity
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.MidiNoteEntity
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

/**
 * Logic Pro for iPad Note Inspector (Guide pp. 245-249):
 * - Time Quantize (grid + strength)
 * - Scale Quantize (12 Keys x 27 Scales)
 * - Note Details: Mute, Lock Time Position, Position, Length, MIDI Channel (1..16),
 *   Pitch, Velocity, Release Velocity (Off / 1..127), Articulation ID (Off / 1..255)
 */
@Composable
fun NoteInspectorSection(
    selectedNotes: List<MidiNoteEntity>,
    scaleRoot: Int,
    scaleName: String,
    onQuantizeTime: (Double, Int) -> Unit,
    onQuantizeScale: (Int, String) -> Unit,
    onUpdateNotes: ((MidiNoteEntity) -> MidiNoteEntity) -> Unit
) {
    val primary = selectedNotes.firstOrNull()
    var qStrength by remember { mutableIntStateOf(100) }
    var keyMenuOpen by remember { mutableStateOf(false) }
    var scaleMenuOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (selectedNotes.isEmpty()) "Инспектор нот (выберите ноты в Piano Roll)"
            else "Инспектор нот (${selectedNotes.size})",
            color = StudioCyanBright,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        // Time Quantize
        InspectorSubCard(title = "Квантизация ритма") {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("1/4" to 1.0, "1/8" to 0.5, "1/16" to 0.25, "1/32" to 0.125, "1/8T" to (1.0 / 3.0), "1/16T" to (1.0 / 6.0)).forEach { (lbl, b) ->
                    EditorChipButton(lbl, false, StudioCyan, onClick = { onQuantizeTime(b, qStrength) })
                }
            }
            Text("Сила квантизации: $qStrength%", color = StudioTextSecondary, fontSize = 10.sp)
            Slider(
                value = qStrength.toFloat(),
                onValueChange = { qStrength = it.toInt() },
                valueRange = 10f..100f,
                modifier = Modifier.height(24.dp),
                colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
            )
        }

        // Scale Quantize (12 Keys x 27 Scales - Guide p. 246)
        InspectorSubCard(title = "Привязка к ладу (27 ладов)") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    EditorChipButton("Тон.: ${MUSICAL_KEY_ROOTS[scaleRoot.coerceIn(0, 11)]}", true, StudioPlayGreen, onClick = { keyMenuOpen = true })
                    StudioGlassDropdownMenu(
                        expanded = keyMenuOpen,
                        onDismissRequest = { keyMenuOpen = false },
                        title = "Тональность",
                        accentRim = StudioPlayGreen
                    ) {
                        MUSICAL_KEY_ROOTS.forEachIndexed { idx, name ->
                            DropdownMenuItem(text = { Text(name, color = StudioTextPrimary) }, onClick = { onQuantizeScale(idx, scaleName); keyMenuOpen = false })
                        }
                    }
                }
                Box {
                    EditorChipButton(scaleName, true, StudioSoloAmber, onClick = { scaleMenuOpen = true })
                    StudioGlassDropdownMenu(
                        expanded = scaleMenuOpen,
                        onDismissRequest = { scaleMenuOpen = false },
                        title = "Лад (27 ладов)",
                        accentRim = StudioSoloAmber
                    ) {
                        ChordAnalyzer.ALL_SCALES.keys.forEach { sc ->
                            DropdownMenuItem(text = { Text(sc, color = StudioTextPrimary) }, onClick = { onQuantizeScale(scaleRoot, sc); scaleMenuOpen = false })
                        }
                    }
                }
            }
            Button(
                onClick = { onQuantizeScale(scaleRoot, scaleName) },
                modifier = Modifier.fillMaxWidth().height(32.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioPlayGreen)
            ) { Text("Применить к ладу", color = StudioObsidian, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }

        // Note Details (Guide p. 248-249)
        if (primary != null) {
            InspectorSubCard(title = "Параметры ноты") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Заглушить ноту", color = StudioTextPrimary, fontSize = 11.sp)
                    Switch(checked = primary.isMuted, onCheckedChange = { m -> onUpdateNotes { it.copy(isMuted = m) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Зафиксировать позицию", color = StudioTextPrimary, fontSize = 11.sp)
                    Switch(checked = primary.isPositionLocked, onCheckedChange = { l -> onUpdateNotes { it.copy(isPositionLocked = l) } })
                }
                Text("Высота: ${ChordAnalyzer.midiPitchToName(primary.pitch)} (${primary.pitch})", color = StudioTextSecondary, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    EditorChipButton("-12", false, StudioCyan, onClick = { onUpdateNotes { it.copy(pitch = (it.pitch - 12).coerceAtLeast(0)) } })
                    EditorChipButton("-1", false, StudioCyan, onClick = { onUpdateNotes { it.copy(pitch = (it.pitch - 1).coerceAtLeast(0)) } })
                    EditorChipButton("+1", false, StudioCyan, onClick = { onUpdateNotes { it.copy(pitch = (it.pitch + 1).coerceAtMost(127)) } })
                    EditorChipButton("+12", false, StudioCyan, onClick = { onUpdateNotes { it.copy(pitch = (it.pitch + 12).coerceAtMost(127)) } })
                }
                Text("Velocity: ${primary.velocity}", color = StudioTextSecondary, fontSize = 10.sp)
                Slider(
                    value = primary.velocity.toFloat(),
                    onValueChange = { v -> onUpdateNotes { it.copy(velocity = v.toInt().coerceIn(1, 127)) } },
                    valueRange = 1f..127f,
                    modifier = Modifier.height(24.dp)
                )
                Text("MIDI-канал: ${primary.midiChannel}", color = StudioTextSecondary, fontSize = 10.sp)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    (1..16).forEach { ch ->
                        EditorChipButton("$ch", primary.midiChannel == ch, StudioCyan, onClick = { onUpdateNotes { it.copy(midiChannel = ch) } })
                    }
                }
            }
        }
    }
}

/**
 * Logic Pro for iPad Scene Inspector (Guide pp. 204-205):
 * - Scene Name (supports `##` batch-numbering token)
 * - Trigger Mode (Start/Stop, Momentary, Retrigger) & Quantize Start
 * - Scene Actions (Copy Playing Cells Here, Move Left/Right, Duplicate, Insert Empty, Delete)
 */
@Composable
fun SceneInspectorSection(
    sceneIndex: Int,
    scene: LiveLoopSceneEntity?,
    onRenameScenes: (String) -> Unit,
    onUpdateSceneSettings: (Int, CellTriggerMode?, CellQuantizeStart?) -> Unit,
    onCopyPlayingCellsHere: (Int) -> Unit,
    onReorderScene: (Int, Int) -> Unit,
    onDuplicateScene: (Int) -> Unit,
    onInsertEmptyScene: (Int) -> Unit,
    onDeleteScene: (Int) -> Unit
) {
    var nameInput by remember(sceneIndex, scene?.name) { mutableStateOf(scene?.name ?: "Сцена ${sceneIndex + 1}") }
    var qMenuOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Инспектор сцены • Сцена ${sceneIndex + 1}", color = StudioPlayGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)

        InspectorSubCard(title = "Название (используйте ## для нумерации)") {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onRenameScenes(nameInput) },
                modifier = Modifier.fillMaxWidth().height(32.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
            ) { Text("Применить имя", fontSize = 11.sp) }
        }

        InspectorSubCard(title = "Запуск сцены") {
            Text("Режим запуска", color = StudioTextSecondary, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CellTriggerMode.entries.forEach { tm ->
                    EditorChipButton(
                        tm.label,
                        (scene?.triggerModeEnum ?: CellTriggerMode.START_STOP) == tm,
                        StudioPlayGreen,
                        onClick = { onUpdateSceneSettings(sceneIndex, tm, null) }
                    )
                }
            }
            Box {
                EditorChipButton(
                    "Квантизация старта: ${(scene?.qStartEnum ?: CellQuantizeStart.GLOBAL).label} ▾",
                    true,
                    StudioSoloAmber,
                    onClick = { qMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = qMenuOpen,
                    onDismissRequest = { qMenuOpen = false },
                    title = "Квантизация старта",
                    accentRim = StudioSoloAmber
                ) {
                    CellQuantizeStart.entries.forEach { q ->
                        DropdownMenuItem(text = { Text(q.label, color = StudioTextPrimary) }, onClick = { onUpdateSceneSettings(sceneIndex, null, q); qMenuOpen = false })
                    }
                }
            }
        }

        InspectorSubCard(title = "Действия со сценой") {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                EditorChipButton("Копировать играющие ячейки сюда", true, StudioPlayGreen, onClick = { onCopyPlayingCellsHere(sceneIndex) })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorChipButton("← Влево", false, StudioCyan, onClick = { onReorderScene(sceneIndex, -1) })
                    EditorChipButton("Вправо →", false, StudioCyan, onClick = { onReorderScene(sceneIndex, 1) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorChipButton("Дублировать", false, StudioSoloAmber, onClick = { onDuplicateScene(sceneIndex) })
                    EditorChipButton("+ Пустая", false, StudioCyanBright, onClick = { onInsertEmptyScene(sceneIndex) })
                }
                EditorChipButton("Удалить сцену", false, StudioDangerRed, onClick = { onDeleteScene(sceneIndex) })
            }
        }
    }
}



@Composable
private fun InspectorSubCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioPanelHigh)
            .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, color = StudioTextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}
