package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ExtendedFxConfig
import com.example.data.BusInsertFxSlot
import com.example.data.MidiFxSlot
import com.example.data.PluginControlSize
import com.example.data.ProjectSnapshot
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginPreset
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import com.example.plugins.effects.StudioEffectPlugins
import com.example.plugins.ui.PluginCustomUiRegistry
import com.example.plugins.ui.PluginDumpedMidiNote
import com.example.plugins.ui.PluginUiContext
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.LocalStudioBackdrop
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.liquidGlassDrawerSurface
import com.example.viewmodel.PluginDetailsTarget
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-width Modular Plug-in Details View:
 * - Resolves bespoke visual editor via [PluginCustomUiRegistry] when registered
 * - Automatically renders universal responsive parameter knobs/chips for any [AuraPluginDescriptor]
 * - Presets dropdown powered directly by descriptor.presets (+ Copy/Paste clipboard)
 * - External library loader bar for sampler/wavetable cartridges (`supportsExternalLibraries = true`)
 * - Side Chain picker for Track Audio FX + Bottom Mini Plug-in Tiles switcher bar
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginDetailsView(
    target: PluginDetailsTarget,
    snapshot: ProjectSnapshot,
    openedFromMixer: Boolean,
    controlSize: PluginControlSize,
    adaptiveLayout: Boolean,
    sectionOverlayVisible: Boolean,
    hasPresetClipboard: Boolean,
    onClose: () -> Unit,
    onSelectTarget: (PluginDetailsTarget) -> Unit,
    onSetControlSize: (PluginControlSize) -> Unit,
    onToggleAdaptiveLayout: () -> Unit,
    onToggleSectionOverlay: () -> Unit,
    onCopyPreset: (Float, Float, Float) -> Unit,
    onPastePreset: () -> Unit,
    onUpdateAudioFx: (TrackEffectEntity) -> Unit,
    onSetSideChain: (TrackEffectEntity, Long?, Int) -> Unit,
    onUpdateMidiFx: (Long, MidiFxSlot) -> Unit,
    onUpdateTrackSynth: (Long, (TrackEntity) -> TrackEntity) -> Unit,
    onUpdateAuxFx: (Int, BusInsertFxSlot) -> Unit,
    onUpdateOutputFx: (BusInsertFxSlot) -> Unit,
    onUpdateInstrumentParam: (Long, String, Float) -> Unit = { _, _, _ -> },
    onApplyInstrumentPreset: (Long, AuraPluginPreset) -> Unit = { _, _ -> },
    onUpdateEffectParam: (TrackEffectEntity, String, Float) -> Unit = { fx, id, v -> onUpdateAudioFx(fx.withParam(id, v)) },
    onApplyEffectPreset: (TrackEffectEntity, AuraPluginPreset) -> Unit = { fx, pr -> onUpdateAudioFx(fx.withParams(pr.params).copy(presetName = pr.name)) },
    onOpenPluginLibrary: (PluginKind, Long, Long?) -> Unit = { _, _, _ -> },
    onRequestImportSample: (Long) -> Unit = {},
    sustainHoldActive: Boolean = false,
    onSelectLibraryAndPreset: (Long, String, String) -> Unit = { _, _, _ -> },
    onAuditionChord: (Long) -> Unit = {},
    onAuditionNote: (Long, Int) -> Unit = { _, _ -> },
    onLiveNoteOn: (Long, Int, Int) -> Unit = { _, _, _ -> },
    onLiveNoteOff: (Long, Int) -> Unit = { _, _ -> },
    onDumpMidiNotes: (Long, List<PluginDumpedMidiNote>, Double, String) -> Unit = { _, _, _, _ -> },
    onToggleSustainHold: (Long, Boolean) -> Unit = { _, _ -> },
    onRequestImportSf2: (Long) -> Unit = {},
    onRequestImportSfzFolder: (Long) -> Unit = {},
    onRequestImportSfzZip: (Long) -> Unit = {},
    onUpdateInstrumentParamsBatch: (Long, Map<String, Float>) -> Unit = { _, _ -> },
    onRequestImportVital: (Long) -> Unit = {},
    onRequestImportWavetable: (Long) -> Unit = {},
    onOpenVocalPitchEditor: (Long) -> Unit = {},
    extendedFxConfigs: Map<Long, ExtendedFxConfig> = emptyMap(),
    onUpdateExtendedFxConfig: (Long, ExtendedFxConfig, (ExtendedFxConfig) -> ExtendedFxConfig) -> Unit = { _, _, _ -> }
) {
    var showPresetsMenu by remember { mutableStateOf(false) }
    var showViewMenu by remember { mutableStateOf(false) }
    var showSideChainDialog by remember { mutableStateOf(false) }

    val resolvedTrack = when (target) {
        is PluginDetailsTarget.TrackAudioFx -> snapshot.tracks.firstOrNull { it.track.id == target.trackId }
        is PluginDetailsTarget.TrackMidiFx -> snapshot.tracks.firstOrNull { it.track.id == target.trackId }
        is PluginDetailsTarget.TrackInstrument -> snapshot.tracks.firstOrNull { it.track.id == target.trackId }
        else -> null
    }
    val audioFx = (target as? PluginDetailsTarget.TrackAudioFx)?.let { t ->
        resolvedTrack?.effects?.firstOrNull { it.id == t.effectId }
    }
    val midiFx = (target as? PluginDetailsTarget.TrackMidiFx)?.let { t ->
        resolvedTrack?.track?.let { tr -> MidiFxSlot.parseList(tr.midiFxJson).firstOrNull { it.id == t.midiFxId } }
    }
    val auxFx = (target as? PluginDetailsTarget.AuxAudioFx)?.let { t ->
        snapshot.auxBuses.firstOrNull { it.busIndex == t.busIndex }?.let { bus ->
            BusInsertFxSlot.parseList(bus.effectsJson).firstOrNull { it.id == t.slotId }
        }
    }
    val outputFx = (target as? PluginDetailsTarget.OutputAudioFx)?.let { t ->
        BusInsertFxSlot.parseList(snapshot.project.outputFxJson).firstOrNull { it.id == t.slotId }
    }

    val activeDescriptor: AuraPluginDescriptor?
    val activeParams: Map<String, Float>
    val title: String
    val categoryBadge: String
    val accentColor: Color
    val isEnabled: Boolean
    val presetLabel: String
    val legacyP1: Float
    val legacyP2: Float
    val legacyP3: Float

    when {
        audioFx != null -> {
            val desc = audioFx.descriptor()
            activeDescriptor = desc
            activeParams = audioFx.paramsMap()
            title = desc.name
            categoryBadge = desc.badge
            accentColor = Color(desc.accentColor)
            isEnabled = audioFx.isEnabled
            presetLabel = audioFx.presetName
            legacyP1 = audioFx.param1; legacyP2 = audioFx.param2; legacyP3 = audioFx.param3
        }
        midiFx != null -> {
            activeDescriptor = null
            activeParams = emptyMap()
            title = midiFx.type.displayName
            categoryBadge = "MIDI FX"
            accentColor = StudioPlayGreen
            isEnabled = midiFx.isEnabled
            presetLabel = midiFx.presetName
            legacyP1 = midiFx.param1; legacyP2 = midiFx.param2; legacyP3 = midiFx.param3
        }
        auxFx != null && target is PluginDetailsTarget.AuxAudioFx -> {
            val desc = auxFx.descriptor()
            activeDescriptor = desc
            activeParams = auxFx.paramsMap()
            title = "${desc.name} (Bus ${target.busIndex})"
            categoryBadge = desc.badge
            accentColor = Color(desc.accentColor)
            isEnabled = auxFx.isEnabled
            presetLabel = auxFx.presetName
            legacyP1 = auxFx.param1; legacyP2 = auxFx.param2; legacyP3 = auxFx.param3
        }
        outputFx != null -> {
            val desc = outputFx.descriptor()
            activeDescriptor = desc
            activeParams = outputFx.paramsMap()
            title = "${desc.name} (Master Out)"
            categoryBadge = desc.badge
            accentColor = Color(desc.accentColor)
            isEnabled = outputFx.isEnabled
            presetLabel = outputFx.presetName
            legacyP1 = outputFx.param1; legacyP2 = outputFx.param2; legacyP3 = outputFx.param3
        }
        target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null -> {
            val tr = resolvedTrack.track
            val desc = tr.instrumentDescriptor()
            activeDescriptor = desc
            activeParams = tr.instrumentParamsMap()
            title = desc.name
            categoryBadge = desc.badge
            accentColor = Color(desc.accentColor)
            isEnabled = tr.isEnabled
            presetLabel = if (tr.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER) {
                desc.presets.firstOrNull { preset ->
                    preset.params.isNotEmpty() && preset.params.all { (k, v) ->
                        kotlin.math.abs((activeParams[k] ?: Float.NaN) - v) < 0.015f
                    }
                }?.name ?: tr.instrumentPresetId?.takeIf { it.contains(':') }?.let { "SF2 $it" } ?: "Custom"
            } else {
                desc.presets.firstOrNull { it.id == tr.instrumentPresetId }?.name ?: "Custom"
            }
            val q = desc.quickTileParams()
            legacyP1 = q.getOrNull(0)?.let { activeParams[it.id] } ?: 0.5f
            legacyP2 = q.getOrNull(1)?.let { activeParams[it.id] } ?: 0.5f
            legacyP3 = q.getOrNull(2)?.let { activeParams[it.id] } ?: 0.5f
        }
        else -> {
            onClose()
            return
        }
    }

    val resolvedFxSlotId: Long? = when {
        audioFx != null -> audioFx.id
        auxFx != null && target is PluginDetailsTarget.AuxAudioFx -> {
            val list = snapshot.auxBuses.firstOrNull { it.busIndex == target.busIndex }
                ?.let { BusInsertFxSlot.parseList(it.effectsJson) }.orEmpty()
            val idx = list.indexOfFirst { it.id == auxFx.id }.coerceAtLeast(0)
            (target.busIndex * 1000L) + idx + 1L
        }
        outputFx != null -> {
            val list = BusInsertFxSlot.parseList(snapshot.project.outputFxJson)
            val idx = list.indexOfFirst { it.id == outputFx.id }.coerceAtLeast(0)
            900_000L + idx
        }
        else -> null
    }

    val applySingleParam: (String, Float) -> Unit = { paramId, rawVal ->
        when {
            audioFx != null -> onUpdateEffectParam(audioFx, paramId, rawVal)
            target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null ->
                onUpdateInstrumentParam(resolvedTrack.track.id, paramId, rawVal)
            auxFx != null && target is PluginDetailsTarget.AuxAudioFx ->
                onUpdateAuxFx(target.busIndex, auxFx.withParam(paramId, rawVal))
            outputFx != null ->
                onUpdateOutputFx(outputFx.withParam(paramId, rawVal))
        }
    }

    val applyBatchParams: ((Map<String, Float>) -> Unit)? = when {
        target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null -> { batch ->
            onUpdateInstrumentParamsBatch(resolvedTrack.track.id, batch)
        }
        audioFx != null -> { batch ->
            onUpdateAudioFx(audioFx.withParams(batch))
        }
        outputFx != null -> { batch ->
            onUpdateOutputFx(outputFx.withParams(batch))
        }
        auxFx != null && target is PluginDetailsTarget.AuxAudioFx -> { batch ->
            onUpdateAuxFx(target.busIndex, auxFx.withParams(batch))
        }
        else -> null
    }

    val applyPluginPreset: (AuraPluginPreset) -> Unit = { preset ->
        when {
            audioFx != null -> onApplyEffectPreset(audioFx, preset)
            target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null ->
                onApplyInstrumentPreset(resolvedTrack.track.id, preset)
            auxFx != null && target is PluginDetailsTarget.AuxAudioFx ->
                onUpdateAuxFx(target.busIndex, auxFx.withParams(preset.params, preset.name))
            outputFx != null ->
                onUpdateOutputFx(outputFx.withParams(preset.params, preset.name))
        }
    }

    val togglePower: () -> Unit = {
        when {
            audioFx != null -> onUpdateAudioFx(audioFx.copy(isBypassed = !audioFx.isBypassed))
            midiFx != null && target is PluginDetailsTarget.TrackMidiFx -> onUpdateMidiFx(target.trackId, midiFx.copy(isEnabled = !midiFx.isEnabled))
            auxFx != null && target is PluginDetailsTarget.AuxAudioFx -> onUpdateAuxFx(target.busIndex, auxFx.copy(isEnabled = !auxFx.isEnabled))
            outputFx != null -> onUpdateOutputFx(outputFx.copy(isEnabled = !outputFx.isEnabled))
            target is PluginDetailsTarget.TrackInstrument -> onUpdateTrackSynth(target.trackId) { it.copy(isEnabled = !it.isEnabled) }
        }
    }

    val knobDiameter: Dp = when (controlSize) {
        PluginControlSize.COMPACT -> 62.dp
        PluginControlSize.STANDARD -> 84.dp
        PluginControlSize.LARGE -> 108.dp
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .liquidGlassDrawerSurface(shape = RoundedCornerShape(16.dp), cornerRadius = 16.dp, accentRim = accentColor)
            .testTag("plugin_details_view")
    ) {
        CompositionLocalProvider(LocalStudioBackdrop provides null) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Details View Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassBar(accentTint = accentColor)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .liquidGlassCapsule()
                        .appleBouncyClick(onClick = onClose)
                        .testTag("plugin_details_back_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (openedFromMixer) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = if (openedFromMixer) "Закрыть" else "Назад к плиткам",
                        tint = StudioTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Power / Bypass toggle
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .liquidGlassCapsule(selected = isEnabled, accent = accentColor)
                        .appleBouncyClick(onClick = togglePower)
                        .testTag("plugin_details_power_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = "Питание плагина",
                        tint = if (isEnabled) accentColor else StudioTextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, color = StudioTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(color = accentColor.copy(alpha = 0.18f), shape = RoundedCornerShape(4.dp)) {
                            Text(categoryBadge, color = accentColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                    Text("Пресет: $presetLabel", color = StudioTextSecondary, fontSize = 10.sp)
                }

                // Swap / Change Plugin via Plugin Library
                if (target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null) {
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = accentColor)
                            .appleBouncyClick { onOpenPluginLibrary(PluginKind.INSTRUMENT, resolvedTrack.track.id, null) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("plugin_details_swap_instrument_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
                        Text("Сменить плагин", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else if (audioFx != null) {
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(accent = StudioCyan)
                            .appleBouncyClick { onOpenPluginLibrary(PluginKind.EFFECT, audioFx.trackId, audioFx.id) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("plugin_details_replace_fx_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                        Text("Заменить", color = StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Side Chain button (Audio FX only)
                if (audioFx != null) {
                    val hasSc = audioFx.sideChainSourceTrackId != null || audioFx.sideChainSourceBus > 0
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = hasSc, accent = StudioSoloAmber)
                            .appleBouncyClick { showSideChainDialog = true }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("plugin_sidechain_btn")
                    ) {
                        Text(
                            text = if (hasSc) "← Side Chain" else "Side Chain",
                            color = if (hasSc) StudioSoloAmber else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Presets dropdown
                Box {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(accent = accentColor)
                            .appleBouncyClick { showPresetsMenu = true }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("plugin_presets_btn")
                    ) {
                        Text(
                            text = "Пресеты ▾",
                            color = StudioTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    StudioGlassDropdownMenu(
                        expanded = showPresetsMenu,
                        onDismissRequest = { showPresetsMenu = false },
                        title = "Пресеты · $title",
                        accentRim = accentColor
                    ) {
                        val presets = activeDescriptor?.presets.orEmpty()
                        if (presets.isNotEmpty()) {
                            presets.forEach { pr ->
                                DropdownMenuItem(
                                    text = { Text(pr.name, fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = {
                                        applyPluginPreset(pr)
                                        showPresetsMenu = false
                                    }
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        }
                        DropdownMenuItem(
                            text = { Text("Копировать пресет", fontSize = 12.sp, color = StudioTextPrimary) },
                            onClick = { onCopyPreset(legacyP1, legacyP2, legacyP3); showPresetsMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Вставить пресет", fontSize = 12.sp, color = if (hasPresetClipboard) StudioCyan else StudioTextMuted) },
                            enabled = hasPresetClipboard,
                            onClick = { onPastePreset(); showPresetsMenu = false }
                        )
                    }
                }

                // View options menu (Control Size, Adaptive Layout, Section Overlay)
                Box {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassCapsule()
                            .appleBouncyClick { showViewMenu = true }
                            .testTag("plugin_view_options_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ViewModule, contentDescription = "Настройки вида", tint = StudioTextSecondary, modifier = Modifier.size(18.dp))
                    }
                    StudioGlassDropdownMenu(
                        expanded = showViewMenu,
                        onDismissRequest = { showViewMenu = false },
                        title = "Вид плагина",
                        accentRim = accentColor
                    ) {
                        PluginControlSize.entries.forEach { sz ->
                            DropdownMenuItem(
                                text = { Text("Размер: ${sz.label}${if (sz == controlSize) " ✓" else ""}", fontSize = 12.sp, color = StudioTextPrimary) },
                                onClick = { onSetControlSize(sz); showViewMenu = false }
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        DropdownMenuItem(
                            text = { Text("Адаптивный макет: ${if (adaptiveLayout) "Вкл ✓" else "Выкл"}", fontSize = 12.sp, color = StudioTextPrimary) },
                            onClick = { onToggleAdaptiveLayout(); showViewMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Оверлей секций: ${if (sectionOverlayVisible) "Вкл ✓" else "Выкл"}", fontSize = 12.sp, color = StudioTextPrimary) },
                            onClick = { onToggleSectionOverlay(); showViewMenu = false }
                        )
                    }
                }
            }

            if (sectionOverlayVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioPanel)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Main DSP", "Tone / Mod", "Output / Mix").forEach { sec ->
                        Surface(
                            color = accentColor.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))
                        ) {
                            Text(sec, color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    }
                }
            }

            // Main Editor Canvas: Custom Editor (from PluginCustomUiRegistry) + Universal Descriptor Controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val customReplacesUniversal = activeDescriptor != null &&
                    PluginCustomUiRegistry.replacesUniversalControls(activeDescriptor.id)

                // External library file bar for generic sampler/wavetable plugins without bespoke manager
                if (!customReplacesUniversal && activeDescriptor?.supportsExternalLibraries == true && target is PluginDetailsTarget.TrackInstrument && resolvedTrack != null) {
                    val tr = resolvedTrack.track
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioLcdBg)
                            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "БИБЛИОТЕКА (${activeDescriptor.supportedExtensions.joinToString(" · ")})",
                                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = accentColor
                            )
                            Text(
                                text = tr.instrumentLibraryPath?.substringAfterLast('/') ?: "Встроенный банк / файл не выбран",
                                color = StudioTextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { onRequestImportSample(tr.id) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("plugin_load_external_library_btn")
                        ) {
                            Icon(Icons.Default.AudioFile, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Загрузить файл…", fontSize = 11.sp, color = accentColor)
                        }
                    }
                }

                // 1. Bespoke custom editor if registered for this pluginId
                if (activeDescriptor != null) {
                    val customRenderer = PluginCustomUiRegistry.getRenderer(activeDescriptor.id)
                    if (customRenderer != null) {
                        val instTarget = target as? PluginDetailsTarget.TrackInstrument
                        customRenderer(
                            PluginUiContext(
                                descriptor = activeDescriptor,
                                params = activeParams,
                                trackId = resolvedTrack?.track?.id,
                                libraryPath = instTarget?.let { resolvedTrack?.track?.instrumentLibraryPath },
                                presetId = instTarget?.let { resolvedTrack?.track?.instrumentPresetId }
                                    ?: audioFx?.presetName
                                    ?: outputFx?.presetName
                                    ?: auxFx?.presetName,
                                sustainHoldActive = sustainHoldActive,
                                projectBpm = snapshot.project.bpm,
                                extendedFxSlotId = resolvedFxSlotId,
                                extendedFxConfig = resolvedFxSlotId?.let { extendedFxConfigs[it] },
                                onParamChange = applySingleParam,
                                onSelectPreset = applyPluginPreset,
                                onUpdateExtendedFxConfig = onUpdateExtendedFxConfig,
                                onRequestImportLibrary = instTarget?.let { t -> { onRequestImportSample(t.trackId) } },
                                onSelectLibraryAndPreset = instTarget?.let { t ->
                                    { libPath, prId -> onSelectLibraryAndPreset(t.trackId, libPath, prId) }
                                },
                                onAuditionChord = onAuditionChord,
                                onAuditionNote = onAuditionNote,
                                onLiveNoteOn = onLiveNoteOn,
                                onLiveNoteOff = onLiveNoteOff,
                                onDumpMidiNotes = onDumpMidiNotes,
                                onToggleSustainHold = onToggleSustainHold,
                                onRequestImportSf2 = onRequestImportSf2,
                                onRequestImportSfzFolder = onRequestImportSfzFolder,
                                onRequestImportSfzZip = onRequestImportSfzZip,
                                onBatchParamsChange = applyBatchParams,
                                onRequestImportVital = onRequestImportVital,
                                onRequestImportWavetable = onRequestImportWavetable,
                                onOpenVocalPitchEditor = onOpenVocalPitchEditor
                            )
                        )
                    }
                }

                // 2. Universal Controls: either Descriptor parameters or MIDI FX 3-knob layout
                if (activeDescriptor != null && !customReplacesUniversal) {
                    val discreteParams = activeDescriptor.parameters.filter { it.valueLabels.isNotEmpty() }
                    val continuousParams = activeDescriptor.parameters.filter { it.valueLabels.isEmpty() }

                    discreteParams.forEach { spec ->
                        val raw = activeParams[spec.id] ?: spec.defaultValue
                        DiscreteParamSelectorRow(
                            spec = spec,
                            rawValue = raw,
                            accent = accentColor,
                            onSelectValue = { next -> applySingleParam(spec.id, next) }
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        continuousParams.forEach { spec ->
                            val raw = activeParams[spec.id] ?: spec.defaultValue
                            StudioRotaryKnob(
                                label = spec.name,
                                value = spec.normalize(raw),
                                valueText = spec.formatValue(raw),
                                accent = accentColor,
                                diameter = knobDiameter,
                                onValueChange = { norm -> applySingleParam(spec.id, spec.denormalize(norm)) }
                            )
                        }
                    }
                } else if (midiFx != null && target is PluginDetailsTarget.TrackMidiFx) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioRotaryKnob(midiFx.type.p1Label, midiFx.param1, "${(midiFx.param1 * 100).roundToInt()}%", accentColor, knobDiameter) {
                            onUpdateMidiFx(target.trackId, midiFx.copy(param1 = it))
                        }
                        StudioRotaryKnob(midiFx.type.p2Label, midiFx.param2, "${(midiFx.param2 * 100).roundToInt()}%", accentColor, knobDiameter) {
                            onUpdateMidiFx(target.trackId, midiFx.copy(param2 = it))
                        }
                        StudioRotaryKnob(midiFx.type.p3Label, midiFx.param3, "${(midiFx.param3 * 100).roundToInt()}%", accentColor, knobDiameter) {
                            onUpdateMidiFx(target.trackId, midiFx.copy(param3 = it))
                        }
                    }
                }
            }

            // Bottom Mini Plug-in Tiles Switcher Bar
            if (resolvedTrack != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassBar(accentTint = accentColor)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = StudioTextMuted, modifier = Modifier.size(14.dp))
                    MidiFxSlot.parseList(resolvedTrack.track.midiFxJson).forEach { mfx ->
                        val active = target is PluginDetailsTarget.TrackMidiFx && target.midiFxId == mfx.id
                        MiniPluginTileChip(
                            label = mfx.type.shortLabel,
                            accent = StudioPlayGreen,
                            active = active,
                            enabled = mfx.isEnabled,
                            onClick = { onSelectTarget(PluginDetailsTarget.TrackMidiFx(resolvedTrack.track.id, mfx.id)) }
                        )
                    }
                    MiniPluginTileChip(
                        label = resolvedTrack.track.instrumentDisplayName,
                        accent = Color(resolvedTrack.track.instrumentDescriptor().accentColor),
                        active = target is PluginDetailsTarget.TrackInstrument,
                        enabled = resolvedTrack.track.isEnabled,
                        onClick = { onSelectTarget(PluginDetailsTarget.TrackInstrument(resolvedTrack.track.id)) }
                    )
                    resolvedTrack.effects.sortedBy { it.slotIndex }.forEach { fx ->
                        val fxDesc = fx.descriptor()
                        val active = target is PluginDetailsTarget.TrackAudioFx && target.effectId == fx.id
                        MiniPluginTileChip(
                            label = fxDesc.name,
                            accent = Color(fxDesc.accentColor),
                            active = active,
                            enabled = fx.isEnabled,
                            onClick = { onSelectTarget(PluginDetailsTarget.TrackAudioFx(resolvedTrack.track.id, fx.id)) }
                        )
                    }
                }
            } else if (outputFx != null) {
                val outSlots = BusInsertFxSlot.parseList(snapshot.project.outputFxJson)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassBar(accentTint = accentColor)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "MASTER OUT",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = StudioCyan
                    )
                    outSlots.forEach { slot ->
                        val slotDesc = slot.descriptor()
                        val active = target is PluginDetailsTarget.OutputAudioFx && target.slotId == slot.id
                        MiniPluginTileChip(
                            label = slotDesc.name,
                            accent = Color(slotDesc.accentColor),
                            active = active,
                            enabled = slot.isEnabled,
                            onClick = { onSelectTarget(PluginDetailsTarget.OutputAudioFx(slot.id)) }
                        )
                    }
                }
            }
        }
        }
    }

    // Searchable Side Chain Picker Dialog
    if (showSideChainDialog && audioFx != null) {
        var scSearch by remember { mutableStateOf("") }
        StudioGlassAlertDialog(
            onDismissRequest = { showSideChainDialog = false },
            accentRim = StudioSoloAmber,
            maxWidth = 440.dp,
            title = { Text("Источник Side Chain", color = StudioTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = scSearch,
                        onValueChange = { scSearch = it },
                        placeholder = { Text("Поиск дорожки или шины...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassCard(cornerRadius = 11.dp)
                            .appleBouncyClick {
                                onSetSideChain(audioFx, null, 0)
                                showSideChainDialog = false
                            }
                            .padding(10.dp)
                    ) {
                        Text("Выкл", color = StudioTextSecondary, fontSize = 12.sp)
                    }
                    snapshot.tracks
                        .filter { it.track.id != audioFx.trackId && (scSearch.isBlank() || it.track.name.contains(scSearch, true)) }
                        .take(8)
                        .forEach { tw ->
                            val selected = audioFx.sideChainSourceTrackId == tw.track.id
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassCard(cornerRadius = 11.dp, accent = StudioSoloAmber, highlighted = selected)
                                    .appleBouncyClick {
                                        onSetSideChain(audioFx, tw.track.id, 0)
                                        showSideChainDialog = false
                                    }
                                    .padding(10.dp)
                            ) {
                                Text("Дорожка: ${tw.track.name}", color = StudioTextPrimary, fontSize = 12.sp)
                            }
                        }
                    snapshot.auxBuses
                        .filter { scSearch.isBlank() || it.name.contains(scSearch, true) }
                        .forEach { bus ->
                            val selected = audioFx.sideChainSourceBus == bus.busIndex
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassCard(cornerRadius = 11.dp, accent = StudioSoloAmber, highlighted = selected)
                                    .appleBouncyClick {
                                        onSetSideChain(audioFx, null, bus.busIndex)
                                        showSideChainDialog = false
                                    }
                                    .padding(10.dp)
                            ) {
                                Text("Bus ${bus.busIndex}: ${bus.name}", color = StudioSoloAmber, fontSize = 12.sp)
                            }
                        }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSideChainDialog = false }) { Text("Закрыть") }
            }
        )
    }
}

@Composable
private fun DiscreteParamSelectorRow(
    spec: PluginParamSpec,
    rawValue: Float,
    accent: Color,
    onSelectValue: (Float) -> Unit
) {
    val lastIdx = (spec.valueLabels.size - 1).coerceAtLeast(1)
    val activeIdx = (spec.normalize(rawValue) * lastIdx).roundToInt().coerceIn(0, spec.valueLabels.lastIndex)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 14.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(spec.name, color = StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(4.dp))
        LiquidSlidingPillRow(
            options = spec.valueLabels,
            selectedIndex = activeIdx,
            onSelect = { idx, _ ->
                val norm = idx.toFloat() / lastIdx.toFloat()
                onSelectValue(spec.denormalize(norm))
            },
            accent = accent,
            modifier = Modifier.weight(1f)
        ) { _, lbl, active ->
            Text(
                text = lbl,
                color = if (active) accent else StudioTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StudioRotaryKnob(
    label: String,
    value: Float,
    valueText: String,
    accent: Color,
    diameter: Dp,
    onValueChange: (Float) -> Unit
) {
    var liveVal by remember(value) { mutableFloatStateOf(value.coerceIn(0f, 1f)) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Box(
            modifier = Modifier
                .size(diameter)
                .pointerInput(label) {
                    detectVerticalDragGestures { _, dragAmount ->
                        val next = (liveVal - dragAmount / 240f).coerceIn(0f, 1f)
                        liveVal = next
                        onValueChange(next)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = size.minDimension * 0.11f
                val inset = strokeW
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(
                    color = Color(0xFF2E3340),
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent,
                    startAngle = 135f,
                    sweepAngle = 270f * liveVal,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                val r = size.minDimension * 0.34f
                drawCircle(color = Color(0xFF1F232C), radius = r, center = center)
                val angleDeg = 135f + 270f * liveVal
                val rad = angleDeg * PI / 180.0
                val pEnd = Offset(
                    center.x + (r * 0.85f * cos(rad)).toFloat(),
                    center.y + (r * 0.85f * sin(rad)).toFloat()
                )
                drawLine(color = Color.White, start = center, end = pEnd, strokeWidth = 3f, cap = StrokeCap.Round)
            }
            Text(
                text = valueText,
                color = StudioTextPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = liveVal,
            onValueChange = { liveVal = it; onValueChange(it) },
            modifier = Modifier.width(diameter + 24.dp),
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
    }
}

@Composable
private fun MiniPluginTileChip(
    label: String,
    accent: Color,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .liquidGlassCapsule(selected = active, accent = accent)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (!enabled) StudioTextMuted else if (active) accent else StudioTextPrimary,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}
