package com.example.plugins.effects.mastering

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt

private val AuraQGold = Color(0xFFFACC15)
private val AuraQBandColors = listOf(
    Color(0xFFFB7185),
    Color(0xFFFB923C),
    Color(0xFFFACC15),
    Color(0xFF4ADE80),
    Color(0xFF2DD4BF),
    Color(0xFF38BDF8),
    Color(0xFF818CF8),
    Color(0xFFE879F9)
)

private val MinLogFreq = ln(20.0)
private val MaxLogFreq = ln(20000.0)

private fun freqToNormX(freqHz: Float): Float =
    ((ln(freqHz.coerceIn(20f, 20000f).toDouble()) - MinLogFreq) / (MaxLogFreq - MinLogFreq)).toFloat().coerceIn(0f, 1f)

private fun normXToFreq(xNorm: Float): Float =
    exp(MinLogFreq + (MaxLogFreq - MinLogFreq) * xNorm.coerceIn(0f, 1f)).toFloat().coerceIn(20f, 20000f)

private fun gainToNormY(gainDb: Float): Float =
    (0.5f - (gainDb.coerceIn(-18f, 18f) / 36f)).coerceIn(0.02f, 0.98f)

private fun normYToGain(yNorm: Float): Float =
    ((0.5f - yNorm.coerceIn(0f, 1f)) * 36f).coerceIn(-18f, 18f)

/**
 * Compact mini EQ curve preview rendered inside AuraQ Plug-in Tiles.
 */
@Composable
fun AuraQMiniCurvePreview(
    params: Map<String, Float>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(StudioObsidian.copy(alpha = 0.72f))
    ) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f
        drawLine(
            color = Color.White.copy(alpha = 0.14f),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1f
        )
        val steps = 48
        val curvePath = Path()
        val fillPath = Path()
        for (s in 0..steps) {
            val t = s.toFloat() / steps
            val f = normXToFreq(t)
            var totalDb = 0f
            for (b in 0 until AuraQParams.BAND_COUNT) {
                if ((params[AuraQParams.enabled(b)] ?: AuraQParams.defaultEnabled[b]) < 0.5f) continue
                val type = AuraQFilterType.fromParam(params[AuraQParams.type(b)] ?: AuraQParams.defaultTypes[b].toFloat())
                val bf = params[AuraQParams.freq(b)] ?: AuraQParams.defaultFreqs[b]
                val bg = params[AuraQParams.gain(b)] ?: 0f
                val bq = params[AuraQParams.q(b)] ?: 0.75f
                totalDb += CytomicTptSvf.bandMagnitudeDb(type, bf, bg, bq, f)
            }
            val x = t * w
            val y = (midY - (totalDb.coerceIn(-18f, 18f) / 18f) * (h * 0.44f)).coerceIn(2f, h - 2f)
            if (s == 0) {
                curvePath.moveTo(x, y)
                fillPath.moveTo(x, midY)
                fillPath.lineTo(x, y)
            } else {
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, midY)
        fillPath.close()
        drawPath(fillPath, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent)))
        drawPath(curvePath, accent, style = Stroke(width = 2f, cap = StrokeCap.Round))
    }
}

