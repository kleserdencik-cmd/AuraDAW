package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.TrackEntity
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.FretboardLayoutPreset
import com.example.viewmodel.MusicalScale
import com.example.viewmodel.NoteRepeatRate
import com.example.viewmodel.PlaySurfaceMode
import com.example.viewmodel.SideControlMode
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.SurfaceSizePreset
import com.example.viewmodel.VelocityInputMode

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/**
 * Full Logic Pro for iPad Play Surfaces Drawer (Guide pp. 93-102):
 * - 5 Surfaces: Keyboard (S/M/L, Sustain+Lock, Note Names, Poly-Pitch), Drum Pads (8/12, Bank < >, Icons/GM Names, Y-Velocity),
 *   Fretboard (Guitar/Drop D/Bass/Ukulele, Edit String Tuning, Transpose, Vertical Pitch Bend, Fretless),
 *   Chord Strips, Guitar Strips (strummable 6 strings)
 * - Toggleable Side Controls (Pitch Bend & Mod Wheels <-> Note Repeat Rate/Gate + Velocity Mode/Range)
 * - Lock Play Surface toggle + Root Note / Scale picker
 */
@Composable
fun PlaySurfacesDrawer(
    track: TrackEntity?,
    uiState: StudioUiState,
    onSelectMode: (PlaySurfaceMode) -> Unit,
    onToggleLock: () -> Unit,
    onToggleSideControls: () -> Unit,
    onSideControlModeChange: (SideControlMode) -> Unit,
    onPitchBendChange: (Float) -> Unit,
    onModWheelChange: (Float) -> Unit,
    onNoteRepeatRateChange: (NoteRepeatRate) -> Unit,
    onNoteRepeatGateChange: (Float) -> Unit,
    onVelocityModeChange: (VelocityInputMode) -> Unit,
    onFixedVelocityChange: (Int) -> Unit,
    onShiftOctave: (Int) -> Unit,
    onSetRootNote: (Int) -> Unit,
    onSelectScale: (MusicalScale) -> Unit,
    onSetSustain: (Boolean) -> Unit,
    onToggleSustainLock: () -> Unit,
    onKeyboardSizeChange: (SurfaceSizePreset) -> Unit,
    onToggleKeyNoteNames: () -> Unit,
    onTogglePolyPitchBend: () -> Unit,
    onDrumPadSizeChange: (SurfaceSizePreset) -> Unit,
    onToggleDrumIcons: () -> Unit,
    onToggleGmDrumNames: () -> Unit,
    onShiftDrumBank: (Int) -> Unit,
    onFretboardLayoutChange: (FretboardLayoutPreset) -> Unit,
    onUpdateFretboardStringTuning: (Int, Int) -> Unit,
    onShiftFretboardTranspose: (Int) -> Unit,
    onToggleFretless: () -> Unit,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    onTriggerChord: (List<Int>, Long) -> Unit,
    onToggleSpotErase: () -> Unit = {},
    onToggleChordStripsEditMode: () -> Unit = {},
    onUpdateCustomChordStrip: (Int, com.example.audio.CustomChordSpec) -> Unit = { _, _ -> },
    onResetChordStripsToKey: () -> Unit = {},
    isExpandedFullscreen: Boolean = false,
    onToggleExpandFullscreen: () -> Unit = {},
    auraChordsContent: (@Composable () -> Unit)? = null,
    auraOrbitContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val accent = track?.let { trackColorForIndex(it.colorIndex) } ?: StudioCyan
    val prefsStore = com.example.ui.theme.LocalStudioUiPrefsStore.current
    val uiPrefs by prefsStore.state.collectAsStateWithLifecycle()
    val activeCatalogScale = remember(uiPrefs.scaleId) { com.example.audio.ScaleCatalog.findById(uiPrefs.scaleId) }
    var showSurfaceTypeMenu by remember { mutableStateOf(false) }
    var showSettingsMenu by remember { mutableStateOf(false) }
    var showTuningEditor by remember { mutableStateOf(false) }
    var showScalePicker by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().background(StudioObsidian)) {
        // Logic Pro Play Surface Top Bar (Liquid Glass header)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .liquidGlassBar(enabled = uiState.appSettings.liquidGlassEnabled)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Side Controls Toggle
            SurfacePillBtn(
                label = "Контроллеры",
                active = uiState.showSideControls,
                accent = StudioCyan,
                onClick = onToggleSideControls,
                testTag = "surface_side_controls_btn"
            )

            // Surface Type Liquid Sliding Pill Switcher
            val surfaceModes = PlaySurfaceMode.entries
            val selectedSurfaceIdx = surfaceModes.indexOf(uiState.playSurfaceMode)
            LiquidSlidingPillRow(
                selectedIndex = selectedSurfaceIdx,
                itemCount = surfaceModes.size,
                accentColor = accent,
                pillHeight = 26.dp,
                itemSpacing = 2.dp,
                containerPadding = 2.dp,
                modifier = Modifier.testTag("surface_type_dropdown")
            ) { registerItem ->
                surfaceModes.forEachIndexed { idx, m ->
                    val isSel = idx == selectedSurfaceIdx
                    Box(
                        modifier = registerItem(idx)
                            .height(26.dp)
                            .clip(CircleShape)
                            .appleBouncyClick(glowColor = accent) { onSelectMode(m) }
                            .padding(horizontal = 9.dp)
                            .testTag("surface_tab_${m.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = m.label,
                            style = MonoReadoutSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSel) Color.White else StudioTextSecondary
                        )
                    }
                }
            }

            // Lock Surface Toggle
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (uiState.playSurfaceLocked) StudioLoopIndigo.copy(alpha = 0.25f) else StudioObsidian)
                    .border(1.dp, if (uiState.playSurfaceLocked) StudioLoopIndigo else StudioBorder, RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleLock)
                    .testTag("surface_lock_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (uiState.playSurfaceLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Заблокировать поверхность",
                    tint = if (uiState.playSurfaceLocked) StudioLoopIndigo else StudioTextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            // Mode-Specific Controls
            when (uiState.playSurfaceMode) {
                PlaySurfaceMode.KEYBOARD -> {
                    OctaveStepBtn("−") { onShiftOctave(-1) }
                    Text("C${uiState.playSurfaceOctave}", style = MonoReadoutSmall, color = StudioTextPrimary)
                    OctaveStepBtn("+") { onShiftOctave(1) }

                    // Sustain & Sustain Lock
                    SurfacePillBtn(
                        label = if (uiState.sustainLocked) "SUS 🔒" else "SUS",
                        active = uiState.sustainActive,
                        accent = StudioLoopIndigo,
                        onClick = onToggleSustainLock,
                        testTag = "surface_sustain_btn"
                    )

                    // Root + Scale (synchronized with Piano Roll ScaleCatalog!)
                    SurfacePillBtn(
                        label = "Тоника: ${com.example.audio.ScaleCatalog.rootName(uiPrefs.scaleRoot)}",
                        active = false,
                        accent = StudioPlayGreen,
                        onClick = {
                            val next = (uiPrefs.scaleRoot + 1) % 12
                            prefsStore.setScaleRoot(next)
                            onSetRootNote(next)
                        }
                    )
                    SurfacePillBtn(
                        label = "${activeCatalogScale.shortLabel} ▾",
                        active = activeCatalogScale.id != com.example.audio.ScaleCatalog.CHROMATIC.id,
                        accent = StudioPlayGreen,
                        onClick = { showScalePicker = true }
                    )
                }
                PlaySurfaceMode.DRUM_PADS -> {
                    OctaveStepBtn("<") { onShiftDrumBank(-1) }
                    Text("БАНК ${uiState.drumBankOffset + 1}", style = MonoReadoutSmall, color = StudioTextPrimary)
                    OctaveStepBtn(">") { onShiftDrumBank(1) }
                }
                PlaySurfaceMode.FRETBOARD -> {
                    SurfacePillBtn(
                        label = uiState.fretboardLayout.label,
                        active = true,
                        accent = StudioCyan,
                        onClick = {
                            val all = FretboardLayoutPreset.entries
                            onFretboardLayoutChange(all[(all.indexOf(uiState.fretboardLayout) + 1) % all.size])
                        }
                    )
                    OctaveStepBtn("−") { onShiftFretboardTranspose(-1) }
                    Text("TR ${if (uiState.fretboardTranspose >= 0) "+" else ""}${uiState.fretboardTranspose}", style = MonoReadoutSmall, color = StudioTextPrimary)
                    OctaveStepBtn("+") { onShiftFretboardTranspose(1) }
                    SurfacePillBtn("Строй", showTuningEditor, StudioLoopIndigo, { showTuningEditor = !showTuningEditor })
                    SurfacePillBtn(if (uiState.fretlessMode) "Безлад." else "Лады", uiState.fretlessMode, StudioPlayGreen, onToggleFretless)
                }
                PlaySurfaceMode.CHORD_STRIPS -> {
                    // AuraChords owns its own full Key/Scale/Bank/VL/Arp top bar
                }
                PlaySurfaceMode.ORBIT -> {
                    // AuraOrbit owns its own full RINGS/FUGUE/Preset/Remix/Dump/Scale top bar
                }
                PlaySurfaceMode.GUITAR_STRIPS -> {
                    SurfacePillBtn(
                        label = "Тональность: ${MUSICAL_KEY_ROOTS[uiState.playSurfaceRootNote]}",
                        active = true,
                        accent = StudioPlayGreen,
                        onClick = { onSetRootNote((uiState.playSurfaceRootNote + 1) % 12) }
                    )
                }
            }

            // Fullscreen / Split-Screen Toggle (for AuraChords & Play Surfaces)
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isExpandedFullscreen) StudioCyan.copy(alpha = 0.22f) else StudioObsidian)
                    .border(1.dp, if (isExpandedFullscreen) StudioCyan else StudioBorder, RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleExpandFullscreen)
                    .testTag("surface_expand_fullscreen_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isExpandedFullscreen) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                    contentDescription = if (isExpandedFullscreen) "Свернуть в половину экрана" else "Развернуть на весь экран",
                    tint = if (isExpandedFullscreen) StudioCyan else StudioTextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            // Surface Settings Popover
            Box {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioObsidian)
                        .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                        .clickable { showSettingsMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Настройки поверхности", tint = StudioTextSecondary, modifier = Modifier.size(15.dp))
                }
                StudioGlassDropdownMenu(
                    expanded = showSettingsMenu,
                    onDismissRequest = { showSettingsMenu = false },
                    title = "Настройки поверхности",
                    accentRim = StudioCyan
                ) {
                    when (uiState.playSurfaceMode) {
                        PlaySurfaceMode.KEYBOARD -> {
                            SurfaceSizePreset.entries.forEach { sz ->
                                DropdownMenuItem(
                                    text = { Text("Размер клавиш: ${sz.label}${if (uiState.keyboardSize == sz) " ✓" else ""}") },
                                    onClick = { showSettingsMenu = false; onKeyboardSizeChange(sz) }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Имена нот: ${if (uiState.showKeyNoteNames) "Вкл" else "Выкл"}") },
                                onClick = { showSettingsMenu = false; onToggleKeyNoteNames() }
                            )
                            DropdownMenuItem(
                                text = { Text("Полифонич. Pitch Bend (слайд): ${if (uiState.polyPitchBend) "Вкл" else "Выкл"}") },
                                onClick = { showSettingsMenu = false; onTogglePolyPitchBend() }
                            )
                        }
                        PlaySurfaceMode.DRUM_PADS -> {
                            SurfaceSizePreset.entries.forEach { sz ->
                                DropdownMenuItem(
                                    text = { Text("Сетка пэдов: ${if (sz == SurfaceSizePreset.SMALL) "12 пэдов" else "8 пэдов"} (${sz.label})") },
                                    onClick = { showSettingsMenu = false; onDrumPadSizeChange(sz) }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("GM-названия барабанов: ${if (uiState.showGmDrumNames) "Вкл" else "Выкл"}") },
                                onClick = { showSettingsMenu = false; onToggleGmDrumNames() }
                            )
                            DropdownMenuItem(
                                text = { Text("Иконки ударных: ${if (uiState.showDrumIcons) "Вкл" else "Выкл"}") },
                                onClick = { showSettingsMenu = false; onToggleDrumIcons() }
                            )
                        }
                        else -> {
                            DropdownMenuItem(
                                text = { Text("Сбросить Pitch Bend") },
                                onClick = { showSettingsMenu = false; onPitchBendChange(0f) }
                            )
                        }
                    }
                }
            }

            if (uiState.isRecording) {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(StudioRecordCrimson.copy(alpha = 0.22f))
                        .border(1.dp, StudioRecordCrimson, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(StudioRecordCrimson))
                    Text("REC", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = StudioRecordCrimson)
                }
            }
        }

        // Inline Edit String Tuning Bar for Fretboard
        if (uiState.playSurfaceMode == PlaySurfaceMode.FRETBOARD && showTuningEditor) {
            Row(
                modifier = Modifier.fillMaxWidth().background(StudioPanel).border(0.5.dp, StudioBorder)
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Строй струн:", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioLoopIndigo)
                uiState.fretboardTunings.forEachIndexed { idx, midi ->
                    val name = "${MUSICAL_KEY_ROOTS[midi % 12]}${(midi / 12) - 1}"
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        OctaveStepBtn("−") { onUpdateFretboardStringTuning(idx, -1) }
                        Text("S${idx + 1}:$name", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextPrimary)
                        OctaveStepBtn("+") { onUpdateFretboardStringTuning(idx, 1) }
                    }
                }
            }
        }

        // Main Body: Optional Side Controls + Play Surface (with bottom clearance for floating glass dock)
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 66.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (uiState.showSideControls) {
                PlaySurfaceSideControlsStrip(
                    sideMode = uiState.sideControlMode,
                    pitchBend = uiState.pitchBendNormalized,
                    modWheel = uiState.modWheelValue,
                    noteRepeatRate = uiState.noteRepeatRate,
                    noteRepeatGate = uiState.noteRepeatGate,
                    velocityMode = uiState.velocityMode,
                    fixedVelocity = uiState.fixedVelocity,
                    accentColor = accent,
                    onSideModeChange = onSideControlModeChange,
                    onPitchBendChange = onPitchBendChange,
                    onModWheelChange = onModWheelChange,
                    onNoteRepeatRateChange = onNoteRepeatRateChange,
                    onNoteRepeatGateChange = onNoteRepeatGateChange,
                    onVelocityModeChange = onVelocityModeChange,
                    onFixedVelocityChange = onFixedVelocityChange,
                    spotEraseActive = uiState.spotEraseActive,
                    onToggleSpotErase = onToggleSpotErase
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (uiState.playSurfaceMode) {
                    PlaySurfaceMode.KEYBOARD -> KeyboardPlaySurface(
                        baseOctave = uiState.playSurfaceOctave,
                        rootNote = uiPrefs.scaleRoot,
                        catalogScale = activeCatalogScale,
                        sizePreset = uiState.keyboardSize,
                        showNoteNames = uiState.showKeyNoteNames,
                        velocityMode = uiState.velocityMode,
                        accent = accent,
                        onNoteOn = onNoteOn,
                        onNoteOff = onNoteOff
                    )
                    PlaySurfaceMode.DRUM_PADS -> DrumPadsPlaySurface(
                        sizePreset = uiState.drumPadSize,
                        bankOffset = uiState.drumBankOffset,
                        showGmNames = uiState.showGmDrumNames,
                        velocityMode = uiState.velocityMode,
                        onPadHit = { p, vel -> onNoteOn(p, vel); onNoteOff(p) }
                    )
                    PlaySurfaceMode.FRETBOARD -> MultiTouchFretboardSurface(
                        openStringsMidi = uiState.fretboardTunings,
                        transpose = uiState.fretboardTranspose,
                        rootNote = uiState.playSurfaceRootNote,
                        scale = uiState.playSurfaceScale,
                        fretless = uiState.fretlessMode,
                        accentColor = accent,
                        onNoteOn = onNoteOn,
                        onNoteOff = onNoteOff,
                        onPitchBendChange = onPitchBendChange
                    )
                    PlaySurfaceMode.CHORD_STRIPS -> {
                        if (auraChordsContent != null) {
                            auraChordsContent()
                        } else {
                            ChordStripsPlaySurface(
                                strips = uiState.customChordStrips,
                                editMode = uiState.chordStripsEditMode,
                                sustainActive = uiState.sustainActive,
                                sustainLocked = uiState.sustainLocked,
                                onToggleEditMode = onToggleChordStripsEditMode,
                                onUpdateStrip = onUpdateCustomChordStrip,
                                onResetStripsToKey = onResetChordStripsToKey,
                                onSustainChange = onSetSustain,
                                onToggleSustainLock = onToggleSustainLock,
                                onTriggerChord = onTriggerChord,
                                onNoteOn = onNoteOn,
                                onNoteOff = onNoteOff
                            )
                        }
                    }
                    PlaySurfaceMode.ORBIT -> {
                        auraOrbitContent?.invoke()
                    }
                    PlaySurfaceMode.GUITAR_STRIPS -> GuitarStripsPlaySurface(
                        strips = uiState.customChordStrips,
                        editMode = uiState.chordStripsEditMode,
                        onToggleEditMode = onToggleChordStripsEditMode,
                        onUpdateStrip = onUpdateCustomChordStrip,
                        onResetStripsToKey = onResetChordStripsToKey,
                        onTriggerChord = onTriggerChord,
                        onNoteOn = onNoteOn,
                        onNoteOff = onNoteOff
                    )
                }
            }
        }
    }

    if (showScalePicker) {
        ScalePickerPopover(
            scaleRoot = uiPrefs.scaleRoot,
            selectedScaleId = uiPrefs.scaleId,
            scaleLockEnabled = uiPrefs.scaleLockEnabled,
            onSelectRoot = { r ->
                prefsStore.setScaleRoot(r)
                onSetRootNote(r)
            },
            onSelectScale = { sc ->
                prefsStore.setScaleId(sc.id)
                val mapped = when (sc.id) {
                    "chromatic" -> MusicalScale.CHROMATIC
                    "major" -> MusicalScale.MAJOR
                    "minor_pentatonic" -> MusicalScale.MINOR_PENT
                    "dorian" -> MusicalScale.DORIAN
                    else -> if (3 in sc.intervals) MusicalScale.MINOR else MusicalScale.MAJOR
                }
                onSelectScale(mapped)
            },
            onToggleScaleLock = { prefsStore.toggleScaleLock() },
            onDismiss = { showScalePicker = false }
        )
    }
}

