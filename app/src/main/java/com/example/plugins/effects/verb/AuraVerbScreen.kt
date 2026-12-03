package com.example.plugins.effects.verb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val VerbCyan = Color(0xFF06B6D4)
private val VerbIce = Color(0xFF7DD3FC)
private val VerbShimmer = Color(0xFFC084FC)
private val VerbNoir = Color(0xFFF59E0B)

/**
 * Valhalla-inspired minimalist Liquid Glass UI for **AuraVerb** (`aura_verb`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraVerbScreen(ctx: PluginUiContext) {
    val params = ctx.params
    val defaults = remember { AuraVerbParams.defaultParams() }
    var showPresetBrowser by remember { mutableStateOf(false) }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    val mode = AuraVerbMode.fromParam(p(AuraVerbParams.MODE))
    val mix = p(AuraVerbParams.MIX).coerceIn(0f, 1f)
    val decay = p(AuraVerbParams.DECAY).coerceIn(0.2f, 20f)
    val preDelay = p(AuraVerbParams.PREDELAY).coerceIn(0f, 250f)
    val size = p(AuraVerbParams.SIZE).coerceIn(0.4f, 1.5f)
    val modDepth = p(AuraVerbParams.MOD_DEPTH).coerceIn(0f, 1f)
    val modRate = p(AuraVerbParams.MOD_RATE).coerceIn(0.05f, 4f)
    val lowCut = p(AuraVerbParams.LOW_CUT).coerceIn(0f, 1f)
    val highCut = p(AuraVerbParams.HIGH_CUT).coerceIn(0f, 1f)
    val damping = p(AuraVerbParams.DAMPING).coerceIn(0f, 1f)
    val shimmerAmt = p(AuraVerbParams.SHIMMER_AMT).coerceIn(0f, 1f)
    val freeze = p(AuraVerbParams.FREEZE) >= 0.5f
    val quality = AuraVerbQuality.fromParam(p(AuraVerbParams.QUALITY))

    val modeAccent = when {
        freeze -> VerbIce
        mode == AuraVerbMode.SHIMMER -> VerbShimmer
        mode == AuraVerbMode.NOIR_DARK -> VerbNoir
        else -> VerbCyan
    }

    val activePresetIndex = remember(ctx.presetId) {
        AuraVerbPresets.allPresets.indexOfFirst { it.id == ctx.presetId || it.name == ctx.presetId }
    }
    val activePresetName = remember(ctx.presetId, activePresetIndex) {
        when {
            activePresetIndex >= 0 -> AuraVerbPresets.allPresets[activePresetIndex].name
            !ctx.presetId.isNullOrBlank() && ctx.presetId != "Default" -> ctx.presetId
            else -> "Concert Hall"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auraverb_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP BAR: PRESETS + ❄ FREEZE + 5 MODE CHIPS ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = modeAccent, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Preset Stepper
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = modeAccent)
                            .testTag("auraverb_prev_preset")
                            .appleBouncyClick {
                                val list = AuraVerbPresets.allPresets
                                val idx = if (activePresetIndex <= 0) list.lastIndex else activePresetIndex - 1
                                ctx.onSelectPreset(list[idx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий пресет", tint = modeAccent, modifier = Modifier.size(18.dp))
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .height(34.dp)
                            .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = modeAccent, selected = true)
                            .testTag("auraverb_preset_btn")
                            .appleBouncyClick { showPresetBrowser = true }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$activePresetName ▾",
                            color = StudioTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = modeAccent)
                            .testTag("auraverb_next_preset")
                            .appleBouncyClick {
                                val list = AuraVerbPresets.allPresets
                                val idx = if (activePresetIndex < 0) 0 else (activePresetIndex + 1) % list.size
                                ctx.onSelectPreset(list[idx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Следующий пресет", tint = modeAccent, modifier = Modifier.size(18.dp))
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 🎲 Mutate reverb space
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = VerbNoir
                            )
                            .testTag("auraverb_mutate_btn")
                            .appleBouncyClick {
                                val mutated = AuraVerbMutator.mutate(params)
                                mutated.forEach { (k, v) -> ctx.onParamChange(k, v) }
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Casino,
                                contentDescription = "Mutate реверберацию",
                                tint = VerbNoir,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Mutate",
                                color = StudioTextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // 3-Mode Quality Selector: Eco 22k (2× Downsampled) / Eco 44k / HQ 44k
                    val qualityAccent = when (quality) {
                        AuraVerbQuality.ECO_22K -> VerbCyan
                        AuraVerbQuality.ECO_44K -> VerbIce
                        AuraVerbQuality.HQ_44K -> VerbShimmer
                    }
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = qualityAccent,
                                selected = quality != AuraVerbQuality.ECO_22K
                            )
                            .testTag("auraverb_quality_btn")
                            .appleBouncyClick {
                                val all = AuraVerbQuality.entries
                                val next = all[(quality.index + 1) % all.size]
                                ctx.onParamChange(AuraVerbParams.QUALITY, next.index.toFloat())
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = quality.badge,
                            color = if (quality != AuraVerbQuality.ECO_22K) Color.White else VerbCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                    }

                    // Glowing ❄ FREEZE button
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = VerbIce,
                                selected = freeze
                            )
                            .testTag("auraverb_freeze_btn")
                            .appleBouncyClick {
                                ctx.onParamChange(AuraVerbParams.FREEZE, if (freeze) 0f else 1f)
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.AcUnit,
                                contentDescription = "Заморозить хвост реверберации",
                                tint = if (freeze) Color.White else VerbIce,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "FREEZE",
                                color = if (freeze) Color.White else VerbIce,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                }
            }

            // 5 Large Glass Mode Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AuraVerbMode.entries.forEach { m ->
                    val selected = m == mode
                    val chipAccent = when (m) {
                        AuraVerbMode.SHIMMER -> VerbShimmer
                        AuraVerbMode.NOIR_DARK -> VerbNoir
                        else -> VerbCyan
                    }
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = chipAccent,
                                selected = selected
                            )
                            .testTag("auraverb_mode_${m.name.lowercase()}")
                            .appleBouncyClick { ctx.onParamChange(AuraVerbParams.MODE, m.index.toFloat()) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) chipAccent else StudioTextMuted.copy(alpha = 0.3f))
                            )
                            Text(
                                text = m.label,
                                color = if (selected) Color.White else StudioTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Text(
                text = if (freeze) "❄ Заморозка активна — хвост реверберации удерживается в бесконечном дроне" else mode.desc,
                color = if (freeze) VerbIce else StudioTextSecondary,
                fontSize = 11.sp
            )
        }

        // ==================== CENTER VISUALIZER: DECAY CURVE + FREQUENCY WINDOW ====================
        AuraVerbDecayVisualizer(
            mode = mode,
            mix = mix,
            decaySec = decay,
            preDelayMs = preDelay,
            roomSize = size,
            lowCutNorm = lowCut,
            highCutNorm = highCut,
            damping = damping,
            shimmerAmt = shimmerAmt,
            freeze = freeze,
            accent = modeAccent
        )

        // ==================== 2 HERO KNOBS: MIX & DECAY ====================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = modeAccent)
                .padding(vertical = 14.dp, horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioRotaryKnob(
                label = "MIX",
                value = mix,
                valueText = "${(mix * 100f).roundToInt()}%",
                accent = modeAccent,
                diameter = 66.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.MIX, it) }
            )
            StudioRotaryKnob(
                label = "DECAY",
                value = sqrt(((decay - 0.2f) / 19.8f).coerceIn(0f, 1f)),
                valueText = if (freeze) "∞ FREEZE" else AuraVerbParams.formatDecay(decay),
                accent = if (freeze) VerbIce else modeAccent,
                diameter = 66.dp,
                onValueChange = { norm ->
                    ctx.onParamChange(AuraVerbParams.DECAY, 0.2f + norm * norm * 19.8f)
                }
            )
        }

        // ==================== SECONDARY KNOB STRIP ====================
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = modeAccent)
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StudioRotaryKnob(
                label = "PreDelay",
                value = (preDelay / 250f).coerceIn(0f, 1f),
                valueText = "${preDelay.roundToInt()} мс",
                accent = modeAccent,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.PREDELAY, it * 250f) }
            )
            StudioRotaryKnob(
                label = "Size",
                value = ((size - 0.4f) / 1.1f).coerceIn(0f, 1f),
                valueText = "${(size * 100f).roundToInt()}%",
                accent = modeAccent,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.SIZE, 0.4f + it * 1.1f) }
            )
            StudioRotaryKnob(
                label = "Mod",
                value = modDepth,
                valueText = "${(modDepth * 100f).roundToInt()}%",
                accent = VerbIce,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.MOD_DEPTH, it) }
            )
            StudioRotaryKnob(
                label = "Mod Rate",
                value = ((modRate - 0.05f) / 3.95f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%.2f Hz", modRate),
                accent = VerbIce,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.MOD_RATE, 0.05f + it * 3.95f) }
            )
            StudioRotaryKnob(
                label = "Damp",
                value = damping,
                valueText = "${(damping * 100f).roundToInt()}%",
                accent = VerbNoir,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.DAMPING, it) }
            )
            StudioRotaryKnob(
                label = "LowCut",
                value = lowCut,
                valueText = AuraVerbParams.formatFreqHz(AuraVerbParams.lowCutNormToHz(lowCut)),
                accent = modeAccent,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.LOW_CUT, it) }
            )
            StudioRotaryKnob(
                label = "HighCut",
                value = highCut,
                valueText = AuraVerbParams.formatFreqHz(AuraVerbParams.highCutNormToHz(highCut)),
                accent = modeAccent,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.HIGH_CUT, it) }
            )
            StudioRotaryKnob(
                label = "Shimmer",
                value = shimmerAmt,
                valueText = "${(shimmerAmt * 100f).roundToInt()}%",
                accent = if (mode == AuraVerbMode.SHIMMER) VerbShimmer else StudioTextMuted,
                diameter = 46.dp,
                onValueChange = { ctx.onParamChange(AuraVerbParams.SHIMMER_AMT, it) }
            )
        }
    }

    // ==================== LIQUID GLASS PRESET BROWSER (12 PRESETS) ====================
    if (showPresetBrowser) {
        StudioGlassAlertDialog(
            onDismissRequest = { showPresetBrowser = false },
            accentRim = modeAccent,
            maxWidth = 500.dp,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Пресеты AuraVerb (12)", color = StudioTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Plate · Hall · Room · Noir Dark · Shimmer", color = StudioTextSecondary, fontSize = 11.sp)
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(AuraVerbPresets.allPresets, key = { _, pr -> pr.id }) { _, pr ->
                        val selected = pr.id == ctx.presetId || pr.name == ctx.presetId
                        val prMode = AuraVerbMode.fromParam(pr.params[AuraVerbParams.MODE] ?: 1f)
                        val prDecay = pr.params[AuraVerbParams.DECAY] ?: 2.8f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassCard(
                                    cornerRadius = 12.dp,
                                    accent = if (selected) modeAccent else Color.White,
                                    highlighted = selected
                                )
                                .appleBouncyClick {
                                    ctx.onSelectPreset(pr)
                                    showPresetBrowser = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = pr.name,
                                    color = if (selected) modeAccent else StudioTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${prMode.badge} · ${AuraVerbParams.formatDecay(prDecay)}",
                                    color = modeAccent.copy(alpha = 0.85f),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(modeAccent.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = "Выбран", tint = modeAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = modeAccent, selected = true)
                        .appleBouncyClick { showPresetBrowser = false }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Закрыть", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

/**
 * Live Valhalla-style decay envelope & frequency window canvas (`PreDelay` → `Decay` + `LowCut/HighCut` band).
 */
