package com.example.ui.components

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.NotePitchCurve
import com.example.audio.PianoRollSketchEngine
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleDefinition
import com.example.audio.SketchBrushMode
import com.example.audio.SketchHarmonyLayer
import com.example.audio.SketchedNoteDraft
import com.example.data.MidiNoteEntity
import com.example.plugins.effects.vocal.VocalPitchAnalyzer
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassBar
import com.example.ui.theme.liquidGlassCapsule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

internal val SketchNeonAccent = Color(0xFFFF4FD8)
internal val BendNeonAccent = Color(0xFF00F0FF)

/**
 * Compact sub-mode strip shown ONLY when `✏️ Рисовать` (Cymatics SKETCH) is active.
 */
@Composable
internal fun SketchModeSubBar(
    brushMode: SketchBrushMode,
    harmonyLayer: SketchHarmonyLayer,
    scaleLabel: String,
    onSelectBrushMode: (SketchBrushMode) -> Unit,
    onSelectHarmonyLayer: (SketchHarmonyLayer) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(StudioPanel.copy(alpha = 0.94f))
            .border(0.5.dp, SketchNeonAccent.copy(alpha = 0.35f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "SKETCH",
            style = MonoReadoutSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold),
            color = SketchNeonAccent
        )

        SketchBrushMode.entries.forEach { mode ->
            val selected = mode == brushMode
            val accent = if (mode == SketchBrushMode.SLIDE_LINE) BendNeonAccent else SketchNeonAccent
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .liquidGlassCapsule(active = selected, accent = accent, shape = RoundedCornerShape(8.dp))
                    .appleBouncyClick(glowColor = accent) { onSelectBrushMode(mode) }
                    .padding(horizontal = 9.dp)
                    .testTag("sketch_mode_${mode.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.label,
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (selected) StudioTextPrimary else StudioTextSecondary
                )
            }
        }

        if (brushMode == SketchBrushMode.MELODY) {
            Box(Modifier.width(1.dp).height(16.dp).background(StudioBorder))
            Text(
                text = "Слой:",
                style = MonoReadoutSmall.copy(fontSize = 9.5.sp),
                color = StudioTextMuted
            )
            SketchHarmonyLayer.entries.forEach { layer ->
                val selected = layer == harmonyLayer
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .liquidGlassCapsule(active = selected, accent = StudioAapPurple, shape = RoundedCornerShape(8.dp))
                        .appleBouncyClick(glowColor = StudioAapPurple) { onSelectHarmonyLayer(layer) }
                        .padding(horizontal = 8.dp)
                        .testTag("sketch_layer_${layer.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = layer.label,
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = if (selected) StudioTextPrimary else StudioTextSecondary
                    )
                }
            }
        }

        Box(Modifier.width(1.dp).height(16.dp).background(StudioBorder))
        Text(
            text = if (brushMode == SketchBrushMode.SLIDE_LINE) {
                "1 палец — слайд MPE · 2 пальца — зум/скролл"
            } else {
                "Лад: $scaleLabel · рисуй 1 пальцем"
            },
            style = MonoReadoutSmall.copy(fontSize = 9.5.sp),
            color = StudioTextMuted
        )
    }
}

/**
 * Compact MPE Bend Preset, Snap, Curvature & Vibrato strip shown when `〰️ Бенд` mode is active.
 */
