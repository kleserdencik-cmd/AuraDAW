package com.example.plugins.effects.vocal

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AudioClipStore
import com.example.audio.DecodedAudioBuffer
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleCategory
import com.example.data.MidiClipEntity
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

private val MelodynePink = Color(0xFFEC4899)
private val MelodyneAmber = Color(0xFFF59E0B)
private val OutOfScaleBurgundy = Color(0x2E5C1B2D)

/**
 * Mode 2 of AuraTune: Nondestructive Lite-Melodyne Pitch Blob Editor (`AuraTunePitchEditor`).
 *
 * - Always reads original unmodified `clip.audioFilePath` so repeated edits never degrade quality.
 * - Background YIN analysis generates pitch blobs ("колбаски") + protected unvoiced consonant ranges.
 * - Supports tap-to-audition, vertical drag to shift note pitch (with Scale Lock), bottom controls
 *   for Pitch Center, Vibrato/Smoothness, and Syllable Gain, one-tap "✨ Выровнять всё по ладу",
 *   "Сбросить к оригиналу", and TD-PSOLA resynthesis into `filesDir/tuned_clips/clip_<id>.wav`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraTunePitchEditor(
    clip: MidiClipEntity,
    clipStore: AudioClipStore,
    initialScaleRoot: Int,
    initialScaleId: String,
    onApplyTunedClip: (clipId: Long, tunedPath: String, pitchEditsJson: String) -> Unit,
    onResetToOriginal: (clipId: Long) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val scope = rememberCoroutineScope()

    var sourceBuffer by remember(clip.id) { mutableStateOf<DecodedAudioBuffer?>(null) }
    var analysis by remember(clip.id) { mutableStateOf<VocalPitchAnalysisResult?>(null) }
    var blobs by remember(clip.id) { mutableStateOf<List<VocalPitchBlob>>(emptyList()) }
    var isAnalyzing by remember(clip.id) { mutableStateOf(true) }
    var errorText by remember(clip.id) { mutableStateOf<String?>(null) }

    var isRendering by remember(clip.id) { mutableStateOf(false) }
    var renderProgress by remember(clip.id) { mutableFloatStateOf(0f) }

    var scaleRoot by remember(clip.id) { mutableIntStateOf(((initialScaleRoot % 12) + 12) % 12) }
    var scaleId by remember(clip.id) { mutableStateOf(initialScaleId) }
    var scaleLock by remember(clip.id) { mutableStateOf(true) }
    var showScaleDialog by remember { mutableStateOf(false) }

    var selectedBlobId by remember(clip.id) { mutableStateOf<Int?>(null) }
    var centerStrengthSlider by remember(clip.id) { mutableFloatStateOf(0f) }

    // Canvas viewport state (MIDI range 36..84 = C2..C6)
    val minMidi = 36
    val maxMidi = 84
    var pixelsPerSecond by remember(clip.id) { mutableFloatStateOf(160f) }
    var rowHeightPx by remember(clip.id) { mutableFloatStateOf(30f) }
    var scrollX by remember(clip.id) { mutableFloatStateOf(0f) }
    var scrollY by remember(clip.id) { mutableFloatStateOf(360f) }

    // Short non-blocking audition playback job
    var auditionJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            auditionJob?.cancel()
        }
    }

    fun auditionBlob(blob: VocalPitchBlob) {
        val buf = sourceBuffer ?: return
        auditionJob?.cancel()
        auditionJob = scope.launch(Dispatchers.IO) {
            playVocalBlobPreview(buf, blob)
        }
    }

    // Load original audio + run offline YIN analysis on background dispatcher
    LaunchedEffect(clip.id, clip.audioFilePath) {
        isAnalyzing = true
        errorText = null
        val path = clip.audioFilePath
        if (path.isNullOrBlank()) {
            errorText = "У аудиоклипа отсутствует исходный WAV-файл"
            isAnalyzing = false
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) { clipStore.loadWavSync(path) }
        if (decoded == null || decoded.frameCount < 1024) {
            errorText = "Не удалось прочитать исходный WAV-файл клипа"
            isAnalyzing = false
            return@LaunchedEffect
        }
        sourceBuffer = decoded
        val res = VocalPitchAnalyzer.analyze(decoded, clip.pitchEditsJson)
        analysis = res
        blobs = res.blobs

        // Auto-center vertical scroll around median vocal pitch
        if (res.blobs.isNotEmpty()) {
            val medianPitch = res.blobs.map { it.targetMidiFloat }.sorted()[res.blobs.size / 2]
            val rowFromTop = (maxMidi - medianPitch).coerceIn(2f, (maxMidi - minMidi - 4).toFloat())
            scrollY = ((rowFromTop - 5f) * rowHeightPx).coerceAtLeast(0f)
        }
        isAnalyzing = false
    }

    val currentScale = remember(scaleId) { ScaleCatalog.findById(scaleId) }
    val selectedBlob = remember(blobs, selectedBlobId) { blobs.firstOrNull { it.id == selectedBlobId } }

    // Keep pitch-center slider synced when switching selected blob
    LaunchedEffect(selectedBlobId) {
        val b = blobs.firstOrNull { it.id == selectedBlobId }
        if (b != null) {
            val ideal = if (scaleLock && currentScale.id != ScaleCatalog.CHROMATIC.id) {
                VocalScaleSnapper.snapMidiFloatToScale(b.originalMidiFloat, scaleRoot, currentScale)
            } else {
                round(b.originalMidiFloat)
            }
            val fullDelta = ideal - b.originalMidiFloat
            centerStrengthSlider = if (abs(fullDelta) > 0.01f) {
                ((b.targetMidiFloat - b.originalMidiFloat) / fullDelta).coerceIn(0f, 1f)
            } else if (abs(b.targetMidiFloat - ideal) < 0.03f) 1f else 0f
        } else {
            centerStrengthSlider = 0f
        }
    }

    fun updateTargetBlobs(transform: (VocalPitchBlob) -> VocalPitchBlob) {
        val selId = selectedBlobId
        blobs = blobs.map { b ->
            if (selId == null || b.id == selId) transform(b) else b
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF5070A12))
            .safeDrawingPadding()
            .testTag("aura_tune_pitch_editor")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── TOP ACTION BAR ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassBar(accentTint = MelodynePink)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape)
                            .appleBouncyClick(onClick = onClose)
                            .testTag("pitch_editor_close_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть редактор", tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AuraTune • ${clip.name}",
                            color = StudioTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (blobs.isNotEmpty()) "${blobs.size} вокальных слогов • TD-PSOLA" else "Анализ вокала (YIN)",
                            style = MonoReadoutSmall.copy(fontSize = 9.sp),
                            color = MelodynePink
                        )
                    }
                }

                // Scale + Lock + Auto-Snap + Reset + Apply
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Scale selector pill
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = MelodynePink)
                            .appleBouncyClick { showScaleDialog = true }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                            .testTag("pitch_editor_scale_btn")
                    ) {
                        Text(
                            text = "${ScaleCatalog.rootName(scaleRoot)} ${currentScale.shortLabel}",
                            color = MelodynePink,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Scale Lock toggle
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = scaleLock, accent = StudioCyan)
                            .appleBouncyClick { scaleLock = !scaleLock }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("pitch_editor_scale_lock_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (scaleLock) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Привязка к ладу",
                            tint = if (scaleLock) StudioCyan else StudioTextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Лад",
                            color = if (scaleLock) StudioCyan else StudioTextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Apply / Render button
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = StudioPlayGreen)
                            .appleBouncyClick {
                                val buf = sourceBuffer
                                if (buf != null && !isRendering) {
                                    isRendering = true
                                    renderProgress = 0.05f
                                    scope.launch {
                                        val res = TdPsolaResynthesizer.resynthesize(buf, blobs) { prog ->
                                            renderProgress = prog
                                        }
                                        val savedPath = withContext(Dispatchers.IO) {
                                            clipStore.saveTunedClipWav(clip.id, res.left, res.right, res.sampleRate)
                                        }
                                        isRendering = false
                                        if (savedPath != null) {
                                            onApplyTunedClip(clip.id, savedPath, VocalPitchEditsJson.serialize(blobs))
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("pitch_editor_apply_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Применить правки", tint = StudioPlayGreen, modifier = Modifier.size(14.dp))
                        Text("Применить", color = StudioPlayGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Secondary quick-action toolbar: Auto-Snap All, Reset to Original, Zoom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xCC0B101D))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = true, accent = MelodyneAmber)
                            .appleBouncyClick {
                                blobs = VocalPitchAnalyzer.autoSnapAllToScale(blobs, scaleRoot, currentScale)
                                centerStrengthSlider = 1f
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("pitch_editor_auto_snap_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MelodyneAmber, modifier = Modifier.size(13.dp))
                        Text("✨ Выровнять всё по ладу", color = MelodyneAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = false, accent = StudioTextSecondary)
                            .appleBouncyClick {
                                blobs = blobs.map {
                                    it.copy(
                                        targetMidiFloat = it.originalMidiFloat,
                                        vibratoScale = 1f,
                                        driftFlatten = 0f,
                                        gainDb = 0f
                                    )
                                }
                                centerStrengthSlider = 0f
                                onResetToOriginal(clip.id)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("pitch_editor_reset_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = StudioTextSecondary, modifier = Modifier.size(13.dp))
                        Text("Сбросить к оригиналу", color = StudioTextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Zoom controls
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .liquidGlassCapsule(shape = CircleShape)
                            .appleBouncyClick { pixelsPerSecond = (pixelsPerSecond * 0.78f).coerceIn(60f, 620f) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Уменьшить масштаб", tint = StudioTextPrimary, modifier = Modifier.size(14.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .liquidGlassCapsule(shape = CircleShape)
                            .appleBouncyClick { pixelsPerSecond = (pixelsPerSecond * 1.28f).coerceIn(60f, 620f) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Увеличить масштаб", tint = StudioTextPrimary, modifier = Modifier.size(14.dp))
                    }
                }
            }

            // Progress bar during TD-PSOLA resynthesis
            if (isRendering) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xEE101728))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "TD-PSOLA ресинтез вокала… ${(renderProgress * 100f).roundToInt()}%",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = StudioPlayGreen
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { renderProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = StudioPlayGreen,
                        trackColor = Color.White.copy(alpha = 0.12f)
                    )
                }
            }

            // ── MAIN INTERACTIVE PIANO-ROLL BLOB CANVAS ──
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(StudioObsidian)
            ) {
                when {
                    isAnalyzing -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = MelodynePink)
                            Text("Анализ высоты тона (YIN)…", color = StudioTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    errorText != null -> {
                        Text(
                            text = errorText ?: "",
                            color = MelodyneAmber,
                            fontSize = 13.sp,
                            modifier = Modifier.align(Alignment.Center).padding(20.dp)
                        )
                    }

                    else -> {
                        val analysisData = analysis
                        val sr = (analysisData?.sampleRate ?: 44100).toFloat()
                        val keyWidthDp = 50.dp

                        var draggingBlobId by remember { mutableStateOf<Int?>(null) }
                        var dragStartTargetMidi by remember { mutableFloatStateOf(60f) }
                        var dragAccumY by remember { mutableFloatStateOf(0f) }

                        fun sampleToX(sample: Int, keyW: Float): Float =
                            keyW + (sample / sr) * pixelsPerSecond - scrollX

                        fun midiToY(midiFloat: Float): Float =
                            (maxMidi - midiFloat) * rowHeightPx - scrollY

                        fun findBlobAt(pos: Offset, keyW: Float): VocalPitchBlob? {
                            if (pos.x < keyW) return null
                            for (b in blobs) {
                                val x0 = sampleToX(b.startSample, keyW) - 8f
                                val x1 = sampleToX(b.endSample, keyW) + 8f
                                val cy = midiToY(b.targetMidiFloat)
                                val halfH = rowHeightPx * 0.72f
                                if (pos.x in x0..x1 && pos.y in (cy - halfH)..(cy + halfH)) {
                                    return b
                                }
                            }
                            return null
                        }

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(blobs, pixelsPerSecond, rowHeightPx, scrollX, scrollY, scaleRoot, scaleId, scaleLock) {
                                    val keyW = keyWidthDp.toPx()
                                    detectTapGestures { tap ->
                                        val hit = findBlobAt(tap, keyW)
                                        if (hit != null) {
                                            selectedBlobId = hit.id
                                            auditionBlob(hit)
                                        } else {
                                            selectedBlobId = null
                                        }
                                    }
                                }
                                .pointerInput(blobs, pixelsPerSecond, rowHeightPx, scaleRoot, scaleId, scaleLock) {
                                    val keyW = keyWidthDp.toPx()
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            val hit = findBlobAt(startOffset, keyW)
                                            if (hit != null) {
                                                draggingBlobId = hit.id
                                                selectedBlobId = hit.id
                                                dragStartTargetMidi = hit.targetMidiFloat
                                                dragAccumY = 0f
                                            } else {
                                                draggingBlobId = null
                                            }
                                        },
                                        onDragEnd = {
                                            val id = draggingBlobId
                                            draggingBlobId = null
                                            if (id != null) {
                                                blobs.firstOrNull { it.id == id }?.let { auditionBlob(it) }
                                            }
                                        },
                                        onDragCancel = { draggingBlobId = null },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val dId = draggingBlobId
                                            if (dId != null) {
                                                dragAccumY += dragAmount.y
                                                val deltaSemis = -dragAccumY / rowHeightPx
                                                val rawTarget = (dragStartTargetMidi + deltaSemis).coerceIn(minMidi.toFloat(), maxMidi.toFloat())
                                                val snappedTarget = if (scaleLock && currentScale.id != ScaleCatalog.CHROMATIC.id) {
                                                    VocalScaleSnapper.snapMidiFloatToScale(rawTarget, scaleRoot, currentScale)
                                                } else {
                                                    round(rawTarget)
                                                }
                                                blobs = blobs.map { b ->
                                                    if (b.id == dId) b.copy(targetMidiFloat = snappedTarget) else b
                                                }
                                            } else {
                                                val totalDurSec = ((analysisData?.totalSamples ?: 44100) / sr).coerceAtLeast(1f)
                                                val maxScrollX = (totalDurSec * pixelsPerSecond - size.width * 0.4f).coerceAtLeast(0f)
                                                val maxScrollY = ((maxMidi - minMidi) * rowHeightPx - size.height * 0.6f).coerceAtLeast(0f)
                                                scrollX = (scrollX - dragAmount.x).coerceIn(0f, maxScrollX)
                                                scrollY = (scrollY - dragAmount.y).coerceIn(0f, maxScrollY)
                                            }
                                        }
                                    )
                                }
                                .testTag("pitch_editor_canvas")
                        ) {
                            val w = size.width
                            val h = size.height
                            val keyW = keyWidthDp.toPx()

                            // 1. Piano-roll horizontal pitch lanes + ScaleCatalog shading
                            for (midi in minMidi..maxMidi) {
                                val topY = midiToY(midi + 0.5f)
                                if (topY + rowHeightPx < 0f || topY > h) continue
                                val pc = midi % 12
                                val isBlack = pc in setOf(1, 3, 6, 8, 10)
                                val inScale = ScaleCatalog.isPitchInScale(midi, scaleRoot, currentScale)
                                val isTonic = ScaleCatalog.isTonic(midi, scaleRoot)

                                val rowColor = when {
                                    !inScale -> OutOfScaleBurgundy
                                    isTonic -> MelodynePink.copy(alpha = 0.14f)
                                    isBlack -> Color(0xFF0A0E18)
                                    else -> Color(0xFF101625)
                                }
                                drawRect(
                                    color = rowColor,
                                    topLeft = Offset(keyW, topY),
                                    size = Size(w - keyW, rowHeightPx)
                                )
                                drawLine(
                                    color = Color.White.copy(alpha = if (pc == 0) 0.18f else 0.06f),
                                    start = Offset(keyW, topY + rowHeightPx),
                                    end = Offset(w, topY + rowHeightPx),
                                    strokeWidth = if (pc == 0) 1.2f else 0.7f
                                )
                            }

                            // 2. Vertical time grid (every 0.5 s)
                            val totalSec = ((analysisData?.totalSamples ?: 44100) / sr).coerceAtLeast(1f)
                            var sec = 0f
                            while (sec <= totalSec + 0.5f) {
                                val x = keyW + sec * pixelsPerSecond - scrollX
                                if (x in keyW..w) {
                                    val isWholeSec = abs(sec - round(sec)) < 0.05f
                                    drawLine(
                                        color = Color.White.copy(alpha = if (isWholeSec) 0.14f else 0.06f),
                                        start = Offset(x, 0f),
                                        end = Offset(x, h),
                                        strokeWidth = if (isWholeSec) 1.1f else 0.7f
                                    )
                                }
                                sec += 0.5f
                            }

                            // 3. Soft background waveform envelope
                            val peaks = analysisData?.waveformPeaks
                            val hop = analysisData?.hopSamples ?: 441
                            if (peaks != null && peaks.isNotEmpty()) {
                                val wfBaseY = h - 22.dp.toPx()
                                for (k in peaks.indices step 2) {
                                    val x = sampleToX(k * hop, keyW)
                                    if (x < keyW || x > w) continue
                                    val amp = peaks[k].coerceIn(0f, 1f) * 18.dp.toPx()
                                    if (amp > 0.8f) {
                                        drawLine(
                                            color = StudioCyan.copy(alpha = 0.22f),
                                            start = Offset(x, wfBaseY - amp),
                                            end = Offset(x, wfBaseY + amp),
                                            strokeWidth = 1.6f
                                        )
                                    }
                                }
                            }

                            // 4. Gray unvoiced consonant/breath blocks (protected)
                            analysisData?.unvoicedRanges?.forEach { range ->
                                val x0 = sampleToX(range.first, keyW).coerceAtLeast(keyW)
                                val x1 = sampleToX(range.last, keyW).coerceAtMost(w)
                                if (x1 > x0 + 2f) {
                                    drawRoundRect(
                                        color = Color(0x4094A3B8),
                                        topLeft = Offset(x0, h - 38.dp.toPx()),
                                        size = Size(x1 - x0, 24.dp.toPx()),
                                        cornerRadius = CornerRadius(6.dp.toPx())
                                    )
                                }
                            }

                            // 5. Pitch Blobs ("колбаски") with live pitch track curve inside
                            val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                            blobs.forEach { blob ->
                                val rawX0 = sampleToX(blob.startSample, keyW)
                                val rawX1 = sampleToX(blob.endSample, keyW)
                                if (rawX1 < keyW || rawX0 > w) return@forEach

                                val x0 = rawX0.coerceAtLeast(keyW)
                                val x1 = rawX1.coerceAtMost(w)
                                val blobW = (x1 - x0).coerceAtLeast(8f)
                                val blobH = (rowHeightPx * 0.86f).coerceAtLeast(16f)
                                val isSelected = blob.id == selectedBlobId
                                val isShifted = abs(blob.targetMidiFloat - blob.originalMidiFloat) > 0.04f

                                // Ghost original outline when shifted
                                if (isShifted) {
                                    val origY = midiToY(blob.originalMidiFloat) - blobH * 0.5f
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.30f),
                                        topLeft = Offset(x0, origY),
                                        size = Size(blobW, blobH),
                                        cornerRadius = CornerRadius(blobH * 0.45f),
                                        style = Stroke(width = 1.2.dp.toPx(), pathEffect = dashedEffect)
                                    )
                                }

                                // Active translucent amber-pink blob capsule
                                val topY = midiToY(blob.targetMidiFloat) - blobH * 0.5f
                                val gainBoostAlpha = ((blob.gainDb + 12f) / 24f).coerceIn(0.35f, 0.95f)
                                drawRoundRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            MelodyneAmber.copy(alpha = if (isSelected) 0.72f else 0.50f * gainBoostAlpha),
                                            MelodynePink.copy(alpha = if (isSelected) 0.80f else 0.58f * gainBoostAlpha)
                                        ),
                                        startX = x0,
                                        endX = x0 + blobW
                                    ),
                                    topLeft = Offset(x0, topY),
                                    size = Size(blobW, blobH),
                                    cornerRadius = CornerRadius(blobH * 0.45f)
                                )
                                drawRoundRect(
                                    color = if (isSelected) Color.White else MelodynePink.copy(alpha = 0.9f),
                                    topLeft = Offset(x0, topY),
                                    size = Size(blobW, blobH),
                                    cornerRadius = CornerRadius(blobH * 0.45f),
                                    style = Stroke(width = if (isSelected) 2.2.dp.toPx() else 1.2.dp.toPx())
                                )

                                // Live white pitch-curve track inside the blob (reflecting vibratoScale & driftFlatten!)
                                val track = blob.pitchTrack
                                if (track.size >= 2) {
                                    val pPath = Path()
                                    val denom = (track.size - 1).coerceAtLeast(1).toFloat()
                                    for (tIdx in track.indices) {
                                        val frac = tIdx / denom
                                        val px = rawX0 + frac * (rawX1 - rawX0)
                                        val dev = track[tIdx] - blob.originalMidiFloat
                                        val shaped = dev * blob.vibratoScale * (1f - blob.driftFlatten * 0.72f)
                                        val py = midiToY(blob.targetMidiFloat + shaped)
                                        if (tIdx == 0) pPath.moveTo(px.coerceAtLeast(keyW), py)
                                        else pPath.lineTo(px.coerceAtLeast(keyW), py)
                                    }
                                    drawPath(
                                        path = pPath,
                                        color = Color.White.copy(alpha = 0.95f),
                                        style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }
                            }

                            // 6. Left Vertical Piano Keyboard Overlay
                            drawRect(color = Color(0xFF0B0F1A), topLeft = Offset.Zero, size = Size(keyW, h))
                            for (midi in minMidi..maxMidi) {
                                val topY = midiToY(midi + 0.5f)
                                if (topY + rowHeightPx < 0f || topY > h) continue
                                val pc = midi % 12
                                val isBlack = pc in setOf(1, 3, 6, 8, 10)
                                val inScale = ScaleCatalog.isPitchInScale(midi, scaleRoot, currentScale)
                                val isTonic = ScaleCatalog.isTonic(midi, scaleRoot)
                                val keyColor = when {
                                    isBlack -> Color(0xFF141926)
                                    else -> Color(0xFFE2E8F0)
                                }
                                drawRect(
                                    color = keyColor,
                                    topLeft = Offset(0f, topY + 0.5f),
                                    size = Size(if (isBlack) keyW * 0.68f else keyW - 1f, rowHeightPx - 1f)
                                )
                                // Scale membership indicator dot on the piano key edge
                                if (inScale) {
                                    drawCircle(
                                        color = if (isTonic) MelodynePink else StudioPlayGreen,
                                        radius = if (isTonic) 3.5.dp.toPx() else 2.2.dp.toPx(),
                                        center = Offset(keyW - 8.dp.toPx(), topY + rowHeightPx * 0.5f)
                                    )
                                }
                            }
                            drawLine(
                                color = MelodynePink.copy(alpha = 0.45f),
                                start = Offset(keyW, 0f),
                                end = Offset(keyW, h),
                                strokeWidth = 1.4.dp.toPx()
                            )
                        }

                        // Floating hint badge when empty
                        if (blobs.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .liquidGlassCard(cornerRadius = 14.dp, accent = MelodyneAmber)
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = "Вокальные ноты не найдены — проверьте уровень записи клипа.",
                                    color = StudioTextPrimary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            // ── BOTTOM EDITING PANEL (Center / Vibrato / Syllable Gain) ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassBar(accentTint = MelodynePink)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val infoText = if (selectedBlob != null) {
                        val origNote = VocalScaleSnapper.formatNoteName(selectedBlob.originalMidiFloat.roundToInt())
                        val targNote = VocalScaleSnapper.formatNoteName(selectedBlob.targetMidiFloat.roundToInt())
                        val origCt = ((selectedBlob.originalMidiFloat - round(selectedBlob.originalMidiFloat)) * 100f).roundToInt()
                        val targCt = ((selectedBlob.targetMidiFloat - round(selectedBlob.targetMidiFloat)) * 100f).roundToInt()
                        val s1 = if (origCt >= 0) "+$origCt" else "$origCt"
                        val s2 = if (targCt >= 0) "+$targCt" else "$targCt"
                        "Слог #${selectedBlob.id} • $origNote (${s1}ct) → $targNote (${s2}ct)"
                    } else {
                        "Все слоги (${blobs.size}) • Нажмите на слог для выбора и прослушивания"
                    }

                    Text(
                        text = infoText,
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (selectedBlob != null) MelodyneAmber else StudioTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (selectedBlob != null) {
                        Row(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = true, accent = StudioCyan)
                                .appleBouncyClick { auditionBlob(selectedBlob) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("pitch_editor_audition_blob_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Прослушать слог", tint = StudioCyan, modifier = Modifier.size(13.dp))
                            Text("Слог", color = StudioCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                val currentVib = selectedBlob?.vibratoScale ?: (blobs.firstOrNull()?.vibratoScale ?: 1f)
                val currentGain = selectedBlob?.gainDb ?: (blobs.firstOrNull()?.gainDb ?: 0f)

                // Row of 3 compact studio sliders
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Центр ноты (0..100%)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Центр ноты", fontSize = 10.sp, color = StudioTextSecondary)
                            Text("${(centerStrengthSlider * 100f).roundToInt()}%", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = MelodynePink)
                        }
                        Slider(
                            value = centerStrengthSlider,
                            onValueChange = { v ->
                                centerStrengthSlider = v
                                updateTargetBlobs { b ->
                                    VocalPitchAnalyzer.applyPitchCenterStrength(b, v, scaleRoot, currentScale, scaleLock)
                                }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.height(26.dp).testTag("pitch_editor_center_slider"),
                            colors = SliderDefaults.colors(thumbColor = MelodynePink, activeTrackColor = MelodynePink)
                        )
                    }

                    // 2. Вибрато / Ровность (0..150%)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Вибрато / Ровн.", fontSize = 10.sp, color = StudioTextSecondary)
                            Text("${(currentVib * 100f).roundToInt()}%", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioCyan)
                        }
                        Slider(
                            value = currentVib.coerceIn(0f, 1.5f),
                            onValueChange = { v ->
                                val flatten = ((0.6f - v) / 0.6f).coerceIn(0f, 1f)
                                updateTargetBlobs { b -> b.copy(vibratoScale = v, driftFlatten = flatten) }
                            },
                            valueRange = 0f..1.5f,
                            modifier = Modifier.height(26.dp).testTag("pitch_editor_vibrato_slider"),
                            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
                        )
                    }

                    // 3. Громкость слога (-12..+12 дБ)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Громк. слога", fontSize = 10.sp, color = StudioTextSecondary)
                            Text(
                                String.format(Locale.US, "%+.1f дБ", currentGain),
                                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                color = MelodyneAmber
                            )
                        }
                        Slider(
                            value = currentGain.coerceIn(-12f, 12f),
                            onValueChange = { g ->
                                updateTargetBlobs { b -> b.copy(gainDb = g) }
                            },
                            valueRange = -12f..12f,
                            modifier = Modifier.height(26.dp).testTag("pitch_editor_gain_slider"),
                            colors = SliderDefaults.colors(thumbColor = MelodyneAmber, activeTrackColor = MelodyneAmber)
                        )
                    }
                }
            }
        }
    }

    if (showScaleDialog) {
        StudioGlassAlertDialog(
            onDismissRequest = { showScaleDialog = false },
            accentRim = MelodynePink,
            title = {
                Text("Тональность и Лад (24 лада)", color = StudioTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("ТОНИКА", style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = MelodynePink)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        ScaleCatalog.NOTE_NAMES.forEachIndexed { idx, name ->
                            val sel = scaleRoot == idx
                            Box(
                                modifier = Modifier
                                    .liquidGlassCapsule(selected = sel, accent = MelodynePink)
                                    .appleBouncyClick { scaleRoot = idx }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(name, color = if (sel) MelodynePink else StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    ScaleCategory.entries.forEach { cat ->
                        Text(cat.titleRu.uppercase(), style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = MelodynePink)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            ScaleCatalog.scalesByCategory(cat).forEach { sc ->
                                val sel = scaleId == sc.id
                                Box(
                                    modifier = Modifier
                                        .liquidGlassCapsule(selected = sel, accent = MelodynePink)
                                        .appleBouncyClick {
                                            scaleId = sc.id
                                            showScaleDialog = false
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(sc.name, color = if (sel) MelodynePink else StudioTextPrimary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = true, accent = MelodynePink)
                        .appleBouncyClick { showScaleDialog = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Готово", color = MelodynePink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

/**
 * Auditions a single vocal blob slice with its current pitch/vibrato/gain edit using a lightweight AudioTrack.
 */
