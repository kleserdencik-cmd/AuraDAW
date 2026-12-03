package com.example.plugins.effects.mastering

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSoloAmber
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

private val MasterGreen = Color(0xFF22C55E)
private val MasterCyan = Color(0xFF38BDF8)

private fun formatLufs(v: Float): String =
    if (v <= -69.5f) "-∞" else String.format(Locale.US, "%.1f", v)

@Composable
fun AuraMasterScreen(ctx: PluginUiContext) {
    val params = ctx.params

    var intLufs by remember { mutableFloatStateOf(-70f) }
    var shortLufs by remember { mutableFloatStateOf(-70f) }
    var momLufs by remember { mutableFloatStateOf(-70f) }
    var truePeak by remember { mutableFloatStateOf(-70f) }
    var glueGr by remember { mutableFloatStateOf(0f) }
    var limGr by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            intLufs = AuraMasterTelemetryBus.integratedLufs
            shortLufs = AuraMasterTelemetryBus.shortTermLufs
            momLufs = AuraMasterTelemetryBus.momentaryLufs
            truePeak = AuraMasterTelemetryBus.truePeakDbTp
            glueGr = AuraMasterTelemetryBus.glueGrDb
            limGr = AuraMasterTelemetryBus.limiterGrDb
            delay(40L)
        }
    }

    val glueOn = (params[AuraMasterParams.GLUE_ON] ?: 1f) >= 0.5f
    val glueThresh = (params[AuraMasterParams.GLUE_THRESH] ?: -14f).coerceIn(-30f, 0f)
    val glueRatio4 = (params[AuraMasterParams.GLUE_RATIO] ?: 0f) >= 0.5f
    val glueMakeup = (params[AuraMasterParams.GLUE_MAKEUP] ?: 1.5f).coerceIn(0f, 12f)
    val monoBass = (params[AuraMasterParams.MONO_BASS_FREQ] ?: 120f).coerceIn(60f, 250f)
    val width = (params[AuraMasterParams.STEREO_WIDTH] ?: 1.05f).coerceIn(0f, 2.0f)
    val drive = (params[AuraMasterParams.DRIVE] ?: 3.0f).coerceIn(0f, 18f)
    val ceiling = (params[AuraMasterParams.CEILING] ?: -1.0f).coerceIn(-3.0f, -0.1f)
    val release = (params[AuraMasterParams.RELEASE] ?: 90f).coerceIn(20f, 300f)
    val target = StreamingLufsTarget.fromParam(params[AuraMasterParams.TARGET_LUFS] ?: 0f)

    // Color-coded loudness zone evaluation
    val activeLufs = if (intLufs > -68f) intLufs else shortLufs
    val diffFromTarget = activeLufs - target.targetLufs
    val zoneColor = when {
        activeLufs <= -65f -> StudioTextMuted
        diffFromTarget > 1.8f -> StudioDangerRed
        abs(diffFromTarget) <= 1.8f -> MasterGreen
        else -> StudioSoloAmber
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_master_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Mastering Presets Strip (8 presets)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("МАСТЕР:", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = MasterGreen)
            ctx.descriptor.presets.forEach { preset ->
                val active = ctx.presetId == preset.name
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = active, accent = MasterGreen, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = MasterGreen) { ctx.onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("aura_master_preset_${preset.id}")
                ) {
                    Text(preset.name, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (active) MasterGreen else StudioTextPrimary)
                }
            }
        }

        // 2. Top LUFS Metering Console (ITU-R BS.1770-4)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = MasterGreen, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StreamingLufsTarget.entries.forEach { t ->
                        val active = t == target
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(active = active, accent = MasterGreen, shape = RoundedCornerShape(9.dp))
                                .appleBouncyClick(glowColor = MasterGreen) {
                                    ctx.onParamChange(AuraMasterParams.TARGET_LUFS, t.index.toFloat())
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("aura_master_target_${t.index}")
                        ) {
                            Text(t.label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (active) MasterGreen else StudioTextSecondary)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(9.dp))
                        .appleBouncyClick { AuraMasterTelemetryBus.requestMeterReset() }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                        .testTag("aura_master_lufs_reset_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Сбросить LUFS", tint = StudioTextSecondary, modifier = Modifier.size(13.dp))
                    Text("Reset", fontSize = 10.sp, color = StudioTextSecondary)
                }
            }

            // Large Monospace LUFS & True Peak Readouts
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                LufsReadoutBlock("INT LUFS", formatLufs(intLufs), zoneColor)
                LufsReadoutBlock("SHORT (3s)", formatLufs(shortLufs), MasterCyan)
                LufsReadoutBlock("MOM (400ms)", formatLufs(momLufs), StudioTextPrimary)
                LufsReadoutBlock(
                    "TRUE PEAK",
                    if (truePeak <= -69.5f) "-∞" else String.format(Locale.US, "%.1f dBTP", truePeak),
                    if (truePeak > ceiling + 0.15f) StudioDangerRed else MasterGreen
                )
            }

            // Target Zone Gauge (-30..0 LUFS)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(StudioObsidian)
            ) {
                val w = size.width
                val h = size.height
                fun lufsToX(lufs: Float) = ((lufs + 30f) / 30f).coerceIn(0f, 1f) * w

                // Target sweet-spot window (+/- 1.5 LU around target)
                val z0 = lufsToX(target.targetLufs - 1.5f)
                val z1 = lufsToX(target.targetLufs + 1.5f)
                drawRoundRect(
                    color = MasterGreen.copy(alpha = 0.25f),
                    topLeft = Offset(z0, 0f),
                    size = Size((z1 - z0).coerceAtLeast(4f), h),
                    cornerRadius = CornerRadius(4f, 4f)
                )

                // Live Short-Term LUFS bar
                val curX = lufsToX(shortLufs)
                drawRoundRect(
                    color = zoneColor,
                    topLeft = Offset(0f, 2f),
                    size = Size(curX, h - 4f),
                    cornerRadius = CornerRadius(5f, 5f)
                )

                // Target marker line
                val tX = lufsToX(target.targetLufs)
                drawLine(Color.White, Offset(tX, 0f), Offset(tX, h), strokeWidth = 2f)
            }
        }

        // 3. Three Studio Processing Cards: Glue Bus | Stereo & Mono Bass | True-Peak Limiter
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Card A: Glue Bus (SSL G-Bus style)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlassCard(cornerRadius = 14.dp, accent = StudioSoloAmber)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("GLUE BUS", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioSoloAmber)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(active = glueRatio4, accent = StudioSoloAmber, shape = RoundedCornerShape(6.dp))
                                .appleBouncyClick { ctx.onParamChange(AuraMasterParams.GLUE_RATIO, if (glueRatio4) 0f else 1f) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(if (glueRatio4) "4:1" else "2:1", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = StudioSoloAmber)
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .liquidGlassCapsule(active = glueOn, accent = StudioSoloAmber, shape = RoundedCornerShape(8.dp))
                                .appleBouncyClick { ctx.onParamChange(AuraMasterParams.GLUE_ON, if (glueOn) 0f else 1f) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = "Glue Bus", tint = if (glueOn) StudioSoloAmber else StudioTextMuted, modifier = Modifier.size(13.dp))
                        }
                    }
                }

                // Mini GR meter
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SC HPF 90Hz", fontSize = 8.sp, color = StudioTextMuted)
                        Text(String.format(Locale.US, "-%.1f dB GR", glueGr), style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioSoloAmber)
                    }
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(StudioObsidian)) {
                        val frac = (glueGr / 12f).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth(frac).height(6.dp).background(StudioSoloAmber))
                    }
                }

                CompactSlider("Threshold", String.format(Locale.US, "%.1f dB", glueThresh), (glueThresh + 30f) / 30f, StudioSoloAmber) {
                    ctx.onParamChange(AuraMasterParams.GLUE_THRESH, it * 30f - 30f)
                }
                CompactSlider("Makeup", String.format(Locale.US, "+%.1f dB", glueMakeup), glueMakeup / 12f, StudioSoloAmber) {
                    ctx.onParamChange(AuraMasterParams.GLUE_MAKEUP, it * 12f)
                }
            }

            // Card B: Stereo Imager + Mono Bass
            Column(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlassCard(cornerRadius = 14.dp, accent = MasterCyan)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("STEREO & MONO BASS", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = MasterCyan)

                // Visual Stereo Width Arc
                Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    val cx = size.width * 0.5f
                    val cy = size.height - 4f
                    val r = (size.height - 10f).coerceAtLeast(18f)
                    // Base 180-deg reference arc
                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                    // Dynamic width sweep centered at top (270 deg)
                    val sweep = (width.coerceIn(0f, 2f) * 85f).coerceAtLeast(6f)
                    drawArc(
                        color = MasterCyan,
                        startAngle = 270f - sweep * 0.5f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 6f, cap = StrokeCap.Round)
                    )
                    // Inner mono bass core dot
                    drawCircle(MasterGreen.copy(alpha = 0.7f), 5.dp.toPx(), Offset(cx, cy - 8.dp.toPx()))
                }

                CompactSlider("Mono Bass", "${monoBass.roundToInt()} Hz", (monoBass - 60f) / 190f, MasterGreen) {
                    ctx.onParamChange(AuraMasterParams.MONO_BASS_FREQ, 60f + it * 190f)
                }
                CompactSlider("Stereo Width", "${(width * 100f).roundToInt()}%", width / 2.0f, MasterCyan) {
                    ctx.onParamChange(AuraMasterParams.STEREO_WIDTH, it * 2.0f)
                }
            }
        }

        // Card C: Lookahead True-Peak Limiter (FabFilter Pro-L 2 style)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 14.dp, accent = MasterGreen)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("TRUE-PEAK LIMITER (3 ms LOOKAHEAD)", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = MasterGreen)
                Text(
                    String.format(Locale.US, "GR -%.1f dB", limGr),
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (limGr > 4f) StudioDangerRed else MasterGreen
                )
            }

            // Live Red GR Strip
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(StudioObsidian)) {
                val grFrac = (limGr / 14f).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .fillMaxWidth(grFrac)
                        .height(8.dp)
                        .align(Alignment.CenterEnd)
                        .background(StudioDangerRed)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "DRIVE",
                    value = (drive / 18f).coerceIn(0f, 1f),
                    valueText = String.format(Locale.US, "+%.1f dB", drive),
                    accent = MasterGreen,
                    diameter = 74.dp,
                    onValueChange = { ctx.onParamChange(AuraMasterParams.DRIVE, it * 18f) }
                )
                StudioRotaryKnob(
                    label = "CEILING",
                    value = ((ceiling + 3.0f) / 2.9f).coerceIn(0f, 1f),
                    valueText = String.format(Locale.US, "%.1f dBTP", ceiling),
                    accent = StudioDangerRed,
                    diameter = 66.dp,
                    onValueChange = { ctx.onParamChange(AuraMasterParams.CEILING, -3.0f + it * 2.9f) }
                )
                StudioRotaryKnob(
                    label = "RELEASE",
                    value = ((release - 20f) / 280f).coerceIn(0f, 1f),
                    valueText = "${release.roundToInt()} ms",
                    accent = MasterCyan,
                    diameter = 66.dp,
                    onValueChange = { ctx.onParamChange(AuraMasterParams.RELEASE, 20f + it * 280f) }
                )
            }
        }
    }
}

@Composable
private fun LufsReadoutBlock(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 8.sp, fontWeight = FontWeight.Bold, color = StudioTextMuted)
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color
        )
    }
}

@Composable
private fun CompactSlider(
    label: String,
    valueText: String,
    normValue: Float,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 9.sp, color = StudioTextSecondary)
            Text(valueText, style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = accent)
        }
        Slider(
            value = normValue.coerceIn(0f, 1f),
            onValueChange = onChange,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            modifier = Modifier.height(22.dp)
        )
    }
}
