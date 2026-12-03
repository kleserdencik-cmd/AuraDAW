package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutLarge
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.util.Locale
import kotlin.math.round

/**
 * Reusable Logic Pro for iPad Numeric Input Dialog (Guide pp. 31-32):
 * - Decrement (-) and Increment (+) buttons
 * - Rotary Scroll Wheel mode (drag vertically through neighboring values)
 * - Full Numeric Keypad mode (0-9, +/-, decimal, Delete, Return)
 * - Optional Tap Tempo button for BPM entry
 */
@Composable
fun NumericInputDialog(
    title: String,
    initialValue: Double,
    minValue: Double,
    maxValue: Double,
    step: Double = 1.0,
    unitSuffix: String = "",
    allowNegative: Boolean = minValue < 0.0,
    allowDecimals: Boolean = step < 1.0,
    showTapTempo: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var currentValue by remember { mutableDoubleStateOf(initialValue.coerceIn(minValue, maxValue)) }
    var useKeypad by remember { mutableStateOf(false) }
    var keypadBuffer by remember { mutableStateOf("") }
    val tapTimes = remember { mutableStateListOf<Long>() }

    fun formatVal(v: Double): String = if (allowDecimals) {
        String.format(Locale.US, "%.1f", v)
    } else {
        v.toInt().toString()
    }

    fun applyBufferIfValid() {
        keypadBuffer.toDoubleOrNull()?.let { parsed ->
            currentValue = parsed.coerceIn(minValue, maxValue)
        }
        keypadBuffer = ""
    }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 360.dp,
        modifier = Modifier.testTag("numeric_input_dialog")
    ) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                LiquidSlidingPillRow(
                    selectedIndex = if (useKeypad) 1 else 0,
                    itemCount = 2,
                    accentColor = StudioCyan,
                    pillHeight = 28.dp,
                    itemSpacing = 2.dp
                ) { registerTab ->
                    ModeChip("Колесо", !useKeypad, registerTab(0)) {
                        applyBufferIfValid()
                        useKeypad = false
                    }
                    ModeChip("Клавиши", useKeypad, registerTab(1)) {
                        keypadBuffer = ""
                        useKeypad = true
                    }
                }
            }

                // Readout + Decrement / Increment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StepButton("−") {
                        applyBufferIfValid()
                        currentValue = (currentValue - step).coerceIn(minValue, maxValue)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioLcdBg)
                            .border(1.dp, StudioCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val display = if (useKeypad && keypadBuffer.isNotEmpty()) keypadBuffer else formatVal(currentValue)
                        Text(
                            text = if (unitSuffix.isNotEmpty()) "$display $unitSuffix" else display,
                            style = MonoReadoutLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                            color = StudioCyanBright
                        )
                    }
                    StepButton("+") {
                        applyBufferIfValid()
                        currentValue = (currentValue + step).coerceIn(minValue, maxValue)
                    }
                }

                if (!useKeypad) {
                    // Scroll Wheel Mode
                    var dragAccum = remember { 0f }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyan)
                            .pointerInput(step, minValue, maxValue) {
                                detectVerticalDragGestures(
                                    onDragEnd = { dragAccum = 0f },
                                    onVerticalDrag = { _, dragAmount ->
                                        dragAccum -= dragAmount
                                        val pxPerStep = 22f
                                        while (dragAccum >= pxPerStep) {
                                            currentValue = (currentValue + step).coerceIn(minValue, maxValue)
                                            dragAccum -= pxPerStep
                                        }
                                        while (dragAccum <= -pxPerStep) {
                                            currentValue = (currentValue - step).coerceIn(minValue, maxValue)
                                            dragAccum += pxPerStep
                                        }
                                    }
                                )
                            }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        listOf(-2, -1, 0, 1, 2).forEach { offset ->
                            val v = currentValue + offset * step
                            val inBounds = v in minValue..maxValue
                            val isCenter = offset == 0
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (isCenter) 0.84f else 0.65f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isCenter) StudioCyan.copy(alpha = 0.22f) else StudioObsidian)
                                    .clickable(enabled = inBounds && !isCenter) { currentValue = v }
                                    .padding(vertical = if (isCenter) 5.dp else 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (inBounds) formatVal(v) else "·",
                                    style = if (isCenter) MonoReadoutLarge else MonoReadoutSmall,
                                    color = when {
                                        isCenter -> StudioTextPrimary
                                        offset == -1 || offset == 1 -> StudioTextSecondary
                                        else -> StudioTextSecondary.copy(alpha = 0.45f)
                                    }
                                )
                            }
                        }
                    }
                } else {
                    // Numeric Keypad Mode
                    val rows = listOf(
                        listOf("7", "8", "9"),
                        listOf("4", "5", "6"),
                        listOf("1", "2", "3"),
                        listOf(if (allowNegative) "±" else if (allowDecimals) "." else "C", "0", "⌫")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { key ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .liquidGlassCapsule(active = false, accent = StudioCyan, shape = RoundedCornerShape(11.dp))
                                            .appleBouncyClick {
                                                when (key) {
                                                    "⌫" -> keypadBuffer = keypadBuffer.dropLast(1)
                                                    "C" -> keypadBuffer = ""
                                                    "±" -> {
                                                        if (keypadBuffer.isEmpty()) {
                                                            currentValue = (-currentValue).coerceIn(minValue, maxValue)
                                                        } else if (keypadBuffer.startsWith("-")) {
                                                            keypadBuffer = keypadBuffer.drop(1)
                                                        } else {
                                                            keypadBuffer = "-$keypadBuffer"
                                                        }
                                                    }
                                                    "." -> if (!keypadBuffer.contains(".")) {
                                                        keypadBuffer = if (keypadBuffer.isEmpty()) "0." else "$keypadBuffer."
                                                    }
                                                    else -> if (keypadBuffer.length < 7) keypadBuffer += key
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(key, style = MonoReadoutLarge, color = StudioTextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                if (showTapTempo) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .liquidGlassCapsule(active = tapTimes.isNotEmpty(), accent = StudioLoopIndigo, shape = RoundedCornerShape(12.dp))
                            .appleBouncyClick {
                                val now = System.currentTimeMillis()
                                if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2200L) tapTimes.clear()
                                tapTimes.add(now)
                                if (tapTimes.size > 6) tapTimes.removeAt(0)
                                if (tapTimes.size >= 2) {
                                    val diffs = (1 until tapTimes.size).map { tapTimes[it] - tapTimes[it - 1] }
                                    val avgMs = diffs.average().coerceAtLeast(250.0)
                                    val bpm = round((60_000.0 / avgMs) * 2.0) / 2.0
                                    currentValue = bpm.coerceIn(minValue, maxValue)
                                    keypadBuffer = ""
                                }
                            }
                            .testTag("tap_tempo_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("TAP TEMPO (${tapTimes.size.coerceAtMost(6)} тапов)", style = MaterialTheme.typography.labelLarge, color = StudioLoopIndigo)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = false, shape = CircleShape)
                            .appleBouncyClick(onClick = onDismiss)
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) { Text("Отмена", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = true, accent = StudioCyan, shape = CircleShape)
                            .appleBouncyClick {
                                applyBufferIfValid()
                                onConfirm(currentValue)
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                            .testTag("numeric_confirm_button")
                    ) {
                        Text("Применить", style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
        }
    }
}

@Composable
private fun ModeChip(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) StudioTextPrimary else StudioTextSecondary
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(48.dp)
            .height(48.dp)
            .liquidGlassCapsule(active = false, accent = StudioCyan, shape = RoundedCornerShape(12.dp))
            .appleBouncyClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MonoReadoutLarge.copy(fontSize = 22.sp), color = StudioTextPrimary)
    }
}
