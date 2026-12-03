package com.example.plugins.alchemy

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// ==================== AURAALCHEMY COSMIC NEON-VIOLET + PIGMENTS 7 PALETTE ====================
internal val AlchemyPurple = Color(0xFFC084FC)
internal val AlchemyVioletDeep = Color(0xFF140A24)
internal val AlchemyObsidian = Color(0xFF07050F)
internal val AlchemyMistText = Color(0xFFF3E8FF)

internal val MacroCyan = Color(0xFF22D3EE)     // Atmosphere
internal val MacroPurple = Color(0xFFC084FC)   // Motion
internal val MacroGold = Color(0xFFFACC15)     // Sparkle
internal val MacroCrimson = Color(0xFFFB7185)  // Darkness

internal val GrainNormalCyan = Color(0xFF38BDF8)
internal val GrainReversePink = Color(0xFFF472B6)
internal val GrainShimmerGold = Color(0xFFFDE047)
internal val GrainSubIndigo = Color(0xFF818CF8)

internal val HandleAColor = Color(0xFF22D3EE)
internal val HandleBColor = Color(0xFFC084FC)
internal val HandleCColor = Color(0xFFFACC15)

/**
 * Interactive Sample Alchemy-style **Granular Waveform Canvas**:
 * - Renders the glowing mirrored waveform of the active sound source (built-in, MP3/WAV, or live mic).
 * - Animates real-time glowing grain particles at ~30 FPS directly from lock-free [AlchemyParticleBus],
 *   color-coded by normal, reverse, `+12 st Shimmer`, and `-12 st Sub`.
 * - Provides draggable luminous touch handles `A`, `B`, and `C` (in `Arp` mode) with X (position)
 *   and Y (density/brightness) modulation and tactile haptic feedback!
 */
