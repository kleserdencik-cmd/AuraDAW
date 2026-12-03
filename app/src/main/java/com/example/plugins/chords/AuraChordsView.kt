package com.example.plugins.chords

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.ScaleCatalog
import com.example.ui.components.ScalePickerPopover
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.LocalStudioUiPrefsStore
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioLoopIndigo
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
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * **AuraChords** (Xfer Cthulhu + Scaler 3 hybrid) — full composer view embedded seamlessly inside
 * `PlaySurfacesDrawer` (works in both split-mode under timeline and fullscreen!).
 */
@Composable
internal fun AuraChordsView(
    state: AuraChordsState,
    controller: AuraChordsController,
    onSyncProjectRoot: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefsStore = LocalStudioUiPrefsStore.current
    val uiPrefs by prefsStore.state.collectAsStateWithLifecycle()

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { controller.stopLiveArpAndRelease() }
    }

    val cfg = state.config
    val pads = remember(cfg.bankId, cfg.transposeRoot, cfg.customChords) { cfg.resolvedPads() }
    val activeScale = remember(uiPrefs.scaleId) { ScaleCatalog.findById(uiPrefs.scaleId) }

    var showBankMenu by remember { mutableStateOf(false) }
    var showScalePicker by remember { mutableStateOf(false) }

    // Keep Piano Roll scale/root synchronized with AuraChords config
    LaunchedEffect(uiPrefs.scaleRoot, uiPrefs.scaleId) {
        if (state.trackId != null) {
            if (cfg.scaleId != uiPrefs.scaleId) controller.setScaleId(uiPrefs.scaleId)
        }
    }

    val midiPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            controller.importMidiFileUri(uri, fileName)
        }
    }

    val currentBankTitle = remember(cfg.bankId, cfg.customBankName) {
        if (cfg.bankId == AuraChordsTrackConfig.CUSTOM_MIDI_BANK_ID && !cfg.customBankName.isNullOrBlank()) {
            "MIDI: ${cfg.customBankName}"
        } else {
            AuraChordBankCatalog.findById(cfg.bankId).name
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("aurachords_root"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 1. TOP TOOLBAR: Mode Switcher (Аккорды / Арпеджиатор) · Банк · + Из .mid · Тональность/Лад · VL · CHORD · ARP · HOLD · ✨ Подсказать
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .liquidGlassBar(accentTint = StudioAapPurple)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Inner Tabs: Аккорды | Арпеджиатор
            LiquidSlidingPillRow(
                options = listOf("Аккорды", "Арпеджиатор"),
                selectedIndex = state.activeTab.coerceIn(0, 1),
                onSelect = { idx, _ -> controller.setActiveTab(idx) },
                accent = StudioAapPurple,
                pillHeight = 24.dp,
                equalWidth = false
            ) { idx, title, active ->
                Text(
                    text = title,
                    style = MonoReadoutSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (active) Color.White else StudioTextSecondary,
                    modifier = Modifier.testTag(if (idx == 0) "aurachords_tab_chords" else "aurachords_tab_arp")
                )
            }

            // 20 Curated Banks Selector (+ custom .mid bank)
            Box {
                ToolbarPill(
                    label = "$currentBankTitle ▾",
                    active = true,
                    accent = StudioLoopIndigo,
                    testTag = "aurachords_bank_dropdown",
                    onClick = { showBankMenu = true }
                )
                StudioGlassDropdownMenu(
                    expanded = showBankMenu,
                    onDismissRequest = { showBankMenu = false },
                    title = "Банки аккордов (20)",
                    accentRim = StudioAapPurple
                ) {
                    if (!cfg.customBankName.isNullOrBlank() && cfg.customChords.isNotEmpty()) {
                        val isCustomSel = cfg.bankId == AuraChordsTrackConfig.CUSTOM_MIDI_BANK_ID
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${if (isCustomSel) "✓ " else ""}📁 ${cfg.customBankName} (${cfg.customChords.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StudioCyan
                                )
                            },
                            onClick = {
                                showBankMenu = false
                                controller.updateTrackMidiFxConfig(state.trackId ?: return@DropdownMenuItem) {
                                    it.copy(bankId = AuraChordsTrackConfig.CUSTOM_MIDI_BANK_ID, transposeRoot = 0)
                                }
                            }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }

                    ChordBankCategory.entries.forEach { cat ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${cat.iconEmoji} ${cat.labelRu.uppercase()}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StudioAapPurple
                                )
                            },
                            enabled = false,
                            onClick = {}
                        )
                        AuraChordBankCatalog.ALL_BANKS.filter { it.category == cat }.forEach { bank ->
                            val isSel = cfg.bankId == bank.id
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${if (isSel) "✓ " else "   "}${bank.name} (${bank.chords.size})",
                                        fontSize = 12.sp,
                                        color = if (isSel) StudioCyan else StudioTextPrimary
                                    )
                                },
                                onClick = {
                                    showBankMenu = false
                                    controller.selectBank(bank.id)
                                    prefsStore.setScaleRoot(bank.defaultRoot)
                                    prefsStore.setScaleId(bank.defaultScaleId)
                                    onSyncProjectRoot(bank.defaultRoot)
                                }
                            )
                        }
                    }
                }
            }

            // + Из .mid (SMF Import)
            ToolbarPill(
                label = "+ Из .mid",
                active = false,
                accent = StudioCyan,
                icon = Icons.Default.FileUpload,
                testTag = "aurachords_import_midi_btn",
                onClick = {
                    midiPickerLauncher.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*"))
                }
            )

            // Transpose Key Root (1-tap cycle C..B) + Scale Picker (synced with Piano Roll!)
            ToolbarPill(
                label = "Тон: ${ChordPadSpec.noteName(cfg.transposeRoot)}",
                active = true,
                accent = StudioPlayGreen,
                testTag = "aurachords_transpose_btn",
                onClick = {
                    val next = (cfg.transposeRoot + 1) % 12
                    controller.setTransposeRoot(next)
                    prefsStore.setScaleRoot(next)
                    onSyncProjectRoot(next)
                }
            )
            ToolbarPill(
                label = "${activeScale.shortLabel} ▾",
                active = activeScale.id != ScaleCatalog.CHROMATIC.id,
                accent = StudioPlayGreen,
                testTag = "aurachords_scale_btn",
                onClick = { showScalePicker = true }
            )

            // Voice Leading quick cycle
            ToolbarPill(
                label = "VL: ${cfg.voiceLeading.shortLabel}",
                active = cfg.voiceLeading != VoiceLeadingMode.OFF,
                accent = StudioCyan,
                testTag = "aurachords_vl_btn",
                onClick = { controller.cycleVoiceLeadingMode() }
            )

            // Live Single-Key CHORD Trigger MIDI FX toggle
            ToolbarPill(
                label = "CHORD",
                active = cfg.enabled && cfg.chordTriggerEnabled,
                accent = StudioLoopIndigo,
                testTag = "aurachords_chord_fx_btn",
                onClick = { controller.toggleChordTriggerMode() }
            )

            // ARP Toggle
            ToolbarPill(
                label = "ARP",
                active = cfg.arpEnabled,
                accent = StudioAapPurple,
                testTag = "aurachords_arp_quick_btn",
                onClick = { controller.toggleArpEnabled() }
            )

            // HOLD / LATCH Toggle
            ToolbarPill(
                label = if (cfg.latchEnabled) "HOLD 🔒" else "HOLD",
                active = cfg.latchEnabled,
                accent = StudioSoloAmber,
                testTag = "aurachords_hold_quick_btn",
                onClick = { controller.toggleLatchEnabled() }
            )

            // Scaler 3 Suggest Popover Trigger
            ToolbarPill(
                label = "Подсказать",
                active = state.showSuggestPopover,
                accent = StudioSoloAmber,
                icon = Icons.Default.AutoAwesome,
                testTag = "aurachords_suggest_btn",
                onClick = { controller.setShowSuggestPopover(true) }
            )
        }

        // 2. CENTER WORKSPACE (Аккорды Grid + Perform Strip  OR  16-Step Arpeggiator)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.activeTab == 0) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Responsive 4x2 (compact) or 6x2 (wide/tablet/landscape) Chord Pad Matrix
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("aurachords_pad_grid")
                    ) {
                        val cols = if (maxWidth >= 620.dp && pads.size > 8) 6 else 4
                        val rows = ceil(pads.size / cols.toFloat()).toInt().coerceAtLeast(2)
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            for (r in 0 until rows) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    for (c in 0 until cols) {
                                        val idx = r * cols + c
                                        val pad = pads.getOrNull(idx)
                                        if (pad != null) {
                                            ChordPadTile(
                                                index = idx,
                                                chord = pad,
                                                isPressed = state.activePadIndex == idx,
                                                isLatched = state.latchedPadIndex == idx,
                                                onPress = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    controller.onPadPressed(idx, pad)
                                                },
                                                onRelease = { controller.onPadReleased(idx) },
                                                onAddToProgression = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    controller.addChordToProgression(pad)
                                                },
                                                modifier = Modifier.weight(1f).fillMaxHeight()
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f).fillMaxHeight())
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Perform Strip ("Живой пианист"): Voicing · Strum · Humanize
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .horizontalScroll(rememberScrollState())
                            .liquidGlassCard(cornerRadius = 9.dp, accent = StudioLoopIndigo)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "VOICING",
                            style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            color = StudioTextMuted
                        )
                        VoicingStyle.entries.forEach { st ->
                            val isSel = cfg.voicing == st
                            ToolbarPill(
                                label = st.labelRu,
                                active = isSel,
                                accent = StudioLoopIndigo,
                                testTag = "voicing_${st.name.lowercase()}",
                                onClick = { controller.setVoicingStyle(st) }
                            )
                        }

                        // Strum 0..45 ms
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.width(126.dp)
                        ) {
                            Text(
                                "STRUM ${cfg.strumMs.roundToInt()}мс",
                                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                color = StudioCyan
                            )
                            Slider(
                                value = cfg.strumMs,
                                onValueChange = { controller.setStrumMs(it) },
                                valueRange = 0f..45f,
                                modifier = Modifier.weight(1f).height(22.dp),
                                colors = SliderDefaults.colors(
                                    thumbColor = StudioCyan,
                                    activeTrackColor = StudioCyan,
                                    inactiveTrackColor = StudioBorder
                                )
                            )
                        }

                        // Humanize 0..100%
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.width(120.dp)
                        ) {
                            Text(
                                "HUM ${(cfg.humanize * 100f).roundToInt()}%",
                                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                color = StudioPlayGreen
                            )
                            Slider(
                                value = cfg.humanize,
                                onValueChange = { controller.setHumanize(it) },
                                valueRange = 0f..1f,
                                modifier = Modifier.weight(1f).height(22.dp),
                                colors = SliderDefaults.colors(
                                    thumbColor = StudioPlayGreen,
                                    activeTrackColor = StudioPlayGreen,
                                    inactiveTrackColor = StudioBorder
                                )
                            )
                        }
                    }
                }
            } else {
                AuraChordsArpEditor(
                    state = state,
                    onToggleArp = { controller.toggleArpEnabled() },
                    onToggleLatch = { controller.toggleLatchEnabled() },
                    onSelectMotion = { controller.selectArpMotion(it) },
                    onSetLength = { controller.setArpLength(it) },
                    onSetRate = { controller.setArpRate(it) },
                    onSetSwing = { controller.setArpSwing(it) },
                    onSetGate = { controller.setArpGate(it) },
                    onUpdateStep = { idx, fn -> controller.updateArpStep(idx, fn) }
                )
            }
        }

        // 3. BOTTOM PROGRESSION STRIP + 1-TAP TIMELINE EXPORT BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .liquidGlassBar(accentTint = StudioLoopIndigo)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Looped Preview Play / Stop
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(
                        active = state.isPreviewingProgression,
                        accent = StudioPlayGreen,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .appleBouncyClick(glowColor = StudioPlayGreen) { controller.toggleProgressionPreview() }
                    .padding(horizontal = 8.dp)
                    .testTag("aurachords_preview_prog_btn"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (state.isPreviewingProgression) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPreviewingProgression) "Остановить прослушивание" else "Прослушать прогрессию",
                        tint = if (state.isPreviewingProgression) StudioPlayGreen else StudioTextPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (state.isPreviewingProgression) "Стоп" else "Слушать",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary
                    )
                }
            }

            // Progression Slots (4-8 chords)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .testTag("aurachords_progression_strip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (cfg.progression.isEmpty()) {
                    Text(
                        text = "Лента прогрессии: жмите «+» на пэдах или «Подсказать»",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp),
                        color = StudioTextMuted,
                        maxLines = 1
                    )
                } else {
                    cfg.progression.forEachIndexed { idx, slot ->
                        val isPlayingSlot = state.isPreviewingProgression && state.previewingSlotIndex == idx
                        ProgressionSlotChip(
                            slot = slot,
                            index = idx,
                            totalCount = cfg.progression.size,
                            isPlaying = isPlayingSlot,
                            onAudition = { controller.auditionChordQuick(slot.chord) },
                            onCycleLength = { controller.cycleProgressionSlotLength(slot.id) },
                            onMoveLeft = { controller.moveProgressionSlot(idx, idx - 1) },
                            onMoveRight = { controller.moveProgressionSlot(idx, idx + 1) },
                            onRemove = { controller.removeProgressionSlot(slot.id) }
                        )
                    }
                    if (cfg.progression.isNotEmpty()) {
                        Text(
                            text = "Очистить",
                            style = MonoReadoutSmall.copy(fontSize = 9.sp),
                            color = StudioTextMuted,
                            modifier = Modifier
                                .clickable { controller.clearProgression() }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // 1-Tap Export: ✨ Вставить в клип
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = true, accent = StudioAapPurple, shape = RoundedCornerShape(8.dp))
                    .appleBouncyClick(glowColor = StudioAapPurple) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        controller.bakeProgressionToClip()
                    }
                    .padding(horizontal = 9.dp)
                    .testTag("aurachords_bake_clip_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "✨ В клип",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }

            // 1-Tap Bass Generator: 🎸 + Бас
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .liquidGlassCapsule(active = true, accent = StudioCyan, shape = RoundedCornerShape(8.dp))
                    .appleBouncyClick(glowColor = StudioCyan) {
                        controller.setShowBassGeneratorDialog(true)
                    }
                    .padding(horizontal = 9.dp)
                    .testTag("aurachords_bass_gen_btn"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = "Сгенерировать бас по прогрессии",
                        tint = StudioCyan,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "+ Бас",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary
                    )
                }
            }
        }
    }

    // ==================== MODALS & POPOVERS ====================

    if (showScalePicker) {
        ScalePickerPopover(
            scaleRoot = uiPrefs.scaleRoot,
            selectedScaleId = uiPrefs.scaleId,
            scaleLockEnabled = uiPrefs.scaleLockEnabled,
            onSelectRoot = { r ->
                prefsStore.setScaleRoot(r)
                controller.setTransposeRoot(r)
                onSyncProjectRoot(r)
            },
            onSelectScale = { sc ->
                prefsStore.setScaleId(sc.id)
                controller.setScaleId(sc.id)
            },
            onToggleScaleLock = { prefsStore.toggleScaleLock() },
            onDismiss = { showScalePicker = false }
        )
    }

    if (state.showSuggestPopover) {
        val suggestions = remember(state.lastSelectedChord, cfg.progression, cfg.transposeRoot, uiPrefs.scaleId) {
            controller.getCurrentSuggestions(cfg.transposeRoot, uiPrefs.scaleId)
        }
        AuraChordsSuggestDialog(
            anchorLabel = cfg.progression.lastOrNull()?.chord?.label
                ?: state.lastSelectedChord?.label
                ?: ChordPadSpec.noteName(cfg.transposeRoot),
            suggestions = suggestions,
            onAudition = { controller.auditionChordQuick(it) },
            onAddToProgression = { chord ->
                controller.auditionChordQuick(chord)
                controller.addChordToProgression(chord)
            },
            onDismiss = { controller.setShowSuggestPopover(false) }
        )
    }

    if (state.showBassGeneratorDialog) {
        AuraChordsBassDialog(
            onGenerate = { style, createNewTrack ->
                controller.generateBassLineFromProgression(style, createNewTrack)
            },
            onDismiss = { controller.setShowBassGeneratorDialog(false) }
        )
    }

    if (state.showDisableMidiFxPrompt) {
        AlertDialog(
            onDismissRequest = { controller.dismissDisableMidiFxPrompt(false) },
            containerColor = StudioPanelHigh,
            titleContentColor = StudioTextPrimary,
            textContentColor = StudioTextSecondary,
            title = { Text("Ноты вставлены на таймлайн", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Text(
                    "На дорожке включён живой MIDI FX AuraChords. Отключить его, чтобы готовые аккорды/арпеджио в клипе не обрабатывались повторно?",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { controller.dismissDisableMidiFxPrompt(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioAapPurple)
                ) {
                    Text("Отключить MIDI FX", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismissDisableMidiFxPrompt(false) }) {
                    Text("Оставить включённым", color = StudioTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ChordPadTile(
    index: Int,
    chord: ChordPadSpec,
    isPressed: Boolean,
    isLatched: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onAddToProgression: () -> Unit,
    modifier: Modifier = Modifier
) {
    val curPress by rememberUpdatedState(onPress)
    val curRelease by rememberUpdatedState(onRelease)
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "chord_pad_scale"
    )
    val activeAccent = when {
        isPressed -> StudioCyan
        isLatched -> StudioSoloAmber
        else -> StudioAapPurple
    }
    val bgColor by animateColorAsState(
        targetValue = when {
            isPressed -> StudioCyan.copy(alpha = 0.32f)
            isLatched -> StudioSoloAmber.copy(alpha = 0.24f)
            else -> StudioPanelHigh.copy(alpha = 0.85f)
        },
        label = "chord_pad_bg"
    )
    val notesHint = remember(chord) {
        chord.intervals.take(4).joinToString("·") { iv ->
            ChordPadSpec.noteName((chord.rootPitchClass + iv) % 12)
        }
    }

    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        bgColor,
                        StudioPanel.copy(alpha = 0.92f)
                    )
                )
            )
            .border(
                width = if (isPressed || isLatched) 1.5.dp else 1.dp,
                color = if (isPressed || isLatched) activeAccent else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp)
            )
            .pointerInput(index) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    val pointerId = down.id
                    try {
                        curPress()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed || change.isConsumed) {
                                change?.consume()
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        curRelease()
                    }
                }
            }
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("aurachords_pad_$index")
    ) {
        // Top-left subtle slot index + LED
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isPressed) StudioCyan else if (isLatched) StudioSoloAmber else StudioAapPurple.copy(alpha = 0.65f))
            )
            Text(
                text = "${index + 1}",
                style = MonoReadoutSmall.copy(fontSize = 8.sp),
                color = StudioTextMuted
            )
        }

        // Top-right "+" add-to-progression button (absorbs touch separately)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(24.dp)
                .clip(CircleShape)
                .background(StudioObsidian.copy(alpha = 0.72f))
                .border(0.8.dp, StudioAapPurple.copy(alpha = 0.6f), CircleShape)
                .clickable(onClick = onAddToProgression)
                .testTag("aurachords_pad_add_$index"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Добавить ${chord.label} в прогрессию",
                tint = StudioTextPrimary,
                modifier = Modifier.size(13.dp)
            )
        }

        // Center Chord Symbol & Notes Hint
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = chord.label,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = if (isPressed) Color.White else StudioTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = notesHint,
                style = MonoReadoutSmall.copy(fontSize = 8.sp),
                color = if (isPressed) StudioCyan else StudioTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProgressionSlotChip(
    slot: ProgressionSlot,
    index: Int,
    totalCount: Int,
    isPlaying: Boolean,
    onAudition: () -> Unit,
    onCycleLength: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isPlaying) StudioPlayGreen.copy(alpha = 0.25f) else StudioPanelHigh)
            .border(
                width = if (isPlaying) 1.5.dp else 1.dp,
                color = if (isPlaying) StudioPlayGreen else StudioAapPurple.copy(alpha = 0.55f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onAudition)
            .padding(horizontal = 6.dp)
            .testTag("progression_slot_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (index > 0) {
            Text(
                "‹",
                fontSize = 12.sp,
                color = StudioTextMuted,
                modifier = Modifier.clickable(onClick = onMoveLeft).padding(horizontal = 2.dp)
            )
        }
        Text(
            text = slot.chord.label,
            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = StudioTextPrimary,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(StudioObsidian)
                .border(0.8.dp, StudioCyan.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                .clickable(onClick = onCycleLength)
                .padding(horizontal = 4.dp, vertical = 1.dp)
                .testTag("progression_slot_len_$index")
        ) {
            Text(
                text = slot.lengthLabel,
                style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = StudioCyan
            )
        }
        if (index < totalCount - 1) {
            Text(
                "›",
                fontSize = 12.sp,
                color = StudioTextMuted,
                modifier = Modifier.clickable(onClick = onMoveRight).padding(horizontal = 2.dp)
            )
        }
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Удалить ${slot.chord.label}",
            tint = StudioTextMuted,
            modifier = Modifier
                .size(12.dp)
                .clickable(onClick = onRemove)
        )
    }
}