@Composable
private fun SurfacePillBtn(label: String, active: Boolean, accent: Color, onClick: () -> Unit, testTag: String = "") {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else StudioObsidian)
            .border(1.dp, if (active) accent else StudioBorder, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(label, style = MonoReadoutSmall.copy(fontSize = 10.sp), color = if (active) StudioTextPrimary else StudioTextSecondary)
    }
}

@Composable
private fun OctaveStepBtn(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)).background(StudioPanelHigh)
            .border(1.dp, StudioBorder, RoundedCornerShape(5.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary) }
}

@Composable
private fun KeyboardPlaySurface(
    baseOctave: Int,
    rootNote: Int,
    catalogScale: com.example.audio.ScaleDefinition,
    sizePreset: SurfaceSizePreset,
    showNoteNames: Boolean,
    velocityMode: VelocityInputMode,
    accent: Color,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit
) {
    val whiteOffsets = remember(sizePreset) {
        when (sizePreset) {
            SurfaceSizePreset.LARGE -> listOf(0, 2, 4, 5, 7, 9, 11, 12, 14, 16)
            SurfaceSizePreset.MEDIUM -> listOf(0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24)
            SurfaceSizePreset.SMALL -> listOf(0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24, 26, 28, 29, 31, 33, 35)
        }
    }
    val blackSlots = remember(whiteOffsets) {
        val slots = mutableListOf<Pair<Int, Int>>()
        whiteOffsets.forEachIndexed { idx, semi ->
            val mod = semi % 12
            if (mod in setOf(0, 2, 5, 7, 9) && idx < whiteOffsets.lastIndex) slots.add((semi + 1) to idx)
        }
        slots
    }

    val startMidi = (baseOctave + 1) * 12
    val curStart by rememberUpdatedState(startMidi)
    val curOn by rememberUpdatedState(onNoteOn)
    val curOff by rememberUpdatedState(onNoteOff)
    val curVelMode by rememberUpdatedState(velocityMode)
    val pointerToPitch = remember { mutableMapOf<PointerId, Int>() }
    var pressedPitches by remember { mutableStateOf<Set<Int>>(emptySet()) }

    DisposableEffect(baseOctave, sizePreset) {
        onDispose {
            pointerToPitch.values.toSet().forEach { curOff(it) }
            pointerToPitch.clear()
            pressedPitches = emptySet()
        }
    }

    fun hitKey(pos: Offset, w: Float, h: Float): Int? {
        if (w <= 0f || h <= 0f || pos.x !in 0f..w || pos.y !in 0f..h) return null
        val whiteW = w / whiteOffsets.size
        val blackW = whiteW * 0.64f
        if (pos.y <= h * 0.58f) {
            for ((semi, slotIdx) in blackSlots) {
                val left = (slotIdx + 1) * whiteW - blackW / 2f
                if (pos.x in left..(left + blackW)) return (curStart + semi).coerceIn(24, 96)
            }
        }
        val idx = (pos.x / whiteW).toInt().coerceIn(0, whiteOffsets.lastIndex)
        return (curStart + whiteOffsets[idx]).coerceIn(24, 96)
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().testTag("play_surface_keyboard").pointerInput(whiteOffsets) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    var changed = false
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    for (change in event.changes) {
                        if (change.pressed) {
                            val newPitch = hitKey(change.position, w, h)
                            val prev = pointerToPitch[change.id]
                            if (prev != newPitch) {
                                if (prev != null) {
                                    pointerToPitch.remove(change.id)
                                    if (prev !in pointerToPitch.values) curOff(prev)
                                }
                                if (newPitch != null) {
                                    val held = newPitch in pointerToPitch.values
                                    pointerToPitch[change.id] = newPitch
                                    if (!held) {
                                        val vel = if (curVelMode == VelocityInputMode.Y_POSITION) (55 + ((change.position.y / h) * 72f).toInt()).coerceIn(40, 127) else 108
                                        curOn(newPitch, vel)
                                    }
                                }
                                changed = true
                            }
                            change.consume()
                        } else {
                            val prev = pointerToPitch.remove(change.id)
                            if (prev != null) {
                                if (prev !in pointerToPitch.values) curOff(prev)
                                changed = true
                            }
                            change.consume()
                        }
                    }
                    if (changed) pressedPitches = pointerToPitch.values.toSet()
                }
            }
        }
    ) {
        val whiteW = maxWidth / whiteOffsets.size
        val blackW = whiteW * 0.64f
        val blackH = maxHeight * 0.58f

        val isScaleHighlighted = catalogScale.id != com.example.audio.ScaleCatalog.CHROMATIC.id
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
            whiteOffsets.forEach { semi ->
                val pitch = (startMidi + semi).coerceIn(24, 96)
                val rel = (((pitch - rootNote) % 12) + 12) % 12
                val inScale = rel in catalogScale.intervalSet
                val pressed = pitch in pressedPitches
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(bottomStart = 7.dp, bottomEnd = 7.dp, topStart = 2.dp, topEnd = 2.dp))
                        .background(
                            when {
                                pressed -> accent
                                isScaleHighlighted && rel == 0 -> Color(0xFFD5F7FF)
                                isScaleHighlighted && !inScale -> Color(0xFFB4BDC9)
                                else -> Color(0xFFE8ECF2)
                            }
                        )
                        .border(1.dp, Color(0xFF94A3B8), RoundedCornerShape(bottomStart = 7.dp, bottomEnd = 7.dp))
                        .padding(bottom = 6.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (inScale && isScaleHighlighted) {
                            Box(Modifier.size(if (rel == 0) 7.dp else 6.dp).clip(CircleShape).background(if (pressed) Color.White else if (rel == 0) StudioCyan else accent))
                        }
                        if (showNoteNames) {
                            Text(if (semi % 12 == 0) "C${(pitch / 12) - 1}" else NOTE_NAMES[pitch % 12], style = MonoReadoutSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold), color = if (pressed) Color.Black else Color(0xFF334155))
                        }
                    }
                }
            }
        }
        blackSlots.forEach { (semi, slotIdx) ->
            val pitch = (startMidi + semi).coerceIn(24, 96)
            val rel = (((pitch - rootNote) % 12) + 12) % 12
            val inScale = rel in catalogScale.intervalSet
            val pressed = pitch in pressedPitches
            Box(
                modifier = Modifier.offset(x = whiteW * (slotIdx + 1) - blackW / 2f).width(blackW).height(blackH)
                    .clip(RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp))
                    .background(if (pressed) accent else if (isScaleHighlighted && rel == 0) Color(0xFF153848) else Color(0xFF14171E))
                    .border(1.dp, Color(0xFF3A3F4B), RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp))
                    .padding(bottom = 5.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (inScale && isScaleHighlighted) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(if (pressed) Color.White else if (rel == 0) StudioCyan else accent))
                }
            }
        }
    }
}