@Composable
private fun AuraVerbDecayVisualizer(
    mode: AuraVerbMode,
    mix: Float,
    decaySec: Float,
    preDelayMs: Float,
    roomSize: Float,
    lowCutNorm: Float,
    highCutNorm: Float,
    damping: Float,
    shimmerAmt: Float,
    freeze: Boolean,
    accent: Color
) {
    var animTick by remember { mutableIntStateOf(0) }
    var liveTail by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            liveTail = AuraVerbMeterBus.tailLevel
            animTick++
            delay(36L)
        }
    }

    val lowHz = AuraVerbParams.lowCutNormToHz(lowCutNorm)
    val highHz = AuraVerbParams.highCutNormToHz(highCutNorm)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(142.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    if (freeze) listOf(Color(0xFF0A1926), Color(0xFF0B111C))
                    else listOf(Color(0xFF0A1018), Color(0xFF10141F))
                )
            )
            .border(
                width = if (freeze) 1.5.dp else 1.dp,
                color = accent.copy(alpha = if (freeze) 0.72f else 0.34f),
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 14.dp)) {
            val phase = animTick * 0.11f
            val w = size.width
            val h = size.height
            val baseLine = h * 0.92f
            val grid = Color.White.copy(alpha = 0.06f)

            for (i in 1..5) {
                drawLine(grid, Offset(w * i / 6f, 0f), Offset(w * i / 6f, baseLine), 1f)
            }
            drawLine(accent.copy(alpha = 0.18f), Offset(0f, baseLine), Offset(w, baseLine), 1f)

            // Shaded frequency passband window (LowCut .. HighCut) across bottom ribbon
            val lcX = (lowCutNorm * 0.36f) * w
            val hcX = (0.42f + highCutNorm * 0.58f) * w
            drawRect(
                color = Color.Black.copy(alpha = 0.34f),
                topLeft = Offset(0f, 0f),
                size = androidx.compose.ui.geometry.Size(lcX, baseLine)
            )
            drawRect(
                color = Color.Black.copy(alpha = 0.34f),
                topLeft = Offset(hcX, 0f),
                size = androidx.compose.ui.geometry.Size((w - hcX).coerceAtLeast(0f), baseLine)
            )

            // PreDelay gap marker
            val preFrac = (preDelayMs / 250f).coerceIn(0f, 1f) * 0.22f
            val startX = preFrac * w
            if (startX > 3f) {
                drawLine(
                    color = accent.copy(alpha = 0.45f),
                    start = Offset(startX, h * 0.15f),
                    end = Offset(startX, baseLine),
                    strokeWidth = 1.3f
                )
            }

            // Exponential Reverb Decay Curve + Live Pulse + Damping secondary high-freq curve
            val curvePath = Path()
            val fillPath = Path()
            val hfPath = Path()
            val steps = 88
            val decayNorm = ((decaySec / 20f).pow(0.55f)).coerceIn(0.14f, 1f)
            val tailSpan = (w - startX) * (0.28f + decayNorm * 0.72f)
            val pulseBoost = (1f + liveTail * 0.25f).coerceAtMost(1.22f)
            val maxHeight = (h * (0.34f + mix * 0.46f) * pulseBoost).coerceAtMost(h * 0.80f)

            curvePath.moveTo(startX, baseLine)
            fillPath.moveTo(startX, baseLine)
            hfPath.moveTo(startX, baseLine)

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val x = startX + u * tailSpan
                val env = if (freeze) {
                    val shimmerWave = 0.92f + 0.06f * sin(u * 10f - phase)
                    (1f - exp(-u * 18f)) * shimmerWave
                } else {
                    val attack = (1f - exp(-u * (16f / roomSize.coerceIn(0.5f, 1.5f))))
                    val decayExp = exp(-u * (4.4f - decayNorm * 1.4f))
                    attack * decayExp
                }
                val y = baseLine - env * maxHeight
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)

                // Faster high-frequency damped decay contour
                val hfDecay = if (freeze) env * 0.85f else env * exp(-u * (1.2f + damping * 4.2f))
                val yHf = baseLine - hfDecay * maxHeight * 0.88f
                hfPath.lineTo(x, yHf)
            }
            fillPath.lineTo(startX + tailSpan, baseLine)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (freeze) 0.42f else 0.30f), accent.copy(alpha = 0.03f))
                )
            )
            // High-frequency damped shadow curve
            drawPath(
                path = hfPath,
                color = VerbIce.copy(alpha = 0.35f),
                style = Stroke(width = 1.4f, cap = StrokeCap.Round)
            )
            // Main decay glow
            drawPath(
                path = curvePath,
                color = accent.copy(alpha = 0.30f),
                style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = curvePath,
                color = accent,
                style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Shimmer floating octave sparkles
            if (mode == AuraVerbMode.SHIMMER && shimmerAmt > 0.04f) {
                for (k in 0..8) {
                    val sx = startX + ((k * 0.11f + (phase * 0.03f)) % 0.92f) * tailSpan
                    val sy = h * 0.16f + ((k * 19) % 45) * 0.01f * h + sin(phase + k) * 5f
                    drawCircle(
                        color = VerbShimmer.copy(alpha = (0.35f + shimmerAmt * 0.55f).coerceIn(0f, 0.95f)),
                        radius = 2.5f + shimmerAmt * 2.5f,
                        center = Offset(sx, sy)
                    )
                }
            }
        }

        // Top HUD readouts
        Text(
            text = "${mode.badge}  ·  Pre ${preDelayMs.roundToInt()} мс → ${if (freeze) "∞" else AuraVerbParams.formatDecay(decaySec)}",
            color = StudioTextPrimary.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 12.dp, vertical = 7.dp)
        )
        Text(
            text = "${AuraVerbParams.formatFreqHz(lowHz)} – ${AuraVerbParams.formatFreqHz(highHz)}",
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