@Composable
private fun AuraChordsSuggestDialog(
    anchorLabel: String,
    suggestions: VoiceLeadingEngine.ChordSuggestionGroups,
    onAudition: (ChordPadSpec) -> Unit,
    onAddToProgression: (ChordPadSpec) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 520.dp)
                .liquidGlassCard(cornerRadius = 18.dp, accent = StudioSoloAmber, highlighted = true)
                .background(StudioPanel.copy(alpha = 0.94f), RoundedCornerShape(18.dp))
                .padding(14.dp)
                .verticalScroll(rememberScrollState())
                .testTag("aurachords_suggest_dialog"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = StudioSoloAmber, modifier = Modifier.size(18.dp))
                    Column {
                        Text("Подсказки продолжения", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                        Text("После аккорда $anchorLabel · тап — слушать, «+» — в ленту", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                    }
                }
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Закрыть подсказки",
                    tint = StudioTextSecondary,
                    modifier = Modifier.size(20.dp).clickable(onClick = onDismiss)
                )
            }

            SuggestionGroupRow(
                title = "Спокойные (Диатонические)",
                accent = StudioPlayGreen,
                chords = suggestions.diatonic,
                onAudition = onAudition,
                onAdd = onAddToProgression
            )
            SuggestionGroupRow(
                title = "Нуар / Кино (Модальные замены)",
                accent = StudioAapPurple,
                chords = suggestions.noirCinema,
                onAudition = onAudition,
                onAdd = onAddToProgression
            )
            SuggestionGroupRow(
                title = "Джазовые (Вторичные доминанты и тритоны)",
                accent = StudioSoloAmber,
                chords = suggestions.jazzSubstitutions,
                onAudition = onAudition,
                onAdd = onAddToProgression
            )
        }
    }
}

