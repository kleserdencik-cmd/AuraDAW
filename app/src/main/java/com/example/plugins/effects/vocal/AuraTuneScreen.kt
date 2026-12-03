package com.example.plugins.effects.vocal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleCategory
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.MonoReadoutLarge
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioPlayGreen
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

private val TunePink = Color(0xFFEC4899)
private val TuneRoseGlow = Color(0xFFF472B6)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraTuneScreen(ctx: PluginUiContext) {
    val defaults = remember { AuraTuneParams.defaultParams() }
    fun p(key: String): Float = ctx.params[key] ?: defaults[key] ?: 0f

    val retuneSpeed = p(AuraTuneParams.RETUNE_SPEED).coerceIn(0f, 150f)
    val correction = p(AuraTuneParams.CORRECTION).coerceIn(0f, 1f)
    val humanize = p(AuraTuneParams.HUMANIZE).coerceIn(0f, 1f)
    val transpose = p(AuraTuneParams.TRANSPOSE).coerceIn(-12f, 12f)
    val formant = p(AuraTuneParams.FORMANT).coerceIn(-1f, 1f)
    val mix = p(AuraTuneParams.MIX).coerceIn(0f, 1f)
    val manualRoot = p(AuraTuneParams.SCALE_ROOT).roundToInt().coerceIn(0, 11)
    val manualScaleIdx = p(AuraTuneParams.SCALE_INDEX).roundToInt().coerceIn(0, VocalScaleSnapper.ALL_SCALE_OPTIONS.lastIndex)
    val syncProjectScale = p(AuraTuneParams.SYNC_PROJECT_SCALE) >= 0.5f

    val effectiveRoot = if (syncProjectScale) AuraTuneProjectScaleBus.currentRoot() else manualRoot
    val effectiveScale = if (syncProjectScale) {
        ScaleCatalog.findById(AuraTuneProjectScaleBus.currentScaleId())
    } else {
        VocalScaleSnapper.scaleForIndex(manualScaleIdx)
    }

    var showScaleDialog by remember { mutableStateOf(false) }

    // Live telemetry polled from lock-free AuraTuneMeterBus at ~30 fps
    var liveVoiced by remember { mutableStateOf(false) }
    var liveConsonant by remember { mutableStateOf(false) }
    var liveInputMidi by remember { mutableFloatStateOf(69f) }
    var liveTargetMidi by remember { mutableFloatStateOf(69f) }
    var liveCentsErr by remember { mutableFloatStateOf(0f) }
    var liveAppliedCents by remember { mutableFloatStateOf(0f) }
    var liveHz by remember { mutableFloatStateOf(0f) }
    var liveTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            liveVoiced = AuraTuneMeterBus.isVoiced
            liveConsonant = AuraTuneMeterBus.isConsonantBypass
            liveInputMidi = AuraTuneMeterBus.inputMidiFloat
            liveTargetMidi = AuraTuneMeterBus.targetMidiFloat
            liveCentsErr = AuraTuneMeterBus.centsError
            liveAppliedCents = AuraTuneMeterBus.appliedCents
            liveHz = AuraTuneMeterBus.inputHz
            liveTick++
            delay(33L)
        }
    }

    val detectedNoteText = if (liveVoiced) {
        VocalScaleSnapper.formatNoteName(liveTargetMidi.roundToInt())
    } else {
        "—"
    }
    val remainingCents = (liveCentsErr + liveAppliedCents).roundToInt()
    val errInt = liveCentsErr.roundToInt()
    val centsReadout = if (liveVoiced) {
        val signIn = if (errInt > 0) "+" else ""
        val signOut = if (remainingCents > 0) "+" else ""
        "$signIn$errInt ct → $signOut$remainingCents ct"
    } else if (liveConsonant) {
        "Согласный звук (байпас)"
    } else {
        "Ожидание вокала..."
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_tune_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Mode Header + Prominent "Редактор нот (Melodyne)" Entry Button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = TunePink, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = true, accent = TunePink)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = TunePink, modifier = Modifier.size(14.dp))
                    Text("Live Auto-Tune", color = TunePink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                // Launch Mode 2: Lite-Melodyne Pitch Editor
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = true, accent = StudioSoloAmber)
                        .appleBouncyClick {
                            ctx.onOpenVocalPitchEditor?.invoke(ctx.trackId ?: -1L)
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                        .testTag("aura_tune_open_melodyne_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = "Открыть редактор нот вокала", tint = StudioSoloAmber, modifier = Modifier.size(15.dp))
                    Text(
                        text = "Редактор нот (Melodyne)",
                        color = StudioSoloAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Preset chips
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AuraTunePresets.allPresets.forEach { preset ->
                    val selected = ctx.presetId == preset.name || ctx.presetId == preset.id
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = selected, accent = TunePink)
                            .appleBouncyClick { ctx.onSelectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = preset.name,
                            color = if (selected) TunePink else StudioTextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 2. Large Live Pitch Tuner & Scrolling Correction Curve
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = TunePink)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        (if (liveVoiced) TunePink else StudioTextMuted).copy(alpha = 0.28f),
                                        Color(0xDD080B14)
                                    )
                                )
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (liveVoiced) TunePink else Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = detectedNoteText,
                            style = MonoReadoutLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (liveVoiced) Color.White else StudioTextMuted
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = centsReadout,
                            style = MonoReadoutSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = when {
                                liveVoiced && abs(remainingCents) <= 8 -> StudioPlayGreen
                                liveVoiced -> TuneRoseGlow
                                liveConsonant -> StudioCyan
                                else -> StudioTextSecondary
                            }
                        )
                        Text(
                            text = if (liveVoiced && liveHz > 60f) {
                                String.format(Locale.US, "%.1f Гц • Лад: %s %s", liveHz, ScaleCatalog.rootName(effectiveRoot), effectiveScale.shortLabel)
                            } else {
                                "Лад: ${ScaleCatalog.rootName(effectiveRoot)} ${effectiveScale.name}"
                            },
                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                            color = StudioTextSecondary
                        )
                    }
                }

                // Live status indicator pill
                val statusColor = when {
                    liveVoiced -> StudioPlayGreen
                    liveConsonant -> StudioCyan
                    else -> StudioTextMuted
                }
                val statusLabel = when {
                    liveVoiced -> "ВОКАЛ"
                    liveConsonant -> "СОГЛАСН."
                    else -> "ТИШИНА"
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                    Text(statusLabel, style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = statusColor)
                }
            }

            // Live Cents Deviation Bar + Scrolling Correction Graph Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(118.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xD0060A14))
                    .border(1.dp, TunePink.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val unusedTick = liveTick
                    val w = size.width
                    val h = size.height
                    val meterH = 26.dp.toPx()
                    val graphTop = meterH + 6.dp.toPx()
                    val graphH = (h - graphTop - 6.dp.toPx()).coerceAtLeast(24f)
                    val graphMidY = graphTop + graphH * 0.5f

                    // Top cents bar (-50..0..+50 ct)
                    val barY = 12.dp.toPx()
                    val barPad = 14.dp.toPx()
                    val barW = (w - barPad * 2f).coerceAtLeast(20f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.08f),
                        topLeft = Offset(barPad, barY - 3.dp.toPx()),
                        size = Size(barW, 6.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    // Center zero-cent tick
                    val cx = barPad + barW * 0.5f
                    drawLine(
                        color = StudioPlayGreen.copy(alpha = 0.75f),
                        start = Offset(cx, barY - 7.dp.toPx()),
                        end = Offset(cx, barY + 7.dp.toPx()),
                        strokeWidth = 1.6.dp.toPx()
                    )
                    if (liveVoiced) {
                        val rawNorm = (liveCentsErr / 50f).coerceIn(-1f, 1f)
                        val corrNorm = ((liveCentsErr + liveAppliedCents) / 50f).coerceIn(-1f, 1f)
                        val rawX = cx + rawNorm * (barW * 0.48f)
                        val corrX = cx + corrNorm * (barW * 0.48f)
                        // Pull vector line from raw pitch to corrected pitch
                        drawLine(
                            color = TunePink.copy(alpha = 0.75f),
                            start = Offset(rawX, barY),
                            end = Offset(corrX, barY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(color = StudioSoloAmber, radius = 4.dp.toPx(), center = Offset(rawX, barY))
                        drawCircle(color = StudioPlayGreen, radius = 5.5.dp.toPx(), center = Offset(corrX, barY))
                    }

                    // Divider & center zero line for scrolling pitch history
                    drawLine(
                        color = Color.White.copy(alpha = 0.14f),
                        start = Offset(0f, graphMidY),
                        end = Offset(w, graphMidY),
                        strokeWidth = 1.dp.toPx()
                    )

                    // Scrolling 64-point raw vs corrected pitch curve
                    val n = AuraTuneMeterBus.HISTORY_SIZE
                    val wIdx = AuraTuneMeterBus.historyWriteIdx
                    val errHist = AuraTuneMeterBus.errorHistory
                    val corrHist = AuraTuneMeterBus.correctedHistory

                    val errPath = Path()
                    val corrPath = Path()
                    for (k in 0 until n) {
                        val idx = (wIdx + k) and (n - 1)
                        val x = (k.toFloat() / (n - 1).coerceAtLeast(1)) * w
                        val yErr = graphMidY - (errHist[idx] / 60f).coerceIn(-1f, 1f) * (graphH * 0.44f)
                        val yCorr = graphMidY - (corrHist[idx] / 60f).coerceIn(-1f, 1f) * (graphH * 0.44f)
                        if (k == 0) {
                            errPath.moveTo(x, yErr)
                            corrPath.moveTo(x, yCorr)
                        } else {
                            errPath.lineTo(x, yErr)
                            corrPath.lineTo(x, yCorr)
                        }
                    }

                    drawPath(
                        path = errPath,
                        color = StudioSoloAmber.copy(alpha = 0.55f),
                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = corrPath,
                        color = if (unusedTick >= 0) TunePink else StudioCyan,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // 3. Key & 24-Scale Selector (with Sync to Project Scale toggle)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = TunePink)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = TunePink, modifier = Modifier.size(15.dp))
                    Text("ТОНАЛЬНОСТЬ И ЛАД", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = TunePink)
                }

                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = syncProjectScale, accent = StudioCyan)
                        .appleBouncyClick {
                            ctx.onParamChange(AuraTuneParams.SYNC_PROJECT_SCALE, if (syncProjectScale) 0f else 1f)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("aura_tune_sync_project_scale_btn")
                ) {
                    Text(
                        text = if (syncProjectScale) "✓ Синхр. с ладом проекта" else "Синхр. с ладом проекта",
                        color = if (syncProjectScale) StudioCyan else StudioTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Root picker (C..B) + Scale picker button
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ScaleCatalog.NOTE_NAMES.forEachIndexed { idx, noteName ->
                    val isSel = effectiveRoot == idx
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = isSel, accent = TunePink)
                            .appleBouncyClick {
                                if (syncProjectScale) ctx.onParamChange(AuraTuneParams.SYNC_PROJECT_SCALE, 0f)
                                ctx.onParamChange(AuraTuneParams.SCALE_ROOT, idx.toFloat())
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = noteName,
                            color = if (isSel) TunePink else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassCapsule(selected = true, accent = TunePink)
                    .appleBouncyClick { showScaleDialog = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("aura_tune_scale_picker_btn"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Лад: ${ScaleCatalog.rootName(effectiveRoot)} ${effectiveScale.name}",
                    color = StudioTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text("24 лада ▾", color = TunePink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 4. Primary Tuning Knobs Grid (6 StudioRotaryKnobs)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = TunePink)
                .padding(vertical = 14.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val retuneSpec = AuraTuneParams.parameterSpecs[0]
            val corrSpec = AuraTuneParams.parameterSpecs[1]
            val humSpec = AuraTuneParams.parameterSpecs[2]
            val transSpec = AuraTuneParams.parameterSpecs[3]
            val formSpec = AuraTuneParams.parameterSpecs[4]
            val mixSpec = AuraTuneParams.parameterSpecs[5]

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "RETUNE SPEED",
                    value = retuneSpec.normalize(retuneSpeed),
                    valueText = retuneSpec.formatValue(retuneSpeed),
                    accent = TunePink,
                    diameter = 78.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.RETUNE_SPEED, retuneSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "КОРРЕКЦИЯ",
                    value = corrSpec.normalize(correction),
                    valueText = corrSpec.formatValue(correction),
                    accent = StudioPlayGreen,
                    diameter = 84.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.CORRECTION, corrSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "HUMANIZE",
                    value = humSpec.normalize(humanize),
                    valueText = humSpec.formatValue(humanize),
                    accent = StudioCyan,
                    diameter = 78.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.HUMANIZE, humSpec.denormalize(it)) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "ФОРМАНТА",
                    value = formSpec.normalize(formant),
                    valueText = formSpec.formatValue(formant),
                    accent = StudioSoloAmber,
                    diameter = 72.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.FORMANT, formSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "ТРАНСПОЗ.",
                    value = transSpec.normalize(transpose),
                    valueText = transSpec.formatValue(transpose),
                    accent = TuneRoseGlow,
                    diameter = 72.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.TRANSPOSE, transSpec.denormalize(it).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "MIX",
                    value = mixSpec.normalize(mix),
                    valueText = mixSpec.formatValue(mix),
                    accent = StudioTextPrimary,
                    diameter = 72.dp,
                    onValueChange = { ctx.onParamChange(AuraTuneParams.MIX, mixSpec.denormalize(it)) }
                )
            }
        }
    }

    if (showScaleDialog) {
        StudioGlassAlertDialog(
            onDismissRequest = { showScaleDialog = false },
            accentRim = TunePink,
            title = {
                Text("Выбор лада (ScaleCatalog • 24 лада)", color = StudioTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Chromatic
                    val isChrom = effectiveScale.id == ScaleCatalog.CHROMATIC.id
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassCapsule(selected = isChrom, accent = TunePink)
                            .appleBouncyClick {
                                ctx.onParamChange(AuraTuneParams.SYNC_PROJECT_SCALE, 0f)
                                ctx.onParamChange(AuraTuneParams.SCALE_INDEX, 0f)
                                showScaleDialog = false
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(ScaleCatalog.CHROMATIC.name, color = if (isChrom) TunePink else StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    ScaleCategory.entries.forEach { cat ->
                        Text(cat.titleRu.uppercase(), style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = TunePink)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ScaleCatalog.scalesByCategory(cat).forEach { sc ->
                                val isSel = effectiveScale.id == sc.id
                                Box(
                                    modifier = Modifier
                                        .liquidGlassCapsule(selected = isSel, accent = TunePink)
                                        .appleBouncyClick {
                                            ctx.onParamChange(AuraTuneParams.SYNC_PROJECT_SCALE, 0f)
                                            ctx.onParamChange(
                                                AuraTuneParams.SCALE_INDEX,
                                                VocalScaleSnapper.indexForScaleId(sc.id).toFloat()
                                            )
                                            showScaleDialog = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(sc.name, color = if (isSel) TunePink else StudioTextPrimary, fontSize = 11.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = true, accent = TunePink)
                        .appleBouncyClick { showScaleDialog = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Закрыть", color = TunePink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
