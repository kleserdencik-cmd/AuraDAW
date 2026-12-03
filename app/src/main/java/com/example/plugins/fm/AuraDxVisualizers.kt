package com.example.plugins.fm

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

// ==================== AURADX VINTAGE CYBER-GREEN LCD + LIQUID GLASS PALETTE ====================
internal val DxTeal = Color(0xFF14B8A6)
internal val DxCyanGlow = Color(0xFF2DD4BF)
internal val DxMintText = Color(0xFFCCFBF1)
internal val DxLcdBgTop = Color(0xFF041A19)
internal val DxLcdBgBottom = Color(0xFF020F11)
internal val DxLcdBorder = Color(0xFF134E4A)
internal val DxCarrierEmerald = Color(0xFF10B981)
internal val DxModAmber = Color(0xFFF59E0B)
internal val DxFeedbackPink = Color(0xFFF43F5E)
internal val DxMutedSlate = Color(0xFF475569)

/**
 * Interactive vector Canvas diagram of all 32 Yamaha DX7 FM algorithms (`Alg 1..32`).
 *
 * - **Emerald boxes:** Carriers routed to the audio output bus.
 * - **Amber boxes:** Modulators driving phase modulation into lower operators.
 * - **Pink curved loop:** Feedback path (`feedbackSourceOp -> feedbackTargetOp`).
 * - **Live touch:** Tap any operator box `[OP1]..[OP6]` to toggle it ON/OFF in real time!
 */
