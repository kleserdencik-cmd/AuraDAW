package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.audio.MasteringAssistantState
import com.example.audio.MasteringCharacter
import com.example.audio.StereoPeakLevel
import com.example.ui.theme.MonoReadoutLarge
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.VuGreen
import com.example.ui.theme.VuOrange
import com.example.ui.theme.VuRed
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Logic Pro for iPad Mastering Assistant Dialog:
 * - Real DSP mixdown spectral & LUFS analysis ("Анализировать микс" / "Повторить анализ")
 * - Interactive 3-band corrective Mastering EQ curve visualizer
 * - 4 Character profiles (Clean, Valve, Punch, Transparent)
 * - Macro controls: EQ Scale, Loudness (-6..+6 dB), Excite, Stereo Width, Loudness Compensation
 */
@Composable
fun MasteringAssistantDialog(
    state: MasteringAssistantState,
    isAnalyzing: Boolean,
    masterMeterLevel: StereoPeakLevel,
    onAnalyze: () -> Unit,
    onUpdateState: ((MasteringAssistantState) -> MasteringAssistantState) -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = if (state.enabled) StudioAapPurple else StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 760.dp,
        maxHeight = 680.dp,
        modifier = Modifier.testTag("mastering_assistant_dialog")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Power / Bypass Toggle
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .liquidGlassCapsule(selected = state.enabled, accent = StudioAapPurple)
                        .appleBouncyClick { onUpdateState { it.copy(enabled = !it.enabled) } }
                        .testTag("mastering_power_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Включить Mastering Assistant",
                        tint = if (state.enabled) StudioAapPurple else StudioTextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Mastering Assistant",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = StudioTextPrimary
                            )
                            Surface(
                                color = if (state.enabled) StudioAapPurple.copy(alpha = 0.22f) else StudioPanel,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, if (state.enabled) StudioAapPurple else StudioBorder)
                            ) {
                                Text(
                                    text = if (state.enabled) "АКТИВЕН · STEREO OUT" else "ОБХОД (BYPASS)",
                                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = if (state.enabled) StudioAapPurple else StudioTextMuted,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (state.analyzed) "Спектральная коррекция и лимитер откалиброваны по миксу" else "Нажмите «Анализировать микс» для автонастройки EQ и громкости",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }

                    Button(
                        onClick = onAnalyze,
                        enabled = !isAnalyzing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioAapPurple,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("mastering_analyze_btn")
                    ) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Анализ…", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = if (state.analyzed) Icons.Default.Refresh else Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.analyzed) "Повторить анализ" else "Анализировать микс", fontWeight = FontWeight.Bold)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassCapsule()
                            .appleBouncyClick(onClick = onDismiss)
                            .testTag("mastering_close_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(18.dp))
                    }
                }

                // Visual EQ Curve + Live Metering Panel
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioLcdBg)
                        .border(1.dp, StudioCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Corrective EQ Response Canvas
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "КОРРЕКЦИЯ MASTERING EQ · ${state.character.label.uppercase()}",
                                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = StudioCyanBright
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "L %+.1fdB · M %+.1fdB · H %+.1fdB",
                                    state.lowCorrDb * state.eqScale,
                                    state.midCorrDb * state.eqScale,
                                    (state.highCorrDb + state.character.airBoostDb) * state.eqScale
                                ),
                                style = MonoReadoutSmall.copy(fontSize = 9.sp),
                                color = StudioTextSecondary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        MasteringEqCurveCanvas(
                            lowDb = state.lowCorrDb * state.eqScale,
                            midDb = state.midCorrDb * state.eqScale,
                            highDb = (state.highCorrDb + state.character.airBoostDb) * state.eqScale,
                            enabled = state.enabled,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            listOf("40Hz", "120Hz", "500Hz", "2kHz", "8kHz", "16kHz").forEach { f ->
                                Text(f, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted)
                            }
                        }
                    }

                    // Right Telemetry Readouts + Live Master Meter
                    Row(
                        modifier = Modifier.width(172.dp).fillMaxHeight(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            MasteringTelemetryTile(
                                label = "ВЫХОД LUFS",
                                value = String.format(Locale.US, "%.1f", state.estimatedOutputLufs),
                                accent = StudioCyanBright
                            )
                            MasteringTelemetryTile(
                                label = "TRUE PEAK",
                                value = String.format(Locale.US, "%.1f dB", state.measuredPeakDb.coerceAtMost(-0.3f)),
                                accent = if (state.measuredPeakDb > -1.0f) StudioSoloAmber else StudioPlayGreen
                            )
                            MasteringTelemetryTile(
                                label = "ШИРИНА СТЕРЕО",
                                value = "${(state.width * 200f).roundToInt()}%",
                                accent = StudioAapPurple
                            )
                        }
                        MasteringStereoMeterBar(
                            level = masterMeterLevel,
                            modifier = Modifier.width(24.dp).fillMaxHeight()
                        )
                    }
                }

                // Character Profile Selector (4 Logic Pro Profiles)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Характер мастеринга (Character)",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = StudioTextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MasteringCharacter.entries.forEach { ch ->
                            val selected = state.character == ch
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .liquidGlassCard(
                                        cornerRadius = 14.dp,
                                        accent = StudioAapPurple,
                                        highlighted = selected
                                    )
                                    .appleBouncyClick { onUpdateState { it.copy(character = ch, enabled = true) } }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("mastering_char_${ch.name.lowercase()}"),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = ch.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) StudioAapPurple else StudioTextPrimary
                                )
                                Text(
                                    text = ch.description,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                    color = StudioTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Macro Controls Grid (EQ Scale, Loudness, Excite, Stereo Width)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCard(cornerRadius = 16.dp)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    MasteringMacroSlider(
                        label = "Масштаб EQ",
                        valueLabel = "${(state.eqScale * 100f).roundToInt()}%",
                        value = state.eqScale,
                        range = 0f..1f,
                        accent = StudioCyan,
                        onChange = { v -> onUpdateState { it.copy(eqScale = v, enabled = true) } },
                        modifier = Modifier.weight(1f)
                    )
                    MasteringMacroSlider(
                        label = "Громкость",
                        valueLabel = String.format(Locale.US, "%+.1f dB", state.loudnessDb),
                        value = state.loudnessDb,
                        range = -6f..6f,
                        accent = StudioAapPurple,
                        onChange = { v -> onUpdateState { it.copy(loudnessDb = v, enabled = true) } },
                        modifier = Modifier.weight(1f)
                    )
                    MasteringMacroSlider(
                        label = "Яркость",
                        valueLabel = "${(state.excite * 100f).roundToInt()}%",
                        value = state.excite,
                        range = 0f..1f,
                        accent = StudioSoloAmber,
                        onChange = { v -> onUpdateState { it.copy(excite = v, enabled = true) } },
                        modifier = Modifier.weight(1f)
                    )
                    MasteringMacroSlider(
                        label = "Ширина",
                        valueLabel = "${(state.width * 200f).roundToInt()}%",
                        value = state.width,
                        range = 0f..1f,
                        accent = StudioPlayGreen,
                        onChange = { v -> onUpdateState { it.copy(width = v, enabled = true) } },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Bottom Bar: Loudness Compensation A/B Switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCard(cornerRadius = 14.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Компенсация громкости",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = StudioTextPrimary
                        )
                        Text(
                            text = "Выравнивает воспринимаемую громкость для честного A/B сравнения тембра",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = StudioTextSecondary
                        )
                    }
                    Switch(
                        checked = state.loudnessComp,
                        onCheckedChange = { c -> onUpdateState { it.copy(loudnessComp = c) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = StudioAapPurple
                        ),
                        modifier = Modifier.testTag("mastering_loudness_comp_switch")
                    )
                }
        }
    }
}

