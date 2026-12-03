package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordAnalyzer
import com.example.audio.StepCellData
import com.example.audio.StepPatternConfig
import com.example.audio.StepRowConfig
import com.example.audio.StepSequencerEngine
import com.example.data.StepAutomationMode
import com.example.data.StepConditionMode
import com.example.data.StepDisplayValuesMode
import com.example.data.StepPlaybackDirection
import com.example.data.StepRateOption
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

/**
 * Step Sequencer Inspector Panel with 3 tabs: PATTERN / ROW / STEP (Logic Pro Guide pp. 312-317).
 */
@Composable
fun StepSequencerInspectorSection(
    pattern: StepPatternConfig,
    selectedRowId: String?,
    selectedStepCoord: Pair<String, Int>?,
    activeTab: Int, // 0=Pattern, 1=Row, 2=Step
    onSelectTab: (Int) -> Unit,
    onUpdatePattern: ((StepPatternConfig) -> StepPatternConfig) -> Unit,
    onCopyRow: (StepRowConfig) -> Unit,
    onPasteRow: (String, Boolean) -> Unit,
    onCopyStep: () -> Unit,
    onPasteStep: () -> Unit
) {
    val activeRow = pattern.rows.firstOrNull { it.id == (selectedStepCoord?.first ?: selectedRowId) }
        ?: pattern.rows.firstOrNull()
    val stepIdx = selectedStepCoord?.second?.coerceIn(0, (activeRow?.steps?.lastIndex ?: 0).coerceAtLeast(0)) ?: 0
    val activeCell = activeRow?.steps?.getOrNull(stepIdx)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("step_sequencer_inspector_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Segmented tab bar: PATTERN | ROW | STEP
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StudioPanel, RoundedCornerShape(8.dp))
                .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf("ПАТТЕРН", "СТРОКА", "ШАГ").forEachIndexed { idx, title ->
                val active = activeTab == idx
                Surface(
                    color = if (active) StudioCyan.copy(alpha = 0.25f) else androidx.compose.ui.graphics.Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onSelectTab(idx) }
                        .testTag("step_insp_tab_$idx")
                ) {
                    Text(
                        text = title,
                        color = if (active) StudioCyan else StudioTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 6.dp).fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        when (activeTab) {
            0 -> PatternInspectorTab(pattern = pattern, onUpdatePattern = onUpdatePattern)
            1 -> RowInspectorTab(
                pattern = pattern,
                row = activeRow,
                onUpdatePattern = onUpdatePattern,
                onCopyRow = onCopyRow,
                onPasteRow = onPasteRow
            )
            else -> StepInspectorTab(
                row = activeRow,
                stepIndex = stepIdx,
                cell = activeCell,
                onUpdatePattern = onUpdatePattern,
                onCopyStep = onCopyStep,
                onPasteStep = onPasteStep
            )
        }
    }
}

