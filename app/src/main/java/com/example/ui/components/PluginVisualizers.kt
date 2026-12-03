package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.studioLiquidGlass
import com.example.viewmodel.BottomDrawerMode
import com.example.viewmodel.MainWorkspaceView
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Interactive 3-Band EQ Curve Canvas (drag directly on Low / Mid / High nodes).
 */
@Composable
fun StudioEqCurveCanvas(
    low: Float,
    mid: Float,
    high: Float,
    onChange: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val curLow by rememberUpdatedState(low)
    val curMid by rememberUpdatedState(mid)
    val curHigh by rememberUpdatedState(high)
    val curOnChange by rememberUpdatedState(onChange)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioLcdBg)
            .border(1.dp, StudioCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("CHANNEL EQ · ПЕРЕТАСКИВАЙТЕ УЗЛЫ", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = StudioCyanBright)
            Text(
                text = String.format(
                    Locale.US,
                    "L %+.1fdB · M %+.1fdB · H %+.1fdB",
                    (low - 0.5f) * 24f,
                    (mid - 0.5f) * 24f,
                    (high - 0.5f) * 24f
                ),
                style = MonoReadoutSmall.copy(fontSize = 9.sp),
                color = StudioTextSecondary
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioObsidian)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val nx = down.position.x / w
                        val band = when {
                            nx < 0.34f -> 0
                            nx < 0.67f -> 1
                            else -> 2
                        }
                        fun applyY(py: Float) {
                            val v = (1f - py / h).coerceIn(0f, 1f)
                            when (band) {
                                0 -> curOnChange(v, curMid, curHigh)
                                1 -> curOnChange(curLow, v, curHigh)
                                else -> curOnChange(curLow, curMid, v)
                            }
                        }
                        applyY(down.position.y)
                        val pid = down.id
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == pid } ?: break
                            if (!ch.pressed) break
                            ch.consume()
                            applyY(ch.position.y)
                        }
                    }
                }
                .testTag("plugin_eq_curve_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h * 0.5f
                for (i in 1..5) {
                    drawLine(StudioGridLine, Offset(w * i / 6f, 0f), Offset(w * i / 6f, h), 1f)
                }
                drawLine(StudioBorder, Offset(0f, midY), Offset(w, midY), 1.5f)

                val lOff = (low - 0.5f) * 2f
                val mOff = (mid - 0.5f) * 2f
                val hOff = (high - 0.5f) * 2f

                val path = Path()
                val fill = Path()
                val steps = 64
                for (i in 0..steps) {
                    val u = i / steps.toFloat()
                    val x = u * w
                    val v = lOff * exp(-((u - 0.18f) / 0.20f).pow(2)) +
                        mOff * exp(-((u - 0.50f) / 0.20f).pow(2)) +
                        hOff * exp(-((u - 0.82f) / 0.20f).pow(2))
                    val y = (midY - v * h * 0.40f).coerceIn(6f, h - 6f)
                    if (i == 0) {
                        path.moveTo(x, y)
                        fill.moveTo(x, midY)
                        fill.lineTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                }
                fill.lineTo(w, midY)
                fill.close()

                drawPath(fill, Brush.horizontalGradient(listOf(StudioCyan.copy(alpha = 0.25f), StudioAapPurple.copy(alpha = 0.25f))))
                drawPath(path, StudioCyanBright, style = Stroke(width = 3f, cap = StrokeCap.Round))

                val nodes = listOf(
                    Triple(0.18f * w, midY - lOff * h * 0.40f, StudioPlayGreen),
                    Triple(0.50f * w, midY - mOff * h * 0.40f, StudioCyanBright),
                    Triple(0.82f * w, midY - hOff * h * 0.40f, StudioAapPurple)
                )
                nodes.forEach { (nx, ny, col) ->
                    val cy = ny.coerceIn(10f, h - 10f)
                    drawCircle(col.copy(alpha = 0.28f), radius = 16f, center = Offset(nx, cy))
                    drawCircle(col, radius = 8f, center = Offset(nx, cy))
                    drawCircle(Color.White, radius = 3f, center = Offset(nx, cy))
                }
            }
        }
    }
}

/**
 * Interactive Compressor Transfer Curve + Gain Reduction Meter Visualizer.
 */
@Composable
fun CompressorTransferVisualizer(
    threshold: Float,
    ratio: Float,
    makeup: Float,
    modifier: Modifier = Modifier
) {
    val threshDb = -36f + threshold.coerceIn(0f, 1f) * 34f
    val ratioVal = 1f + ratio.coerceIn(0f, 1f) * 11f
    val makeupDb = makeup.coerceIn(0f, 1f) * 18f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioLcdBg)
            .border(1.dp, StudioCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(
            modifier = Modifier
                .size(116.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioObsidian)
        ) {
            val w = size.width
            val h = size.height
            for (i in 1..3) {
                drawLine(StudioGridLine, Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), 1f)
                drawLine(StudioGridLine, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
            }
            // 1:1 Unity reference diagonal
            drawLine(StudioBorder, Offset(0f, h), Offset(w, 0f), 1.5f)

            val tNorm = ((threshDb + 40f) / 40f).coerceIn(0.08f, 0.92f)
            val kneeX = tNorm * w
            val kneeY = (1f - tNorm) * h
            val outTop = (tNorm + (1f - tNorm) / ratioVal).coerceIn(0f, 1f)
            val endY = (1f - outTop) * h

            val p = Path().apply {
                moveTo(0f, h)
                lineTo(kneeX, kneeY)
                lineTo(w, endY)
            }
            drawPath(p, StudioSoloAmber, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
            drawCircle(StudioCyanBright, radius = 6f, center = Offset(kneeX, kneeY))
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("STUDIO VCA COMPRESSOR", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioSoloAmber)
            Text(
                text = String.format(Locale.US, "Threshold: %.1f dB · Ratio: %.1f : 1 · Makeup: +%.1f dB", threshDb, ratioVal, makeupDb),
                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                color = StudioTextPrimary
            )
            // Estimated GR indicator bar
            val estGr = ((1f - threshold) * ratio * 0.85f).coerceIn(0f, 1f)
            Text("Gain Reduction (Est.)", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioObsidian)
                    .border(1.dp, StudioBorder, RoundedCornerShape(4.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(estGr)
                        .height(14.dp)
                        .align(Alignment.CenterEnd)
                        .background(Brush.horizontalGradient(listOf(StudioDangerRed, StudioSoloAmber)))
                )
            }
        }
    }
}

