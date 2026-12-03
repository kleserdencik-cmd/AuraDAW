package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.StereoPeakLevel
import com.example.ui.theme.tick
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.VuGreen
import com.example.ui.theme.VuOrange
import com.example.ui.theme.VuRed
import com.example.ui.theme.VuYellow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun RotaryPanKnob(
    pan: Float,
    accentColor: Color,
    onPanChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val currentPan by rememberUpdatedState(pan)
    val currentOnPanChange by rememberUpdatedState(onPanChange)

    Canvas(
        modifier = Modifier
            .size(44.dp)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    haptic.tick()
                    currentOnPanChange(0f)
                })
            }
            .pointerInput(Unit) {
                var dragValue = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragValue = currentPan },
                    onVerticalDrag = { _, dragAmount ->
                        dragValue = (dragValue - dragAmount / 90f).coerceIn(-1f, 1f)
                        currentOnPanChange(dragValue)
                    }
                )
            }
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.42f

        drawArc(
            color = StudioObsidian,
            startAngle = 135f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        )

        drawArc(
            color = accentColor,
            startAngle = 270f,
            sweepAngle = pan * 135f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        )

        drawCircle(color = StudioGraphite, radius = radius * 0.72f, center = center)
        drawCircle(
            color = StudioBorder,
            radius = radius * 0.72f,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )

        val angleRad = ((270f + pan * 135f) * PI / 180.0)
        val end = Offset(
            x = center.x + cos(angleRad).toFloat() * radius * 0.6f,
            y = center.y + sin(angleRad).toFloat() * radius * 0.6f
        )
        drawLine(
            color = StudioTextPrimary,
            start = center,
            end = end,
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
internal fun VerticalStudioFader(
    value: Float,
    maxValue: Float,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentValue by rememberUpdatedState(value)
    val currentMaxValue by rememberUpdatedState(maxValue)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        haptic.tick()
                        currentOnValueChange(1.0f.coerceAtMost(currentMaxValue))
                    },
                    onTap = { offset ->
                        val pad = 16.dp.toPx()
                        val usableH = (size.height - pad * 2).coerceAtLeast(1f)
                        val norm = (1f - ((offset.y - pad) / usableH)).coerceIn(0f, 1f)
                        currentOnValueChange(norm * currentMaxValue)
                    }
                )
            }
            .pointerInput(Unit) {
                var dragValue = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragValue = currentValue },
                    onVerticalDrag = { _, dragAmount ->
                        val usableH = (size.height - 32.dp.toPx()).coerceAtLeast(1f)
                        dragValue = (dragValue - (dragAmount / usableH) * currentMaxValue).coerceIn(0f, currentMaxValue)
                        currentOnValueChange(dragValue)
                    }
                )
            }
    ) {
        val pad = 16.dp.toPx()
        val usableH = (size.height - pad * 2).coerceAtLeast(1f)
        val cx = size.width / 2f
        val norm = (value / maxValue).coerceIn(0f, 1f)
        val thumbY = pad + (1f - norm) * usableH

        for (i in 0..8) {
            val ty = pad + usableH * (i / 8f)
            val tickLen = if (i == 2 || i == 4 || i == 8) 9.dp.toPx() else 5.dp.toPx()
            drawLine(
                color = if (i == 2) StudioCyan.copy(alpha = 0.7f) else StudioBorder,
                start = Offset(cx - 14.dp.toPx(), ty),
                end = Offset(cx - 14.dp.toPx() + tickLen, ty),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = if (i == 2) StudioCyan.copy(alpha = 0.7f) else StudioBorder,
                start = Offset(cx + 14.dp.toPx() - tickLen, ty),
                end = Offset(cx + 14.dp.toPx(), ty),
                strokeWidth = 1.dp.toPx()
            )
        }

        drawRoundRect(
            color = StudioObsidian,
            topLeft = Offset(cx - 3.dp.toPx(), pad),
            size = Size(6.dp.toPx(), usableH),
            cornerRadius = CornerRadius(3.dp.toPx())
        )

        drawRoundRect(
            color = accentColor.copy(alpha = 0.8f),
            topLeft = Offset(cx - 2.dp.toPx(), thumbY),
            size = Size(4.dp.toPx(), (pad + usableH - thumbY).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(2.dp.toPx())
        )

        val capW = 30.dp.toPx()
        val capH = 22.dp.toPx()
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF334155)),
                startY = thumbY - capH / 2f,
                endY = thumbY + capH / 2f
            ),
            topLeft = Offset(cx - capW / 2f, thumbY - capH / 2f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(4.dp.toPx())
        )
        drawRoundRect(
            color = StudioBorder,
            topLeft = Offset(cx - capW / 2f, thumbY - capH / 2f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(4.dp.toPx()),
            style = Stroke(width = 1.dp.toPx())
        )
        drawLine(
            color = accentColor,
            start = Offset(cx - capW / 2f + 4.dp.toPx(), thumbY),
            end = Offset(cx + capW / 2f - 4.dp.toPx(), thumbY),
            strokeWidth = 2.dp.toPx()
        )
    }
}