@Composable
private fun PatternInspectorTab(
    pattern: StepPatternConfig,
    onUpdatePattern: ((StepPatternConfig) -> StepPatternConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("НАСТРОЙКИ ПАТТЕРНА", color = StudioCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)

        // Length (16 / 32 / 48 / 64)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(16, 32, 48, 64).forEach { len ->
                val active = pattern.patternLengthSteps == len
                StepInspChip(
                    label = "$len",
                    active = active,
                    modifier = Modifier.weight(1f),
                    onClick = { onUpdatePattern { p -> p.copy(patternLengthSteps = len, rows = p.rows.map { r -> r.resizedTo(len) }) } }
                )
            }
        }

        // Step Rate
        Text("Темп шага", color = StudioTextSecondary, fontSize = 10.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StepRateOption.entries.forEach { rate ->
                StepInspChip(
                    label = rate.label,
                    active = pattern.stepRateEnum == rate,
                    onClick = { onUpdatePattern { it.copy(stepRate = rate.name) } }
                )
            }
        }

        // All 7 Playback Modes
        Text("Направление (${pattern.playbackModeEnum.label})", color = StudioTextSecondary, fontSize = 10.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StepPlaybackDirection.entries.forEach { dir ->
                StepInspChip(
                    label = dir.shortSymbol,
                    active = pattern.playbackModeEnum == dir,
                    onClick = { onUpdatePattern { it.copy(playbackMode = dir.name) } }
                )
            }
        }

        // Swing + Swing Division (1/16 vs 1/8)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Свинг: ${pattern.swing}%", color = StudioTextSecondary, fontSize = 10.sp, modifier = Modifier.weight(1f))
            StepInspChip(label = "1/16", active = pattern.swingDivision == "1/16", onClick = { onUpdatePattern { it.copy(swingDivision = "1/16") } })
            Spacer(Modifier.width(4.dp))
            StepInspChip(label = "1/8", active = pattern.swingDivision == "1/8", onClick = { onUpdatePattern { it.copy(swingDivision = "1/8") } })
        }
        Slider(
            value = pattern.swing.toFloat(),
            onValueChange = { v -> onUpdatePattern { it.copy(swing = v.roundToInt().coerceIn(50, 75)) } },
            valueRange = 50f..75f,
            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
        )

        // Automation Mode (Step vs Slide)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Автоматизация:", color = StudioTextSecondary, fontSize = 10.sp)
            StepAutomationMode.entries.forEach { am ->
                StepInspChip(label = am.label, active = pattern.automationModeEnum == am, onClick = { onUpdatePattern { it.copy(automationMode = am.name) } })
            }
        }

        // Display Values Mode
        Text("Отображение значений", color = StudioTextSecondary, fontSize = 10.sp)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepDisplayValuesMode.entries.forEach { dv ->
                StepInspChip(label = dv.label, active = pattern.displayValuesEnum == dv, onClick = { onUpdatePattern { it.copy(displayValuesMode = dv.name) } })
            }
        }

        // Pattern Flags
        StepInspToggleRow("Легато (+1 тик)", pattern.legato) { v -> onUpdatePattern { it.copy(legato = v) } }
        StepInspToggleRow("Моно-режим", pattern.monoMode) { v -> onUpdatePattern { it.copy(monoMode = v) } }
        StepInspToggleRow("Без транспонирования", pattern.noTranspose) { v -> onUpdatePattern { it.copy(noTranspose = v) } }
        StepInspToggleRow("Предпрослушивание нот", pattern.notePreview) { v -> onUpdatePattern { it.copy(notePreview = v) } }
        StepInspToggleRow("Цвет шагов по региону", pattern.stepColorByRegion) { v -> onUpdatePattern { it.copy(stepColorByRegion = v) } }

        // MIDI Channel (1..16)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("MIDI-канал: ${pattern.midiChannel}", color = StudioTextSecondary, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepInspChip(label = "-", active = false, onClick = { onUpdatePattern { it.copy(midiChannel = (it.midiChannel - 1).coerceIn(1, 16)) } })
                StepInspChip(label = "+", active = false, onClick = { onUpdatePattern { it.copy(midiChannel = (it.midiChannel + 1).coerceIn(1, 16)) } })
            }
        }
    }
}

