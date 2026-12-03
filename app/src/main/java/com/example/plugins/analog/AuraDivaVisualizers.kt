package com.example.plugins.analog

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

internal val DivaAmber = Color(0xFFF59E0B)
internal val DivaGold = Color(0xFFFBBF24)
internal val DivaWarmCopper = Color(0xFFEA580C)
internal val DivaCream = Color(0xFFFEF3C7)
internal val DivaGraphite = Color(0xFF101218)
internal val DivaPanelDark = Color(0xFF151821)

/**
 * Live amber-gold mini-oscilloscope reading [AuraDivaScopeBus] at ~30 fps.
 * When idle/silent, draws an accurate synthetic composite of Osc 1 + Osc 2 + Osc 3 + Sub
 * so the user gets immediate visual feedback while tweaking VCO knobs!
 */
@Composable
fun DivaOscilloscopeCanvas(
    osc1Wave: DivaOscWave,
    osc1Lvl: Float,
    osc1Pw: Float,
    osc2Wave: DivaOscWave,
    osc2Lvl: Float,
    osc2Pw: Float,
    osc3Wave: DivaOscWave,
    osc3Lvl: Float,
    subWave: DivaSubWave,
    subLvl: Float,
    hardSync: Boolean,
    fmPitch: Float,
    modifier: Modifier = Modifier
) {
    val scopeSamples = remember { FloatArray(AuraDivaScopeBus.SCOPE_POINTS) }
    var tick by remember { mutableIntStateOf(0) }
    var livePeak by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            AuraDivaScopeBus.readInto(scopeSamples)
            livePeak = AuraDivaScopeBus.peakLevel
            tick++
            delay(33L)
        }
    }

    val isLive = livePeak > 0.012f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0C0E13), Color(0xFF15120E))
                )
            )
            .border(1.dp, DivaAmber.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)) {
            @Suppress("UNUSED_EXPRESSION")
            tick
            val w = size.width
            val h = size.height
            val cy = h * 0.5f

            // Subtle analog CRT graticule
            val gridColor = DivaAmber.copy(alpha = 0.10f)
            drawLine(gridColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 1f)
            for (gx in 1..7) {
                val x = w * gx / 8f
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 0.7f)
            }
            drawLine(gridColor, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 0.6f)
            drawLine(gridColor, Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 0.6f)

            val path = Path()
            val fillPath = Path()
            val count = AuraDivaScopeBus.SCOPE_POINTS
            val normAmp = if (isLive) (0.44f / livePeak.coerceAtLeast(0.45f)).coerceAtMost(0.45f) else 0.36f
            val totalLvl = (osc1Lvl + osc2Lvl + osc3Lvl + subLvl).coerceAtLeast(0.25f)

            for (i in 0 until count) {
                val t = i.toFloat() / (count - 1).toFloat()
                val x = t * w
                val sample = if (isLive) {
                    scopeSamples[i].coerceIn(-1f, 1f)
                } else {
                    // Composite 2-cycle VCO preview
                    val p1 = (t * 2f) % 1f
                    val p3 = (t * 1f) % 1f
                    val s3 = PolyBlepMath.renderWave(osc3Wave, p3, 0.01f, 0.5f)
                    val fmPhase = (p1 + s3 * fmPitch * 0.28f + 10f) % 1f
                    val s1 = PolyBlepMath.renderWave(osc1Wave, fmPhase, 0.01f, osc1Pw)
                    val p2Raw = if (hardSync) ((t * 3.35f) % 1f) * (if (p1 < 0.01f) 0f else 1f) else (t * 2.04f) % 1f
                    val s2 = PolyBlepMath.renderWave(osc2Wave, p2Raw % 1f, 0.01f, osc2Pw)
                    val pSub = t % 1f
                    val sSub = if (subWave == DivaSubWave.SINE) PolyBlepMath.sine(pSub) else PolyBlepMath.pulse(pSub, 0.01f, 0.5f)
                    ((s1 * osc1Lvl + s2 * osc2Lvl + s3 * osc3Lvl + sSub * subLvl) / totalLvl).coerceIn(-1f, 1f)
                }
                val y = cy - sample * h * normAmp
                if (i == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, cy)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, cy)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(DivaAmber.copy(alpha = 0.26f), Color.Transparent)
                )
            )
            // Outer warm glow
            drawPath(
                path = path,
                color = DivaAmber.copy(alpha = 0.32f),
                style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Crisp amber-gold beam
            drawPath(
                path = path,
                color = DivaGold,
                style = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        Text(
            text = if (isLive) "LIVE SCOPE" else "VCO PREVIEW",
            color = DivaGold.copy(alpha = 0.75f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

/**
 * Real-time analog filter curve visualizer for all 5 models:
 * - Moog 24dB Ladder, Juno OTA (+ HPF & 12/24dB), MS-20 Korg-35 (12dB gritty peak),
 *   TB-303 Diode (acid peak), and Formant (3 vocal formant peaks morphing A → E → I → O → U).
 */
@Composable
fun DivaFilterCurveCanvas(
    model: DivaFilterModel,
    cutoffNorm: Float,
    resonance: Float,
    drive: Float,
    junoHpf: Int,
    junoSlope12: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(114.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0C0E14), Color(0xFF17130D))
                )
            )
            .border(1.dp, DivaAmber.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 10.dp)) {
            val w = size.width
            val h = size.height
            val gridColor = Color.White.copy(alpha = 0.07f)

            // Log-frequency vertical grid
            for (i in 1..4) {
                val gx = w * i / 5f
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 0.8f)
            }
            val zeroDbY = h * 0.42f
            drawLine(DivaAmber.copy(alpha = 0.16f), Offset(0f, zeroDbY), Offset(w, zeroDbY), strokeWidth = 1f)

            val path = Path()
            val fillPath = Path()
            val steps = 96

            // Formant vocal frequencies for visual 3-peak plot
            val vowelF1 = floatArrayOf(730f, 530f, 270f, 570f, 300f)
            val vowelF2 = floatArrayOf(1090f, 1840f, 2290f, 840f, 870f)
            val vowelF3 = floatArrayOf(2440f, 2480f, 3010f, 2410f, 2240f)

            val pos = cutoffNorm.coerceIn(0f, 1f) * 4f
            val vIdx0 = pos.toInt().coerceIn(0, 3)
            val vFrac = pos - vIdx0
            val form1 = vowelF1[vIdx0] + (vowelF1[vIdx0 + 1] - vowelF1[vIdx0]) * vFrac
            val form2 = vowelF2[vIdx0] + (vowelF2[vIdx0 + 1] - vowelF2[vIdx0]) * vFrac
            val form3 = vowelF3[vIdx0] + (vowelF3[vIdx0 + 1] - vowelF3[vIdx0]) * vFrac

            val fc = AuraDivaParams.cutoffNormToHz(cutoffNorm)
            val fcNorm = cutoffNorm.coerceIn(0.02f, 0.98f)

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val freq = AuraDivaParams.cutoffNormToHz(u)
                val x = u * w

                val db: Float = when (model) {
                    DivaFilterModel.FORMANT -> {
                        val bw = 0.11f - resonance * 0.065f
                        fun peak(centerHz: Float, gainDb: Float): Float {
                            val d = abs(ln(freq / centerHz) / ln(2.0)).toFloat()
                            return gainDb * exp(-(d * d) / (2f * bw * bw))
                        }
                        val p1 = peak(form1, 14f + resonance * 8f)
                        val p2 = peak(form2, 11f + resonance * 7f)
                        val p3 = peak(form3, 8f + resonance * 6f)
                        (-18f + maxOf(p1, p2, p3)).coerceIn(-22f, 16f)
                    }
                    else -> {
                        val ratio = freq / fc.coerceAtLeast(20f)
                        val slopeDbPerOct = when (model) {
                            DivaFilterModel.MOOG_LADDER -> 24f
                            DivaFilterModel.JUNO_OTA -> if (junoSlope12) 12f else 24f
                            DivaFilterModel.MS20_KORG35 -> 12f
                            DivaFilterModel.TB303_DIODE -> 18f
                            DivaFilterModel.FORMANT -> 12f
                        }
                        val lpRoll = if (ratio > 1f) {
                            -slopeDbPerOct * (ln(ratio.toDouble()) / ln(2.0)).toFloat()
                        } else {
                            // Subtle Moog/303 warmth bass boost or drop
                            if (model == DivaFilterModel.MOOG_LADDER) -resonance * 2.0f else 0f
                        }
                        val octDist = (ln(ratio.toDouble()) / ln(2.0)).toFloat()
                        val resWidth = when (model) {
                            DivaFilterModel.MS20_KORG35 -> 0.28f
                            DivaFilterModel.TB303_DIODE -> 0.22f
                            else -> 0.24f
                        }
                        val resGain = resonance * (15f + drive * 3.5f) *
                            exp(-(octDist * octDist) / (2f * resWidth * resWidth))

                        // Juno HPF curve shaping
                        val hpDelta = if (model == DivaFilterModel.JUNO_OTA) {
                            when (junoHpf) {
                                0 -> if (freq < 140f) 3.5f * exp(-((freq - 65f) / 60f).pow(2)) else 0f
                                2 -> if (freq < 185f) -12f * (ln(185.0 / freq) / ln(2.0)).toFloat() else 0f
                                3 -> if (freq < 420f) -12f * (ln(420.0 / freq) / ln(2.0)).toFloat() else 0f
                                else -> 0f
                            }
                        } else 0f

                        (lpRoll + resGain + hpDelta).coerceIn(-24f, 16f)
                    }
                }

                // Map +16 dB -> top, -24 dB -> bottom
                val y = ((16f - db) / 40f).coerceIn(0.03f, 0.98f) * h
                if (i == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, h)
            fillPath.close()

            val accent = when (model) {
                DivaFilterModel.MOOG_LADDER -> DivaAmber
                DivaFilterModel.JUNO_OTA -> Color(0xFF38BDF8)
                DivaFilterModel.MS20_KORG35 -> Color(0xFFF97316)
                DivaFilterModel.TB303_DIODE -> Color(0xFFA3E635)
                DivaFilterModel.FORMANT -> Color(0xFFE879F9)
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.03f))
                )
            )
            drawPath(
                path = path,
                color = accent.copy(alpha = 0.35f),
                style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = path,
                color = accent,
                style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Cutoff marker pin
            val cutX = fcNorm * w
            drawLine(
                color = accent.copy(alpha = 0.45f),
                start = Offset(cutX, 0f),
                end = Offset(cutX, h),
                strokeWidth = 1.4f
            )
            drawCircle(
                color = accent,
                radius = 5f,
                center = Offset(cutX, (zeroDbY - resonance * h * 0.24f).coerceIn(10f, h - 10f))
            )
        }

        val readout = AuraDivaParams.formatCutoff(cutoffNorm, model == DivaFilterModel.FORMANT)
        Text(
            text = "${model.label}  ·  $readout",
            color = DivaCream.copy(alpha = 0.88f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
        if (model == DivaFilterModel.FORMANT) {
            Text(
                text = "A   E   I   O   U",
                color = Color(0xFFE879F9).copy(alpha = 0.78f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
            )
        }
    }
}

/**
 * Exponential RC ADSR curve plot for Amp Env and Filter Env.
 */
@Composable
fun DivaEnvelopeCanvas(
    attack: Float,
    decay: Float,
    sustain: Float,
    release: Float,
    accent: Color,
    title: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0C0E13))
            .border(1.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp)) {
            val w = size.width
            val h = size.height
            val aW = (0.06f + (attack / 4f).pow(0.45f) * 0.26f).coerceIn(0.05f, 0.34f) * w
            val dW = (0.08f + (decay / 5f).pow(0.45f) * 0.28f).coerceIn(0.07f, 0.34f) * w
            val rW = (0.08f + (release / 5f).pow(0.45f) * 0.26f).coerceIn(0.07f, 0.30f) * w
            val sW = (w - aW - dW - rW).coerceAtLeast(w * 0.12f)
            val susY = h - sustain.coerceIn(0f, 1f) * (h - 4f) - 2f

            val path = Path()
            val fill = Path()
            path.moveTo(0f, h)
            fill.moveTo(0f, h)

            // RC exponential attack
            for (i in 1..12) {
                val t = i / 12f
                val v = (1f - exp((-2.4f * t).toDouble()).toFloat()) / (1f - exp(-2.4)) .toFloat()
                val x = aW * t
                val y = h - v * (h - 4f) - 2f
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
            // RC exponential decay
            for (i in 1..14) {
                val t = i / 14f
                val v = sustain + (1f - sustain) * exp((-3.6f * t).toDouble()).toFloat()
                val x = aW + dW * t
                val y = h - v * (h - 4f) - 2f
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
            // Sustain hold
            val susEnd = (aW + dW + sW).coerceAtMost(w - rW)
            path.lineTo(susEnd, susY)
            fill.lineTo(susEnd, susY)

            // RC exponential release
            for (i in 1..14) {
                val t = i / 14f
                val v = sustain * exp((-3.8f * t).toDouble()).toFloat()
                val x = susEnd + (w - susEnd) * t
                val y = h - v * (h - 4f) - 2f
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
            fill.lineTo(w, h)
            fill.close()

            drawPath(
                path = fill,
                brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.28f), Color.Transparent))
            )
            drawPath(
                path = path,
                color = accent,
                style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        Text(
            text = title,
            color = accent.copy(alpha = 0.85f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 7.dp, vertical = 4.dp)
        )
    }
}

