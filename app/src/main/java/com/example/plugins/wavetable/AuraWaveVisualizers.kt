package com.example.plugins.wavetable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioTextMuted
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interactive 2D / pseudo-3D Vital-style wavetable waterfall visualizer.
 * Dragging horizontally or vertically sweeps `WT Position` in real time.
 */
@Composable
fun Wavetable3DVisualizer(
    table: MipMappedWavetable,
    position: Float,
    warpMode: Int,
    warpAmount: Float,
    accent: Color,
    enabled: Boolean,
    onPositionChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 112.dp,
    testTag: String = "aurawave_wt_canvas"
) {
    val latestPos by rememberUpdatedState(position)
    val latestOnChange by rememberUpdatedState(onPositionChange)
    val dimAlpha = if (enabled) 1f else 0.35f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF070D17),
                        StudioLcdBg,
                        Color(0xFF0A1424)
                    )
                )
            )
            .border(1.dp, accent.copy(alpha = if (enabled) 0.42f else 0.16f), RoundedCornerShape(12.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = (-dragAmount.y / size.height.coerceAtLeast(1) * 1.15f) +
                        (dragAmount.x / size.width.coerceAtLeast(1) * 0.45f)
                    latestOnChange((latestPos + delta).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val next = (1f - (offset.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                    latestOnChange(next)
                }
            }
            .testTag(testTag)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            // Subtle scope grid
            val gridColor = Color.White.copy(alpha = 0.06f)
            drawLine(gridColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)
            for (g in 1..3) {
                val gx = w * (g / 4f)
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
            }

            // Pseudo-3D waterfall depth slices (back to front)
            val sliceCount = 7
            val points = 72
            for (slice in sliceCount - 1 downTo 0) {
                val depth = slice.toFloat() / (sliceCount - 1).coerceAtLeast(1) // 0 = front/active, 1 = furthest back
                val framePos = if (slice == 0) {
                    position.coerceIn(0f, 1f)
                } else {
                    ((position + depth * 0.65f) % 1f).coerceIn(0f, 1f)
                }
                val xInset = depth * w * 0.09f
                val sliceW = w - xInset * 2f
                val yBase = h * (0.58f - depth * 0.30f)
                val amp = h * (0.34f - depth * 0.14f)

                val path = Path()
                for (i in 0..points) {
                    val t = i.toFloat() / points
                    val warpedT = previewPhaseWarp(t, warpMode, warpAmount)
                    val s = table.previewSample(framePos, warpedT).coerceIn(-1f, 1f)
                    val px = xInset + t * sliceW
                    val py = yBase - s * amp
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }

                if (slice == 0) {
                    // Active waveform glow + solid stroke + translucent fill
                    val fillPath = Path().apply {
                        addPath(path)
                        lineTo(w, yBase)
                        lineTo(0f, yBase)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(accent.copy(alpha = 0.28f * dimAlpha), Color.Transparent),
                            startY = yBase - amp,
                            endY = yBase + amp
                        )
                    )
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = 0.26f * dimAlpha),
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = 0.96f * dimAlpha),
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                } else {
                    val alpha = (0.32f * (1f - depth * 0.72f)) * dimAlpha
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = alpha),
                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Corner readouts
        Text(
            text = "${table.name} (${table.frameCount}f)",
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = accent.copy(alpha = 0.9f),
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            text = "POS ${(position * 100f).roundToInt()}% · Свайп ↕",
            style = MonoReadoutSmall.copy(fontSize = 9.sp),
            color = StudioTextMuted,
            modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun previewPhaseWarp(phase: Float, mode: Int, amount: Float): Float {
    if (mode == 0 || amount <= 0.005f) return phase
    return when (mode) {
        1 -> { // Bend
            val k = 1f + amount * 3.2f
            if (phase < 0.5f) 0.5f * (phase * 2f).pow(k)
            else 0.5f + 0.5f * (1f - (1f - (phase - 0.5f) * 2f).pow(k))
        }
        2 -> { // Sync
            val scaled = phase * (1f + amount * 5f)
            scaled - floor(scaled)
        }
        3 -> { // PWM
            val split = (0.5f - amount * 0.42f).coerceIn(0.06f, 0.5f)
            if (phase < split) (phase / split) * 0.5f else 0.5f + ((phase - split) / (1f - split)) * 0.5f
        }
        4 -> { // FM preview
            val p = phase + sin(2.0 * PI * phase).toFloat() * amount * 0.35f
            p - floor(p)
        }
        else -> phase
    }
}

/**
 * Interactive Cytomic SVF frequency-response curve visualizer (LP12 / LP24 / BP12 / HP12 / Notch).
 * Horizontal drag adjusts Cutoff; vertical drag adjusts Resonance.
 */
@Composable
fun SvfFilterResponseCanvas(
    filterType: Int,
    cutoffNorm: Float,
    resonance: Float,
    drive: Float,
    accent: Color,
    onCutoffResoChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 104.dp
) {
    val latestCut by rememberUpdatedState(cutoffNorm)
    val latestRes by rememberUpdatedState(resonance)
    val latestChange by rememberUpdatedState(onCutoffResoChange)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(StudioLcdBg)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val nextCut = (latestCut + dragAmount.x / size.width.coerceAtLeast(1)).coerceIn(0.01f, 0.995f)
                    val nextRes = (latestRes - dragAmount.y / size.height.coerceAtLeast(1)).coerceIn(0f, 0.95f)
                    latestChange(nextCut, nextRes)
                }
            }
            .testTag("aurawave_filter_canvas")
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            val grid = Color.White.copy(alpha = 0.07f)
            val zeroDbY = h * 0.45f
            drawLine(grid, Offset(0f, zeroDbY), Offset(w, zeroDbY), strokeWidth = 1f)
            for (g in 1..4) {
                drawLine(grid, Offset(w * g / 5f, 0f), Offset(w * g / 5f, h), strokeWidth = 1f)
            }

            val fc = AuraWaveParams.cutoffNormToHz(cutoffNorm)
            val q = (0.55f + resonance * 9.5f).coerceIn(0.55f, 12f)
            val steps = 84
            val path = Path()
            val minLog = ln(28f)
            val maxLog = ln(18500f)

            for (i in 0..steps) {
                val xNorm = i.toFloat() / steps
                val freq = exp(minLog + xNorm * (maxLog - minLog))
                val r = freq / fc
                val r2 = r * r
                val denom = sqrt((1f - r2) * (1f - r2) + (r / q) * (r / q)).coerceAtLeast(0.02f)

                val mag = when (filterType) {
                    0 -> 1f / denom // LP 12
                    1 -> (1f / (denom * denom)).coerceAtMost(8f) // LP 24
                    2 -> (r / q) / denom // BP 12
                    3 -> r2 / denom // HP 12
                    else -> abs(1f - r2) / denom // Notch
                }
                val db = (20f * kotlin.math.log10(mag.coerceAtLeast(0.01f))).coerceIn(-30f, 18f)
                val py = (zeroDbY - (db / 30f) * (h * 0.46f)).coerceIn(2f, h - 2f)
                val px = xNorm * w
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }

            val fill = Path().apply {
                addPath(path)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                fill,
                Brush.verticalGradient(listOf(accent.copy(alpha = 0.25f + drive * 0.14f), Color.Transparent))
            )
            drawPath(path, accent, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Cutoff handle dot
            val cx = cutoffNorm.coerceIn(0f, 1f) * w
            val cy = (zeroDbY - resonance * h * 0.36f).coerceIn(6f, h - 6f)
            drawCircle(accent.copy(alpha = 0.28f), radius = 10.dp.toPx(), center = Offset(cx, cy))
            drawCircle(accent, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
        }

        Text(
            text = "${AuraWaveParams.FILTER_TYPES.getOrElse(filterType) { "LP 24" }} · ${AuraWaveParams.formatCutoffHz(cutoffNorm)}",
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = accent,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            text = "RES ${(resonance * 100f).roundToInt()}% · DRV ${(drive * 100f).roundToInt()}%",
            style = MonoReadoutSmall.copy(fontSize = 9.sp),
            color = StudioTextMuted,
            modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Compact ADSR envelope graph for Env 1 / Env 2.
 */
@Composable
fun AdsrCurveCanvas(
    attack: Float,
    decay: Float,
    sustain: Float,
    release: Float,
    accent: Color,
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 68.dp
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(StudioLcdBg)
            .border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            val atkX = (0.04f + attack * 0.26f) * w
            val decX = atkX + (0.06f + decay * 0.28f) * w
            val susX = (decX + w * 0.18f).coerceAtMost(w * 0.78f)
            val relX = (susX + (0.06f + release * 0.22f) * w).coerceAtMost(w)
            val susY = h - sustain.coerceIn(0f, 1f) * (h * 0.88f)
            val topY = h * 0.12f

            val path = Path().apply {
                moveTo(0f, h)
                lineTo(atkX, topY)
                quadraticTo(atkX + (decX - atkX) * 0.35f, susY, decX, susY)
                lineTo(susX, susY)
                quadraticTo(susX + (relX - susX) * 0.4f, h, relX, h)
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(0f, h)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.26f), Color.Transparent)))
            drawPath(path, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Key nodes
            drawCircle(accent, 3.dp.toPx(), Offset(atkX, topY))
            drawCircle(accent, 3.dp.toPx(), Offset(decX, susY))
            drawCircle(accent, 3.dp.toPx(), Offset(susX, susY))
        }
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = accent,
            modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Interactive 64-point finger-drawable LFO curve editor on Compose Canvas.
 * Dragging draws smooth interpolated points in real time and commits custom curve updates.
 */
@Composable
fun DrawableLfoCanvas(
    points: FloatArray,
    accent: Color,
    title: String,
    rateLabel: String,
    onCurveDrawn: (FloatArray) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 112.dp,
    testTag: String = "aurawave_lfo_canvas"
) {
    // Keep a local mutable copy while dragging so stroke stays ultra-fluid
    var localCurve by remember(points.contentHashCode()) { mutableStateOf(points.copyOf()) }
    var lastDrawIdx by remember { mutableIntStateOf(-1) }
    val latestOnDrawn by rememberUpdatedState(onCurveDrawn)

    fun applyTouch(x: Float, y: Float, width: Float, heightPx: Float, interpolate: Boolean) {
        if (width <= 1f || heightPx <= 1f) return
        val idx = ((x / width) * 63f).roundToInt().coerceIn(0, 63)
        val value = (1f - (y / heightPx)).coerceIn(0f, 1f)
        val updated = localCurve.copyOf()
        if (interpolate && lastDrawIdx in 0..63 && abs(idx - lastDrawIdx) > 1) {
            val startIdx = lastDrawIdx
            val startVal = updated[startIdx]
            val steps = abs(idx - startIdx)
            val dir = if (idx > startIdx) 1 else -1
            for (s in 0..steps) {
                val frac = s.toFloat() / steps
                updated[startIdx + s * dir] = (startVal + (value - startVal) * frac).coerceIn(0f, 1f)
            }
        } else {
            updated[idx] = value
        }
        lastDrawIdx = idx
        localCurve = updated
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(StudioLcdBg)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    lastDrawIdx = -1
                    applyTouch(offset.x, offset.y, size.width.toFloat(), size.height.toFloat(), interpolate = false)
                    latestOnDrawn(localCurve.copyOf())
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        lastDrawIdx = -1
                        applyTouch(offset.x, offset.y, size.width.toFloat(), size.height.toFloat(), interpolate = false)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        applyTouch(
                            change.position.x,
                            change.position.y,
                            size.width.toFloat(),
                            size.height.toFloat(),
                            interpolate = true
                        )
                    },
                    onDragEnd = {
                        lastDrawIdx = -1
                        latestOnDrawn(localCurve.copyOf())
                    },
                    onDragCancel = {
                        lastDrawIdx = -1
                        latestOnDrawn(localCurve.copyOf())
                    }
                )
            }
            .testTag(testTag)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            val gridColor = Color.White.copy(alpha = 0.06f)
            drawLine(gridColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1f)
            for (g in 1..7) {
                val gx = w * g / 8f
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), 1f)
            }

            val path = Path()
            for (i in 0 until 64) {
                val px = (i / 63f) * w
                val py = (1f - localCurve[i].coerceIn(0f, 1f)) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }

            val fillPath = Path().apply {
                addPath(path)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(fillPath, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent)))
            drawPath(path, accent.copy(alpha = 0.25f), style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        Text(
            text = "$title · $rateLabel",
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = accent,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            text = "Рисуй кривую пальцем ✎",
            style = MonoReadoutSmall.copy(fontSize = 9.sp),
            color = StudioTextMuted,
            modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