@Composable
private fun MasteringEqCurveCanvas(
    lowDb: Float,
    midDb: Float,
    highDb: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(StudioObsidian)) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f

        // Subtle frequency grid lines
        for (i in 1..5) {
            val x = w * (i / 6f)
            drawLine(StudioGridLine, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        }
        drawLine(StudioGridLine, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
        drawLine(StudioGridLine, Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 1f)
        // Zero dB reference axis
        drawLine(StudioBorder, Offset(0f, midY), Offset(w, midY), strokeWidth = 1.5f)

        val steps = 64
        val strokePath = Path()
        val fillPath = Path()
        val maxDbRange = 8.0f

        for (i in 0..steps) {
            val u = i / steps.toFloat()
            val x = u * w
            // Smooth 3-bell spectral response
            val lowW = exp(-((u - 0.16f) / 0.20f).pow(2))
            val midW = exp(-((u - 0.50f) / 0.22f).pow(2))
            val highW = exp(-((u - 0.84f) / 0.22f).pow(2))
            val db = (lowDb * lowW + midDb * midW + highDb * highW).coerceIn(-maxDbRange, maxDbRange)
            val y = midY - (db / maxDbRange) * (h * 0.42f)
            if (i == 0) {
                strokePath.moveTo(x, y)
                fillPath.moveTo(x, midY)
                fillPath.lineTo(x, y)
            } else {
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, midY)
        fillPath.close()

        val curveColor = if (enabled) StudioCyanBright else StudioTextMuted
        val accentEnd = if (enabled) StudioAapPurple else StudioTextMuted

        drawPath(
            path = fillPath,
            brush = Brush.horizontalGradient(
                listOf(curveColor.copy(alpha = 0.26f), accentEnd.copy(alpha = 0.26f))
            )
        )
        drawPath(
            path = strokePath,
            brush = Brush.horizontalGradient(listOf(curveColor, accentEnd)),
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun MasteringTelemetryTile(label: String, value: String, accent: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(StudioObsidian)
            .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(label, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted)
        Text(value, style = MonoReadoutLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = accent)
    }
}

@Composable
private fun MasteringStereoMeterBar(level: StereoPeakLevel, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(StudioObsidian)
            .border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
            .padding(3.dp)
    ) {
        val barW = (size.width - 3f) / 2f
        val lH = size.height * level.left.coerceIn(0f, 1f)
        val rH = size.height * level.right.coerceIn(0f, 1f)
        val brush = Brush.verticalGradient(listOf(VuRed, VuOrange, VuGreen))
        drawRect(brush = brush, topLeft = Offset(0f, size.height - lH), size = androidx.compose.ui.geometry.Size(barW, lH))
        drawRect(brush = brush, topLeft = Offset(barW + 3f, size.height - rH), size = androidx.compose.ui.geometry.Size(barW, rH))
    }
}

@Composable
private fun MasteringMacroSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
            Text(valueLabel, style = MonoReadoutSmall.copy(fontSize = 10.sp), color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
    }
}
