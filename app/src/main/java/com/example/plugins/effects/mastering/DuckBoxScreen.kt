package com.example.plugins.effects.mastering

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val DuckCyan = Color(0xFF38BDF8)

/**
 * Compact mini envelope curve preview for DuckBox Plug-in Tiles.
 */
@Composable
fun DuckBoxMiniCurvePreview(
    params: Map<String, Float>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val defCurve = remember { DuckBoxParams.classicPumpCurve() }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(StudioObsidian.copy(alpha = 0.72f))
    ) {
        val w = size.width
        val h = size.height
        val path = Path()
        val fill = Path()
        val n = DuckBoxParams.CURVE_POINTS
        for (i in 0 until n) {
            val v = (params[DuckBoxParams.pt(i)] ?: defCurve[i]).coerceIn(0f, 1f)
            val x = (i.toFloat() / (n - 1)) * w
            val y = (1f - v) * (h - 4f) + 2f
            if (i == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(w, h)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.34f), Color.Transparent)))
        drawPath(path, accent, style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DuckBoxScreen(ctx: PluginUiContext) {
    val params = ctx.params
    val defCurve = remember { DuckBoxParams.classicPumpCurve() }
    val waveBins = remember { FloatArray(DuckBoxTelemetryBus.WAVE_BINS) }
    var livePhase by remember { mutableFloatStateOf(0f) }
    var animTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        while (true) {
            DuckBoxTelemetryBus.copyWaveform(waveBins)
            livePhase = DuckBoxTelemetryBus.currentPhase
            animTick++
            delay(33L)
        }
    }

    val mix = (params[DuckBoxParams.MIX] ?: 0.88f).coerceIn(0f, 1f)
    val rate = DuckBoxRate.fromParam(params[DuckBoxParams.RATE] ?: 0f)
    val smoothMs = (params[DuckBoxParams.SMOOTH_MS] ?: 4f).coerceIn(1f, 15f)
    val phaseOff = (params[DuckBoxParams.PHASE_OFFSET] ?: 0f).coerceIn(-0.5f, 0.5f)
    val lowOnly = (params[DuckBoxParams.LOW_ONLY_SPLIT] ?: 0f) >= 0.5f

    fun paintPoint(xPx: Float, yPx: Float, wPx: Float, hPx: Float) {
        val idx = ((xPx / wPx.coerceAtLeast(1f)) * (DuckBoxParams.CURVE_POINTS - 1)).roundToInt()
            .coerceIn(0, DuckBoxParams.CURVE_POINTS - 1)
        val level = (1f - (yPx / hPx.coerceAtLeast(1f))).coerceIn(0f, 1f)
        ctx.onParamChange(DuckBoxParams.pt(idx), level)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("duck_box_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Top Bar: Rate + Band Split Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("СЕТКА:", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = DuckCyan)
                DuckBoxRate.entries.forEach { r ->
                    val active = r == rate
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = active, accent = DuckCyan, shape = RoundedCornerShape(9.dp))
                            .appleBouncyClick(glowColor = DuckCyan) { ctx.onParamChange(DuckBoxParams.RATE, r.index.toFloat()) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("duck_box_rate_${r.index}")
                    ) {
                        Text(r.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (active) DuckCyan else StudioTextSecondary)
                    }
                }
            }

            // Band Split (Full / Low < 200 Hz)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = !lowOnly, accent = DuckCyan, shape = RoundedCornerShape(9.dp))
                        .appleBouncyClick { ctx.onParamChange(DuckBoxParams.LOW_ONLY_SPLIT, 0f) }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("duck_box_split_full")
                ) {
                    Text("Full", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (!lowOnly) DuckCyan else StudioTextSecondary)
                }
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = lowOnly, accent = Color(0xFFFB923C), shape = RoundedCornerShape(9.dp))
                        .appleBouncyClick { ctx.onParamChange(DuckBoxParams.LOW_ONLY_SPLIT, 1f) }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("duck_box_split_low")
                ) {
                    Text("Low <200Hz", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (lowOnly) Color(0xFFFB923C) else StudioTextSecondary)
                }
            }
        }

        // 2. Large Interactive Shaper Canvas (Live Audio Waveform + Finger-Drawable 32-Point Curve + Synced Phase Cursor)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(225.dp)
                .liquidGlassCard(cornerRadius = 16.dp, accent = DuckCyan, highlighted = true)
                .padding(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF070C14))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            paintPoint(offset.x, offset.y, size.width.toFloat(), size.height.toFloat())
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            paintPoint(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                        }
                    }
                    .testTag("duck_box_canvas")
            ) {
                val _tick = animTick
                val w = size.width
                val h = size.height

                // Beat subdivision vertical grid (1/4 steps)
                for (g in 1..3) {
                    val x = w * (g / 4f)
                    drawLine(Color.White.copy(alpha = 0.09f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
                drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)

                // Live incoming audio waveform backdrop
                val wb = waveBins.size
                val barW = w / wb.toFloat()
                for (i in 0 until wb) {
                    val peak = waveBins[i].coerceIn(0f, 1f)
                    val barH = peak * h * 0.78f
                    val x = i * barW + barW * 0.5f
                    drawLine(
                        color = Color.White.copy(alpha = 0.14f),
                        start = Offset(x, h - barH),
                        end = Offset(x, h),
                        strokeWidth = (barW * 0.7f).coerceAtLeast(2f)
                    )
                }

                // Drawable 32-point neon sidechain curve (scaled visually by mix)
                val n = DuckBoxParams.CURVE_POINTS
                val curvePath = Path()
                val fillPath = Path()
                for (i in 0 until n) {
                    val raw = (params[DuckBoxParams.pt(i)] ?: defCurve[i]).coerceIn(0f, 1f)
                    val eff = 1f - mix + mix * raw
                    val x = (i.toFloat() / (n - 1)) * w
                    val y = (1f - eff) * (h - 14f) + 7f
                    if (i == 0) {
                        curvePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        curvePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(w, h)
                fillPath.close()

                drawPath(
                    fillPath,
                    Brush.verticalGradient(listOf(DuckCyan.copy(alpha = 0.34f), DuckCyan.copy(alpha = 0.04f)))
                )
                drawPath(curvePath, DuckCyan.copy(alpha = 0.25f), style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(curvePath, DuckCyan, style = Stroke(width = 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))

                // Synchronized beat phase playhead cursor
                val cursorX = livePhase.coerceIn(0f, 1f) * w
                drawLine(Color.White.copy(alpha = 0.85f), Offset(cursorX, 0f), Offset(cursorX, h), strokeWidth = 2f)
                val curIdx = (livePhase * (n - 1)).roundToInt().coerceIn(0, n - 1)
                val curRaw = (params[DuckBoxParams.pt(curIdx)] ?: defCurve[curIdx]).coerceIn(0f, 1f)
                val curEff = 1f - mix + mix * curRaw
                val curY = (1f - curEff) * (h - 14f) + 7f
                drawCircle(DuckCyan.copy(alpha = 0.38f), 11.dp.toPx(), Offset(cursorX, curY))
                drawCircle(Color.White, 5.dp.toPx(), Offset(cursorX, curY))
            }

            Text(
                text = "Рисуйте форму пальцем · ${rate.label}${if (lowOnly) " · Low <200Hz" else ""}",
                fontSize = 9.sp,
                color = StudioTextMuted,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
        }

        // 3. 8 Instant Curve Presets Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ctx.descriptor.presets.forEach { preset ->
                val selected = ctx.presetId == preset.name
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = selected, accent = DuckCyan, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = DuckCyan) { ctx.onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("duck_box_preset_${preset.id}")
                ) {
                    Text(preset.name, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (selected) DuckCyan else StudioTextPrimary)
                }
            }
        }

        // 4. Bottom Large Controls (MIX, SMOOTH, PHASE)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 14.dp, accent = DuckCyan)
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioRotaryKnob(
                label = "MIX",
                value = mix,
                valueText = "${(mix * 100f).roundToInt()}%",
                accent = DuckCyan,
                diameter = 74.dp,
                onValueChange = { ctx.onParamChange(DuckBoxParams.MIX, it) }
            )
            StudioRotaryKnob(
                label = "SMOOTH",
                value = ((smoothMs - 1f) / 14f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%.1f ms", smoothMs),
                accent = Color(0xFF818CF8),
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(DuckBoxParams.SMOOTH_MS, 1f + it * 14f) }
            )
            StudioRotaryKnob(
                label = "PHASE",
                value = (phaseOff + 0.5f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%+d%%", (phaseOff * 100f).roundToInt()),
                accent = Color(0xFF4ADE80),
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(DuckBoxParams.PHASE_OFFSET, it - 0.5f) }
            )
        }
    }
}
