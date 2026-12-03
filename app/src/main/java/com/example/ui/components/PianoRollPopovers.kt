package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordStampCatalog
import com.example.audio.ChordStampDefinition
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleCategory
import com.example.audio.ScaleDefinition
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassOverlay
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.confirm
import com.example.ui.theme.liquidGlassFloatingWindow
import kotlin.math.roundToInt

private val GlassInnerChipBg = Color(0x52090E18)
private val GlassInnerChipBorder = Color.White.copy(alpha = 0.14f)

/**
 * Floating Layer 2 Liquid Glass Scale & Root Picker (4 categories, 24 scales + Chromatic + Scale Lock).
 * Hosted in Layer 2 via [StudioGlassOverlay] so `Kyant0/Backdrop` refracts the live workspace behind it!
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScalePickerPopover(
    scaleRoot: Int,
    selectedScaleId: String,
    scaleLockEnabled: Boolean,
    onSelectRoot: (Int) -> Unit,
    onSelectScale: (ScaleDefinition) -> Unit,
    onToggleScaleLock: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var activeCategory by remember {
        val current = ScaleCatalog.findById(selectedScaleId)
        mutableStateOf(current.category ?: ScaleCategory.CLASSICAL)
    }

    StudioGlassOverlay(
        id = "scale_picker_popover",
        scrimAlpha = 0.30f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(min = 320.dp, max = 520.dp)
                .liquidGlassFloatingWindow(cornerRadius = 24.dp, accentRim = StudioCyan)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Piano, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Лад и подсветка нот", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        val curScale = ScaleCatalog.findById(selectedScaleId)
                        Text(
                            "${ScaleCatalog.rootName(scaleRoot)} · ${curScale.name}",
                            style = MonoReadoutSmall,
                            color = StudioCyanBright
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (scaleLockEnabled) StudioPlayGreen.copy(alpha = 0.28f) else GlassInnerChipBg)
                            .border(1.dp, if (scaleLockEnabled) StudioPlayGreen else GlassInnerChipBorder, CircleShape)
                            .appleBouncyClick(glowColor = StudioPlayGreen) {
                                onToggleScaleLock()
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("popover_scale_lock_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (scaleLockEnabled) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Scale Lock",
                            tint = if (scaleLockEnabled) StudioPlayGreen else StudioTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (scaleLockEnabled) "Блок ВКЛ" else "Блок",
                            style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (scaleLockEnabled) StudioPlayGreen else StudioTextSecondary
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary)
                    }
                }
            }

            // Root Note Selector (C..B)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ТОНИКА", style = MonoReadoutSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp), color = StudioTextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ScaleCatalog.NOTE_NAMES.forEachIndexed { idx, name ->
                        val active = idx == scaleRoot
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) StudioCyan.copy(alpha = 0.30f) else GlassInnerChipBg)
                                .border(1.dp, if (active) StudioCyan else GlassInnerChipBorder, RoundedCornerShape(10.dp))
                                .appleBouncyClick(glowColor = StudioCyan) {
                                    onSelectRoot(idx)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                                .testTag("scale_root_$name"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = name,
                                style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) Color.White else StudioTextPrimary
                            )
                        }
                    }
                }
            }

            // Category Tabs + Chromatic Off chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val isChromatic = selectedScaleId == ScaleCatalog.CHROMATIC.id
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isChromatic) StudioSoloAmber.copy(alpha = 0.26f) else GlassInnerChipBg)
                        .border(1.dp, if (isChromatic) StudioSoloAmber else GlassInnerChipBorder, CircleShape)
                        .appleBouncyClick(glowColor = StudioSoloAmber) {
                            onSelectScale(ScaleCatalog.CHROMATIC)
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                        .testTag("scale_option_chromatic")
                ) {
                    Text(
                        "Без лада",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (isChromatic) StudioSoloAmber else StudioTextSecondary
                    )
                }
                ScaleCategory.entries.forEach { cat ->
                    val active = cat == activeCategory
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) StudioLoopIndigo.copy(alpha = 0.30f) else GlassInnerChipBg)
                            .border(1.dp, if (active) StudioLoopIndigo else GlassInnerChipBorder, CircleShape)
                            .appleBouncyClick(glowColor = StudioLoopIndigo) {
                                activeCategory = cat
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            cat.titleRu,
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (active) Color.White else StudioTextSecondary
                        )
                    }
                }
            }

            // Scales Grid for Active Category
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    ScaleCatalog.scalesByCategory(activeCategory).forEach { scale ->
                        val selected = scale.id == selectedScaleId
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) StudioCyan.copy(alpha = 0.28f) else GlassInnerChipBg)
                                .border(1.dp, if (selected) StudioCyan else GlassInnerChipBorder, RoundedCornerShape(12.dp))
                                .appleBouncyClick(glowColor = StudioCyan) {
                                    onSelectScale(scale)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                                .testTag("scale_item_${scale.id}")
                        ) {
                            Text(
                                text = scale.name,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) Color.White else StudioTextPrimary
                            )
                            Text(
                                text = scale.intervals.joinToString("·"),
                                style = MonoReadoutSmall.copy(fontSize = 9.sp),
                                color = StudioTextSecondary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(StudioCyan)
                        .appleBouncyClick(glowColor = Color.White) {
                            haptic.confirm()
                            onDismiss()
                        }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                        .testTag("scale_picker_done_btn")
                ) {
                    Text(
                        text = "Готово",
                        style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                        color = StudioObsidian
                    )
                }
            }
        }
    }
}

/**
 * Floating Layer 2 Liquid Glass Chord Stamp Picker:
 * Single Note + 13 Chords + Diatonic Triad/Seventh when Scale Lock is ON.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChordStampPopover(
    selectedStampId: String,
    scaleLockEnabled: Boolean,
    activeScale: ScaleDefinition,
    scaleRoot: Int,
    onSelectStamp: (ChordStampDefinition) -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassOverlay(
        id = "chord_stamp_popover",
        scrimAlpha = 0.30f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(min = 320.dp, max = 500.dp)
                .liquidGlassFloatingWindow(cornerRadius = 24.dp, accentRim = StudioAapPurple)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = StudioAapPurple, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Штампы аккордов", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        Text(
                            "Один тап или драг ставит весь аккорд",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                            color = StudioTextSecondary
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary)
                }
            }

            // Single Note (Default)
            val isSingle = selectedStampId == ChordStampCatalog.SINGLE_NOTE.id
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSingle) StudioCyan.copy(alpha = 0.28f) else GlassInnerChipBg)
                    .border(1.dp, if (isSingle) StudioCyan else GlassInnerChipBorder, RoundedCornerShape(12.dp))
                    .appleBouncyClick(glowColor = StudioCyan) {
                        onSelectStamp(ChordStampCatalog.SINGLE_NOTE)
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp)
                    .testTag("chord_stamp_single_note"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Нота (обычный режим)", style = MaterialTheme.typography.labelLarge, color = if (isSingle) Color.White else StudioTextPrimary)
                Text("1 нота", style = MonoReadoutSmall, color = StudioTextSecondary)
            }

            // Diatonic Scale-Lock chords (available when Scale Lock is ON and scale != Chromatic)
            if (scaleLockEnabled && activeScale.id != ScaleCatalog.CHROMATIC.id) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "ДИАТОНИЧЕСКИЕ (${ScaleCatalog.rootName(scaleRoot)} ${activeScale.shortLabel} 🔒)",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                        color = StudioPlayGreen
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(ChordStampCatalog.DIATONIC_TRIAD, ChordStampCatalog.DIATONIC_SEVENTH).forEach { stamp ->
                            val selected = selectedStampId == stamp.id
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) StudioPlayGreen.copy(alpha = 0.28f) else GlassInnerChipBg)
                                    .border(1.dp, if (selected) StudioPlayGreen else StudioPlayGreen.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .appleBouncyClick(glowColor = StudioPlayGreen) {
                                        onSelectStamp(stamp)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("chord_stamp_${stamp.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    stamp.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) StudioPlayGreen else StudioTextPrimary
                                )
                            }
                        }
                    }
                }
            }

            // 13 Named Chord Stamps
            Text("АККОРДЫ", style = MonoReadoutSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp), color = StudioTextSecondary)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    ChordStampCatalog.NAMED_CHORDS.forEach { stamp ->
                        val selected = selectedStampId == stamp.id
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) StudioAapPurple.copy(alpha = 0.30f) else GlassInnerChipBg)
                                .border(1.dp, if (selected) StudioAapPurple else GlassInnerChipBorder, RoundedCornerShape(12.dp))
                                .appleBouncyClick(glowColor = StudioAapPurple) {
                                    onSelectStamp(stamp)
                                    onDismiss()
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                                .testTag("chord_stamp_${stamp.id}")
                        ) {
                            Text(
                                text = stamp.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) Color.White else StudioTextPrimary
                            )
                            Text(
                                text = stamp.semitoneOffsets.joinToString("+"),
                                style = MonoReadoutSmall.copy(fontSize = 9.sp),
                                color = StudioTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Floating Layer 2 Liquid Glass MIDI Strumizer & Humanizer Popover.
 */
