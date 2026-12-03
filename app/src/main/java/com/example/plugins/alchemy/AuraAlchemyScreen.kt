package com.example.plugins.alchemy

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.plugins.effects.vocal.VocalScaleSnapper
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Flagship Touchscreen Editor for **AuraAlchemy** (`aura_alchemy`):
 * Sample Alchemy interactive waveform + live grain particles + draggable A/B/C handles,
 * Arturia Pigments 7 colored macros + Modal physical resonator,
 * MP3/WAV import (with 20s window slicer), instant Mic recorder, and YIN Auto-Note!
 */
@Composable
fun AuraAlchemyScreen(ctx: PluginUiContext) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val params = ctx.params
    val trackId = ctx.trackId
    val defaults = remember { AlchemyParams.defaultParams() }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Grain, 1=Modal, 2=Filter/ADSR/Space
    var showPresetBrowser by remember { mutableStateOf(false) }
    var showSourcePicker by remember { mutableStateOf(false) }
    var selectedPresetCategory by remember { mutableStateOf<AlchemyPresetCategory?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var isBusyDecoding by remember { mutableStateOf(false) }
    var isRecordingMic by remember { mutableStateOf(false) }
    var micElapsedSec by remember { mutableFloatStateOf(0f) }
    var micInputLevel by remember { mutableFloatStateOf(0f) }
    val micStopFlag = remember { AtomicBoolean(false) }
    val inspireUndoStack = remember(trackId) { mutableStateListOf<Map<String, Float>>() }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    fun applyBatch(next: Map<String, Float>) {
        val cb = ctx.onBatchParamsChange
        if (cb != null) cb(next) else next.forEach { (k, v) -> ctx.onParamChange(k, v) }
    }

    val sourceEnum = AlchemySourceId.fromParam(p(AlchemyParams.SOURCE_ID))
    val playMode = AlchemyPlayMode.fromParam(p(AlchemyParams.PLAY_MODE))

    // Load active waveform buffer (external imported WAV/MP3/Mic or built-in procedural source)
    var activeBuffer by remember {
        mutableStateOf(AlchemyBuiltInSources.get(sourceEnum))
    }
    var windowStartSlider by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(ctx.libraryPath, sourceEnum) {
        val extPath = ctx.libraryPath
        val loaded = withContext(Dispatchers.IO) {
            if (!extPath.isNullOrBlank()) {
                AlchemyAudioImporter.getCachedOrLoadSync(extPath)
                    ?: AlchemyBuiltInSources.get(sourceEnum)
            } else {
                AlchemyBuiltInSources.get(sourceEnum)
            }
        }
        activeBuffer = loaded
        windowStartSlider = loaded.windowStartSec
    }

    fun startMicCapture() {
        if (isRecordingMic) {
            micStopFlag.set(true)
            return
        }
        micStopFlag.set(false)
        isRecordingMic = true
        micElapsedSec = 0f
        micInputLevel = 0f
        statusBanner = "🎙️ Запись с микрофона (до 8 сек) — нажмите ещё раз для стопа"
        scope.launch {
            val res = AlchemyAudioImporter.recordFromMic(
                context = context,
                maxDurationSec = 8f,
                shouldStop = { micStopFlag.get() },
                onProgress = { elapsed, level ->
                    micElapsedSec = elapsed
                    micInputLevel = level
                }
            )
            isRecordingMic = false
            res.onSuccess { buf ->
                activeBuffer = buf
                windowStartSlider = 0f
                buf.cacheWavPath?.let { path ->
                    ctx.onSelectLibraryAndPreset?.invoke(path, ctx.presetId ?: "alchemy_live_mic")
                }
                ctx.onParamChange(AlchemyParams.ROOT_NOTE, buf.detectedRootMidi.toFloat())
                statusBanner = "Записан звук (${String.format(Locale.US, "%.1f", buf.durationSec)}с) • Авто-нота: ${VocalScaleSnapper.formatNoteName(buf.detectedRootMidi)}"
            }.onFailure { err ->
                statusBanner = err.message ?: "Ошибка записи с микрофона"
            }
        }
    }

    // Runtime RECORD_AUDIO permission launcher
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startMicCapture()
        else statusBanner = "Для записи звука нужно разрешение на микрофон"
    }

    // SAF OpenDocument audio/* launcher for MP3 / WAV / M4A / OGG / FLAC
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isBusyDecoding = true
        statusBanner = "Декодирование аудио..."
        scope.launch {
            val res = AlchemyAudioImporter.importAudioUri(context, uri, windowStartSec = 0f)
            isBusyDecoding = false
            res.onSuccess { buf ->
                activeBuffer = buf
                windowStartSlider = buf.windowStartSec
                buf.cacheWavPath?.let { path ->
                    ctx.onSelectLibraryAndPreset?.invoke(path, ctx.presetId ?: "custom")
                }
                ctx.onParamChange(AlchemyParams.ROOT_NOTE, buf.detectedRootMidi.toFloat())
                val noteLabel = VocalScaleSnapper.formatNoteName(buf.detectedRootMidi)
                statusBanner = if (buf.hasLongSource) {
                    "Загружен ${buf.displayName} (окно 20с из ${formatMmSs(buf.totalSourceDurationSec)}) • $noteLabel"
                } else {
                    "Загружен ${buf.displayName} (${String.format(Locale.US, "%.1f", buf.durationSec)}с) • $noteLabel"
                }
            }.onFailure { err ->
                statusBanner = err.message ?: "Ошибка импорта аудио"
            }
        }
    }

    val activePresetIdx = remember(ctx.presetId) {
        AuraAlchemyPresets.allPresets.indexOfFirst { it.id == ctx.presetId }
    }
    val activePresetEntry = remember(ctx.presetId) {
        AuraAlchemyPresets.entryOf(ctx.presetId)
    }
    val presetDisplayName = activePresetEntry?.preset?.name ?: "Blade Runner Rain Cloud"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auraalchemy_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ==================== TOP CONTROL BAR ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = AlchemyPurple, highlighted = true)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Preset Stepper + Inspire + Undo + Audition
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = AlchemyPurple)
                        .testTag("auraalchemy_prev_preset")
                        .appleBouncyClick {
                            val list = AuraAlchemyPresets.allPresets
                            val next = if (activePresetIdx <= 0) list.lastIndex else activePresetIdx - 1
                            ctx.onSelectPreset(list[next])
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий пресет", tint = AlchemyPurple, modifier = Modifier.size(18.dp))
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = AlchemyPurple, selected = true)
                        .testTag("auraalchemy_preset_btn")
                        .appleBouncyClick { showPresetBrowser = true }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = presetDisplayName,
                        color = AlchemyMistText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (activePresetIdx >= 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${activePresetIdx + 1}/20",
                            color = AlchemyPurple,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = AlchemyPurple)
                        .testTag("auraalchemy_next_preset")
                        .appleBouncyClick {
                            val list = AuraAlchemyPresets.allPresets
                            val next = if (activePresetIdx < 0) 0 else (activePresetIdx + 1) % list.size
                            ctx.onSelectPreset(list[next])
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Следующий пресет", tint = AlchemyPurple, modifier = Modifier.size(18.dp))
                }

                // 🎲 Inspire
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(11.dp), accent = MacroGold)
                        .testTag("auraalchemy_inspire_btn")
                        .appleBouncyClick {
                            val snap = defaults.toMutableMap().apply { putAll(params) }
                            if (inspireUndoStack.size >= 12) inspireUndoStack.removeAt(0)
                            inspireUndoStack.add(snap)
                            applyBatch(AlchemyInspireGenerator.inspire(snap))
                        }
                        .padding(horizontal = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Casino, contentDescription = "Mutate", tint = MacroGold, modifier = Modifier.size(15.dp))
                    Text("Mutate", color = AlchemyMistText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                if (inspireUndoStack.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = MacroGold)
                            .testTag("auraalchemy_undo_btn")
                            .appleBouncyClick {
                                val prev = inspireUndoStack.removeAt(inspireUndoStack.lastIndex)
                                applyBatch(prev)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Отменить Mutate", tint = MacroGold, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Row 2: + MP3/WAV | 🎙️ Микрофон | Источник | 🎵 Авто-нота | Аккорд
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // + MP3 / WAV
                AlchemyActionChip(
                    icon = Icons.Default.AudioFile,
                    label = if (isBusyDecoding) "Загрузка..." else "+ MP3 / WAV",
                    accent = MacroCyan,
                    selected = !ctx.libraryPath.isNullOrBlank(),
                    testTag = "auraalchemy_import_audio_btn",
                    onClick = {
                        if (!isBusyDecoding) audioPickerLauncher.launch(arrayOf("audio/*"))
                    }
                )

                // 🎙️ Микрофон (record up to 8s)
                AlchemyActionChip(
                    icon = if (isRecordingMic) Icons.Default.Stop else Icons.Default.Mic,
                    label = if (isRecordingMic) "Стоп ${String.format(Locale.US, "%.1f", micElapsedSec)}с" else "Микрофон",
                    accent = if (isRecordingMic) Color(0xFFEF4444) else MacroCrimson,
                    selected = isRecordingMic,
                    testTag = "auraalchemy_mic_btn",
                    onClick = {
                        if (isRecordingMic) {
                            micStopFlag.set(true)
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) startMicCapture()
                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )

                // Built-in Source Picker
                AlchemyActionChip(
                    icon = Icons.Default.GraphicEq,
                    label = if (ctx.libraryPath.isNullOrBlank()) sourceEnum.label else "12 Источников",
                    accent = AlchemyPurple,
                    selected = ctx.libraryPath.isNullOrBlank(),
                    testTag = "auraalchemy_source_btn",
                    onClick = { showSourcePicker = true }
                )

                // 🎵 Авто-нота (YIN Pitch Detector!)
                val rootLabel = VocalScaleSnapper.formatNoteName(p(AlchemyParams.ROOT_NOTE).roundToInt())
                AlchemyActionChip(
                    icon = Icons.Default.MusicNote,
                    label = "Авто-нота ($rootLabel)",
                    accent = MacroGold,
                    selected = false,
                    testTag = "auraalchemy_autonote_btn",
                    onClick = {
                        val samples = activeBuffer.samples
                        scope.launch {
                            val midi = withContext(Dispatchers.Default) {
                                AlchemyAudioImporter.detectRootNoteMidi(samples)
                            }
                            ctx.onParamChange(AlchemyParams.ROOT_NOTE, midi.toFloat())
                            statusBanner = "🎵 Авто-нота определена: ${VocalScaleSnapper.formatNoteName(midi)} (MIDI $midi)"
                        }
                    }
                )

                if (trackId != null && ctx.onAuditionChord != null) {
                    AlchemyActionChip(
                        icon = Icons.Default.PlayArrow,
                        label = "Аккорд",
                        accent = StudioPlayGreen,
                        selected = false,
                        testTag = "auraalchemy_audition_btn",
                        onClick = { ctx.onAuditionChord.invoke(trackId) }
                    )
                }
            }

            // Row 3: 4 Play Mode Chips (Cloud | Bow | Morph | Arp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AlchemyPlayMode.entries.forEach { mode ->
                    val sel = mode == playMode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(10.dp),
                                accent = AlchemyPurple,
                                selected = sel
                            )
                            .testTag("auraalchemy_mode_${mode.name.lowercase()}")
                            .appleBouncyClick {
                                ctx.onParamChange(AlchemyParams.PLAY_MODE, mode.index.toFloat())
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            color = if (sel) AlchemyMistText else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            statusBanner?.let { msg ->
                Text(
                    text = msg,
                    color = MacroCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ==================== HERO CENTRAL INTERACTIVE GRANULAR CANVAS ====================
        AuraAlchemyWaveformCanvas(
            waveformPeaks = activeBuffer.waveformPeaks,
            sourceLabel = activeBuffer.displayName,
            durationSec = activeBuffer.durationSec,
            playMode = playMode,
            handleAX = p(AlchemyParams.HANDLE_A_X),
            handleAY = p(AlchemyParams.HANDLE_A_Y),
            handleBX = p(AlchemyParams.HANDLE_B_X),
            handleBY = p(AlchemyParams.HANDLE_B_Y),
            handleCX = p(AlchemyParams.HANDLE_C_X),
            handleCY = p(AlchemyParams.HANDLE_C_Y),
            isRecordingMic = isRecordingMic,
            micLevel = micInputLevel,
            onMoveHandleA = { x, y ->
                ctx.onParamChange(AlchemyParams.HANDLE_A_X, x)
                ctx.onParamChange(AlchemyParams.HANDLE_A_Y, y)
            },
            onMoveHandleB = { x, y ->
                ctx.onParamChange(AlchemyParams.HANDLE_B_X, x)
                ctx.onParamChange(AlchemyParams.HANDLE_B_Y, y)
            },
            onMoveHandleC = { x, y ->
                ctx.onParamChange(AlchemyParams.HANDLE_C_X, x)
                ctx.onParamChange(AlchemyParams.HANDLE_C_Y, y)
            }
        )

        // Conditional 20-Second Window Selector for long MP3 / WAV tracks!
        if (activeBuffer.hasLongSource) {
            val maxStart = (activeBuffer.totalSourceDurationSec - AlchemyAudioImporter.MAX_WINDOW_SECONDS).coerceAtLeast(1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassCard(cornerRadius = 14.dp, accent = MacroCyan)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Окно 20 сек (старт ${formatMmSs(windowStartSlider)})",
                        color = MacroCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Трек: ${formatMmSs(activeBuffer.totalSourceDurationSec)}",
                        color = StudioTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
                Slider(
                    value = windowStartSlider.coerceIn(0f, maxStart),
                    onValueChange = { windowStartSlider = it },
                    onValueChangeFinished = {
                        val cur = activeBuffer
                        val targetStart = windowStartSlider
                        isBusyDecoding = true
                        scope.launch {
                            val res = AlchemyAudioImporter.resliceWindow(context, cur, targetStart)
                            isBusyDecoding = false
                            res.onSuccess { sliced ->
                                activeBuffer = sliced
                                sliced.cacheWavPath?.let { path ->
                                    // Trigger reload by updating library & root note
                                    ctx.onSelectLibraryAndPreset?.invoke(path, "win:${targetStart.roundToInt()}")
                                }
                                statusBanner = "Выбран фрагмент ${formatMmSs(targetStart)}–${formatMmSs(targetStart + sliced.durationSec)}"
                            }.onFailure { err ->
                                statusBanner = err.message
                            }
                        }
                    },
                    valueRange = 0f..maxStart,
                    colors = SliderDefaults.colors(
                        thumbColor = MacroCyan,
                        activeTrackColor = MacroCyan,
                        inactiveTrackColor = MacroCyan.copy(alpha = 0.22f)
                    )
                )
            }
        }

        // ==================== ALWAYS-VISIBLE 4 COLORED MACROS (PIGMENTS 7 STYLE) ====================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = AlchemyPurple)
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .testTag("auraalchemy_macros_bar"),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PigmentsMacroKnob(
                label = "Atmosphere",
                value = p(AlchemyParams.MACRO_ATMOSPHERE),
                color = MacroCyan,
                onValueChange = { ctx.onParamChange(AlchemyParams.MACRO_ATMOSPHERE, it) }
            )
            PigmentsMacroKnob(
                label = "Motion",
                value = p(AlchemyParams.MACRO_MOTION),
                color = MacroPurple,
                onValueChange = { ctx.onParamChange(AlchemyParams.MACRO_MOTION, it) }
            )
            PigmentsMacroKnob(
                label = "Sparkle",
                value = p(AlchemyParams.MACRO_SPARKLE),
                color = MacroGold,
                onValueChange = { ctx.onParamChange(AlchemyParams.MACRO_SPARKLE, it) }
            )
            PigmentsMacroKnob(
                label = "Darkness",
                value = p(AlchemyParams.MACRO_DARKNESS),
                color = MacroCrimson,
                onValueChange = { ctx.onParamChange(AlchemyParams.MACRO_DARKNESS, it) }
            )
        }

        // ==================== 3 BOTTOM TABS ====================
        LiquidSlidingPillRow(
            options = listOf("Облако (Grain)", "Резонатор (Modal)", "Фильтр / ADSR / Space"),
            selectedIndex = selectedTab,
            onSelect = { idx, _ -> selectedTab = idx },
            accent = AlchemyPurple,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auraalchemy_tabs")
        ) { _, label, active ->
            Text(
                text = label,
                color = if (active) AlchemyMistText else StudioTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        when (selectedTab) {
            0 -> AlchemyGrainTab(p = ::p, onParamChange = ctx.onParamChange)
            1 -> AlchemyModalTab(p = ::p, onParamChange = ctx.onParamChange)
            else -> AlchemyFilterAdsrSpaceTab(p = ::p, onParamChange = ctx.onParamChange)
        }
    }

    // ==================== PRESET BROWSER DIALOG (20 PRESETS + 5 CATEGORIES) ====================
    if (showPresetBrowser) {
        val filtered = remember(selectedPresetCategory) {
            if (selectedPresetCategory == null) AuraAlchemyPresets.entries
            else AuraAlchemyPresets.entries.filter { selectedPresetCategory in it.tags }
        }
        StudioGlassAlertDialog(
            onDismissRequest = { showPresetBrowser = false },
            accentRim = AlchemyPurple,
            title = {
                Text("Пресеты AuraAlchemy (20)", color = AlchemyMistText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AlchemyPillChip("Все (20)", selectedPresetCategory == null) { selectedPresetCategory = null }
                        AlchemyPresetCategory.entries.forEach { cat ->
                            AlchemyPillChip(cat.label, selectedPresetCategory == cat) {
                                selectedPresetCategory = if (selectedPresetCategory == cat) null else cat
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 330.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(filtered) { _, entry ->
                            val isCur = entry.preset.id == ctx.presetId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCur) AlchemyPurple.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                                    .border(1.dp, if (isCur) AlchemyPurple else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                                    .appleBouncyClick {
                                        ctx.onSelectPreset(entry.preset)
                                        showPresetBrowser = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.preset.name, color = if (isCur) AlchemyMistText else StudioTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(entry.description, color = StudioTextSecondary, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                if (isCur) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = AlchemyPurple, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = AlchemyPurple)
                        .appleBouncyClick { showPresetBrowser = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Закрыть", color = AlchemyMistText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // ==================== 12 BUILT-IN PROCEDURAL SOURCES PICKER ====================
    if (showSourcePicker) {
        StudioGlassAlertDialog(
            onDismissRequest = { showSourcePicker = false },
            accentRim = AlchemyPurple,
            title = {
                Text("12 встроенных источников звука", color = AlchemyMistText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 330.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    itemsIndexed(AlchemySourceId.entries) { _, src ->
                        val sel = ctx.libraryPath.isNullOrBlank() && src == sourceEnum
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) AlchemyPurple.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.04f))
                                .border(1.dp, if (sel) AlchemyPurple else Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                .appleBouncyClick {
                                    // Clear external library path and select built-in procedural source
                                    ctx.onSelectLibraryAndPreset?.invoke("", ctx.presetId ?: "")
                                    ctx.onParamChange(AlchemyParams.SOURCE_ID, src.index.toFloat())
                                    ctx.onParamChange(AlchemyParams.ROOT_NOTE, src.defaultRootMidi.toFloat())
                                    showSourcePicker = false
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${src.index + 1}. ${src.label}",
                                color = if (sel) AlchemyMistText else StudioTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = VocalScaleSnapper.formatNoteName(src.defaultRootMidi),
                                color = MacroCyan,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = AlchemyPurple)
                        .appleBouncyClick { showSourcePicker = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Готово", color = AlchemyMistText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

// =========================================================================
// TAB 1: ОБЛАКО (GRAIN)
// =========================================================================

@Composable
private fun AlchemyGrainTab(
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val window = AlchemyGrainWindow.fromParam(p(AlchemyParams.GRAIN_WINDOW))
    val arpRate = AlchemyArpRate.fromParam(p(AlchemyParams.ARP_RATE))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 18.dp, accent = MacroCyan)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Row 1: Size, Density, Spray, Reverse
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val sz = p(AlchemyParams.GRAIN_SIZE_MS)
            StudioRotaryKnob(
                label = "Размер",
                value = ((sz - 15f) / 335f).coerceIn(0f, 1f),
                valueText = "${sz.roundToInt()} ms",
                accent = MacroCyan,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.GRAIN_SIZE_MS, 15f + it * 335f) }
            )
            val den = p(AlchemyParams.DENSITY)
            StudioRotaryKnob(
                label = "Плотность",
                value = ((den - 2f) / 34f).coerceIn(0f, 1f),
                valueText = "${den.roundToInt()}/s",
                accent = MacroCyan,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.DENSITY, 2f + it * 34f) }
            )
            val spr = p(AlchemyParams.SPRAY)
            StudioRotaryKnob(
                label = "Разброс",
                value = spr,
                valueText = "${(spr * 100f).roundToInt()}%",
                accent = AlchemyPurple,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.SPRAY, it) }
            )
            val rev = p(AlchemyParams.REVERSE_CHANCE)
            StudioRotaryKnob(
                label = "Реверс",
                value = rev,
                valueText = "${(rev * 100f).roundToInt()}%",
                accent = GrainReversePink,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.REVERSE_CHANCE, it) }
            )
        }

        // Row 2: Shimmer +12, Sub -12, PitchSpray, Stereo, ScanSpeed
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val shim = p(AlchemyParams.SHIMMER_UP)
            StudioRotaryKnob(
                label = "Shimmer +12",
                value = shim,
                valueText = "${(shim * 100f).roundToInt()}%",
                accent = MacroGold,
                diameter = 44.dp,
                onValueChange = { onParamChange(AlchemyParams.SHIMMER_UP, it) }
            )
            val sub = p(AlchemyParams.SUB_DOWN)
            StudioRotaryKnob(
                label = "Sub -12",
                value = sub,
                valueText = "${(sub * 100f).roundToInt()}%",
                accent = GrainSubIndigo,
                diameter = 44.dp,
                onValueChange = { onParamChange(AlchemyParams.SUB_DOWN, it) }
            )
            val ps = p(AlchemyParams.PITCH_SPRAY)
            StudioRotaryKnob(
                label = "Детюн",
                value = ps,
                valueText = "${(ps * 100f).roundToInt()}%",
                accent = AlchemyPurple,
                diameter = 44.dp,
                onValueChange = { onParamChange(AlchemyParams.PITCH_SPRAY, it) }
            )
            val st = p(AlchemyParams.STEREO_SPREAD)
            StudioRotaryKnob(
                label = "Стерео",
                value = st,
                valueText = "${(st * 100f).roundToInt()}%",
                accent = MacroCyan,
                diameter = 44.dp,
                onValueChange = { onParamChange(AlchemyParams.STEREO_SPREAD, it) }
            )
            val sc = p(AlchemyParams.SCAN_SPEED)
            StudioRotaryKnob(
                label = "Morph",
                value = ((sc - 0.05f) / 3.95f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%.2fHz", sc),
                accent = AlchemyPurple,
                diameter = 44.dp,
                onValueChange = { onParamChange(AlchemyParams.SCAN_SPEED, 0.05f + it * 3.95f) }
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        // Row 3: Grain Window + Arp Rate chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Окно:", color = StudioTextSecondary, fontSize = 10.sp)
            AlchemyGrainWindow.entries.forEach { w ->
                AlchemyPillChip(w.label, w == window) {
                    onParamChange(AlchemyParams.GRAIN_WINDOW, w.index.toFloat())
                }
            }
            Spacer(Modifier.width(8.dp))
            Text("Arp:", color = StudioTextSecondary, fontSize = 10.sp)
            AlchemyArpRate.entries.forEach { r ->
                AlchemyPillChip(r.label, r == arpRate) {
                    onParamChange(AlchemyParams.ARP_RATE, r.index.toFloat())
                }
            }
        }
    }
}

// =========================================================================
// TAB 2: РЕЗОНАТОР (MODAL PHYSICAL MODELING)
// =========================================================================

@Composable
private fun AlchemyModalTab(
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val blend = p(AlchemyParams.ENGINE_BLEND)
    val material = AlchemyModalMaterial.fromParam(p(AlchemyParams.MODAL_MATERIAL))
    val exciter = AlchemyModalExciter.fromParam(p(AlchemyParams.MODAL_EXCITER))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 18.dp, accent = MacroGold)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Grain <-> Modal Crossfader
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Облако (Grain ${((1f - blend) * 100f).roundToInt()}%)", color = MacroCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Резонатор (Modal ${(blend * 100f).roundToInt()}%)", color = MacroGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = blend,
                onValueChange = { onParamChange(AlchemyParams.ENGINE_BLEND, it) },
                colors = SliderDefaults.colors(
                    thumbColor = MacroGold,
                    activeTrackColor = MacroGold,
                    inactiveTrackColor = MacroCyan.copy(alpha = 0.45f)
                )
            )
        }

        // 5 Physical Materials
        Text("Физический материал", color = StudioTextSecondary, fontSize = 10.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AlchemyModalMaterial.entries.forEach { mat ->
                val sel = mat == material
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(9.dp), accent = MacroGold, selected = sel)
                        .appleBouncyClick { onParamChange(AlchemyParams.MODAL_MATERIAL, mat.index.toFloat()) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mat.label,
                        color = if (sel) AlchemyMistText else StudioTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // 3 Exciters
        Text("Возбудитель (Exciter)", color = StudioTextSecondary, fontSize = 10.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AlchemyModalExciter.entries.forEach { exc ->
                val sel = exc == exciter
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(9.dp), accent = AlchemyPurple, selected = sel)
                        .appleBouncyClick { onParamChange(AlchemyParams.MODAL_EXCITER, exc.index.toFloat()) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = exc.label,
                        color = if (sel) AlchemyMistText else StudioTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Decay, Brightness, Inharmonicity
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val dec = p(AlchemyParams.MODAL_DECAY)
            StudioRotaryKnob(
                label = "Decay",
                value = ((dec - 0.1f) / 5.9f).coerceIn(0f, 1f),
                valueText = AlchemyParams.formatSec(dec),
                accent = MacroGold,
                diameter = 48.dp,
                onValueChange = { onParamChange(AlchemyParams.MODAL_DECAY, 0.1f + it * 5.9f) }
            )
            val br = p(AlchemyParams.MODAL_BRIGHT)
            StudioRotaryKnob(
                label = "Яркость",
                value = br,
                valueText = "${(br * 100f).roundToInt()}%",
                accent = MacroCyan,
                diameter = 48.dp,
                onValueChange = { onParamChange(AlchemyParams.MODAL_BRIGHT, it) }
            )
            val inh = p(AlchemyParams.MODAL_INHARM)
            StudioRotaryKnob(
                label = "Негармон.",
                value = inh,
                valueText = "${(inh * 100f).roundToInt()}%",
                accent = MacroCrimson,
                diameter = 48.dp,
                onValueChange = { onParamChange(AlchemyParams.MODAL_INHARM, it) }
            )
        }
    }
}

// =========================================================================
// TAB 3: ФИЛЬТР / ADSR / SPACE
// =========================================================================

@Composable
private fun AlchemyFilterAdsrSpaceTab(
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val fType = AlchemyFilterType.fromParam(p(AlchemyParams.FILTER_TYPE))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 18.dp, accent = AlchemyPurple)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Filter Type + Cutoff / Res / Space / Saturation / Output
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Фильтр:", color = StudioTextSecondary, fontSize = 10.sp)
            AlchemyFilterType.entries.forEach { ft ->
                AlchemyPillChip(ft.label, ft == fType) {
                    onParamChange(AlchemyParams.FILTER_TYPE, ft.index.toFloat())
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val cut = p(AlchemyParams.FILTER_CUTOFF)
            StudioRotaryKnob(
                label = "Cutoff",
                value = cut,
                valueText = AlchemyParams.formatHz(cut),
                accent = MacroCyan,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.FILTER_CUTOFF, it) }
            )
            val res = p(AlchemyParams.FILTER_RES)
            StudioRotaryKnob(
                label = "Res",
                value = res,
                valueText = "${(res * 100f).roundToInt()}%",
                accent = AlchemyPurple,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.FILTER_RES, it) }
            )
            val space = p(AlchemyParams.SPACE_MIX)
            StudioRotaryKnob(
                label = "Space",
                value = space,
                valueText = "${(space * 100f).roundToInt()}%",
                accent = MacroCyan,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.SPACE_MIX, it) }
            )
            val sat = p(AlchemyParams.SATURATION)
            StudioRotaryKnob(
                label = "Tape Sat",
                value = sat,
                valueText = "${(sat * 100f).roundToInt()}%",
                accent = MacroCrimson,
                diameter = 46.dp,
                onValueChange = { onParamChange(AlchemyParams.SATURATION, it) }
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        // Amp ADSR
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val atk = p(AlchemyParams.ENV_ATTACK)
            StudioRotaryKnob(
                label = "Attack",
                value = ((atk - 0.002f) / 3.498f).coerceIn(0f, 1f),
                valueText = AlchemyParams.formatSec(atk),
                accent = AlchemyPurple,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.ENV_ATTACK, 0.002f + it * 3.498f) }
            )
            val dec = p(AlchemyParams.ENV_DECAY)
            StudioRotaryKnob(
                label = "Decay",
                value = ((dec - 0.02f) / 3.98f).coerceIn(0f, 1f),
                valueText = AlchemyParams.formatSec(dec),
                accent = AlchemyPurple,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.ENV_DECAY, 0.02f + it * 3.98f) }
            )
            val sus = p(AlchemyParams.ENV_SUSTAIN)
            StudioRotaryKnob(
                label = "Sustain",
                value = sus,
                valueText = "${(sus * 100f).roundToInt()}%",
                accent = AlchemyPurple,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.ENV_SUSTAIN, it) }
            )
            val rel = p(AlchemyParams.ENV_RELEASE)
            StudioRotaryKnob(
                label = "Release",
                value = ((rel - 0.02f) / 4.98f).coerceIn(0f, 1f),
                valueText = AlchemyParams.formatSec(rel),
                accent = AlchemyPurple,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.ENV_RELEASE, 0.02f + it * 4.98f) }
            )
        }

        // LFO & Master Gain
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            val lfoR = p(AlchemyParams.LFO_RATE)
            StudioRotaryKnob(
                label = "LFO Rate",
                value = ((lfoR - 0.05f) / 7.95f).coerceIn(0f, 1f),
                valueText = String.format(Locale.US, "%.2fHz", lfoR),
                accent = MacroGold,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.LFO_RATE, 0.05f + it * 7.95f) }
            )
            val lfoD = p(AlchemyParams.LFO_DEPTH)
            StudioRotaryKnob(
                label = "LFO Depth",
                value = lfoD,
                valueText = "${(lfoD * 100f).roundToInt()}%",
                accent = MacroGold,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.LFO_DEPTH, it) }
            )
            val gain = p(AlchemyParams.MASTER_GAIN)
            StudioRotaryKnob(
                label = "Выход",
                value = (gain / 1.5f).coerceIn(0f, 1f),
                valueText = "${(gain * 100f).roundToInt()}%",
                accent = StudioPlayGreen,
                diameter = 42.dp,
                onValueChange = { onParamChange(AlchemyParams.MASTER_GAIN, it * 1.5f) }
            )
        }
    }
}

@Composable
private fun AlchemyActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(32.dp)
            .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = accent, selected = selected)
            .testTag(testTag)
            .appleBouncyClick { onClick() }
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(14.dp))
        Text(label, color = AlchemyMistText, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun AlchemyPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .liquidGlassCapsule(shape = RoundedCornerShape(8.dp), accent = AlchemyPurple, selected = selected)
            .appleBouncyClick { onClick() }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) AlchemyMistText else StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

private fun formatMmSs(sec: Float): String {
    val total = sec.roundToInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return String.format(Locale.US, "%02d:%02d", m, s)
}
