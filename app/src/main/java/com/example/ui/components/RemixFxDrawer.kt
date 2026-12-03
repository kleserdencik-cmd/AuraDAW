package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.RemixFxState
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioLcdBg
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
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard

/**
 * Logic Pro for iPad Remix FX Multi-Touch Performance Drawer:
 * - Left XY Pad: Real-time SVF Filter (LPF <-> FLAT <-> HPF + Resonance Y) with FX Lock
 * - Center Performance Pads: Vinyl Tape Stop, Reverse, Tempo-Synced 1/16 Gate, Downsampler/Bitcrusher
 * - Right XY Pad: Tempo-Synced Beat Repeater (1/2, 1/4, 1/8, 1/16, 1/32 + Wet Mix Y) with FX Lock
 */
@Composable
fun RemixFxDrawer(
    state: RemixFxState,
    bpm: Double,
    onUpdateState: ((RemixFxState) -> RemixFxState) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val curState by rememberUpdatedState(state)
    val curUpdate by rememberUpdatedState(onUpdateState)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("remix_fx_drawer")
    ) {
        // Top Remix FX Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioAapPurple)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Bypass / Power Pill
            Row(
                modifier = Modifier
                    .liquidGlassCapsule(
                        active = !state.bypass,
                        accent = StudioAapPurple,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .appleBouncyClick(glowColor = StudioAapPurple) { onUpdateState { it.copy(bypass = !it.bypass) } }
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("remix_fx_bypass_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PowerSettingsNew,
                    contentDescription = "Remix FX Power",
                    tint = if (!state.bypass) StudioAapPurple else StudioTextMuted,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "REMIX FX",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (!state.bypass) StudioTextPrimary else StudioTextMuted
                )
            }

            // Active status LED
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (state.isAnyFxEngaged) StudioPlayGreen else StudioTextMuted.copy(alpha = 0.4f))
            )
            Text(
                text = if (state.isAnyFxEngaged) "АКТИВЕН LIVE FX · ${bpm.toInt()} BPM" else "Удерживайте XY-пэды или кнопки FX во время воспроизведения",
                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                color = if (state.isAnyFxEngaged) StudioPlayGreen else StudioTextSecondary,
                modifier = Modifier.weight(1f)
            )

            // Filter Lock Pill
            RemixLockChip(
                label = "Блок фильтра",
                locked = state.filterLocked,
                accent = StudioCyanBright,
                tag = "remix_lock_filter_btn",
                onClick = { onUpdateState { it.copy(filterLocked = !it.filterLocked) } }
            )

            // Repeater Lock Pill
            RemixLockChip(
                label = "Блок повтора",
                locked = state.repeatLocked,
                accent = StudioAapPurple,
                tag = "remix_lock_repeat_btn",
                onClick = { onUpdateState { it.copy(repeatLocked = !it.repeatLocked) } }
            )

            // Reset All FX
            Row(
                modifier = Modifier
                    .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(onClick = onReset)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("remix_reset_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = "Сбросить FX", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text("Сброс", fontSize = 11.sp, color = StudioTextSecondary)
            }
        }

        // Main Performance Surface: Left Filter XY | Center 2x2 FX Pads | Right Repeater XY
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. LEFT XY PAD: FILTER (LPF / FLAT / HPF + Resonance)
            val filterEngaged = !state.bypass && (state.filterActive || state.filterLocked)
            val filterStatus = when {
                !filterEngaged -> "FLAT"
                state.filterX < 0.48f -> "LPF ${(160 + (state.filterX / 0.48f) * 8000).toInt()}Hz"
                state.filterX > 0.52f -> "HPF ${(80 + ((state.filterX - 0.52f) / 0.48f) * 6200).toInt()}Hz"
                else -> "FLAT"
            }
            Column(
                modifier = Modifier
                    .weight(1.25f)
                    .fillMaxHeight()
                    .liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyanBright, highlighted = filterEngaged)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("FILTER XY", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioCyanBright)
                    Text(filterStatus, style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (filterEngaged) StudioTextPrimary else StudioTextMuted)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioObsidian)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                fun updateFrom(pos: Offset, active: Boolean) {
                                    val nx = (pos.x / w).coerceIn(0f, 1f)
                                    val ny = (1f - pos.y / h).coerceIn(0f, 1f)
                                    curUpdate { it.copy(filterX = nx, filterY = ny, filterActive = active, bypass = false) }
                                }
                                updateFrom(down.position, true)
                                var pointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        curUpdate { it.copy(filterActive = false) }
                                        break
                                    }
                                    change.consume()
                                    updateFrom(change.position, true)
                                }
                            }
                        }
                        .testTag("remix_filter_xy_pad")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        // Grid + Center FLAT line
                        for (i in 1..3) {
                            drawLine(StudioGridLine, Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), 1f)
                            drawLine(StudioGridLine, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
                        }
                        drawLine(StudioCyan.copy(alpha = 0.45f), Offset(w * 0.5f, 0f), Offset(w * 0.5f, h), 2f)

                        val px = state.filterX * w
                        val py = (1f - state.filterY) * h
                        val glowColor = if (filterEngaged) StudioCyanBright else StudioTextMuted
                        if (filterEngaged) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(glowColor.copy(alpha = 0.45f), Color.Transparent),
                                    center = Offset(px, py),
                                    radius = 58f
                                ),
                                radius = 58f,
                                center = Offset(px, py)
                            )
                        }
                        drawLine(glowColor.copy(alpha = 0.4f), Offset(px, 0f), Offset(px, h), 1.5f)
                        drawLine(glowColor.copy(alpha = 0.4f), Offset(0f, py), Offset(w, py), 1.5f)
                        drawCircle(glowColor, radius = if (filterEngaged) 14f else 10f, center = Offset(px, py), style = Stroke(width = 3f))
                        drawCircle(Color.White, radius = 4f, center = Offset(px, py))
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("LPF", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                        Text("RESO ↑", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                        Text("HPF", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                    }
                }
            }

            // 2. CENTER PERFORMANCE FX PADS (2x2 Grid: Tape Stop, Reverse, Gate, Crush)
            Column(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemixPerformancePad(
                        title = "TAPE STOP",
                        subtitle = "Винил-тормоз",
                        active = !state.bypass && state.tapeStopActive,
                        accent = StudioSoloAmber,
                        tag = "remix_pad_tape_stop",
                        onToggle = { onUpdateState { it.copy(tapeStopActive = !it.tapeStopActive, bypass = false) } },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    RemixPerformancePad(
                        title = "REVERSE",
                        subtitle = "Реверс микса",
                        active = !state.bypass && state.reverseActive,
                        accent = StudioAapPurple,
                        tag = "remix_pad_reverse",
                        onToggle = { onUpdateState { it.copy(reverseActive = !it.reverseActive, bypass = false) } },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemixPerformancePad(
                        title = "GATE 1/16",
                        subtitle = "Транс-гейт",
                        active = !state.bypass && state.gateActive,
                        accent = StudioPlayGreen,
                        tag = "remix_pad_gate",
                        onToggle = { onUpdateState { it.copy(gateActive = !it.gateActive, bypass = false) } },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    RemixPerformancePad(
                        title = "CRUSH",
                        subtitle = "Lo-Fi Bitcrush",
                        active = !state.bypass && state.downsamplerActive,
                        accent = StudioDangerRed,
                        tag = "remix_pad_crush",
                        onToggle = { onUpdateState { it.copy(downsamplerActive = !it.downsamplerActive, bypass = false) } },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }

            // 3. RIGHT XY PAD: BEAT REPEATER (1/2, 1/4, 1/8, 1/16, 1/32 + Wet Mix Y)
            val repeatEngaged = !state.bypass && (state.repeatActive || state.repeatLocked)
            Column(
                modifier = Modifier
                    .weight(1.25f)
                    .fillMaxHeight()
                    .liquidGlassCard(cornerRadius = 14.dp, accent = StudioAapPurple, highlighted = repeatEngaged)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("REPEATER XY", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioAapPurple)
                    Text(
                        text = if (repeatEngaged) "${state.repeatDivisionLabel} · ${(state.repeatY * 100).toInt()}%" else "ГОТОВ",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (repeatEngaged) StudioTextPrimary else StudioTextMuted
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioObsidian)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                fun updateFrom(pos: Offset, active: Boolean) {
                                    val nx = (pos.x / w).coerceIn(0f, 1f)
                                    val ny = (1f - pos.y / h).coerceIn(0.15f, 1f)
                                    curUpdate { it.copy(repeatX = nx, repeatY = ny, repeatActive = active, bypass = false) }
                                }
                                updateFrom(down.position, true)
                                val pointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        curUpdate { it.copy(repeatActive = false) }
                                        break
                                    }
                                    change.consume()
                                    updateFrom(change.position, true)
                                }
                            }
                        }
                        .testTag("remix_repeater_xy_pad")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val activeBand = (state.repeatX * 5f).toInt().coerceIn(0, 4)
                        // Highlight active division column
                        if (repeatEngaged) {
                            drawRect(
                                color = StudioAapPurple.copy(alpha = 0.22f),
                                topLeft = Offset(activeBand * (w / 5f), 0f),
                                size = androidx.compose.ui.geometry.Size(w / 5f, h)
                            )
                        }
                        for (i in 1..4) {
                            drawLine(StudioGridLine, Offset(w * i / 5f, 0f), Offset(w * i / 5f, h), 1.5f)
                        }
                        for (i in 1..3) {
                            drawLine(StudioGridLine, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
                        }

                        val px = state.repeatX * w
                        val py = (1f - state.repeatY) * h
                        val glowColor = if (repeatEngaged) StudioAapPurple else StudioTextMuted
                        if (repeatEngaged) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(glowColor.copy(alpha = 0.5f), Color.Transparent),
                                    center = Offset(px, py),
                                    radius = 58f
                                ),
                                radius = 58f,
                                center = Offset(px, py)
                            )
                        }
                        drawCircle(glowColor, radius = if (repeatEngaged) 14f else 10f, center = Offset(px, py), style = Stroke(width = 3f))
                        drawCircle(Color.White, radius = 4f, center = Offset(px, py))
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        listOf("1/2", "1/4", "1/8", "1/16", "1/32").forEach { div ->
                            val isHit = repeatEngaged && state.repeatDivisionLabel == div
                            Text(
                                text = div,
                                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = if (isHit) FontWeight.Bold else FontWeight.Normal),
                                color = if (isHit) StudioLoopIndigo else StudioTextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemixLockChip(
    label: String,
    locked: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .liquidGlassCapsule(
                active = locked,
                accent = accent,
                shape = RoundedCornerShape(10.dp)
            )
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = if (locked) Icons.Default.Lock else Icons.Default.LockOpen,
            contentDescription = label,
            tint = if (locked) accent else StudioTextSecondary,
            modifier = Modifier.size(13.dp)
        )
        Text(label, fontSize = 10.sp, fontWeight = if (locked) FontWeight.Bold else FontWeight.Medium, color = if (locked) accent else StudioTextSecondary)
    }
}

@Composable
private fun RemixPerformancePad(
    title: String,
    subtitle: String,
    active: Boolean,
    accent: Color,
    tag: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .liquidGlassCard(cornerRadius = 14.dp, accent = accent, highlighted = active)
            .appleBouncyClick(pressedScale = 0.93f, glowColor = accent, onClick = onToggle)
            .padding(8.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (active) accent else StudioTextMuted.copy(alpha = 0.35f))
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 12.sp),
            color = if (active) accent else StudioTextPrimary,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
            color = StudioTextSecondary,
            textAlign = TextAlign.Center
        )
    }
}