@Composable
internal fun StrumHumanizePopover(
    initialStrumMs: Float,
    initialStrumUp: Boolean,
    initialVelRange: Int,
    initialTimingTicks: Int,
    selectedCount: Int,
    onSaveSettings: (Float, Boolean, Int, Int) -> Unit,
    onApplyStrum: (Float, Boolean) -> Unit,
    onApplyHumanize: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var strumMs by remember { mutableFloatStateOf(initialStrumMs.coerceIn(0f, 40f)) }
    var strumUp by remember { mutableStateOf(initialStrumUp) }
    var velRange by remember { mutableIntStateOf(initialVelRange.coerceIn(0, 20)) }
    var timingTicks by remember { mutableIntStateOf(initialTimingTicks.coerceIn(0, 15)) }

    StudioGlassOverlay(
        id = "strum_humanize_popover",
        scrimAlpha = 0.30f,
        onDismiss = {
            onSaveSettings(strumMs, strumUp, velRange, timingTicks)
            onDismiss()
        }
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(min = 320.dp, max = 460.dp)
                .liquidGlassFloatingWindow(cornerRadius = 24.dp, accentRim = StudioPlayGreen)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = StudioPlayGreen, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Перебор и оживление", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        Text(
                            text = if (selectedCount > 0) "Цель: выделенные ноты ($selectedCount)" else "Цель: все ноты клипа · с поддержкой Отмены",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                            color = StudioTextSecondary
                        )
                    }
                }
                IconButton(onClick = {
                    onSaveSettings(strumMs, strumUp, velRange, timingTicks)
                    onDismiss()
                }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary)
                }
            }

            // 1. Strumizer Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassInnerChipBg)
                    .border(1.dp, GlassInnerChipBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Перебор аккорда (Strum)", style = MaterialTheme.typography.labelLarge, color = StudioCyanBright)
                    Text("${strumMs.roundToInt()} мс", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                }
                Slider(
                    value = strumMs,
                    onValueChange = { strumMs = it },
                    valueRange = 0f..40f,
                    colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(true to "Вверх ↑", false to "Вниз ↓").forEach { (isUp, lbl) ->
                        val active = strumUp == isUp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) StudioCyan.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.05f))
                                .border(1.dp, if (active) StudioCyan else GlassInnerChipBorder, RoundedCornerShape(10.dp))
                                .appleBouncyClick(glowColor = StudioCyan) {
                                    strumUp = isUp
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = if (active) Color.White else StudioTextSecondary)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioCyan.copy(alpha = 0.28f))
                            .border(1.dp, StudioCyan, RoundedCornerShape(10.dp))
                            .appleBouncyClick(glowColor = StudioCyan) {
                                haptic.confirm()
                                onSaveSettings(strumMs, strumUp, velRange, timingTicks)
                                onApplyStrum(strumMs, strumUp)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("apply_strum_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Применить", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    }
                }
            }

            // 2. Humanizer Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassInnerChipBg)
                    .border(1.dp, GlassInnerChipBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Оживление (Humanize)", style = MaterialTheme.typography.labelLarge, color = StudioPlayGreen)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Разброс Velocity", style = MonoReadoutSmall, color = StudioTextSecondary)
                    Text("±$velRange", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                }
                Slider(
                    value = velRange.toFloat(),
                    onValueChange = { velRange = it.roundToInt() },
                    valueRange = 0f..20f,
                    colors = SliderDefaults.colors(thumbColor = StudioPlayGreen, activeTrackColor = StudioPlayGreen)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Микросдвиг тайминга", style = MonoReadoutSmall, color = StudioTextSecondary)
                    Text("±$timingTicks тиков", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                }
                Slider(
                    value = timingTicks.toFloat(),
                    onValueChange = { timingTicks = it.roundToInt() },
                    valueRange = 0f..15f,
                    colors = SliderDefaults.colors(thumbColor = StudioPlayGreen, activeTrackColor = StudioPlayGreen)
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(StudioPlayGreen.copy(alpha = 0.26f))
                            .border(1.dp, StudioPlayGreen, CircleShape)
                            .appleBouncyClick(glowColor = StudioPlayGreen) {
                                haptic.confirm()
                                onSaveSettings(strumMs, strumUp, velRange, timingTicks)
                                onApplyHumanize(velRange, timingTicks)
                            }
                            .padding(vertical = 9.dp)
                            .testTag("apply_humanize_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Оживить", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioPlayGreen)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(StudioLoopIndigo.copy(alpha = 0.30f))
                            .border(1.dp, StudioLoopIndigo, CircleShape)
                            .appleBouncyClick(glowColor = StudioLoopIndigo) {
                                haptic.confirm()
                                onSaveSettings(strumMs, strumUp, velRange, timingTicks)
                                onApplyStrum(strumMs, strumUp)
                                onApplyHumanize(velRange, timingTicks)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("apply_strum_humanize_both_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Оба", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    }
                }
            }
        }
    }
}