private data class XyTrailDot(val x: Float, val y: Float, val ageMs: Long)

/**
 * Odin 2-inspired glowing Liquid Glass XY Performance Pad with fading amber-gold trail,
 * luminous crosshair, and live axis readout.
 */
@Composable
fun DivaGlassXyPad(
    xValue: Float,
    yValue: Float,
    xLabel: String,
    yLabel: String,
    xValueText: String,
    yValueText: String,
    onChange: (Float, Float) -> Unit,
    height: Dp = 210.dp,
    modifier: Modifier = Modifier
) {
    val trail = remember { mutableStateListOf<XyTrailDot>() }
    var animClock by remember { mutableIntStateOf(0) }

    // Fade out older trail dots smoothly
    LaunchedEffect(Unit) {
        while (true) {
            if (trail.isNotEmpty()) {
                val now = System.currentTimeMillis()
                trail.removeAll { now - it.ageMs > 650L }
                animClock++
            }
            delay(28L)
        }
    }

    fun recordAndEmit(nx: Float, ny: Float) {
        val cx = nx.coerceIn(0f, 1f)
        val cy = ny.coerceIn(0f, 1f)
        trail.add(XyTrailDot(cx, cy, System.currentTimeMillis()))
        if (trail.size > 36) trail.removeAt(0)
        onChange(cx, cy)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF231A0E), Color(0xFF10131A), Color(0xFF0A0C11))
                )
            )
            .border(1.2.dp, DivaAmber.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
            .testTag("auradiva_xy_pad")
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val nx = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                    val ny = (1f - pos.y / size.height.toFloat()).coerceIn(0f, 1f)
                    recordAndEmit(nx, ny)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val nx = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (1f - pos.y / size.height.toFloat()).coerceIn(0f, 1f)
                        recordAndEmit(nx, ny)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val nx = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        recordAndEmit(nx, ny)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION")
            animClock
            val w = size.width
            val h = size.height
            val px = xValue.coerceIn(0f, 1f) * w
            val py = (1f - yValue.coerceIn(0f, 1f)) * h

            // Glass grid
            val grid = Color.White.copy(alpha = 0.06f)
            for (i in 1..5) {
                drawLine(grid, Offset(w * i / 6f, 0f), Offset(w * i / 6f, h), 1f)
                drawLine(grid, Offset(0f, h * i / 6f), Offset(w, h * i / 6f), 1f)
            }

            // Ambient radial amber aura under finger
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(DivaAmber.copy(alpha = 0.34f), DivaWarmCopper.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(px, py),
                    radius = w * 0.32f
                ),
                radius = w * 0.32f,
                center = Offset(px, py)
            )

            // Crosshair lines
            drawLine(DivaGold.copy(alpha = 0.35f), Offset(px, 0f), Offset(px, h), strokeWidth = 1.2f)
            drawLine(DivaGold.copy(alpha = 0.35f), Offset(0f, py), Offset(w, py), strokeWidth = 1.2f)

            // Fading glowing touch trail
            val now = System.currentTimeMillis()
            if (trail.size >= 2) {
                for (i in 1 until trail.size) {
                    val prev = trail[i - 1]
                    val curr = trail[i]
                    val life = (1f - (now - curr.ageMs) / 650f).coerceIn(0f, 1f)
                    if (life > 0.02f) {
                        drawLine(
                            color = DivaGold.copy(alpha = life * 0.65f),
                            start = Offset(prev.x * w, (1f - prev.y) * h),
                            end = Offset(curr.x * w, (1f - curr.y) * h),
                            strokeWidth = 2f + life * 6f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // Glass puck indicator
            drawCircle(
                color = DivaAmber.copy(alpha = 0.28f),
                radius = 22f,
                center = Offset(px, py)
            )
            drawCircle(
                color = DivaGold,
                radius = 11f,
                center = Offset(px, py),
                style = Stroke(width = 2.5f)
            )
            drawCircle(
                color = DivaCream,
                radius = 4.5f,
                center = Offset(px, py)
            )
        }

        // Axis readouts in corners
        Text(
            text = "Y: $yLabel · $yValueText",
            color = DivaCream.copy(alpha = 0.90f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
        Text(
            text = "X: $xLabel · $xValueText",
            color = DivaGold,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
