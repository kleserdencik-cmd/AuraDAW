package com.example.plugins.chords

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassDropdownMenu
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
import com.example.ui.theme.liquidGlassCard
import kotlin.math.roundToInt

/**
 * 16-Step Pattern Arpeggiator Editor (Cthulhu-style) in Liquid Glass aesthetic.
 * Supports: ARP ON/OFF, HOLD (Latch), 12 Motion Presets, Length 4..16, Rate (1/4..1/16T),
 * Swing (0..60%), Gate (15..100%), and per-step On/Off, Note Selector (1..5/ALL/RND),
 * Octave (-1/0/+1), Tie, and interactive Velocity bars.
 */
@Composable
fun AuraChordsArpEditor(
    state: AuraChordsState,
    onToggleArp: () -> Unit,
    onToggleLatch: () -> Unit,
    onSelectMotion: (String) -> Unit,
    onSetLength: (Int) -> Unit,
    onSetRate: (ArpGridRate) -> Unit,
    onSetSwing: (Float) -> Unit,
    onSetGate: (Float) -> Unit,
    onUpdateStep: (Int, (ArpStepSpec) -> ArpStepSpec) -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = state.config
    val haptics = LocalHapticFeedback.current
    var showMotionMenu by remember { mutableStateOf(false) }
    val activeMotion = remember(cfg.arpMotionId) { AuraArpMotionCatalog.findById(cfg.arpMotionId) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("aurachords_arp_editor"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Control Strip: ARP ON/OFF · HOLD · Motion Presets · Length · Grid · Swing · Gate
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .liquidGlassCard(cornerRadius = 10.dp, accent = StudioAapPurple, highlighted = cfg.arpEnabled)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // ARP ON/OFF
            ArpChip(
                label = if (cfg.arpEnabled) "ARP ВКЛ" else "ARP ВЫКЛ",
                active = cfg.arpEnabled,
                accent = StudioAapPurple,
                testTag = "arp_toggle_btn",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleArp()
                }
            )

            // LATCH / HOLD
            ArpChip(
                label = if (cfg.latchEnabled) "HOLD 🔒" else "HOLD",
                active = cfg.latchEnabled,
                accent = StudioSoloAmber,
                testTag = "arp_latch_btn",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleLatch()
                }
            )

            // 12 Motion Presets Dropdown
            Box {
                ArpChip(
                    label = "Паттерн: ${activeMotion.name} ▾",
                    active = true,
                    accent = StudioCyan,
                    testTag = "arp_motion_preset_btn",
                    onClick = { showMotionMenu = true }
                )
                StudioGlassDropdownMenu(
                    expanded = showMotionMenu,
                    onDismissRequest = { showMotionMenu = false },
                    title = "Паттерны движения (12)",
                    accentRim = StudioCyan
                ) {
                    AuraArpMotionCatalog.ALL_MOTIONS.forEach { preset ->
                        val selected = preset.id == cfg.arpMotionId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${if (selected) "✓ " else ""}${preset.name} (${preset.rate.label}, ${preset.length} ш.)",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) StudioCyan else StudioTextPrimary
                                )
                            },
                            onClick = {
                                showMotionMenu = false
                                onSelectMotion(preset.id)
                            }
                        )
                    }
                }
            }

            // Length 4..16
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioObsidian.copy(alpha = 0.7f))
                    .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text("ШАГОВ", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted)
                SmallStepButton("−") { onSetLength(cfg.arpLength - 1) }
                Text(
                    "${cfg.arpLength}",
                    style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = StudioTextPrimary
                )
                SmallStepButton("+") { onSetLength(cfg.arpLength + 1) }
            }

            // Grid Rate Selector (1/4, 1/8, 1/16, 1/8T, 1/16T)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                ArpGridRate.entries.forEach { rate ->
                    val isSel = cfg.arpRate == rate
                    ArpChip(
                        label = rate.label,
                        active = isSel,
                        accent = StudioLoopIndigo,
                        testTag = "arp_rate_${rate.name.lowercase()}",
                        onClick = { onSetRate(rate) }
                    )
                }
            }

            // Swing (0..60%)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.width(122.dp)
            ) {
                Text(
                    "SW ${(cfg.arpSwing * 100f).roundToInt()}%",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = StudioSoloAmber
                )
                Slider(
                    value = cfg.arpSwing,
                    onValueChange = onSetSwing,
                    valueRange = 0f..0.60f,
                    modifier = Modifier.weight(1f).height(24.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = StudioSoloAmber,
                        activeTrackColor = StudioSoloAmber,
                        inactiveTrackColor = StudioBorder
                    )
                )
            }

            // Gate (15..100%)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.width(126.dp)
            ) {
                Text(
                    "GT ${(cfg.arpGate * 100f).roundToInt()}%",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = StudioPlayGreen
                )
                Slider(
                    value = cfg.arpGate,
                    onValueChange = onSetGate,
                    valueRange = 0.15f..1.0f,
                    modifier = Modifier.weight(1f).height(24.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = StudioPlayGreen,
                        activeTrackColor = StudioPlayGreen,
                        inactiveTrackColor = StudioBorder
                    )
                )
            }
        }

        // 16-Step Sequencer Grid
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("arp_step_grid"),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val steps = cfg.arpSteps
            for (stepIdx in 0 until 16) {
                val spec = steps.getOrNull(stepIdx) ?: ArpStepSpec()
                val inRange = stepIdx < cfg.arpLength
                val isPlaying = state.playingArpStep == stepIdx
                ArpStepColumn(
                    stepIndex = stepIdx,
                    spec = spec,
                    inRange = inRange,
                    isPlaying = isPlaying,
                    onToggleEnabled = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdateStep(stepIdx) { it.copy(enabled = !it.enabled) }
                    },
                    onCycleNoteSelector = {
                        val all = ArpNoteSelector.entries
                        val next = all[(all.indexOf(spec.noteSelector) + 1) % all.size]
                        onUpdateStep(stepIdx) { it.copy(noteSelector = next, enabled = true) }
                    },
                    onCycleOctave = {
                        val nextOct = when (spec.octaveOffset) {
                            -1 -> 0
                            0 -> 1
                            else -> -1
                        }
                        onUpdateStep(stepIdx) { it.copy(octaveOffset = nextOct) }
                    },
                    onToggleTie = {
                        onUpdateStep(stepIdx) { it.copy(tie = !it.tie, enabled = true) }
                    },
                    onVelocityChange = { vel ->
                        onUpdateStep(stepIdx) { it.copy(velocity = vel.coerceIn(16, 127)) }
                    }
                )
            }
        }
    }
}

