package com.example.plugins.bass808

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

// Cohesive Obsidian + Molten Crimson / Ember Orange palette for Aura808
internal val Bass808Crimson = Color(0xFFFF3B5C)
internal val Bass808Ember = Color(0xFFFF7A18)
internal val Bass808ElectroCyan = Color(0xFF38BDF8)
internal val Bass808GlowRose = Color(0xFFFFB4C2)
internal val Bass808Obsidian = Color(0xFF0A0B0F)
internal val Bass808Chamber = Color(0xFF130E14)

/**
 * Hero Dual Visualizer for **Aura808**:
 * - Live triggered Sub-Bass Oscilloscope from [Aura808ScopeBus] (~30 fps, zero UI jank).
 * - When idle, renders an immediate live-reactive preview of the selected Sub Wave + Drive + Pitch Punch.
 * - Overlaid with glowing Ember Pitch-Envelope curve and subtle Crimson Amp-Envelope contour,
 *   plus live Frequency readout (Hz) and CLIP SLAM LED indicator.
 */
@Composable
fun Aura808HeroVisualizer(
    wave: Aura808Wave,
    driveMode: Aura808DriveMode,
    drive: Float,
    pitchAmount: Float,
    pitchDecayMs: Float,
    pitchCurve: Float,
    ampAttackMs: Float,
    ampHoldMs: Float,
    ampDecayMs: Float,
    ampSustain: Float,
    clipperSlam: Float,
    modifier: Modifier = Modifier
) {
    val scopeSamples = remember { FloatArray(Aura808ScopeBus.SCOPE_POINTS) }
    var tick by remember { mutableIntStateOf(0) }
    var livePeak by remember { mutableFloatStateOf(0f) }
    var liveClip by remember { mutableFloatStateOf(0f) }
    var liveFreq by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            Aura808ScopeBus.readInto(scopeSamples)
            livePeak = Aura808ScopeBus.peakLevel
            liveClip = Aura808ScopeBus.clipIntensity
            liveFreq = Aura808ScopeBus.liveFreqHz
            tick++
            delay(33L)
        }
    }

    val isLive = livePeak > 0.010f
    val isClipping = liveClip > 0.14f || (isLive && clipperSlam > 0.65f && livePeak > 0.58f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(126.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        if (isClipping) Bass808Crimson.copy(alpha = 0.24f) else Bass808Ember.copy(alpha = 0.14f),
                        Bass808Chamber,
                        Bass808Obsidian
                    ),
                    radius = 520f
                )
            )
            .border(
                width = 1.dp,
                color = if (isClipping) Bass808Crimson.copy(alpha = 0.72f) else Bass808Crimson.copy(alpha = 0.30f),
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            @Suppress("UNUSED_EXPRESSION")
            tick

            val w = size.width
            val h = size.height
            val cy = h * 0.52f

            // Precision oscilloscope graticule
            val gridColor = Bass808Crimson.copy(alpha = 0.10f)
            drawLine(gridColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 1f)
            for (gx in 1..7) {
                val x = w * gx / 8f
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 0.7f)
            }
            drawLine(gridColor, Offset(0f, h * 0.22f), Offset(w, h * 0.22f), strokeWidth = 0.6f)
            drawLine(gridColor, Offset(0f, h * 0.82f), Offset(w, h * 0.82f), strokeWidth = 0.6f)

            // 1. Background Amp Envelope contour (subtle rose outline)
            val ampPath = Path()
            val totalViewMs = (ampAttackMs + ampHoldMs + ampDecayMs).coerceIn(180f, 2400f)
            val atkFrac = (ampAttackMs / totalViewMs).coerceIn(0.01f, 0.15f)
            val holdFrac = (ampHoldMs / totalViewMs).coerceIn(0f, 0.30f)
            val decStart = atkFrac + holdFrac
            val envSteps = 48
            for (i in 0..envSteps) {
                val u = i.toFloat() / envSteps.toFloat()
                val envVal = when {
                    u < atkFrac -> u / atkFrac
                    u < decStart -> 1f
                    else -> {
                        val d = ((u - decStart) / (1f - decStart).coerceAtLeast(0.05f)).coerceIn(0f, 1f)
                        ampSustain + (1f - ampSustain) * exp((-3.6f * d).toDouble()).toFloat()
                    }
                }
                val x = u * w
                val y = h - envVal * (h * 0.80f) - h * 0.06f
                if (i == 0) ampPath.moveTo(x, y) else ampPath.lineTo(x, y)
            }
            drawPath(
                path = ampPath,
                color = Bass808GlowRose.copy(alpha = 0.24f),
                style = Stroke(
                    width = 1.4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                )
            )

            // 2. Glowing Ember Pitch-Envelope Kick Sweep Curve (left 45% of display)
            if (pitchAmount > 0.5f) {
                val pitchPath = Path()
                val pitchFracWidth = ((pitchDecayMs / 250f) * 0.55f + 0.12f).coerceIn(0.14f, 0.68f)
                val shapeExp = 1.2f + pitchCurve * 6.3f
                val peakRatio = (pitchAmount / 48f).coerceIn(0.05f, 1f)
                val pSteps = 36
                for (i in 0..pSteps) {
                    val u = i.toFloat() / pSteps.toFloat()
                    val shaped = (1f - u).toDouble().pow(shapeExp.toDouble()).toFloat()
                    val x = u * pitchFracWidth * w
                    val y = (h * 0.86f) - (shaped * peakRatio * h * 0.72f)
                    if (i == 0) pitchPath.moveTo(x, y) else pitchPath.lineTo(x, y)
                }
                drawPath(
                    path = pitchPath,
                    color = Bass808Ember.copy(alpha = 0.72f),
                    style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // 3. Main Live (or Synthetic Preview) Sub-Bass Waveform
            val wavePath = Path()
            val fillPath = Path()
            val count = Aura808ScopeBus.SCOPE_POINTS
            val normScale = if (isLive) {
                (0.42f / livePeak.coerceAtLeast(0.46f)).coerceAtMost(0.45f)
            } else {
                0.34f
            }

            for (i in 0 until count) {
                val t = i.toFloat() / (count - 1).toFloat()
                val x = t * w
                val sample = if (isLive) {
                    scopeSamples[i].coerceIn(-1.1f, 1.1f)
                } else {
                    // Synthetic preview of 2.5 cycles shaped by Wave + Drive + Clipper
                    val sweepCycles = 2.2f + (pitchAmount / 48f) * 1.4f * exp((-t * 4.5f).toDouble()).toFloat()
                    val raw = Aura808Math.evalSubWave(wave, (t * sweepCycles).toDouble())
                    val g = 1f + drive * (if (driveMode == Aura808DriveMode.BLOWN_OUT) 14f else 6.5f)
                    val driven = when (driveMode) {
                        Aura808DriveMode.WAVEFOLD -> sin((raw * (1f + drive * 4.5f) * 1.57f).toDouble()).toFloat()
                        Aura808DriveMode.HARD_CLIP, Aura808DriveMode.BLOWN_OUT -> (raw * g).coerceIn(-0.92f, 0.92f)
                        Aura808DriveMode.BIT_CRUSH -> {
                            val lv = (18f - drive * 13f).coerceAtLeast(4f)
                            (kotlin.math.floor(tanh((raw * g * 0.5f).toDouble()).toFloat() * lv + 0.5f) / lv)
                        }
                        else -> tanh((raw * g * 0.65f).toDouble()).toFloat()
                    }
                    val ceil = (1f - clipperSlam * 0.30f).coerceIn(0.65f, 1f)
                    (driven * (1f + clipperSlam * 0.8f)).coerceIn(-ceil, ceil) / ceil
                }

                val y = cy - sample * h * normScale
                if (i == 0) {
                    wavePath.moveTo(x, y)
                    fillPath.moveTo(x, cy)
                    fillPath.lineTo(x, y)
                } else {
                    wavePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, cy)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Bass808Crimson.copy(alpha = if (isLive) 0.34f else 0.18f),
                        Bass808Ember.copy(alpha = 0.04f)
                    )
                )
            )
            // Outer glow stroke
            drawPath(
                path = wavePath,
                color = Bass808Crimson.copy(alpha = 0.34f),
                style = Stroke(width = 6.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Crisp core waveform trace
            drawPath(
                path = wavePath,
                brush = Brush.horizontalGradient(
                    colors = listOf(Bass808Ember, Bass808Crimson, Bass808GlowRose)
                ),
                style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // Top-left live status badges
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isLive) Bass808Crimson else Bass808Ember.copy(alpha = 0.55f))
                )
                Text(
                    text = if (isLive) "MONO LIVE" else "MONO 808",
                    color = Bass808GlowRose,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
            }
            if (isLive && liveFreq > 15f) {
                Text(
                    text = String.format(Locale.US, "%.1f Hz", liveFreq),
                    color = Bass808Ember,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Text(
                    text = "${wave.shortLabel} • ${driveMode.shortLabel}",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Top-right CLIP / SLAM LED badge
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PITCH +${pitchAmount.toInt()}st",
                color = Bass808Ember.copy(alpha = 0.90f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (isClipping) Bass808Crimson.copy(alpha = 0.85f)
                        else Color.White.copy(alpha = 0.08f)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (isClipping) "CLIP!" else "CLIP",
                    color = if (isClipping) Color.White else Color.White.copy(alpha = 0.45f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        // Bottom-right subtle curve legend
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "━ Pitch Env",
                color = Bass808Ember.copy(alpha = 0.72f),
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "┄ Amp Env",
                color = Bass808GlowRose.copy(alpha = 0.55f),
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
