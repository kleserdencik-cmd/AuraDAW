package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.AudioClipStore
import com.example.data.MidiClipEntity
import com.example.data.TrackEntity
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassDropdownMenu
import com.example.ui.theme.StudioGlassMenuDefaults
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioGridBarLine
import com.example.ui.theme.StudioGridLine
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
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.CatchPlayheadMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Logic Pro for iPad Audio Editor (Guide pp. 214-226):
 * - Zoomable Audio Track Lane with Beat Ruler, Linked Playhead, Waveform, Fade In/Out overlays
 * - Flex Time transient markers display when Flex is enabled
 * - Trim, Split at Playhead, Loop, Mute, Reverse, Delete, Snap, Catch Playhead
 * - Region Automation overlay toggle & draggable resize handle
 */
@Composable
fun AudioEditorView(
    track: TrackEntity,
    clip: MidiClipEntity,
    clipStore: AudioClipStore,
    playheadBeat: Double,
    beatsPerBar: Int,
    bpm: Double,
    snapToGrid: Boolean,
    automationView: Boolean,
    automationParam: String,
    catchPlayheadMode: CatchPlayheadMode,
    onToggleSnap: () -> Unit,
    onToggleAutomationView: () -> Unit,
    onSelectAutomationParam: (String) -> Unit,
    onSetCatchMode: (CatchPlayheadMode) -> Unit,
    onSeek: (Double) -> Unit,
    onTogglePlay: () -> Unit,
    onUpdateClip: (MidiClipEntity) -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onDeleteClip: () -> Unit,
    onResizeDrawerDelta: (Float) -> Unit,
    onClose: () -> Unit,
    onOpenVocalPitchEditor: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var zoomX by remember { mutableFloatStateOf(1.2f) }
    var catchMenuOpen by remember { mutableStateOf(false) }
    var autoParamMenuOpen by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    val effectivePath = clip.effectiveAudioFilePath
    val peaks = remember(effectivePath) {
        effectivePath?.let { clipStore.getPeaks(it) }
            ?: FloatArray(180) { i -> (0.22f + 0.55f * abs(sin(i * 0.19))).toFloat() }
    }
    val regionColor = trackColorForIndex(clip.colorIndex ?: track.colorIndex)
    val totalBeats = maxOf(clip.effectiveEndBeat + 8.0, 32.0)
    val pxPerBeat = with(density) { (44.dp * zoomX).toPx() }
    val totalWidthDp = (totalBeats * 44f * zoomX).dp

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .testTag("audio_editor_view")
    ) {
        // Resize Handle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(StudioGraphite)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dragAmount ->
                        onResizeDrawerDelta(-dragAmount / 800f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(StudioBorder)
            )
        }

        // Menu Bar (Guide p. 215)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassBar(accentTint = StudioCyanBright)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = StudioCyanBright, modifier = Modifier.size(16.dp))
            Text(
                "Аудиоредактор • ${clip.name}",
                color = StudioTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Automation toggle
            EditorChipButton(
                label = if (automationView) "Авто: $automationParam" else "Авто",
                selected = automationView,
                activeColor = StudioSoloAmber,
                onClick = onToggleAutomationView,
                testTag = "audio_editor_auto_toggle"
            )
            if (automationView) {
                Box {
                    EditorChipButton(
                        label = "▾",
                        selected = true,
                        activeColor = StudioSoloAmber,
                        onClick = { autoParamMenuOpen = true }
                    )
                    StudioGlassDropdownMenu(
                        expanded = autoParamMenuOpen,
                        onDismissRequest = { autoParamMenuOpen = false },
                        title = "Параметр автоматизации",
                        accentRim = StudioSoloAmber
                    ) {
                        listOf("Volume" to "Громкость", "Pan" to "Панорама", "Gain" to "Усиление", "Cutoff" to "Фильтр").forEach { (p, labelRu) ->
                            DropdownMenuItem(text = { Text(labelRu, color = StudioTextPrimary) }, onClick = { onSelectAutomationParam(p); autoParamMenuOpen = false })
                        }
                    }
                }
            }

            // Vocal Pitch Editor (AuraTune Lite-Melodyne)
            if (onOpenVocalPitchEditor != null && !clip.audioFilePath.isNullOrBlank()) {
                EditorIconChip(
                    icon = Icons.Default.Tune,
                    label = if (clip.hasVocalPitchEdits) "Вокал ♪" else "Вокал",
                    selected = clip.hasVocalPitchEdits,
                    activeColor = Color(0xFFEC4899),
                    onClick = { onOpenVocalPitchEditor(clip.id) },
                    testTag = "audio_editor_vocal_pitch_btn"
                )
            }

            // Split at playhead
            EditorIconChip(
                icon = Icons.Default.ContentCut,
                label = "Разрез",
                onClick = onSplitAtPlayhead,
                testTag = "audio_editor_split_btn"
            )

            // Loop toggle
            EditorIconChip(
                icon = Icons.Default.Loop,
                label = "Петля",
                selected = clip.isLooped,
                activeColor = StudioSoloAmber,
                onClick = {
                    val nextLooped = !clip.isLooped
                    onUpdateClip(
                        clip.copy(
                            isLooped = nextLooped,
                            loopTotalBeats = if (nextLooped) maxOf(clip.loopTotalBeats, clip.lengthBeats * 2.0) else clip.lengthBeats
                        )
                    )
                }
            )

            // Reverse toggle
            EditorIconChip(
                icon = Icons.Default.SwapHoriz,
                label = "Реверс",
                selected = clip.isReversed,
                activeColor = StudioCyanBright,
                onClick = { onUpdateClip(clip.copy(isReversed = !clip.isReversed)) }
            )

            // Mute toggle
            EditorIconChip(
                icon = Icons.Default.VolumeOff,
                label = "Мьют",
                selected = clip.isMuted,
                activeColor = StudioCyan,
                onClick = { onUpdateClip(clip.copy(isMuted = !clip.isMuted)) }
            )

            // Snap toggle
            EditorChipButton(
                label = if (snapToGrid) "Сетка" else "Своб.",
                selected = snapToGrid,
                activeColor = StudioPlayGreen,
                onClick = onToggleSnap
            )

            // Catch Playhead menu
            Box {
                EditorChipButton(
                    label = if (catchPlayheadMode == CatchPlayheadMode.AUTOMATIC) "Следить" else "Без след.",
                    selected = catchPlayheadMode == CatchPlayheadMode.AUTOMATIC,
                    activeColor = StudioCyan,
                    onClick = { catchMenuOpen = true }
                )
                StudioGlassDropdownMenu(
                    expanded = catchMenuOpen,
                    onDismissRequest = { catchMenuOpen = false },
                    title = "Следование за курсором",
                    accentRim = StudioCyan
                ) {
                    CatchPlayheadMode.entries.forEach { m ->
                        DropdownMenuItem(text = { Text("Следить: ${m.label}", color = StudioTextPrimary) }, onClick = { onSetCatchMode(m); catchMenuOpen = false })
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // Zoom - / +
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .liquidGlassCapsule(shape = androidx.compose.foundation.shape.CircleShape)
                    .appleBouncyClick { zoomX = (zoomX * 0.78f).coerceAtLeast(0.4f) },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = StudioTextSecondary, modifier = Modifier.size(15.dp))
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .liquidGlassCapsule(shape = androidx.compose.foundation.shape.CircleShape)
                    .appleBouncyClick { zoomX = (zoomX * 1.28f).coerceAtMost(4.5f) },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = StudioTextSecondary, modifier = Modifier.size(15.dp))
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .liquidGlassCapsule(active = false, accent = StudioDangerRed, shape = androidx.compose.foundation.shape.CircleShape)
                    .appleBouncyClick(glowColor = StudioDangerRed, onClick = onDeleteClip),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Delete region", tint = StudioDangerRed, modifier = Modifier.size(15.dp))
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .liquidGlassCapsule(shape = androidx.compose.foundation.shape.CircleShape)
                    .appleBouncyClick(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Audio Editor", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
            }
        }

        // Scrollable Ruler + Waveform Canvas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(scrollState)
        ) {
            Column(modifier = Modifier.width(totalWidthDp).fillMaxHeight()) {
                // Ruler (tap to seek, double-tap to play/stop)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(StudioGraphite)
                        .pointerInput(pxPerBeat) {
                            detectTapGestures(
                                onTap = { offset -> onSeek((offset.x / pxPerBeat).toDouble().coerceAtLeast(0.0)) },
                                onDoubleTap = { onTogglePlay() }
                            )
                        }
                ) {
                    val maxBeat = floor(totalBeats).toInt()
                    for (b in 0..maxBeat) {
                        val x = b * pxPerBeat
                        val isBar = b % beatsPerBar == 0
                        drawLine(
                            color = if (isBar) StudioTextSecondary else StudioBorder,
                            start = Offset(x, if (isBar) 4f else 14f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isBar) 1.5f else 1f
                        )
                    }
                    val phX = (playheadBeat * pxPerBeat).toFloat()
                    drawLine(StudioCyanBright, Offset(phX, 0f), Offset(phX, size.height), strokeWidth = 2.5f)
                }

                // Waveform Lane with Trim handles, Fades, Flex Transients, & Automation Overlay
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(StudioObsidian)
                            .pointerInput(clip, pxPerBeat, automationView) {
                                detectTapGestures { pos ->
                                    if (automationView) {
                                        val normX = ((pos.x / pxPerBeat) - clip.startBeat) / clip.lengthBeats.coerceAtLeast(0.5)
                                        val normY = (1f - (pos.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                                        if (normX in 0.0..1.0) {
                                            val updatedAuto = appendAutomationPoint(clip.regionAutomationJson, normX.toFloat(), normY)
                                            onUpdateClip(clip.copy(regionAutomationJson = updatedAuto))
                                        }
                                    } else {
                                        onSeek((pos.x / pxPerBeat).toDouble().coerceAtLeast(0.0))
                                    }
                                }
                            }
                    ) {
                        val h = size.height
                        val midY = h * 0.5f

                        // Beat grid
                        val maxBeat = floor(totalBeats).toInt()
                        for (b in 0..maxBeat) {
                            val x = b * pxPerBeat
                            drawLine(
                                color = if (b % beatsPerBar == 0) StudioGridBarLine else StudioGridLine,
                                start = Offset(x, 0f),
                                end = Offset(x, h),
                                strokeWidth = 1f
                            )
                        }

                        // Audio Region Block
                        val regX = (clip.startBeat * pxPerBeat).toFloat()
                        val regW = (clip.lengthBeats * pxPerBeat).toFloat().coerceAtLeast(16f)
                        val loopEndX = (clip.effectiveEndBeat * pxPerBeat).toFloat()

                        drawRect(
                            color = regionColor.copy(alpha = if (clip.isMuted) 0.14f else 0.28f),
                            topLeft = Offset(regX, 10f),
                            size = Size(regW, h - 20f)
                        )
                        drawRect(
                            color = regionColor.copy(alpha = 0.85f),
                            topLeft = Offset(regX, 10f),
                            size = Size(regW, h - 20f),
                            style = Stroke(width = 1.5f)
                        )

                        // Looped repetitions
                        if (clip.isLooped && loopEndX > regX + regW + 4f) {
                            drawRect(
                                color = regionColor.copy(alpha = 0.14f),
                                topLeft = Offset(regX + regW, 10f),
                                size = Size(loopEndX - (regX + regW), h - 20f)
                            )
                        }

                        // Center zero line
                        drawLine(
                            color = StudioTextMuted.copy(alpha = 0.4f),
                            start = Offset(regX, midY),
                            end = Offset(regX + regW, midY),
                            strokeWidth = 1f
                        )

                        // Waveform bars (reversed if clip.isReversed)
                        val count = peaks.size.coerceAtLeast(1)
                        val stepX = regW / count
                        val ampScale = (h * 0.40f) * (1f + (clip.gainDb / 24f)).coerceIn(0.2f, 1.8f)
                        for (i in 0 until count) {
                            val sampleIdx = if (clip.isReversed) count - 1 - i else i
                            val peak = peaks[sampleIdx].coerceIn(0.02f, 1f)
                            val barH = (peak * ampScale).coerceAtMost(h * 0.44f)
                            val x = regX + i * stepX
                            drawLine(
                                color = if (clip.isMuted) StudioTextMuted else regionColor,
                                start = Offset(x, midY - barH),
                                end = Offset(x, midY + barH),
                                strokeWidth = (stepX * 0.72f).coerceIn(1.2f, 4f)
                            )
                        }

                        // Fade-In & Fade-Out visual wedges
                        val secPerBeat = 60.0 / bpm.coerceIn(40.0, 240.0)
                        if (clip.fadeInMs > 0) {
                            val fiW = ((clip.fadeInMs / 1000.0 / secPerBeat) * pxPerBeat).toFloat().coerceAtMost(regW * 0.5f)
                            val path = Path().apply {
                                moveTo(regX, 10f)
                                lineTo(regX + fiW, 10f)
                                lineTo(regX, h - 10f)
                                close()
                            }
                            drawPath(path, Color.Black.copy(alpha = 0.42f))
                            drawLine(StudioSoloAmber, Offset(regX, h - 10f), Offset(regX + fiW, 10f), strokeWidth = 2f)
                        }
                        if (clip.fadeOutMs > 0) {
                            val foW = ((clip.fadeOutMs / 1000.0 / secPerBeat) * pxPerBeat).toFloat().coerceAtMost(regW * 0.5f)
                            val endX = regX + regW
                            val path = Path().apply {
                                moveTo(endX - foW, 10f)
                                lineTo(endX, 10f)
                                lineTo(endX, h - 10f)
                                close()
                            }
                            drawPath(path, Color.Black.copy(alpha = 0.42f))
                            drawLine(StudioSoloAmber, Offset(endX - foW, 10f), Offset(endX, h - 10f), strokeWidth = 2f)
                        }

                        // Region Automation Curve Overlay
                        if (automationView) {
                            val pts = parseAutomationPoints(clip.regionAutomationJson)
                            if (pts.isNotEmpty()) {
                                val autoPath = Path()
                                pts.forEachIndexed { idx, (nx, ny) ->
                                    val px = regX + nx * regW
                                    val py = 14f + (1f - ny) * (h - 28f)
                                    if (idx == 0) autoPath.moveTo(px, py) else autoPath.lineTo(px, py)
                                    drawCircle(StudioSoloAmber, radius = 5f, center = Offset(px, py))
                                }
                                drawPath(autoPath, StudioSoloAmber, style = Stroke(width = 2.2f))
                            }
                        }

                        // Playhead
                        val phX = (playheadBeat * pxPerBeat).toFloat()
                        drawLine(StudioCyanBright, Offset(phX, 0f), Offset(phX, h), strokeWidth = 2f)
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditorChipButton(
    label: String,
    selected: Boolean,
    activeColor: Color = StudioCyan,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String = ""
) {
    val txt = when {
        !enabled -> StudioTextMuted
        selected -> activeColor
        else -> StudioTextPrimary
    }
    Box(
        modifier = Modifier
            .liquidGlassCapsule(
                active = selected,
                accent = activeColor,
                shape = RoundedCornerShape(10.dp)
            )
            .appleBouncyClick(enabled = enabled, glowColor = activeColor, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = txt, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun EditorIconChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    activeColor: Color = StudioCyan,
    onClick: () -> Unit,
    testTag: String = ""
) {
    val fg = when {
        !enabled -> StudioTextMuted
        selected -> activeColor
        else -> StudioTextPrimary
    }
    Row(
        modifier = Modifier
            .liquidGlassCapsule(
                active = selected,
                accent = activeColor,
                shape = RoundedCornerShape(10.dp)
            )
            .appleBouncyClick(enabled = enabled, glowColor = activeColor, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(13.dp))
        Text(label, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

internal fun parseAutomationPoints(json: String): List<Pair<Float, Float>> {
    if (json.isBlank()) return listOf(0f to 0.72f, 0.5f to 0.72f, 1f to 0.72f)
    return json.split(";").mapNotNull { seg ->
        val p = seg.split(":")
        if (p.size < 2) return@mapNotNull null
        val x = p[0].toFloatOrNull()?.coerceIn(0f, 1f) ?: return@mapNotNull null
        val y = p[1].toFloatOrNull()?.coerceIn(0f, 1f) ?: return@mapNotNull null
        x to y
    }.sortedBy { it.first }
}

internal fun appendAutomationPoint(json: String, nx: Float, ny: Float): String {
    val list = parseAutomationPoints(json).filter { abs(it.first - nx) > 0.03f }.toMutableList()
    list.add(nx to ny)
    return list.sortedBy { it.first }.joinToString(";") { (x, y) -> "${"%.3f".format(x)}:${"%.3f".format(y)}" }
}
