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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.midi.LearnMidiAssignment
import com.example.midi.LearnMidiTargetType
import com.example.midi.MidiControlBehavior
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlin.math.roundToInt

// ==================== 1. LEARN MIDI HARDWARE CONTROLLER DIALOG (Guide pp. 460-470) ====================

@Composable
fun LearnMidiDialog(
    assignments: List<LearnMidiAssignment>,
    isLearning: Boolean,
    pendingTarget: LearnMidiTargetType,
    preferFocusedTrack: Boolean,
    ignoreMidiNotesWhileLearning: Boolean,
    lastMidiSummary: String,
    liquidGlassEnabled: Boolean,
    onToggleLearning: () -> Unit,
    onSelectPendingTarget: (LearnMidiTargetType) -> Unit,
    onTogglePreferFocused: () -> Unit,
    onToggleIgnoreNotes: () -> Unit,
    onAddManualAssignment: (LearnMidiTargetType, Int) -> Unit,
    onUpdateAssignment: (LearnMidiAssignment) -> Unit,
    onDeleteAssignment: (String) -> Unit,
    onDeleteProjectAssignments: () -> Unit,
    onDeleteAllAssignments: () -> Unit,
    onDismiss: () -> Unit
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val editingAssignment = assignments.firstOrNull { it.id == editingId }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioAapPurple,
        cornerRadius = 24.dp,
        maxWidth = 680.dp,
        maxHeight = 680.dp,
        enabled = liquidGlassEnabled
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(16.dp)
                .testTag("learn_midi_dialog")
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editingAssignment != null) {
                        IconButton(onClick = { editingId = null }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = StudioTextPrimary)
                        }
                    } else {
                        Icon(Icons.Default.Sensors, contentDescription = null, tint = StudioAapPurple, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text(
                            text = if (editingAssignment != null) "Редактирование MIDI-назначения" else "Learn MIDI (Обучение контроллера)",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = StudioTextPrimary
                        )
                        Text("Последний сигнал: $lastMidiSummary", fontSize = 10.sp, color = StudioCyanBright)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .liquidGlassCapsule(accent = StudioAapPurple)
                                .appleBouncyClick { showMoreMenu = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "Ещё", tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
                        }
                        StudioGlassDropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            title = "Настройки Learn MIDI",
                            accentRim = StudioAapPurple
                        ) {
                            DropdownMenuItem(
                                text = { Text("Приоритет фокусной дорожки: ${if (preferFocusedTrack) "ВКЛ" else "ВЫКЛ"}", color = StudioTextPrimary) },
                                onClick = { showMoreMenu = false; onTogglePreferFocused() }
                            )
                            DropdownMenuItem(
                                text = { Text("Игнорировать MIDI-ноты при обучении: ${if (ignoreMidiNotesWhileLearning) "ВКЛ" else "ВЫКЛ"}", color = StudioTextPrimary) },
                                onClick = { showMoreMenu = false; onToggleIgnoreNotes() }
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                            DropdownMenuItem(
                                text = { Text("Удалить назначения проекта", color = StudioSoloAmber) },
                                onClick = { showMoreMenu = false; onDeleteProjectAssignments() }
                            )
                            DropdownMenuItem(
                                text = { Text("Удалить все назначения", color = StudioDangerRed) },
                                onClick = { showMoreMenu = false; onDeleteAllAssignments() }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule()
                            .appleBouncyClick(onClick = onDismiss)
                            .testTag("learn_midi_close_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (editingAssignment != null) {
                // Edit Assignment Drill-down (pp. 466-469)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Цель: ${editingAssignment.targetLabel}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright)

                    // Pinned vs Focused Track
                    LiquidSlidingPillRow(
                        options = listOf(true, false),
                        selectedIndex = if (editingAssignment.isFocusedTrack) 0 else 1,
                        onSelect = { _, foc -> onUpdateAssignment(editingAssignment.copy(isFocusedTrack = foc)) },
                        accent = StudioCyan,
                        modifier = Modifier.fillMaxWidth()
                    ) { _, foc, sel ->
                        Text(
                            text = if (foc) "Фокусная дорожка" else "Закреплено за дорожкой",
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color.White else StudioTextSecondary
                        )
                    }

                    OutlinedTextField(
                        value = editingAssignment.customMidiName,
                        onValueChange = { onUpdateAssignment(editingAssignment.copy(customMidiName = it)) },
                        label = { Text("Имя ручки/фейдера контроллера (${editingAssignment.displayMidiControl})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Режим поведения MIDI (MIDI Behavior)", fontSize = 12.sp, color = StudioTextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        MidiControlBehavior.entries.forEach { bh ->
                            val sel = editingAssignment.behavior == bh
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = StudioAapPurple)
                                    .appleBouncyClick { onUpdateAssignment(editingAssignment.copy(behavior = bh)) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) { Text(bh.label, fontSize = 11.sp, color = Color.White) }
                        }
                    }


                    // Value Range Min / Max
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Мин. диапазон: ${(editingAssignment.rangeMin * 100).roundToInt()}%", fontSize = 11.sp, color = StudioTextSecondary)
                            Slider(
                                value = editingAssignment.rangeMin,
                                onValueChange = { v -> onUpdateAssignment(editingAssignment.copy(rangeMin = v.coerceAtMost(editingAssignment.rangeMax - 0.05f).coerceAtLeast(0f))) },
                                colors = SliderDefaults.colors(thumbColor = StudioCyanBright, activeTrackColor = StudioCyan)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Макс. диапазон: ${(editingAssignment.rangeMax * 100).roundToInt()}%", fontSize = 11.sp, color = StudioTextSecondary)
                            Slider(
                                value = editingAssignment.rangeMax,
                                onValueChange = { v -> onUpdateAssignment(editingAssignment.copy(rangeMax = v.coerceAtLeast(editingAssignment.rangeMin + 0.05f).coerceAtMost(1f))) },
                                colors = SliderDefaults.colors(thumbColor = StudioCyanBright, activeTrackColor = StudioCyan)
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Инвертировать диапазон (Invert)", fontSize = 12.sp, color = StudioTextPrimary)
                        Switch(
                            checked = editingAssignment.invert,
                            onCheckedChange = { onUpdateAssignment(editingAssignment.copy(invert = it)) },
                            colors = SwitchDefaults.colors(checkedTrackColor = StudioCyan)
                        )
                    }


                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { onDeleteAssignment(editingAssignment.id); editingId = null }) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = StudioDangerRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Удалить это назначение", color = StudioDangerRed)
                    }
                }
            } else {
                // Main Learn MIDI Status Card + Target Picker + Assignments List
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCard(
                            cornerRadius = 14.dp,
                            accent = if (isLearning) StudioRecordCrimson else StudioAapPurple,
                            highlighted = isLearning
                        )
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (isLearning) StudioRecordCrimson else StudioTextSecondary)
                            )
                            Text(
                                text = if (isLearning) "ОЖИДАНИЕ MIDI CC ДЛЯ: ${pendingTarget.label}" else "Нажмите «Начать обучение» и покрутите ручку на контроллере",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isLearning) Color(0xFFFF8A80) else StudioTextPrimary
                            )
                        }
                        Text(
                            "Поддерживаются USB MIDI, Bluetooth LE MIDI и Virtual MIDI CC/Note сообщения.",
                            fontSize = 10.sp,
                            color = StudioTextSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onToggleLearning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLearning) StudioRecordCrimson else StudioAapPurple
                        ),
                        modifier = Modifier.testTag("learn_midi_toggle_btn")
                    ) {
                        Text(if (isLearning) "Стоп обучения" else "Начать обучение", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Выберите целевой параметр для привязки:", fontSize = 11.sp, color = StudioTextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    LearnMidiTargetType.entries.forEach { target ->
                        val active = target == pendingTarget
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = active, accent = StudioCyanBright)
                                .appleBouncyClick { onSelectPendingTarget(target) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(target.label, fontSize = 11.sp, color = Color.White, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Активные назначения (${assignments.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright)
                    TextButton(onClick = { onAddManualAssignment(pendingTarget, 74) }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = StudioCyanBright, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Добавить CC#74 для теста", fontSize = 11.sp, color = StudioCyanBright)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (assignments.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Пока нет назначений контроллера. Включите обучение или добавьте CC вручную.", fontSize = 12.sp, color = StudioTextSecondary)
                        }
                    } else {
                        assignments.forEach { a ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassCard(cornerRadius = 13.dp)
                                    .appleBouncyClick { editingId = a.id }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(a.targetLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                                    Text(
                                        "${if (a.isFocusedTrack) "Фокусная дорожка" else "Закреплена"} · ${a.behavior.label} · ${(a.rangeMin * 100).roundToInt()}–${(a.rangeMax * 100).roundToInt()}%",
                                        fontSize = 10.sp,
                                        color = StudioTextSecondary
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(StudioAapPurple.copy(alpha = 0.25f))
                                            .border(1.dp, StudioAapPurple, RoundedCornerShape(7.dp))
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(a.displayMidiControl, style = MonoReadoutSmall.copy(fontSize = 10.sp), color = Color.White)
                                    }
                                    IconButton(onClick = { onDeleteAssignment(a.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = StudioDangerRed, modifier = Modifier.size(16.dp))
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


