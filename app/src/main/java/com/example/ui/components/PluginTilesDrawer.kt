package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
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
import com.example.data.AutomationMode
import com.example.data.AuxBusEntity
import com.example.data.BusInsertFxSlot
import com.example.data.ChannelSendSlot
import com.example.data.EffectType
import com.example.data.MidiFxSlot
import com.example.data.MidiFxType
import com.example.data.PluginAreaViewMode
import com.example.data.SendMode
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackWithDetails
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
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
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.PluginDetailsTarget
import kotlin.math.roundToInt

/**
 * Modular Plug-in Tiles Area:
 * - 3 Views: Track (MIDI FX + Universal Instrument Tile + Universal Audio FX Tiles), Sends, Output
 * - Auto-renders quickTileParams from each plugin's [com.example.plugins.AuraPluginDescriptor]
 * - Double-tap or click "Открыть" opens [PluginDetailsView]
 * - "Сменить" / "+ Добавить FX" / "Библиотека плагинов" open [PluginLibrarySheet]
 */
@Composable
fun PluginTilesDrawer(
    trackDetails: TrackWithDetails?,
    onUpdateTrack: ((TrackEntity) -> TrackEntity) -> Unit,
    onUpdateEffect: (TrackEffectEntity) -> Unit,
    onDeleteEffect: (Long) -> Unit,
    onAddFxClick: () -> Unit,
    onOpenInstrumentLibrary: (Long) -> Unit,
    onOpenEffectLibrary: (Long, Long?) -> Unit,
    onUpdateInstrumentParam: (Long, String, Float) -> Unit,
    onUpdateEffectParam: (TrackEffectEntity, String, Float) -> Unit = { fx, id, v -> onUpdateEffect(fx.withParam(id, v)) },
    viewMode: PluginAreaViewMode = PluginAreaViewMode.TRACK,
    editMode: Boolean = false,
    auxBuses: List<AuxBusEntity> = emptyList(),
    outputFxSlots: List<BusInsertFxSlot> = emptyList(),
    hasPluginClipboard: Boolean = false,
    hasChannelStripClipboard: Boolean = false,
    onSetViewMode: (PluginAreaViewMode) -> Unit = {},
    onToggleEditMode: () -> Unit = {},
    onOpenDetails: (PluginDetailsTarget) -> Unit = {},
    onAddMidiFx: (Long, MidiFxType) -> Unit = { _, _ -> },
    onUpdateMidiFx: (Long, MidiFxSlot) -> Unit = { _, _ -> },
    onRemoveMidiFx: (Long, String) -> Unit = { _, _ -> },
    onReorderMidiFx: (Long, Int, Int) -> Unit = { _, _, _ -> },
    onAddAudioFxAt: (Long, EffectType, Int?) -> Unit = { _, _, _ -> },
    onReplaceAudioFx: (Long, Long, EffectType) -> Unit = { _, _, _ -> },
    onReorderAudioFx: (Long, Int, Int) -> Unit = { _, _, _ -> },
    onCopyAudioFx: (TrackEffectEntity) -> Unit = {},
    onPasteAudioFxAt: (Long, Int?) -> Unit = { _, _ -> },
    onAddSend: (Long, Int) -> Unit = { _, _ -> },
    onUpdateSend: (Long, Int, (ChannelSendSlot) -> ChannelSendSlot) -> Unit = { _, _, _ -> },
    onCopyFaderToSend: (Long, Int) -> Unit = { _, _ -> },
    onRemoveSend: (Long, Int) -> Unit = { _, _ -> },
    onAddAuxFx: (Int, EffectType) -> Unit = { _, _ -> },
    onUpdateAuxFx: (Int, BusInsertFxSlot) -> Unit = { _, _ -> },
    onRemoveAuxFx: (Int, String) -> Unit = { _, _ -> },
    onAddOutputFx: (EffectType) -> Unit = {},
    onOpenOutputFxLibrary: () -> Unit = {},
    onUpdateOutputFx: (BusInsertFxSlot) -> Unit = {},
    onRemoveOutputFx: (String) -> Unit = {},
    onReorderOutputFx: (Int, Int) -> Unit = { _, _ -> },
    onSetAutomationMode: (Long, AutomationMode) -> Unit = { _, _ -> },
    onCopyChannelStrip: (Long) -> Unit = {},
    onPasteChannelStrip: (Long, String) -> Unit = { _, _ -> },
    onSwitchOffAllFx: (Long) -> Unit = {},
    onRemoveInactiveFx: (Long) -> Unit = {},
    onRemoveAllFx: (Long) -> Unit = {},
    onRemoveAllSends: (Long) -> Unit = {},
    onResetChannelStrip: (Long) -> Unit = {},
    onUpdateAuraChordsMidiFx: (Long, (com.example.plugins.chords.AuraChordsTrackConfig) -> com.example.plugins.chords.AuraChordsTrackConfig) -> Unit = { _, _ -> },
    onOpenAuraChords: (Long) -> Unit = {},
    onUpdateAuraOrbitMidiFx: (Long, (com.example.plugins.orbit.AuraOrbitTrackConfig) -> com.example.plugins.orbit.AuraOrbitTrackConfig) -> Unit = { _, _ -> },
    onOpenAuraOrbit: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (trackDetails == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(StudioObsidian),
            contentAlignment = Alignment.Center
        ) {
            Text("Выберите дорожку для просмотра Плиток FX", color = StudioTextMuted)
        }
        return
    }

    val track = trackDetails.track
    val trackColor = trackColorForIndex(track.colorIndex)
    val midiFxList = remember(track.midiFxJson) { MidiFxSlot.parseList(track.midiFxJson) }
    val sendsList = remember(track.sendsJson) { ChannelSendSlot.parseList(track.sendsJson) }

    var stripMenuOpen by remember { mutableStateOf(false) }
    var addMidiFxMenuOpen by remember { mutableStateOf(false) }
    var addSendMenuOpen by remember { mutableStateOf(false) }
    var addOutputFxMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("plugins_area_drawer")
    ) {
        // Drawer Header Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .liquidGlassBar(accentTint = trackColor)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(trackColor))
                Text(
                    text = track.name.uppercase(),
                    style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold),
                    color = StudioTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                LiquidSlidingPillRow(
                    options = PluginAreaViewMode.entries,
                    selectedIndex = PluginAreaViewMode.entries.indexOf(viewMode).coerceAtLeast(0),
                    onSelect = { _, vm -> onSetViewMode(vm) },
                    accent = StudioCyan,
                    pillHeight = 26.dp,
                    equalWidth = false
                ) { _, vm, active ->
                    Text(
                        text = vm.label,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) StudioCyan else StudioTextSecondary,
                        modifier = Modifier.testTag("plugin_view_${vm.name.lowercase()}")
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(active = editMode, accent = StudioSoloAmber, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = StudioSoloAmber) { onToggleEditMode() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("plugin_edit_mode_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Режим правки слотов", tint = if (editMode) StudioSoloAmber else StudioTextSecondary, modifier = Modifier.size(12.dp))
                    Text(if (editMode) "Готово" else "Правка", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = if (editMode) StudioSoloAmber else StudioTextSecondary)
                }

                Box {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .liquidGlassCapsule(shape = CircleShape)
                            .appleBouncyClick { stripMenuOpen = true }
                            .testTag("channel_strip_menu_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Меню канала", tint = StudioTextPrimary, modifier = Modifier.size(16.dp))
                    }
                    StudioGlassDropdownMenu(
                        expanded = stripMenuOpen,
                        onDismissRequest = { stripMenuOpen = false },
                        title = "Канал · ${track.name}",
                        accentRim = trackColor
                    ) {
                        AutomationMode.entries.forEach { am ->
                            val isCur = track.automationModeEnum == am
                            DropdownMenuItem(
                                text = { Text("${if (isCur) "✓ " else "   "}Авто: ${am.label}", fontSize = 12.sp, color = StudioTextPrimary) },
                                onClick = { onSetAutomationMode(track.id, am); stripMenuOpen = false }
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        DropdownMenuItem(text = { Text("Копировать настройки канала", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onCopyChannelStrip(track.id); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Вставить все настройки", fontSize = 12.sp, color = if (hasChannelStripClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasChannelStripClipboard, onClick = { onPasteChannelStrip(track.id, "ALL"); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Вставить только плагины", fontSize = 12.sp, color = if (hasChannelStripClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasChannelStripClipboard, onClick = { onPasteChannelStrip(track.id, "PLUGINS"); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Вставить только посылы (Send)", fontSize = 12.sp, color = if (hasChannelStripClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasChannelStripClipboard, onClick = { onPasteChannelStrip(track.id, "SENDS"); stripMenuOpen = false })
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        DropdownMenuItem(text = { Text("Выключить все FX", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onSwitchOffAllFx(track.id); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Удалить неактивные FX", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onRemoveInactiveFx(track.id); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Удалить все FX", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onRemoveAllFx(track.id); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Удалить все посылы", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onRemoveAllSends(track.id); stripMenuOpen = false })
                        DropdownMenuItem(text = { Text("Сбросить канал", fontSize = 12.sp, color = StudioDangerRed) }, onClick = { onResetChannelStrip(track.id); stripMenuOpen = false })
                    }
                }
            }
        }

        // Main Horizontal Tiles Area
        when (viewMode) {
            PluginAreaViewMode.TRACK -> {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. MIDI FX Chain Tiles (AuraChords first, then legacy MIDI FX)
                    if (!track.isAudioTrack) {
                        val auraChordsCfg = remember(track.midiFxConfigJson) {
                            com.example.plugins.chords.AuraChordsTrackConfig.fromJson(track.midiFxConfigJson)
                        }
                        AuraChordsMidiFxTile(
                            config = auraChordsCfg,
                            onUpdate = { transform -> onUpdateAuraChordsMidiFx(track.id, transform) },
                            onOpen = { onOpenAuraChords(track.id) }
                        )

                        val auraOrbitCfg = remember(track.orbitConfigJson) {
                            com.example.plugins.orbit.AuraOrbitTrackConfig.fromJson(track.orbitConfigJson)
                        }
                        AuraOrbitMidiFxTile(
                            config = auraOrbitCfg,
                            onUpdate = { transform -> onUpdateAuraOrbitMidiFx(track.id, transform) },
                            onOpen = { onOpenAuraOrbit(track.id) }
                        )

                        midiFxList.forEachIndexed { idx, mfx ->
                            MidiFxPluginTile(
                                slot = mfx,
                                editMode = editMode,
                                canMoveLeft = idx > 0,
                                canMoveRight = idx < midiFxList.lastIndex,
                                onUpdate = { onUpdateMidiFx(track.id, it) },
                                onMoveLeft = { onReorderMidiFx(track.id, idx, idx - 1) },
                                onMoveRight = { onReorderMidiFx(track.id, idx, idx + 1) },
                                onOpenDetails = { onOpenDetails(PluginDetailsTarget.TrackMidiFx(track.id, mfx.id)) },
                                onDelete = { onRemoveMidiFx(track.id, mfx.id) }
                            )
                        }
                        Box {
                            CompactAddTile(
                                title = "+ MIDI FX",
                                subtitle = "ARP · CHRD",
                                accent = StudioPlayGreen,
                                tag = "tile_add_midifx_btn",
                                onClick = { addMidiFxMenuOpen = true }
                            )
                            StudioGlassDropdownMenu(
                                expanded = addMidiFxMenuOpen,
                                onDismissRequest = { addMidiFxMenuOpen = false },
                                title = "Добавить MIDI FX",
                                accentRim = StudioPlayGreen
                            ) {
                                MidiFxType.entries.forEach { t ->
                                    DropdownMenuItem(text = { Text(t.displayName, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                                        onAddMidiFx(track.id, t); addMidiFxMenuOpen = false
                                    })
                                }
                            }
                        }
                    }

                    // 2. Universal Instrument Plugin Tile
                    InstrumentPluginTile(
                        track = track,
                        onTogglePower = { onUpdateTrack { it.copy(isEnabled = !it.isEnabled) } },
                        onParamChange = { paramId, value -> onUpdateInstrumentParam(track.id, paramId, value) },
                        onSwapPlugin = { onOpenInstrumentLibrary(track.id) },
                        onOpenDetails = { onOpenDetails(PluginDetailsTarget.TrackInstrument(track.id)) }
                    )

                    // 3. Ordered Universal Insert Audio FX Tiles
                    val sortedFx = trackDetails.effects.sortedBy { it.slotIndex }
                    sortedFx.forEachIndexed { idx, fx ->
                        InsertFxPluginTile(
                            effect = fx,
                            editMode = editMode,
                            canMoveLeft = idx > 0,
                            canMoveRight = idx < sortedFx.lastIndex,
                            hasPluginClipboard = hasPluginClipboard,
                            onUpdate = onUpdateEffect,
                            onParamChange = { paramId, value -> onUpdateEffectParam(fx, paramId, value) },
                            onMoveLeft = { onReorderAudioFx(track.id, idx, idx - 1) },
                            onMoveRight = { onReorderAudioFx(track.id, idx, idx + 1) },
                            onOpenDetails = { onOpenDetails(PluginDetailsTarget.TrackAudioFx(track.id, fx.id)) },
                            onAddBefore = { type -> onAddAudioFxAt(track.id, type, idx) },
                            onReplaceFromLibrary = { onOpenEffectLibrary(track.id, fx.id) },
                            onReplaceQuick = { type -> onReplaceAudioFx(track.id, fx.id, type) },
                            onCopy = { onCopyAudioFx(fx) },
                            onPasteAfter = { onPasteAudioFxAt(track.id, idx + 1) },
                            onDelete = { onDeleteEffect(fx.id) }
                        )
                    }

                    // 4. Add Audio FX Tile (+) -> opens Plugin Library Effects tab
                    CompactAddTile(
                        title = "+ Добавить FX",
                        subtitle = "EQ · DLY · REV",
                        accent = StudioCyan,
                        tag = "tile_add_fx_btn",
                        onClick = onAddFxClick
                    )

                    // 5. Plugin Library Quick Tile
                    Column(
                        modifier = Modifier
                            .width(124.dp)
                            .fillMaxHeight()
                            .liquidGlassCard(cornerRadius = 14.dp, accent = StudioAapPurple, highlighted = true)
                            .appleBouncyClick(glowColor = StudioAapPurple) { onOpenInstrumentLibrary(track.id) }
                            .padding(10.dp)
                            .testTag("tile_open_plugin_library_btn"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .liquidGlassCapsule(active = true, accent = StudioAapPurple, shape = CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Extension, contentDescription = "Библиотека плагинов", tint = StudioAapPurple, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Библиотека", style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
                        Text("Синты · FX", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioAapPurple)
                    }
                }
            }

            PluginAreaViewMode.SENDS -> {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    sendsList.forEachIndexed { idx, send ->
                        val bus = auxBuses.firstOrNull { it.busIndex == send.busIndex }
                        SendHeaderAndAuxChainTile(
                            send = send,
                            slotIndex = idx,
                            auxBus = bus,
                            onUpdateSend = { transform -> onUpdateSend(track.id, idx, transform) },
                            onCopyFaderToSend = { onCopyFaderToSend(track.id, idx) },
                            onRemoveSend = { onRemoveSend(track.id, idx) },
                            onAddAuxFx = { type -> onAddAuxFx(send.busIndex, type) },
                            onUpdateAuxFx = { slot -> onUpdateAuxFx(send.busIndex, slot) },
                            onRemoveAuxFx = { slotId -> onRemoveAuxFx(send.busIndex, slotId) },
                            onOpenAuxFxDetails = { slotId -> onOpenDetails(PluginDetailsTarget.AuxAudioFx(send.busIndex, slotId)) }
                        )
                    }

                    Box {
                        CompactAddTile(
                            title = "+ Send",
                            subtitle = "Bus 1 – Bus 8",
                            accent = StudioSoloAmber,
                            tag = "tile_add_send_btn",
                            onClick = { addSendMenuOpen = true }
                        )
                        StudioGlassDropdownMenu(
                            expanded = addSendMenuOpen,
                            onDismissRequest = { addSendMenuOpen = false },
                            title = "Добавить посыл (Send)",
                            accentRim = StudioSoloAmber
                        ) {
                            (1..8).forEach { bIdx ->
                                val existingName = auxBuses.firstOrNull { it.busIndex == bIdx }?.name ?: "Aux $bIdx"
                                DropdownMenuItem(
                                    text = { Text("Bus $bIdx ($existingName)", fontSize = 12.sp, color = StudioTextPrimary) },
                                    onClick = { onAddSend(track.id, bIdx); addSendMenuOpen = false }
                                )
                            }
                        }
                    }
                }
            }

            PluginAreaViewMode.OUTPUT -> {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    outputFxSlots.forEachIndexed { idx, slot ->
                        val desc = slot.descriptor()
                        BusFxPluginTile(
                            badge = "MASTER OUT · ${desc.badge}",
                            slot = slot,
                            accent = Color(desc.accentColor),
                            editMode = editMode,
                            canMoveLeft = idx > 0,
                            canMoveRight = idx < outputFxSlots.lastIndex,
                            onUpdate = onUpdateOutputFx,
                            onMoveLeft = { onReorderOutputFx(idx, idx - 1) },
                            onMoveRight = { onReorderOutputFx(idx, idx + 1) },
                            onOpenDetails = { onOpenDetails(PluginDetailsTarget.OutputAudioFx(slot.id)) },
                            onDelete = { onRemoveOutputFx(slot.id) }
                        )
                    }

                    if (outputFxSlots.size < 4) {
                        CompactAddTile(
                            title = "+ Master FX",
                            subtitle = "Слоты ${outputFxSlots.size}/4",
                            accent = Color(0xFF22C55E),
                            tag = "tile_add_output_fx_btn",
                            onClick = onOpenOutputFxLibrary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAddTile(
    title: String,
    subtitle: String,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(114.dp)
            .fillMaxHeight()
            .liquidGlassCard(cornerRadius = 14.dp, accent = accent)
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(10.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .liquidGlassCapsule(active = true, accent = accent, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, contentDescription = title, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary, maxLines = 1)
        Text(subtitle, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted, maxLines = 1)
    }
}

@Composable
private fun AuraOrbitMidiFxTile(
    config: com.example.plugins.orbit.AuraOrbitTrackConfig,
    onUpdate: ((com.example.plugins.orbit.AuraOrbitTrackConfig) -> com.example.plugins.orbit.AuraOrbitTrackConfig) -> Unit,
    onOpen: () -> Unit
) {
    val cyan = Color(0xFF22D3EE)
    val magenta = Color(0xFFE879F9)
    val statusBadge = config.activeStatusBadge
    val presetName = remember(config.presetId) {
        com.example.plugins.orbit.AuraOrbitPresetCatalog.findById(config.presetId).name
    }

    Column(
        modifier = Modifier
            .width(222.dp)
            .fillMaxHeight()
            .liquidGlassCard(
                cornerRadius = 14.dp,
                accent = if (config.enabled) cyan else magenta,
                highlighted = config.enabled
            )
            .border(
                width = if (config.enabled) 1.5.dp else 1.dp,
                brush = Brush.linearGradient(
                    if (config.enabled) listOf(cyan, magenta)
                    else listOf(cyan.copy(alpha = 0.40f), StudioBorder)
                ),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(10.dp)
            .testTag("plugin_tile_auraorbit_midifx"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (config.enabled) cyan else StudioObsidian)
                        .border(1.dp, if (config.enabled) Color.White.copy(alpha = 0.45f) else cyan.copy(alpha = 0.5f), CircleShape)
                        .clickable { onUpdate { it.copy(enabled = !it.enabled) } }
                        .testTag("tile_auraorbit_power_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Включить или выключить AuraOrbit MIDI FX",
                        tint = if (config.enabled) Color(0xFF061018) else StudioTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Column {
                    Text(
                        text = "MIDI FX · $statusBadge",
                        style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                        color = if (config.enabled) cyan else StudioTextMuted
                    )
                    Text(
                        text = "AuraOrbit",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .height(24.dp)
                    .liquidGlassCapsule(active = true, accent = cyan, shape = RoundedCornerShape(7.dp))
                    .appleBouncyClick(glowColor = cyan, onClick = onOpen)
                    .padding(horizontal = 8.dp)
                    .testTag("tile_auraorbit_open_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Открыть",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        // Quick Mode Switch: RINGS / FUGUE
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            com.example.plugins.orbit.OrbitMode.entries.forEach { m ->
                val active = config.enabled && config.mode == m
                val c = if (m == com.example.plugins.orbit.OrbitMode.RINGS) cyan else magenta
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) c.copy(alpha = 0.28f) else StudioObsidian)
                        .border(1.dp, if (active) c else StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { onUpdate { it.copy(enabled = true, mode = m) } },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = m.label,
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (active) Color.White else StudioTextSecondary
                    )
                }
            }
        }

        // Preset & Active Rings/Heads summary
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = presetName,
                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
                color = StudioTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val activeCount = if (config.mode == com.example.plugins.orbit.OrbitMode.RINGS) {
                config.normalizedRings().count { it.enabled }
            } else {
                config.normalizedPlayheads().count { it.enabled }
            }
            Text(
                text = if (config.mode == com.example.plugins.orbit.OrbitMode.RINGS) "$activeCount/4 R" else "$activeCount/4 PH",
                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = if (config.enabled) cyan else StudioTextMuted
            )
        }
    }
}

@Composable
private fun AuraChordsMidiFxTile(
    config: com.example.plugins.chords.AuraChordsTrackConfig,
    onUpdate: ((com.example.plugins.chords.AuraChordsTrackConfig) -> com.example.plugins.chords.AuraChordsTrackConfig) -> Unit,
    onOpen: () -> Unit
) {
    val indigo = Color(0xFF818CF8)
    val purple = Color(0xFFA855F7)
    val activeAccent = if (config.enabled) purple else StudioTextMuted
    val statusBadge = config.activeStatusBadge
    val quickRates = listOf(
        com.example.plugins.chords.ArpGridRate.Q_1_8,
        com.example.plugins.chords.ArpGridRate.Q_1_16,
        com.example.plugins.chords.ArpGridRate.Q_1_4
    )

    Column(
        modifier = Modifier
            .width(226.dp)
            .fillMaxHeight()
            .liquidGlassCard(
                cornerRadius = 14.dp,
                accent = if (config.enabled) purple else indigo,
                highlighted = config.enabled
            )
            .border(
                width = if (config.enabled) 1.5.dp else 1.dp,
                brush = Brush.linearGradient(
                    if (config.enabled) listOf(indigo, purple)
                    else listOf(indigo.copy(alpha = 0.45f), StudioBorder)
                ),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(10.dp)
            .testTag("plugin_tile_aurachords_midifx"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header: Power · Title · Status Badge · "Открыть"
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (config.enabled) purple else StudioObsidian)
                        .border(1.dp, if (config.enabled) Color.White.copy(alpha = 0.4f) else indigo.copy(alpha = 0.5f), CircleShape)
                        .clickable {
                            onUpdate { cfg ->
                                val nextEn = !cfg.enabled
                                val nextCt = if (nextEn && !cfg.chordTriggerEnabled && !cfg.arpEnabled) true else cfg.chordTriggerEnabled
                                cfg.copy(enabled = nextEn, chordTriggerEnabled = nextCt)
                            }
                        }
                        .testTag("tile_aurachords_power_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Включить или выключить AuraChords MIDI FX",
                        tint = if (config.enabled) Color.White else StudioTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Column {
                    Text(
                        text = "MIDI FX · $statusBadge",
                        style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                        color = if (config.enabled) indigo else StudioTextMuted
                    )
                    Text(
                        text = "AuraChords",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .height(24.dp)
                    .liquidGlassCapsule(active = true, accent = purple, shape = RoundedCornerShape(7.dp))
                    .appleBouncyClick(glowColor = purple, onClick = onOpen)
                    .padding(horizontal = 8.dp)
                    .testTag("tile_aurachords_open_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Открыть",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        // Quick Mode Pills: CHORD & ARP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (config.enabled && config.chordTriggerEnabled) indigo.copy(alpha = 0.30f) else StudioObsidian)
                    .border(
                        1.dp,
                        if (config.enabled && config.chordTriggerEnabled) indigo else StudioBorder,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        onUpdate { cfg ->
                            val nextCt = !cfg.chordTriggerEnabled
                            cfg.copy(chordTriggerEnabled = nextCt, enabled = if (nextCt) true else (cfg.arpEnabled && cfg.enabled))
                        }
                    }
                    .testTag("tile_aurachords_chord_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CHORD",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = if (config.enabled && config.chordTriggerEnabled) Color.White else StudioTextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (config.enabled && config.arpEnabled) purple.copy(alpha = 0.32f) else StudioObsidian)
                    .border(
                        1.dp,
                        if (config.enabled && config.arpEnabled) purple else StudioBorder,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        onUpdate { cfg ->
                            val nextArp = !cfg.arpEnabled
                            cfg.copy(arpEnabled = nextArp, enabled = if (nextArp) true else (cfg.chordTriggerEnabled && cfg.enabled))
                        }
                    }
                    .testTag("tile_aurachords_arp_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ARP",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = if (config.enabled && config.arpEnabled) Color.White else StudioTextSecondary
                )
            }
        }

        // Quick Arp Rate Selector (1/8, 1/16, 1/4)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "ТЕМП",
                style = MonoReadoutSmall.copy(fontSize = 8.sp),
                color = activeAccent
            )
            quickRates.forEach { rate ->
                val isSel = config.arpRate == rate
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isSel) StudioCyan.copy(alpha = 0.24f) else StudioObsidian)
                        .border(0.8.dp, if (isSel) StudioCyan else StudioBorder, RoundedCornerShape(5.dp))
                        .clickable { onUpdate { it.copy(arpRate = rate) } }
                        .testTag("tile_aurachords_rate_${rate.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rate.label,
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal),
                        color = if (isSel) StudioCyan else StudioTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MidiFxPluginTile(
    slot: MidiFxSlot,
    editMode: Boolean,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onUpdate: (MidiFxSlot) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpenDetails: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = if (slot.isEnabled) StudioPlayGreen else StudioTextMuted
    Column(
        modifier = Modifier
            .width(206.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(if (slot.isEnabled) StudioPanelHigh else StudioGraphite)
            .border(1.dp, if (slot.isEnabled) StudioPlayGreen.copy(alpha = 0.55f) else StudioBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
            .testTag("plugin_tile_midifx_${slot.id}"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (slot.isEnabled) StudioPlayGreen else StudioObsidian)
                        .clickable { onUpdate(slot.copy(isEnabled = !slot.isEnabled)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл MIDI FX", tint = if (slot.isEnabled) Color.Black else StudioTextMuted, modifier = Modifier.size(13.dp))
                }
                Column {
                    Text("MIDI FX · ${slot.type.shortLabel}", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = accent)
                    Text(slot.type.displayName, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (editMode) {
                    if (canMoveLeft) Text("◄", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveLeft).padding(horizontal = 3.dp))
                    if (canMoveRight) Text("►", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveRight).padding(horizontal = 3.dp))
                } else {
                    IconButton(onClick = onOpenDetails, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.OpenInFull, contentDescription = "Детали MIDI FX", tint = StudioPlayGreen, modifier = Modifier.size(13.dp))
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Удалить MIDI FX", tint = StudioTextMuted, modifier = Modifier.size(13.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            StudioRotaryKnob(slot.type.p1Label.uppercase(), slot.param1, slot.type.defaultP1, accent) { onUpdate(slot.copy(param1 = it)) }
            StudioRotaryKnob(slot.type.p2Label.uppercase(), slot.param2, slot.type.defaultP2, accent) { onUpdate(slot.copy(param2 = it)) }
            StudioRotaryKnob(slot.type.p3Label.uppercase(), slot.param3, slot.type.defaultP3, accent) { onUpdate(slot.copy(param3 = it)) }
        }
    }
}

@Composable
private fun SendHeaderAndAuxChainTile(
    send: ChannelSendSlot,
    slotIndex: Int,
    auxBus: AuxBusEntity?,
    onUpdateSend: ((ChannelSendSlot) -> ChannelSendSlot) -> Unit,
    onCopyFaderToSend: () -> Unit,
    onRemoveSend: () -> Unit,
    onAddAuxFx: (EffectType) -> Unit,
    onUpdateAuxFx: (BusInsertFxSlot) -> Unit,
    onRemoveAuxFx: (String) -> Unit,
    onOpenAuxFxDetails: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(true) }
    var addAuxMenuOpen by remember { mutableStateOf(false) }
    val auxFx = remember(auxBus?.effectsJson) { BusInsertFxSlot.parseList(auxBus?.effectsJson) }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier
                .width(210.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioPanelHigh)
                .border(1.dp, if (send.isEnabled) StudioSoloAmber.copy(alpha = 0.65f) else StudioBorder, RoundedCornerShape(12.dp))
                .padding(10.dp)
                .testTag("send_tile_$slotIndex"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (send.isEnabled) StudioSoloAmber else StudioObsidian)
                            .clickable { onUpdateSend { it.copy(isEnabled = !it.isEnabled) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл Send", tint = if (send.isEnabled) Color.Black else StudioTextMuted, modifier = Modifier.size(12.dp))
                    }
                    Column {
                        Text("SEND ${slotIndex + 1} → BUS ${send.busIndex}", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioSoloAmber)
                        Text(auxBus?.name ?: "Aux ${send.busIndex}", style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1)
                    }
                }
                IconButton(onClick = onRemoveSend, modifier = Modifier.size(22.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Удалить посыл", tint = StudioTextMuted, modifier = Modifier.size(13.dp))
                }
            }

            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Уровень", fontSize = 9.sp, color = StudioTextSecondary)
                    Text("${(send.level * 100).toInt()}%", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioSoloAmber)
                }
                Slider(
                    value = send.level,
                    onValueChange = { lvl -> onUpdateSend { it.copy(level = lvl) } },
                    valueRange = 0f..1.25f,
                    modifier = Modifier.height(24.dp),
                    colors = SliderDefaults.colors(thumbColor = StudioSoloAmber, activeTrackColor = StudioSoloAmber)
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(StudioObsidian)
                        .border(1.dp, StudioBorder, RoundedCornerShape(4.dp))
                        .clickable {
                            val all = SendMode.entries
                            val next = all[(all.indexOf(send.mode) + 1) % all.size]
                            onUpdateSend { it.copy(mode = next) }
                        }
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) { Text(send.mode.shortLabel, fontSize = 9.sp, color = StudioCyan) }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(StudioObsidian)
                        .border(1.dp, StudioBorder, RoundedCornerShape(4.dp))
                        .clickable { onCopyFaderToSend() }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) { Text("=Fdr", fontSize = 9.sp, color = StudioTextSecondary) }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(StudioObsidian)
                        .border(1.dp, StudioBorder, RoundedCornerShape(4.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) { Text(if (expanded) "FX ▾" else "FX ▸", fontSize = 9.sp, color = StudioPlayGreen) }
            }
        }

        if (expanded) {
            auxFx.forEach { slot ->
                BusFxPluginTile(
                    badge = "AUX ${send.busIndex} · ${slot.type.shortLabel}",
                    slot = slot,
                    accent = StudioSoloAmber,
                    editMode = false,
                    canMoveLeft = false,
                    canMoveRight = false,
                    onUpdate = onUpdateAuxFx,
                    onMoveLeft = {},
                    onMoveRight = {},
                    onOpenDetails = { onOpenAuxFxDetails(slot.id) },
                    onDelete = { onRemoveAuxFx(slot.id) }
                )
            }
            Box {
                CompactAddTile(
                    title = "+ Aux FX",
                    subtitle = "Bus ${send.busIndex}",
                    accent = StudioSoloAmber,
                    tag = "tile_add_aux_fx_${send.busIndex}",
                    onClick = { addAuxMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = addAuxMenuOpen,
                    onDismissRequest = { addAuxMenuOpen = false },
                    title = "Добавить Aux ${send.busIndex} FX",
                    accentRim = StudioSoloAmber
                ) {
                    EffectType.entries.forEach { et ->
                        DropdownMenuItem(text = { Text(et.displayName, fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                            onAddAuxFx(et); addAuxMenuOpen = false
                        })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BusFxPluginTile(
    badge: String,
    slot: BusInsertFxSlot,
    accent: Color,
    editMode: Boolean,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onUpdate: (BusInsertFxSlot) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpenDetails: () -> Unit,
    onDelete: () -> Unit
) {
    val descriptor = slot.descriptor()
    val params = slot.paramsMap()
    val quick = descriptor.quickTileParams()
    val effAccent = if (slot.isEnabled) accent else StudioTextMuted
    val isFlagship = descriptor.id == com.example.plugins.AuraPluginIds.AURA_Q ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_DUCK_BOX ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_OTT ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_MASTER ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_VERB ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_NOIR_TAPE
    val tileWidth = if (quick.size >= 4 || isFlagship) 254.dp else 214.dp

    Column(
        modifier = Modifier
            .width(tileWidth)
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(if (slot.isEnabled) StudioPanelHigh else StudioGraphite)
            .border(1.dp, if (slot.isEnabled) accent.copy(alpha = 0.55f) else StudioBorder, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = {}, onDoubleClick = onOpenDetails)
            .padding(10.dp)
            .testTag("plugin_tile_bus_${slot.id}"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (slot.isEnabled) accent else StudioObsidian)
                        .clickable { onUpdate(slot.copy(isEnabled = !slot.isEnabled)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл FX", tint = if (slot.isEnabled) Color.Black else StudioTextMuted, modifier = Modifier.size(13.dp))
                }
                Column {
                    Text(badge, style = MonoReadoutSmall.copy(fontSize = 8.sp), color = effAccent)
                    Text(descriptor.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (editMode) {
                    if (canMoveLeft) Text("◄", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveLeft).padding(horizontal = 3.dp))
                    if (canMoveRight) Text("►", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveRight).padding(horizontal = 3.dp))
                } else if (isFlagship) {
                    Box(
                        modifier = Modifier
                            .height(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(effAccent.copy(alpha = 0.20f))
                            .border(1.dp, effAccent.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenDetails)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Открыть", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                    }
                } else {
                    IconButton(onClick = onOpenDetails, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.OpenInFull, contentDescription = "Детали плагина", tint = accent, modifier = Modifier.size(13.dp))
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Удалить FX", tint = StudioTextMuted, modifier = Modifier.size(13.dp))
                }
            }
        }

        // Flagship mini-preview on Master / Bus Tile
        FlagshipTileMiniVisual(pluginId = descriptor.id, params = params, accent = effAccent)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            quick.take(3).forEachIndexed { idx, spec ->
                val raw = params[spec.id] ?: spec.defaultValue
                val knobColor = if (idx == quick.take(3).lastIndex && slot.isEnabled) StudioPlayGreen else effAccent
                StudioRotaryKnob(
                    label = spec.name.uppercase(),
                    value = spec.normalize(raw),
                    defaultValue = spec.normalize(spec.defaultValue),
                    accentColor = knobColor,
                    onValueChange = { norm -> onUpdate(slot.withParam(spec.id, spec.denormalize(norm))) }
                )
            }
        }
    }
}

@Composable
private fun FlagshipTileMiniVisual(
    pluginId: String,
    params: Map<String, Float>,
    accent: Color
) {
    when (pluginId) {
        com.example.plugins.AuraPluginIds.AURA_Q -> {
            com.example.plugins.effects.mastering.AuraQMiniCurvePreview(
                params = params,
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(28.dp)
            )
        }
        com.example.plugins.AuraPluginIds.AURA_DUCK_BOX -> {
            com.example.plugins.effects.mastering.DuckBoxMiniCurvePreview(
                params = params,
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(28.dp)
            )
        }
        com.example.plugins.AuraPluginIds.AURA_MASTER -> {
            var stLufs by remember { mutableFloatStateOf(com.example.plugins.effects.mastering.AuraMasterTelemetryBus.shortTermLufs) }
            var tpDb by remember { mutableFloatStateOf(com.example.plugins.effects.mastering.AuraMasterTelemetryBus.truePeakDbTp) }
            LaunchedEffect(Unit) {
                while (true) {
                    stLufs = com.example.plugins.effects.mastering.AuraMasterTelemetryBus.shortTermLufs
                    tpDb = com.example.plugins.effects.mastering.AuraMasterTelemetryBus.truePeakDbTp
                    delay(100L)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioObsidian.copy(alpha = 0.78f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (stLufs <= -65f) "ST: -∞ LUFS" else String.format(java.util.Locale.US, "ST: %.1f LUFS", stLufs),
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = accent
                )
                Text(
                    text = if (tpDb <= -65f) "TP -∞" else String.format(java.util.Locale.US, "TP %.1f dB", tpDb),
                    style = MonoReadoutSmall.copy(fontSize = 8.sp),
                    color = if (tpDb > -0.2f) StudioDangerRed else StudioTextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InstrumentPluginTile(
    track: TrackEntity,
    onTogglePower: () -> Unit,
    onParamChange: (String, Float) -> Unit,
    onSwapPlugin: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val descriptor = track.instrumentDescriptor()
    val params = track.instrumentParamsMap()
    val accent = if (track.isEnabled) Color(descriptor.accentColor) else StudioTextMuted
    val quickParams = descriptor.quickTileParams()

    Column(
        modifier = Modifier
            .width(284.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(StudioPanelHigh, StudioPanel)))
            .border(1.2.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .combinedClickable(onClick = {}, onDoubleClick = onOpenDetails)
            .padding(10.dp)
            .testTag("plugin_tile_instrument"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (track.isEnabled) accent else StudioObsidian)
                        .clickable(onClick = onTogglePower),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл инструмент", tint = if (track.isEnabled) Color.Black else StudioTextMuted, modifier = Modifier.size(13.dp))
                }
                val loadedLabel = remember(track.instrumentPluginId, track.instrumentLibraryPath, track.instrumentPresetId) {
                    val factoryPreset = descriptor.presets.firstOrNull { it.id == track.instrumentPresetId }?.name
                    factoryPreset
                        ?: com.example.plugins.sampler.SamplerLibraryManager.resolveDisplayLabel(
                            track.instrumentLibraryPath,
                            track.instrumentPresetId
                        )
                        ?: track.instrumentPresetId?.takeIf { it.isNotBlank() }
                }
                Column {
                    Text("INSTRUMENT · ${descriptor.badge}", style = MonoReadoutSmall.copy(fontSize = 8.sp, letterSpacing = 0.7.sp), color = accent)
                    Text(descriptor.name, style = MaterialTheme.typography.titleSmall, color = if (track.isEnabled) StudioTextPrimary else StudioTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!loadedLabel.isNullOrBlank()) {
                        Text(
                            text = loadedLabel,
                            style = MonoReadoutSmall.copy(fontSize = 9.sp),
                            color = accent.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(StudioObsidian)
                        .border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
                        .clickable(onClick = onSwapPlugin)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("tile_swap_instrument_btn")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = "Сменить инструмент", tint = StudioTextSecondary, modifier = Modifier.size(12.dp))
                        Text("Сменить", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                        .clickable(onClick = onOpenDetails)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("open_instrument_details_btn")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Default.OpenInFull, contentDescription = "Открыть редактор инструмента", tint = accent, modifier = Modifier.size(11.dp))
                        Text("Открыть", style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold), color = accent)
                    }
                }
            }
        }

        // Auto-rendered Quick Tile controls (up to 4 parameters)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            quickParams.forEach { spec ->
                val raw = params[spec.id] ?: spec.defaultValue
                if (spec.valueLabels.isNotEmpty()) {
                    val lastIdx = (spec.valueLabels.size - 1).coerceAtLeast(1)
                    val curIdx = (spec.normalize(raw) * lastIdx).roundToInt().coerceIn(0, spec.valueLabels.lastIndex)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = 0.2f))
                                .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .clickable {
                                    val nextIdx = (curIdx + 1) % spec.valueLabels.size
                                    onParamChange(spec.id, spec.denormalize(nextIdx.toFloat() / lastIdx.toFloat()))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = spec.valueLabels[curIdx],
                                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = StudioTextPrimary,
                                maxLines = 1
                            )
                        }
                        Text(spec.name.uppercase(), style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary, maxLines = 1)
                    }
                } else {
                    val knobAccent = if (descriptor.id == com.example.plugins.AuraPluginIds.AURA_ALCHEMY && track.isEnabled) {
                        when (spec.id) {
                            com.example.plugins.alchemy.AlchemyParams.MACRO_ATMOSPHERE -> Color(0xFF22D3EE)
                            com.example.plugins.alchemy.AlchemyParams.MACRO_MOTION -> Color(0xFFC084FC)
                            com.example.plugins.alchemy.AlchemyParams.MACRO_SPARKLE -> Color(0xFFFACC15)
                            com.example.plugins.alchemy.AlchemyParams.MACRO_DARKNESS -> Color(0xFFFB7185)
                            else -> accent
                        }
                    } else {
                        accent
                    }
                    StudioRotaryKnob(
                        label = spec.name.uppercase(),
                        value = spec.normalize(raw),
                        defaultValue = spec.normalize(spec.defaultValue),
                        accentColor = knobAccent,
                        onValueChange = { norm -> onParamChange(spec.id, spec.denormalize(norm)) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InsertFxPluginTile(
    effect: TrackEffectEntity,
    editMode: Boolean,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    hasPluginClipboard: Boolean,
    onUpdate: (TrackEffectEntity) -> Unit,
    onParamChange: (String, Float) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpenDetails: () -> Unit,
    onAddBefore: (EffectType) -> Unit,
    onReplaceFromLibrary: () -> Unit,
    onReplaceQuick: (EffectType) -> Unit,
    onCopy: () -> Unit,
    onPasteAfter: () -> Unit,
    onDelete: () -> Unit
) {
    val descriptor = effect.descriptor()
    val params = effect.paramsMap()
    val tileAccent = if (effect.isEnabled) Color(descriptor.accentColor) else StudioTextMuted
    val hasSideChain = effect.sideChainSourceTrackId != null || effect.sideChainSourceBus > 0
    var slotMenuOpen by remember { mutableStateOf(false) }
    var replaceSubmenu by remember { mutableStateOf(false) }

    val quick = descriptor.quickTileParams()
    val isFlagshipFx = descriptor.id == com.example.plugins.AuraPluginIds.AURA_VERB ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_NOIR_TAPE ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_TUNE ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_DEESSER ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_VOCAL_RIDER ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_DOUBLER ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_Q ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_DUCK_BOX ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_OTT ||
        descriptor.id == com.example.plugins.AuraPluginIds.AURA_MASTER
    val tileWidth = if (quick.size >= 4) 280.dp else 234.dp

    Column(
        modifier = Modifier
            .width(tileWidth)
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(if (effect.isEnabled) StudioPanelHigh else StudioGraphite)
            .border(1.dp, if (effect.isEnabled) tileAccent.copy(alpha = 0.55f) else StudioBorder, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = {}, onDoubleClick = onOpenDetails)
            .padding(10.dp)
            .testTag("plugin_tile_fx_${effect.id}"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (effect.isEnabled) tileAccent else StudioObsidian)
                        .clickable { onUpdate(effect.copy(isBypassed = !effect.isBypassed)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = "Вкл/выкл FX", tint = if (effect.isEnabled) Color.Black else StudioTextMuted, modifier = Modifier.size(13.dp))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val verbModeBadge = if (descriptor.id == com.example.plugins.AuraPluginIds.AURA_VERB) {
                            com.example.plugins.effects.verb.AuraVerbMode.fromParam(
                                params[com.example.plugins.effects.verb.AuraVerbParams.MODE] ?: 1f
                            ).badge
                        } else null
                        Text(
                            text = if (verbModeBadge != null) "FX · ${descriptor.badge} · $verbModeBadge" else "FX · ${descriptor.badge}",
                            style = MonoReadoutSmall.copy(fontSize = 8.sp),
                            color = tileAccent
                        )
                        if (hasSideChain) {
                            Text(
                                "← SC",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = StudioSoloAmber,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(StudioSoloAmber.copy(alpha = 0.2f))
                                    .padding(horizontal = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = descriptor.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (effect.isEnabled) StudioTextPrimary else StudioTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (editMode) {
                    if (canMoveLeft) Text("◄", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveLeft).padding(horizontal = 3.dp))
                    if (canMoveRight) Text("►", color = StudioSoloAmber, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onMoveRight).padding(horizontal = 3.dp))
                    IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Удалить FX", tint = StudioDangerRed, modifier = Modifier.size(14.dp))
                    }
                } else {
                    if (isFlagshipFx) {
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(tileAccent.copy(alpha = 0.20f))
                                .border(1.dp, tileAccent.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                                .clickable(onClick = onOpenDetails)
                                .padding(horizontal = 7.dp)
                                .testTag("open_fx_details_${effect.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Открыть", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                        }
                    } else {
                        IconButton(onClick = onOpenDetails, modifier = Modifier.size(24.dp).testTag("open_fx_details_${effect.id}")) {
                            Icon(Icons.Default.OpenInFull, contentDescription = "Открыть редактор FX", tint = tileAccent, modifier = Modifier.size(13.dp))
                        }
                    }
                    Box {
                        IconButton(onClick = { slotMenuOpen = true }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Опции слота FX", tint = StudioTextMuted, modifier = Modifier.size(14.dp))
                        }
                        StudioGlassDropdownMenu(
                            expanded = slotMenuOpen,
                            onDismissRequest = { slotMenuOpen = false; replaceSubmenu = false },
                            title = if (replaceSubmenu) "Заменить FX" else descriptor.name,
                            accentRim = tileAccent
                        ) {
                            if (!replaceSubmenu) {
                                DropdownMenuItem(text = { Text("Открыть редактор", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onOpenDetails(); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text("Заменить из Библиотеки…", fontSize = 12.sp, color = StudioCyan) }, onClick = { onReplaceFromLibrary(); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text("Быстрая замена ▸", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { replaceSubmenu = true })
                                DropdownMenuItem(text = { Text("Добавить EQ перед", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onAddBefore(EffectType.EQ_3BAND); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text("Копировать FX", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onCopy(); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text("Вставить после", fontSize = 12.sp, color = if (hasPluginClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasPluginClipboard, onClick = { onPasteAfter(); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text(if (effect.isEnabled) "Bypass" else "Включить", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onUpdate(effect.copy(isBypassed = !effect.isBypassed)); slotMenuOpen = false })
                                DropdownMenuItem(text = { Text("Удалить", fontSize = 12.sp, color = StudioDangerRed) }, onClick = { onDelete(); slotMenuOpen = false })
                            } else {
                                EffectType.entries.forEach { et ->
                                    DropdownMenuItem(text = { Text("→ ${et.displayName}", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                                        onReplaceQuick(et); replaceSubmenu = false; slotMenuOpen = false
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }

        // Flagship mini visual (EQ curve, DuckBox curve, AuraMaster live LUFS)
        FlagshipTileMiniVisual(pluginId = descriptor.id, params = params, accent = tileAccent)

        // Auto-rendered Quick Tile knobs from descriptor
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            quick.forEachIndexed { idx, spec ->
                val raw = params[spec.id] ?: spec.defaultValue
                val knobColor = if (idx == quick.lastIndex && effect.isEnabled) StudioPlayGreen else tileAccent
                StudioRotaryKnob(
                    label = spec.name.uppercase(),
                    value = spec.normalize(raw),
                    defaultValue = spec.normalize(spec.defaultValue),
                    accentColor = knobColor,
                    onValueChange = { norm -> onParamChange(spec.id, spec.denormalize(norm)) }
                )
            }
        }
    }
}