private suspend fun playVocalBlobPreview(source: DecodedAudioBuffer, blob: VocalPitchBlob) {
    val total = minOf(source.left.size, source.right.size)
    if (total < 128) return
    val pad = (source.sampleRate * 0.03f).toInt()
    val s0 = (blob.startSample - pad).coerceIn(0, total - 1)
    val s1 = (blob.endSample + pad).coerceIn(s0 + 1, total)
    val sliceLen = s1 - s0
    if (sliceLen < 64) return

    val localL = source.left.copyOfRange(s0, s1)
    val localR = source.right.copyOfRange(s0, s1)
    val localBlob = blob.copy(
        startSample = (blob.startSample - s0).coerceIn(0, sliceLen - 1),
        endSample = (blob.endSample - s0).coerceIn(1, sliceLen)
    )
    val res = TdPsolaResynthesizer.resynthesizeSync(localL, localR, source.sampleRate, listOf(localBlob))
    val pcm = ShortArray(sliceLen * 2)
    for (i in 0 until sliceLen) {
        pcm[i * 2] = (res.left[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        pcm[i * 2 + 1] = (res.right[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
    }

    var track: AudioTrack? = null
    try {
        val minBuf = AudioTrack.getMinBufferSize(
            source.sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(source.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()
        val durationMs = ((sliceLen.toDouble() / source.sampleRate.toDouble()) * 1000.0).toLong().coerceIn(80L, 4000L)
        var elapsed = 0L
        while (elapsed < durationMs && kotlin.coroutines.coroutineContext.isActive) {
            kotlinx.coroutines.delay(33L)
            elapsed += 33L
        }
    } catch (_: Throwable) {
        // Ignore audio preview errors on headless/test devices
    } finally {
        runCatching {
            track?.stop()
            track?.release()
        }
    }
}
