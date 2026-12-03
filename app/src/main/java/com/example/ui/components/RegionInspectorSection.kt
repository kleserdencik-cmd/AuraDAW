package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CellAtRecEndMode
import com.example.data.CellPlayFromMode
import com.example.data.CellQLoopStart
import com.example.data.CellQuantizeStart
import com.example.data.CellRecLengthMode
import com.example.data.CellRecordMode
import com.example.data.CellTriggerMode
import com.example.data.ChordItemEntity
import com.example.data.ClipWithNotes
import com.example.data.DefaultRegionType
import com.example.data.FadeOutType
import com.example.data.LiveLoopCellEntity
import com.example.data.MidiClipEntity
import com.example.data.PitchSourceMode
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TrackColorPalette
import com.example.viewmodel.CellDefaultsConfig
import kotlin.math.roundToInt

/**
 * Full Logic Pro Region Inspector, Cell Inspector, Chord Inspector & Defaults Inspector (Guide pp. 168-178, 189-196).
 */
@Composable
fun RegionInspectorSection(
    selectedClips: List<ClipWithNotes>,
    copiedPositionBeat: Double?,
    copiedLengthBeats: Double?,
    onUpdateSelectedClips: ((MidiClipEntity) -> MidiClipEntity) -> Unit,
    onCopyPosLen: (MidiClipEntity) -> Unit,
    onApplyGlobalChords: (Long) -> Unit,
    onOpenBounceInPlace: () -> Unit,
    onOpenNormalizeGain: () -> Unit,
    onOpenVocalPitchEditor: (Long) -> Unit = {}
) {
    val primary = selectedClips.firstOrNull()?.clip
    if (primary == null) {
        Text("Выберите регион на таймлайне", fontSize = 11.sp, color = StudioTextMuted)
        return
    }
    val multi = selectedClips.size > 1
    val isAudio = primary.regionTypeEnum == DefaultRegionType.AUDIO

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Multi-selection badge (*)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (multi) "${selectedClips.size} рег. (*)" else primary.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = StudioTextPrimary
            )
            Text(
                text = primary.regionTypeEnum.label,
                fontSize = 10.sp,
                color = StudioCyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioCyan.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Position & Length Copy/Paste
        InspectorCard("Позиция и длина") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Поз: ${String.format("%.2f", primary.startBeat)} beat", fontSize = 10.sp, color = StudioTextSecondary)
                Text("Дл: ${String.format("%.2f", primary.lengthBeats)} beat", fontSize = 10.sp, color = StudioTextSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactActionPill("Копир. поз/дл") { onCopyPosLen(primary) }
                if (copiedPositionBeat != null) {
                    CompactActionPill("Встав. поз") {
                        onUpdateSelectedClips { it.copy(startBeat = copiedPositionBeat) }
                    }
                }
                if (copiedLengthBeats != null) {
                    CompactActionPill("Встав. дл") {
                        onUpdateSelectedClips { it.copy(lengthBeats = copiedLengthBeats) }
                    }
                }
            }
        }

        // General Toggles & Color Swatches
        InspectorCard("Основные") {
            InspectorToggleRow("Заглушить (Mute)", primary.isMuted) { v -> onUpdateSelectedClips { it.copy(isMuted = v) } }
            InspectorToggleRow("Петля (Loop)", primary.isLooped) { v -> onUpdateSelectedClips { it.copy(isLooped = v) } }
            InspectorToggleRow("Закрепить позицию", primary.isPositionLocked) { v -> onUpdateSelectedClips { it.copy(isPositionLocked = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Цвет:", fontSize = 10.sp, color = StudioTextSecondary)
                TrackColorPalette.forEachIndexed { idx, color ->
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (primary.colorIndex == idx) 2.dp else 0.5.dp,
                                color = if (primary.colorIndex == idx) Color.White else StudioBorder,
                                shape = CircleShape
                            )
                            .clickable { onUpdateSelectedClips { it.copy(colorIndex = idx) } }
                    )
                }
            }
        }

        // Quantize (for MIDI/Pattern/Session Player)
        if (!isAudio) {
            InspectorCard("Квантизация (Quantize)") {
                val grids = listOf(
                    "OFF", "1/4", "1/8", "1/16", "1/32", "1/8T", "1/16T",
                    "1/16 Swing A", "1/16 Swing B", "1/16 Swing C"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(grids) { g ->
                        FilterChip(
                            selected = primary.quantizeGrid == g,
                            onClick = { onUpdateSelectedClips { it.copy(quantizeGrid = g) } },
                            label = { Text(g, fontSize = 10.sp) }
                        )
                    }
                }
                InspectorIntSlider("Q-Swing", primary.qSwing, 0..100, "%") { v -> onUpdateSelectedClips { it.copy(qSwing = v) } }
                InspectorIntSlider("Q-Strength", primary.qStrength, 0..100, "%") { v -> onUpdateSelectedClips { it.copy(qStrength = v) } }
            }

            InspectorCard("MIDI / Динамика") {
                InspectorIntSlider("Транспонирование", primary.transpose, -24..24, " пт") { v -> onUpdateSelectedClips { it.copy(transpose = v) } }
                InspectorIntSlider("Velocity", primary.velocityOffset, -64..64, "") { v -> onUpdateSelectedClips { it.copy(velocityOffset = v) } }
                InspectorIntSlider("Динамика", primary.dynamicsPercent, 25..200, "%") { v -> onUpdateSelectedClips { it.copy(dynamicsPercent = v) } }
                InspectorIntSlider("Длительность (Gate)", primary.gateTimePercent, 20..200, "%") { v -> onUpdateSelectedClips { it.copy(gateTimePercent = v) } }
                InspectorIntSlider("Задержка", primary.delayTicks, -60..60, " тик") { v -> onUpdateSelectedClips { it.copy(delayTicks = v) } }
                InspectorToggleRow("Обрезать по длине", primary.clipLengthCut) { v -> onUpdateSelectedClips { it.copy(clipLengthCut = v) } }
            }

            InspectorCard("Аккорды региона") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PitchSourceMode.entries.forEach { pm ->
                        FilterChip(
                            selected = primary.pitchSourceEnum == pm,
                            onClick = { onUpdateSelectedClips { it.copy(pitchSource = pm.name) } },
                            label = { Text(pm.label, fontSize = 9.sp) }
                        )
                    }
                }
                CompactActionPill("Применить дорожку аккордов") { onApplyGlobalChords(primary.id) }
            }
        } else {
            // Audio Region Inspector (Gain, Transpose, Speed, Reverse, Fades)
            InspectorCard("Аудиорегион") {
                InspectorFloatSlider("Усиление (Gain)", primary.gainDb, -24f..24f, " дБ") { v -> onUpdateSelectedClips { it.copy(gainDb = v) } }
                InspectorIntSlider("Транспонирование", primary.transpose, -24..24, " пт") { v -> onUpdateSelectedClips { it.copy(transpose = v) } }
                InspectorIntSlider("Подстройка (Fine)", primary.fineTuneCents, -50..50, " ct") { v -> onUpdateSelectedClips { it.copy(fineTuneCents = v) } }
                InspectorFloatSlider("Скорость", primary.playbackSpeed, 0.25f..2.0f, "x") { v -> onUpdateSelectedClips { it.copy(playbackSpeed = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.5f to "0.5x", 1.0f to "1x", 2.0f to "2x").forEach { (spd, lbl) ->
                        FilterChip(
                            selected = kotlin.math.abs(primary.playbackSpeed - spd) < 0.05f,
                            onClick = { onUpdateSelectedClips { it.copy(playbackSpeed = spd) } },
                            label = { Text(lbl, fontSize = 9.sp) }
                        )
                    }
                }
                InspectorToggleRow("Реверс", primary.isReversed) { v -> onUpdateSelectedClips { it.copy(isReversed = v) } }
            }

            // AuraTune Lite-Melodyne Pitch Editor entry for Audio Clips
            InspectorCard("Вокал (AuraTune)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (primary.hasVocalPitchEdits) "✓ Питч выровнен (TD-PSOLA)" else "Неразрушающая правка нот",
                        fontSize = 10.sp,
                        color = if (primary.hasVocalPitchEdits) StudioPlayGreen else StudioTextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x38EC4899))
                        .border(1.dp, Color(0xFFEC4899), RoundedCornerShape(8.dp))
                        .clickable { onOpenVocalPitchEditor(primary.id) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("region_inspector_vocal_pitch_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Правка вокала (AuraTune)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF472B6)
                    )
                }
            }

            InspectorCard("Фейды (Fade In / Out)") {
                InspectorIntSlider("Нарастание (Fade In)", primary.fadeInMs, 0..2000, " мс") { v -> onUpdateSelectedClips { it.copy(fadeInMs = v) } }
                InspectorIntSlider("Кривая Fade In", primary.fadeInCurve, -99..99, "") { v -> onUpdateSelectedClips { it.copy(fadeInCurve = v) } }
                InspectorIntSlider("Затухание (Fade Out)", primary.fadeOutMs, 0..2000, " мс") { v -> onUpdateSelectedClips { it.copy(fadeOutMs = v) } }
                InspectorIntSlider("Кривая Fade Out", primary.fadeOutCurve, -99..99, "") { v -> onUpdateSelectedClips { it.copy(fadeOutCurve = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FadeOutType.entries.forEach { t ->
                        FilterChip(
                            selected = primary.fadeOutType == t.name,
                            onClick = { onUpdateSelectedClips { it.copy(fadeOutType = t.name) } },
                            label = { Text(t.label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        }

        // Pro Audio Actions
        InspectorCard("Обработка региона") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactActionPill("Свести на месте", Modifier.testTag("inspector_bounce_in_place")) { onOpenBounceInPlace() }
                if (isAudio) {
                    CompactActionPill("Нормализовать", Modifier.testTag("inspector_normalize_gain")) { onOpenNormalizeGain() }
                }
            }
        }
    }
}

@Composable
fun CellInspectorSection(
    cell: LiveLoopCellEntity?,
    onUpdateCell: (LiveLoopCellEntity) -> Unit
) {
    if (cell == null) {
        Text("Выберите ячейку в сетке Live Loops (режим Правка)", fontSize = 11.sp, color = StudioTextMuted)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ячейка: ${cell.name}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)

        InspectorCard("Основные") {
            InspectorToggleRow("Заглушить (Mute)", cell.isMuted) { onUpdateCell(cell.copy(isMuted = it)) }
            InspectorToggleRow("Петля (Loop)", cell.isLooped) { onUpdateCell(cell.copy(isLooped = it)) }
            InspectorFloatSlider("Усиление (Gain)", cell.gainDb, -24f..18f, " дБ") { onUpdateCell(cell.copy(gainDb = it)) }
            InspectorIntSlider("Транспонирование", cell.transpose, -24..24, " пт") { onUpdateCell(cell.copy(transpose = it)) }
            InspectorIntSlider("Подстройка (Fine)", cell.fineTuneCents, -50..50, " ct") { onUpdateCell(cell.copy(fineTuneCents = it)) }
            Text("Скорость (${String.format("%.2f", cell.playbackSpeed)}x)", fontSize = 10.sp, color = StudioTextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0.5f to "0.5x", 1.0f to "1x", 2.0f to "2x").forEach { (spd, lbl) ->
                    FilterChip(
                        selected = kotlin.math.abs(cell.playbackSpeed - spd) < 0.05f,
                        onClick = { onUpdateCell(cell.copy(playbackSpeed = spd)) },
                        label = { Text(lbl, fontSize = 9.sp) }
                    )
                }
            }
            InspectorToggleRow("Реверс", cell.isReversed) { onUpdateCell(cell.copy(isReversed = it)) }
        }

        InspectorCard("Воспроизведение") {
            Text("Режим запуска", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellTriggerMode.entries) { m ->
                    FilterChip(selected = cell.triggerModeEnum == m, onClick = { onUpdateCell(cell.copy(triggerMode = m.name)) }, label = { Text(m.label, fontSize = 10.sp) })
                }
            }
            Text("Старт с позиции", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellPlayFromMode.entries) { m ->
                    FilterChip(selected = cell.playFrom == m.name, onClick = { onUpdateCell(cell.copy(playFrom = m.name)) }, label = { Text(m.label, fontSize = 10.sp) })
                }
            }
            Text("Квантизация старта", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellQuantizeStart.entries) { q ->
                    FilterChip(selected = cell.qStartEnum == q, onClick = { onUpdateCell(cell.copy(quantizeStart = q.name)) }, label = { Text(q.label, fontSize = 10.sp) })
                }
            }
            Text("Квантизация петли", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellQLoopStart.entries) { q ->
                    FilterChip(selected = cell.quantizeLoopStart == q.name, onClick = { onUpdateCell(cell.copy(quantizeLoopStart = q.name)) }, label = { Text(q.label, fontSize = 10.sp) })
                }
            }
            InspectorFloatSlider("Длина ячейки", cell.cellLengthBeats.toFloat(), 1f..32f, " дол.") {
                val len = it.roundToInt().coerceAtLeast(1).toDouble()
                onUpdateCell(cell.copy(cellLengthBeats = len, loopLengthBeats = len))
            }
        }

        InspectorCard("Запись") {
            Text("Режим записи", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellRecordMode.entries) { m ->
                    FilterChip(selected = cell.recordMode == m.name, onClick = { onUpdateCell(cell.copy(recordMode = m.name)) }, label = { Text(m.label, fontSize = 10.sp) })
                }
            }
            Text("Длина записи", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellRecLengthMode.entries) { m ->
                    FilterChip(selected = cell.recLengthMode == m.name, onClick = { onUpdateCell(cell.copy(recLengthMode = m.name)) }, label = { Text(m.label, fontSize = 10.sp) })
                }
            }
            Text("По окончании записи", fontSize = 10.sp, color = StudioTextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(CellAtRecEndMode.entries) { m ->
                    FilterChip(selected = cell.atRecEndMode == m.name, onClick = { onUpdateCell(cell.copy(atRecEndMode = m.name)) }, label = { Text(m.label, fontSize = 10.sp) })
                }
            }

        }
    }
}

