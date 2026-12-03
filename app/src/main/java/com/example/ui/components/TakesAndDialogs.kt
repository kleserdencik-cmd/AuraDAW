package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import com.example.audio.NormalizeMode
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.viewmodel.PendingSplitRequest
import com.example.viewmodel.RecordingCycleBehavior
import kotlin.math.roundToInt

/**
 * Bounce Region in Place Dialog.
 */
@Composable
fun BounceInPlaceDialog(
    defaultName: String,
    onBounce: (name: String, newTrack: Boolean, sourceBehavior: String, includeFx: Boolean, includeTail: Boolean, normalizeMode: NormalizeMode, includeVolumePanAutomation: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("${defaultName}_bip") }
    var newTrack by remember { mutableStateOf(true) }
    var sourceBehavior by remember { mutableStateOf("MUTE") }
    var includeFx by remember { mutableStateOf(true) }
    var includeTail by remember { mutableStateOf(true) }
    var includeVolumePanAuto by remember { mutableStateOf(true) }
    var normalizeMode by remember { mutableStateOf(NormalizeMode.PREVENT_OVERLOAD) }

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 480.dp,
        title = { Text("Свести регион на месте", color = StudioTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Имя аудио-региона") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Назначение (Destination)", fontSize = 11.sp, color = StudioTextSecondary)
                LiquidSlidingPillRow(
                    options = listOf(true, false),
                    selectedIndex = if (newTrack) 0 else 1,
                    onSelect = { _, v -> newTrack = v },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, v, sel ->
                    Text(if (v) "Новая дорожка" else "Текущая", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }
                Text("Исходный регион (Source)", fontSize = 11.sp, color = StudioTextSecondary)
                val sourceOpts = listOf("LEAVE" to "Оставить", "MUTE" to "Замьютить", "DELETE" to "Удалить")
                LiquidSlidingPillRow(
                    options = sourceOpts,
                    selectedIndex = sourceOpts.indexOfFirst { it.first == sourceBehavior }.coerceAtLeast(0),
                    onSelect = { _, pair -> sourceBehavior = pair.first },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, pair, sel ->
                    Text(pair.second, fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Включая эффекты (Insert FX)", fontSize = 11.sp, color = StudioTextPrimary)
                    Switch(checked = includeFx, onCheckedChange = { includeFx = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Хвост реверберации (Audio Tail)", fontSize = 11.sp, color = StudioTextPrimary)
                    Switch(checked = includeTail, onCheckedChange = { includeTail = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Автоматизация Volume/Pan", fontSize = 11.sp, color = StudioTextPrimary)
                    Switch(
                        checked = includeVolumePanAuto,
                        onCheckedChange = { includeVolumePanAuto = it },
                        modifier = Modifier.testTag("bounce_include_vol_pan_auto_switch")
                    )
                }
                Text("Нормализация", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(NormalizeMode.entries) { m ->
                        val sel = normalizeMode == m
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick { normalizeMode = m }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(m.label, fontSize = 10.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onBounce(name, newTrack, sourceBehavior, includeFx, includeTail, normalizeMode, includeVolumePanAuto) },
                colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                modifier = Modifier.testTag("confirm_bounce_in_place")
            ) { Text("Свести") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextSecondary) }
        }
    )
}

/**
 * Nondestructive Normalize Region Gain Dialog.
 */
@Composable
fun NormalizeRegionGainDialog(
    onApply: (useLoudness: Boolean, targetLevel: Float, processEqually: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var useLoudness by remember { mutableStateOf(true) }
    var targetLevel by remember { mutableFloatStateOf(-14f) }
    var processEqually by remember { mutableStateOf(false) }

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 460.dp,
        title = { Text("Нормализация громкости региона", color = StudioTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Алгоритм", fontSize = 11.sp, color = StudioTextSecondary)
                LiquidSlidingPillRow(
                    options = listOf(false, true),
                    selectedIndex = if (useLoudness) 1 else 0,
                    onSelect = { _, loud -> useLoudness = loud; targetLevel = if (loud) -14f else -1f },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, loud, sel ->
                    Text(if (loud) "Громкость (LUFS)" else "Пик (dBFS)", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }
                Text("Область", fontSize = 11.sp, color = StudioTextSecondary)
                LiquidSlidingPillRow(
                    options = listOf(false, true),
                    selectedIndex = if (processEqually) 1 else 0,
                    onSelect = { _, eq -> processEqually = eq },
                    accent = StudioCyan,
                    modifier = Modifier.fillMaxWidth()
                ) { _, eq, sel ->
                    Text(if (eq) "Одинаково (Equally)" else "Каждый отдельно", fontSize = 11.sp, color = if (sel) Color.White else StudioTextSecondary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Целевой уровень", fontSize = 11.sp, color = StudioTextSecondary)
                    Text("${targetLevel.roundToInt()} ${if (useLoudness) "LUFS" else "dB"}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioCyan)
                }
                Slider(
                    value = targetLevel,
                    onValueChange = { targetLevel = it },
                    valueRange = if (useLoudness) -36f..-6f else -24f..0f,
                    colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(useLoudness, targetLevel, processEqually) },
                colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                modifier = Modifier.testTag("confirm_normalize_gain")
            ) { Text("Применить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextSecondary) } }
    )
}

/**
 * Recording Settings Dialog (Cycle On/Off MIDI overlap behavior).
 */
@Composable
fun RecordingSettingsDialog(
    cycleOnBehavior: RecordingCycleBehavior,
    cycleOffBehavior: RecordingCycleBehavior,
    onSave: (RecordingCycleBehavior, RecordingCycleBehavior) -> Unit,
    onDismiss: () -> Unit
) {
    var cycleOn by remember { mutableStateOf(cycleOnBehavior) }
    var cycleOff by remember { mutableStateOf(cycleOffBehavior) }

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 460.dp,
        title = { Text("Настройки записи MIDI", color = StudioTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Запись с включённым циклом (Cycle On)", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(RecordingCycleBehavior.entries) { b ->
                        val sel = cycleOn == b
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick { cycleOn = b }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(b.label, fontSize = 10.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
                Text("Перекрывающаяся запись (Cycle Off)", fontSize = 11.sp, color = StudioTextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(RecordingCycleBehavior.entries) { b ->
                        val sel = cycleOff == b
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = sel, accent = StudioCyan)
                                .appleBouncyClick { cycleOff = b }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(b.label, fontSize = 10.sp, color = if (sel) Color.White else StudioTextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(cycleOn, cycleOff); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextSecondary) } }
    )
}

/**
 * Overlapping MIDI Notes Split Confirmation Dialog: Keep / Shorten / Split.
 */
@Composable
fun OverlappingNotesSplitDialog(
    request: PendingSplitRequest,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioLoopIndigo,
        title = { Text("Пересекающиеся MIDI-ноты", color = StudioTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Линия разреза проходит через звучащие MIDI-ноты. Как обработать их?",
                fontSize = 12.sp,
                color = StudioTextSecondary
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onChoose("KEEP") }) { Text("Оставить", color = StudioTextPrimary) }
                TextButton(onClick = { onChoose("SHORTEN") }) { Text("Укоротить", color = StudioLoopIndigo) }
                Button(onClick = { onChoose("SPLIT") }, colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)) {
                    Text("Разрезать")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = StudioTextMuted) } }
    )
}
