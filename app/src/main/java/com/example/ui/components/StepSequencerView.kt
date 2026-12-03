package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.ChordAnalyzer
import com.example.audio.StepCellData
import com.example.audio.StepPatternConfig
import com.example.audio.StepRowConfig
import com.example.audio.StepSequencerEngine
import com.example.data.DefaultRegionType
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.PitchSourceMode
import com.example.data.StepAutomationMode
import com.example.data.StepDisplayValuesMode
import com.example.data.StepEditMode
import com.example.data.StepPlaybackDirection
import com.example.data.StepRateOption
import com.example.data.StepSortType
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.trackColorForIndex
import kotlin.math.roundToInt

/**
 * Logic Pro for iPad Step Sequencer (Guide pp. 283-317):
 * - 12 Edit Modes across 2 pages, Row Headers with 7 Playback Directions, Rotate, Copy/Paste Row, Subrows
 * - Live Record (Velocity, Note Length, Quantize, MPE, Mono) & Step Record (MIDI In with cursor)
 * - Patterns Browser, Track Templates, Step Select (Copy/Paste/Repeat/Clear), Pattern Functions (Transpose/Rotate/Inc-Dec/Sort/Delete Unused/Auto-Zoom)
 */
@Composable
fun StepSequencerView(
    regionName: String,
    pattern: StepPatternConfig,
    isDrumTrack: Boolean,
    playheadBeat: Double,
    regionStartBeat: Double,
    learnMode: String,
    selectedRowId: String?,
    hasPageClipboard: Boolean,
    liveRecord: Boolean,
    midiIn: Boolean,
    templates: Map<String, String>,
    onUpdatePattern: ((StepPatternConfig) -> StepPatternConfig) -> Unit,
    onSetLearnMode: (String) -> Unit,
    onSelectRow: (String?) -> Unit,
    onToggleLiveRecord: () -> Unit,
    onToggleMidiIn: () -> Unit,
    onCopyPage: (StepPatternConfig, Int, Boolean) -> Unit,
    onPastePage: (Int) -> Unit,
    onClearPage: (Int) -> Unit,
    onSaveTemplate: (String, StepPatternConfig) -> Unit,
    onConvertToMidi: () -> Unit,
    onSeparateByKitPiece: () -> Unit,
    onResizeDrawerDelta: (Float) -> Unit,
    onClose: () -> Unit,
    // Part 4 Advanced Step Sequencer parameters (pp. 301-317)
    liveRecVelocity: Boolean = true,
    liveRecNoteLength: Boolean = true,
    liveRecQuantize: Boolean = true,
    liveRecMpe: Boolean = false,
    stepSelectMode: Boolean = false,
    selectedStepCoord: Pair<String, Int>? = null,
    hasStepClipboard: Boolean = false,
    hasRowClipboard: Boolean = false,
    midiInCursor: Int = 0,
    verticalAutoZoom: Boolean = false,
    zoomFocusedRow: Boolean = false,
    onOpenPatternsBrowser: () -> Unit = {},
    onToggleLiveRecVelocity: () -> Unit = {},
    onToggleLiveRecNoteLength: () -> Unit = {},
    onToggleLiveRecQuantize: () -> Unit = {},
    onToggleLiveRecMpe: () -> Unit = {},
    onToggleStepSelectMode: () -> Unit = {},
    onSelectStepCell: (String, Int) -> Unit = { _, _ -> },
    onCopySelectedStep: () -> Unit = {},
    onPasteSelectedStep: () -> Unit = {},
    onRepeatSelectedStep: () -> Unit = {},
    onClearSelectedStep: () -> Unit = {},
    onCopyRow: (StepRowConfig) -> Unit = {},
    onPasteRow: (String, Boolean) -> Unit = { _, _ -> },
    onSaveTrackTemplate: () -> Unit = {},
    onClearTrackTemplate: () -> Unit = {},
    onToggleVerticalAutoZoom: () -> Unit = {},
    onToggleZoomFocusedRow: () -> Unit = {},
    onOpenStepInspector: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var editModePage by remember { mutableIntStateOf(0) }
    var addRowMenuOpen by remember { mutableStateOf(false) }
    var rateMenuOpen by remember { mutableStateOf(false) }
    var lengthMenuOpen by remember { mutableStateOf(false) }
    var pitchMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var functionsMenuOpen by remember { mutableStateOf(false) }
    var recOptsMenuOpen by remember { mutableStateOf(false) }
    var pageMenuForIdx by remember { mutableStateOf<Int?>(null) }
    var showRandomizeDialog by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateName by remember { mutableStateOf("") }

    val activeEditMode = pattern.editModeEnum
    val stepBeats = pattern.stepRateEnum.beatsPerStep
    val currentPlayStep = (((playheadBeat - regionStartBeat) / stepBeats).toInt()).mod(pattern.patternLengthSteps.coerceAtLeast(1))
    val stepsPerPage = pattern.stepsPerPage
    val activePage = pattern.activePage.coerceIn(0, pattern.pageCount - 1)
    val pageStart = activePage * stepsPerPage
    val pageCountSteps = minOf(stepsPerPage, pattern.patternLengthSteps - pageStart).coerceAtLeast(1)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("step_sequencer_view")
    ) {
        // Resize Handle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(StudioGraphite)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dragAmount -> onResizeDrawerDelta(-dragAmount / 800f) }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.width(42.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(StudioBorder))
        }

        // Top Menu Bar (Guide pp. 284-311)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioCyanBright)
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text("Step Seq • $regionName", color = StudioCyanBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)

            // Patterns Browser (Guide pp. 303-305)
            EditorIconChip(
                icon = Icons.Default.LibraryMusic,
                label = "Паттерны",
                activeColor = StudioCyanBright,
                onClick = onOpenPatternsBrowser,
                testTag = "step_patterns_browser_btn"
            )

            EditorChipButton("Mono", pattern.monoMode, StudioSoloAmber, onClick = { onUpdatePattern { it.copy(monoMode = !it.monoMode) } })

            // Live Record + Options Menu (Velocity / Note Length / Quantize / MPE)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                EditorChipButton("Запись", liveRecord, StudioRecordCrimson, onClick = onToggleLiveRecord, testTag = "step_live_rec_btn")
                Box {
                    EditorChipButton("▾", liveRecord, StudioRecordCrimson, onClick = { recOptsMenuOpen = true }, testTag = "step_live_rec_opts_btn")
                    StudioGlassDropdownMenu(
                        expanded = recOptsMenuOpen,
                        onDismissRequest = { recOptsMenuOpen = false },
                        title = "Опции записи",
                        accentRim = StudioRecordCrimson
                    ) {
                        DropdownMenuItem(text = { Text("${if (liveRecVelocity) "✓ " else "   "}Запись Velocity", color = StudioTextPrimary) }, onClick = { onToggleLiveRecVelocity() })
                        DropdownMenuItem(text = { Text("${if (liveRecNoteLength) "✓ " else "   "}Запись длины нот (Gate/Tie)", color = StudioTextPrimary) }, onClick = { onToggleLiveRecNoteLength() })
                        DropdownMenuItem(text = { Text("${if (liveRecQuantize) "✓ " else "   "}Квантизация входа", color = StudioTextPrimary) }, onClick = { onToggleLiveRecQuantize() })
                        DropdownMenuItem(text = { Text("${if (liveRecMpe) "✓ " else "   "}Запись MPE / экспрессии", color = StudioTextPrimary) }, onClick = { onToggleLiveRecMpe() })
                    }
                }
            }

            // MIDI In Step Record + cursor indicator
            EditorChipButton(
                label = if (midiIn) "MIDI In (${midiInCursor + 1})" else "MIDI In",
                selected = midiIn,
                activeColor = StudioPlayGreen,
                onClick = onToggleMidiIn,
                testTag = "step_midi_in_btn"
            )

            // Step Select Mode & quick Step Actions (Copy / Paste / Repeat / Clear)
            EditorChipButton("Выбор", stepSelectMode, StudioSoloAmber, onClick = onToggleStepSelectMode, testTag = "step_select_mode_btn")
            if (stepSelectMode || selectedStepCoord != null) {
                EditorChipButton("Коп.", false, StudioCyan, onClick = onCopySelectedStep, testTag = "step_copy_btn")
                if (hasStepClipboard) {
                    EditorChipButton("Вст.", true, StudioPlayGreen, onClick = onPasteSelectedStep, testTag = "step_paste_btn")
                }
                EditorChipButton("Повт.", false, StudioSoloAmber, onClick = onRepeatSelectedStep, testTag = "step_repeat_btn")
                EditorChipButton("Очист.", false, StudioDangerRed, onClick = onClearSelectedStep, testTag = "step_clear_btn")
            }

            // 2-Page Edit Mode Buttons
            EditorChipButton(if (editModePage == 0) "Режимы 1/2" else "Режимы 2/2", true, StudioTextSecondary, onClick = { editModePage = 1 - editModePage })
            StepEditMode.entries.filter { it.page == editModePage }.forEach { mode ->
                EditorChipButton(
                    label = mode.shortLabel,
                    selected = activeEditMode == mode,
                    activeColor = StudioCyan,
                    onClick = { onUpdatePattern { it.copy(activeEditMode = mode.name) } },
                    testTag = "step_mode_${mode.name.lowercase()}"
                )
            }

            // Learn Mode Switcher (Red = Add, Yellow = Assign)
            EditorChipButton(
                label = when (learnMode) {
                    "ADD" -> "Learn: Доб. ●"
                    "ASSIGN" -> "Learn: Назн. ●"
                    else -> "Learn"
                },
                selected = learnMode != "OFF",
                activeColor = if (learnMode == "ADD") StudioRecordCrimson else StudioSoloAmber,
                onClick = {
                    val next = when (learnMode) {
                        "OFF" -> "ADD"
                        "ADD" -> "ASSIGN"
                        else -> "OFF"
                    }
                    onSetLearnMode(next)
                },
                testTag = "step_learn_btn"
            )

            // Pattern Functions Menu (Guide pp. 306-311)
            Box {
                EditorIconChip(
                    icon = Icons.Default.Tune,
                    label = "Функции",
                    activeColor = StudioSoloAmber,
                    onClick = { functionsMenuOpen = true },
                    testTag = "step_functions_btn"
                )
                StudioGlassDropdownMenu(
                    expanded = functionsMenuOpen,
                    onDismissRequest = { functionsMenuOpen = false },
                    title = "Функции паттерна",
                    accentRim = StudioSoloAmber
                ) {
                    DropdownMenuItem(text = { Text("Транспонировать +1 полутон", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.transposePattern(it, 1) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Транспонировать -1 полутон", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.transposePattern(it, -1) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Транспонировать +12 (Октава вверх)", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.transposePattern(it, 12) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Транспонировать -12 (Октава вниз)", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.transposePattern(it, -12) }; functionsMenuOpen = false })
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    DropdownMenuItem(text = { Text("Сдвинуть паттерн влево ◄", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.rotatePattern(it, false) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Сдвинуть паттерн вправо ►", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.rotatePattern(it, true) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Увеличить значения режима (+)", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.incrementDecrementSteps(it, null, activeEditMode, +1) }; functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Уменьшить значения режима (-)", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.incrementDecrementSteps(it, null, activeEditMode, -1) }; functionsMenuOpen = false })
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    StepSortType.entries.forEach { st ->
                        DropdownMenuItem(text = { Text("Сортировать строки: ${st.label}", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.sortRows(it, st, true) }; functionsMenuOpen = false })
                    }
                    DropdownMenuItem(text = { Text("Удалить пустые строки", color = StudioTextPrimary) }, onClick = { onUpdatePattern { StepSequencerEngine.deleteUnusedRows(it) }; functionsMenuOpen = false })
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    StepDisplayValuesMode.entries.forEach { dv ->
                        val active = pattern.displayValuesEnum == dv
                        DropdownMenuItem(text = { Text("${if (active) "✓ " else "   "}Значения: ${dv.label}", color = StudioTextPrimary) }, onClick = {
                            onUpdatePattern { it.copy(displayValuesMode = dv.name) }; functionsMenuOpen = false
                        })
                    }
                    DropdownMenuItem(text = { Text("${if (verticalAutoZoom) "✓ " else "   "}Авто-зум по вертикали", color = StudioTextPrimary) }, onClick = { onToggleVerticalAutoZoom(); functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("${if (zoomFocusedRow) "✓ " else "   "}Увеличить активную строку", color = StudioTextPrimary) }, onClick = { onToggleZoomFocusedRow(); functionsMenuOpen = false })
                    DropdownMenuItem(text = { Text("Открыть инспектор Step Sequencer", color = StudioCyanBright) }, onClick = { onOpenStepInspector(); functionsMenuOpen = false })
                }
            }

            // More Menu
            Box {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .liquidGlassCapsule(shape = androidx.compose.foundation.shape.CircleShape)
                        .appleBouncyClick { moreMenuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Ещё", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
                StudioGlassDropdownMenu(
                    expanded = moreMenuOpen,
                    onDismissRequest = { moreMenuOpen = false },
                    title = "Step Sequencer",
                    accentRim = StudioCyanBright
                ) {
                    DropdownMenuItem(text = { Text("Сохранить шаблон паттерна...", color = StudioTextPrimary) }, onClick = { moreMenuOpen = false; showSaveTemplateDialog = true })
                    DropdownMenuItem(text = { Text("Сохранить шаблон для дорожки", color = StudioTextPrimary) }, onClick = { onSaveTrackTemplate(); moreMenuOpen = false })
                    DropdownMenuItem(text = { Text("Очистить шаблон дорожки", color = StudioTextPrimary) }, onClick = { onClearTrackTemplate(); moreMenuOpen = false })
                    templates.forEach { (tName, tJson) ->
                        DropdownMenuItem(text = { Text("Загрузить: $tName", color = StudioCyan) }, onClick = {
                            onUpdatePattern { StepPatternConfig.fromJson(tJson, isDrumTrack, it.keyRoot) }
                            moreMenuOpen = false
                        })
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    DropdownMenuItem(text = { Text("Конвертировать паттерн в MIDI", color = StudioTextPrimary) }, onClick = { onConvertToMidi(); moreMenuOpen = false })
                    DropdownMenuItem(text = { Text("Разделить по инструментам ударных", color = StudioTextPrimary) }, onClick = { onSeparateByKitPiece(); moreMenuOpen = false })
                    DropdownMenuItem(text = { Text("Очистить паттерн", color = StudioDangerRed) }, onClick = {
                        onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> r.copy(steps = List(p.patternLengthSteps) { StepCellData() }) }) }
                        moreMenuOpen = false
                    })
                }
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .liquidGlassCapsule(shape = androidx.compose.foundation.shape.CircleShape)
                    .appleBouncyClick(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Step Sequencer", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
            }
        }

        // Pattern Controls & Page Overviews Bar (Guide pp. 288-297)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioCyan)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // + Add Row button
            Box {
                EditorIconChip(icon = Icons.Default.Add, label = "Строка", activeColor = StudioPlayGreen, onClick = { addRowMenuOpen = true }, testTag = "step_add_row_btn")
                StudioGlassDropdownMenu(
                    expanded = addRowMenuOpen,
                    onDismissRequest = { addRowMenuOpen = false },
                    title = "Добавить строку",
                    accentRim = StudioPlayGreen
                ) {
                    if (isDrumTrack) {
                        listOf(36 to "Kick", 38 to "Snare", 39 to "Clap", 42 to "Hi-Hat", 46 to "Open Hat", 45 to "Mid Tom", 49 to "Crash", 54 to "Tambourine").forEach { (p, nm) ->
                            DropdownMenuItem(text = { Text("Ударные: $nm", color = StudioTextPrimary) }, onClick = {
                                onUpdatePattern { pat ->
                                    pat.copy(rows = pat.rows + StepRowConfig(id = "kit_${p}_${System.nanoTime()}", name = nm, basePitch = p, colorIndex = pat.rows.size % 6, loopEnd = pat.patternLengthSteps - 1, steps = List(pat.patternLengthSteps) { StepCellData() }))
                                }
                                addRowMenuOpen = false
                            })
                        }
                    } else {
                        listOf(60, 62, 64, 65, 67, 69, 71, 72).forEach { p ->
                            val nm = ChordAnalyzer.midiPitchToName(p)
                            DropdownMenuItem(text = { Text("Нота: $nm", color = StudioTextPrimary) }, onClick = {
                                onUpdatePattern { pat ->
                                    pat.copy(rows = pat.rows + StepRowConfig(id = "note_${p}_${System.nanoTime()}", name = nm, basePitch = p, colorIndex = pat.rows.size % 6, loopEnd = pat.patternLengthSteps - 1, steps = List(pat.patternLengthSteps) { StepCellData() }))
                                }
                                addRowMenuOpen = false
                            })
                        }
                        DropdownMenuItem(text = { Text("Ступень аккорда (Тоника/Терция/Квинта)", color = StudioTextPrimary) }, onClick = {
                            onUpdatePattern { pat ->
                                val idx = pat.rows.count { it.isChordDegreeRow }
                                pat.copy(rows = pat.rows + StepRowConfig(id = "cd_${System.nanoTime()}", name = "Ступень ${idx + 1}", isChordDegreeRow = true, chordDegreeIndex = idx, colorIndex = 4, loopEnd = pat.patternLengthSteps - 1, steps = List(pat.patternLengthSteps) { StepCellData() }))
                            }
                            addRowMenuOpen = false
                        })
                    }
                    listOf("Cutoff", "Resonance", "Volume", "Pan", "LFO Depth").forEach { autoParam ->
                        DropdownMenuItem(text = { Text("Авто: $autoParam", color = StudioSoloAmber) }, onClick = {
                            onUpdatePattern { pat ->
                                pat.copy(rows = pat.rows + StepRowConfig(id = "auto_${autoParam}_${System.nanoTime()}", name = "Авто: $autoParam", isAutomation = true, automationParam = autoParam, colorIndex = 5, loopEnd = pat.patternLengthSteps - 1, steps = List(pat.patternLengthSteps) { StepCellData(on = true, velocity = 80) }))
                            }
                            addRowMenuOpen = false
                        })
                    }
                }
            }

            // Step Rate Picker
            Box {
                EditorChipButton("Шаг: ${pattern.stepRateEnum.label}", true, StudioCyan, onClick = { rateMenuOpen = true })
                StudioGlassDropdownMenu(
                    expanded = rateMenuOpen,
                    onDismissRequest = { rateMenuOpen = false },
                    title = "Шаг (Step Rate)",
                    accentRim = StudioCyan
                ) {
                    StepRateOption.entries.forEach { opt ->
                        DropdownMenuItem(text = { Text(opt.label, color = StudioTextPrimary) }, onClick = {
                            onUpdatePattern { it.copy(stepRate = opt.name) }
                            rateMenuOpen = false
                        })
                    }
                }
            }

            // Randomize button
            EditorIconChip(icon = Icons.Default.Casino, label = "Случайно", activeColor = StudioSoloAmber, onClick = { showRandomizeDialog = true }, testTag = "step_randomize_btn")

            // Automation Mode Step/Slide
            EditorChipButton(
                label = "Авто: ${pattern.automationModeEnum.label}",
                selected = pattern.automationModeEnum == StepAutomationMode.SLIDE,
                activeColor = StudioSoloAmber,
                onClick = {
                    val next = if (pattern.automationModeEnum == StepAutomationMode.STEP) StepAutomationMode.SLIDE else StepAutomationMode.STEP
                    onUpdatePattern { it.copy(automationMode = next.name) }
                }
            )

            // Pitch Source & Scale Picker
            Box {
                EditorChipButton(
                    label = when (pattern.pitchSourceEnum) {
                        PitchSourceMode.OFF -> "Лад: Выкл"
                        PitchSourceMode.KEY_SIGNATURE -> "Тон.: ${MUSICAL_KEY_ROOTS[pattern.keyRoot]}"
                        PitchSourceMode.CHORD_TRACK -> "Аккорды трека"
                        PitchSourceMode.REGION_CHORDS -> "Аккорды региона"
                    },
                    selected = pattern.pitchSourceEnum != PitchSourceMode.OFF,
                    activeColor = StudioPlayGreen,
                    onClick = { pitchMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = pitchMenuOpen,
                    onDismissRequest = { pitchMenuOpen = false },
                    title = "Высота и лад",
                    accentRim = StudioPlayGreen
                ) {
                    PitchSourceMode.entries.forEach { ps ->
                        DropdownMenuItem(text = { Text("Источник: ${ps.label}", color = StudioTextPrimary) }, onClick = {
                            onUpdatePattern { it.copy(pitchSource = ps.name) }
                            pitchMenuOpen = false
                        })
                    }
                    ChordAnalyzer.ALL_SCALES.keys.take(10).forEach { sc ->
                        DropdownMenuItem(text = { Text("Лад: $sc", color = StudioCyanBright) }, onClick = {
                            onUpdatePattern { it.copy(scaleName = sc) }
                            pitchMenuOpen = false
                        })
                    }
                }
            }

            // Pattern Length & Basis Menu (4/3/5/7-based up to 64)
            Box {
                EditorChipButton("Длина: ${pattern.patternLengthSteps} (${pattern.lengthBasis})", true, StudioCyanBright, onClick = { lengthMenuOpen = true })
                StudioGlassDropdownMenu(
                    expanded = lengthMenuOpen,
                    onDismissRequest = { lengthMenuOpen = false },
                    title = "Длина паттерна",
                    accentRim = StudioCyanBright
                ) {
                    listOf(
                        Triple(16, 4, "16 шагов (кратн. 4)"),
                        Triple(32, 4, "32 шага (кратн. 4)"),
                        Triple(48, 4, "48 шагов (кратн. 4)"),
                        Triple(64, 4, "64 шага (кратн. 4)"),
                        Triple(12, 3, "12 шагов (кратн. 3)"),
                        Triple(24, 3, "24 шага (кратн. 3)"),
                        Triple(15, 5, "15 шагов (кратн. 5)"),
                        Triple(14, 7, "14 шагов (кратн. 7)")
                    ).forEach { (len, basis, lbl) ->
                        DropdownMenuItem(text = { Text(lbl, color = StudioTextPrimary) }, onClick = {
                            onUpdatePattern { pat ->
                                pat.copy(
                                    patternLengthSteps = len,
                                    lengthBasis = basis,
                                    activePage = 0,
                                    rows = pat.rows.map { it.resizedTo(len) }
                                )
                            }
                            lengthMenuOpen = false
                        })
                    }
                }
            }

            // Page Overviews Switcher + Page Menu (Cut/Copy/Paste/Clear)
            repeat(pattern.pageCount) { pIdx ->
                Box {
                    EditorChipButton(
                        label = "Стр.${pIdx + 1}",
                        selected = activePage == pIdx,
                        activeColor = StudioSoloAmber,
                        onClick = {
                            if (activePage == pIdx) pageMenuForIdx = pIdx
                            else onUpdatePattern { it.copy(activePage = pIdx) }
                        }
                    )
                    StudioGlassDropdownMenu(
                        expanded = pageMenuForIdx == pIdx,
                        onDismissRequest = { pageMenuForIdx = null },
                        title = "Страница ${pIdx + 1}",
                        accentRim = StudioSoloAmber
                    ) {
                        DropdownMenuItem(text = { Text("Вырезать стр. ${pIdx + 1}", color = StudioTextPrimary) }, onClick = { onCopyPage(pattern, pIdx, true); pageMenuForIdx = null })
                        DropdownMenuItem(text = { Text("Копировать стр. ${pIdx + 1}", color = StudioTextPrimary) }, onClick = { onCopyPage(pattern, pIdx, false); pageMenuForIdx = null })
                        DropdownMenuItem(text = { Text("Вставить на стр. ${pIdx + 1}", color = if (hasPageClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasPageClipboard, onClick = { onPastePage(pIdx); pageMenuForIdx = null })
                        DropdownMenuItem(text = { Text("Очистить стр. ${pIdx + 1}", color = StudioDangerRed) }, onClick = { onClearPage(pIdx); pageMenuForIdx = null })
                    }
                }
            }
        }

        // Scrollable Rows + Subrows Step Grid
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            pattern.rows.forEachIndexed { rowIdx, row ->
                val rowAccent = if (row.isAutomation) StudioSoloAmber else trackColorForIndex(row.colorIndex)
                val isSelected = selectedRowId == row.id
                val cellHeight = when {
                    zoomFocusedRow && isSelected -> 54.dp
                    zoomFocusedRow -> 26.dp
                    verticalAutoZoom -> (220 / pattern.rows.size.coerceAtLeast(4)).coerceIn(24, 44).dp
                    else -> 34.dp
                }
                val showValuesOnRow = when (pattern.displayValuesEnum) {
                    StepDisplayValuesMode.ALL_ROWS -> true
                    StepDisplayValuesMode.SELECTED_ROW -> isSelected
                    StepDisplayValuesMode.ONLY_WHEN_EDITING -> activeEditMode != StepEditMode.STEP_ON_OFF
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isSelected) StudioPanelHigh else StudioPanel)
                        .border(1.dp, if (isSelected) rowAccent else StudioBorder, RoundedCornerShape(7.dp))
                        .padding(4.dp)
                ) {
                    // Main Row: Row Header + Step Cells
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Row Header (158dp)
                        StepRowHeader(
                            row = row,
                            accent = rowAccent,
                            hasRowClipboard = hasRowClipboard,
                            onSelect = { onSelectRow(row.id) },
                            onUpdateRow = { transform ->
                                onUpdatePattern { p -> p.copy(rows = p.rows.map { if (it.id == row.id) transform(it) else it }) }
                            },
                            onCopyRow = { onCopyRow(row) },
                            onPasteRow = { settingsOnly -> onPasteRow(row.id, settingsOnly) },
                            onDeleteRow = {
                                onUpdatePattern { p -> p.copy(rows = p.rows.filterNot { it.id == row.id }) }
                            }
                        )

                        // Step Grid Cells for active page
                        StepCellsStrip(
                            row = row,
                            editMode = activeEditMode,
                            accent = rowAccent,
                            pageStart = pageStart,
                            stepCount = pageCountSteps,
                            currentPlayStep = currentPlayStep,
                            cellHeight = cellHeight,
                            stepSelectMode = stepSelectMode,
                            selectedStepIndex = if (selectedStepCoord?.first == row.id) selectedStepCoord.second else null,
                            midiInCursor = if (midiIn) midiInCursor else null,
                            showValues = showValuesOnRow,
                            onSelectStep = { sIdx -> onSelectStepCell(row.id, sIdx) },
                            onUpdateStep = { sIdx, transform ->
                                onUpdatePattern { p ->
                                    p.copy(rows = p.rows.map { r ->
                                        if (r.id != row.id) r
                                        else r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == sIdx) transform(c) else c })
                                    })
                                }
                            },
                            onUpdateLoopBounds = { newStart, newEnd ->
                                onUpdatePattern { p ->
                                    p.copy(rows = p.rows.map { r ->
                                        if (r.id != row.id) r else r.copy(loopStart = newStart, loopEnd = newEnd)
                                    })
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Expanded Subrows (Guide pp. 290-291, 309)
                    row.subrows.forEachIndexed { subIdx, subModeName ->
                        val subMode = StepEditMode.fromName(subModeName)
                        Spacer(Modifier.height(3.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .width(158.dp)
                                    .padding(start = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("↳ ${subMode.shortLabel}", color = StudioTextSecondary, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(
                                    "◄",
                                    color = StudioTextSecondary,
                                    fontSize = 9.sp,
                                    modifier = Modifier.clickable {
                                        onUpdatePattern { p ->
                                            p.copy(rows = p.rows.map { r ->
                                                if (r.id != row.id) r else StepSequencerEngine.rotateSubrow(r, subMode, false)
                                            })
                                        }
                                    }
                                )
                                Text(
                                    "►",
                                    color = StudioTextSecondary,
                                    fontSize = 9.sp,
                                    modifier = Modifier.clickable {
                                        onUpdatePattern { p ->
                                            p.copy(rows = p.rows.map { r ->
                                                if (r.id != row.id) r else StepSequencerEngine.rotateSubrow(r, subMode, true)
                                            })
                                        }
                                    }
                                )
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Remove subrow",
                                    tint = StudioTextMuted,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable {
                                            onUpdatePattern { p ->
                                                p.copy(rows = p.rows.map { r ->
                                                    if (r.id != row.id) r else r.copy(subrows = r.subrows.filterIndexed { i, _ -> i != subIdx })
                                                })
                                            }
                                        }
                                )
                            }
                            StepCellsStrip(
                                row = row,
                                editMode = subMode,
                                accent = rowAccent.copy(alpha = 0.85f),
                                pageStart = pageStart,
                                stepCount = pageCountSteps,
                                currentPlayStep = currentPlayStep,
                                cellHeight = 28.dp,
                                stepSelectMode = stepSelectMode,
                                selectedStepIndex = if (selectedStepCoord?.first == row.id) selectedStepCoord.second else null,
                                midiInCursor = null,
                                showValues = true,
                                onSelectStep = { sIdx -> onSelectStepCell(row.id, sIdx) },
                                onUpdateStep = { sIdx, transform ->
                                    onUpdatePattern { p ->
                                        p.copy(rows = p.rows.map { r ->
                                            if (r.id != row.id) r
                                            else r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == sIdx) transform(c) else c })
                                        })
                                    }
                                },
                                onUpdateLoopBounds = { ns, ne ->
                                    onUpdatePattern { p -> p.copy(rows = p.rows.map { r -> if (r.id != row.id) r else r.copy(loopStart = ns, loopEnd = ne) }) }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    // Randomize Dialog (Guide p. 295)
    if (showRandomizeDialog) {
        StepRandomizeDialog(
            activeEditMode = activeEditMode,
            hasSelectedRow = selectedRowId != null,
            onDismiss = { showRandomizeDialog = false },
            onApply = { randMode, prob, offset, minN, maxN, onlySelectedRow, onlyActive ->
                onUpdatePattern { pat ->
                    StepSequencerEngine.randomizePattern(
                        pattern = pat,
                        editMode = activeEditMode,
                        targetRowId = if (onlySelectedRow) selectedRowId else null,
                        randMode = randMode,
                        probabilityPct = prob,
                        offsetPct = offset,
                        minNorm = minN,
                        maxNorm = maxN,
                        onlyActiveSteps = onlyActive
                    )
                }
                showRandomizeDialog = false
            }
        )
    }

    if (showSaveTemplateDialog) {
        StudioGlassAlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            accentRim = StudioCyanBright,
            title = { Text("Сохранить шаблон Step Sequencer", color = StudioTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(value = templateName, onValueChange = { templateName = it }, label = { Text("Название шаблона") }, singleLine = true)
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = true, accent = StudioCyanBright, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = StudioCyanBright) {
                            onSaveTemplate(templateName, pattern); templateName = ""; showSaveTemplateDialog = false
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Сохранить", color = StudioCyanBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick { showSaveTemplateDialog = false }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("Отмена", color = StudioTextSecondary, fontSize = 12.sp)
                }
            }
        )
    }
}

@Composable
private fun StepRowHeader(
    row: StepRowConfig,
    accent: Color,
    hasRowClipboard: Boolean,
    onSelect: () -> Unit,
    onUpdateRow: ((StepRowConfig) -> StepRowConfig) -> Unit,
    onCopyRow: () -> Unit,
    onPasteRow: (Boolean) -> Unit,
    onDeleteRow: () -> Unit
) {
    var subMenuOpen by remember { mutableStateOf(false) }
    var dirMenuOpen by remember { mutableStateOf(false) }
    var rowMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(158.dp)
            .clickable(onClick = onSelect)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(4.dp).height(16.dp).clip(RoundedCornerShape(2.dp)).background(accent))
            Text(
                row.name,
                color = if (row.isMuted) StudioTextMuted else StudioTextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Mute / Solo micro-buttons
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(active = row.isMuted, accent = StudioCyan, shape = RoundedCornerShape(5.dp))
                    .appleBouncyClick(glowColor = StudioCyan) { onUpdateRow { it.copy(isMuted = !it.isMuted) } }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) { Text("M", color = StudioTextPrimary, fontSize = 8.sp, fontWeight = FontWeight.Bold) }
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(active = row.isSolo, accent = StudioSoloAmber, shape = RoundedCornerShape(5.dp))
                    .appleBouncyClick(glowColor = StudioSoloAmber) { onUpdateRow { it.copy(isSolo = !it.isSolo) } }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) { Text("S", color = if (row.isSolo) StudioSoloAmber else StudioTextPrimary, fontSize = 8.sp, fontWeight = FontWeight.Bold) }
        }

        // Row utilities: 7-Mode Direction Picker, Rotate Left/Right, +Subrow, Row Copy/Paste/Delete
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                Text(
                    row.directionEnum.shortSymbol,
                    color = StudioCyanBright,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(5.dp))
                        .appleBouncyClick(glowColor = StudioCyanBright) { dirMenuOpen = true }
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                StudioGlassDropdownMenu(
                    expanded = dirMenuOpen,
                    onDismissRequest = { dirMenuOpen = false },
                    title = "Направление · ${row.name}",
                    accentRim = accent
                ) {
                    StepPlaybackDirection.entries.forEach { d ->
                        DropdownMenuItem(
                            text = { Text("${d.shortSymbol}  ${d.label}", fontSize = 12.sp, color = StudioTextPrimary) },
                            onClick = { onUpdateRow { it.copy(playbackDirection = d.name) }; dirMenuOpen = false }
                        )
                    }
                }
            }
            Text(
                "◄",
                color = StudioTextSecondary,
                fontSize = 9.sp,
                modifier = Modifier.appleBouncyClick { onUpdateRow { StepSequencerEngine.rotateRow(it, false) } }
            )
            Text(
                "►",
                color = StudioTextSecondary,
                fontSize = 9.sp,
                modifier = Modifier.appleBouncyClick { onUpdateRow { StepSequencerEngine.rotateRow(it, true) } }
            )
            Box {
                Text(
                    "+Подстр.",
                    color = StudioPlayGreen,
                    fontSize = 9.sp,
                    modifier = Modifier.appleBouncyClick(glowColor = StudioPlayGreen) { subMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = subMenuOpen,
                    onDismissRequest = { subMenuOpen = false },
                    title = "Добавить подстроку",
                    accentRim = StudioPlayGreen
                ) {
                    listOf(StepEditMode.VELOCITY, StepEditMode.GATE, StepEditMode.NOTE, StepEditMode.OCTAVE, StepEditMode.NOTE_REPEAT, StepEditMode.CHANCE, StepEditMode.TIE).forEach { m ->
                        DropdownMenuItem(text = { Text("Подстрока: ${m.label}", color = StudioTextPrimary) }, onClick = {
                            onUpdateRow { r -> if (m.name in r.subrows) r else r.copy(subrows = r.subrows + m.name) }
                            subMenuOpen = false
                        })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box {
                Text("•••", color = StudioTextSecondary, fontSize = 10.sp, modifier = Modifier.appleBouncyClick { rowMenuOpen = true })
                StudioGlassDropdownMenu(
                    expanded = rowMenuOpen,
                    onDismissRequest = { rowMenuOpen = false },
                    title = "Строка · ${row.name}",
                    accentRim = accent
                ) {
                    DropdownMenuItem(text = { Text("Копировать строку", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = { onCopyRow(); rowMenuOpen = false })
                    DropdownMenuItem(text = { Text("Вставить строку", fontSize = 12.sp, color = if (hasRowClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasRowClipboard, onClick = { onPasteRow(false); rowMenuOpen = false })
                    DropdownMenuItem(text = { Text("Вставить только настройки строки", fontSize = 12.sp, color = if (hasRowClipboard) StudioTextPrimary else StudioTextMuted) }, enabled = hasRowClipboard, onClick = { onPasteRow(true); rowMenuOpen = false })
                    DropdownMenuItem(text = { Text("Очистить шаги строки", fontSize = 12.sp, color = StudioTextPrimary) }, onClick = {
                        onUpdateRow { r -> r.copy(steps = List(r.steps.size) { StepCellData() }) }; rowMenuOpen = false
                    })
                    DropdownMenuItem(text = { Text("Удалить строку", fontSize = 12.sp, color = StudioDangerRed) }, onClick = { onDeleteRow(); rowMenuOpen = false })
                }
            }
        }
    }
}

@Composable
private fun StepCellsStrip(
    row: StepRowConfig,
    editMode: StepEditMode,
    accent: Color,
    pageStart: Int,
    stepCount: Int,
    currentPlayStep: Int,
    cellHeight: Dp,
    stepSelectMode: Boolean,
    selectedStepIndex: Int?,
    midiInCursor: Int?,
    showValues: Boolean,
    onSelectStep: (Int) -> Unit,
    onUpdateStep: (Int, (StepCellData) -> StepCellData) -> Unit,
    onUpdateLoopBounds: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until stepCount) {
            val sIdx = pageStart + i
            val cell = row.steps.getOrElse(sIdx) { StepCellData() }
            val inLoop = sIdx in row.loopStart..row.loopEnd
            val isPlayhead = sIdx == currentPlayStep
            val isSelectedStep = sIdx == selectedStepIndex
            val isMidiInTarget = sIdx == midiInCursor

            val fillFrac = when (editMode) {
                StepEditMode.STEP_ON_OFF -> if (cell.on) 1f else 0f
                StepEditMode.VELOCITY -> cell.velocity / 127f
                StepEditMode.GATE -> cell.gate
                StepEditMode.NOTE -> ((cell.noteOffset + 12) / 24f).coerceIn(0f, 1f)
                StepEditMode.OCTAVE -> ((cell.octaveOffset + 2) / 4f).coerceIn(0f, 1f)
                StepEditMode.TIE -> if (cell.tie) 1f else 0f
                StepEditMode.NOTE_REPEAT -> (cell.noteRepeat / 8f).coerceIn(0.12f, 1f)
                StepEditMode.LOOP -> if (inLoop) 1f else 0f
                StepEditMode.CHANCE -> cell.chance / 100f
                StepEditMode.START_OFFSET -> (cell.startOffset + 0.5f).coerceIn(0f, 1f)
                StepEditMode.STEP_RATE -> if (cell.stepRateOverride.isNotEmpty()) 0.85f else 0.35f
                StepEditMode.SKIP -> if (cell.skip) 1f else 0f
            }

            val cellText = when (editMode) {
                StepEditMode.STEP_ON_OFF -> if (showValues && cell.on) "${cell.velocity}" else ""
                StepEditMode.VELOCITY -> "${cell.velocity}"
                StepEditMode.GATE -> "${(cell.gate * 100).toInt()}"
                StepEditMode.NOTE -> if (cell.noteOffset >= 0) "+${cell.noteOffset}" else "${cell.noteOffset}"
                StepEditMode.OCTAVE -> if (cell.octaveOffset >= 0) "+${cell.octaveOffset}" else "${cell.octaveOffset}"
                StepEditMode.TIE -> if (cell.tie) "⌒" else ""
                StepEditMode.NOTE_REPEAT -> "${cell.noteRepeat}x"
                StepEditMode.LOOP -> if (sIdx == row.loopStart) "L" else if (sIdx == row.loopEnd) "R" else ""
                StepEditMode.CHANCE -> "${cell.chance}"
                StepEditMode.START_OFFSET -> "${(cell.startOffset * 100).toInt()}"
                StepEditMode.STEP_RATE -> cell.stepRateOverride.ifEmpty { "—" }
                StepEditMode.SKIP -> if (cell.skip) "×" else ""
            }

            val baseBg = when {
                cell.skip -> StudioDangerRed.copy(alpha = 0.22f)
                !inLoop -> StudioObsidian
                (i / 4) % 2 == 0 -> StudioPanelHigh
                else -> StudioGraphite
            }
            val barColor = when {
                editMode == StepEditMode.SKIP && cell.skip -> StudioDangerRed
                editMode == StepEditMode.LOOP && inLoop -> StudioSoloAmber.copy(alpha = 0.45f)
                cell.on || row.isAutomation -> accent.copy(alpha = if (editMode == StepEditMode.STEP_ON_OFF) 0.92f else 0.72f)
                else -> StudioTextMuted.copy(alpha = 0.25f)
            }

            val borderColor = when {
                isSelectedStep -> Color.White
                isMidiInTarget -> StudioPlayGreen
                isPlayhead -> StudioCyanBright
                else -> StudioBorder
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
                    .clip(RoundedCornerShape(4.dp))
                    .background(baseBg)
                    .border(
                        width = if (isSelectedStep || isPlayhead || isMidiInTarget) 1.5.dp else 0.6.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(4.dp)
                    )
                    .clickable {
                        onSelectStep(sIdx)
                        if (stepSelectMode) return@clickable
                        when (editMode) {
                            StepEditMode.STEP_ON_OFF -> onUpdateStep(sIdx) { it.copy(on = !it.on) }
                            StepEditMode.TIE -> onUpdateStep(sIdx) { it.copy(tie = !it.tie, on = true) }
                            StepEditMode.SKIP -> onUpdateStep(sIdx) { it.copy(skip = !it.skip) }
                            StepEditMode.NOTE_REPEAT -> onUpdateStep(sIdx) { it.copy(noteRepeat = (it.noteRepeat % 8) + 1, on = true) }
                            StepEditMode.LOOP -> {
                                if (sIdx < row.loopStart) onUpdateLoopBounds(sIdx, row.loopEnd)
                                else if (sIdx > row.loopEnd) onUpdateLoopBounds(row.loopStart, sIdx)
                                else onUpdateLoopBounds(row.loopStart, sIdx)
                            }
                            StepEditMode.STEP_RATE -> {
                                val cycle = listOf("", StepRateOption.R_1_8.name, StepRateOption.R_1_16.name, StepRateOption.R_1_32.name, StepRateOption.R_16T.name)
                                val next = cycle[(cycle.indexOf(cell.stepRateOverride) + 1) % cycle.size]
                                onUpdateStep(sIdx) { it.copy(stepRateOverride = next) }
                            }
                            else -> onUpdateStep(sIdx) { it.copy(on = !it.on) }
                        }
                    }
                    .pointerInput(sIdx, editMode) {
                        detectVerticalDragGestures { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / 80f
                            when (editMode) {
                                StepEditMode.VELOCITY -> onUpdateStep(sIdx) { it.copy(on = true, velocity = (it.velocity + (delta * 80).roundToInt()).coerceIn(1, 127)) }
                                StepEditMode.GATE -> onUpdateStep(sIdx) { it.copy(on = true, gate = (it.gate + delta).coerceIn(0.05f, 1.0f)) }
                                StepEditMode.NOTE -> onUpdateStep(sIdx) { it.copy(on = true, noteOffset = (it.noteOffset + (delta * 12).roundToInt()).coerceIn(-12, 12)) }
                                StepEditMode.OCTAVE -> onUpdateStep(sIdx) { it.copy(on = true, octaveOffset = (it.octaveOffset + (delta * 4).roundToInt()).coerceIn(-2, 2)) }
                                StepEditMode.CHANCE -> onUpdateStep(sIdx) { it.copy(on = true, chance = (it.chance + (delta * 100).roundToInt()).coerceIn(0, 100)) }
                                StepEditMode.START_OFFSET -> onUpdateStep(sIdx) { it.copy(on = true, startOffset = (it.startOffset + delta).coerceIn(-0.5f, 0.5f)) }
                                StepEditMode.NOTE_REPEAT -> onUpdateStep(sIdx) { it.copy(on = true, noteRepeat = (it.noteRepeat + (delta * 8).roundToInt()).coerceIn(1, 16)) }
                                else -> {}
                            }
                        }
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                if (fillFrac > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(fillFrac.coerceIn(0.08f, 1f))
                            .background(barColor)
                    )
                }
                if (cellText.isNotEmpty() && showValues) {
                    Text(
                        cellText,
                        color = StudioTextPrimary,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

@Composable
private fun StepRandomizeDialog(
    activeEditMode: StepEditMode,
    hasSelectedRow: Boolean,
    onDismiss: () -> Unit,
    onApply: (String, Int, Int, Float, Float, Boolean, Boolean) -> Unit
) {
    var randMode by remember { mutableStateOf("RANGE") }
    var probability by remember { mutableFloatStateOf(45f) }
    var offset by remember { mutableFloatStateOf(35f) }
    var minNorm by remember { mutableFloatStateOf(0.25f) }
    var maxNorm by remember { mutableFloatStateOf(0.95f) }
    var onlySelectedRow by remember { mutableStateOf(false) }
    var onlyActiveSteps by remember { mutableStateOf(true) }

    val randOptions = remember { listOf("PROBABILITY" to "Вероятность", "OFFSET" to "Сдвиг", "RANGE" to "Диапазон") }
    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioSoloAmber,
        title = { Text("Рандомизация: ${activeEditMode.label}", color = StudioTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidSlidingPillRow(
                    options = randOptions,
                    selectedIndex = randOptions.indexOfFirst { it.first == randMode }.coerceAtLeast(0),
                    onSelect = { _, pair -> randMode = pair.first },
                    accent = StudioSoloAmber,
                    modifier = Modifier.fillMaxWidth()
                ) { _, pair, sel ->
                    Text(pair.second, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) Color.White else StudioTextSecondary)
                }
                if (randMode == "PROBABILITY" || activeEditMode == StepEditMode.STEP_ON_OFF) {
                    Text("Вероятность: ${probability.toInt()}%", color = StudioTextSecondary, fontSize = 11.sp)
                    Slider(value = probability, onValueChange = { probability = it }, valueRange = 5f..95f)
                } else if (randMode == "OFFSET") {
                    Text("Смещение: ±${offset.toInt()}%", color = StudioTextSecondary, fontSize = 11.sp)
                    Slider(value = offset, onValueChange = { offset = it }, valueRange = 5f..100f)
                } else {
                    Text("Мин: ${(minNorm * 100).toInt()}%  |  Макс: ${(maxNorm * 100).toInt()}%", color = StudioTextSecondary, fontSize = 11.sp)
                    Slider(value = minNorm, onValueChange = { minNorm = it.coerceAtMost(maxNorm - 0.05f) }, valueRange = 0.05f..0.90f)
                    Slider(value = maxNorm, onValueChange = { maxNorm = it.coerceAtLeast(minNorm + 0.05f) }, valueRange = 0.10f..1.0f)
                }
                if (hasSelectedRow) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onlySelectedRow = !onlySelectedRow }) {
                        Checkbox(checked = onlySelectedRow, onCheckedChange = { onlySelectedRow = it })
                        Text("Только выбранная строка", color = StudioTextPrimary, fontSize = 11.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onlyActiveSteps = !onlyActiveSteps }) {
                    Checkbox(checked = onlyActiveSteps, onCheckedChange = { onlyActiveSteps = it })
                    Text("Только активные шаги", color = StudioTextPrimary, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(active = true, accent = StudioSoloAmber, shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(glowColor = StudioSoloAmber) {
                        onApply(randMode, probability.toInt(), offset.toInt(), minNorm, maxNorm, onlySelectedRow, onlyActiveSteps)
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("Применить", color = StudioSoloAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Box(
                modifier = Modifier
                    .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                    .appleBouncyClick(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text("Отмена", color = StudioTextSecondary, fontSize = 12.sp)
            }
        }
    )
}
