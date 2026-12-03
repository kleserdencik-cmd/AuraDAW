package com.example.plugins.wavetable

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
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private val WaveCyan = Color(0xFF38BDF8)
private val WaveViolet = Color(0xFFA78BFA)
private val WaveEmerald = Color(0xFF34D399)
private val WaveAmber = Color(0xFFFBBF24)

/**
 * Flagship bespoke Vital / Liquid Glass full-screen editor for **AuraWave** (`aura_wave`).
 * Registered in [com.example.plugins.ui.PluginCustomUiRegistry].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraWaveScreen(ctx: PluginUiContext) {
    val params = ctx.params
    val trackId = ctx.trackId

    var selectedTab by remember { mutableIntStateOf(0) }
    var showPresetBrowser by remember { mutableStateOf(false) }
    var selectedPresetCategory by remember { mutableStateOf<AuraWavePresetCategory?>(null) }

    val activePresetIndex = remember(ctx.presetId) {
        AuraWavePresets.allPresets.indexOfFirst { it.id == ctx.presetId }
    }
    val activeEntry = remember(ctx.presetId) {
        AuraWavePresets.entryOf(ctx.presetId)
    }

    // Undo history stack for 🎲 Mutate (up to 16 snapshots)
    val mutateUndoStack = remember(trackId) { mutableStateListOf<Map<String, Float>>() }

    fun p(key: String, fallback: Float = AuraWaveParams.defaultParams()[key] ?: 0f): Float =
        params[key] ?: fallback

    fun applyBatch(next: Map<String, Float>) {
        val batchCb = ctx.onBatchParamsChange
        if (batchCb != null) {
            batchCb(next)
        } else {
            next.forEach { (k, v) -> ctx.onParamChange(k, v) }
        }
    }

    val activePresetName = remember(ctx.presetId, ctx.libraryPath) {
        val factory = AuraWavePresets.allPresets.firstOrNull { it.id == ctx.presetId }?.name
        when {
            factory != null -> factory
            !ctx.libraryPath.isNullOrBlank() -> File(ctx.libraryPath).nameWithoutExtension
            !ctx.presetId.isNullOrBlank() -> ctx.presetId
            else -> "Init Wave"
        }
    }

    // Resolve Osc 1 / Osc 2 wavetable for real-time 2D/3D Canvas visualization
    val osc1Table = remember(ctx.libraryPath, p(AuraWaveParams.OSC1_WT).roundToInt()) {
        val lib = ctx.libraryPath
        val custom = when {
            lib != null && lib.lowercase().endsWith(".wav") -> AuraWavetableBank.getCustom(lib)
            lib != null && lib.lowercase().endsWith(".vital") -> AuraWavetableBank.getCustom("$lib#osc1")
            else -> null
        }
        custom ?: AuraWavetableBank.getBuiltin(p(AuraWaveParams.OSC1_WT).roundToInt())
    }
    val osc2Table = remember(ctx.libraryPath, p(AuraWaveParams.OSC2_WT).roundToInt()) {
        val lib = ctx.libraryPath
        val custom = if (lib != null && lib.lowercase().endsWith(".vital")) {
            AuraWavetableBank.getCustom("$lib#osc2")
        } else null
        custom ?: AuraWavetableBank.getBuiltin(p(AuraWaveParams.OSC2_WT).roundToInt())
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aurawave_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ========================== TOP CONTROL STRIP ==========================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = WaveCyan, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Prev / Active Preset Browser / Next Stepper (30 Factory Presets)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = WaveCyan)
                            .appleBouncyClick {
                                val list = AuraWavePresets.allPresets
                                val nextIdx = if (activePresetIndex <= 0) list.lastIndex else activePresetIndex - 1
                                ctx.onSelectPreset(list[nextIdx])
                            }
                            .testTag("aurawave_preset_prev_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronLeft,
                            contentDescription = "Предыдущий пресет",
                            tint = WaveCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = WaveCyan)
                            .appleBouncyClick { showPresetBrowser = true }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("aurawave_preset_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = WaveCyan, modifier = Modifier.size(15.dp))
                        if (activeEntry != null) {
                            val colAccent = if (activeEntry.collection == AuraWavePresetCategory.CLASSICS) WaveAmber else WaveViolet
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colAccent)
                            )
                        }
                        Text(
                            text = "$activePresetName ▾",
                            color = StudioTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = WaveCyan)
                            .appleBouncyClick {
                                val list = AuraWavePresets.allPresets
                                val nextIdx = if (activePresetIndex < 0 || activePresetIndex >= list.lastIndex) 0 else activePresetIndex + 1
                                ctx.onSelectPreset(list[nextIdx])
                            }
                            .testTag("aurawave_preset_next_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = "Следующий пресет",
                            tint = WaveCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if (showPresetBrowser) {
                    val filteredPresets = remember(selectedPresetCategory) {
                        AuraWavePresets.filterByCategory(selectedPresetCategory)
                    }
                    StudioGlassAlertDialog(
                        onDismissRequest = { showPresetBrowser = false },
                        accentRim = WaveCyan,
                        maxWidth = 560.dp,
                        title = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = WaveCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "AuraWave · 30 пресетов",
                                        color = StudioTextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                }
                                Text(
                                    text = "${filteredPresets.size} / ${AuraWavePresets.allPresets.size}",
                                    style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                                    color = WaveCyan,
                                    modifier = Modifier
                                        .liquidGlassCapsule(selected = true, accent = WaveCyan)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        },
                        text = {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Category Filter Chips: Все + 6 requested categories
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val allSelected = selectedPresetCategory == null
                                    Text(
                                        text = "Все (${AuraWavePresets.allPresets.size})",
                                        color = if (allSelected) WaveCyan else StudioTextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (allSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier
                                            .liquidGlassCapsule(selected = allSelected, accent = WaveCyan)
                                            .appleBouncyClick { selectedPresetCategory = null }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                            .testTag("aurawave_cat_ALL")
                                    )
                                    AuraWavePresetCategory.entries.forEach { cat ->
                                        val isSelected = selectedPresetCategory == cat
                                        val count = remember(cat) { AuraWavePresets.filterByCategory(cat).size }
                                        val chipAccent = when (cat) {
                                            AuraWavePresetCategory.CLASSICS -> WaveAmber
                                            AuraWavePresetCategory.TIKTOK -> WaveViolet
                                            AuraWavePresetCategory.BASS -> WaveEmerald
                                            AuraWavePresetCategory.LEADS -> WaveCyan
                                            AuraWavePresetCategory.PADS -> StudioAapPurple
                                            AuraWavePresetCategory.KEYS -> StudioSoloAmber
                                        }
                                        Text(
                                            text = "${cat.label} ($count)",
                                            color = if (isSelected) chipAccent else StudioTextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            modifier = Modifier
                                                .liquidGlassCapsule(selected = isSelected, accent = chipAccent)
                                                .appleBouncyClick { selectedPresetCategory = cat }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                                .testTag("aurawave_cat_${cat.name}")
                                        )
                                    }
                                }

                                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 360.dp)
                                        .testTag("aurawave_preset_list"),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    itemsIndexed(
                                        items = filteredPresets,
                                        key = { _, entry -> entry.preset.id }
                                    ) { _, entry ->
                                        val isCurrent = entry.preset.id == ctx.presetId
                                        val isClassic = entry.collection == AuraWavePresetCategory.CLASSICS
                                        val colAccent = if (isClassic) WaveAmber else WaveViolet
                                        val colTag = if (isClassic) "Классика" else "TikTok 26"
                                        val presetNum = remember(entry.preset.id) {
                                            AuraWavePresets.allPresets.indexOfFirst { it.id == entry.preset.id } + 1
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .liquidGlassCard(
                                                    cornerRadius = 12.dp,
                                                    accent = if (isCurrent) WaveCyan else colAccent,
                                                    highlighted = isCurrent
                                                )
                                                .appleBouncyClick {
                                                    ctx.onSelectPreset(entry.preset)
                                                    showPresetBrowser = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                                .testTag("aurawave_preset_item_${entry.preset.id}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = presetNum.toString().padStart(2, '0'),
                                                style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (isCurrent) WaveCyan else StudioTextMuted
                                            )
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
                                                        color = if (isCurrent) WaveCyan else StudioTextPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (isCurrent) {
                                                        Icon(
                                                            Icons.Default.Check,
                                                            contentDescription = "Активный пресет",
                                                            tint = WaveCyan,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = entry.description,
                                                    color = StudioTextSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Column(
                                                horizontalAlignment = Alignment.End,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = colTag,
                                                    color = colAccent,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(colAccent.copy(alpha = 0.16f))
                                                        .border(0.75.dp, colAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                                Text(
                                                    text = entry.typeBadge,
                                                    color = StudioTextSecondary,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(Color.White.copy(alpha = 0.06f))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Text(
                                text = "Готово",
                                color = WaveCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = true, accent = WaveCyan)
                                    .appleBouncyClick { showPresetBrowser = false }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .testTag("aurawave_preset_browser_close")
                            )
                        }
                    )
                }

                // 🎲 Mutate button
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = true, accent = WaveViolet)
                        .appleBouncyClick {
                            if (mutateUndoStack.size >= 16) mutateUndoStack.removeAt(0)
                            mutateUndoStack.add(LinkedHashMap(params))
                            applyBatch(AuraWaveMutator.mutate(params))
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                        .testTag("aurawave_mutate_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.Casino, contentDescription = "Mutate", tint = WaveViolet, modifier = Modifier.size(15.dp))
                    Text("🎲 Mutate", color = StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                // Undo Mutate button
                if (mutateUndoStack.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(accent = WaveViolet)
                            .appleBouncyClick {
                                val prev = mutateUndoStack.removeAt(mutateUndoStack.lastIndex)
                                applyBatch(prev)
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp)
                            .testTag("aurawave_mutate_undo_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Отменить мутацию", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                        Text("Отмена", color = StudioTextSecondary, fontSize = 11.sp)
                    }
                }

                // + .vital import
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(accent = WaveEmerald)
                        .appleBouncyClick {
                            if (trackId != null) ctx.onRequestImportVital?.invoke(trackId)
                                ?: ctx.onRequestImportLibrary?.invoke()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                        .testTag("aurawave_import_vital_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, tint = WaveEmerald, modifier = Modifier.size(14.dp))
                    Text("+ .vital", color = WaveEmerald, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // + .wav wavetable import
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(accent = WaveAmber)
                        .appleBouncyClick {
                            if (trackId != null) ctx.onRequestImportWavetable?.invoke(trackId)
                                ?: ctx.onRequestImportLibrary?.invoke()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                        .testTag("aurawave_import_wav_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.AudioFile, contentDescription = null, tint = WaveAmber, modifier = Modifier.size(14.dp))
                    Text("+ .wav таблица", color = WaveAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Poly / Mono toggle
                val isMono = p(AuraWaveParams.MONO_MODE) >= 0.5f
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = isMono, accent = StudioSoloAmber)
                        .appleBouncyClick {
                            ctx.onParamChange(AuraWaveParams.MONO_MODE, if (isMono) 0f else 1f)
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("aurawave_mono_toggle")
                ) {
                    Text(
                        text = if (isMono) "MONO LEGATO" else "POLY 12v",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (isMono) StudioSoloAmber else StudioTextPrimary
                    )
                }

                // Audition chord button
                if (trackId != null && ctx.onAuditionChord != null) {
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = StudioPlayGreen)
                            .appleBouncyClick { ctx.onAuditionChord.invoke(trackId) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("aurawave_audition_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Прослушать", tint = StudioPlayGreen, modifier = Modifier.size(15.dp))
                        Text("Тест", color = StudioPlayGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Secondary strip: Glide slider + Active external file badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("GLIDE", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioTextSecondary)
                    val glide = p(AuraWaveParams.GLIDE)
                    Slider(
                        value = glide,
                        onValueChange = { ctx.onParamChange(AuraWaveParams.GLIDE, it) },
                        modifier = Modifier.weight(1f).height(26.dp),
                        colors = SliderDefaults.colors(thumbColor = WaveCyan, activeTrackColor = WaveCyan)
                    )
                    Text("${(glide * 100f).roundToInt()}%", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = WaveCyan)
                }

                if (!ctx.libraryPath.isNullOrBlank()) {
                    val fileName = remember(ctx.libraryPath) { File(ctx.libraryPath).name }
                    Surface(
                        color = WaveEmerald.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Импорт: $fileName",
                            color = WaveEmerald,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // ========================== SECTION TABS ==========================
        WavePillRow(
            options = listOf("Осцилляторы", "Фильтр и Мод", "FX"),
            selectedIndex = selectedTab,
            onSelect = { idx -> selectedTab = idx },
            accent = WaveCyan,
            modifier = Modifier.fillMaxWidth().testTag("aurawave_section_tabs")
        )

        // ========================== TAB CONTENT ==========================
        when (selectedTab) {
            0 -> OscillatorsTab(
                p = ::p,
                osc1Table = osc1Table,
                osc2Table = osc2Table,
                onParamChange = ctx.onParamChange
            )
            1 -> FilterAndModTab(
                p = ::p,
                params = params,
                onParamChange = ctx.onParamChange,
                onBatchChange = ::applyBatch
            )
            else -> FxTab(
                p = ::p,
                onParamChange = ctx.onParamChange
            )
        }
    }
}

// =========================================================================
// TAB 1: OSCILLATORS (OSC 1, OSC 2, SUB + NOISE)
// =========================================================================

@Composable
private fun OscillatorsTab(
    p: (String, Float) -> Float,
    osc1Table: MipMappedWavetable,
    osc2Table: MipMappedWavetable,
    onParamChange: (String, Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 680.dp
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OscillatorCard(
                        oscNum = 1,
                        table = osc1Table,
                        accent = WaveCyan,
                        p = p,
                        onParamChange = onParamChange,
                        modifier = Modifier.weight(1f)
                    )
                    OscillatorCard(
                        oscNum = 2,
                        table = osc2Table,
                        accent = WaveViolet,
                        p = p,
                        onParamChange = onParamChange,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OscillatorCard(
                        oscNum = 1,
                        table = osc1Table,
                        accent = WaveCyan,
                        p = p,
                        onParamChange = onParamChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OscillatorCard(
                        oscNum = 2,
                        table = osc2Table,
                        accent = WaveViolet,
                        p = p,
                        onParamChange = onParamChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Sub Oscillator + Noise Generator Card
        SubAndNoiseCard(p = p, onParamChange = onParamChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OscillatorCard(
    oscNum: Int,
    table: MipMappedWavetable,
    accent: Color,
    p: (String, Float) -> Float,
    onParamChange: (String, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val isOsc1 = oscNum == 1
    val onKey = if (isOsc1) AuraWaveParams.OSC1_ON else AuraWaveParams.OSC2_ON
    val wtKey = if (isOsc1) AuraWaveParams.OSC1_WT else AuraWaveParams.OSC2_WT
    val posKey = if (isOsc1) AuraWaveParams.OSC1_POS else AuraWaveParams.OSC2_POS
    val octKey = if (isOsc1) AuraWaveParams.OSC1_OCT else AuraWaveParams.OSC2_OCT
    val semiKey = if (isOsc1) AuraWaveParams.OSC1_SEMI else AuraWaveParams.OSC2_SEMI
    val uniKey = if (isOsc1) AuraWaveParams.OSC1_UNI else AuraWaveParams.OSC2_UNI
    val detKey = if (isOsc1) AuraWaveParams.OSC1_DETUNE else AuraWaveParams.OSC2_DETUNE
    val sprKey = if (isOsc1) AuraWaveParams.OSC1_SPREAD else AuraWaveParams.OSC2_SPREAD
    val warpModeKey = if (isOsc1) AuraWaveParams.OSC1_WARP_MODE else AuraWaveParams.OSC2_WARP_MODE
    val warpKey = if (isOsc1) AuraWaveParams.OSC1_WARP else AuraWaveParams.OSC2_WARP
    val lvlKey = if (isOsc1) AuraWaveParams.OSC1_LEVEL else AuraWaveParams.OSC2_LEVEL
    val panKey = if (isOsc1) AuraWaveParams.OSC1_PAN else AuraWaveParams.OSC2_PAN

    val enabled = p(onKey, if (isOsc1) 1f else 0f) >= 0.5f
    val wtIdx = p(wtKey, if (isOsc1) 0f else 1f).roundToInt().coerceIn(0, AuraWavetableBank.BUILTIN_COUNT - 1)
    val pos = p(posKey, 0.3f)
    val oct = p(octKey, 0f).roundToInt()
    val semi = p(semiKey, 0f).roundToInt()
    val uni = p(uniKey, 1f).roundToInt().coerceIn(1, 7)
    val detune = p(detKey, 0.2f)
    val spread = p(sprKey, 0.7f)
    val warpMode = p(warpModeKey, 0f).roundToInt().coerceIn(0, AuraWaveParams.WARP_MODES.lastIndex)
    val warpAmt = p(warpKey, 0f)
    val level = p(lvlKey, if (isOsc1) 0.8f else 0.4f)
    val pan = p(panKey, 0f)

    var showWtMenu by remember { mutableStateOf(false) }
    var showWarpMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .liquidGlassCard(cornerRadius = 16.dp, accent = accent, highlighted = enabled)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header: Power + Title + Wavetable picker + Oct/Semi steppers
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .liquidGlassCapsule(selected = enabled, accent = accent)
                    .appleBouncyClick { onParamChange(onKey, if (enabled) 0f else 1f) }
                    .testTag("aurawave_osc${oscNum}_power"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = "OSC $oscNum", tint = if (enabled) accent else StudioTextMuted, modifier = Modifier.size(16.dp))
            }

            Text("OSC $oscNum", color = StudioTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)

            // Wavetable dropdown
            Box(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCapsule(accent = accent)
                        .appleBouncyClick { showWtMenu = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("aurawave_osc${oscNum}_wt_btn")
                ) {
                    Text(
                        text = "${table.name} ▾",
                        color = StudioTextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StudioGlassDropdownMenu(
                    expanded = showWtMenu,
                    onDismissRequest = { showWtMenu = false },
                    title = "Волновая таблица OSC $oscNum",
                    accentRim = accent
                ) {
                    AuraWavetableBank.BUILTIN_NAMES.forEachIndexed { idx, name ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (idx == wtIdx) "$name ✓" else name,
                                    color = if (idx == wtIdx) accent else StudioTextPrimary,
                                    fontSize = 12.sp
                                )
                            },
                            onClick = {
                                onParamChange(wtKey, idx.toFloat())
                                showWtMenu = false
                            }
                        )
                    }
                }
            }

            // Octave chip (-2..+2)
            MiniStepperChip(
                label = "OCT",
                valueText = if (oct >= 0) "+$oct" else "$oct",
                accent = accent,
                onDec = { onParamChange(octKey, (oct - 1).coerceIn(-2, 2).toFloat()) },
                onInc = { onParamChange(octKey, (oct + 1).coerceIn(-2, 2).toFloat()) }
            )
            // Semitone chip (-12..+12)
            MiniStepperChip(
                label = "ST",
                valueText = if (semi >= 0) "+$semi" else "$semi",
                accent = accent,
                onDec = { onParamChange(semiKey, (semi - 1).coerceIn(-12, 12).toFloat()) },
                onInc = { onParamChange(semiKey, (semi + 1).coerceIn(-12, 12).toFloat()) }
            )
        }

        // Interactive 2D/3D Wavetable Canvas
        Wavetable3DVisualizer(
            table = table,
            position = pos,
            warpMode = warpMode,
            warpAmount = warpAmt,
            accent = accent,
            enabled = enabled,
            onPositionChange = { onParamChange(posKey, it) },
            testTag = "aurawave_osc${oscNum}_canvas"
        )

        // Unison + Warp Mode Selector Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniStepperChip(
                label = "UNISON",
                valueText = "${uni}v",
                accent = accent,
                onDec = { onParamChange(uniKey, (uni - 1).coerceIn(1, 7).toFloat()) },
                onInc = { onParamChange(uniKey, (uni + 1).coerceIn(1, 7).toFloat()) }
            )

            Box(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCapsule(selected = warpMode > 0, accent = accent)
                        .appleBouncyClick { showWarpMenu = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Warp: ${AuraWaveParams.WARP_MODES[warpMode]} ▾",
                        color = if (warpMode > 0) accent else StudioTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                StudioGlassDropdownMenu(
                    expanded = showWarpMenu,
                    onDismissRequest = { showWarpMenu = false },
                    title = "Warp · OSC $oscNum",
                    accentRim = accent
                ) {
                    AuraWaveParams.WARP_MODES.forEachIndexed { idx, label ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (idx == warpMode) "$label ✓" else label,
                                    color = if (idx == warpMode) accent else StudioTextPrimary,
                                    fontSize = 12.sp
                                )
                            },
                            onClick = {
                                onParamChange(warpModeKey, idx.toFloat())
                                showWarpMenu = false
                            }
                        )
                    }
                }
            }
        }

        // Core Oscillator Knobs
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StudioRotaryKnob("WT Pos", pos, "${(pos * 100).roundToInt()}%", accent, 58.dp) {
                onParamChange(posKey, it)
            }
            StudioRotaryKnob("Warp", warpAmt, "${(warpAmt * 100).roundToInt()}%", accent, 58.dp) {
                onParamChange(warpKey, it)
            }
            StudioRotaryKnob("Detune", detune, "${(detune * 100).roundToInt()}%", accent, 58.dp) {
                onParamChange(detKey, it)
            }
            StudioRotaryKnob("Spread", spread, "${(spread * 100).roundToInt()}%", accent, 58.dp) {
                onParamChange(sprKey, it)
            }
            StudioRotaryKnob("Level", level, "${(level * 100).roundToInt()}%", accent, 58.dp) {
                onParamChange(lvlKey, it)
            }
            StudioRotaryKnob(
                label = "Pan",
                value = (pan + 1f) * 0.5f,
                valueText = when {
                    abs(pan) < 0.05f -> "C"
                    pan < 0f -> "L${(-pan * 100).roundToInt()}"
                    else -> "R${(pan * 100).roundToInt()}"
                },
                accent = accent,
                diameter = 58.dp
            ) {
                onParamChange(panKey, it * 2f - 1f)
            }
        }
    }
}

@Composable
private fun SubAndNoiseCard(
    p: (String, Float) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val subShape = p(AuraWaveParams.SUB_SHAPE, 0f).roundToInt().coerceIn(0, 3)
    val subOct = p(AuraWaveParams.SUB_OCT, -1f).roundToInt().coerceIn(-2, 0)
    val subLvl = p(AuraWaveParams.SUB_LEVEL, 0.28f)
    val noiseType = p(AuraWaveParams.NOISE_TYPE, 0f).roundToInt().coerceIn(0, 2)
    val noiseLvl = p(AuraWaveParams.NOISE_LEVEL, 0.05f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 16.dp, accent = WaveEmerald)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("SUB OSCILLATOR & NOISE", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = WaveEmerald)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WavePillRow(
                    options = AuraWaveParams.SUB_SHAPES,
                    selectedIndex = subShape,
                    onSelect = { idx -> onParamChange(AuraWaveParams.SUB_SHAPE, idx.toFloat()) },
                    accent = WaveEmerald
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniStepperChip(
                        label = "SUB OCT",
                        valueText = "$subOct",
                        accent = WaveEmerald,
                        onDec = { onParamChange(AuraWaveParams.SUB_OCT, (subOct - 1).coerceIn(-2, 0).toFloat()) },
                        onInc = { onParamChange(AuraWaveParams.SUB_OCT, (subOct + 1).coerceIn(-2, 0).toFloat()) }
                    )
                    WavePillRow(
                        options = AuraWaveParams.NOISE_TYPES,
                        selectedIndex = noiseType,
                        onSelect = { idx -> onParamChange(AuraWaveParams.NOISE_TYPE, idx.toFloat()) },
                        accent = WaveAmber,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            StudioRotaryKnob("Sub", subLvl, "${(subLvl * 100).roundToInt()}%", WaveEmerald, 56.dp) {
                onParamChange(AuraWaveParams.SUB_LEVEL, it)
            }
            StudioRotaryKnob("Noise", noiseLvl, "${(noiseLvl * 100).roundToInt()}%", WaveAmber, 56.dp) {
                onParamChange(AuraWaveParams.NOISE_LEVEL, it)
            }
        }
    }
}

// =========================================================================
// TAB 2: FILTER, ENVELOPES, DRAWABLE LFO 1/2 & 6-SLOT MOD MATRIX
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterAndModTab(
    p: (String, Float) -> Float,
    params: Map<String, Float>,
    onParamChange: (String, Float) -> Unit,
    onBatchChange: (Map<String, Float>) -> Unit
) {
    val fltType = p(AuraWaveParams.FLT_TYPE, 1f).roundToInt().coerceIn(0, 4)
    val cutoff = p(AuraWaveParams.CUTOFF, 0.72f)
    val reso = p(AuraWaveParams.RESONANCE, 0.22f)
    val drive = p(AuraWaveParams.FLT_DRIVE, 0.18f)
    val keyTrack = p(AuraWaveParams.FLT_KEYTRACK, 0.30f)
    val env2Amt = p(AuraWaveParams.FLT_ENV2, 0.35f)

    var selectedEnv by remember { mutableIntStateOf(0) }
    var selectedLfo by remember { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Cytomic ZDF SVF Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = WaveCyan, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("CYTOMIC ZDF SVF FILTER", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = WaveCyan)
            WavePillRow(
                options = AuraWaveParams.FILTER_TYPES,
                selectedIndex = fltType,
                onSelect = { idx -> onParamChange(AuraWaveParams.FLT_TYPE, idx.toFloat()) },
                accent = WaveCyan,
                modifier = Modifier.fillMaxWidth()
            )
            SvfFilterResponseCanvas(
                filterType = fltType,
                cutoffNorm = cutoff,
                resonance = reso,
                drive = drive,
                accent = WaveCyan,
                onCutoffResoChange = { c, r ->
                    onParamChange(AuraWaveParams.CUTOFF, c)
                    onParamChange(AuraWaveParams.RESONANCE, r)
                }
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioRotaryKnob("Cutoff", cutoff, AuraWaveParams.formatCutoffHz(cutoff), WaveCyan, 60.dp) {
                    onParamChange(AuraWaveParams.CUTOFF, it)
                }
                StudioRotaryKnob("Reso", reso / 0.96f, "${(reso * 100).roundToInt()}%", WaveCyan, 60.dp) {
                    onParamChange(AuraWaveParams.RESONANCE, it * 0.96f)
                }
                StudioRotaryKnob("Drive", drive, "${(drive * 100).roundToInt()}%", WaveAmber, 60.dp) {
                    onParamChange(AuraWaveParams.FLT_DRIVE, it)
                }
                StudioRotaryKnob("KeyTrk", keyTrack, "${(keyTrack * 100).roundToInt()}%", WaveEmerald, 60.dp) {
                    onParamChange(AuraWaveParams.FLT_KEYTRACK, it)
                }
                StudioRotaryKnob(
                    label = "Env2→Cut",
                    value = (env2Amt + 1f) * 0.5f,
                    valueText = "${(env2Amt * 100).roundToInt()}%",
                    accent = WaveViolet,
                    diameter = 60.dp
                ) {
                    onParamChange(AuraWaveParams.FLT_ENV2, it * 2f - 1f)
                }
            }
        }

        // 2. Envelopes (Env 1 Amp / Env 2 Mod)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = WaveEmerald)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("ОГИБАЮЩИЕ (ADSR)", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = WaveEmerald)
                WavePillRow(
                    options = listOf("ENV 1 · AMP", "ENV 2 · MOD"),
                    selectedIndex = selectedEnv,
                    onSelect = { idx -> selectedEnv = idx },
                    accent = WaveEmerald
                )
            }
            val atkKey = if (selectedEnv == 0) AuraWaveParams.ENV1_ATK else AuraWaveParams.ENV2_ATK
            val decKey = if (selectedEnv == 0) AuraWaveParams.ENV1_DEC else AuraWaveParams.ENV2_DEC
            val susKey = if (selectedEnv == 0) AuraWaveParams.ENV1_SUS else AuraWaveParams.ENV2_SUS
            val relKey = if (selectedEnv == 0) AuraWaveParams.ENV1_REL else AuraWaveParams.ENV2_REL
            val atk = p(atkKey, 0.05f); val dec = p(decKey, 0.4f); val sus = p(susKey, 0.7f); val rel = p(relKey, 0.34f)

            AdsrCurveCanvas(
                attack = atk,
                decay = dec,
                sustain = sus,
                release = rel,
                accent = if (selectedEnv == 0) WaveEmerald else WaveViolet,
                label = if (selectedEnv == 0) "ENV 1 (AMP)" else "ENV 2 (MOD)"
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StudioRotaryKnob("Attack", atk, AuraWaveParams.formatEnvTime(atk, 4f), WaveEmerald, 58.dp) { onParamChange(atkKey, it) }
                StudioRotaryKnob("Decay", dec, AuraWaveParams.formatEnvTime(dec, 5f), WaveEmerald, 58.dp) { onParamChange(decKey, it) }
                StudioRotaryKnob("Sustain", sus, "${(sus * 100).roundToInt()}%", WaveEmerald, 58.dp) { onParamChange(susKey, it) }
                StudioRotaryKnob("Release", rel, AuraWaveParams.formatEnvTime(rel, 6f), WaveEmerald, 58.dp) { onParamChange(relKey, it) }
            }
        }

        // 3. Drawable LFO 1 & LFO 2 Editor
        val lfoNum = selectedLfo + 1
        val lfoShapeKey = if (selectedLfo == 0) AuraWaveParams.LFO1_SHAPE else AuraWaveParams.LFO2_SHAPE
        val lfoSyncKey = if (selectedLfo == 0) AuraWaveParams.LFO1_SYNC else AuraWaveParams.LFO2_SYNC
        val lfoRateKey = if (selectedLfo == 0) AuraWaveParams.LFO1_RATE else AuraWaveParams.LFO2_RATE
        val lfoTrigKey = if (selectedLfo == 0) AuraWaveParams.LFO1_TRIG else AuraWaveParams.LFO2_TRIG
        val lfoModKey = if (selectedLfo == 0) AuraWaveParams.LFO1_MOD else AuraWaveParams.LFO2_MOD
        val lfoAccent = if (selectedLfo == 0) WaveViolet else WaveAmber

        val lfoShape = p(lfoShapeKey, if (selectedLfo == 0) 0f else 1f).roundToInt().coerceIn(0, 6)
        val lfoSync = p(lfoSyncKey, 1f)
        val lfoRate = p(lfoRateKey, 0.43f)
        val lfoTrig = p(lfoTrigKey, 1f) >= 0.5f
        val lfoDepth = p(lfoModKey, 0.32f)

        val lfoCurvePoints = remember(selectedLfo, lfoShape, params) {
            val arr = FloatArray(64)
            if (lfoShape == 6) {
                var hasAny = false
                for (i in 0 until 64) {
                    val v = params[AuraWaveParams.lfoPointKey(lfoNum, i)]
                    if (v != null) hasAny = true
                    arr[i] = v ?: 0.5f
                }
                if (!hasAny) AuraWaveParams.fillLfoPresetCurve(0, arr)
            } else {
                AuraWaveParams.fillLfoPresetCurve(lfoShape, arr)
            }
            arr
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = lfoAccent)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("РИСУЕМЫЕ LFO (64 ТОЧКИ)", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = lfoAccent)
                WavePillRow(
                    options = listOf("LFO 1", "LFO 2"),
                    selectedIndex = selectedLfo,
                    onSelect = { idx -> selectedLfo = idx },
                    accent = lfoAccent
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AuraWaveParams.LFO_SHAPES.forEachIndexed { idx, name ->
                    val sel = idx == lfoShape
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = sel, accent = lfoAccent)
                            .appleBouncyClick { onParamChange(lfoShapeKey, idx.toFloat()) }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(name, color = if (sel) lfoAccent else StudioTextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            DrawableLfoCanvas(
                points = lfoCurvePoints,
                accent = lfoAccent,
                title = "LFO $lfoNum · ${AuraWaveParams.LFO_SHAPES[lfoShape]}",
                rateLabel = AuraWaveParams.formatLfoRate(lfoSync, lfoRate),
                onCurveDrawn = { drawn ->
                    val next = LinkedHashMap<String, Float>(params)
                    next[lfoShapeKey] = 6f // Custom
                    for (i in 0 until 64) {
                        next[AuraWaveParams.lfoPointKey(lfoNum, i)] = drawn[i]
                    }
                    onBatchChange(next)
                },
                testTag = "aurawave_lfo${lfoNum}_canvas"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = lfoSync >= 0.5f, accent = lfoAccent)
                            .appleBouncyClick { onParamChange(lfoSyncKey, if (lfoSync >= 0.5f) 0f else 1f) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (lfoSync >= 0.5f) "SYNC BPM" else "FREE Hz",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (lfoSync >= 0.5f) lfoAccent else StudioTextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = lfoTrig, accent = lfoAccent)
                            .appleBouncyClick { onParamChange(lfoTrigKey, if (lfoTrig) 0f else 1f) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (lfoTrig) "TRIGGER" else "FREE RUN",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (lfoTrig) lfoAccent else StudioTextSecondary
                        )
                    }
                }

                StudioRotaryKnob(
                    label = "Rate",
                    value = lfoRate,
                    valueText = AuraWaveParams.formatLfoRate(lfoSync, lfoRate),
                    accent = lfoAccent,
                    diameter = 62.dp
                ) { onParamChange(lfoRateKey, it) }

                StudioRotaryKnob(
                    label = "Depth",
                    value = lfoDepth,
                    valueText = "${(lfoDepth * 100).roundToInt()}%",
                    accent = lfoAccent,
                    diameter = 62.dp
                ) { onParamChange(lfoModKey, it) }
            }
        }

        // 4. 6-Slot Mod Matrix
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = StudioCyan)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("МАТРИЦА МОДУЛЯЦИИ (6 СЛОТОВ)", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = StudioCyan)
            for (slot in 1..AuraWaveParams.MOD_SLOT_COUNT) {
                ModMatrixSlotRow(
                    slot = slot,
                    srcIdx = p(AuraWaveParams.modSrcKey(slot), 0f).roundToInt().coerceIn(0, AuraWaveParams.MOD_SOURCES.lastIndex),
                    dstIdx = p(AuraWaveParams.modDstKey(slot), 3f).roundToInt().coerceIn(0, AuraWaveParams.MOD_DESTINATIONS.lastIndex),
                    amount = p(AuraWaveParams.modAmtKey(slot), 0f).coerceIn(-1f, 1f),
                    onSrcChange = { onParamChange(AuraWaveParams.modSrcKey(slot), it.toFloat()) },
                    onDstChange = { onParamChange(AuraWaveParams.modDstKey(slot), it.toFloat()) },
                    onAmtChange = { onParamChange(AuraWaveParams.modAmtKey(slot), it) }
                )
            }
        }
    }
}

@Composable
private fun ModMatrixSlotRow(
    slot: Int,
    srcIdx: Int,
    dstIdx: Int,
    amount: Float,
    onSrcChange: (Int) -> Unit,
    onDstChange: (Int) -> Unit,
    onAmtChange: (Float) -> Unit
) {
    var showSrcMenu by remember { mutableStateOf(false) }
    var showDstMenu by remember { mutableStateOf(false) }
    val active = srcIdx > 0 && abs(amount) > 0.005f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioLcdBg.copy(alpha = if (active) 0.92f else 0.55f))
            .border(1.dp, if (active) WaveCyan.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("M$slot", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = if (active) WaveCyan else StudioTextMuted)

        // Source Picker
        Box {
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(selected = srcIdx > 0, accent = WaveViolet)
                    .appleBouncyClick { showSrcMenu = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(AuraWaveParams.MOD_SOURCES[srcIdx], color = if (srcIdx > 0) StudioTextPrimary else StudioTextMuted, fontSize = 10.sp)
            }
            StudioGlassDropdownMenu(
                expanded = showSrcMenu,
                onDismissRequest = { showSrcMenu = false },
                title = "Источник M$slot",
                accentRim = WaveViolet
            ) {
                AuraWaveParams.MOD_SOURCES.forEachIndexed { idx, label ->
                    DropdownMenuItem(
                        text = { Text(label, fontSize = 12.sp, color = if (idx == srcIdx) WaveViolet else StudioTextPrimary) },
                        onClick = { onSrcChange(idx); showSrcMenu = false }
                    )
                }
            }
        }

        Text("→", color = StudioTextMuted, fontSize = 11.sp)

        // Destination Picker
        Box {
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(selected = active, accent = WaveCyan)
                    .appleBouncyClick { showDstMenu = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(AuraWaveParams.MOD_DESTINATIONS[dstIdx], color = if (active) WaveCyan else StudioTextSecondary, fontSize = 10.sp)
            }
            StudioGlassDropdownMenu(
                expanded = showDstMenu,
                onDismissRequest = { showDstMenu = false },
                title = "Цель M$slot",
                accentRim = WaveCyan
            ) {
                AuraWaveParams.MOD_DESTINATIONS.forEachIndexed { idx, label ->
                    DropdownMenuItem(
                        text = { Text(label, fontSize = 12.sp, color = if (idx == dstIdx) WaveCyan else StudioTextPrimary) },
                        onClick = { onDstChange(idx); showDstMenu = false }
                    )
                }
            }
        }

        // Bipolar Amount Slider (-1..+1)
        Slider(
            value = amount,
            onValueChange = onAmtChange,
            valueRange = -1f..1f,
            modifier = Modifier.weight(1f).height(24.dp),
            colors = SliderDefaults.colors(
                thumbColor = if (amount >= 0f) WaveCyan else WaveAmber,
                activeTrackColor = if (amount >= 0f) WaveCyan else WaveAmber
            )
        )

        Text(
            text = "${if (amount >= 0f) "+" else ""}${(amount * 100).roundToInt()}%",
            style = MonoReadoutSmall.copy(fontSize = 10.sp),
            color = if (active) StudioTextPrimary else StudioTextMuted,
            modifier = Modifier.width(38.dp)
        )
    }
}

// =========================================================================
// TAB 3: BUILT-IN FX RACK (HYPER/DIMENSION + DISTORTION + MASTER)
// =========================================================================

@Composable
private fun FxTab(
    p: (String, Float) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val hyperMix = p(AuraWaveParams.HYPER_MIX, 0.24f)
    val hyperDet = p(AuraWaveParams.HYPER_DETUNE, 0.35f)
    val hyperDim = p(AuraWaveParams.HYPER_DIM, 0.32f)

    val distType = p(AuraWaveParams.DIST_TYPE, 0f).roundToInt().coerceIn(0, 2)
    val distDrive = p(AuraWaveParams.DIST_DRIVE, 0.18f)
    val distMix = p(AuraWaveParams.DIST_MIX, 0.16f)
    val master = p(AuraWaveParams.MASTER_GAIN, 0.78f)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Hyper / Dimension Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = StudioAapPurple, highlighted = hyperMix > 0.02f || hyperDim > 0.02f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("HYPER / DIMENSION STEREO", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = WaveViolet)
                Text("4-Tap Chorus + Expander", fontSize = 10.sp, color = StudioTextMuted)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StudioRotaryKnob("Hyper Mix", hyperMix, "${(hyperMix * 100).roundToInt()}%", WaveViolet, 68.dp) {
                    onParamChange(AuraWaveParams.HYPER_MIX, it)
                }
                StudioRotaryKnob("Detune", hyperDet, "${(hyperDet * 100).roundToInt()}%", WaveViolet, 68.dp) {
                    onParamChange(AuraWaveParams.HYPER_DETUNE, it)
                }
                StudioRotaryKnob("Dimension", hyperDim, "${(hyperDim * 100).roundToInt()}%", WaveCyan, 68.dp) {
                    onParamChange(AuraWaveParams.HYPER_DIM, it)
                }
            }
        }

        // Distortion + Master Output Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = WaveAmber, highlighted = distMix > 0.02f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("DISTORTION & OUTPUT STAGE", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = WaveAmber)
            WavePillRow(
                options = AuraWaveParams.DIST_TYPES,
                selectedIndex = distType,
                onSelect = { idx -> onParamChange(AuraWaveParams.DIST_TYPE, idx.toFloat()) },
                accent = WaveAmber,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StudioRotaryKnob("Drive", distDrive, "${(distDrive * 100).roundToInt()}%", WaveAmber, 68.dp) {
                    onParamChange(AuraWaveParams.DIST_DRIVE, it)
                }
                StudioRotaryKnob("Dist Mix", distMix, "${(distMix * 100).roundToInt()}%", WaveAmber, 68.dp) {
                    onParamChange(AuraWaveParams.DIST_MIX, it)
                }
                StudioRotaryKnob("Master", master, "${(master * 100).roundToInt()}%", WaveEmerald, 68.dp) {
                    onParamChange(AuraWaveParams.MASTER_GAIN, it)
                }
            }
        }
    }
}

@Composable
private fun WavePillRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    LiquidSlidingPillRow(
        options = options,
        selectedIndex = selectedIndex,
        onSelect = { idx, _ -> onSelect(idx) },
        accent = accent,
        modifier = modifier
    ) { _, label, active ->
        Text(
            text = label,
            color = if (active) accent else StudioTextSecondary,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniStepperChip(
    label: String,
    valueText: String,
    accent: Color,
    onDec: () -> Unit,
    onInc: () -> Unit
) {
    Row(
        modifier = Modifier
            .liquidGlassCapsule(accent = accent)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "−",
            color = StudioTextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.appleBouncyClick(onClick = onDec).padding(horizontal = 3.dp)
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MonoReadoutSmall.copy(fontSize = 7.sp), color = StudioTextMuted)
            Text(valueText, style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = accent)
        }
        Text(
            text = "+",
            color = StudioTextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.appleBouncyClick(onClick = onInc).padding(horizontal = 3.dp)
        )
    }
}