@Composable
private fun ArpStepColumn(
    stepIndex: Int,
    spec: ArpStepSpec,
    inRange: Boolean,
    isPlaying: Boolean,
    onToggleEnabled: () -> Unit,
    onCycleNoteSelector: () -> Unit,
    onCycleOctave: () -> Unit,
    onToggleTie: () -> Unit,
    onVelocityChange: (Int) -> Unit
) {
    val isBeatStart = stepIndex % 4 == 0
    val stepAccent = when {
        isPlaying -> StudioCyan
        spec.tie && spec.enabled -> StudioSoloAmber
        spec.enabled -> StudioAapPurple
        else -> StudioTextMuted
    }
    val borderColor = when {
        isPlaying -> StudioCyan
        isBeatStart && inRange -> StudioLoopIndigo.copy(alpha = 0.65f)
        spec.enabled && inRange -> StudioAapPurple.copy(alpha = 0.45f)
        else -> StudioBorder
    }

    Column(
        modifier = Modifier
            .width(44.dp)
            .fillMaxHeight()
            .alpha(if (inRange) 1f else 0.34f)
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (isPlaying) StudioCyan.copy(alpha = 0.16f)
                else if (isBeatStart) StudioPanelHigh
                else StudioPanel
            )
            .border(if (isPlaying) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(9.dp))
            .padding(horizontal = 3.dp, vertical = 4.dp)
            .testTag("arp_step_$stepIndex"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Step Index + Active LED toggle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (spec.enabled) stepAccent.copy(alpha = 0.28f) else StudioObsidian)
                .border(1.dp, if (spec.enabled) stepAccent else StudioBorder, RoundedCornerShape(5.dp))
                .clickable(onClick = onToggleEnabled)
                .testTag("arp_step_enable_$stepIndex"),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) StudioCyan else if (spec.enabled) StudioPlayGreen else StudioTextMuted)
                )
                Text(
                    "${stepIndex + 1}",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = if (spec.enabled) StudioTextPrimary else StudioTextMuted
                )
            }
        }

        // Note Selector (1, 2, 3, 4, 5, ALL, RND)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(
                    when (spec.noteSelector) {
                        ArpNoteSelector.ALL -> StudioCyan.copy(alpha = 0.24f)
                        ArpNoteSelector.RND -> StudioSoloAmber.copy(alpha = 0.24f)
                        else -> StudioObsidian.copy(alpha = 0.85f)
                    }
                )
                .border(
                    1.dp,
                    if (spec.enabled) StudioLoopIndigo.copy(alpha = 0.55f) else StudioBorder,
                    RoundedCornerShape(5.dp)
                )
                .clickable(onClick = onCycleNoteSelector)
                .testTag("arp_step_note_$stepIndex"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = spec.noteSelector.label,
                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = if (spec.enabled) StudioTextPrimary else StudioTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }

        // Octave (-1, 0, +1)
        val octText = when (spec.octaveOffset) {
            -1 -> "-1"
            1 -> "+1"
            else -> "0"
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(19.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    if (spec.octaveOffset != 0) StudioLoopIndigo.copy(alpha = 0.28f)
                    else StudioObsidian.copy(alpha = 0.65f)
                )
                .clickable(onClick = onCycleOctave)
                .testTag("arp_step_oct_$stepIndex"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "O$octText",
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                color = if (spec.octaveOffset != 0) StudioCyan else StudioTextSecondary
            )
        }

        // Tie Toggle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(19.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (spec.tie) StudioSoloAmber.copy(alpha = 0.30f) else StudioObsidian.copy(alpha = 0.65f))
                .border(
                    width = 0.8.dp,
                    color = if (spec.tie) StudioSoloAmber else StudioBorder.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(4.dp)
                )
                .clickable(onClick = onToggleTie)
                .testTag("arp_step_tie_$stepIndex"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (spec.tie) "TIE" else "—",
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = if (spec.tie) StudioSoloAmber else StudioTextMuted
            )
        }

        // Interactive Velocity Bar
        val velFrac = (spec.velocity / 127f).coerceIn(0.12f, 1f)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(5.dp))
                .background(StudioObsidian)
                .border(0.8.dp, StudioBorder.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                .pointerInput(stepIndex) {
                    detectTapGestures { offset ->
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val frac = (1f - offset.y / h).coerceIn(0.15f, 1f)
                        onVelocityChange((frac * 127f).roundToInt())
                    }
                }
                .pointerInput(stepIndex) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val frac = (1f - change.position.y / h).coerceIn(0.15f, 1f)
                        onVelocityChange((frac * 127f).roundToInt())
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(velFrac)
                    .background(
                        Brush.verticalGradient(
                            colors = if (spec.enabled) {
                                listOf(stepAccent, stepAccent.copy(alpha = 0.45f))
                            } else {
                                listOf(StudioTextMuted.copy(alpha = 0.35f), StudioTextMuted.copy(alpha = 0.15f))
                            }
                        )
                    )
            )
            Text(
                text = "${spec.velocity}",
                style = MonoReadoutSmall.copy(fontSize = 7.sp),
                color = StudioTextPrimary.copy(alpha = 0.85f),
                modifier = Modifier.padding(bottom = 1.dp)
            )
        }
    }
}

@Composable
private fun ArpChip(
    label: String,
    active: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .liquidGlassCapsule(active = active, accent = accent, shape = RoundedCornerShape(8.dp))
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (active) StudioTextPrimary else StudioTextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun SmallStepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(StudioPanelHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = StudioTextPrimary
        )
    }
}
