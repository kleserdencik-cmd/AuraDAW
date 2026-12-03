package com.example.plugins.slice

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.plugins.alchemy.AlchemyAudioImporter
import com.example.plugins.ui.PluginDumpedMidiNote
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ChopUiMode { AUTO, GRID, LAZY }

/**
 * Flagship Two-Thumb Mobile UI for **AuraSlice** (`aura_slice`):
 * - Top bar: Starter loop selector, Import (WAV/MP3/M4A/OGG/FLAC up to 60s), 🎙️ Mic Rec, Dump MIDI,
 *   Global Pitch, Choke (Cut Itself), One-Shot/Gate, and BPM Sync (1/2/4 bars).
 * - Interactive Waveform (~30% height) with draggable Start/End flags, live playhead, and Chop toolbar
 *   (Auto + Sensitivity, Grid 4/8/16, Lazy Chop live tap, 🎲 Random).
 * - Compact Selected Slice Inspector (Pitch, DJ Filter, Gain, Pan, ⟲ Rev, Edit Lock).
 * - Multitouch 4×4 Performance Pad Grid (C1..D#2, MIDI 36..51).
 */
@Composable
fun AuraSliceScreen(ctx: PluginUiContext) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val params = ctx.params
    val trackId = ctx.trackId
    val defaults = remember { AuraSliceParams.defaultParams() }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    val sourceIdx = p(AuraSliceParams.SOURCE_ID).roundToInt().coerceIn(0, AuraSliceStarterLoop.entries.lastIndex)
    val starterLoop = AuraSliceStarterLoop.entries[sourceIdx]
    val chokeOn = p(AuraSliceParams.CHOKE) >= 0.5f
    val triggerMode = AuraSliceTriggerMode.fromParam(p(AuraSliceParams.TRIGGER_MODE))
    val globalPitch = p(AuraSliceParams.GLOBAL_PITCH)
    val bpmSync = AuraSliceBpmSync.fromParam(p(AuraSliceParams.BPM_SYNC))
    val sensitivity = p(AuraSliceParams.SENSITIVITY).coerceIn(0f, 1f)

    // Active audio buffer (external WAV/MP3/Mic OR built-in starter loop)
    var activeBuffer by remember {
        mutableStateOf(AuraSliceStarterLoops.get(starterLoop))
    }
    var waveformPeaks by remember {
        mutableStateOf(activeBuffer.buildPeaks(220))
    }
    var isDecoding by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Load buffer off main thread whenever external libraryPath or starterLoop changes
    LaunchedEffect(ctx.libraryPath, starterLoop) {
        val extPath = ctx.libraryPath
        if (!extPath.isNullOrBlank()) {
            isDecoding = true
            val loaded = withContext(Dispatchers.IO) {
                AlchemyAudioImporter.getCachedOrLoadSync(extPath, maxWindowSec = 60f)
            }
            isDecoding = false
            if (loaded != null) {
                val buf = SliceAudioBuffer(
                    left = loaded.samples,
                    right = loaded.samples,
                    sampleRate = loaded.sampleRate,
                    displayName = loaded.displayName,
                    sourcePath = extPath
                )
                activeBuffer = buf
                waveformPeaks = withContext(Dispatchers.Default) { buf.buildPeaks(220) }
                return@LaunchedEffect
            }
        }
        val builtIn = withContext(Dispatchers.Default) { AuraSliceStarterLoops.get(starterLoop) }
        activeBuffer = builtIn
        waveformPeaks = withContext(Dispatchers.Default) { builtIn.buildPeaks(220) }
    }

    // Decoded 16 slices synced with persisted TrackEntity params
    val slices = remember(params, activeBuffer.frameCount) {
        AuraSliceParams.decodeSlicesFromMap(params, activeBuffer.frameCount)
    }

    var selectedPad by remember { mutableIntStateOf(0) }
    var editLock by remember { mutableStateOf(false) }
    var chopUiMode by remember { mutableStateOf(ChopUiMode.AUTO) }
    var showLoopMenu by remember { mutableStateOf(false) }

    // Lazy Chop live state
    var isLazyPlaying by remember { mutableStateOf(false) }
    var lazyPlayheadNorm by remember { mutableFloatStateOf(0f) }

    // Mic recording state (reusing AlchemyAudioImporter.recordFromMic!)
    var isRecordingMic by remember { mutableStateOf(false) }
    var micElapsedSec by remember { mutableFloatStateOf(0f) }
    var micStopFlag by remember { mutableStateOf(false) }
    var micJob by remember { mutableStateOf<Job?>(null) }

    // Visual pressed state per pad for responsive multitouch feedback
    val pressedPads = remember { mutableStateMapOf<Int, Boolean>() }

    // Ensure Lazy Chop preview stops cleanly when leaving screen
    DisposableEffect(trackId) {
        onDispose {
            if (isLazyPlaying && trackId != null) {
                ctx.onLiveNoteOff?.invoke(trackId, AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE)
            }
            micStopFlag = true
        }
    }

    fun applyBatch(next: Map<String, Float>) {
        val batchCb = ctx.onBatchParamsChange
        if (batchCb != null) {
            batchCb(next)
        } else {
            next.forEach { (k, v) -> ctx.onParamChange(k, v) }
        }
    }

    fun commitSlices(nextSlices: List<SliceData>, sampleCount: Int = activeBuffer.frameCount) {
        val encoded = AuraSliceParams.encodeSlicesToMap(nextSlices, sampleCount)
        applyBatch(encoded)
    }

    fun runAutoTransientChop(buf: SliceAudioBuffer = activeBuffer, sens: Float = sensitivity) {
        scope.launch {
            val chopped = withContext(Dispatchers.Default) {
                AuraSliceChopper.sliceByTransients(buf, sens, slices)
            }
            commitSlices(chopped, buf.frameCount)
            val activeCount = chopped.count { it.isActive }
            statusBanner = "Auto: найдено $activeCount транзиентов"
        }
    }

    fun runGridChop(divisions: Int) {
        scope.launch {
            val chopped = withContext(Dispatchers.Default) {
                AuraSliceChopper.sliceByGrid(activeBuffer.frameCount, divisions, slices)
            }
            commitSlices(chopped, activeBuffer.frameCount)
            statusBanner = "Grid: нарезано на $divisions равных долей"
        }
    }

    fun runRandomChop() {
        scope.launch {
            val chopped = withContext(Dispatchers.Default) {
                AuraSliceChopper.sliceRandom(activeBuffer, 16, slices)
            }
            commitSlices(chopped, activeBuffer.frameCount)
            val activeCount = chopped.count { it.isActive }
            statusBanner = "Random Chop: $activeCount активных слайсов"
        }
    }

    fun toggleLazyPreview() {
        val tid = trackId ?: return
        if (isLazyPlaying) {
            ctx.onLiveNoteOff?.invoke(tid, AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE)
            isLazyPlaying = false
        } else {
            // Clear existing slices when starting fresh Lazy Chop from 0 if user wants, or append cleanly
            ctx.onLiveNoteOn?.invoke(tid, AuraSliceParams.LAZY_PREVIEW_MIDI_NOTE, 118)
            isLazyPlaying = true
            statusBanner = "Lazy Chop: тапайте пэды или Drop Marker!"
        }
    }

    fun dropMarkerAtLivePlayhead() {
        val samplePos = (lazyPlayheadNorm * activeBuffer.frameCount).roundToInt()
        val (updated, insertedIdx) = AuraSliceChopper.dropLazyChopMarker(
            currentSlices = slices,
            playheadSample = samplePos,
            totalSamples = activeBuffer.frameCount
        )
        commitSlices(updated, activeBuffer.frameCount)
        selectedPad = insertedIdx
        statusBanner = "Маркер #${insertedIdx + 1} поставлен (${String.format(Locale.US, "%.2fs", samplePos.toFloat() / activeBuffer.sampleRate)})"
    }

    fun startMicRecording() {
        if (isRecordingMic) {
            micStopFlag = true
            return
        }
        micStopFlag = false
        isRecordingMic = true
        micElapsedSec = 0f
        statusBanner = "🎙️ Идёт запись с микрофона…"
        micJob = scope.launch {
            val res = AlchemyAudioImporter.recordFromMic(
                context = context,
                maxDurationSec = 30f,
                shouldStop = { micStopFlag },
                onProgress = { elapsed, _ -> micElapsedSec = elapsed }
            )
            isRecordingMic = false
            res.fold(
                onSuccess = { recorded ->
                    val path = recorded.cacheWavPath ?: return@fold
                    val newBuf = SliceAudioBuffer(
                        left = recorded.samples,
                        right = recorded.samples,
                        sampleRate = recorded.sampleRate,
                        displayName = recorded.displayName,
                        sourcePath = path
                    )
                    activeBuffer = newBuf
                    waveformPeaks = withContext(Dispatchers.Default) { newBuf.buildPeaks(220) }
                    ctx.onSelectLibraryAndPreset?.invoke(path, "slice_mic")
                    val autoSlices = withContext(Dispatchers.Default) {
                        AuraSliceChopper.sliceByTransients(newBuf, sensitivity)
                    }
                    commitSlices(autoSlices, newBuf.frameCount)
                    selectedPad = 0
                    statusBanner = "Записано ${String.format(Locale.US, "%.1f", newBuf.durationSec)}s · ${autoSlices.count { it.isActive }} слайсов"
                },
                onFailure = { err ->
                    statusBanner = err.message ?: "Ошибка записи с микрофона"
                }
            )
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startMicRecording()
        else statusBanner = "Нужен доступ к микрофону для записи"
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isDecoding = true
            statusBanner = "Декодирование аудио (до 60с)…"
            val res = AlchemyAudioImporter.importAudioUri(
                context = context,
                uri = uri,
                windowStartSec = 0f,
                maxWindowSec = 60f
            )
            isDecoding = false
            res.fold(
                onSuccess = { imported ->
                    val path = imported.cacheWavPath ?: return@fold
                    val newBuf = SliceAudioBuffer(
                        left = imported.samples,
                        right = imported.samples,
                        sampleRate = imported.sampleRate,
                        displayName = imported.displayName,
                        sourcePath = path
                    )
                    activeBuffer = newBuf
                    waveformPeaks = withContext(Dispatchers.Default) { newBuf.buildPeaks(220) }
                    ctx.onSelectLibraryAndPreset?.invoke(path, "slice_custom")
                    val autoSlices = withContext(Dispatchers.Default) {
                        AuraSliceChopper.sliceByTransients(newBuf, sensitivity)
                    }
                    commitSlices(autoSlices, newBuf.frameCount)
                    selectedPad = 0
                    statusBanner = "Импорт «${newBuf.displayName}» (${String.format(Locale.US, "%.1f", newBuf.durationSec)}s)"
                },
                onFailure = { err ->
                    statusBanner = err.message ?: "Не удалось импортировать файл"
                }
            )
        }
    }

    // Dump MIDI: maps active slices proportionally to 1/2/4 bars of the current DAW BPM on C1..D#2!
    fun dumpSlicesToMidiClip() {
        val tid = trackId ?: return
        val dumpCb = ctx.onDumpMidiNotes ?: return
        val active = slices.filter { it.isActive }.sortedBy { it.startSample }
        if (active.isEmpty()) {
            statusBanner = "Нет активных слайсов для экспорта"
            return
        }
        val totalLen = activeBuffer.frameCount.coerceAtLeast(1).toDouble()
        val targetBars = if (bpmSync.bars > 0) {
            bpmSync.bars
        } else {
            val rawBeats = activeBuffer.durationSec * (ctx.projectBpm / 60.0)
            when {
                rawBeats <= 6.0 -> 1
                rawBeats <= 12.0 -> 2
                else -> 4
            }
        }
        val totalBeats = targetBars * 4.0
        val notes = active.mapIndexed { idx, s ->
            val startBeat = ((s.startSample / totalLen) * totalBeats).coerceIn(0.0, totalBeats - 0.125)
            val endSample = if (idx + 1 < active.size) minOf(s.endSample, active[idx + 1].startSample) else s.endSample
            val endBeat = ((endSample / totalLen) * totalBeats).coerceIn(startBeat + 0.125, totalBeats)
            val dur = (endBeat - startBeat).coerceAtLeast(0.125)
            PluginDumpedMidiNote(
                pitch = AuraSliceParams.BASE_MIDI_NOTE + s.index,
                startBeat = startBeat,
                durationBeats = dur,
                velocity = 112
            )
        }
        dumpCb(tid, notes, totalBeats, "Slice · ${activeBuffer.displayName.take(18)}")
        statusBanner = "Dump MIDI: ${notes.size} нот ($targetBars такт.) → Пиано-ролл"
    }

    val selectedSlice = slices.getOrNull(selectedPad) ?: slices.first()
    val selectedColor = AuraSliceParams.colorFor(selectedSlice.colorIndex)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auraslice_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ==================== 1. TOP CONTROL BAR ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = SliceTangerine, highlighted = true)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Starter Loop selector + Import + Mic Rec + Dump MIDI
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Loop Stepper (< | Name | >)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = SliceTangerine)
                            .testTag("auraslice_prev_loop")
                            .appleBouncyClick {
                                val nextIdx = if (sourceIdx <= 0) AuraSliceStarterLoop.entries.lastIndex else sourceIdx - 1
                                ctx.onSelectPreset(AuraSliceParams.starterPresets[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий луп", tint = SliceAmberGlow, modifier = Modifier.size(18.dp))
                    }

                    Box {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = SliceTangerine, selected = true)
                                .testTag("auraslice_loop_picker")
                                .appleBouncyClick { showLoopMenu = true }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = activeBuffer.displayName,
                                color = StudioTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StudioGlassDropdownMenu(
                            expanded = showLoopMenu,
                            onDismissRequest = { showLoopMenu = false }
                        ) {
                            AuraSliceStarterLoop.entries.forEachIndexed { idx, loop ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = loop.displayName,
                                                color = if (ctx.libraryPath.isNullOrBlank() && idx == sourceIdx) SliceTangerine else StudioTextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = loop.categoryTag,
                                                color = SliceAmberGlow.copy(alpha = 0.75f),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    },
                                    onClick = {
                                        showLoopMenu = false
                                        ctx.onSelectPreset(AuraSliceParams.starterPresets[idx])
                                    }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = SliceTangerine)
                            .testTag("auraslice_next_loop")
                            .appleBouncyClick {
                                val nextIdx = (sourceIdx + 1) % AuraSliceStarterLoop.entries.size
                                ctx.onSelectPreset(AuraSliceParams.starterPresets[nextIdx])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Следующий луп", tint = SliceAmberGlow, modifier = Modifier.size(18.dp))
                    }
                }

                // Import audio button
                SliceActionPill(
                    label = if (isDecoding) "…" else "Import",
                    icon = Icons.Default.AudioFile,
                    accent = SliceCyan,
                    selected = false,
                    modifier = Modifier.testTag("auraslice_import_btn"),
                    onClick = { importLauncher.launch(arrayOf("audio/*", "*/*")) }
                )

                // 🎙️ Mic Rec button
                SliceActionPill(
                    label = if (isRecordingMic) "Stop ${String.format(Locale.US, "%.1fs", micElapsedSec)}" else "Rec",
                    icon = if (isRecordingMic) Icons.Default.Stop else Icons.Default.Mic,
                    accent = SliceRose,
                    selected = isRecordingMic,
                    modifier = Modifier.testTag("auraslice_rec_btn"),
                    onClick = {
                        if (isRecordingMic) {
                            micStopFlag = true
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) startMicRecording()
                            else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )

                // Dump MIDI button
                SliceActionPill(
                    label = "Dump MIDI",
                    icon = Icons.Default.Piano,
                    accent = StudioPlayGreen,
                    selected = true,
                    modifier = Modifier.testTag("auraslice_dump_midi_btn"),
                    onClick = { dumpSlicesToMidiClip() }
                )
            }

            // Row 2: Global Pitch + Cut Itself (Choke) + One-Shot/Gate + BPM Sync
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "Pitch",
                    value = ((globalPitch + 12f) / 24f).coerceIn(0f, 1f),
                    valueText = if (globalPitch > 0.05f) "+${String.format(Locale.US, "%.1f", globalPitch)}"
                    else String.format(Locale.US, "%.1f", globalPitch),
                    accent = SliceTangerine,
                    diameter = 40.dp,
                    onValueChange = { ctx.onParamChange(AuraSliceParams.GLOBAL_PITCH, -12f + it * 24f) }
                )

                SliceToggleChip(
                    label = if (chokeOn) "Choke: ON" else "Poly 8v",
                    selected = chokeOn,
                    accent = SliceTangerine,
                    modifier = Modifier.testTag("auraslice_choke_toggle"),
                    onClick = { ctx.onParamChange(AuraSliceParams.CHOKE, if (chokeOn) 0f else 1f) }
                )

                SliceToggleChip(
                    label = triggerMode.label,
                    selected = triggerMode == AuraSliceTriggerMode.GATE,
                    accent = SliceCyan,
                    modifier = Modifier.testTag("auraslice_trigger_toggle"),
                    onClick = {
                        val next = if (triggerMode == AuraSliceTriggerMode.ONE_SHOT) 1f else 0f
                        ctx.onParamChange(AuraSliceParams.TRIGGER_MODE, next)
                    }
                )

                SliceToggleChip(
                    label = "BPM: ${bpmSync.label}",
                    selected = bpmSync != AuraSliceBpmSync.OFF,
                    accent = SliceAmberGlow,
                    modifier = Modifier.testTag("auraslice_bpm_sync_toggle"),
                    onClick = {
                        val nextIdx = (bpmSync.ordinal + 1) % AuraSliceBpmSync.entries.size
                        ctx.onParamChange(AuraSliceParams.BPM_SYNC, nextIdx.toFloat())
                    }
                )
            }

            if (statusBanner != null) {
                Text(
                    text = statusBanner.orEmpty(),
                    color = SliceAmberGlow,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ==================== 2. INTERACTIVE WAVEFORM + CHOP TOOLBAR ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = selectedColor)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AuraSliceWaveformCanvas(
                peaks = waveformPeaks,
                totalSamples = activeBuffer.frameCount,
                durationSec = activeBuffer.durationSec,
                sampleName = activeBuffer.displayName,
                slices = slices,
                selectedSliceIndex = selectedPad,
                lazyChopMode = chopUiMode == ChopUiMode.LAZY && isLazyPlaying,
                onSelectSlice = { idx ->
                    selectedPad = idx
                    if (trackId != null) {
                        ctx.onAuditionNote?.invoke(trackId, AuraSliceParams.BASE_MIDI_NOTE + idx)
                    }
                },
                onUpdateSliceBounds = { idx, newStart, newEnd ->
                    val tot = activeBuffer.frameCount.coerceAtLeast(1).toFloat()
                    val stNorm = (newStart / tot).coerceIn(0f, 0.998f)
                    val enNorm = (newEnd / tot).coerceIn(stNorm + 0.002f, 1f)
                    applyBatch(
                        mapOf(
                            AuraSliceParams.keyStartNorm(idx) to stNorm,
                            AuraSliceParams.keyEndNorm(idx) to enNorm
                        )
                    )
                },
                onLazyPlayheadUpdated = { norm, active ->
                    lazyPlayheadNorm = norm
                    if (!active && isLazyPlaying) {
                        isLazyPlaying = false
                    }
                }
            )

            // Compact Chop Mode Bar: Auto / Grid (4/8/16) / Lazy Chop / 🎲 Random
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SliceActionPill(
                    label = "Auto",
                    icon = Icons.Default.AutoFixHigh,
                    accent = SliceTangerine,
                    selected = chopUiMode == ChopUiMode.AUTO,
                    modifier = Modifier.testTag("auraslice_chop_auto"),
                    onClick = {
                        chopUiMode = ChopUiMode.AUTO
                        runAutoTransientChop(activeBuffer, sensitivity)
                    }
                )

                // Grid 4 / 8 / 16 quick chips
                listOf(4, 8, 16).forEach { div ->
                    SliceToggleChip(
                        label = "Grid $div",
                        selected = chopUiMode == ChopUiMode.GRID && slices.count { it.isActive } == div,
                        accent = SliceCyan,
                        modifier = Modifier.testTag("auraslice_chop_grid_$div"),
                        onClick = {
                            chopUiMode = ChopUiMode.GRID
                            runGridChop(div)
                        }
                    )
                }

                // Lazy Chop live toggle
                SliceActionPill(
                    label = if (isLazyPlaying) "Stop Lazy" else "Lazy Chop",
                    icon = if (isLazyPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    accent = SliceRose,
                    selected = chopUiMode == ChopUiMode.LAZY || isLazyPlaying,
                    modifier = Modifier.testTag("auraslice_chop_lazy"),
                    onClick = {
                        chopUiMode = ChopUiMode.LAZY
                        toggleLazyPreview()
                    }
                )

                if (chopUiMode == ChopUiMode.LAZY || isLazyPlaying) {
                    SliceActionPill(
                        label = "Drop Marker",
                        icon = Icons.Default.Flag,
                        accent = SliceAmberGlow,
                        selected = true,
                        modifier = Modifier.testTag("auraslice_drop_marker_btn"),
                        onClick = { dropMarkerAtLivePlayhead() }
                    )
                }

                // 🎲 Random Chop
                SliceActionPill(
                    label = "Random",
                    icon = Icons.Default.Casino,
                    accent = Color(0xFFC084FC),
                    selected = false,
                    modifier = Modifier.testTag("auraslice_chop_random"),
                    onClick = { runRandomChop() }
                )
            }

            // Inline Sensitivity Slider for Auto Transient Detection
            if (chopUiMode == ChopUiMode.AUTO) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Sensitivity",
                        color = StudioTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Slider(
                        value = sensitivity,
                        onValueChange = { v ->
                            ctx.onParamChange(AuraSliceParams.SENSITIVITY, v)
                        },
                        onValueChangeFinished = {
                            runAutoTransientChop(activeBuffer, sensitivity)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .testTag("auraslice_sensitivity_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = SliceTangerine,
                            activeTrackColor = SliceTangerine,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        )
                    )
                    Text(
                        text = "${(sensitivity * 100f).roundToInt()}%",
                        color = SliceAmberGlow,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ==================== 3. SELECTED SLICE INSPECTOR STRIP ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = selectedColor, highlighted = true)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(selectedColor.copy(alpha = 0.25f))
                            .border(1.dp, selectedColor.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "PAD ${selectedPad + 1} · ${AuraSliceParams.noteLabelFor(selectedPad)}",
                            color = selectedColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    val lenMs = if (selectedSlice.isActive) {
                        ((selectedSlice.endSample - selectedSlice.startSample) * 1000f / activeBuffer.sampleRate).roundToInt()
                    } else 0
                    Text(
                        text = if (selectedSlice.isActive) "${lenMs} ms" else "Пустой пэд",
                        color = StudioTextMuted,
                        fontSize = 10.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // ⟲ Rev (Reverse) toggle
                    SliceActionPill(
                        label = "Rev",
                        icon = Icons.Default.Refresh,
                        accent = selectedColor,
                        selected = selectedSlice.reverse,
                        modifier = Modifier.testTag("auraslice_slice_reverse"),
                        onClick = {
                            ctx.onParamChange(
                                AuraSliceParams.keyReverse(selectedPad),
                                if (selectedSlice.reverse) 0f else 1f
                            )
                        }
                    )

                    // Optional Edit Lock toggle (play pads without switching edited pad)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(
                                shape = CircleShape,
                                accent = if (editLock) SliceAmberGlow else Color.White,
                                selected = editLock
                            )
                            .testTag("auraslice_edit_lock")
                            .appleBouncyClick { editLock = !editLock },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (editLock) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = if (editLock) "Разблокировать выбор пэда" else "Закрепить редактируемый пэд",
                            tint = if (editLock) SliceAmberGlow else StudioTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 4 Rotary Knobs: Pitch, DJ Filter, Gain, Pan
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "Pitch",
                    value = ((selectedSlice.pitchSemitones + 12f) / 24f).coerceIn(0f, 1f),
                    valueText = if (selectedSlice.pitchSemitones > 0.05f) "+${String.format(Locale.US, "%.1f", selectedSlice.pitchSemitones)}"
                    else String.format(Locale.US, "%.1f", selectedSlice.pitchSemitones),
                    accent = selectedColor,
                    diameter = 46.dp,
                    onValueChange = { norm ->
                        ctx.onParamChange(AuraSliceParams.keyPitch(selectedPad), -12f + norm * 24f)
                    }
                )

                val flt = selectedSlice.djFilter
                val fltLabel = when {
                    abs(flt) < 0.03f -> "BYP"
                    flt < 0f -> "LP ${(abs(flt) * 100f).roundToInt()}%"
                    else -> "HP ${(flt * 100f).roundToInt()}%"
                }
                StudioRotaryKnob(
                    label = "DJ Filter",
                    value = ((flt + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = fltLabel,
                    accent = if (flt < -0.03f) SliceCyan else if (flt > 0.03f) SliceAmberGlow else selectedColor,
                    diameter = 46.dp,
                    onValueChange = { norm ->
                        val raw = (norm * 2f - 1f).let { if (abs(it) < 0.04f) 0f else it }
                        ctx.onParamChange(AuraSliceParams.keyDjFilter(selectedPad), raw)
                    }
                )

                StudioRotaryKnob(
                    label = "Gain",
                    value = (selectedSlice.gain / 1.5f).coerceIn(0f, 1f),
                    valueText = "${(selectedSlice.gain * 100f).roundToInt()}%",
                    accent = selectedColor,
                    diameter = 46.dp,
                    onValueChange = { norm ->
                        ctx.onParamChange(AuraSliceParams.keyGain(selectedPad), norm * 1.5f)
                    }
                )

                val pan = selectedSlice.pan
                val panLabel = when {
                    abs(pan) < 0.04f -> "C"
                    pan < 0f -> "L${(abs(pan) * 100f).roundToInt()}"
                    else -> "R${(pan * 100f).roundToInt()}"
                }
                StudioRotaryKnob(
                    label = "Pan",
                    value = ((pan + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = panLabel,
                    accent = SliceCyan,
                    diameter = 46.dp,
                    onValueChange = { norm ->
                        val raw = (norm * 2f - 1f).let { if (abs(it) < 0.05f) 0f else it }
                        ctx.onParamChange(AuraSliceParams.keyPan(selectedPad), raw)
                    }
                )
            }
        }

        // ==================== 4. MULTITOUCH 4x4 PERFORMANCE PAD GRID (C1..D#2) ====================
        val latestTrackId by rememberUpdatedState(trackId)
        val latestNoteOn by rememberUpdatedState(ctx.onLiveNoteOn)
        val latestNoteOff by rememberUpdatedState(ctx.onLiveNoteOff)
        val latestEditLock by rememberUpdatedState(editLock)
        val latestLazyPlaying by rememberUpdatedState(isLazyPlaying)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auraslice_pad_grid"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Classic MPC/Koala bottom-up or top-down 4x4 layout: Row 0 = Pads 1..4 ... Row 3 = Pads 13..16
            for (rowIdx in 0 until 4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (colIdx in 0 until 4) {
                        val padIdx = rowIdx * 4 + colIdx
                        val slice = slices[padIdx]
                        val padColor = AuraSliceParams.colorFor(slice.colorIndex)
                        val isSelected = padIdx == selectedPad
                        val isPressed = pressedPads[padIdx] == true
                        val midiPitch = AuraSliceParams.BASE_MIDI_NOTE + padIdx

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    when {
                                        isPressed -> Brush.verticalGradient(
                                            listOf(padColor.copy(alpha = 0.82f), padColor.copy(alpha = 0.52f))
                                        )
                                        slice.isActive && isSelected -> Brush.verticalGradient(
                                            listOf(padColor.copy(alpha = 0.34f), Color(0xFF141824))
                                        )
                                        slice.isActive -> Brush.verticalGradient(
                                            listOf(padColor.copy(alpha = 0.16f), Color(0xFF10131C))
                                        )
                                        else -> Brush.verticalGradient(
                                            listOf(Color(0xFF101219), Color(0xFF0A0C12))
                                        )
                                    }
                                )
                                .border(
                                    width = if (isSelected || isPressed) 2.dp else 1.dp,
                                    color = when {
                                        isPressed -> Color.White
                                        isSelected -> padColor
                                        slice.isActive -> padColor.copy(alpha = 0.45f)
                                        else -> Color.White.copy(alpha = 0.08f)
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .testTag("auraslice_pad_${padIdx + 1}")
                                .pointerInput(padIdx) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            when (event.type) {
                                                PointerEventType.Press -> {
                                                    pressedPads[padIdx] = true
                                                    if (latestLazyPlaying) {
                                                        dropMarkerAtLivePlayhead()
                                                    } else {
                                                        if (!latestEditLock) {
                                                            selectedPad = padIdx
                                                        }
                                                        val tid = latestTrackId
                                                        if (tid != null) {
                                                            latestNoteOn?.invoke(tid, midiPitch, 118)
                                                        }
                                                    }
                                                }
                                                PointerEventType.Release -> {
                                                    if (pressedPads[padIdx] == true) {
                                                        pressedPads[padIdx] = false
                                                        val tid = latestTrackId
                                                        if (tid != null && !latestLazyPlaying) {
                                                            latestNoteOff?.invoke(tid, midiPitch)
                                                        }
                                                    }
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            // Top row: Slice number + color dot / REV tag
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${padIdx + 1}",
                                    color = if (isPressed) Color(0xFF0A0C12) else if (slice.isActive) padColor else StudioTextMuted,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (slice.reverse && slice.isActive) {
                                    Text(
                                        text = "REV",
                                        color = if (isPressed) Color(0xFF0A0C12) else SliceAmberGlow,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                } else if (slice.isActive) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (isPressed) Color.White else padColor)
                                    )
                                }
                            }

                            // Bottom-left MIDI Note label (C1..D#2)
                            Text(
                                text = AuraSliceParams.noteLabelFor(padIdx),
                                color = if (isPressed) Color(0xFF0A0C12)
                                else if (slice.isActive) Color.White.copy(alpha = 0.78f)
                                else StudioTextMuted.copy(alpha = 0.5f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomStart)
                            )

                            // Bottom-right Pitch badge if tuned
                            if (slice.isActive && abs(slice.pitchSemitones) >= 0.4f) {
                                val st = slice.pitchSemitones.roundToInt()
                                Text(
                                    text = if (st > 0) "+$st" else "$st",
                                    color = if (isPressed) Color(0xFF0A0C12) else SliceAmberGlow,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SliceActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = accent, selected = selected)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accent else StudioTextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                color = if (selected) StudioTextPrimary else StudioTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SliceToggleChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = accent, selected = selected)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) StudioTextPrimary else StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