@Composable
private fun RowInspectorTab(
    pattern: StepPatternConfig,
    row: StepRowConfig?,
    onUpdatePattern: ((StepPatternConfig) -> StepPatternConfig) -> Unit,
    onCopyRow: (StepRowConfig) -> Unit,
    onPasteRow: (String, Boolean) -> Unit
) {
    if (row == null) {
        Text("Выберите строку в Step Sequencer", color = StudioTextMuted, fontSize = 11.sp)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("СТРОКА: ${row.name} (${ChordAnalyzer.midiPitchToName(row.basePitch)})", color = StudioPlayGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)

        // Base Pitch & Rotate Row
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            StepInspChip(label = "Нота −", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(basePitch = (r.basePitch - 1).coerceIn(12, 115)) else r }) }
            })
            StepInspChip(label = "Нота +", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(basePitch = (r.basePitch + 1).coerceIn(12, 115)) else r }) }
            })
            Spacer(Modifier.weight(1f))
            StepInspChip(label = "← Сдвиг", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) StepSequencerEngine.rotateRow(r, right = false) else r }) }
            })
            StepInspChip(label = "Сдвиг →", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) StepSequencerEngine.rotateRow(r, right = true) else r }) }
            })
        }

        // Row Playback Direction (all 7 modes)
        Text("Направление строки", color = StudioTextSecondary, fontSize = 10.sp)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepPlaybackDirection.entries.forEach { dir ->
                StepInspChip(
                    label = dir.shortSymbol,
                    active = row.directionEnum == dir,
                    onClick = {
                        onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(playbackDirection = dir.name) else r }) }
                    }
                )
            }
        }

        // Row Step Rate Override
        Text("Темп строки (${row.stepRateOverride.ifBlank { "Паттерн" }})", color = StudioTextSecondary, fontSize = 10.sp)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepInspChip(label = "Авто", active = row.stepRateOverride.isBlank(), onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(stepRateOverride = "") else r }) }
            })
            StepRateOption.entries.forEach { rate ->
                StepInspChip(label = rate.label, active = row.stepRateOverride == rate.name, onClick = {
                    onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(stepRateOverride = rate.name) else r }) }
                })
            }
        }

        // Loop Start / End
        Text("Петля: шаг ${row.loopStart + 1} – ${row.loopEnd + 1}", color = StudioTextSecondary, fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepInspChip(label = "Нач −", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(loopStart = (r.loopStart - 1).coerceIn(0, r.loopEnd)) else r }) }
            })
            StepInspChip(label = "Нач +", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(loopStart = (r.loopStart + 1).coerceIn(0, r.loopEnd)) else r }) }
            })
            StepInspChip(label = "Кон −", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(loopEnd = (r.loopEnd - 1).coerceIn(r.loopStart, r.steps.lastIndex)) else r }) }
            })
            StepInspChip(label = "Кон +", active = false, onClick = {
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(loopEnd = (r.loopEnd + 1).coerceIn(r.loopStart, r.steps.lastIndex)) else r }) }
            })
        }

        // Row Swing Offset & MIDI Ch
        Text("Сдвиг свинга: ${if (row.swingOffset >= 0) "+${row.swingOffset}" else "${row.swingOffset}"}%", color = StudioTextSecondary, fontSize = 10.sp)
        Slider(
            value = row.swingOffset.toFloat(),
            onValueChange = { v ->
                onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(swingOffset = v.roundToInt().coerceIn(-25, 25)) else r }) }
            },
            valueRange = -25f..25f
        )

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("MIDI-канал строки: ${if (row.midiChannel == 0) "Авто" else row.midiChannel}", color = StudioTextSecondary, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepInspChip(label = "-", active = false, onClick = {
                    onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(midiChannel = (r.midiChannel - 1).coerceIn(0, 16)) else r }) }
                })
                StepInspChip(label = "+", active = false, onClick = {
                    onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id == row.id) r.copy(midiChannel = (r.midiChannel + 1).coerceIn(0, 16)) else r }) }
                })
            }
        }

        HorizontalDivider(color = StudioBorder)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepInspChip(label = "Коп. строку", active = false, modifier = Modifier.weight(1f), onClick = { onCopyRow(row) })
            StepInspChip(label = "Вставить", active = false, modifier = Modifier.weight(1f), onClick = { onPasteRow(row.id, false) })
            StepInspChip(label = "Настройки", active = false, modifier = Modifier.weight(1f), onClick = { onPasteRow(row.id, true) })
        }
    }
}