@Composable
fun ChordInspectorSection(
    chord: ChordItemEntity?,
    onEditChord: (Long) -> Unit,
    onPreviewChord: (ChordItemEntity) -> Unit,
    onUpdateChord: (ChordItemEntity) -> Unit
) {
    if (chord == null) {
        Text("Выберите аккорд на глобальной дорожке аккордов", fontSize = 11.sp, color = StudioTextMuted)
        return
    }
    InspectorCard("Глобальный аккорд") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(chord.displaySymbol, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = StudioLoopIndigo)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactActionPill("Звук") { onPreviewChord(chord) }
                CompactActionPill("Редактор") { onEditChord(chord.id) }
            }
        }
        Text("Позиция: ${chord.startBeat} дол. • Длина: ${chord.lengthBeats} дол.", fontSize = 10.sp, color = StudioTextSecondary)
        InspectorToggleRow("Повтор (Loop)", chord.loopTotalBeats > chord.lengthBeats) {
            onUpdateChord(chord.copy(loopTotalBeats = if (it) chord.lengthBeats * 2.0 else 0.0))
        }
    }
}



@Composable
fun CellDefaultsInspectorSection(
    defaults: CellDefaultsConfig,
    onUpdate: ((CellDefaultsConfig) -> CellDefaultsConfig) -> Unit
) {
    InspectorCard("Умолчания для новых ячеек") {
        InspectorFloatSlider("Длина ячейки", defaults.cellLengthBeats.toFloat(), 1f..16f, " дол.") { v ->
            onUpdate { it.copy(cellLengthBeats = v.roundToInt().coerceAtLeast(1).toDouble()) }
        }
        Text("Режим запуска", fontSize = 10.sp, color = StudioTextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(CellTriggerMode.entries) { m ->
                FilterChip(selected = defaults.triggerMode == m.name, onClick = { onUpdate { it.copy(triggerMode = m.name) } }, label = { Text(m.label, fontSize = 10.sp) })
            }
        }
        Text("Режим записи", fontSize = 10.sp, color = StudioTextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(CellRecordMode.entries) { m ->
                FilterChip(selected = defaults.recordMode == m.name, onClick = { onUpdate { it.copy(recordMode = m.name) } }, label = { Text(m.label, fontSize = 10.sp) })
            }
        }
    }
}

@Composable
private fun InspectorCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioObsidian.copy(alpha = 0.7f))
            .border(0.5.dp, StudioBorder, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(title, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioTextSecondary)
        content()
    }
}

@Composable
private fun InspectorToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, color = StudioTextPrimary)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun InspectorIntSlider(label: String, value: Int, range: IntRange, suffix: String, onValueChange: (Int) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.sp, color = StudioTextSecondary)
            Text("$value$suffix", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = StudioCyan)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.height(22.dp),
            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
        )
    }
}

@Composable
private fun InspectorFloatSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, suffix: String, onValueChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.sp, color = StudioTextSecondary)
            Text("${String.format("%.1f", value)}$suffix", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = StudioCyan)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(22.dp),
            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
        )
    }
}

@Composable
private fun CompactActionPill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(StudioPanelHigh)
            .border(0.5.dp, StudioBorder, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = StudioTextPrimary)
    }
}