@Composable
private fun SuggestionGroupRow(
    title: String,
    accent: Color,
    chords: List<ChordPadSpec>,
    onAudition: (ChordPadSpec) -> Unit,
    onAdd: (ChordPadSpec) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = title,
            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = accent
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chords.forEach { chord ->
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .clickable { onAudition(chord) }
                        .padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = chord.label,
                        style = MonoReadoutSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .clickable { onAdd(chord) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Добавить ${chord.label}",
                            tint = Color.Black,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuraChordsBassDialog(
    onGenerate: (BassLineStyle, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedStyle by remember { mutableStateOf(BassLineStyle.LONG_SUB) }
    var createNewTrack by remember { mutableStateOf(true) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 310.dp, max = 460.dp)
                .liquidGlassCard(cornerRadius = 18.dp, accent = StudioCyan, highlighted = true)
                .background(StudioPanel.copy(alpha = 0.95f), RoundedCornerShape(18.dp))
                .padding(16.dp)
                .testTag("aurachords_bass_dialog"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "🎸 Генератор баса по прогрессии",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = StudioTextPrimary
                )
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Закрыть",
                    tint = StudioTextSecondary,
                    modifier = Modifier.size(20.dp).clickable(onClick = onDismiss)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BassLineStyle.entries.forEach { style ->
                    val isSel = selectedStyle == style
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) StudioCyan.copy(alpha = 0.2f) else StudioObsidian)
                            .border(1.dp, if (isSel) StudioCyan else StudioBorder, RoundedCornerShape(10.dp))
                            .clickable { selectedStyle = style }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("bass_style_${style.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(style.labelRu, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                            Text(style.subtitleRu, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                        }
                        if (isSel) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(StudioCyan))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioPanelHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Создать новую бас-дорожку", style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
                    Text(
                        if (createNewTrack) "Автовыбор пресета AuraDiva / AuraWave Bass" else "Записать клип на текущую дорожку",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp),
                        color = StudioTextSecondary
                    )
                }
                Switch(
                    checked = createNewTrack,
                    onCheckedChange = { createNewTrack = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = StudioCyan)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                OutlinedButton(onClick = onDismiss) {
                    Text("Отмена", color = StudioTextSecondary)
                }
                Button(
                    onClick = { onGenerate(selectedStyle, createNewTrack) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                    modifier = Modifier.testTag("aurachords_bass_confirm_btn")
                ) {
                    Text("Создать бас", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ToolbarPill(
    label: String,
    active: Boolean,
    accent: Color,
    testTag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(26.dp)
            .liquidGlassCapsule(active = active, accent = accent, shape = RoundedCornerShape(7.dp))
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) accent else StudioTextSecondary,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text = label,
            style = MonoReadoutSmall.copy(
                fontSize = 9.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (active) StudioTextPrimary else StudioTextSecondary,
            maxLines = 1
        )
    }
}