@Composable
internal fun BendPresetAndVibratoBar(
    selectedNote: MidiNoteEntity?,
    snapSemitones: Boolean,
    selectedSegmentIdx: Int,
    onToggleSnap: () -> Unit,
    onApplyCurve: (NotePitchCurve?) -> Unit
) {
    val curve = remember(selectedNote?.id, selectedNote?.pitchCurveJson) {
        NotePitchCurve.fromJson(selectedNote?.pitchCurveJson) ?: NotePitchCurve.flat()
    }
    val hasVibrato = curve.vibratoDepthSt > 0.01f
    var showVibratoSliders by remember(selectedNote?.id) { mutableStateOf(hasVibrato) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioPanel.copy(alpha = 0.96f))
            .border(0.5.dp, BendNeonAccent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (selectedNote != null) "${pitchToLabel(selectedNote.pitch, false)} MPE" else "БЕНД MPE",
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold),
                color = BendNeonAccent
            )

            // Semitone / Microtonal snap toggle
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .liquidGlassCapsule(active = snapSemitones, accent = StudioPlayGreen, shape = RoundedCornerShape(8.dp))
                    .appleBouncyClick(glowColor = StudioPlayGreen, onClick = onToggleSnap)
                    .padding(horizontal = 8.dp)
                    .testTag("bend_snap_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (snapSemitones) "Snap: Полутон" else "Микротон",
                    style = MonoReadoutSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    color = if (snapSemitones) StudioPlayGreen else StudioTextSecondary
                )
            }

            if (selectedNote == null) {
                Text(
                    text = "Нажми на ноту на сетке, затем тапни по линии чтобы добавить точку бенда",
                    style = MonoReadoutSmall.copy(fontSize = 9.5.sp),
                    color = StudioTextMuted
                )
            } else {
                Box(Modifier.width(1.dp).height(16.dp).background(StudioBorder))

                BendPresetChip("↗ 808 +12", StudioSoloAmber, "bend_preset_808") {
                    onApplyCurve(NotePitchCurve.preset808SlideUp12())
                }
                BendPresetChip("↘ Drop -12", SketchNeonAccent, "bend_preset_drop") {
                    onApplyCurve(NotePitchCurve.presetBassDrop12())
                }
                BendPresetChip("⤴ Scoop", StudioCyan, "bend_preset_scoop") {
                    onApplyCurve(NotePitchCurve.presetNoirScoop())
                }
                BendPresetChip(
                    label = if (hasVibrato) "〰️ Вибрато ✓" else "〰️ Вибрато",
                    accent = StudioAapPurple,
                    testTag = "bend_preset_vibrato",
                    active = hasVibrato
                ) {
                    if (!hasVibrato) {
                        val withVib = curve.copy(vibratoRateHz = 5.6f, vibratoDepthSt = 0.45f, vibratoDelaySec = 0.22f)
                        onApplyCurve(withVib)
                        showVibratoSliders = true
                    } else {
                        showVibratoSliders = !showVibratoSliders
                    }
                }
                BendPresetChip("🧹 Сброс", StudioMuteRed, "bend_preset_reset") {
                    showVibratoSliders = false
                    onApplyCurve(null)
                }
            }
        }

        // Compact curvature + vibrato mini-sliders row when note selected and vibrato/segment active
        if (selectedNote != null && (showVibratoSliders || curve.points.size >= 2)) {
            val segIdx = selectedSegmentIdx.coerceIn(0, (curve.points.size - 2).coerceAtLeast(0))
            val curSegCurve = curve.points.getOrNull(segIdx)?.curve ?: 0f

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (showVibratoSliders) 44.dp else 32.dp)
                    .background(StudioObsidian.copy(alpha = 0.72f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Segment Bezier curvature mini-slider
                CompactMiniSlider(
                    label = "Изгиб",
                    value = curSegCurve,
                    valueRange = -1f..1f,
                    readout = String.format(Locale.US, "%+.0f%%", curSegCurve * 100f),
                    accent = BendNeonAccent,
                    onValueChange = { v ->
                        onApplyCurve(curve.withUpdatedSegmentCurve(segIdx, v))
                    }
                )

                if (showVibratoSliders) {
                    Box(Modifier.width(1.dp).height(18.dp).background(StudioBorder))
                    CompactMiniSlider(
                        label = "Rate",
                        value = curve.vibratoRateHz,
                        valueRange = 1.5f..12f,
                        readout = String.format(Locale.US, "%.1f Hz", curve.vibratoRateHz),
                        accent = StudioAapPurple,
                        onValueChange = { r ->
                            onApplyCurve(curve.copy(vibratoRateHz = r))
                        }
                    )
                    CompactMiniSlider(
                        label = "Depth",
                        value = curve.vibratoDepthSt,
                        valueRange = 0f..2.5f,
                        readout = String.format(Locale.US, "%.2f st", curve.vibratoDepthSt),
                        accent = SketchNeonAccent,
                        onValueChange = { d ->
                            val next = curve.copy(vibratoDepthSt = d)
                            onApplyCurve(if (next.isFlat) null else next)
                        }
                    )
                    CompactMiniSlider(
                        label = "Delay",
                        value = curve.vibratoDelaySec,
                        valueRange = 0f..1.2f,
                        readout = String.format(Locale.US, "%.2f с", curve.vibratoDelaySec),
                        accent = StudioCyan,
                        onValueChange = { dl ->
                            onApplyCurve(curve.copy(vibratoDelaySec = dl))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BendPresetChip(
    label: String,
    accent: Color,
    testTag: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .liquidGlassCapsule(active = active, accent = accent, shape = RoundedCornerShape(8.dp))
            .appleBouncyClick(glowColor = accent, onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
            color = if (active) Color.White else accent
        )
    }
}

@Composable
private fun CompactMiniSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    readout: String,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = StudioTextSecondary
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.width(86.dp).height(24.dp),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = StudioBorder
            )
        )
        Text(
            text = readout,
            style = MonoReadoutSmall.copy(fontSize = 9.sp),
            color = accent
        )
    }
}