/**
 * ChromaGlow / Overdrive Analog Saturation Visualizer (Tube / Tape / Drive).
 */
@Composable
fun ChromaGlowVisualizer(
    modelParam: Float,
    driveParam: Float,
    onSelectModel: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val models = listOf("Tube", "Tape", "Drive")
    val activeIdx = (modelParam * (models.size - 1)).roundToInt().coerceIn(0, models.lastIndex)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioLcdBg)
            .border(1.dp, StudioSoloAmber.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            models.forEachIndexed { idx, name ->
                val active = idx == activeIdx
                Surface(
                    color = if (active) StudioSoloAmber.copy(alpha = 0.25f) else StudioObsidian,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, if (active) StudioSoloAmber else StudioBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { onSelectModel(idx.toFloat() / (models.size - 1).toFloat()) }
                ) {
                    Text(
                        text = name,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) StudioSoloAmber else StudioTextSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Vacuum Tube Harmonic Warmth Glow Visualizer
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioObsidian)
        ) {
            val w = size.width
            val h = size.height
            val glowR = (h * (0.45f + driveParam * 0.75f)).coerceAtLeast(24f)
            // Warm glowing filament radial aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF9F0A).copy(alpha = 0.35f + driveParam * 0.45f),
                        Color(0xFFFF453A).copy(alpha = 0.16f + driveParam * 0.2f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = glowR * 1.8f
                ),
                radius = glowR * 1.8f,
                center = Offset(w * 0.5f, h * 0.5f)
            )
            // Harmonic soft-clipping waveform preview
            val path = Path()
            val steps = 80
            val drive = 1f + driveParam * 5.5f
            for (i in 0..steps) {
                val u = i / steps.toFloat()
                val x = u * w
                val raw = sin(u * 4.0 * Math.PI).toFloat() * drive
                val shaped = kotlin.math.tanh(raw.toDouble()).toFloat()
                val y = h * 0.5f - shaped * (h * 0.38f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(listOf(StudioSoloAmber, Color(0xFFFF6B35), StudioSoloAmber)),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Contextual Quick Help (?) Banner.
 */
@Composable
fun QuickHelpFloatingBanner(
    workspaceView: MainWorkspaceView,
    bottomDrawer: BottomDrawerMode,
    masteringEnabled: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (title, tip) = when (bottomDrawer) {
        BottomDrawerMode.REMIX_FX -> "Quick Help · Remix FX" to "Водите пальцем по XY-пэдам Filter и Repeater во время воспроизведения. Нажмите Lock для фиксации эффекта или активируйте Tape Stop / Reverse / Gate."
        BottomDrawerMode.PLUGIN_TILES -> "Quick Help · Модульные плагины" to "Дважды нажмите на плитку или кнопку «Открыть» для полного редактора. Нажмите «Сменить» или «+ Добавить FX», чтобы открыть Библиотеку плагинов."
        BottomDrawerMode.PLAY_SURFACES -> "Quick Help · Play Surfaces" to "Играйте аккордами до 4 пальцев одновременно на клавиатуре, драм-пэдах или Chord Strips. Включите запись (●), чтобы записать партию на дорожку."
        BottomDrawerMode.PIANO_ROLL -> "Quick Help · Редактор (Piano Roll / Step Seq)" to "Нажимайте на сетку для добавления нот, используйте два пальца для плавного масштабирования или переключитесь на Step Sequencer."
        BottomDrawerMode.MIXER -> "Quick Help · Микшер и Mastering" to "Регулируйте фейдеры, посылы на Aux-шины и нажмите «MASTERING» на Stereo Out для полировки микса."
        BottomDrawerMode.NONE -> when (workspaceView) {
            MainWorkspaceView.LIVE_LOOPS -> "Quick Help · Live Loops" to "Запускайте отдельные ячейки или целые сцены (▲) синхронно с темпом. Откройте Remix FX внизу для живого перформанса!"
            else -> "Quick Help · Дорожки и аранжировка" to "Создайте проект из шаблона, выберите инструмент или эффект в Библиотеке плагинов, а в конце нажмите «Master» сверху для полировки звука."
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth(0.82f)
            .studioLiquidGlass(
                shape = RoundedCornerShape(22.dp),
                tintColor = Color(0xFF101520).copy(alpha = 0.24f),
                accentRim = StudioCyanBright
            )
            .testTag("quick_help_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .liquidGlassCapsule(selected = true, accent = StudioCyanBright),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.School, contentDescription = null, tint = StudioCyanBright, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = StudioCyanBright)
                    if (masteringEnabled) {
                        Text("· MASTER ON", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioAapPurple)
                    }
                }
                Text(tip, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = StudioTextPrimary)
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .liquidGlassCapsule()
                    .appleBouncyClick(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, contentDescription = "Закрыть подсказку", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}
