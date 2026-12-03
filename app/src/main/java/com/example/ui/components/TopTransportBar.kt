package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import android.content.pm.ApplicationInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import kotlinx.coroutines.flow.StateFlow
import com.example.ui.theme.LiquidGlassColors
import com.example.ui.theme.LocalStudioBackdrop
import com.example.ui.theme.LocalStudioUiPrefs
import com.example.ui.theme.LocalStudioUiPrefsStore
import com.example.ui.theme.MonoReadoutLarge
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassOverlay
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.appleBouncyCombinedClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassFloatingWindow
import com.example.ui.theme.studioLiquidGlass
import com.example.ui.theme.tick
import com.example.viewmodel.ControlBarConfig
import com.example.viewmodel.ControlBarDisplayMode
import com.example.viewmodel.CountInLength
import com.example.viewmodel.MetronomeBehavior
import java.util.Locale
import kotlin.math.floor
import kotlin.math.round

data class TopTransportState(
    val projectName: String,
    val bpm: Double,
    val timeSigNumerator: Int,
    val timeSigDenominator: Int,
    val keySignatureLabel: String,
    val isPlaying: Boolean,
    val isRecording: Boolean,
    val isLoopEnabled: Boolean,
    val isMetronomeEnabled: Boolean,
    val isCountInEnabled: Boolean,
    val countInBeatRemaining: Int,
    val controlBarConfig: ControlBarConfig,
    val lastMidiActivityMs: Long,
    val activeTrackCount: Int,
    val pluginCount: Int = com.example.plugins.AuraPluginRegistry.allDescriptors.size,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val isReplaceRecordingMode: Boolean = false,
    val hasFlashback: Boolean = false,
    val countInLength: CountInLength = CountInLength.BAR_1,
    val metronomeBehavior: MetronomeBehavior = MetronomeBehavior.SIMPLE,
    val cpuLoadPercent: Int = 5,
    val masteringEnabled: Boolean = false,
    val quickHelpEnabled: Boolean = false,
    val liquidGlassEnabled: Boolean = true,
    val learnMidiActive: Boolean = false
)

data class TopTransportCallbacks(
    val onOpenProjects: () -> Unit,
    val onOpenPlugins: () -> Unit,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    val onReturnToZero: () -> Unit,
    val onStop: () -> Unit,
    val onTogglePlayPause: () -> Unit,
    val onPlayFromLastStart: () -> Unit,
    val onToggleRecord: () -> Unit,
    val onToggleLoop: () -> Unit,
    val onToggleCountIn: () -> Unit,
    val onToggleMetronome: () -> Unit,
    val onDragBpm: (Double) -> Unit,
    val onOpenBpmDialog: () -> Unit,
    val onOpenSignaturesDialog: () -> Unit,
    val onOpenTuner: () -> Unit,
    val onOpenMidiSettings: () -> Unit,
    val onOpenCustomizeControlBar: () -> Unit,
    val onExportWav: () -> Unit,
    val onToggleReplaceMode: () -> Unit = {},
    val onTriggerFlashback: () -> Unit = {},
    val onSetCountInLength: (CountInLength) -> Unit = {},
    val onSetMetronomeBehavior: (MetronomeBehavior) -> Unit = {},
    val onCopyPlayheadPosition: () -> Unit = {},
    val onPastePlayheadPosition: () -> Unit = {},
    val onOpenRecordingSettings: () -> Unit = {},
    val onOpenMasteringAssistant: () -> Unit = {},
    val onToggleQuickHelp: () -> Unit = {},
    val onOpenLearnMidi: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenExport: () -> Unit = {}
)

