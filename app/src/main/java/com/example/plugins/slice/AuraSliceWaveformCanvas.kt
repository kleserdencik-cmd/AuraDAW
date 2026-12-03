package com.example.plugins.slice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Cohesive Obsidian + Neon Tangerine / Serato Multi-Pad palette
internal val SliceTangerine = Color(0xFFFB923C)
internal val SliceAmberGlow = Color(0xFFFBBF24)
internal val SliceCyan = Color(0xFF22D3EE)
internal val SliceRose = Color(0xFFFF4D6D)
internal val SliceObsidian = Color(0xFF0A0C12)
internal val SlicePanelDark = Color(0xFF121520)

private enum class DragHandleTarget { NONE, START, END }

/**
 * Interactive Serato/Slicex-style Waveform Canvas (~30% screen height):
 * - Renders high-contrast symmetric peak waveform from cached peaks.
 * - Translucent color fill over the selected slice `[startSample, endSample]`.
 * - Colored vertical markers `1..16` with large draggable top flags for Start & End of the selected slice.
 * - Live smooth playhead line driven by [AuraSliceTelemetryBus].
 */
@Composable
fun AuraSliceWaveformCanvas(
    peaks: FloatArray,
    totalSamples: Int,
    durationSec: Float,
    sampleName: String,
    slices: List<SliceData>,
    selectedSliceIndex: Int,
    lazyChopMode: Boolean,
    onSelectSlice: (Int) -> Unit,
    onUpdateSliceBounds: (sliceIndex: Int, newStartSample: Int, newEndSample: Int) -> Unit,
    onLazyPlayheadUpdated: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    var playheadNorm by remember { mutableFloatStateOf(-1f) }
    var lazyActive by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    val latestSlices by rememberUpdatedState(slices)
    val latestSelected by rememberUpdatedState(selectedSliceIndex)
    val latestTotal by rememberUpdatedState(totalSamples)
    val latestOnUpdate by rememberUpdatedState(onUpdateSliceBounds)
    val latestOnSelect by rememberUpdatedState(onSelectSlice)
    val latestOnLazyUpdate by rememberUpdatedState(onLazyPlayheadUpdated)

    // Smooth ~60fps playhead poll from lock-free telemetry bus
    LaunchedEffect(Unit) {
        while (true) {
            val ph = AuraSliceTelemetryBus.activePlayheadNorm
            val la = AuraSliceTelemetryBus.lazyPreviewActive
            val ln = AuraSliceTelemetryBus.lazyPreviewNorm
            if (ph != playheadNorm || la != lazyActive) {
                playheadNorm = ph
                lazyActive = la
                tick++
            }
            if (la) {
                latestOnLazyUpdate(ln, true)
            } else if (lazyActive) {
                latestOnLazyUpdate(0f, false)
            }
            delay(33L)
        }
    }

    var dragTarget by remember { mutableStateOf(DragHandleTarget.NONE) }
    val selectedSlice = slices.getOrNull(selectedSliceIndex)
    val selectedColor = AuraSliceParams.colorFor(selectedSlice?.colorIndex ?: selectedSliceIndex)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B0E16), Color(0xFF131722), Color(0xFF0A0C12))
                )
            )
            .border(
                width = 1.dp,
                color = if (lazyChopMode) SliceRose.copy(alpha = 0.65f) else selectedColor.copy(alpha = 0.42f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("auraslice_waveform_canvas")
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val tapNorm = (offset.x / w).coerceIn(0f, 1f)
                    val tapSample = (tapNorm * latestTotal).roundToInt()
                    // Select whichever active slice contains the tapped sample (or nearest marker)
                    val cur = latestSlices
                    val containing = cur.firstOrNull { it.isActive && tapSample in it.startSample..it.endSample }
                    if (containing != null) {
                        latestOnSelect(containing.index)
                    } else {
                        val nearest = cur.filter { it.isActive }.minByOrNull { abs(it.startSample - tapSample) }
                        if (nearest != null) latestOnSelect(nearest.index)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val tot = latestTotal.coerceAtLeast(64).toFloat()
                        val sel = latestSlices.getOrNull(latestSelected)
                        if (sel != null && sel.isActive) {
                            val startX = (sel.startSample / tot) * w
                            val endX = (sel.endSample / tot) * w
                            val dStart = abs(startOffset.x - startX)
                            val dEnd = abs(startOffset.x - endX)
                            val hitRadius = 48.dp.toPx()
                            dragTarget = when {
                                dStart <= dEnd && dStart <= hitRadius -> DragHandleTarget.START
                                dEnd < dStart && dEnd <= hitRadius -> DragHandleTarget.END
                                startOffset.x < (startX + endX) * 0.5f -> DragHandleTarget.START
                                else -> DragHandleTarget.END
                            }
                        } else {
                            dragTarget = DragHandleTarget.NONE
                        }
                    },
                    onDragEnd = { dragTarget = DragHandleTarget.NONE },
                    onDragCancel = { dragTarget = DragHandleTarget.NONE },
                    onHorizontalDrag = { change, _ ->
                        val target = dragTarget
                        if (target == DragHandleTarget.NONE) return@detectHorizontalDragGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val tot = latestTotal.coerceAtLeast(64)
                        val sel = latestSlices.getOrNull(latestSelected) ?: return@detectHorizontalDragGestures
                        if (!sel.isActive) return@detectHorizontalDragGestures
                        change.consume()

                        val xNorm = (change.position.x / w).coerceIn(0f, 1f)
                        val minLen = (tot * 0.008f).roundToInt().coerceAtLeast(256)
                        val targetSample = (xNorm * tot).roundToInt()

                        if (target == DragHandleTarget.START) {
                            val nextStart = targetSample.coerceIn(0, (sel.endSample - minLen).coerceAtLeast(0))
                            latestOnUpdate(sel.index, nextStart, sel.endSample)
                        } else {
                            val nextEnd = targetSample.coerceIn((sel.startSample + minLen).coerceAtMost(tot), tot)
                            latestOnUpdate(sel.index, sel.startSample, nextEnd)
                        }
                    }
                )
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 24.dp, bottom = 6.dp, start = 4.dp, end = 4.dp)
        ) {
            @Suppress("UNUSED_EXPRESSION")
            tick
            val w = size.width
            val h = size.height
            val cy = h * 0.54f
            val tot = totalSamples.coerceAtLeast(64).toFloat()

            // Subtle beat grid lines
            val gridLineColor = Color.White.copy(alpha = 0.06f)
            drawLine(gridLineColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 1f)
            for (g in 1..7) {
                val gx = w * g / 8f
                drawLine(gridLineColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = if (g == 4) 1.1f else 0.7f)
            }

            // 1. Subtle tinted slices background + highlighted active selected slice fill
            for (slice in slices) {
                if (!slice.isActive) continue
                val x0 = (slice.startSample / tot).coerceIn(0f, 1f) * w
                val x1 = (slice.endSample / tot).coerceIn(0f, 1f) * w
                val sliceW = (x1 - x0).coerceAtLeast(1f)
                val col = AuraSliceParams.colorFor(slice.colorIndex)
                val isSel = slice.index == selectedSliceIndex
                drawRect(
                    color = col.copy(alpha = if (isSel) 0.24f else 0.05f),
                    topLeft = Offset(x0, 14f),
                    size = Size(sliceW, h - 14f)
                )
                if (isSel) {
                    // Crisp top highlight bar across selected slice
                    drawRect(
                        color = col.copy(alpha = 0.90f),
                        topLeft = Offset(x0, 14f),
                        size = Size(sliceW, 3.5f)
                    )
                }
            }

            // 2. Symmetric high-contrast waveform bars
            val binCount = peaks.size
            if (binCount > 0) {
                val stepW = w / binCount.toFloat()
                val selStartX = selectedSlice?.takeIf { it.isActive }?.let { (it.startSample / tot) * w } ?: -1f
                val selEndX = selectedSlice?.takeIf { it.isActive }?.let { (it.endSample / tot) * w } ?: -1f
                val maxBarHalfH = (h - 24f) * 0.46f

                for (i in 0 until binCount) {
                    val amp = peaks[i].coerceIn(0.02f, 1f)
                    val x = (i + 0.5f) * stepW
                    val halfH = (amp * maxBarHalfH).coerceAtLeast(1.5f)
                    val inSelected = x >= selStartX && x <= selEndX
                    val barColor = if (inSelected) {
                        selectedColor.copy(alpha = 0.95f)
                    } else {
                        Color(0xFF94A3B8).copy(alpha = 0.62f)
                    }
                    drawLine(
                        color = barColor,
                        start = Offset(x, cy - halfH),
                        end = Offset(x, cy + halfH),
                        strokeWidth = (stepW * 0.72f).coerceIn(1.2f, 3.2f),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 3. Colored vertical slice markers + numbered top flags (1..16)
            for (slice in slices) {
                if (!slice.isActive) continue
                val x = (slice.startSample / tot).coerceIn(0f, 1f) * w
                val col = AuraSliceParams.colorFor(slice.colorIndex)
                val isSel = slice.index == selectedSliceIndex

                drawLine(
                    color = col.copy(alpha = if (isSel) 1f else 0.72f),
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = if (isSel) 2.8f else 1.5f
                )

                // Top marker flag chip with slice number
                val flagW = if (isSel) 24f else 18f
                val flagH = if (isSel) 18f else 15f
                val flagX = x.coerceIn(0f, (w - flagW).coerceAtLeast(0f))
                drawRoundRect(
                    color = if (isSel) col else col.copy(alpha = 0.80f),
                    topLeft = Offset(flagX, 0f),
                    size = Size(flagW, flagH),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                val labelLayout = textMeasurer.measure(
                    text = "${slice.index + 1}",
                    style = TextStyle(
                        color = Color(0xFF0A0C12),
                        fontSize = if (isSel) 9.sp else 8.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                )
                drawText(
                    textLayoutResult = labelLayout,
                    topLeft = Offset(
                        flagX + (flagW - labelLayout.size.width) * 0.5f,
                        (flagH - labelLayout.size.height) * 0.5f
                    )
                )
            }

            // 4. Dedicated draggable END handle for selected slice
            if (selectedSlice != null && selectedSlice.isActive) {
                val endX = (selectedSlice.endSample / tot).coerceIn(0f, 1f) * w
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(endX, 14f),
                    end = Offset(endX, h),
                    strokeWidth = 2.4f
                )
                // Bottom triangle drag tab for End marker
                val triPath = Path().apply {
                    moveTo(endX, h - 16f)
                    lineTo((endX - 9f).coerceAtLeast(0f), h)
                    lineTo((endX + 9f).coerceAtMost(w), h)
                    close()
                }
                drawPath(triPath, color = Color.White)
                drawPath(triPath, color = selectedColor, style = Stroke(width = 1.6f))
            }

            // 5. Live moving Playhead line
            if (playheadNorm in 0f..1f) {
                val px = playheadNorm * w
                val phColor = if (lazyActive) SliceRose else Color.White
                drawLine(
                    color = phColor.copy(alpha = 0.35f),
                    start = Offset(px, 0f),
                    end = Offset(px, h),
                    strokeWidth = 6f
                )
                drawLine(
                    color = phColor,
                    start = Offset(px, 0f),
                    end = Offset(px, h),
                    strokeWidth = 2.2f
                )
            }
        }

        // Top overlay strip: Sample Name + Duration + Drag hint
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (lazyChopMode) "LAZY CHOP • Жмите пэды во время игры" else sampleName,
                color = if (lazyChopMode) SliceRose else Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = String.format(Locale.US, "%.2fs", durationSec),
                    color = SliceAmberGlow.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "⟷ Тяни края S/E",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 9.sp
                )
            }
        }
    }
}