@Composable
fun Dx7AlgorithmCanvas(
    algorithmIndex: Int,
    opOnMask: Int,
    opLevels: FloatArray,
    selectedOpIndex: Int,
    feedback: Int,
    onToggleOp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val alg = remember(algorithmIndex) { Dx7Algorithms.get(algorithmIndex) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val latestAlg by rememberUpdatedState(alg)
    val latestOnToggle by rememberUpdatedState(onToggleOp)

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    val subPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(DxLcdBgTop, DxLcdBgBottom)))
            .border(1.dp, DxTeal.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header legend strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = DxCarrierEmerald, label = "Carrier")
                LegendDot(color = DxModAmber, label = "Mod")
                LegendDot(color = DxFeedbackPink, label = "FB $feedback")
            }
            Text(
                text = "Тап по OP = Вкл/Выкл",
                color = DxCyanGlow.copy(alpha = 0.72f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(198.dp)
                .testTag("auradx_algorithm_canvas")
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val w = canvasSize.width.toFloat()
                        val h = canvasSize.height.toFloat()
                        if (w <= 0f || h <= 0f) return@detectTapGestures
                        val padX = w * 0.08f
                        val padTop = h * 0.12f
                        val usableW = w - padX * 2f
                        val usableH = h * 0.72f
                        val boxW = (w * 0.125f).coerceIn(44f, 84f)
                        val boxH = (h * 0.165f).coerceIn(28f, 44f)
                        val hitPad = 12f

                        var bestIdx = -1
                        var bestDistSq = Float.MAX_VALUE
                        for (node in latestAlg.nodes) {
                            val cx = padX + node.x * usableW
                            val cy = padTop + node.y * usableH
                            if (tap.x in (cx - boxW * 0.5f - hitPad)..(cx + boxW * 0.5f + hitPad) &&
                                tap.y in (cy - boxH * 0.5f - hitPad)..(cy + boxH * 0.5f + hitPad)
                            ) {
                                val dx = tap.x - cx
                                val dy = tap.y - cy
                                val dSq = dx * dx + dy * dy
                                if (dSq < bestDistSq) {
                                    bestDistSq = dSq
                                    bestIdx = node.opIndex
                                }
                            }
                        }
                        if (bestIdx in 0..5) {
                            latestOnToggle(bestIdx)
                        }
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val padX = w * 0.08f
            val padTop = h * 0.12f
            val usableW = w - padX * 2f
            val usableH = h * 0.72f
            val boxW = (w * 0.125f).coerceIn(44f, 84f)
            val boxH = (h * 0.165f).coerceIn(28f, 44f)
            val halfW = boxW * 0.5f
            val halfH = boxH * 0.5f

            // Subtle cyber-green LCD grid
            val gridColor = DxTeal.copy(alpha = 0.09f)
            val cols = 10
            val rows = 5
            for (c in 1 until cols) {
                val gx = w * c / cols
                drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
            }
            for (r in 1 until rows) {
                val gy = h * r / rows
                drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
            }

            // Node centers
            val centers = Array(6) { idx ->
                val node = alg.nodes[idx]
                Offset(padX + node.x * usableW, padTop + node.y * usableH)
            }

            // Carrier output bus at bottom
            val busY = h * 0.93f
            var minCarrierX = Float.MAX_VALUE
            var maxCarrierX = Float.MIN_VALUE
            for (i in 0 until 6) {
                if (alg.isCarrier(i)) {
                    val cx = centers[i].x
                    if (cx < minCarrierX) minCarrierX = cx
                    if (cx > maxCarrierX) maxCarrierX = cx
                    val isOn = ((opOnMask ushr i) and 1) != 0
                    val wireColor = if (isOn) DxCarrierEmerald.copy(alpha = 0.75f) else DxMutedSlate.copy(alpha = 0.35f)
                    drawLine(
                        color = wireColor,
                        start = Offset(cx, centers[i].y + halfH),
                        end = Offset(cx, busY),
                        strokeWidth = if (isOn) 2.2f else 1.3f,
                        cap = StrokeCap.Round
                    )
                }
            }
            if (minCarrierX <= maxCarrierX) {
                drawLine(
                    color = DxCarrierEmerald.copy(alpha = 0.65f),
                    start = Offset(minCarrierX, busY),
                    end = Offset(maxCarrierX, busY),
                    strokeWidth = 2.4f,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = DxCyanGlow,
                    radius = 3.5f,
                    center = Offset((minCarrierX + maxCarrierX) * 0.5f, busY)
                )
            }

            // Forward modulation wires (src -> dst)
            for (dst in 0 until 6) {
                val sources = alg.modSources[dst]
                val dstCenter = centers[dst]
                for (src in sources) {
                    val srcCenter = centers[src]
                    val srcOn = ((opOnMask ushr src) and 1) != 0
                    val dstOn = ((opOnMask ushr dst) and 1) != 0
                    val wireActive = srcOn && dstOn && (opLevels.getOrElse(src) { 0f } > 0.5f)
                    val wireColor = when {
                        wireActive -> DxModAmber.copy(alpha = 0.85f)
                        srcOn && dstOn -> DxTeal.copy(alpha = 0.45f)
                        else -> DxMutedSlate.copy(alpha = 0.28f)
                    }
                    val startPt = Offset(srcCenter.x, srcCenter.y + halfH)
                    val endPt = Offset(dstCenter.x, dstCenter.y - halfH)
                    val midY = (startPt.y + endPt.y) * 0.5f

                    val path = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        cubicTo(startPt.x, midY, endPt.x, midY, endPt.x, endPt.y)
                    }
                    drawPath(
                        path = path,
                        color = wireColor,
                        style = Stroke(width = if (wireActive) 2.4f else 1.5f, cap = StrokeCap.Round)
                    )
                    // Small arrowhead pointing into dst top
                    drawArrowHead(
                        tip = endPt,
                        angleRad = (PI / 2.0).toFloat(),
                        size = 6.5f,
                        color = wireColor
                    )
                }
            }

            // Pink Feedback loop arrow (feedbackSourceOp -> feedbackTargetOp)
            val fbSrc = alg.feedbackSourceOp
            val fbDst = alg.feedbackTargetOp
            val fbActive = feedback > 0 && ((opOnMask ushr fbSrc) and 1) != 0
            val fbAlpha = if (fbActive) (0.48f + feedback / 7f * 0.52f) else 0.28f
            val fbColor = DxFeedbackPink.copy(alpha = fbAlpha)
            val fbStroke = Stroke(
                width = if (fbActive) 2.5f else 1.5f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = if (fbActive) null else PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
            )

            if (fbSrc == fbDst) {
                // Classic right-side self-loop around operator box
                val c = centers[fbSrc]
                val loopW = (boxW * 0.46f).coerceAtLeast(18f)
                val loopH = halfH + 11f
                val startX = c.x + halfW
                val startY = c.y + 3f
                val endX = c.x + 2f
                val endY = c.y - halfH - 2f
                val fbPath = Path().apply {
                    moveTo(startX, startY)
                    lineTo(startX + loopW, startY)
                    lineTo(startX + loopW, c.y - loopH)
                    lineTo(endX, c.y - loopH)
                    lineTo(endX, endY)
                }
                drawPath(fbPath, color = fbColor, style = fbStroke)
                drawArrowHead(
                    tip = Offset(endX, endY),
                    angleRad = (PI / 2.0).toFloat(),
                    size = 6.5f,
                    color = fbColor
                )
            } else {
                // Multi-operator feedback loop (Alg 4: 4->6, Alg 6: 5->6)
                val sc = centers[fbSrc]
                val dc = centers[fbDst]
                val rightEdge = (maxOf(sc.x, dc.x) + halfW + 22f).coerceAtMost(w - 8f)
                val fbPath = Path().apply {
                    moveTo(sc.x + halfW, sc.y)
                    lineTo(rightEdge, sc.y)
                    lineTo(rightEdge, dc.y - halfH - 10f)
                    lineTo(dc.x + 4f, dc.y - halfH - 10f)
                    lineTo(dc.x + 4f, dc.y - halfH - 2f)
                }
                drawPath(fbPath, color = fbColor, style = fbStroke)
                drawArrowHead(
                    tip = Offset(dc.x + 4f, dc.y - halfH - 2f),
                    angleRad = (PI / 2.0).toFloat(),
                    size = 6.5f,
                    color = fbColor
                )
            }

            // Draw the 6 operator boxes [OP1]..[OP6]
            for (i in 0 until 6) {
                val c = centers[i]
                val isCarrier = alg.isCarrier(i)
                val isOn = ((opOnMask ushr i) and 1) != 0
                val isSelected = (i == selectedOpIndex)
                val lvlNorm = (opLevels.getOrElse(i) { 0f } / 99f).coerceIn(0f, 1f)

                val baseColor = when {
                    !isOn -> DxMutedSlate
                    isCarrier -> DxCarrierEmerald
                    else -> DxModAmber
                }

                val topLeft = Offset(c.x - halfW, c.y - halfH)
                val rectSize = Size(boxW, boxH)
                val corner = CornerRadius(9f, 9f)

                // Soft outer phosphor glow
                if (isOn) {
                    drawRoundRect(
                        color = baseColor.copy(alpha = 0.18f + lvlNorm * 0.16f),
                        topLeft = Offset(topLeft.x - 3f, topLeft.y - 3f),
                        size = Size(boxW + 6f, boxH + 6f),
                        cornerRadius = CornerRadius(12f, 12f)
                    )
                }

                // Box fill
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = if (isOn) {
                            listOf(baseColor.copy(alpha = 0.32f), Color(0xFF07191A))
                        } else {
                            listOf(Color(0xFF141B22), Color(0xFF0A0F14))
                        },
                        startY = topLeft.y,
                        endY = topLeft.y + boxH
                    ),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = corner
                )

                // Level meter fill bar along bottom inside box
                if (isOn && lvlNorm > 0.01f) {
                    val barPad = 4f
                    val barW = (boxW - barPad * 2f) * lvlNorm
                    drawRoundRect(
                        color = baseColor.copy(alpha = 0.88f),
                        topLeft = Offset(topLeft.x + barPad, topLeft.y + boxH - 5.5f),
                        size = Size(barW, 3f),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }

                // Border & selection ring
                drawRoundRect(
                    color = if (isSelected) DxMintText else baseColor.copy(alpha = if (isOn) 0.92f else 0.45f),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = corner,
                    style = Stroke(width = if (isSelected) 2.5f else 1.6f)
                )

                // Cross-out diagonal when muted
                if (!isOn) {
                    drawLine(
                        color = DxFeedbackPink.copy(alpha = 0.65f),
                        start = Offset(topLeft.x + 5f, topLeft.y + 5f),
                        end = Offset(topLeft.x + boxW - 5f, topLeft.y + boxH - 5f),
                        strokeWidth = 1.8f,
                        cap = StrokeCap.Round
                    )
                }

                // Operator label & level text
                drawIntoCanvas { canvas ->
                    labelPaint.textSize = (boxH * 0.38f).coerceIn(11f, 15f)
                    labelPaint.color = (if (isOn) DxMintText else DxMutedSlate).toArgb()
                    canvas.nativeCanvas.drawText(
                        "OP${i + 1}",
                        c.x,
                        c.y - 1f,
                        labelPaint
                    )

                    subPaint.textSize = (boxH * 0.27f).coerceIn(8.5f, 11f)
                    subPaint.color = (if (isOn) baseColor else DxFeedbackPink.copy(alpha = 0.8f)).toArgb()
                    val subTxt = if (isOn) "L${opLevels.getOrElse(i) { 0f }.toInt()}" else "OFF"
                    canvas.nativeCanvas.drawText(
                        subTxt,
                        c.x,
                        c.y + boxH * 0.28f,
                        subPaint
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawArrowHead(
    tip: Offset,
    angleRad: Float,
    size: Float,
    color: Color
) {
    val spread = 0.52f
    val p1 = Offset(
        tip.x - size * cos(angleRad - spread),
        tip.y - size * sin(angleRad - spread)
    )
    val p2 = Offset(
        tip.x - size * cos(angleRad + spread),
        tip.y - size * sin(angleRad + spread)
    )
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(path, color = color)
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            color = DxMintText.copy(alpha = 0.82f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * Vintage cyber-green LCD 4-stage Yamaha DX7 Envelope visualizer (`R1..R4`, `L1..L4`).
 */
@Composable
fun Dx7EnvelopeCanvas(
    r1: Float,
    r2: Float,
    r3: Float,
    r4: Float,
    l1: Float,
    l2: Float,
    l3: Float,
    l4: Float,
    opNumber: Int,
    isCarrier: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isCarrier) DxCarrierEmerald else DxModAmber
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 22f
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(DxLcdBgTop, DxLcdBgBottom)))
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                .testTag("auradx_eg_canvas")
        ) {
            val w = size.width
            val h = size.height
            val padX = 14f
            val padTop = 14f
            val padBottom = 16f
            val plotW = (w - padX * 2f).coerceAtLeast(40f)
            val plotH = (h - padTop - padBottom).coerceAtLeast(30f)

            // Grid lines
            val gridColor = DxTeal.copy(alpha = 0.12f)
            for (i in 0..3) {
                val gy = padTop + plotH * (i / 3f)
                drawLine(gridColor, Offset(padX, gy), Offset(w - padX, gy), 1f)
            }

            // Convert DX7 rates (0..99, higher = faster) to visual segment weights
            fun segWeight(rate: Float): Float {
                val inv = (1f - (rate.coerceIn(0f, 99f) / 99f))
                return (0.12f + inv.pow(1.45f) * 0.88f)
            }

            val w1 = segWeight(r1)
            val w2 = segWeight(r2)
            val w3 = segWeight(r3)
            val wHold = 0.42f
            val w4 = segWeight(r4)
            val totalW = w1 + w2 + w3 + wHold + w4

            fun yFor(level: Float): Float =
                padTop + plotH * (1f - (level.coerceIn(0f, 99f) / 99f))

            val p0 = Offset(padX, yFor(l4))
            val p1 = Offset(padX + plotW * (w1 / totalW), yFor(l1))
            val p2 = Offset(padX + plotW * ((w1 + w2) / totalW), yFor(l2))
            val p3 = Offset(padX + plotW * ((w1 + w2 + w3) / totalW), yFor(l3))
            val pHold = Offset(padX + plotW * ((w1 + w2 + w3 + wHold) / totalW), yFor(l3))
            val p4 = Offset(padX + plotW, yFor(l4))

            // Fill under envelope
            val fillPath = Path().apply {
                moveTo(p0.x, padTop + plotH)
                lineTo(p0.x, p0.y)
                lineTo(p1.x, p1.y)
                lineTo(p2.x, p2.y)
                lineTo(p3.x, p3.y)
                lineTo(pHold.x, pHold.y)
                lineTo(p4.x, p4.y)
                lineTo(p4.x, padTop + plotH)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.02f)),
                    startY = padTop,
                    endY = padTop + plotH
                )
            )

            // Active attack/decay/sustain curve
            val attackPath = Path().apply {
                moveTo(p0.x, p0.y)
                lineTo(p1.x, p1.y)
                lineTo(p2.x, p2.y)
                lineTo(p3.x, p3.y)
            }
            drawPath(
                path = attackPath,
                color = accent,
                style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Dashed Sustain Hold segment
            drawLine(
                color = DxCyanGlow.copy(alpha = 0.72f),
                start = p3,
                end = pHold,
                strokeWidth = 2.2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f))
            )

            // Release segment (pHold -> p4)
            drawLine(
                color = accent.copy(alpha = 0.85f),
                start = pHold,
                end = p4,
                strokeWidth = 2.4f,
                cap = StrokeCap.Round
            )

            // Stage nodes + labels
            val nodes = listOf(p1 to "L1", p2 to "L2", p3 to "L3", p4 to "L4")
            for ((pt, lbl) in nodes) {
                drawCircle(color = DxLcdBgBottom, radius = 5.2f, center = pt)
                drawCircle(color = accent, radius = 3.8f, center = pt)
                drawIntoCanvas { canvas ->
                    textPaint.textSize = 18f
                    textPaint.color = DxMintText.copy(alpha = 0.82f).toArgb()
                    val labelY = if (pt.y < padTop + 18f) pt.y + 18f else pt.y - 8f
                    canvas.nativeCanvas.drawText(lbl, pt.x.coerceIn(padX + 10f, w - padX - 10f), labelY, textPaint)
                }
            }

            // Corner title
            drawIntoCanvas { canvas ->
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.textSize = 18f
                textPaint.color = accent.copy(alpha = 0.9f).toArgb()
                val role = if (isCarrier) "CARRIER" else "MOD"
                canvas.nativeCanvas.drawText("OP$opNumber EG ($role)", padX + 2f, padTop + 4f, textPaint)
                textPaint.textAlign = Paint.Align.CENTER
            }
        }
    }
}