@Composable
private fun DrumPadsPlaySurface(
    sizePreset: SurfaceSizePreset,
    bankOffset: Int,
    showGmNames: Boolean,
    velocityMode: VelocityInputMode,
    onPadHit: (Int, Int) -> Unit
) {
    val shift = bankOffset * 12
    val rows = remember(sizePreset, shift) {
        val r1 = listOf(Triple("CHH", 42 + shift, Color(0xFF64D2FF)), Triple("OHH", 46 + shift, Color(0xFF64D2FF)), Triple("LO TOM", 43 + shift, Color(0xFFBF5AF2)), Triple("HI TOM", 47 + shift, Color(0xFFBF5AF2)))
        val r2 = listOf(Triple("KICK", 36 + shift, Color(0xFFFF375F)), Triple("SNARE", 38 + shift, Color(0xFFFF9F0A)), Triple("CLAP", 39 + shift, Color(0xFFFFD60A)), Triple("RIM", 37 + shift, Color(0xFF30D158)))
        val r0 = listOf(Triple("CRASH", 49 + shift, Color(0xFF38BDF8)), Triple("RIDE", 51 + shift, Color(0xFF38BDF8)), Triple("PERC 1", 54 + shift, Color(0xFFAC8E68)), Triple("PERC 2", 56 + shift, Color(0xFFAC8E68)))
        if (sizePreset == SurfaceSizePreset.SMALL) listOf(r0, r1, r2) else listOf(r1, r2)
    }
    val curHit by rememberUpdatedState(onPadHit)
    val curVelMode by rememberUpdatedState(velocityMode)
    val pointerToPitch = remember { mutableMapOf<PointerId, Int>() }
    var pressedPitches by remember { mutableStateOf<Set<Int>>(emptySet()) }

    Column(
        modifier = Modifier.fillMaxSize().testTag("play_surface_drum_pads").pointerInput(rows) {
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Main)
                    var changed = false
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    for (ch in ev.changes) {
                        if (ch.pressed) {
                            val rIdx = ((ch.position.y / h) * rows.size).toInt().coerceIn(0, rows.lastIndex)
                            val cIdx = ((ch.position.x / w) * 4).toInt().coerceIn(0, 3)
                            val pitch = rows[rIdx][cIdx].second.coerceIn(24, 96)
                            if (pointerToPitch[ch.id] != pitch) {
                                pointerToPitch[ch.id] = pitch
                                val cellTop = rIdx * (h / rows.size)
                                val relY = ((ch.position.y - cellTop) / (h / rows.size)).coerceIn(0f, 1f)
                                val vel = if (curVelMode == VelocityInputMode.Y_POSITION) (55 + ((1f - relY) * 72f).toInt()).coerceIn(45, 127) else 114
                                curHit(pitch, vel)
                                changed = true
                            }
                            ch.consume()
                        } else {
                            if (pointerToPitch.remove(ch.id) != null) changed = true
                            ch.consume()
                        }
                    }
                    if (changed) pressedPitches = pointerToPitch.values.toSet()
                }
            }
        },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rows.forEach { row ->
            Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, pitch, padColor) ->
                    val pressed = pitch in pressedPitches
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                            .background(if (pressed) padColor.copy(alpha = 0.8f) else StudioPanelHigh)
                            .border(if (pressed) 2.dp else 1.dp, if (pressed) Color.White else padColor.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                            .padding(8.dp).testTag("drum_pad_$pitch")
                    ) {
                        Box(Modifier.align(Alignment.TopStart).width(20.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (pressed) Color.White else padColor))
                        Column(modifier = Modifier.align(Alignment.BottomStart)) {
                            if (showGmNames) Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = if (pressed) Color.Black else StudioTextPrimary)
                            Text("MIDI $pitch", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = if (pressed) Color.Black.copy(alpha = 0.7f) else StudioTextSecondary)
                        }
                    }
                }
            }
        }
    }
}
