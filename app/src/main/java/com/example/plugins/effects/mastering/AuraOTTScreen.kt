package com.example.plugins.effects.mastering

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import kotlin.math.abs
import kotlin.math.roundToInt

private val OttPurple = Color(0xFFA855F7)
private val OttUpGreen = Color(0xFF22C55E)
private val OttDownOrange = Color(0xFFFB923C)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraOTTScreen(ctx: PluginUiContext) {
    val params = ctx.params
    var highDelta by remember { mutableFloatStateOf(0f) }
    var midDelta by remember { mutableFloatStateOf(0f) }
    var lowDelta by remember { mutableFloatStateOf(0f) }
    var highLvl by remember { mutableFloatStateOf(-60f) }
    var midLvl by remember { mutableFloatStateOf(-60f) }
    var lowLvl by remember { mutableFloatStateOf(-60f) }

    LaunchedEffect(Unit) {
        while (true) {
            highDelta = AuraOttTelemetryBus.highGainDeltaDb
            midDelta = AuraOttTelemetryBus.midGainDeltaDb
            lowDelta = AuraOttTelemetryBus.lowGainDeltaDb
            highLvl = AuraOttTelemetryBus.highLevelDb
            midLvl = AuraOttTelemetryBus.midLevelDb
            lowLvl = AuraOttTelemetryBus.lowLevelDb
            delay(33L)
        }
    }

    val depth = (params[AuraOttParams.DEPTH] ?: 0.35f).coerceIn(0f, 1f)
    val time = (params[AuraOttParams.TIME] ?: 1.0f).coerceIn(0.1f, 2.0f)
    val upward = (params[AuraOttParams.UPWARD] ?: 1.0f).coerceIn(0f, 1.5f)
    val downward = (params[AuraOttParams.DOWNWARD] ?: 1.0f).coerceIn(0f, 1.5f)
    val inGain = (params[AuraOttParams.IN_GAIN] ?: 0f).coerceIn(-12f, 12f)
    val outGain = (params[AuraOttParams.OUT_GAIN] ?: 0f).coerceIn(-12f, 12f)
    val highGain = (params[AuraOttParams.HIGH_GAIN] ?: 0f).coerceIn(-12f, 12f)
    val midGain = (params[AuraOttParams.MID_GAIN] ?: 0f).coerceIn(-12f, 12f)
    val lowGain = (params[AuraOttParams.LOW_GAIN] ?: 0f).coerceIn(-12f, 12f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_ott_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 4 Factory Presets Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ПРЕСЕТЫ:", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = OttPurple)
            ctx.descriptor.presets.forEach { preset ->
                val active = ctx.presetId == preset.name
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = active, accent = OttPurple, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = OttPurple) { ctx.onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("aura_ott_preset_${preset.id}")
                ) {
                    Text(preset.name, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (active) OttPurple else StudioTextPrimary)
                }
            }
        }

        // 2. Iconic 3-Band Horizontal Bidirectional Meter Display (HIGH / MID / LOW)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = OttPurple, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("LR4 3-BAND MULTIBAND", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = OttPurple)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("◄ DOWNWARD CUT", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = OttDownOrange)
                    Text("UPWARD BOOST ►", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = OttUpGreen)
                }
            }

            OttBandMeterRow(
                label = "HIGH",
                freqRange = "> 2.5 kHz",
                levelDb = highLvl,
                gainDeltaDb = highDelta,
                bandGainDb = highGain,
                onBandGainChange = { ctx.onParamChange(AuraOttParams.HIGH_GAIN, it) }
            )
            OttBandMeterRow(
                label = "MID",
                freqRange = "120–2.5k",
                levelDb = midLvl,
                gainDeltaDb = midDelta,
                bandGainDb = midGain,
                onBandGainChange = { ctx.onParamChange(AuraOttParams.MID_GAIN, it) }
            )
            OttBandMeterRow(
                label = "LOW",
                freqRange = "< 120 Hz",
                levelDb = lowLvl,
                gainDeltaDb = lowDelta,
                bandGainDb = lowGain,
                onBandGainChange = { ctx.onParamChange(AuraOttParams.LOW_GAIN, it) }
            )
        }

        // 3. 6 Large Classic OTT Knobs
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 14.dp, accent = OttPurple)
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StudioRotaryKnob(
                label = "DEPTH",
                value = depth,
                valueText = "${(depth * 100f).roundToInt()}%",
                accent = OttPurple,
                diameter = 72.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.DEPTH, it) }
            )
            StudioRotaryKnob(
                label = "TIME",
                value = ((time - 0.1f) / 1.9f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%.2fx", time),
                accent = Color(0xFF38BDF8),
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.TIME, 0.1f + it * 1.9f) }
            )
            StudioRotaryKnob(
                label = "UPWARD",
                value = (upward / 1.5f).coerceIn(0f, 1f),
                valueText = "${(upward * 100f).roundToInt()}%",
                accent = OttUpGreen,
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.UPWARD, it * 1.5f) }
            )
            StudioRotaryKnob(
                label = "DOWNWARD",
                value = (downward / 1.5f).coerceIn(0f, 1f),
                valueText = "${(downward * 100f).roundToInt()}%",
                accent = OttDownOrange,
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.DOWNWARD, it * 1.5f) }
            )
            StudioRotaryKnob(
                label = "IN GAIN",
                value = ((inGain + 12f) / 24f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%+.1f dB", inGain),
                accent = Color(0xFFE2E8F0),
                diameter = 62.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.IN_GAIN, it * 24f - 12f) }
            )
            StudioRotaryKnob(
                label = "OUT GAIN",
                value = ((outGain + 12f) / 24f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%+.1f dB", outGain),
                accent = Color(0xFF4ADE80),
                diameter = 62.dp,
                onValueChange = { ctx.onParamChange(AuraOttParams.OUT_GAIN, it * 24f - 12f) }
            )
        }
    }
}

