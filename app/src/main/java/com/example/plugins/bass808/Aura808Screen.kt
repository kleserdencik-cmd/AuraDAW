package com.example.plugins.bass808

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlin.math.roundToInt

/**
 * Flagship Liquid Glass editor for **Aura808** (`aura_808`):
 * Monophonic SubLab XL / Kick 3 style 808 & Kick Designer with 20 Phonk, Electro, and Blown Out presets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Aura808Screen(ctx: PluginUiContext) {
    val params = ctx.params
    val trackId = ctx.trackId
    val defaults = remember { Aura808Params.defaultParams() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showPresetBrowser by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<Aura808PresetCategory?>(null) }
    val mutateUndoStack = remember(trackId) { mutableStateListOf<Map<String, Float>>() }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    fun applyBatch(next: Map<String, Float>) {
        val batchCb = ctx.onBatchParamsChange
        if (batchCb != null) {
            batchCb(next)
        } else {
            next.forEach { (k, v) -> ctx.onParamChange(k, v) }
        }
    }

    val activePresetIndex = remember(ctx.presetId) {
        Aura808Presets.allPresets.indexOfFirst { it.id == ctx.presetId }
    }
    val activeEntry = remember(ctx.presetId) {
        Aura808Presets.entryOf(ctx.presetId)
    }
    val activePresetName = activeEntry?.preset?.name ?: "Memphis Drift 808"
    val activeCategoryColor = activeEntry?.let { Color(it.category.accentHex) } ?: Bass808Crimson

    val subWave = Aura808Wave.fromParam(p(Aura808Params.SUB_WAVE))
    val clickType = Aura808ClickType.fromParam(p(Aura808Params.CLICK_TYPE))
    val xSubMode = Aura808XSubMode.fromParam(p(Aura808Params.XSUB_MODE))
    val driveMode = Aura808DriveMode.fromParam(p(Aura808Params.DRIVE_MODE))
    val legatoSlide = p(Aura808Params.LEGATO_SLIDE) >= 0.5f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura808_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP CONTROL BAR (PRESETS / MUTATE / AUDITION PADS) ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = Bass808Crimson, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Preset Stepper + Mutate + Undo
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = Bass808Crimson)
                            .testTag("aura808_prev_preset")
                            .appleBouncyClick {
                                val list = Aura808Presets.allPresets
                                val nextIdx = if (activePresetIndex <= 0) list.lastIndex else activePresetIndex - 1
                                ctx.onSelectPreset(list[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronLeft,
                            contentDescription = "Предыдущий пресет Aura808",
                            tint = Bass808GlowRose,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = activeCategoryColor,
                                selected = true
                            )
                            .testTag("aura808_preset_browser_btn")
                            .appleBouncyClick { showPresetBrowser = true }
                            .padding(horizontal = 12.dp),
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
                                    .background(activeCategoryColor)
                            )
                            Text(
                                text = activePresetName,
                                color = StudioTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (activePresetIndex >= 0) "${activePresetIndex + 1}/20" else "20",
                                color = activeCategoryColor.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = Bass808Crimson)
                            .testTag("aura808_next_preset")
                            .appleBouncyClick {
                                val list = Aura808Presets.allPresets
                                val nextIdx = if (activePresetIndex < 0) 0 else (activePresetIndex + 1) % list.size
                                ctx.onSelectPreset(list[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = "Следующий пресет Aura808",
                            tint = Bass808GlowRose,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Mutate button
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .liquidGlassCapsule(
                            shape = RoundedCornerShape(12.dp),
                            accent = Bass808Ember,
                            selected = true
                        )
                        .testTag("aura808_mutate_btn")
                        .appleBouncyClick {
                            mutateUndoStack.add(LinkedHashMap(params))
                            if (mutateUndoStack.size > 16) mutateUndoStack.removeAt(0)
                            applyBatch(Aura808Presets.mutateParams(params))
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Default.Casino,
                            contentDescription = "Случайная вариация 808",
                            tint = Bass808Ember,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Mutate",
                            color = StudioTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (mutateUndoStack.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = Bass808GlowRose)
                            .testTag("aura808_mutate_undo_btn")
                            .appleBouncyClick {
                                val prev = mutateUndoStack.removeAt(mutateUndoStack.lastIndex)
                                applyBatch(prev)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Отменить Mutate",
                            tint = Bass808GlowRose,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Row 2: Instant Sub/808/Kick Audition Trigger Pads (C1, F1, C2)
            if (trackId != null && ctx.onAuditionNote != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Bass808AuditionPad(
                        label = "C1 • SUB",
                        accent = Bass808Crimson,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aura808_audition_c1"),
                        onClick = { ctx.onAuditionNote.invoke(trackId, 24) }
                    )
                    Bass808AuditionPad(
                        label = "F1 • 808",
                        accent = Bass808Ember,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aura808_audition_f1"),
                        onClick = { ctx.onAuditionNote.invoke(trackId, 29) }
                    )
                    Bass808AuditionPad(
                        label = "C2 • KICK",
                        accent = Bass808ElectroCyan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aura808_audition_c2"),
                        onClick = { ctx.onAuditionNote.invoke(trackId, 36) }
                    )
                }
            }

            // Hero Live Oscilloscope + Pitch & Amp Envelope Visualizer
            Aura808HeroVisualizer(
                wave = subWave,
                driveMode = driveMode,
                drive = p(Aura808Params.DRIVE),
                pitchAmount = p(Aura808Params.PITCH_AMOUNT),
                pitchDecayMs = p(Aura808Params.PITCH_DECAY_MS),
                pitchCurve = p(Aura808Params.PITCH_CURVE),
                ampAttackMs = p(Aura808Params.AMP_ATTACK_MS),
                ampHoldMs = p(Aura808Params.AMP_HOLD_MS),
                ampDecayMs = p(Aura808Params.AMP_DECAY_MS),
                ampSustain = p(Aura808Params.AMP_SUSTAIN),
                clipperSlam = p(Aura808Params.CLIPPER_CEILING)
            )
        }

        // ==================== 3-SECTION NAVIGATION TABS ====================
        LiquidSlidingPillRow(
            options = listOf("SUB & PITCH", "CLICK & X-SUB", "DRIVE & MIX"),
            selectedIndex = selectedTab,
            onSelect = { idx, _ -> selectedTab = idx },
            accent = Bass808Crimson,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("aura808_tabs")
        ) { _, label, active ->
            Text(
                text = label,
                color = if (active) Bass808GlowRose else StudioTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // ==================== TAB CONTENT ====================
        when (selectedTab) {
            0 -> SubAndPitchTab(
                wave = subWave,
                legatoSlide = legatoSlide,
                p = ::p,
                onParamChange = ctx.onParamChange
            )
            1 -> ClickAndXSubTab(
                clickType = clickType,
                xSubMode = xSubMode,
                p = ::p,
                onParamChange = ctx.onParamChange
            )
            else -> DriveAndMixTab(
                driveMode = driveMode,
                p = ::p,
                onParamChange = ctx.onParamChange
            )
        }
    }

    // ==================== CATEGORIZED 20-PRESET BROWSER DIALOG ====================
    if (showPresetBrowser) {
        Aura808PresetBrowserDialog(
            activePresetId = ctx.presetId,
            selectedCategory = selectedCategory,
            onSelectCategory = { selectedCategory = it },
            onSelectPreset = { entry ->
                ctx.onSelectPreset(entry.preset)
                showPresetBrowser = false
            },
            onDismiss = { showPresetBrowser = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubAndPitchTab(
    wave: Aura808Wave,
    legatoSlide: Boolean,
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Sub Oscillator & Tuning Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808Crimson)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SUB OSCILLATOR (PHASE-0 LOCKED)",
                    color = Bass808GlowRose,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
                Bass808PillToggle(
                    label = if (legatoSlide) "LEGATO SLIDE ON" else "RETRIGGER",
                    selected = legatoSlide,
                    accent = Bass808Ember,
                    modifier = Modifier.testTag("aura808_legato_toggle"),
                    onClick = { onParamChange(Aura808Params.LEGATO_SLIDE, if (legatoSlide) 0f else 1f) }
                )
            }

            // 4 Sub Waveform Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Aura808Wave.entries.forEach { w ->
                    Bass808PillToggle(
                        label = w.label,
                        selected = w == wave,
                        accent = Bass808Crimson,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aura808_wave_${w.name.lowercase()}"),
                        onClick = { onParamChange(Aura808Params.SUB_WAVE, w.ordinal.toFloat()) }
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val oct = p(Aura808Params.SUB_OCTAVE).roundToInt().coerceIn(-2, 1)
                StudioRotaryKnob(
                    label = "Octave",
                    value = ((oct + 2) / 3f).coerceIn(0f, 1f),
                    valueText = if (oct > 0) "+$oct" else "$oct",
                    accent = Bass808Crimson,
                    diameter = 48.dp,
                    onValueChange = {
                        val snapped = (-2f + it * 3f).roundToInt().coerceIn(-2, 1).toFloat()
                        onParamChange(Aura808Params.SUB_OCTAVE, snapped)
                    }
                )
                val fine = p(Aura808Params.SUB_FINE_CENTS)
                StudioRotaryKnob(
                    label = "Fine",
                    value = ((fine + 50f) / 100f).coerceIn(0f, 1f),
                    valueText = if (fine.roundToInt() > 0) "+${fine.roundToInt()}c" else "${fine.roundToInt()}c",
                    accent = Bass808GlowRose,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.SUB_FINE_CENTS, -50f + it * 100f) }
                )
                val subLvl = p(Aura808Params.SUB_LEVEL)
                StudioRotaryKnob(
                    label = "Sub Level",
                    value = subLvl.coerceIn(0f, 1f),
                    valueText = "${(subLvl * 100f).roundToInt()}%",
                    accent = Bass808Crimson,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.SUB_LEVEL, it) }
                )
                val glide = p(Aura808Params.GLIDE_MS)
                StudioRotaryKnob(
                    label = "Glide",
                    value = (glide / 400f).coerceIn(0f, 1f),
                    valueText = if (glide < 1f) "OFF" else "${glide.roundToInt()} ms",
                    accent = Bass808Ember,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.GLIDE_MS, it * 400f) }
                )
            }
        }

        // Pitch Envelope (Kick Punch) Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808Ember)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "PITCH ENVELOPE (KICK PUNCH)",
                color = Bass808Ember,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val pAmt = p(Aura808Params.PITCH_AMOUNT)
                StudioRotaryKnob(
                    label = "Punch Amt",
                    value = (pAmt / 48f).coerceIn(0f, 1f),
                    valueText = "+${pAmt.roundToInt()} st",
                    accent = Bass808Ember,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(Aura808Params.PITCH_AMOUNT, it * 48f) }
                )
                val pDec = p(Aura808Params.PITCH_DECAY_MS)
                StudioRotaryKnob(
                    label = "Pitch Decay",
                    value = ((pDec - 5f) / 245f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(pDec),
                    accent = Bass808Ember,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(Aura808Params.PITCH_DECAY_MS, 5f + it * 245f) }
                )
                val pCurve = p(Aura808Params.PITCH_CURVE)
                StudioRotaryKnob(
                    label = "Curve",
                    value = pCurve.coerceIn(0f, 1f),
                    valueText = "${(pCurve * 100f).roundToInt()}%",
                    accent = Bass808Crimson,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(Aura808Params.PITCH_CURVE, it) }
                )
            }
        }

        // Amp AHDSR Envelope Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808GlowRose)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "AMP ENVELOPE (AHDSR)",
                color = Bass808GlowRose,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val atk = p(Aura808Params.AMP_ATTACK_MS)
                StudioRotaryKnob(
                    label = "Attack",
                    value = ((atk - 0.5f) / 29.5f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(atk),
                    accent = Bass808GlowRose,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(Aura808Params.AMP_ATTACK_MS, 0.5f + it * 29.5f) }
                )
                val hold = p(Aura808Params.AMP_HOLD_MS)
                StudioRotaryKnob(
                    label = "Hold",
                    value = (hold / 500f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(hold),
                    accent = Bass808GlowRose,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(Aura808Params.AMP_HOLD_MS, it * 500f) }
                )
                val dec = p(Aura808Params.AMP_DECAY_MS)
                StudioRotaryKnob(
                    label = "Decay",
                    value = ((dec - 40f) / 3960f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(dec),
                    accent = Bass808Crimson,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(Aura808Params.AMP_DECAY_MS, 40f + it * 3960f) }
                )
                val sus = p(Aura808Params.AMP_SUSTAIN)
                StudioRotaryKnob(
                    label = "Sustain",
                    value = sus.coerceIn(0f, 1f),
                    valueText = "${(sus * 100f).roundToInt()}%",
                    accent = Bass808Ember,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(Aura808Params.AMP_SUSTAIN, it) }
                )
                val rel = p(Aura808Params.AMP_RELEASE_MS)
                StudioRotaryKnob(
                    label = "Release",
                    value = ((rel - 5f) / 1195f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(rel),
                    accent = Bass808GlowRose,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(Aura808Params.AMP_RELEASE_MS, 5f + it * 1195f) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClickAndXSubTab(
    clickType: Aura808ClickType,
    xSubMode: Aura808XSubMode,
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Click / Top Transient Layer Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808ElectroCyan)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "CLICK & TRANSIENT LAYER (KICK ATTACK)",
                color = Bass808ElectroCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Aura808ClickType.entries.forEach { ct ->
                    Bass808PillToggle(
                        label = ct.label,
                        selected = ct == clickType,
                        accent = Bass808ElectroCyan,
                        modifier = Modifier.testTag("aura808_click_${ct.name.lowercase()}"),
                        onClick = { onParamChange(Aura808Params.CLICK_TYPE, ct.ordinal.toFloat()) }
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val cLvl = p(Aura808Params.CLICK_LEVEL)
                StudioRotaryKnob(
                    label = "Level",
                    value = cLvl.coerceIn(0f, 1f),
                    valueText = "${(cLvl * 100f).roundToInt()}%",
                    accent = Bass808ElectroCyan,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.CLICK_LEVEL, it) }
                )
                val cDec = p(Aura808Params.CLICK_DECAY_MS)
                StudioRotaryKnob(
                    label = "Decay",
                    value = ((cDec - 2f) / 78f).coerceIn(0f, 1f),
                    valueText = Aura808Params.formatMs(cDec),
                    accent = Bass808ElectroCyan,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.CLICK_DECAY_MS, 2f + it * 78f) }
                )
                val cTone = p(Aura808Params.CLICK_TONE)
                StudioRotaryKnob(
                    label = "Tone",
                    value = cTone.coerceIn(0f, 1f),
                    valueText = Aura808Params.formatHz(Aura808Params.clickToneNormToHz(cTone)),
                    accent = Bass808GlowRose,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.CLICK_TONE, it) }
                )
                val cPitch = p(Aura808Params.CLICK_PITCH)
                StudioRotaryKnob(
                    label = "Pitch",
                    value = ((cPitch + 12f) / 36f).coerceIn(0f, 1f),
                    valueText = if (cPitch.roundToInt() > 0) "+${cPitch.roundToInt()} st" else "${cPitch.roundToInt()} st",
                    accent = Bass808Ember,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.CLICK_PITCH, -12f + it * 36f) }
                )
            }
        }

        // X-Sub Psychoacoustic Harmonic Engine Card (SubLab XL style)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808Crimson)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = Bass808Crimson,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "X-SUB PSYCHOACOUSTIC HARMONICS",
                    color = Bass808Crimson,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
            }
            Text(
                text = "Фазово-синхронный саб-октавер и 2-я гармоника для читаемого баса на любых динамиках",
                color = StudioTextSecondary,
                fontSize = 11.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Aura808XSubMode.entries.forEach { m ->
                        Bass808PillToggle(
                            label = m.label,
                            selected = m == xSubMode,
                            accent = Bass808Crimson,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("aura808_xsub_${m.name.lowercase()}"),
                            onClick = { onParamChange(Aura808Params.XSUB_MODE, m.ordinal.toFloat()) }
                        )
                    }
                }

                val xLvl = p(Aura808Params.XSUB_LEVEL)
                StudioRotaryKnob(
                    label = "X-Sub",
                    value = xLvl.coerceIn(0f, 1f),
                    valueText = "${(xLvl * 100f).roundToInt()}%",
                    accent = Bass808Crimson,
                    diameter = 62.dp,
                    onValueChange = { onParamChange(Aura808Params.XSUB_LEVEL, it) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DriveAndMixTab(
    driveMode: Aura808DriveMode,
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 7-Mode Split-Band Distortion Engine
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(
                    cornerRadius = 16.dp,
                    accent = if (driveMode == Aura808DriveMode.BLOWN_OUT) Bass808Ember else Bass808Crimson,
                    highlighted = driveMode == Aura808DriveMode.BLOWN_OUT
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.Bolt,
                    contentDescription = null,
                    tint = Bass808Ember,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "DISTORTION & SATURATION ENGINE",
                    color = Bass808Ember,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Aura808DriveMode.entries.forEach { dm ->
                    val dmAccent = if (dm == Aura808DriveMode.BLOWN_OUT) Bass808Ember else Bass808Crimson
                    Bass808PillToggle(
                        label = dm.label,
                        selected = dm == driveMode,
                        accent = dmAccent,
                        modifier = Modifier.testTag("aura808_drive_${dm.name.lowercase()}"),
                        onClick = { onParamChange(Aura808Params.DRIVE_MODE, dm.ordinal.toFloat()) }
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val drv = p(Aura808Params.DRIVE)
                StudioRotaryKnob(
                    label = "Drive",
                    value = drv.coerceIn(0f, 1f),
                    valueText = "${(drv * 100f).roundToInt()}%",
                    accent = Bass808Ember,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(Aura808Params.DRIVE, it) }
                )
                val dTone = p(Aura808Params.DRIVE_TONE)
                StudioRotaryKnob(
                    label = "Tone",
                    value = dTone.coerceIn(0f, 1f),
                    valueText = Aura808Params.formatHz(Aura808Params.driveToneNormToHz(dTone)),
                    accent = Bass808Crimson,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.DRIVE_TONE, it) }
                )
                val dMix = p(Aura808Params.DRIVE_MIX)
                StudioRotaryKnob(
                    label = "Mix",
                    value = dMix.coerceIn(0f, 1f),
                    valueText = "${(dMix * 100f).roundToInt()}%",
                    accent = Bass808GlowRose,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.DRIVE_MIX, it) }
                )
                val sp = p(Aura808Params.SUB_PROTECT)
                val spHz = Aura808Params.subProtectNormToHz(sp)
                StudioRotaryKnob(
                    label = "Sub Clean",
                    value = sp.coerceIn(0f, 1f),
                    valueText = if (spHz <= 0f) "OFF" else "${spHz.roundToInt()} Hz",
                    accent = Bass808ElectroCyan,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.SUB_PROTECT, it) }
                )
            }
        }

        // Filter, 65Hz Punch EQ & Blown-Out Output Clipper
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = Bass808Crimson)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "FILTER • PUNCH EQ • CLIP SLAM",
                color = Bass808GlowRose,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val cutoff = p(Aura808Params.LPF_CUTOFF)
                StudioRotaryKnob(
                    label = "Cutoff",
                    value = cutoff.coerceIn(0f, 1f),
                    valueText = Aura808Params.formatHz(Aura808Params.lpfNormToHz(cutoff)),
                    accent = Bass808ElectroCyan,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.LPF_CUTOFF, it) }
                )
                val res = p(Aura808Params.LPF_RES)
                StudioRotaryKnob(
                    label = "Res",
                    value = (res / 0.85f).coerceIn(0f, 1f),
                    valueText = "${(res / 0.85f * 100f).roundToInt()}%",
                    accent = Bass808ElectroCyan,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.LPF_RES, it * 0.85f) }
                )
                val punch = p(Aura808Params.PUNCH_EQ)
                StudioRotaryKnob(
                    label = "Punch 65Hz",
                    value = punch.coerceIn(0f, 1f),
                    valueText = "+${String.format(java.util.Locale.US, "%.1f", punch * 6.5f)} dB",
                    accent = Bass808Crimson,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.PUNCH_EQ, it) }
                )
                val clip = p(Aura808Params.CLIPPER_CEILING)
                StudioRotaryKnob(
                    label = "Clip Slam",
                    value = clip.coerceIn(0f, 1f),
                    valueText = "${(clip * 100f).roundToInt()}%",
                    accent = Bass808Ember,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.CLIPPER_CEILING, it) }
                )
                val master = p(Aura808Params.MASTER_GAIN)
                StudioRotaryKnob(
                    label = "Master",
                    value = (master / 1.2f).coerceIn(0f, 1f),
                    valueText = "${(master * 100f).roundToInt()}%",
                    accent = Bass808GlowRose,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(Aura808Params.MASTER_GAIN, it * 1.2f) }
                )
            }
        }
    }
}

@Composable
private fun Bass808AuditionPad(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = accent, selected = true)
            .appleBouncyClick(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = StudioTextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun Bass808PillToggle(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .liquidGlassCapsule(
                shape = RoundedCornerShape(10.dp),
                accent = accent,
                selected = selected
            )
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) StudioTextPrimary else StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Aura808PresetBrowserDialog(
    activePresetId: String?,
    selectedCategory: Aura808PresetCategory?,
    onSelectCategory: (Aura808PresetCategory?) -> Unit,
    onSelectPreset: (Aura808PresetEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val filtered = remember(selectedCategory) {
        if (selectedCategory == null) Aura808Presets.entries
        else Aura808Presets.entries.filter { it.category == selectedCategory }
    }

    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Пресеты Aura808 (20)",
                    color = StudioTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Bass808PillToggle(
                        label = "Все (20)",
                        selected = selectedCategory == null,
                        accent = Bass808Crimson,
                        onClick = { onSelectCategory(null) }
                    )
                    Aura808PresetCategory.entries.forEach { cat ->
                        val cnt = Aura808Presets.entries.count { it.category == cat }
                        Bass808PillToggle(
                            label = "${cat.label} ($cnt)",
                            selected = selectedCategory == cat,
                            accent = Color(cat.accentHex),
                            onClick = { onSelectCategory(cat) }
                        )
                    }
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(filtered, key = { _, item -> item.preset.id }) { idx, entry ->
                    val isSelected = entry.preset.id == activePresetId
                    val catColor = Color(entry.category.accentHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) catColor.copy(alpha = 0.18f)
                                else Color.White.copy(alpha = 0.04f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (isSelected) catColor.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("aura808_preset_item_${entry.preset.id}")
                            .appleBouncyClick { onSelectPreset(entry) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}. ${entry.preset.name}",
                                    color = StudioTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(catColor.copy(alpha = 0.22f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = entry.category.label.uppercase(),
                                        color = catColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = entry.description,
                                color = StudioTextMuted,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Выбрано",
                                tint = catColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (idx < filtered.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.04f))
                    }
                }
            }
        },
        confirmButton = {
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = Bass808Crimson)
                    .appleBouncyClick(onClick = onDismiss)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Закрыть", color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    )
}
