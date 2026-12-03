package com.example.plugins.analog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.util.Locale
import kotlin.math.roundToInt

private enum class DivaXyPreset(val label: String, val xLabel: String, val yLabel: String) {
    CUTOFF_RES("Cutoff × Res", "Cutoff", "Resonance"),
    CUTOFF_DRIVE("Cutoff × Drive", "Cutoff", "Drive"),
    CUTOFF_VIBRATO("Cutoff × Vibrato", "Cutoff", "Vibrato"),
    CUTOFF_DELAY("Cutoff × Delay", "Cutoff", "Tape Delay")
}

/**
 * Vintage-luxury Liquid Glass editor for **AuraDiva** (`aura_diva`):
 * Dark matte graphite + warm amber-gold LEDs, 5 legendary filter models,
 * Juno-60 BBD Chorus bank, live oscilloscope, and Odin 2-style glowing XY pad.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraDivaScreen(ctx: PluginUiContext) {
    val params = ctx.params
    val trackId = ctx.trackId
    val defaults = remember { AuraDivaParams.defaultParams() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showPresetBrowser by remember { mutableStateOf(false) }
    var selectedPresetCategory by remember { mutableStateOf<AuraDivaPresetCategory?>(null) }
    var xyPreset by remember { mutableStateOf(DivaXyPreset.CUTOFF_RES) }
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
        AuraDivaPresets.allPresets.indexOfFirst { it.id == ctx.presetId }
    }
    val activeEntry = remember(ctx.presetId) {
        AuraDivaPresets.entryOf(ctx.presetId)
    }
    val activePresetName = activeEntry?.preset?.name ?: "Minimoog Funk Bass"

    val voiceMode = DivaVoiceMode.fromParam(p(AuraDivaParams.VOICE_MODE))
    val filterModel = DivaFilterModel.fromParam(p(AuraDivaParams.FILTER_MODEL))
    val chorusMode = DivaChorusMode.fromParam(p(AuraDivaParams.CHORUS_MODE))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auradiva_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP CONTROL BAR (PRESETS / MUTATE / VOICE / VINTAGE) ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DivaAmber, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Preset Stepper + Mutate + Undo + Audition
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
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = DivaAmber)
                            .testTag("auradiva_prev_preset")
                            .appleBouncyClick {
                                val list = AuraDivaPresets.allPresets
                                val nextIdx = if (activePresetIndex <= 0) list.lastIndex else activePresetIndex - 1
                                ctx.onSelectPreset(list[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronLeft,
                            contentDescription = "Предыдущий пресет",
                            tint = DivaGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = DivaAmber,
                                selected = true
                            )
                            .testTag("auradiva_preset_browser_btn")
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
                                    .background(DivaGold)
                            )
                            Text(
                                text = activePresetName,
                                color = DivaCream,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (activePresetIndex >= 0) {
                                Text(
                                    text = "${activePresetIndex + 1}/20",
                                    color = DivaGold.copy(alpha = 0.72f),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = DivaAmber)
                            .testTag("auradiva_next_preset")
                            .appleBouncyClick {
                                val list = AuraDivaPresets.allPresets
                                val nextIdx = if (activePresetIndex < 0) 0 else (activePresetIndex + 1) % list.size
                                ctx.onSelectPreset(list[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = "Следующий пресет",
                            tint = DivaGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 🎲 Mutate
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .liquidGlassCapsule(
                            shape = RoundedCornerShape(12.dp),
                            accent = DivaWarmCopper,
                            selected = true
                        )
                        .testTag("auradiva_mutate_btn")
                        .appleBouncyClick {
                            mutateUndoStack.add(LinkedHashMap(params))
                            if (mutateUndoStack.size > 16) mutateUndoStack.removeAt(0)
                            applyBatch(AuraDivaPresets.mutateAnalogParams(params))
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
                            contentDescription = "Случайная вариация",
                            tint = DivaGold,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Mutate",
                            color = DivaCream,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (mutateUndoStack.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = DivaAmber)
                            .testTag("auradiva_undo_mutate_btn")
                            .appleBouncyClick {
                                val prev = mutateUndoStack.removeAt(mutateUndoStack.lastIndex)
                                applyBatch(prev)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Отменить Mutate",
                            tint = StudioTextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Audition button
                if (trackId != null && ctx.onAuditionChord != null) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = StudioPlayGreen,
                                selected = true
                            )
                            .testTag("auradiva_audition_btn")
                            .appleBouncyClick { ctx.onAuditionChord.invoke(trackId) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Прослушать",
                                tint = StudioPlayGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Звук",
                                color = StudioTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Row 2: Voice Mode (Poly / Mono / Legato / Unison) + Glide + Vintage + Spread
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        DivaVoiceMode.entries.forEach { mode ->
                            val selected = voiceMode == mode
                            DivaLedPill(
                                label = mode.label,
                                selected = selected,
                                accent = DivaAmber,
                                onClick = { ctx.onParamChange(AuraDivaParams.VOICE_MODE, mode.index.toFloat()) },
                                modifier = Modifier.testTag("auradiva_voice_${mode.name.lowercase()}")
                            )
                        }
                    }

                    if (voiceMode == DivaVoiceMode.UNISON) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Unison:", color = StudioTextSecondary, fontSize = 10.sp)
                            val uCount = p(AuraDivaParams.UNISON_VOICES).roundToInt().coerceIn(2, 5)
                            (2..5).forEach { count ->
                                DivaLedPill(
                                    label = "${count}v",
                                    selected = uCount == count,
                                    accent = DivaGold,
                                    onClick = { ctx.onParamChange(AuraDivaParams.UNISON_VOICES, count.toFloat()) }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioRotaryKnob(
                        label = "Glide",
                        value = (p(AuraDivaParams.GLIDE_MS) / 500f).coerceIn(0f, 1f),
                        valueText = "${p(AuraDivaParams.GLIDE_MS).roundToInt()} мс",
                        accent = DivaGold,
                        diameter = 44.dp,
                        onValueChange = { ctx.onParamChange(AuraDivaParams.GLIDE_MS, it * 500f) }
                    )
                    StudioRotaryKnob(
                        label = "Vintage",
                        value = p(AuraDivaParams.VINTAGE).coerceIn(0f, 1f),
                        valueText = "${(p(AuraDivaParams.VINTAGE) * 100f).roundToInt()}%",
                        accent = DivaAmber,
                        diameter = 44.dp,
                        onValueChange = { ctx.onParamChange(AuraDivaParams.VINTAGE, it) }
                    )
                    if (voiceMode == DivaVoiceMode.UNISON) {
                        StudioRotaryKnob(
                            label = "Detune",
                            value = p(AuraDivaParams.UNISON_DETUNE).coerceIn(0f, 1f),
                            valueText = "${(p(AuraDivaParams.UNISON_DETUNE) * 100f).roundToInt()}%",
                            accent = DivaWarmCopper,
                            diameter = 44.dp,
                            onValueChange = { ctx.onParamChange(AuraDivaParams.UNISON_DETUNE, it) }
                        )
                    } else {
                        StudioRotaryKnob(
                            label = "Spread",
                            value = p(AuraDivaParams.VOICE_SPREAD).coerceIn(0f, 1f),
                            valueText = "${(p(AuraDivaParams.VOICE_SPREAD) * 100f).roundToInt()}%",
                            accent = DivaGold,
                            diameter = 44.dp,
                            onValueChange = { ctx.onParamChange(AuraDivaParams.VOICE_SPREAD, it) }
                        )
                    }
                }
            }
        }

        // ==================== SECTION SWITCHER (3 MAIN SECTIONS) ====================
        LiquidSlidingPillRow(
            options = listOf("VCO", "Фильтр и Огибающие", "XY-пэд и Винтаж FX"),
            selectedIndex = selectedTab,
            onSelect = { idx, _ -> selectedTab = idx },
            accent = DivaAmber,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auradiva_tabs")
        ) { _, label, active ->
            Text(
                text = label,
                color = if (active) DivaGold else StudioTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // ==================== ACTIVE SECTION BODY ====================
        when (selectedTab) {
            0 -> DivaVcoSection(
                p = ::p,
                onParamChange = ctx.onParamChange
            )

            1 -> DivaFilterEnvSection(
                p = ::p,
                filterModel = filterModel,
                onParamChange = ctx.onParamChange
            )

            else -> DivaXyAndFxSection(
                p = ::p,
                chorusMode = chorusMode,
                xyPreset = xyPreset,
                onSelectXyPreset = { xyPreset = it },
                onParamChange = ctx.onParamChange
            )
        }
    }

    // ==================== LIQUID GLASS PRESET BROWSER DIALOG ====================
    if (showPresetBrowser) {
        val filteredEntries = remember(selectedPresetCategory) {
            AuraDivaPresets.byCategory(selectedPresetCategory)
        }
        StudioGlassAlertDialog(
            onDismissRequest = { showPresetBrowser = false },
            accentRim = DivaAmber,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Пресеты AuraDiva (20)",
                        color = DivaCream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Винтажная классика, нуар, джаз и современный аналог",
                        color = StudioTextSecondary,
                        fontSize = 11.sp
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Category filter pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DivaLedPill(
                            label = "Все (${AuraDivaPresets.entries.size})",
                            selected = selectedPresetCategory == null,
                            accent = DivaAmber,
                            onClick = { selectedPresetCategory = null }
                        )
                        AuraDivaPresetCategory.entries.forEach { cat ->
                            val count = AuraDivaPresets.byCategory(cat).size
                            DivaLedPill(
                                label = "${cat.label} ($count)",
                                selected = selectedPresetCategory == cat,
                                accent = DivaAmber,
                                onClick = { selectedPresetCategory = cat }
                            )
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(filteredEntries, key = { _, e -> e.preset.id }) { _, entry ->
                            val isSelected = entry.preset.id == ctx.presetId
                            val modelLabel = DivaFilterModel.fromParam(
                                entry.preset.params[AuraDivaParams.FILTER_MODEL] ?: 0f
                            ).shortLabel
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassCard(
                                        cornerRadius = 12.dp,
                                        accent = if (isSelected) DivaAmber else Color.White,
                                        highlighted = isSelected
                                    )
                                    .appleBouncyClick {
                                        ctx.onSelectPreset(entry.preset)
                                        showPresetBrowser = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.preset.name,
                                            color = if (isSelected) DivaGold else StudioTextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = modelLabel,
                                            color = DivaAmber.copy(alpha = 0.85f),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(DivaAmber.copy(alpha = 0.14f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = entry.subtitle,
                                        color = StudioTextSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Выбран",
                                        tint = DivaGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = DivaAmber, selected = true)
                        .appleBouncyClick { showPresetBrowser = false }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Закрыть", color = DivaCream, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

// =========================================================================================
// SECTION 1: 3 PolyBLEP VCOs + HARD SYNC + FM + SUB + NOISE + MINI-OSCILLOSCOPE
// =========================================================================================

@Composable
private fun DivaVcoSection(
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val osc1Wave = DivaOscWave.fromParam(p(AuraDivaParams.OSC1_WAVE))
    val osc2Wave = DivaOscWave.fromParam(p(AuraDivaParams.OSC2_WAVE))
    val osc3Wave = DivaOscWave.fromParam(p(AuraDivaParams.OSC3_WAVE))
    val subWave = DivaSubWave.fromParam(p(AuraDivaParams.SUB_WAVE))
    val noiseType = DivaNoiseType.fromParam(p(AuraDivaParams.NOISE_TYPE))
    val hardSync = p(AuraDivaParams.HARD_SYNC) >= 0.5f

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Live mini-oscilloscope
        DivaOscilloscopeCanvas(
            osc1Wave = osc1Wave,
            osc1Lvl = p(AuraDivaParams.OSC1_LEVEL),
            osc1Pw = p(AuraDivaParams.OSC1_PW),
            osc2Wave = osc2Wave,
            osc2Lvl = p(AuraDivaParams.OSC2_LEVEL),
            osc2Pw = p(AuraDivaParams.OSC2_PW),
            osc3Wave = osc3Wave,
            osc3Lvl = p(AuraDivaParams.OSC3_LEVEL),
            subWave = subWave,
            subLvl = p(AuraDivaParams.SUB_LEVEL),
            hardSync = hardSync,
            fmPitch = p(AuraDivaParams.FM_PITCH)
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DivaOscCard(
                        title = "VCO 1",
                        badge = "MASTER",
                        wave = osc1Wave,
                        oct = p(AuraDivaParams.OSC1_OCT),
                        semi = p(AuraDivaParams.OSC1_SEMI),
                        fine = p(AuraDivaParams.OSC1_FINE),
                        level = p(AuraDivaParams.OSC1_LEVEL),
                        pw = p(AuraDivaParams.OSC1_PW),
                        onWave = { onParamChange(AuraDivaParams.OSC1_WAVE, it.index.toFloat()) },
                        onOct = { onParamChange(AuraDivaParams.OSC1_OCT, it) },
                        onSemi = { onParamChange(AuraDivaParams.OSC1_SEMI, it) },
                        onFine = { onParamChange(AuraDivaParams.OSC1_FINE, it) },
                        onLevel = { onParamChange(AuraDivaParams.OSC1_LEVEL, it) },
                        onPw = { onParamChange(AuraDivaParams.OSC1_PW, it) },
                        modifier = Modifier.weight(1f)
                    )
                    DivaOscCard(
                        title = "VCO 2",
                        badge = if (hardSync) "SYNCED" else "SLAVE",
                        wave = osc2Wave,
                        oct = p(AuraDivaParams.OSC2_OCT),
                        semi = p(AuraDivaParams.OSC2_SEMI),
                        fine = p(AuraDivaParams.OSC2_FINE),
                        level = p(AuraDivaParams.OSC2_LEVEL),
                        pw = p(AuraDivaParams.OSC2_PW),
                        onWave = { onParamChange(AuraDivaParams.OSC2_WAVE, it.index.toFloat()) },
                        onOct = { onParamChange(AuraDivaParams.OSC2_OCT, it) },
                        onSemi = { onParamChange(AuraDivaParams.OSC2_SEMI, it) },
                        onFine = { onParamChange(AuraDivaParams.OSC2_FINE, it) },
                        onLevel = { onParamChange(AuraDivaParams.OSC2_LEVEL, it) },
                        onPw = { onParamChange(AuraDivaParams.OSC2_PW, it) },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DivaOscCard(
                        title = "VCO 1",
                        badge = "MASTER",
                        wave = osc1Wave,
                        oct = p(AuraDivaParams.OSC1_OCT),
                        semi = p(AuraDivaParams.OSC1_SEMI),
                        fine = p(AuraDivaParams.OSC1_FINE),
                        level = p(AuraDivaParams.OSC1_LEVEL),
                        pw = p(AuraDivaParams.OSC1_PW),
                        onWave = { onParamChange(AuraDivaParams.OSC1_WAVE, it.index.toFloat()) },
                        onOct = { onParamChange(AuraDivaParams.OSC1_OCT, it) },
                        onSemi = { onParamChange(AuraDivaParams.OSC1_SEMI, it) },
                        onFine = { onParamChange(AuraDivaParams.OSC1_FINE, it) },
                        onLevel = { onParamChange(AuraDivaParams.OSC1_LEVEL, it) },
                        onPw = { onParamChange(AuraDivaParams.OSC1_PW, it) }
                    )
                    DivaOscCard(
                        title = "VCO 2",
                        badge = if (hardSync) "SYNCED" else "SLAVE",
                        wave = osc2Wave,
                        oct = p(AuraDivaParams.OSC2_OCT),
                        semi = p(AuraDivaParams.OSC2_SEMI),
                        fine = p(AuraDivaParams.OSC2_FINE),
                        level = p(AuraDivaParams.OSC2_LEVEL),
                        pw = p(AuraDivaParams.OSC2_PW),
                        onWave = { onParamChange(AuraDivaParams.OSC2_WAVE, it.index.toFloat()) },
                        onOct = { onParamChange(AuraDivaParams.OSC2_OCT, it) },
                        onSemi = { onParamChange(AuraDivaParams.OSC2_SEMI, it) },
                        onFine = { onParamChange(AuraDivaParams.OSC2_FINE, it) },
                        onLevel = { onParamChange(AuraDivaParams.OSC2_LEVEL, it) },
                        onPw = { onParamChange(AuraDivaParams.OSC2_PW, it) }
                    )
                }
            }
        }

        // VCO 3 + Cross-Mod FM / Hard Sync
        DivaOscCard(
            title = "VCO 3",
            badge = "MOD / FM",
            wave = osc3Wave,
            oct = p(AuraDivaParams.OSC3_OCT),
            semi = p(AuraDivaParams.OSC3_SEMI),
            fine = p(AuraDivaParams.OSC3_FINE),
            level = p(AuraDivaParams.OSC3_LEVEL),
            pw = p(AuraDivaParams.OSC3_PW),
            onWave = { onParamChange(AuraDivaParams.OSC3_WAVE, it.index.toFloat()) },
            onOct = { onParamChange(AuraDivaParams.OSC3_OCT, it) },
            onSemi = { onParamChange(AuraDivaParams.OSC3_SEMI, it) },
            onFine = { onParamChange(AuraDivaParams.OSC3_FINE, it) },
            onLevel = { onParamChange(AuraDivaParams.OSC3_LEVEL, it) },
            onPw = { onParamChange(AuraDivaParams.OSC3_PW, it) }
        )

        // Sub-Osc, Noise, Hard Sync & Cross-Mod FM card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = DivaAmber)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SYNC / FM / SUB & ШУМ",
                    color = DivaGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                DivaLedPill(
                    label = if (hardSync) "Hard Sync 2→1 ВКЛ" else "Hard Sync 2→1",
                    selected = hardSync,
                    accent = DivaWarmCopper,
                    onClick = { onParamChange(AuraDivaParams.HARD_SYNC, if (hardSync) 0f else 1f) },
                    modifier = Modifier.testTag("auradiva_hard_sync_btn")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "FM 3→Osc1",
                    value = p(AuraDivaParams.FM_PITCH),
                    valueText = "${(p(AuraDivaParams.FM_PITCH) * 100f).roundToInt()}%",
                    accent = DivaWarmCopper,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FM_PITCH, it) }
                )
                StudioRotaryKnob(
                    label = "FM 3→Flt",
                    value = p(AuraDivaParams.FM_FILTER),
                    valueText = "${(p(AuraDivaParams.FM_FILTER) * 100f).roundToInt()}%",
                    accent = DivaWarmCopper,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FM_FILTER, it) }
                )
                StudioRotaryKnob(
                    label = "Sub",
                    value = p(AuraDivaParams.SUB_LEVEL),
                    valueText = "${(p(AuraDivaParams.SUB_LEVEL) * 100f).roundToInt()}%",
                    accent = DivaAmber,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.SUB_LEVEL, it) }
                )
                StudioRotaryKnob(
                    label = "Шум",
                    value = p(AuraDivaParams.NOISE_LEVEL),
                    valueText = "${(p(AuraDivaParams.NOISE_LEVEL) * 100f).roundToInt()}%",
                    accent = DivaGold,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.NOISE_LEVEL, it) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sub:", color = StudioTextSecondary, fontSize = 10.sp)
                DivaSubWave.entries.forEach { w ->
                    DivaLedPill(
                        label = w.label,
                        selected = subWave == w,
                        accent = DivaAmber,
                        onClick = { onParamChange(AuraDivaParams.SUB_WAVE, w.index.toFloat()) }
                    )
                }
                val subOct = p(AuraDivaParams.SUB_OCT).roundToInt().coerceIn(-2, -1)
                DivaLedPill(
                    label = "-1 окт",
                    selected = subOct == -1,
                    accent = DivaGold,
                    onClick = { onParamChange(AuraDivaParams.SUB_OCT, -1f) }
                )
                DivaLedPill(
                    label = "-2 окт",
                    selected = subOct == -2,
                    accent = DivaGold,
                    onClick = { onParamChange(AuraDivaParams.SUB_OCT, -2f) }
                )
                Spacer(Modifier.width(6.dp))
                Text("Шум:", color = StudioTextSecondary, fontSize = 10.sp)
                DivaNoiseType.entries.forEach { nt ->
                    DivaLedPill(
                        label = nt.label,
                        selected = noiseType == nt,
                        accent = DivaGold,
                        onClick = { onParamChange(AuraDivaParams.NOISE_TYPE, nt.index.toFloat()) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DivaOscCard(
    title: String,
    badge: String,
    wave: DivaOscWave,
    oct: Float,
    semi: Float,
    fine: Float,
    level: Float,
    pw: Float,
    onWave: (DivaOscWave) -> Unit,
    onOct: (Float) -> Unit,
    onSemi: (Float) -> Unit,
    onFine: (Float) -> Unit,
    onLevel: (Float) -> Unit,
    onPw: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val active = level > 0.01f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassCard(
                cornerRadius = 16.dp,
                accent = if (active) DivaAmber else Color.White,
                highlighted = active
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (active) DivaGold else StudioTextMuted.copy(alpha = 0.35f))
                )
                Text(title, color = DivaCream, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    badge,
                    color = DivaAmber.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DivaOscWave.entries.forEach { w ->
                    DivaLedPill(
                        label = w.shortLabel,
                        selected = wave == w,
                        accent = DivaAmber,
                        onClick = { onWave(w) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            val octInt = oct.roundToInt().coerceIn(-2, 2)
            val semiInt = semi.roundToInt().coerceIn(-12, 12)
            StudioRotaryKnob(
                label = "Октава",
                value = ((octInt + 2) / 4f).coerceIn(0f, 1f),
                valueText = "${if (octInt > 0) "+" else ""}$octInt",
                accent = DivaGold,
                diameter = 42.dp,
                onValueChange = { onOct((it * 4f - 2f).roundToInt().toFloat()) }
            )
            StudioRotaryKnob(
                label = "Полутон",
                value = ((semiInt + 12) / 24f).coerceIn(0f, 1f),
                valueText = "${if (semiInt > 0) "+" else ""}${semiInt}st",
                accent = DivaGold,
                diameter = 42.dp,
                onValueChange = { onSemi((it * 24f - 12f).roundToInt().toFloat()) }
            )
            StudioRotaryKnob(
                label = "Fine",
                value = ((fine + 50f) / 100f).coerceIn(0f, 1f),
                valueText = "${if (fine >= 0.5f) "+" else ""}${fine.roundToInt()}ct",
                accent = DivaGold,
                diameter = 42.dp,
                onValueChange = { onFine((it * 100f - 50f).roundToInt().toFloat()) }
            )
            if (wave == DivaOscWave.PULSE) {
                StudioRotaryKnob(
                    label = "PWM",
                    value = ((pw - 0.05f) / 0.90f).coerceIn(0f, 1f),
                    valueText = "${(pw * 100f).roundToInt()}%",
                    accent = DivaWarmCopper,
                    diameter = 42.dp,
                    onValueChange = { onPw(0.05f + it * 0.90f) }
                )
            }
            StudioRotaryKnob(
                label = "Уровень",
                value = level.coerceIn(0f, 1f),
                valueText = "${(level * 100f).roundToInt()}%",
                accent = DivaAmber,
                diameter = 42.dp,
                onValueChange = onLevel
            )
        }
    }
}

// =========================================================================================
// SECTION 2: 5-MODEL FILTER SWITCHER + CURVE + AMP ENV & FILTER ENV
// =========================================================================================

@Composable
private fun DivaFilterEnvSection(
    p: (String) -> Float,
    filterModel: DivaFilterModel,
    onParamChange: (String, Float) -> Unit
) {
    val cutoff = p(AuraDivaParams.CUTOFF)
    val res = p(AuraDivaParams.RESONANCE)
    val drive = p(AuraDivaParams.FILTER_DRIVE)
    val envAmt = p(AuraDivaParams.FILTER_ENV_AMT)
    val keyTrack = p(AuraDivaParams.FILTER_KEY_TRACK)
    val velAmt = p(AuraDivaParams.FILTER_VEL)
    val junoHpf = p(AuraDivaParams.JUNO_HPF).roundToInt().coerceIn(0, 3)
    val junoSlope12 = p(AuraDivaParams.JUNO_SLOPE_12) >= 0.5f

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 5-Model Hardware Filter Module
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = DivaAmber, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "МОДЕЛЬ АНАЛОГОВОГО ФИЛЬТРА",
                color = DivaGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )

            // Large 5-model hardware selector bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DivaFilterModel.entries.forEach { m ->
                    val selected = m == filterModel
                    val mAccent = when (m) {
                        DivaFilterModel.MOOG_LADDER -> DivaAmber
                        DivaFilterModel.JUNO_OTA -> Color(0xFF38BDF8)
                        DivaFilterModel.MS20_KORG35 -> Color(0xFFF97316)
                        DivaFilterModel.TB303_DIODE -> Color(0xFFA3E635)
                        DivaFilterModel.FORMANT -> Color(0xFFE879F9)
                    }
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(12.dp),
                                accent = mAccent,
                                selected = selected
                            )
                            .testTag("auradiva_filter_${m.name.lowercase()}")
                            .appleBouncyClick { onParamChange(AuraDivaParams.FILTER_MODEL, m.index.toFloat()) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) mAccent else StudioTextMuted.copy(alpha = 0.35f))
                            )
                            Text(
                                text = m.shortLabel,
                                color = if (selected) Color.White else StudioTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Text(
                text = filterModel.description,
                color = StudioTextSecondary,
                fontSize = 11.sp
            )

            // Live Filter / Vowel Curve Visualizer
            DivaFilterCurveCanvas(
                model = filterModel,
                cutoffNorm = cutoff,
                resonance = res,
                drive = drive,
                junoHpf = junoHpf,
                junoSlope12 = junoSlope12
            )

            // Filter Knobs Row 1
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = if (filterModel == DivaFilterModel.FORMANT) "Vowel A→U" else "Cutoff",
                    value = cutoff,
                    valueText = AuraDivaParams.formatCutoff(cutoff, filterModel == DivaFilterModel.FORMANT),
                    accent = DivaAmber,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(AuraDivaParams.CUTOFF, it) }
                )
                StudioRotaryKnob(
                    label = "Resonance",
                    value = (res / 0.96f).coerceIn(0f, 1f),
                    valueText = "${(res * 100f).roundToInt()}%",
                    accent = DivaGold,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(AuraDivaParams.RESONANCE, it * 0.96f) }
                )
                StudioRotaryKnob(
                    label = "Drive",
                    value = drive,
                    valueText = "${(drive * 100f).roundToInt()}%",
                    accent = DivaWarmCopper,
                    diameter = 52.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FILTER_DRIVE, it) }
                )
            }

            // Filter Knobs Row 2 (EnvAmt, KeyTrack, Vel->Filter)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "Env Amt",
                    value = ((envAmt + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = "${if (envAmt >= 0f) "+" else ""}${(envAmt * 100f).roundToInt()}%",
                    accent = DivaGold,
                    diameter = 44.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FILTER_ENV_AMT, it * 2f - 1f) }
                )
                StudioRotaryKnob(
                    label = "Key Track",
                    value = keyTrack,
                    valueText = "${(keyTrack * 100f).roundToInt()}%",
                    accent = DivaAmber,
                    diameter = 44.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FILTER_KEY_TRACK, it) }
                )
                StudioRotaryKnob(
                    label = "Vel → Flt",
                    value = velAmt,
                    valueText = "${(velAmt * 100f).roundToInt()}%",
                    accent = DivaAmber,
                    diameter = 44.dp,
                    onValueChange = { onParamChange(AuraDivaParams.FILTER_VEL, it) }
                )
            }

            // Juno-specific HPF 0..3 & 24/12 dB slope switches
            if (filterModel == DivaFilterModel.JUNO_OTA) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Juno HPF:", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    val hpfLabels = listOf("0 Boost", "1 Flat", "2 Mid", "3 High")
                    hpfLabels.forEachIndexed { idx, lbl ->
                        DivaLedPill(
                            label = lbl,
                            selected = junoHpf == idx,
                            accent = Color(0xFF38BDF8),
                            onClick = { onParamChange(AuraDivaParams.JUNO_HPF, idx.toFloat()) }
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    DivaLedPill(
                        label = if (junoSlope12) "12 dB/окт" else "24 dB/окт",
                        selected = junoSlope12,
                        accent = DivaGold,
                        onClick = { onParamChange(AuraDivaParams.JUNO_SLOPE_12, if (junoSlope12) 0f else 1f) }
                    )
                }
            }
        }

        // Amp Env & Filter Env cards (side-by-side on tablet, stacked on phone)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DivaAdsrCard(
                        title = "AMP ENV (Громкость)",
                        accent = DivaAmber,
                        a = p(AuraDivaParams.AMP_A),
                        d = p(AuraDivaParams.AMP_D),
                        s = p(AuraDivaParams.AMP_S),
                        r = p(AuraDivaParams.AMP_R),
                        onA = { onParamChange(AuraDivaParams.AMP_A, it) },
                        onD = { onParamChange(AuraDivaParams.AMP_D, it) },
                        onS = { onParamChange(AuraDivaParams.AMP_S, it) },
                        onR = { onParamChange(AuraDivaParams.AMP_R, it) },
                        modifier = Modifier.weight(1f)
                    )
                    DivaAdsrCard(
                        title = "FILTER ENV (Фильтр)",
                        accent = DivaWarmCopper,
                        a = p(AuraDivaParams.FLT_A),
                        d = p(AuraDivaParams.FLT_D),
                        s = p(AuraDivaParams.FLT_S),
                        r = p(AuraDivaParams.FLT_R),
                        onA = { onParamChange(AuraDivaParams.FLT_A, it) },
                        onD = { onParamChange(AuraDivaParams.FLT_D, it) },
                        onS = { onParamChange(AuraDivaParams.FLT_S, it) },
                        onR = { onParamChange(AuraDivaParams.FLT_R, it) },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DivaAdsrCard(
                        title = "AMP ENV (Громкость)",
                        accent = DivaAmber,
                        a = p(AuraDivaParams.AMP_A),
                        d = p(AuraDivaParams.AMP_D),
                        s = p(AuraDivaParams.AMP_S),
                        r = p(AuraDivaParams.AMP_R),
                        onA = { onParamChange(AuraDivaParams.AMP_A, it) },
                        onD = { onParamChange(AuraDivaParams.AMP_D, it) },
                        onS = { onParamChange(AuraDivaParams.AMP_S, it) },
                        onR = { onParamChange(AuraDivaParams.AMP_R, it) }
                    )
                    DivaAdsrCard(
                        title = "FILTER ENV (Фильтр)",
                        accent = DivaWarmCopper,
                        a = p(AuraDivaParams.FLT_A),
                        d = p(AuraDivaParams.FLT_D),
                        s = p(AuraDivaParams.FLT_S),
                        r = p(AuraDivaParams.FLT_R),
                        onA = { onParamChange(AuraDivaParams.FLT_A, it) },
                        onD = { onParamChange(AuraDivaParams.FLT_D, it) },
                        onS = { onParamChange(AuraDivaParams.FLT_S, it) },
                        onR = { onParamChange(AuraDivaParams.FLT_R, it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DivaAdsrCard(
    title: String,
    accent: Color,
    a: Float,
    d: Float,
    s: Float,
    r: Float,
    onA: (Float) -> Unit,
    onD: (Float) -> Unit,
    onS: (Float) -> Unit,
    onR: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 16.dp, accent = accent)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DivaEnvelopeCanvas(
            attack = a,
            decay = d,
            sustain = s,
            release = r,
            accent = accent,
            title = title
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StudioRotaryKnob(
                label = "Attack",
                value = ((a - 0.001f) / 3.999f).coerceIn(0f, 1f).let { kotlin.math.sqrt(it) },
                valueText = AuraDivaParams.formatTimeSec(a),
                accent = accent,
                diameter = 42.dp,
                onValueChange = { norm -> onA(0.001f + norm * norm * 3.999f) }
            )
            StudioRotaryKnob(
                label = "Decay",
                value = ((d - 0.004f) / 4.996f).coerceIn(0f, 1f).let { kotlin.math.sqrt(it) },
                valueText = AuraDivaParams.formatTimeSec(d),
                accent = accent,
                diameter = 42.dp,
                onValueChange = { norm -> onD(0.004f + norm * norm * 4.996f) }
            )
            StudioRotaryKnob(
                label = "Sustain",
                value = s.coerceIn(0f, 1f),
                valueText = "${(s * 100f).roundToInt()}%",
                accent = accent,
                diameter = 42.dp,
                onValueChange = onS
            )
            StudioRotaryKnob(
                label = "Release",
                value = ((r - 0.005f) / 4.995f).coerceIn(0f, 1f).let { kotlin.math.sqrt(it) },
                valueText = AuraDivaParams.formatTimeSec(r),
                accent = accent,
                diameter = 42.dp,
                onValueChange = { norm -> onR(0.005f + norm * norm * 4.995f) }
            )
        }
    }
}

// =========================================================================================
// SECTION 3: ODIN 2 XY-PAD + JUNO-60 BBD CHORUS + WARMTH / TAPE DELAY + 2 LFOs
// =========================================================================================

@Composable
private fun DivaXyAndFxSection(
    p: (String) -> Float,
    chorusMode: DivaChorusMode,
    xyPreset: DivaXyPreset,
    onSelectXyPreset: (DivaXyPreset) -> Unit,
    onParamChange: (String, Float) -> Unit
) {
    val filterModel = DivaFilterModel.fromParam(p(AuraDivaParams.FILTER_MODEL))
    val cutoff = p(AuraDivaParams.CUTOFF)
    val res = p(AuraDivaParams.RESONANCE)
    val drive = p(AuraDivaParams.FILTER_DRIVE)
    val delayMix = p(AuraDivaParams.DELAY_MIX)

    // Pick whichever LFO drives Pitch vibrato (or default to LFO 2)
    val lfo1IsPitch = DivaLfoTarget.fromParam(p(AuraDivaParams.LFO1_TARGET)) == DivaLfoTarget.PITCH
    val vibParamKey = if (lfo1IsPitch) AuraDivaParams.LFO1_AMT else AuraDivaParams.LFO2_AMT
    val vibVal = (kotlin.math.abs(p(vibParamKey)) / 0.25f).coerceIn(0f, 1f)

    val xValue = cutoff
    val yValue = when (xyPreset) {
        DivaXyPreset.CUTOFF_RES -> (res / 0.96f).coerceIn(0f, 1f)
        DivaXyPreset.CUTOFF_DRIVE -> drive
        DivaXyPreset.CUTOFF_VIBRATO -> vibVal
        DivaXyPreset.CUTOFF_DELAY -> delayMix
    }
    val xReadout = AuraDivaParams.formatCutoff(cutoff, filterModel == DivaFilterModel.FORMANT)
    val yReadout = "${(yValue * 100f).roundToInt()}%"

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Odin 2 Glowing Glass XY-Pad
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DivaAmber, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "СЕНСОРНЫЙ XY-ПЭД",
                    color = DivaGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "Ведите пальцем в реальном времени",
                    color = StudioTextSecondary,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DivaXyPreset.entries.forEach { preset ->
                    DivaLedPill(
                        label = preset.label,
                        selected = xyPreset == preset,
                        accent = DivaAmber,
                        onClick = { onSelectXyPreset(preset) },
                        modifier = Modifier.testTag("auradiva_xy_${preset.name.lowercase()}")
                    )
                }
            }

            DivaGlassXyPad(
                xValue = xValue,
                yValue = yValue,
                xLabel = xyPreset.xLabel,
                yLabel = xyPreset.yLabel,
                xValueText = xReadout,
                yValueText = yReadout,
                onChange = { nx, ny ->
                    onParamChange(AuraDivaParams.CUTOFF, nx)
                    when (xyPreset) {
                        DivaXyPreset.CUTOFF_RES -> onParamChange(AuraDivaParams.RESONANCE, ny * 0.96f)
                        DivaXyPreset.CUTOFF_DRIVE -> onParamChange(AuraDivaParams.FILTER_DRIVE, ny)
                        DivaXyPreset.CUTOFF_VIBRATO -> {
                            if (!lfo1IsPitch) {
                                onParamChange(AuraDivaParams.LFO2_TARGET, DivaLfoTarget.PITCH.index.toFloat())
                            }
                            onParamChange(vibParamKey, ny * 0.25f)
                        }
                        DivaXyPreset.CUTOFF_DELAY -> onParamChange(AuraDivaParams.DELAY_MIX, ny)
                    }
                }
            )
        }

        // 2. Iconic Vintage Juno-60 BBD Chorus Hardware Bank (OFF | I | II | I+II)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = DivaAmber)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "JUNO-60 BBD CHORUS",
                    color = DivaGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = chorusMode.desc,
                    color = StudioTextSecondary,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DivaChorusMode.entries.forEach { m ->
                    val selected = m == chorusMode
                    val btnAccent = when (m) {
                        DivaChorusMode.OFF -> StudioTextMuted
                        DivaChorusMode.I -> DivaAmber
                        DivaChorusMode.II -> Color(0xFF38BDF8)
                        DivaChorusMode.I_PLUS_II -> DivaWarmCopper
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) {
                                    Brush.verticalGradient(
                                        listOf(btnAccent.copy(alpha = 0.34f), Color(0xFF151820))
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF1A1E28), Color(0xFF11131A))
                                    )
                                }
                            )
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) btnAccent else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("auradiva_chorus_${m.name.lowercase()}")
                            .appleBouncyClick { onParamChange(AuraDivaParams.CHORUS_MODE, m.index.toFloat()) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Vintage hardware LED bar
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selected) btnAccent else Color.White.copy(alpha = 0.12f))
                        )
                        Text(
                            text = m.label,
                            color = if (selected) Color.White else StudioTextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Warmth + Vintage Tape Delay + Master Output
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "Warmth",
                    value = p(AuraDivaParams.WARMTH),
                    valueText = "${(p(AuraDivaParams.WARMTH) * 100f).roundToInt()}%",
                    accent = DivaWarmCopper,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.WARMTH, it) }
                )
                StudioRotaryKnob(
                    label = "Tape Delay",
                    value = delayMix,
                    valueText = "${(delayMix * 100f).roundToInt()}%",
                    accent = DivaAmber,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.DELAY_MIX, it) }
                )
                StudioRotaryKnob(
                    label = "Feedback",
                    value = (p(AuraDivaParams.DELAY_FEEDBACK) / 0.85f).coerceIn(0f, 1f),
                    valueText = "${(p(AuraDivaParams.DELAY_FEEDBACK) * 100f).roundToInt()}%",
                    accent = DivaGold,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.DELAY_FEEDBACK, it * 0.85f) }
                )
                StudioRotaryKnob(
                    label = "Выход",
                    value = (p(AuraDivaParams.MASTER_GAIN) / 1.5f).coerceIn(0f, 1f),
                    valueText = "${(p(AuraDivaParams.MASTER_GAIN) * 100f).roundToInt()}%",
                    accent = StudioCyan,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDivaParams.MASTER_GAIN, it * 1.5f) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Delay Sync:", color = StudioTextSecondary, fontSize = 10.sp)
                val divIdx = p(AuraDivaParams.DELAY_DIV).roundToInt().coerceIn(0, 4)
                AuraDivaParams.DELAY_DIV_LABELS.forEachIndexed { idx, lbl ->
                    DivaLedPill(
                        label = lbl,
                        selected = divIdx == idx,
                        accent = DivaGold,
                        onClick = { onParamChange(AuraDivaParams.DELAY_DIV, idx.toFloat()) }
                    )
                }
            }
        }

        // 3. LFO 1 & LFO 2 Blocks (with BPM Sync & Delay/Fade-in)
        DivaLfoCard(
            title = "LFO 1",
            accent = DivaAmber,
            shape = DivaLfoShape.fromParam(p(AuraDivaParams.LFO1_SHAPE)),
            rate = p(AuraDivaParams.LFO1_RATE),
            sync = p(AuraDivaParams.LFO1_SYNC) >= 0.5f,
            syncDiv = p(AuraDivaParams.LFO1_SYNC_DIV).roundToInt().coerceIn(0, 6),
            delaySec = p(AuraDivaParams.LFO1_DELAY),
            target = DivaLfoTarget.fromParam(p(AuraDivaParams.LFO1_TARGET)),
            amount = p(AuraDivaParams.LFO1_AMT),
            onShape = { onParamChange(AuraDivaParams.LFO1_SHAPE, it.index.toFloat()) },
            onRate = { onParamChange(AuraDivaParams.LFO1_RATE, it) },
            onSync = { onParamChange(AuraDivaParams.LFO1_SYNC, if (it) 1f else 0f) },
            onSyncDiv = { onParamChange(AuraDivaParams.LFO1_SYNC_DIV, it.toFloat()) },
            onDelay = { onParamChange(AuraDivaParams.LFO1_DELAY, it) },
            onTarget = { onParamChange(AuraDivaParams.LFO1_TARGET, it.index.toFloat()) },
            onAmount = { onParamChange(AuraDivaParams.LFO1_AMT, it) }
        )

        DivaLfoCard(
            title = "LFO 2",
            accent = DivaGold,
            shape = DivaLfoShape.fromParam(p(AuraDivaParams.LFO2_SHAPE)),
            rate = p(AuraDivaParams.LFO2_RATE),
            sync = p(AuraDivaParams.LFO2_SYNC) >= 0.5f,
            syncDiv = p(AuraDivaParams.LFO2_SYNC_DIV).roundToInt().coerceIn(0, 6),
            delaySec = p(AuraDivaParams.LFO2_DELAY),
            target = DivaLfoTarget.fromParam(p(AuraDivaParams.LFO2_TARGET)),
            amount = p(AuraDivaParams.LFO2_AMT),
            onShape = { onParamChange(AuraDivaParams.LFO2_SHAPE, it.index.toFloat()) },
            onRate = { onParamChange(AuraDivaParams.LFO2_RATE, it) },
            onSync = { onParamChange(AuraDivaParams.LFO2_SYNC, if (it) 1f else 0f) },
            onSyncDiv = { onParamChange(AuraDivaParams.LFO2_SYNC_DIV, it.toFloat()) },
            onDelay = { onParamChange(AuraDivaParams.LFO2_DELAY, it) },
            onTarget = { onParamChange(AuraDivaParams.LFO2_TARGET, it.index.toFloat()) },
            onAmount = { onParamChange(AuraDivaParams.LFO2_AMT, it) }
        )
    }
}

@Composable
private fun DivaLfoCard(
    title: String,
    accent: Color,
    shape: DivaLfoShape,
    rate: Float,
    sync: Boolean,
    syncDiv: Int,
    delaySec: Float,
    target: DivaLfoTarget,
    amount: Float,
    onShape: (DivaLfoShape) -> Unit,
    onRate: (Float) -> Unit,
    onSync: (Boolean) -> Unit,
    onSyncDiv: (Int) -> Unit,
    onDelay: (Float) -> Unit,
    onTarget: (DivaLfoTarget) -> Unit,
    onAmount: (Float) -> Unit
) {
    val active = target != DivaLfoTarget.NONE && kotlin.math.abs(amount) > 0.004f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 16.dp, accent = if (active) accent else Color.White, highlighted = active)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (active) accent else StudioTextMuted.copy(alpha = 0.35f))
                )
                Text(title, color = DivaCream, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DivaLedPill(
                    label = if (sync) "BPM" else "Hz",
                    selected = sync,
                    accent = accent,
                    onClick = { onSync(!sync) }
                )
                DivaLfoShape.entries.forEach { sh ->
                    DivaLedPill(
                        label = sh.label,
                        selected = shape == sh,
                        accent = accent,
                        onClick = { onShape(sh) }
                    )
                }
            }
        }

        // Target selector row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Цель:", color = StudioTextSecondary, fontSize = 10.sp)
            DivaLfoTarget.entries.forEach { t ->
                DivaLedPill(
                    label = t.label,
                    selected = target == t,
                    accent = accent,
                    onClick = { onTarget(t) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            if (sync) {
                StudioRotaryKnob(
                    label = "Доля",
                    value = (syncDiv / 6f).coerceIn(0f, 1f),
                    valueText = AuraDivaParams.SYNC_DIV_LABELS[syncDiv.coerceIn(0, 6)],
                    accent = accent,
                    diameter = 44.dp,
                    onValueChange = { onSyncDiv((it * 6f).roundToInt().coerceIn(0, 6)) }
                )
            } else {
                StudioRotaryKnob(
                    label = "Rate",
                    value = ((rate - 0.05f) / 19.95f).coerceIn(0f, 1f).let { kotlin.math.sqrt(it) },
                    valueText = String.format(Locale.US, "%.2f Hz", rate),
                    accent = accent,
                    diameter = 44.dp,
                    onValueChange = { norm -> onRate(0.05f + norm * norm * 19.95f) }
                )
            }
            StudioRotaryKnob(
                label = "Delay",
                value = (delaySec / 1.5f).coerceIn(0f, 1f),
                valueText = AuraDivaParams.formatTimeSec(delaySec),
                accent = DivaGold,
                diameter = 44.dp,
                onValueChange = { onDelay(it * 1.5f) }
            )
            StudioRotaryKnob(
                label = "Глубина",
                value = ((amount + 1f) * 0.5f).coerceIn(0f, 1f),
                valueText = "${if (amount >= 0f) "+" else ""}${(amount * 100f).roundToInt()}%",
                accent = DivaWarmCopper,
                diameter = 44.dp,
                onValueChange = { onAmount(it * 2f - 1f) }
            )
        }
    }
}

@Composable
private fun DivaLedPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(28.dp)
            .liquidGlassCapsule(
                shape = RoundedCornerShape(10.dp),
                accent = accent,
                selected = selected
            )
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