@Composable
fun StereoLedVuMeter(
    level: StereoPeakLevel,
    modifier: Modifier = Modifier
) {
    StereoLedVuMeter(levelProvider = { level }, modifier = modifier)
}

@Composable
fun StereoLedVuMeter(
    levelProvider: () -> StereoPeakLevel,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val level = levelProvider()
        val segments = 18
        val gap = 2.dp.toPx()
        val segH = ((size.height - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val colGap = 3.dp.toPx()
        val colW = ((size.width - colGap) / 2f).coerceAtLeast(4f)

        val channels = listOf(level.left.coerceIn(0f, 1.05f), level.right.coerceIn(0f, 1.05f))

        channels.forEachIndexed { chIdx, value ->
            val x = chIdx * (colW + colGap)
            for (s in 0 until segments) {
                val threshold = (s + 1).toFloat() / segments
                val y = size.height - (s + 1) * segH - s * gap
                val lit = value >= threshold * 0.92f
                val activeColor = when {
                    s >= segments - 2 -> VuRed
                    s >= segments - 5 -> VuOrange
                    s >= segments - 8 -> VuYellow
                    else -> VuGreen
                }
                drawRoundRect(
                    color = if (lit) activeColor else Color(0xFF151C28),
                    topLeft = Offset(x, y),
                    size = Size(colW, segH),
                    cornerRadius = CornerRadius(1.5.dp.toPx())
                )
            }
        }
    }
}

@Composable
fun StudioRotaryKnob(
    label: String,
    value: Float,
    defaultValue: Float,
    accentColor: Color,
    onValueChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val currentValue by rememberUpdatedState(value)
    val currentDefault by rememberUpdatedState(defaultValue)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Canvas(
            modifier = Modifier
                .size(46.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        haptic.tick()
                        currentOnValueChange(currentDefault)
                    })
                }
                .pointerInput(Unit) {
                    var dragValue = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragValue = currentValue },
                        onVerticalDrag = { _, dragAmount ->
                            dragValue = (dragValue - dragAmount / 120f).coerceIn(0f, 1f)
                            currentOnValueChange(dragValue)
                        }
                    )
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.42f

            drawArc(
                color = StudioObsidian,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = accentColor,
                startAngle = 135f,
                sweepAngle = (value.coerceIn(0f, 1f) * 270f).coerceAtLeast(4f),
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0xFF333946), Color(0xFF1A1D24)), center = center),
                radius = radius * 0.72f,
                center = center
            )
            drawCircle(
                color = StudioBorder,
                radius = radius * 0.72f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            val angleRad = ((135f + value.coerceIn(0f, 1f) * 270f) * PI / 180.0)
            val end = Offset(
                x = center.x + cos(angleRad).toFloat() * radius * 0.58f,
                y = center.y + sin(angleRad).toFloat() * radius * 0.58f
            )
            drawLine(
                color = StudioTextPrimary,
                start = center,
                end = end,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 8.sp),
            color = StudioTextSecondary
        )
        Text(
            text = "${(value * 100).toInt()}%",
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = StudioTextPrimary
        )
    }
}