@Composable
private fun StepInspectorTab(
    row: StepRowConfig?,
    stepIndex: Int,
    cell: StepCellData?,
    onUpdatePattern: ((StepPatternConfig) -> StepPatternConfig) -> Unit,
    onCopyStep: () -> Unit,
    onPasteStep: () -> Unit
) {
    if (row == null || cell == null) {
        Text("Коснитесь шага в сетке, чтобы настроить его здесь", color = StudioTextMuted, fontSize = 11.sp)
        return
    }
    val updateCell: ((StepCellData) -> StepCellData) -> Unit = { transform ->
        onUpdatePattern { p ->
            p.copy(rows = p.rows.map { r ->
                if (r.id != row.id) r
                else r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == stepIndex) transform(c) else c })
            })
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${row.name} · Шаг ${stepIndex + 1}", color = StudioSoloAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepInspChip(label = "Коп.", active = false, onClick = onCopyStep)
                StepInspChip(label = "Вст.", active = false, onClick = onPasteStep)
            }
        }

        StepInspToggleRow("Шаг включён", cell.on) { v -> updateCell { it.copy(on = v) } }
        StepInspToggleRow("Лига к следующему", cell.tie) { v -> updateCell { it.copy(tie = v) } }
        StepInspToggleRow("Пропустить шаг", cell.skip) { v -> updateCell { it.copy(skip = v) } }

        Text("Velocity: ${cell.velocity}  |  Gate: ${(cell.gate * 100).roundToInt()}%", color = StudioTextSecondary, fontSize = 10.sp)
        Slider(value = cell.velocity.toFloat(), onValueChange = { v -> updateCell { it.copy(velocity = v.roundToInt().coerceIn(1, 127)) } }, valueRange = 1f..127f)
        Slider(value = cell.gate, onValueChange = { v -> updateCell { it.copy(gate = v.coerceIn(0.05f, 1f)) } }, valueRange = 0.05f..1f)

        Text("Шанс: ${cell.chance}%  |  Сдвиг старта: ${(cell.startOffset * 100).roundToInt()}%", color = StudioTextSecondary, fontSize = 10.sp)
        Slider(value = cell.chance.toFloat(), onValueChange = { v -> updateCell { it.copy(chance = v.roundToInt().coerceIn(0, 100)) } }, valueRange = 0f..100f)
        Slider(value = cell.startOffset, onValueChange = { v -> updateCell { it.copy(startOffset = v.coerceIn(-0.5f, 0.5f)) } }, valueRange = -0.5f..0.5f)

        // Step Condition
        HorizontalDivider(color = StudioBorder)
        Text("Условие (${cell.conditionEnum.label})", color = StudioCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepConditionMode.entries.forEach { cond ->
                StepInspChip(label = cond.shortLabel, active = cell.conditionEnum == cond, onClick = { updateCell { it.copy(conditionMode = cond.name) } })
            }
        }
        if (cell.conditionEnum == StepConditionMode.RECURRENCE) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Проход ${cell.recurrencePass} из ${cell.recurrenceCycles}", color = StudioTextPrimary, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StepInspChip(label = "m-", active = false, onClick = { updateCell { it.copy(recurrencePass = (it.recurrencePass - 1).coerceIn(1, it.recurrenceCycles)) } })
                    StepInspChip(label = "m+", active = false, onClick = { updateCell { it.copy(recurrencePass = (it.recurrencePass + 1).coerceIn(1, it.recurrenceCycles)) } })
                    StepInspChip(label = "n-", active = false, onClick = { updateCell { val n = (it.recurrenceCycles - 1).coerceIn(2, 8); it.copy(recurrenceCycles = n, recurrencePass = it.recurrencePass.coerceAtMost(n)) } })
                    StepInspChip(label = "n+", active = false, onClick = { updateCell { it.copy(recurrenceCycles = (it.recurrenceCycles + 1).coerceIn(2, 8)) } })
                }
            }
        }

        // Note Repeat + Velocity Ramp / Curve / Distribution
        HorizontalDivider(color = StudioBorder)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Повтор ноты: ${cell.noteRepeat}x", color = StudioCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepInspChip(label = "-", active = false, onClick = { updateCell { it.copy(noteRepeat = (it.noteRepeat - 1).coerceIn(1, 16)) } })
                StepInspChip(label = "+", active = false, onClick = { updateCell { it.copy(noteRepeat = (it.noteRepeat + 1).coerceIn(1, 16)) } })
            }
        }
        if (cell.noteRepeat > 1) {
            Text("Наклон Velocity: ${(cell.repeatVelocityRamp * 100).roundToInt()}%", color = StudioTextSecondary, fontSize = 10.sp)
            Slider(value = cell.repeatVelocityRamp, onValueChange = { v -> updateCell { it.copy(repeatVelocityRamp = v.coerceIn(-1f, 1f)) } }, valueRange = -1f..1f)
            Text("Кривая Velocity: ${(cell.repeatVelocityCurve * 100).roundToInt()}%", color = StudioTextSecondary, fontSize = 10.sp)
            Slider(value = cell.repeatVelocityCurve, onValueChange = { v -> updateCell { it.copy(repeatVelocityCurve = v.coerceIn(-1f, 1f)) } }, valueRange = -1f..1f)
            Text("Распределение повторов: ${(cell.repeatDistribution * 100).roundToInt()}%", color = StudioTextSecondary, fontSize = 10.sp)
            Slider(value = cell.repeatDistribution, onValueChange = { v -> updateCell { it.copy(repeatDistribution = v.coerceIn(-1f, 1f)) } }, valueRange = -1f..1f)
        }

        // Step MIDI Channel
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("MIDI-канал: ${if (cell.midiChannel == 0) "Строка" else cell.midiChannel}", color = StudioTextSecondary, fontSize = 10.sp)
            StepInspChip(label = "Кан+", active = false, onClick = { updateCell { it.copy(midiChannel = (it.midiChannel + 1) % 17) } })
        }
    }
}

@Composable
private fun StepInspChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) StudioCyan.copy(alpha = 0.22f) else StudioPanelHigh,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, if (active) StudioCyan else StudioBorder),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) StudioCyan else StudioTextPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun StepInspToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = StudioTextPrimary, fontSize = 11.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