@Composable
fun AuraAlchemyWaveformCanvas(
    waveformPeaks: FloatArray,
    sourceLabel: String,
    durationSec: Float,
    playMode: AlchemyPlayMode,
    handleAX: Float, handleAY: Float,
    handleBX: Float, handleBY: Float,
    handleCX: Float, handleCY: Float,
    isRecordingMic: Boolean,
    micLevel: Float,
    onMoveHandleA: (Float, Float) -> Unit,
    onMoveHandleB: (Float, Float) -> Unit,
    onMoveHandleC: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var frameTick by remember { mutableLongStateOf(0L) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var draggingHandle by remember { mutableIntStateOf(-1) } // 0=A, 1=B, 2=C

    val latestPlayMode by rememberUpdatedState(playMode)
    val latestAX by rememberUpdatedState(handleAX)
    val latestAY by rememberUpdatedState(handleAY)
    val latestBX by rememberUpdatedState(handleBX)
    val latestBY by rememberUpdatedState(handleBY)
    val latestCX by rememberUpdatedState(handleCX)
    val latestCY by rememberUpdatedState(handleCY)
    val latestOnA by rememberUpdatedState(onMoveHandleA)
    val latestOnB by rememberUpdatedState(onMoveHandleB)
    val latestOnC by rememberUpdatedState(onMoveHandleC)

    // ~30 FPS telemetry refresh for live grain particles & Morph/Arp scan beacon
    LaunchedEffect(Unit) {
        while (true) {
            frameTick++
            delay(33L)
        }
    }

    val handleTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 28f
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(AlchemyVioletDeep, AlchemyObsidian)))
            .border(
                width = 1.2.dp,
                color = if (isRecordingMic) Color(0xFFEF4444) else AlchemyPurple.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header: Source name + particle color legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isRecordingMic) Color(0xFFEF4444) else AlchemyPurple)
                )
                Text(
                    text = sourceLabel,
                    color = AlchemyMistText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format(java.util.Locale.US, "%.1fs", durationSec),
                    color = AlchemyPurple.copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ParticleLegendDot(GrainNormalCyan, "Зерно")
                ParticleLegendDot(GrainReversePink, "Рев")
                ParticleLegendDot(GrainShimmerGold, "+12")
                ParticleLegendDot(GrainSubIndigo, "-12")
            }
        }

        // Main Interactive Waveform & Grain Particle Canvas (~40% height centerpiece!)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF05030C))
                .testTag("auraalchemy_waveform_canvas")
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                        val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                        val nx = (tap.x / w).coerceIn(0.01f, 0.99f)
                        val ny = (1f - tap.y / h).coerceIn(0.05f, 0.95f)
                        // Move nearest handle on tap (or Handle A directly in BOW mode)
                        val mode = latestPlayMode
                        if (mode == AlchemyPlayMode.BOW) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnA(nx, ny)
                        } else {
                            val dA = hypot(tap.x - latestAX * w, tap.y - (1f - latestAY) * h)
                            val dB = hypot(tap.x - latestBX * w, tap.y - (1f - latestBY) * h)
                            val dC = if (mode == AlchemyPlayMode.ARP) {
                                hypot(tap.x - latestCX * w, tap.y - (1f - latestCY) * h)
                            } else Float.MAX_VALUE
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            when {
                                dA <= dB && dA <= dC -> latestOnA(nx, ny)
                                dB <= dC -> latestOnB(nx, ny)
                                else -> latestOnC(nx, ny)
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                            val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                            val mode = latestPlayMode
                            val dA = hypot(start.x - latestAX * w, start.y - (1f - latestAY) * h)
                            val dB = if (mode != AlchemyPlayMode.BOW) {
                                hypot(start.x - latestBX * w, start.y - (1f - latestBY) * h)
                            } else Float.MAX_VALUE
                            val dC = if (mode == AlchemyPlayMode.ARP) {
                                hypot(start.x - latestCX * w, start.y - (1f - latestCY) * h)
                            } else Float.MAX_VALUE

                            draggingHandle = when {
                                dA <= dB && dA <= dC -> 0
                                dB <= dC -> 1
                                else -> 2
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onDragEnd = { draggingHandle = -1 },
                        onDragCancel = { draggingHandle = -1 },
                        onDrag = { change, _ ->
                            change.consume()
                            val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                            val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                            val nx = (change.position.x / w).coerceIn(0.01f, 0.99f)
                            val ny = (1f - change.position.y / h).coerceIn(0.05f, 0.95f)
                            when (draggingHandle) {
                                0 -> latestOnA(nx, ny)
                                1 -> latestOnB(nx, ny)
                                2 -> latestOnC(nx, ny)
                            }
                        }
                    )
                }
        ) {
            // Read frameTick so Canvas invalidates cleanly at ~30 FPS
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick

            val w = size.width
            val h = size.height
            val midY = h * 0.5f

            // Subtle cosmic grid
            val gridColor = AlchemyPurple.copy(alpha = 0.08f)
            for (c in 1 until 8) {
                val gx = w * c / 8f
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), 1f)
            }
            drawLine(AlchemyPurple.copy(alpha = 0.16f), Offset(0f, midY), Offset(w, midY), 1.2f)

            // 1. Mirrored Neon Waveform Silhouette
            val bins = waveformPeaks.size
            if (bins > 1) {
                val topPath = Path()
                val botPath = Path()
                val fillPath = Path()
                val ampScale = h * 0.42f

                topPath.moveTo(0f, midY)
                botPath.moveTo(0f, midY)
                fillPath.moveTo(0f, midY)

                for (i in 0 until bins) {
                    val x = (i.toFloat() / (bins - 1)) * w
                    val amp = waveformPeaks[i].coerceIn(0f, 1f) * ampScale
                    topPath.lineTo(x, midY - amp)
                    fillPath.lineTo(x, midY - amp)
                }
                for (i in (bins - 1) downTo 0) {
                    val x = (i.toFloat() / (bins - 1)) * w
                    val amp = waveformPeaks[i].coerceIn(0f, 1f) * ampScale
                    botPath.lineTo(x, midY + amp)
                    fillPath.lineTo(x, midY + amp)
                }
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            AlchemyPurple.copy(alpha = 0.28f),
                            MacroCyan.copy(alpha = 0.12f),
                            AlchemyPurple.copy(alpha = 0.28f)
                        ),
                        startY = 0f,
                        endY = h
                    )
                )
                drawPath(
                    path = topPath,
                    brush = Brush.horizontalGradient(listOf(MacroCyan.copy(alpha = 0.78f), AlchemyPurple.copy(alpha = 0.88f), MacroGold.copy(alpha = 0.72f))),
                    style = Stroke(width = 1.6f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = botPath,
                    brush = Brush.horizontalGradient(listOf(MacroCyan.copy(alpha = 0.48f), AlchemyPurple.copy(alpha = 0.56f), MacroGold.copy(alpha = 0.45f))),
                    style = Stroke(width = 1.2f, cap = StrokeCap.Round)
                )
            }

            // 2. Live Glowing Grain Particles from AlchemyParticleBus!
            val pCount = AlchemyParticleBus.activeCount.coerceIn(0, AlchemyParticleBus.MAX_PARTICLES)
            for (i in 0 until pCount) {
                val px = AlchemyParticleBus.pos[i].coerceIn(0f, 1f) * w
                val pan = AlchemyParticleBus.pan[i].coerceIn(-1f, 1f)
                val amp = AlchemyParticleBus.amp[i].coerceIn(0f, 1f)
                val age = AlchemyParticleBus.age[i].coerceIn(0f, 1f)
                val kind = AlchemyParticleBus.kind[i]
                if (amp < 0.02f) continue

                val pColor = when (kind) {
                    AlchemyParticleBus.KIND_REVERSE -> GrainReversePink
                    AlchemyParticleBus.KIND_SHIMMER -> GrainShimmerGold
                    AlchemyParticleBus.KIND_SUB -> GrainSubIndigo
                    else -> GrainNormalCyan
                }

                // Vertical position reflects stereo pan + subtle shimmer/sub lift
                val verticalShift = when (kind) {
                    AlchemyParticleBus.KIND_SHIMMER -> -h * 0.22f
                    AlchemyParticleBus.KIND_SUB -> h * 0.22f
                    else -> pan * h * 0.24f
                }
                val py = (midY + verticalShift).coerceIn(18f, h - 18f)
                val fade = sin(PI.toFloat() * age).coerceIn(0f, 1f)
                val radius = (5f + amp * 9f) * (0.65f + 0.35f * fade)

                // Outer bloom halo
                drawCircle(
                    color = pColor.copy(alpha = (fade * 0.24f).coerceIn(0f, 0.35f)),
                    radius = radius * 2.1f,
                    center = Offset(px, py)
                )
                // Bright grain core
                drawCircle(
                    color = pColor.copy(alpha = (fade * 0.92f).coerceIn(0.15f, 1f)),
                    radius = radius * 0.65f,
                    center = Offset(px, py)
                )
                // Subtle vertical read-head shimmer beam
                drawLine(
                    color = pColor.copy(alpha = (fade * 0.32f).coerceIn(0f, 0.4f)),
                    start = Offset(px, midY - h * 0.36f * fade),
                    end = Offset(px, midY + h * 0.36f * fade),
                    strokeWidth = 1.4f
                )
            }

            // 3. Mode-specific connectors & live Scan Beacon (Morph A->B / Arp A->B->C)
            val ptA = Offset(handleAX.coerceIn(0.01f, 0.99f) * w, (1f - handleAY.coerceIn(0.05f, 0.95f)) * h)
            val ptB = Offset(handleBX.coerceIn(0.01f, 0.99f) * w, (1f - handleBY.coerceIn(0.05f, 0.95f)) * h)
            val ptC = Offset(handleCX.coerceIn(0.01f, 0.99f) * w, (1f - handleCY.coerceIn(0.05f, 0.95f)) * h)

            if (playMode == AlchemyPlayMode.MORPH) {
                drawLine(
                    brush = Brush.linearGradient(listOf(HandleAColor, HandleBColor), start = ptA, end = ptB),
                    start = ptA,
                    end = ptB,
                    strokeWidth = 2.6f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))
                )
                val scanX = AlchemyParticleBus.scanPos.coerceIn(0f, 1f) * w
                drawLine(
                    color = AlchemyMistText.copy(alpha = 0.65f),
                    start = Offset(scanX, 8f),
                    end = Offset(scanX, h - 8f),
                    strokeWidth = 2.0f
                )
            } else if (playMode == AlchemyPlayMode.ARP) {
                val triPath = Path().apply {
                    moveTo(ptA.x, ptA.y)
                    lineTo(ptB.x, ptB.y)
                    lineTo(ptC.x, ptC.y)
                    close()
                }
                drawPath(
                    path = triPath,
                    color = AlchemyPurple.copy(alpha = 0.45f),
                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                )
            }

            // 4. Draggable Luminous Handles A, B, (and C in ARP mode)
            val arpActive = AlchemyParticleBus.activeArpHandle
            drawTouchHandle(
                center = ptA,
                label = "A",
                color = HandleAColor,
                highlighted = draggingHandle == 0 || (playMode == AlchemyPlayMode.ARP && arpActive == 0),
                canvasH = h,
                textPaint = handleTextPaint
            )
            if (playMode != AlchemyPlayMode.BOW) {
                drawTouchHandle(
                    center = ptB,
                    label = "B",
                    color = HandleBColor,
                    highlighted = draggingHandle == 1 || (playMode == AlchemyPlayMode.ARP && arpActive == 1),
                    canvasH = h,
                    textPaint = handleTextPaint
                )
            }
            if (playMode == AlchemyPlayMode.ARP) {
                drawTouchHandle(
                    center = ptC,
                    label = "C",
                    color = HandleCColor,
                    highlighted = draggingHandle == 2 || arpActive == 2,
                    canvasH = h,
                    textPaint = handleTextPaint
                )
            }

            // 5. Live Microphone Recording Overlay Bar
            if (isRecordingMic) {
                val lvlW = w * micLevel.coerceIn(0.04f, 1f)
                drawRect(
                    color = Color(0xFFEF4444).copy(alpha = 0.25f),
                    topLeft = Offset(0f, h - 8f),
                    size = Size(lvlW, 8f)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTouchHandle(
    center: Offset,
    label: String,
    color: Color,
    highlighted: Boolean,
    canvasH: Float,
    textPaint: Paint
) {
    val r = if (highlighted) 24f else 20f
    // Vertical guide hair-line showing exact X waveform position
    drawLine(
        color = color.copy(alpha = if (highlighted) 0.55f else 0.26f),
        start = Offset(center.x, 4f),
        end = Offset(center.x, canvasH - 4f),
        strokeWidth = if (highlighted) 2.2f else 1.2f
    )
    // Outer neon halo
    drawCircle(
        color = color.copy(alpha = if (highlighted) 0.34f else 0.18f),
        radius = r * 1.55f,
        center = center
    )
    // Glass fill disc
    drawCircle(
        color = Color(0xDD0B0818),
        radius = r,
        center = center
    )
    // Bright neon ring
    drawCircle(
        color = color,
        radius = r,
        center = center,
        style = Stroke(width = if (highlighted) 3.4f else 2.4f)
    )
    // Letter A / B / C
    drawIntoCanvas { canvas ->
        textPaint.color = color.toArgb()
        textPaint.textSize = if (highlighted) 28f else 24f
        canvas.nativeCanvas.drawText(label, center.x, center.y + 9f, textPaint)
    }
}

@Composable
private fun ParticleLegendDot(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            color = AlchemyMistText.copy(alpha = 0.72f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * Arturia Pigments 7-style Colored Macro Knob with glowing modulation arc and vertical drag gesture.
 */
@Composable
fun PigmentsMacroKnob(
    label: String,
    value: Float,
    color: Color,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    val latestVal by rememberUpdatedState(value.coerceIn(0f, 1f))
    val latestOnChange by rememberUpdatedState(onValueChange)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val delta = -dragAmount.y / 140f
                        latestOnChange((latestVal + delta).coerceIn(0f, 1f))
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(size)) {
                val stroke = 5.5f
                val pad = stroke + 4f
                val arcSize = Size(this.size.width - pad * 2f, this.size.height - pad * 2f)
                val topLeft = Offset(pad, pad)
                val startDeg = 135f
                val totalSweep = 270f
                val curSweep = totalSweep * latestVal

                // Background ring track
                drawArc(
                    color = color.copy(alpha = 0.16f),
                    startAngle = startDeg,
                    sweepAngle = totalSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                // Glowing active macro arc
                if (curSweep > 1f) {
                    drawArc(
                        color = color.copy(alpha = 0.28f),
                        startAngle = startDeg,
                        sweepAngle = curSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke * 2.1f, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = color,
                        startAngle = startDeg,
                        sweepAngle = curSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }

                // Inner matte metallic knob body
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val innerR = (this.size.minDimension * 0.5f) - pad - 4f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF1E1730), Color(0xFF0A0714)),
                        center = center,
                        radius = innerR
                    ),
                    radius = innerR,
                    center = center
                )
                drawCircle(
                    color = color.copy(alpha = 0.45f),
                    radius = innerR,
                    center = center,
                    style = Stroke(width = 1.2f)
                )

                // Pointer dot
                val angleRad = Math.toRadians((startDeg + curSweep).toDouble())
                val ptrR = innerR * 0.68f
                val ptrPos = Offset(
                    center.x + (cos(angleRad) * ptrR).toFloat(),
                    center.y + (sin(angleRad) * ptrR).toFloat()
                )
                drawCircle(color = color, radius = 3.6f, center = ptrPos)
            }

            Text(
                text = "${(latestVal * 100f).roundToInt()}",
                color = AlchemyMistText,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