/**
 * Compact Hum-to-MIDI (`🎙️ Напеть`) live recording & YIN-pitch-to-MPE-MIDI conversion dialog.
 * Captures up to 8 seconds of mono 44.1 kHz mic audio, runs [VocalPitchAnalyzer.analyzeSync]
 * off the main thread, and converts detected vocal notes + glides into MPE MIDI notes.
 */
@SuppressLint("MissingPermission")
@Composable
internal fun HumToMidiRecorderDialog(
    bpm: Double,
    scaleRoot: Int,
    activeScale: ScaleDefinition,
    scaleLockEnabled: Boolean,
    gridStepBeats: Double,
    insertStartBeat: Double,
    maxClipBeats: Double,
    onDismiss: () -> Unit,
    onCommitNotes: (List<SketchedNoteDraft>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val stopRequested = remember { AtomicBoolean(false) }

    var phase by remember { mutableStateOf("recording") } // "recording", "analyzing", "error"
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var levelRms by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose { stopRequested.set(true) }
    }

    LaunchedEffect(Unit) {
        val sampleRate = 44100
        val maxSeconds = 8f
        val maxSamples = (sampleRate * maxSeconds).toInt()
        val captured = FloatArray(maxSamples)
        var totalRead = 0

        val recordErr = withContext(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@withContext "Микрофон недоступен на этом устройстве."
            val bufSize = (minBuf * 2).coerceAtLeast(4096)
            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            } catch (se: SecurityException) {
                return@withContext "Нет разрешения на доступ к микрофону."
            } catch (t: Throwable) {
                return@withContext "Не удалось запустить запись: ${t.localizedMessage ?: "ошибка"}"
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@withContext "Не удалось инициализировать микрофон."
            }

            try {
                recorder.startRecording()
                val shortBuf = ShortArray(1024)
                while (isActive && !stopRequested.get() && totalRead < maxSamples) {
                    val read = recorder.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        val toCopy = read.coerceAtMost(maxSamples - totalRead)
                        for (i in 0 until toCopy) {
                            val s = shortBuf[i] / 32768f
                            captured[totalRead + i] = s
                            sumSq += (s * s).toDouble()
                        }
                        totalRead += toCopy
                        val rms = sqrt(sumSq / toCopy.coerceAtLeast(1)).toFloat()
                        levelRms = (rms * 4.5f).coerceIn(0f, 1f)
                        elapsedSec = totalRead / sampleRate.toFloat()
                    }
                }
            } catch (t: Throwable) {
                return@withContext "Ошибка записи: ${t.localizedMessage ?: "неизвестно"}"
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
            null
        }

        if (recordErr != null) {
            errorMsg = recordErr
            phase = "error"
            return@LaunchedEffect
        }

        if (totalRead < 4410) {
            errorMsg = "Запись слишком короткая — напойте мелодию хотя бы 0.5 секунды."
            phase = "error"
            return@LaunchedEffect
        }

        phase = "analyzing"
        val drafts = withContext(Dispatchers.Default) {
            val trimmed = captured.copyOf(totalRead)
            val analysis = VocalPitchAnalyzer.analyzeSync(trimmed, trimmed, sampleRate)
            PianoRollSketchEngine.convertVocalBlobsToMidiNotes(
                result = analysis,
                bpm = bpm,
                scaleRoot = scaleRoot,
                scale = activeScale,
                scaleLockEnabled = scaleLockEnabled,
                gridStepBeats = gridStepBeats,
                insertStartBeat = insertStartBeat,
                maxClipBeats = maxClipBeats
            )
        }

        if (drafts.isEmpty()) {
            errorMsg = "Ноты не распознаны — попробуйте напеть громче и ближе к микрофону."
            phase = "error"
        } else {
            onCommitNotes(drafts)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(StudioGraphite.copy(alpha = 0.96f))
            .border(1.2.dp, SketchNeonAccent.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("hum_to_midi_overlay")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (phase == "recording") StudioMuteRed.copy(alpha = 0.25f) else StudioCyan.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (phase == "recording") Icons.Default.Mic else Icons.Default.GraphicEq,
                            contentDescription = "Напеть в MIDI",
                            tint = if (phase == "recording") StudioMuteRed else StudioCyanBright,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column {
                        Text(
                            text = when (phase) {
                                "recording" -> "Напойте мелодию (до 8 сек)…"
                                "analyzing" -> "Распознавание высоты и MPE-бендов…"
                                else -> "Напеть в MIDI"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Лад: ${ScaleCatalog.rootName(scaleRoot)} ${activeScale.shortLabel} · ${bpm.toInt()} BPM",
                            style = MonoReadoutSmall.copy(fontSize = 9.5.sp),
                            color = StudioTextSecondary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .liquidGlassCapsule(shape = CircleShape)
                        .appleBouncyClick {
                            stopRequested.set(true)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Отмена", tint = StudioTextSecondary, modifier = Modifier.size(15.dp))
                }
            }

            if (phase == "recording") {
                // Live neon input level bar + timer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(StudioObsidian)
                    ) {
                        val fillW = (size.width * levelRms).coerceIn(4f, size.width)
                        drawRoundRect(
                            brush = Brush.horizontalGradient(listOf(StudioCyan, SketchNeonAccent, StudioSoloAmber)),
                            topLeft = Offset.Zero,
                            size = Size(fillW, size.height),
                            cornerRadius = CornerRadius(7.dp.toPx())
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f / 8.0 с", elapsedSec),
                        style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .liquidGlassCapsule(active = true, accent = StudioPlayGreen, shape = RoundedCornerShape(10.dp))
                            .appleBouncyClick(glowColor = StudioPlayGreen) {
                                stopRequested.set(true)
                            }
                            .padding(horizontal = 14.dp)
                            .testTag("hum_to_midi_stop_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Стоп и вставить ноты", tint = StudioPlayGreen, modifier = Modifier.size(16.dp))
                        Text("Готово → в MIDI", style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (phase == "error") {
                Text(
                    text = errorMsg ?: "Не удалось распознать мелодию.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioSoloAmber
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .liquidGlassCapsule(active = true, accent = StudioCyan, shape = RoundedCornerShape(10.dp))
                            .appleBouncyClick { onDismiss() }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Закрыть", style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
                    }
                }
            }
        }
    }
}