@Composable
fun AuraQScreen(ctx: PluginUiContext) {
    val params = ctx.params
    var selectedBand by remember { mutableIntStateOf(1) }
    var animTick by remember { mutableLongStateOf(0L) }

    val fftAnalyzer = remember { AuraQFftAnalyzer(binsCount = 96) }
    val fftDb = remember { FloatArray(96) { -72f } }
    val dynOffsets = remember { FloatArray(AuraQParams.BAND_COUNT) }

    LaunchedEffect(Unit) {
        while (true) {
            fftAnalyzer.computeSpectrumDb(fftDb)
            AuraQTelemetryBus.readBandDynamicGains(dynOffsets)
            animTick++
            delay(33L) // ~30 FPS UI-side FFT & dynamic shadow animation
        }
    }

    fun p(id: String, fallback: Float): Float = params[id] ?: fallback
    fun isBandEnabled(b: Int): Boolean = p(AuraQParams.enabled(b), AuraQParams.defaultEnabled[b]) >= 0.5f
    fun bandType(b: Int): AuraQFilterType = AuraQFilterType.fromParam(p(AuraQParams.type(b), AuraQParams.defaultTypes[b].toFloat()))
    fun bandFreq(b: Int): Float = p(AuraQParams.freq(b), AuraQParams.defaultFreqs[b])
    fun bandGain(b: Int): Float = p(AuraQParams.gain(b), 0f)
    fun bandQ(b: Int): Float = p(AuraQParams.q(b), 0.75f)
    fun bandDyn(b: Int): Float = p(AuraQParams.dynRange(b), 0f)

    val soloBand = p(AuraQParams.SOLO_BAND, -1f).roundToInt()

    fun applyBatchOrSingle(updates: Map<String, Float>) {
        val batch = ctx.onBatchParamsChange
        if (batch != null) {
            batch(updates)
        } else {
            updates.forEach { (k, v) -> ctx.onParamChange(k, v) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_q_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Preset Pills Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ПРЕСЕТЫ:", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = AuraQGold)
            ctx.descriptor.presets.forEach { preset ->
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = ctx.presetId == preset.name, accent = AuraQGold, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = AuraQGold) { ctx.onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("aura_q_preset_${preset.id}")
                ) {
                    Text(preset.name, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = StudioTextPrimary)
                }
            }
        }

        // 2. Main Interactive Pro-Q 4 + Liquid Glass Canvas (Live FFT + Total Curve + Dynamic Shadows + 8 Draggable Dots)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(255.dp)
                .liquidGlassCard(cornerRadius = 16.dp, accent = AuraQGold, highlighted = true)
                .padding(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0A0D14))
                    .pointerInput(params, selectedBand) {
                        detectTapGestures(
                            onTap = { tap ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                var bestBand = -1
                                var bestDist = 42f
                                for (b in 0 until AuraQParams.BAND_COUNT) {
                                    if (!isBandEnabled(b)) continue
                                    val bx = freqToNormX(bandFreq(b)) * w
                                    val by = gainToNormY(bandGain(b)) * h
                                    val d = hypot(tap.x - bx, tap.y - by)
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestBand = b
                                    }
                                }
                                if (bestBand >= 0) selectedBand = bestBand
                            },
                            onDoubleTap = { tap ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val f = normXToFreq(tap.x / w)
                                val g = normYToGain(tap.y / h)
                                // Enable nearest inactive band, or move nearest band if all 8 active
                                val inactive = (0 until AuraQParams.BAND_COUNT).filter { !isBandEnabled(it) }
                                val targetBand = if (inactive.isNotEmpty()) {
                                    inactive.minBy { abs(freqToNormX(AuraQParams.defaultFreqs[it]) - tap.x / w) }
                                } else {
                                    (0 until AuraQParams.BAND_COUNT).minBy { abs(freqToNormX(bandFreq(it)) - tap.x / w) }
                                }
                                selectedBand = targetBand
                                applyBatchOrSingle(
                                    mapOf(
                                        AuraQParams.enabled(targetBand) to 1f,
                                        AuraQParams.freq(targetBand) to f,
                                        AuraQParams.gain(targetBand) to g
                                    )
                                )
                            }
                        )
                    }
                    .pointerInput(params, selectedBand) {
                        var activeDragBand = -1
                        detectDragGestures(
                            onDragStart = { pos ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                var best = selectedBand
                                var bestDist = Float.MAX_VALUE
                                for (b in 0 until AuraQParams.BAND_COUNT) {
                                    if (!isBandEnabled(b)) continue
                                    val bx = freqToNormX(bandFreq(b)) * w
                                    val by = gainToNormY(bandGain(b)) * h
                                    val d = hypot(pos.x - bx, pos.y - by)
                                    if (d < bestDist) {
                                        bestDist = d
                                        best = b
                                    }
                                }
                                activeDragBand = best
                                selectedBand = best
                            },
                            onDragEnd = { activeDragBand = -1 },
                            onDragCancel = { activeDragBand = -1 },
                            onDrag = { change, _ ->
                                change.consume()
                                val b = if (activeDragBand >= 0) activeDragBand else selectedBand
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val f = normXToFreq(change.position.x / w)
                                val g = normYToGain(change.position.y / h)
                                applyBatchOrSingle(
                                    mapOf(
                                        AuraQParams.enabled(b) to 1f,
                                        AuraQParams.freq(b) to f,
                                        AuraQParams.gain(b) to g
                                    )
                                )
                            }
                        )
                    }
                    .testTag("aura_q_canvas")
            ) {
                // Consume tick so Canvas redraws live FFT & dynamic shadows smoothly at ~30 FPS
                val _tick = animTick
                val w = size.width
                val h = size.height

                // Frequency grid lines (20..20k log)
                val gridFreqs = floatArrayOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f)
                for (gf in gridFreqs) {
                    val x = freqToNormX(gf) * w
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
                // dB grid lines (-12, -6, 0, +6, +12)
                for (gdb in floatArrayOf(-12f, -6f, 0f, 6f, 12f)) {
                    val y = gainToNormY(gdb) * h
                    drawLine(
                        color = if (gdb == 0f) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (gdb == 0f) 1.3f else 1f
                    )
                }

                // Live FFT Spectrum backdrop (glowing soft cyan/gold mist)
                val fftPath = Path()
                val fftFill = Path()
                val bins = fftDb.size
                for (i in 0 until bins) {
                    val x = (i.toFloat() / (bins - 1)) * w
                    val norm = ((fftDb[i] + 72f) / 72f).coerceIn(0f, 1f)
                    val y = h - norm * h * 0.88f
                    if (i == 0) {
                        fftPath.moveTo(x, y)
                        fftFill.moveTo(x, h)
                        fftFill.lineTo(x, y)
                    } else {
                        fftPath.lineTo(x, y)
                        fftFill.lineTo(x, y)
                    }
                }
                fftFill.lineTo(w, h)
                fftFill.close()
                drawPath(
                    fftFill,
                    Brush.verticalGradient(
                        listOf(Color(0xFF38BDF8).copy(alpha = 0.22f), Color(0xFFFACC15).copy(alpha = 0.06f), Color.Transparent)
                    )
                )
                drawPath(fftPath, Color(0xFF7DD3FC).copy(alpha = 0.55f), style = Stroke(width = 1.4f))

                // Selected band individual highlight curve
                if (isBandEnabled(selectedBand)) {
                    val selColor = AuraQBandColors[selectedBand % AuraQBandColors.size]
                    val selPath = Path()
                    val selFill = Path()
                    val midY = gainToNormY(0f) * h
                    val st = bandType(selectedBand)
                    val sf = bandFreq(selectedBand)
                    val sg = bandGain(selectedBand)
                    val sq = bandQ(selectedBand)
                    for (s in 0..96) {
                        val t = s / 96f
                        val x = t * w
                        val db = CytomicTptSvf.bandMagnitudeDb(st, sf, sg, sq, normXToFreq(t))
                        val y = gainToNormY(db) * h
                        if (s == 0) {
                            selPath.moveTo(x, y)
                            selFill.moveTo(x, midY)
                            selFill.lineTo(x, y)
                        } else {
                            selPath.lineTo(x, y)
                            selFill.lineTo(x, y)
                        }
                    }
                    selFill.lineTo(w, midY)
                    selFill.close()
                    drawPath(selFill, selColor.copy(alpha = 0.14f))
                    drawPath(selPath, selColor.copy(alpha = 0.72f), style = Stroke(width = 1.5f))
                }

                // Total Static EQ Curve + Dynamic Movement Shadow Curve
                val steps = 112
                val staticPath = Path()
                val dynamicPath = Path()
                val dynamicShadowFill = Path()
                val staticYArr = FloatArray(steps + 1)
                val dynYArr = FloatArray(steps + 1)
                var hasAnyDyn = false

                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    val evalF = normXToFreq(t)
                    var sumStatic = 0f
                    var sumDyn = 0f
                    for (b in 0 until AuraQParams.BAND_COUNT) {
                        if (!isBandEnabled(b)) continue
                        val bt = bandType(b)
                        val bf = bandFreq(b)
                        val bg = bandGain(b)
                        val bq = bandQ(b)
                        val statDb = CytomicTptSvf.bandMagnitudeDb(bt, bf, bg, bq, evalF)
                        sumStatic += statDb
                        val dOff = dynOffsets[b]
                        if (abs(dOff) > 0.05f || abs(bandDyn(b)) > 0.1f) {
                            hasAnyDyn = true
                            val previewOff = if (abs(dOff) > 0.05f) dOff else bandDyn(b) * 0.25f
                            sumDyn += CytomicTptSvf.bandMagnitudeDb(bt, bf, (bg + previewOff).coerceIn(-24f, 24f), bq, evalF)
                        } else {
                            sumDyn += statDb
                        }
                    }
                    val x = t * w
                    val ys = gainToNormY(sumStatic) * h
                    val yd = gainToNormY(sumDyn) * h
                    staticYArr[s] = ys
                    dynYArr[s] = yd
                    if (s == 0) {
                        staticPath.moveTo(x, ys)
                        dynamicPath.moveTo(x, yd)
                    } else {
                        staticPath.lineTo(x, ys)
                        dynamicPath.lineTo(x, yd)
                    }
                }

                if (hasAnyDyn) {
                    for (s in 0..steps) {
                        val x = (s.toFloat() / steps) * w
                        if (s == 0) dynamicShadowFill.moveTo(x, staticYArr[s]) else dynamicShadowFill.lineTo(x, staticYArr[s])
                    }
                    for (s in steps downTo 0) {
                        val x = (s.toFloat() / steps) * w
                        dynamicShadowFill.lineTo(x, dynYArr[s])
                    }
                    dynamicShadowFill.close()
                    drawPath(dynamicShadowFill, AuraQGold.copy(alpha = 0.22f))
                    drawPath(
                        dynamicPath,
                        Color(0xFFFB923C).copy(alpha = 0.85f),
                        style = Stroke(width = 1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                    )
                }

                // Glowing golden-yellow total EQ curve
                drawPath(staticPath, AuraQGold.copy(alpha = 0.26f), style = Stroke(width = 7f, cap = StrokeCap.Round))
                drawPath(staticPath, AuraQGold, style = Stroke(width = 2.6f, cap = StrokeCap.Round))

                // 8 Band Control Dots
                for (b in 0 until AuraQParams.BAND_COUNT) {
                    val en = isBandEnabled(b)
                    val isSel = b == selectedBand
                    val col = AuraQBandColors[b % AuraQBandColors.size]
                    val x = freqToNormX(bandFreq(b)) * w
                    val y = gainToNormY(bandGain(b)) * h

                    // Dynamic range guide line on active dynamic band
                    val dr = bandDyn(b)
                    if (en && abs(dr) > 0.1f) {
                        val yDynTarget = gainToNormY((bandGain(b) + dr).coerceIn(-18f, 18f)) * h
                        drawLine(col.copy(alpha = 0.55f), Offset(x, y), Offset(x, yDynTarget), strokeWidth = 3f, cap = StrokeCap.Round)
                    }

                    if (en || isSel) {
                        val radius = if (isSel) 11.dp.toPx() else 7.5.dp.toPx()
                        if (isSel) {
                            drawCircle(col.copy(alpha = 0.28f), radius * 1.65f, Offset(x, y))
                        }
                        drawCircle(if (en) col else col.copy(alpha = 0.35f), radius, Offset(x, y))
                        drawCircle(Color.Black.copy(alpha = 0.85f), radius * 0.48f, Offset(x, y))
                        if (soloBand == b) {
                            drawCircle(Color.White, radius + 3.dp.toPx(), Offset(x, y), style = Stroke(width = 2f))
                        }
                    }
                }
            }

            // Frequency axis labels overlay
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("20", "100", "500", "1k", "5k", "20k").forEach { lbl ->
                    Text(lbl, fontSize = 8.sp, color = StudioTextMuted)
                }
            }
            // Hint overlay
            Text(
                text = if (soloBand >= 0) "🎧 SOLO ПОЛОСА ${soloBand + 1}" else "Двойной тап — добавить полосу · Тяните точку",
                fontSize = 9.sp,
                fontWeight = if (soloBand >= 0) FontWeight.Bold else FontWeight.Normal,
                color = if (soloBand >= 0) AuraQGold else StudioTextMuted,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
        }

        // 3. Band Selector Pills (1..8) + Solo / Bypass / Reset
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (b in 0 until AuraQParams.BAND_COUNT) {
                val en = isBandEnabled(b)
                val isSel = b == selectedBand
                val col = AuraQBandColors[b % AuraQBandColors.size]
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isSel -> col.copy(alpha = 0.32f)
                                en -> col.copy(alpha = 0.14f)
                                else -> Color.White.copy(alpha = 0.05f)
                            }
                        )
                        .border(
                            width = if (isSel) 1.6.dp else 1.dp,
                            color = if (isSel) col else if (en) col.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f),
                            shape = CircleShape
                        )
                        .clickable { selectedBand = b }
                        .testTag("aura_q_band_pill_$b"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${b + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (en || isSel) col else StudioTextMuted)
                }
            }

            Spacer(Modifier.width(6.dp))

            val selEn = isBandEnabled(selectedBand)
            val isSolo = soloBand == selectedBand

            // Solo (🎧) button
            Row(
                modifier = Modifier
                    .liquidGlassCapsule(active = isSolo, accent = AuraQGold, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = AuraQGold) {
                        ctx.onParamChange(AuraQParams.SOLO_BAND, if (isSolo) -1f else selectedBand.toFloat())
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("aura_q_solo_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Headphones, contentDescription = "Band Solo", tint = if (isSolo) AuraQGold else StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text("Solo", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (isSolo) AuraQGold else StudioTextSecondary)
            }

            // Band Bypass toggle
            Row(
                modifier = Modifier
                    .liquidGlassCapsule(active = selEn, accent = AuraQBandColors[selectedBand], shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick {
                        ctx.onParamChange(AuraQParams.enabled(selectedBand), if (selEn) 0f else 1f)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("aura_q_band_bypass_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл полосы", tint = if (selEn) AuraQBandColors[selectedBand] else StudioTextMuted, modifier = Modifier.size(14.dp))
                Text(if (selEn) "Вкл" else "Bypass", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (selEn) StudioTextPrimary else StudioTextMuted)
            }

            // Reset band button
            Row(
                modifier = Modifier
                    .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick {
                        applyBatchOrSingle(
                            mapOf(
                                AuraQParams.gain(selectedBand) to 0f,
                                AuraQParams.q(selectedBand) to 0.75f,
                                AuraQParams.dynRange(selectedBand) to 0f,
                                AuraQParams.SOLO_BAND to -1f
                            )
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("aura_q_reset_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Сбросить полосу", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                Text("Reset", fontSize = 10.sp, color = StudioTextSecondary)
            }
        }

        // 4. Bottom Glass Strip for Selected Band: Filter Type Chips + Freq / Gain / Q / Dynamic Range Sliders
        val selColor = AuraQBandColors[selectedBand % AuraQBandColors.size]
        val curType = bandType(selectedBand)
        val curFreq = bandFreq(selectedBand)
        val curGain = bandGain(selectedBand)
        val curQ = bandQ(selectedBand)
        val curDyn = bandDyn(selectedBand)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 14.dp, accent = selColor)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AuraQFilterType.entries.forEach { ft ->
                    val active = ft == curType
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = active, accent = selColor, shape = RoundedCornerShape(8.dp))
                            .appleBouncyClick(glowColor = selColor) {
                                applyBatchOrSingle(
                                    mapOf(
                                        AuraQParams.enabled(selectedBand) to 1f,
                                        AuraQParams.type(selectedBand) to ft.index.toFloat()
                                    )
                                )
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(ft.shortLabel, fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) selColor else StudioTextSecondary)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Freq (log slider)
                Column(modifier = Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Freq", fontSize = 10.sp, color = StudioTextSecondary)
                        Text(
                            if (curFreq >= 1000f) String.format(Locale.US, "%.2f kHz", curFreq / 1000f) else "${curFreq.roundToInt()} Hz",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = selColor
                        )
                    }
                    Slider(
                        value = freqToNormX(curFreq),
                        onValueChange = { ctx.onParamChange(AuraQParams.freq(selectedBand), normXToFreq(it)) },
                        colors = SliderDefaults.colors(thumbColor = selColor, activeTrackColor = selColor),
                        modifier = Modifier.height(26.dp)
                    )
                }

                // Gain (-18..+18 dB)
                Column(modifier = Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Gain", fontSize = 10.sp, color = StudioTextSecondary)
                        Text(
                            String.format(Locale.US, "%+.1f dB", curGain),
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = selColor
                        )
                    }
                    Slider(
                        value = ((curGain + 18f) / 36f).coerceIn(0f, 1f),
                        onValueChange = { ctx.onParamChange(AuraQParams.gain(selectedBand), it * 36f - 18f) },
                        colors = SliderDefaults.colors(thumbColor = selColor, activeTrackColor = selColor),
                        modifier = Modifier.height(26.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Q (0.25..12)
                Column(modifier = Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Q (Ширина)", fontSize = 10.sp, color = StudioTextSecondary)
                        Text(
                            String.format(Locale.US, "%.2f", curQ),
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = StudioTextPrimary
                        )
                    }
                    Slider(
                        value = ((curQ - 0.25f) / 11.75f).coerceIn(0f, 1f),
                        onValueChange = { ctx.onParamChange(AuraQParams.q(selectedBand), 0.25f + it * 11.75f) },
                        colors = SliderDefaults.colors(thumbColor = AuraQGold, activeTrackColor = AuraQGold),
                        modifier = Modifier.height(26.dp)
                    )
                }

                // Dynamic Range (-12..+12 dB)
                Column(modifier = Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Dynamic Range", fontSize = 10.sp, color = StudioTextSecondary)
                        Text(
                            String.format(Locale.US, "%+.1f dB", curDyn),
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (abs(curDyn) > 0.1f) Color(0xFFFB923C) else StudioTextMuted
                        )
                    }
                    Slider(
                        value = ((curDyn + 12f) / 24f).coerceIn(0f, 1f),
                        onValueChange = { ctx.onParamChange(AuraQParams.dynRange(selectedBand), it * 24f - 12f) },
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFFB923C), activeTrackColor = Color(0xFFFB923C)),
                        modifier = Modifier.height(26.dp)
                    )
                }
            }
        }
    }
}