@Composable
private fun OttBandMeterRow(
    label: String,
    freqRange: String,
    levelDb: Float,
    gainDeltaDb: Float,
    bandGainDb: Float,
    onBandGainChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.width(56.dp)) {
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
            Text(freqRange, fontSize = 8.sp, color = StudioTextMuted)
        }

        // Bidirectional Gain Bar (Orange left = Cut, Green right = Boost)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioObsidian)
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                val w = size.width
                val h = size.height
                val centerX = w * 0.5f

                // Subtle input signal level glow behind center
                val lvlNorm = ((levelDb + 60f) / 60f).coerceIn(0f, 1f)
                drawRoundRect(
                    color = OttPurple.copy(alpha = 0.16f),
                    topLeft = Offset(0f, 3f),
                    size = Size(w * lvlNorm, h - 6f),
                    cornerRadius = CornerRadius(6f, 6f)
                )

                // Bidirectional compression/expansion delta
                val deltaNorm = (abs(gainDeltaDb) / 14f).coerceIn(0f, 1f)
                val barLen = deltaNorm * (w * 0.46f)
                if (gainDeltaDb > 0.08f) {
                    drawRoundRect(
                        color = OttUpGreen,
                        topLeft = Offset(centerX, 4f),
                        size = Size(barLen, h - 8f),
                        cornerRadius = CornerRadius(5f, 5f)
                    )
                } else if (gainDeltaDb < -0.08f) {
                    drawRoundRect(
                        color = OttDownOrange,
                        topLeft = Offset(centerX - barLen, 4f),
                        size = Size(barLen, h - 8f),
                        cornerRadius = CornerRadius(5f, 5f)
                    )
                }

                // Center zero line
                drawLine(Color.White.copy(alpha = 0.45f), Offset(centerX, 2f), Offset(centerX, h - 2f), strokeWidth = 1.5f)
            }

            Text(
                text = String.format(Locale.US, "%+.1f dB", gainDeltaDb),
                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = when {
                    gainDeltaDb > 0.3f -> OttUpGreen
                    gainDeltaDb < -0.3f -> OttDownOrange
                    else -> StudioTextMuted
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
            )
        }

        // Per-band output trim slider
        Column(modifier = Modifier.width(104.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Trim", fontSize = 8.sp, color = StudioTextSecondary)
                Text(String.format(Locale.US, "%+.1f", bandGainDb), style = MonoReadoutSmall.copy(fontSize = 8.sp), color = OttPurple)
            }
            Slider(
                value = ((bandGainDb + 12f) / 24f).coerceIn(0f, 1f),
                onValueChange = { onBandGainChange(it * 24f - 12f) },
                colors = SliderDefaults.colors(thumbColor = OttPurple, activeTrackColor = OttPurple),
                modifier = Modifier.height(20.dp)
            )
        }
    }
}