/**
 * Floating Apple iOS 26 / Logic Pro Liquid Glass Top Control Bar:
 * - Floats over the live workspace inside Layer 2 (`studioLiquidGlass` with `Kyant0/Backdrop`)
 * - All buttons use Apple Squish & Pop (`appleBouncyClick` / `appleBouncyCombinedClick`)
 * - Popover menus (More, UI Scale, Count-In, Metronome, LCD) render as floating Layer 2 glass overlays
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopTransportBar(
    state: TopTransportState,
    playheadBeatProvider: () -> Double,
    callbacks: TopTransportCallbacks,
    modifier: Modifier = Modifier,
    cpuLoadFlow: StateFlow<Int>? = null,
    dspTelemetryReader: ((IntArray, FloatArray) -> Unit)? = null,
    cpuProfilerReader: (() -> com.example.audio.CpuProfilerSnapshot)? = null
) {
    var showMoreMenu by remember { mutableStateOf(false) }
    var showCountInMenu by remember { mutableStateOf(false) }
    var showMetronomeMenu by remember { mutableStateOf(false) }
    var showLcdMenu by remember { mutableStateOf(false) }
    var showCpuProfiler by remember { mutableStateOf(false) }
    val curBpm by rememberUpdatedState(state.bpm)
    val curDragBpm by rememberUpdatedState(callbacks.onDragBpm)
    val midiHot = (System.currentTimeMillis() - state.lastMidiActivityMs) < 900L
    val liquidGlassEnabled = state.liquidGlassEnabled
    val controlBarConfig = state.controlBarConfig
    val barShape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .studioLiquidGlass(
                shape = barShape,
                tintColor = LiquidGlassColors.GlassRefractionTint,
                accentRim = when {
                    state.isRecording || state.countInBeatRemaining > 0 -> StudioRecordCrimson
                    state.isPlaying -> StudioPlayGreen
                    else -> StudioCyan
                },
                accentIntensity = if (state.isRecording || state.isPlaying) 0.36f else 0.18f,
                blurRadius = 10.dp,
                refractionHeight = 14.dp,
                refractionAmount = 26.dp,
                chromaticAberration = true,
                enabled = liquidGlassEnabled
            )
    ) {
        CompositionLocalProvider(LocalStudioBackdrop provides null) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
        // Project Button (Translucent Glass Capsule)
        Row(
            modifier = Modifier
                .height(42.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = false, accent = StudioCyan, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioCyan, onClick = callbacks.onOpenProjects)
                .padding(horizontal = 12.dp)
                .testTag("projects_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(Icons.Default.FolderOpen, contentDescription = stringResource(R.string.action_projects), tint = StudioCyan, modifier = Modifier.size(18.dp))
            Column {
                Text("AURADAW", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 1.2.sp), color = StudioCyanBright)
                Text(state.projectName, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Undo (Touch-and-hold triggers Redo) + optional separate Redo
        if (controlBarConfig.showUndo) {
            Row(
                modifier = Modifier
                    .height(42.dp)
                    .liquidGlassCapsule(active = false, accent = StudioCyan, shape = CircleShape, enabled = liquidGlassEnabled)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .appleBouncyCombinedClick(
                            enabled = state.canUndo || state.canRedo,
                            onClick = { if (state.canUndo) callbacks.onUndo() },
                            onLongClick = { if (state.canRedo) callbacks.onRedo() }
                        )
                        .testTag("undo_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Отменить действие",
                        tint = if (state.canUndo) StudioTextPrimary else StudioTextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (controlBarConfig.showSeparateRedo) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(Color.White.copy(alpha = 0.14f))
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .appleBouncyClick(enabled = state.canRedo, onClick = callbacks.onRedo)
                            .testTag("redo_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Вернуть действие",
                            tint = if (state.canRedo) StudioTextPrimary else StudioTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Logic Pro Transport Cluster (RTZ, Stop, Play w/ double-tap Last Start, Record, Cycle)
        Row(
            modifier = Modifier
                .height(42.dp)
                .liquidGlassCapsule(active = false, accent = StudioCyan, shape = CircleShape, enabled = liquidGlassEnabled)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ControlBarIconBtn(Icons.Default.SkipPrevious, stringResource(R.string.transport_rtz), false, StudioCyan, callbacks.onReturnToZero, "transport_rtz")
            ControlBarIconBtn(Icons.Default.Stop, stringResource(R.string.transport_stop), false, StudioTextPrimary, callbacks.onStop, "transport_stop")
            // Play button with Double-Tap -> Play from Last Start Position
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (state.isPlaying) StudioPlayGreen.copy(alpha = 0.28f) else Color.Transparent)
                    .border(if (state.isPlaying) 1.dp else 0.dp, if (state.isPlaying) StudioPlayGreen else Color.Transparent, CircleShape)
                    .appleBouncyCombinedClick(
                        glowColor = StudioPlayGreen,
                        onClick = callbacks.onTogglePlayPause,
                        onDoubleClick = callbacks.onPlayFromLastStart
                    )
                    .testTag("transport_play"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(if (state.isPlaying) R.string.transport_pause else R.string.transport_play),
                    tint = if (state.isPlaying) StudioPlayGreen else StudioTextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            // Record button (Long-press = Flashback Capture)
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (state.isRecording || state.countInBeatRemaining > 0) StudioRecordCrimson.copy(alpha = 0.30f) else Color.Transparent)
                    .border(
                        width = if (state.isRecording || state.countInBeatRemaining > 0) 1.dp else 0.dp,
                        color = if (state.isRecording || state.countInBeatRemaining > 0) StudioRecordCrimson else Color.Transparent,
                        shape = CircleShape
                    )
                    .appleBouncyCombinedClick(
                        glowColor = StudioRecordCrimson,
                        onClick = callbacks.onToggleRecord,
                        onLongClick = callbacks.onTriggerFlashback
                    )
                    .testTag("transport_record"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FiberManualRecord,
                    contentDescription = stringResource(R.string.transport_record),
                    tint = if (state.isRecording || state.countInBeatRemaining > 0) StudioRecordCrimson else StudioTextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
            // Cycle / Loop button
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (state.isLoopEnabled) StudioLoopIndigo.copy(alpha = 0.28f) else Color.Transparent)
                    .border(
                        width = if (state.isLoopEnabled) 1.2.dp else 0.dp,
                        color = if (state.isLoopEnabled) StudioLoopIndigo else Color.Transparent,
                        shape = CircleShape
                    )
                    .appleBouncyClick(glowColor = StudioLoopIndigo, onClick = callbacks.onToggleLoop)
                    .testTag("transport_loop"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Loop,
                    contentDescription = stringResource(R.string.transport_loop),
                    tint = if (state.isLoopEnabled) StudioLoopIndigo else StudioTextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Centered Recessed Optical Glass LCD Display (translucent tint so background refracts through!)
        val lcdAccent = if (state.countInBeatRemaining > 0) StudioRecordCrimson else StudioCyan
        Row(
            modifier = Modifier
                .height(42.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x66080E18),
                            Color(0x88050911)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.30f),
                            lcdAccent.copy(alpha = 0.48f),
                            Color.White.copy(alpha = 0.14f)
                        )
                    ),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.countInBeatRemaining > 0) {
                Text(
                    text = "COUNT ${state.countInBeatRemaining}",
                    style = MonoReadoutLarge.copy(fontWeight = FontWeight.Bold),
                    color = StudioRecordCrimson
                )
            } else {
                LcdPlayheadReadout(
                    playheadBeatProvider = playheadBeatProvider,
                    timeSigNumerator = state.timeSigNumerator,
                    bpm = state.bpm,
                    displayMode = controlBarConfig.displayMode,
                    onLongClick = { showLcdMenu = true }
                )
            }

            Box(Modifier.width(1.dp).fillMaxHeight(0.58f).background(Color.White.copy(alpha = 0.18f)))

            // BPM with Vertical Drag + Tap for Numeric Input Dialog
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .appleBouncyClick(glowColor = StudioCyan, onClick = callbacks.onOpenBpmDialog)
                    .pointerInput(Unit) {
                        var startBpm = 120.0
                        var accumY = 0f
                        detectVerticalDragGestures(
                            onDragStart = { startBpm = curBpm; accumY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                accumY -= dragAmount
                                val next = round((startBpm + accumY / 8.0) * 2.0) / 2.0
                                curDragBpm(next.coerceIn(40.0, 240.0))
                            }
                        )
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("bpm_button"),
                horizontalAlignment = Alignment.End
            ) {
                Text(String.format(Locale.US, "%.1f", state.bpm), style = MonoReadoutLarge, color = StudioTextPrimary)
                Text("BPM", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
            }

            Box(Modifier.width(1.dp).fillMaxHeight(0.58f).background(Color.White.copy(alpha = 0.18f)))

            // Time & Key Signature Trigger
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .appleBouncyClick(glowColor = StudioCyanBright, onClick = callbacks.onOpenSignaturesDialog)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("signatures_button"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("${state.timeSigNumerator}/${state.timeSigDenominator}", style = MonoReadoutSmall.copy(fontWeight = FontWeight.Bold), color = StudioTextPrimary)
                Text(state.keySignatureLabel, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyanBright)
            }

            if (controlBarConfig.showMidiActivity) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .appleBouncyClick(onClick = callbacks.onOpenMidiSettings)
                        .padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (midiHot) StudioPlayGreen else StudioTextMuted.copy(alpha = 0.5f))
                    )
                    Text("MIDI", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
                }
            }
        }

        // Count-In (1234) Button with Long-press glass duration menu
        if (controlBarConfig.showCountIn) {
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(active = state.isCountInEnabled, accent = StudioAapPurple, shape = CircleShape, enabled = liquidGlassEnabled)
                    .appleBouncyCombinedClick(
                        glowColor = StudioAapPurple,
                        onClick = callbacks.onToggleCountIn,
                        onLongClick = { showCountInMenu = true }
                    )
                    .padding(horizontal = 10.dp)
                    .testTag("transport_count_in"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.countInLength == CountInLength.BARS_2) "2x1234" else "1234",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = if (state.isCountInEnabled) Color.White else StudioTextSecondary
                )
            }
        }

        // Metronome with Long-press glass behavior menu
        if (controlBarConfig.showMetronome) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(active = state.isMetronomeEnabled, accent = StudioAapPurple, shape = CircleShape, enabled = liquidGlassEnabled)
                    .appleBouncyCombinedClick(
                        glowColor = StudioAapPurple,
                        onClick = callbacks.onToggleMetronome,
                        onLongClick = { showMetronomeMenu = true }
                    )
                    .testTag("transport_metronome"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Timer,
                    contentDescription = stringResource(R.string.transport_metronome),
                    tint = if (state.isMetronomeEnabled) Color.White else StudioTextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Replace Mode
        if (controlBarConfig.showReplaceMode) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(active = state.isReplaceRecordingMode, accent = StudioRecordCrimson, shape = CircleShape, enabled = liquidGlassEnabled)
                    .appleBouncyClick(glowColor = StudioRecordCrimson, onClick = callbacks.onToggleReplaceMode)
                    .testTag("transport_replace_mode"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FindReplace,
                    contentDescription = "Режим замены записи",
                    tint = if (state.isReplaceRecordingMode) Color.White else StudioTextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Flashback Capture
        if (controlBarConfig.showFlashbackCapture) {
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(active = state.hasFlashback, accent = StudioCyan, shape = CircleShape, enabled = liquidGlassEnabled)
                    .appleBouncyClick(glowColor = StudioCyan, onClick = callbacks.onTriggerFlashback)
                    .padding(horizontal = 9.dp)
                    .testTag("transport_flashback_capture"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = "Flashback Capture",
                        tint = if (state.hasFlashback) Color.White else StudioTextMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        "CAP",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (state.hasFlashback) Color.White else StudioTextMuted
                    )
                }
            }
        }

        // Chromatic Tuner
        if (controlBarConfig.showTuner) {
            ControlBarIconBtn(Icons.Default.GraphicEq, "Тюнер", false, StudioCyan, callbacks.onOpenTuner, "transport_tuner", bordered = true, liquidGlassEnabled = liquidGlassEnabled)
        }

        // Live DSP Telemetry Badge (tap to open detailed per-track & per-FX CPU Profiler!)
        if (controlBarConfig.showCpuDisplay) {
            CpuTelemetryBadge(
                cpuLoadFlow = cpuLoadFlow,
                dspTelemetryReader = dspTelemetryReader,
                fallbackCpu = state.cpuLoadPercent,
                liquidGlassEnabled = liquidGlassEnabled,
                onClick = if (cpuProfilerReader != null) ({ showCpuProfiler = !showCpuProfiler }) else null
            )
        }

        // Mastering Assistant Pill
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = state.masteringEnabled, accent = StudioAapPurple, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioAapPurple, onClick = callbacks.onOpenMasteringAssistant)
                .padding(horizontal = 10.dp)
                .testTag("transport_mastering_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = "Mastering Assistant",
                tint = if (state.masteringEnabled) Color.White else StudioCyanBright,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (state.masteringEnabled) "Master ON" else "Master",
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = if (state.masteringEnabled) Color.White else StudioTextPrimary
            )
        }

        // Learn MIDI Hardware Controller Pill
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = state.learnMidiActive, accent = StudioRecordCrimson, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioRecordCrimson, onClick = callbacks.onOpenLearnMidi)
                .padding(horizontal = 10.dp)
                .testTag("transport_learn_midi_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Learn MIDI",
                tint = if (state.learnMidiActive) Color.White else StudioCyanBright,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (state.learnMidiActive) "LEARN●" else "Learn",
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = if (state.learnMidiActive) Color.White else StudioTextPrimary
            )
        }

        // Plugin Library Pill
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = false, accent = StudioAapPurple, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioAapPurple, onClick = callbacks.onOpenPlugins)
                .padding(horizontal = 10.dp)
                .testTag("plugin_library_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(Icons.Default.Extension, contentDescription = stringResource(R.string.workspace_plugins), tint = StudioAapPurple, modifier = Modifier.size(16.dp))
            Text("Плагины (${state.pluginCount})", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextPrimary)
        }

        // Export & Share Button
        if (controlBarConfig.showExport) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .liquidGlassCapsule(active = false, accent = StudioPlayGreen, shape = CircleShape, enabled = liquidGlassEnabled)
                    .appleBouncyClick(glowColor = StudioPlayGreen, onClick = callbacks.onOpenExport)
                    .testTag("transport_export_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.IosShare,
                    contentDescription = "Экспорт и Share",
                    tint = StudioPlayGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // UI Scale Quick Switcher (75% / 85% / 100%)
        UiScalePillButton(liquidGlassEnabled = liquidGlassEnabled)

        // Unified Settings Button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = false, accent = StudioCyan, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioCyan, onClick = callbacks.onOpenSettings)
                .testTag("transport_settings_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "Настройки приложения и проекта",
                tint = StudioTextPrimary,
                modifier = Modifier.size(18.dp)
            )
        }

        // Quick Help (?) Toggle
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .liquidGlassCapsule(active = state.quickHelpEnabled, accent = StudioCyanBright, shape = CircleShape, enabled = liquidGlassEnabled)
                .appleBouncyClick(glowColor = StudioCyanBright, onClick = callbacks.onToggleQuickHelp)
                .testTag("transport_help"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = "Быстрые подсказки",
                tint = if (state.quickHelpEnabled) Color.White else StudioTextPrimary,
                modifier = Modifier.size(19.dp)
            )
        }

        // More Menu (...) -> Floating Liquid Glass Overlay
        ControlBarIconBtn(Icons.Default.MoreHoriz, "Ещё", showMoreMenu, StudioCyan, { showMoreMenu = true }, "transport_more", bordered = true, liquidGlassEnabled = liquidGlassEnabled)
            }
        }
    }

    // === LAYER 2 FLOATING LIQUID GLASS POPOVERS (refract live workspace beneath!) ===
    if (showLcdMenu) {
        GlassActionMenuPopover(
            id = "top_lcd_menu",
            title = "Позиция Playhead",
            accent = StudioCyan,
            items = listOf(
                GlassMenuEntry("Копировать позицию Playhead") { callbacks.onCopyPlayheadPosition() },
                GlassMenuEntry("Вставить позицию Playhead") { callbacks.onPastePlayheadPosition() }
            ),
            onDismiss = { showLcdMenu = false }
        )
    }

    if (showCountInMenu) {
        GlassActionMenuPopover(
            id = "top_countin_menu",
            title = "Отсчёт перед записью",
            accent = StudioAapPurple,
            items = CountInLength.entries.map { len ->
                GlassMenuEntry(
                    label = len.label,
                    selected = state.countInLength == len,
                    onClick = { callbacks.onSetCountInLength(len) }
                )
            },
            onDismiss = { showCountInMenu = false }
        )
    }

    if (showMetronomeMenu) {
        GlassActionMenuPopover(
            id = "top_metronome_menu",
            title = "Режим метронома",
            accent = StudioAapPurple,
            items = MetronomeBehavior.entries.map { b ->
                GlassMenuEntry(
                    label = b.label,
                    selected = state.metronomeBehavior == b,
                    onClick = { callbacks.onSetMetronomeBehavior(b) }
                )
            },
            onDismiss = { showMetronomeMenu = false }
        )
    }

    if (showMoreMenu) {
        GlassActionMenuPopover(
            id = "top_more_menu",
            title = "Студия и инструменты",
            accent = StudioCyan,
            items = listOf(
                GlassMenuEntry("Настройки приложения и проекта…") { callbacks.onOpenSettings() },
                GlassMenuEntry("Экспорт и Share (WAV / M4A / MIDI / Stems)…") { callbacks.onOpenExport() },
                GlassMenuEntry("Learn MIDI (контроллеры)…") { callbacks.onOpenLearnMidi() },
                GlassMenuEntry("Mastering Assistant…", dividerBefore = true) { callbacks.onOpenMasteringAssistant() },
                GlassMenuEntry("Настроить Control Bar…") { callbacks.onOpenCustomizeControlBar() },
                GlassMenuEntry("Настройки записи…") { callbacks.onOpenRecordingSettings() },
                GlassMenuEntry("MIDI-устройства и аудио…") { callbacks.onOpenMidiSettings() },
                GlassMenuEntry("Размер и тональность…") { callbacks.onOpenSignaturesDialog() },
                GlassMenuEntry("Хроматический тюнер") { callbacks.onOpenTuner() },
                GlassMenuEntry("Быстрый экспорт микса в WAV", dividerBefore = true) { callbacks.onExportWav() }
            ),
            onDismiss = { showMoreMenu = false }
        )
    }

    if (showCpuProfiler && cpuProfilerReader != null) {
        CpuProfilerOverlay(
            reader = cpuProfilerReader,
            onDismiss = { showCpuProfiler = false }
        )
    }
}

private data class GlassMenuEntry(
    val label: String,
    val selected: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun GlassActionMenuPopover(
    id: String,
    title: String,
    accent: Color,
    items: List<GlassMenuEntry>,
    onDismiss: () -> Unit
) {
    StudioGlassOverlay(
        id = id,
        scrimAlpha = 0.28f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(min = 260.dp, max = 360.dp)
                .liquidGlassFloatingWindow(cornerRadius = 24.dp, accentRim = accent)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = StudioTextPrimary
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items.forEach { entry ->
                    if (entry.dividerBefore) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 3.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (entry.selected) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.05f))
                            .border(
                                width = if (entry.selected) 1.dp else 0.5.dp,
                                color = if (entry.selected) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .appleBouncyClick(glowColor = accent) {
                                onDismiss()
                                entry.onClick()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (entry.selected) Color.White else StudioTextPrimary
                        )
                        if (entry.selected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UiScalePillButton(liquidGlassEnabled: Boolean) {
    var showScaleMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val uiPrefs = LocalStudioUiPrefs.current
    val prefsStore = LocalStudioUiPrefsStore.current
    val scalePct = (uiPrefs.uiScale * 100f).toInt()

    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .liquidGlassCapsule(
                active = scalePct != 100,
                accent = StudioCyan,
                shape = CircleShape,
                enabled = liquidGlassEnabled
            )
            .appleBouncyCombinedClick(
                glowColor = StudioCyan,
                onClick = { prefsStore.cycleUiScale() },
                onLongClick = { showScaleMenu = true }
            )
            .padding(horizontal = 10.dp)
            .testTag("transport_ui_scale_button"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "$scalePct%",
            style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = if (scalePct != 100) Color.White else StudioTextPrimary
        )
    }

    if (showScaleMenu) {
        GlassActionMenuPopover(
            id = "top_ui_scale_menu",
            title = "Масштаб интерфейса",
            accent = StudioCyan,
            items = listOf(
                0.75f to "75% · Компактный",
                0.85f to "85% · Студийный",
                1.0f to "100% · Стандарт"
            ).map { (sc, lbl) ->
                GlassMenuEntry(
                    label = lbl,
                    selected = uiPrefs.uiScale == sc,
                    onClick = {
                        haptic.tick()
                        prefsStore.setUiScale(sc)
                    }
                )
            },
            onDismiss = { showScaleMenu = false }
        )
    }
}

@Composable
private fun ControlBarIconBtn(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String,
    bordered: Boolean = false,
    liquidGlassEnabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .then(
                if (bordered) {
                    Modifier.liquidGlassCapsule(active = isActive, accent = activeColor, shape = CircleShape, enabled = liquidGlassEnabled)
                } else {
                    Modifier
                        .background(if (isActive) activeColor.copy(alpha = 0.28f) else Color.Transparent)
                        .border(if (isActive) 1.dp else 0.dp, if (isActive) activeColor else Color.Transparent, CircleShape)
                }
            )
            .appleBouncyClick(glowColor = activeColor, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isActive) Color.White else StudioTextPrimary,
            modifier = Modifier.size(19.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LcdPlayheadReadout(
    playheadBeatProvider: () -> Double,
    timeSigNumerator: Int,
    bpm: Double,
    displayMode: ControlBarDisplayMode,
    onLongClick: () -> Unit
) {
    val beat = playheadBeatProvider()
    Column(
        horizontalAlignment = Alignment.Start,
        modifier = Modifier
            .appleBouncyCombinedClick(
                pressedScale = 0.96f,
                onClick = {},
                onLongClick = onLongClick
            )
            .testTag("transport_lcd_position")
    ) {
        when (displayMode) {
            ControlBarDisplayMode.BEATS -> {
                Text(formatBarsBeatsTicks(beat, timeSigNumerator), style = MonoReadoutLarge, color = StudioCyanBright)
            }
            ControlBarDisplayMode.TIME -> {
                Text(formatElapsedTime(beat, bpm), style = MonoReadoutLarge, color = StudioCyanBright)
            }
            ControlBarDisplayMode.BEATS_AND_TIME -> {
                Text(formatBarsBeatsTicks(beat, timeSigNumerator), style = MonoReadoutLarge, color = StudioCyanBright)
                Text(formatElapsedTime(beat, bpm), style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextSecondary)
            }
        }
    }
}

fun formatBarsBeatsTicks(beatPos: Double, beatsPerBar: Int): String {
    val safe = beatPos.coerceAtLeast(0.0)
    val totalBeats = floor(safe).toInt()
    val bar = (totalBeats / beatsPerBar) + 1
    val beat = (totalBeats % beatsPerBar) + 1
    val sub = (((safe - totalBeats) * 16.0).toInt()).coerceIn(0, 15)
    return String.format(Locale.US, "%02d:%02d:%02d", bar, beat, sub)
}

fun formatElapsedTime(beatPos: Double, bpm: Double): String {
    val seconds = (beatPos.coerceAtLeast(0.0) * 60.0 / bpm.coerceAtLeast(40.0))
    val mins = (seconds / 60).toInt()
    val secs = (seconds % 60).toInt()
    val tenths = ((seconds - floor(seconds)) * 10).toInt()
    return String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
}

@Composable
private fun CpuTelemetryBadge(
    cpuLoadFlow: StateFlow<Int>?,
    dspTelemetryReader: ((IntArray, FloatArray) -> Unit)?,
    fallbackCpu: Int,
    liquidGlassEnabled: Boolean,
    onClick: (() -> Unit)? = null
) {
    val liveCpuFlow = if (dspTelemetryReader == null && cpuLoadFlow != null) {
        cpuLoadFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackCpu
    }
    var cpuPct by remember { mutableIntStateOf(liveCpuFlow) }
    var xrunCount by remember { mutableIntStateOf(0) }
    var activeVoices by remember { mutableIntStateOf(0) }
    var preLimPeak by remember { mutableFloatStateOf(0f) }

    val latestReader by rememberUpdatedState(dspTelemetryReader)
    LaunchedEffect(dspTelemetryReader != null) {
        val reader = latestReader ?: return@LaunchedEffect
        val intScratch = IntArray(4)
        val peakScratch = FloatArray(1)
        while (true) {
            reader(intScratch, peakScratch)
            cpuPct = intScratch[0].coerceIn(0, 199)
            xrunCount = intScratch[1].coerceAtLeast(0)
            activeVoices = intScratch[2].coerceAtLeast(0)
            preLimPeak = peakScratch[0].coerceIn(0f, 9.99f)
            kotlinx.coroutines.delay(250L)
        }
    }

    val shownCpu = if (dspTelemetryReader != null) cpuPct else liveCpuFlow.coerceIn(0, 199)
    val isOverload = preLimPeak > 1.0f
    val isHot = preLimPeak > 0.85f
    val cpuColor = when {
        shownCpu >= 80 -> StudioRecordCrimson
        shownCpu >= 60 -> Color(0xFFF59E0B)
        else -> StudioPlayGreen
    }
    val xrunColor = if (xrunCount > 0) StudioRecordCrimson else StudioTextSecondary
    val peakColor = when {
        isOverload -> Color.White
        isHot -> Color(0xFFF59E0B)
        else -> StudioCyanBright
    }
    val badgeAccent = when {
        isOverload || xrunCount > 0 || shownCpu >= 80 -> StudioRecordCrimson
        else -> StudioCyan
    }

    Column(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (isOverload) {
                    Modifier
                        .background(StudioRecordCrimson.copy(alpha = 0.34f))
                        .border(1.dp, StudioRecordCrimson, RoundedCornerShape(14.dp))
                } else {
                    Modifier.liquidGlassCapsule(
                        active = false,
                        accent = badgeAccent,
                        shape = RoundedCornerShape(14.dp),
                        enabled = liquidGlassEnabled
                    )
                }
            )
            .then(
                if (onClick != null) Modifier.appleBouncyClick(glowColor = badgeAccent, onClick = onClick) else Modifier
            )
            .padding(horizontal = 8.dp)
            .testTag("dsp_telemetry_badge"),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CPU $shownCpu%",
                style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                color = cpuColor
            )
            Text(
                text = "XR $xrunCount",
                style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = if (xrunCount > 0) FontWeight.Bold else FontWeight.Medium),
                color = xrunColor
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = String.format(Locale.US, "PK %.2f", preLimPeak),
                style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = if (isOverload) FontWeight.Bold else FontWeight.Medium),
                color = peakColor
            )
            Text(
                text = "V$activeVoices",
                style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                color = StudioTextSecondary
            )
        }
    }
}

@Composable
private fun CpuProfilerOverlay(
    reader: () -> com.example.audio.CpuProfilerSnapshot,
    onDismiss: () -> Unit
) {
    var snap by remember { mutableStateOf(reader()) }
    val latestReader by rememberUpdatedState(reader)
    LaunchedEffect(Unit) {
        while (true) {
            snap = latestReader()
            kotlinx.coroutines.delay(350L)
        }
    }

    val totalColor = when {
        snap.totalCpuPercent >= 80 -> StudioRecordCrimson
        snap.totalCpuPercent >= 55 -> Color(0xFFF59E0B)
        else -> StudioPlayGreen
    }

    StudioGlassOverlay(
        id = "dsp_cpu_profiler_overlay",
        scrimAlpha = 0.30f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .padding(18.dp)
                .widthIn(min = 320.dp, max = 440.dp)
                .liquidGlassFloatingWindow(cornerRadius = 22.dp, accentRim = totalColor)
                .padding(14.dp)
                .testTag("dsp_cpu_profiler_popup"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "DSP CPU Profiler",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = StudioTextPrimary
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Блок: %.1f / %.1f мс · CPU %d%% · V%d",
                            snap.blockRenderMs,
                            snap.blockBudgetMs,
                            snap.totalCpuPercent,
                            snap.totalVoices
                        ),
                        style = MonoReadoutSmall.copy(fontSize = 10.sp),
                        color = totalColor
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(30.dp).testTag("cpu_profiler_close_btn")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
            }

            // Hardware / Engine & Build status pills
            val appCtx = LocalContext.current
            val isDebuggableFlag = remember(appCtx) {
                (appCtx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            }
            val isReleaseBuild = remember {
                BuildConfig.BUILD_TYPE.equals("release", ignoreCase = true)
            }
            val buildBadgeLabel = when {
                isReleaseBuild -> "РЕЛИЗ · RELEASE"
                !isDebuggableFlag -> "ДЕБАГ · NO-DBG (OPT)"
                else -> "ДЕБАГ · DEBUGGABLE"
            }
            val buildBadgeColor = when {
                isReleaseBuild -> StudioPlayGreen
                !isDebuggableFlag -> StudioCyanBright
                else -> Color(0xFFF59E0B)
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProfilerStatusChip(
                    label = buildBadgeLabel,
                    accent = buildBadgeColor
                )
                ProfilerStatusChip(
                    label = if (snap.adpfActive) "ADPF ON" else "ADPF OFF",
                    accent = if (snap.adpfActive) StudioPlayGreen else StudioTextMuted
                )
                ProfilerStatusChip(
                    label = if (snap.multiCoreActive) "MULTI-CORE ON" else "1-CORE",
                    accent = if (snap.multiCoreActive) StudioCyanBright else StudioTextSecondary
                )
                ProfilerStatusChip(
                    label = "${snap.bufferFrames} · ${if (snap.isFloatPcm) "Float32" else "PCM16"}",
                    accent = StudioAapPurple
                )
                ProfilerStatusChip(
                    label = "XR ${snap.xrunCount}",
                    accent = if (snap.xrunCount > 0) StudioRecordCrimson else StudioPlayGreen
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                snap.tracks.forEach { tr ->
                    val trColor = when {
                        tr.isMuted -> StudioTextMuted
                        tr.totalTrackCpuPercent >= 35f -> StudioRecordCrimson
                        tr.totalTrackCpuPercent >= 18f -> Color(0xFFF59E0B)
                        else -> StudioCyanBright
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = if (tr.isMuted) 0.025f else 0.055f))
                            .border(0.5.dp, trColor.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = tr.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (tr.isMuted) StudioTextMuted else StudioTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tr.instrumentName,
                                    fontSize = 9.5.sp,
                                    color = StudioTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = when {
                                        tr.isMuted -> "MUTE"
                                        tr.isFrozen -> "❄ FROZEN"
                                        else -> "V${tr.activeVoices}"
                                    },
                                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = when {
                                        tr.isMuted -> StudioTextMuted
                                        tr.isFrozen -> StudioCyanBright
                                        else -> StudioTextSecondary
                                    }
                                )
                                Text(
                                    text = if (tr.isMuted) "0.0%" else String.format(Locale.US, "%.1f%%", tr.totalTrackCpuPercent),
                                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = trColor
                                )
                            }
                        }

                        // Compact CPU load bar
                        val fillFraction = (tr.totalTrackCpuPercent / 60f).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            if (fillFraction > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fillFraction)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(trColor)
                                )
                            }
                        }

                        if (!tr.isMuted && tr.effects.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 1.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "↳ Synth (${tr.instrumentName})",
                                    fontSize = 9.5.sp,
                                    color = StudioTextSecondary
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f%%", tr.instrumentCpuPercent),
                                    style = MonoReadoutSmall.copy(fontSize = 9.5.sp),
                                    color = StudioTextSecondary
                                )
                            }
                        }

                        tr.effects.forEach { fx ->
                            val fxColor = when {
                                tr.isMuted || fx.isIdleBypassed -> StudioTextMuted
                                fx.cpuPercent >= 18f -> StudioRecordCrimson
                                fx.cpuPercent >= 8f -> Color(0xFFF59E0B)
                                else -> StudioPlayGreen
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "↳ ${fx.name}",
                                    fontSize = 9.5.sp,
                                    color = if (tr.isMuted || fx.isIdleBypassed) StudioTextMuted else StudioTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        tr.isMuted -> "MUTE"
                                        fx.isIdleBypassed -> "IDLE 0%"
                                        else -> String.format(Locale.US, "%.1f%%", fx.cpuPercent)
                                    },
                                    style = MonoReadoutSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = fxColor
                                )
                            }
                        }
                    }
                }

                // Aux Buses & Master Bus summary
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Aux-шины (Sends & Bus FX)", fontSize = 10.5.sp, color = StudioTextSecondary)
                    Text(
                        text = String.format(Locale.US, "%.1f%%", snap.auxBusesCpuPercent),
                        style = MonoReadoutSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = StudioCyanBright
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Мастер-шина (FX + Limiter)", fontSize = 10.5.sp, color = StudioTextSecondary)
                    Text(
                        text = String.format(Locale.US, "%.1f%%", snap.masterBusCpuPercent),
                        style = MonoReadoutSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = StudioAapPurple
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfilerStatusChip(label: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .border(0.8.dp, accent.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
            color = accent
        )
    }
}



