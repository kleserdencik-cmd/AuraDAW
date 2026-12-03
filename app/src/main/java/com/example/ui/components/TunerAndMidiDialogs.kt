package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.audio.AudioTunerEngine
import com.example.audio.TunerReading
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.ProjectEntity
import com.example.data.TrackWithDetails
import com.example.midi.ExternalMidiDeviceInfo
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutLarge
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.trackColorForIndex
import com.example.viewmodel.ControlBarConfig
import com.example.viewmodel.ControlBarDisplayMode
import java.util.Locale

/**
 * Logic Pro Chromatic Audio Tuner Dialog (Guide p. 50).
 * Requests RECORD_AUDIO at runtime cleanly and displays cents deflection bar (red flat/sharp -> blue in-tune).
 */
@Composable
fun ChromaticTunerDialog(
    tunerEngine: AudioTunerEngine,
    reading: TunerReading,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPermission = granted
        if (granted) tunerEngine.startListening()
    }

    DisposableEffect(hasMicPermission) {
        if (hasMicPermission) tunerEngine.startListening()
        onDispose { tunerEngine.stop() }
    }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = if (reading.isInTune && reading.hasSignal) StudioCyan else StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 440.dp,
        modifier = Modifier.testTag("tuner_dialog")
    ) {
        Column(modifier = Modifier.width(420.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = StudioCyan)
                    Text("Хроматический тюнер", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                }
                Box(
                    modifier = Modifier.size(32.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
            }

                if (!hasMicPermission) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioPanel)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Для анализа высоты звука нужен доступ к микрофону.", style = MaterialTheme.typography.bodyMedium, color = StudioTextPrimary)
                        Button(
                            onClick = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
                        ) {
                            Text("Разрешить микрофон", color = StudioObsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    // Logic Pro Blue/Red Tuner Display
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(StudioLcdBg)
                            .border(1.dp, if (reading.isInTune) StudioCyan else StudioBorder, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val accent = when {
                            !reading.hasSignal -> StudioTextMuted
                            reading.isInTune -> StudioCyanBright
                            else -> StudioDangerRed
                        }
                        Text(
                            text = if (reading.hasSignal) "${reading.noteName}${reading.octave}" else "—",
                            style = MonoReadoutLarge.copy(fontSize = 44.sp, fontWeight = FontWeight.Bold),
                            color = accent
                        )
                        Text(
                            text = if (reading.hasSignal) {
                                String.format(Locale.US, "%.1f Hz · %+.0f cents", reading.frequencyHz, reading.centsOffset)
                            } else {
                                reading.errorMessage ?: "Сыграйте ноту или спойте в микрофон…"
                            },
                            style = MonoReadoutSmall,
                            color = StudioTextSecondary
                        )

                        // Cents deflection scale (-50 .. 0 .. +50)
                        Canvas(modifier = Modifier.fillMaxWidth().height(34.dp)) {
                            val cy = size.height / 2f
                            val cx = size.width / 2f
                            for (t in -10..10) {
                                val x = cx + (t / 10f) * (size.width * 0.44f)
                                val h = if (t == 0) 22.dp.toPx() else if (t % 5 == 0) 14.dp.toPx() else 8.dp.toPx()
                                drawLine(
                                    color = if (t == 0) StudioCyan else StudioBorder,
                                    start = Offset(x, cy - h / 2f),
                                    end = Offset(x, cy + h / 2f),
                                    strokeWidth = if (t == 0) 2.5.dp.toPx() else 1.dp.toPx()
                                )
                            }
                            if (reading.hasSignal) {
                                val norm = (reading.centsOffset / 50f).coerceIn(-1f, 1f)
                                val needleX = cx + norm * (size.width * 0.44f)
                                drawLine(
                                    color = if (reading.isInTune) StudioCyanBright else StudioDangerRed,
                                    start = Offset(needleX, 2.dp.toPx()),
                                    end = Offset(needleX, size.height - 2.dp.toPx()),
                                    strokeWidth = 4.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }
                }

                // Reference Pitch A4 + Reference Tone
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { tunerEngine.setReferenceA4(reading.referenceA4Hz - 1f) }) { Text("−") }
                        Text("A4 = ${reading.referenceA4Hz.toInt()} Hz", style = MonoReadoutSmall, color = StudioTextPrimary)
                        OutlinedButton(onClick = { tunerEngine.setReferenceA4(reading.referenceA4Hz + 1f) }) { Text("+") }
                    }
                    Button(
                        onClick = { tunerEngine.toggleReferenceTone() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (reading.isPlayingReferenceTone) StudioLoopIndigo else StudioPanelHigh
                        )
                    ) {
                        Text(
                            text = if (reading.isPlayingReferenceTone) "Стоп тон A4" else "Эталон A4",
                            color = if (reading.isPlayingReferenceTone) StudioObsidian else StudioTextPrimary
                        )
                    }
                }
        }
    }
}

/**
 * External & Virtual MIDI + Audio Settings Dialog (Guide pp. 66-68).
 */
@Composable
fun MidiSettingsDialog(
    devices: List<ExternalMidiDeviceInfo>,
    virtualMidiIn: Boolean,
    virtualMidiOut: Boolean,
    sampleRate: Int,
    lastMidiSummary: String,
    onToggleVirtualIn: () -> Unit,
    onToggleVirtualOut: () -> Unit,
    onRefreshDevices: () -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 460.dp,
        modifier = Modifier.testTag("midi_settings_dialog")
    ) {
        Column(modifier = Modifier.width(440.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Usb, contentDescription = null, tint = StudioCyan)
                    Text("MIDI-устройства и аудио", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier.size(32.dp).liquidGlassCapsule(active = false, accent = StudioCyan, shape = CircleShape).appleBouncyClick(onClick = onRefreshDevices),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить", tint = StudioCyan, modifier = Modifier.size(16.dp))
                    }
                    Box(
                        modifier = Modifier.size(32.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }

                // Connected Hardware / Virtual MIDI Devices
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(StudioPanel)
                        .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Подключённые MIDI-контроллеры (${devices.size})", style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                    if (devices.isEmpty()) {
                        Text(
                            "Внешние USB или Bluetooth MIDI-клавиатуры не найдены. Подключите контроллер — AuraDAW подхватит его автоматически.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    } else {
                        devices.forEach { dev ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioObsidian).padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dev.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                                    Text("${dev.typeLabel} · ${dev.manufacturer}", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (dev.isConnected) StudioPlayGreen else StudioTextMuted)
                                )
                            }
                        }
                    }
                    Text("Последнее событие MIDI: $lastMidiSummary", style = MonoReadoutSmall, color = StudioCyanBright)
                }

                SettingSwitchRow("Виртуальный MIDI-вход (Virtual In)", virtualMidiIn, onToggleVirtualIn)
                SettingSwitchRow("Виртуальный MIDI-выход (Virtual Out)", virtualMidiOut, onToggleVirtualOut)

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioObsidian).padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Аудио-движок", style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary)
                    Text("${sampleRate / 1000.0} кГц · 512 сэмплов · малая задержка", style = MonoReadoutSmall, color = StudioTextPrimary)
                }
        }
    }
}

/**
 * Customize Control Bar Dialog (Guide pp. 32, 39-40).
 */
@Composable
fun CustomizeControlBarDialog(
    config: ControlBarConfig,
    onUpdate: ((ControlBarConfig) -> ControlBarConfig) -> Unit,
    onDismiss: () -> Unit
) {
    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 440.dp,
        modifier = Modifier.testTag("customize_control_bar_dialog")
    ) {
        Column(
            modifier = Modifier.width(420.dp).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Настройка Control Bar", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Box(
                    modifier = Modifier.size(32.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Text("Формат LCD-дисплея", style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary)
            LiquidSlidingPillRow(
                selectedIndex = ControlBarDisplayMode.entries.indexOf(config.displayMode),
                itemCount = ControlBarDisplayMode.entries.size,
                accentColor = StudioCyan,
                pillHeight = 32.dp,
                itemSpacing = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) { registerTab ->
                ControlBarDisplayMode.entries.forEachIndexed { idx, mode ->
                    val active = config.displayMode == mode
                    Box(
                        modifier = registerTab(idx)
                            .weight(1f)
                            .clip(CircleShape)
                            .appleBouncyClick { onUpdate { it.copy(displayMode = mode) } }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) StudioTextPrimary else StudioTextSecondary
                        )
                    }
                }
            }
            SettingSwitchRow("Кнопка Undo (удержание = Redo)", config.showUndo) { onUpdate { it.copy(showUndo = !it.showUndo) } }
            SettingSwitchRow("Отдельная кнопка Redo", config.showSeparateRedo) { onUpdate { it.copy(showSeparateRedo = !it.showSeparateRedo) } }
            SettingSwitchRow("Отсчёт перед записью (1234)", config.showCountIn) { onUpdate { it.copy(showCountIn = !it.showCountIn) } }
            SettingSwitchRow("Метроном", config.showMetronome) { onUpdate { it.copy(showMetronome = !it.showMetronome) } }
            SettingSwitchRow("Тюнер", config.showTuner) { onUpdate { it.copy(showTuner = !it.showTuner) } }
            SettingSwitchRow("Индикатор активности MIDI", config.showMidiActivity) { onUpdate { it.copy(showMidiActivity = !it.showMidiActivity) } }
            SettingSwitchRow("Индикатор CPU / Памяти", config.showCpuDisplay) { onUpdate { it.copy(showCpuDisplay = !it.showCpuDisplay) } }
        }
    }
}

/**
 * Project Time Signature, Key Signature & Sample Rate Dialog (Guide pp. 34-38).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectSignaturesDialog(
    project: ProjectEntity,
    onSave: (Int, Int, Int, Boolean, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var num by remember(project.id, project.timeSigNumerator) { mutableIntStateOf(project.timeSigNumerator) }
    var den by remember(project.id, project.timeSigDenominator) { mutableIntStateOf(project.timeSigDenominator) }
    var keyRoot by remember(project.id, project.keyRoot) { mutableIntStateOf(project.keyRoot) }
    var keyMinor by remember(project.id, project.keyIsMinor) { mutableStateOf(project.keyIsMinor) }
    var sampleRate by remember(project.id, project.sampleRate) { mutableIntStateOf(project.sampleRate) }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 440.dp
    ) {
        Column(modifier = Modifier.width(420.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Размер, тональность и частота проекта", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Размер:", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                Box(
                    modifier = Modifier.size(34.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick { num = (num - 1).coerceAtLeast(2) },
                    contentAlignment = Alignment.Center
                ) { Text("−", style = MonoReadoutLarge, color = StudioTextPrimary) }
                Text("$num / $den", style = MonoReadoutLarge, color = StudioCyanBright)
                Box(
                    modifier = Modifier.size(34.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick { num = (num + 1).coerceAtMost(12) },
                    contentAlignment = Alignment.Center
                ) { Text("+", style = MonoReadoutLarge, color = StudioTextPrimary) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(4, 8).forEach { d ->
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(active = den == d, accent = StudioCyan, shape = RoundedCornerShape(8.dp))
                                .appleBouncyClick { den = d }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("/$d", style = MonoReadoutSmall, color = StudioTextPrimary) }
                    }
                }
            }

            Text("Тональность проекта", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MUSICAL_KEY_ROOTS.forEachIndexed { idx, label ->
                    val active = keyRoot == idx
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = active, accent = StudioCyan, shape = RoundedCornerShape(9.dp))
                            .appleBouncyClick { keyRoot = idx }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(label, style = MonoReadoutSmall, color = StudioTextPrimary) }
                }
            }
            LiquidSlidingPillRow(
                selectedIndex = if (keyMinor) 1 else 0,
                itemCount = 2,
                accentColor = StudioLoopIndigo,
                pillHeight = 34.dp,
                itemSpacing = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) { registerTab ->
                listOf(false to "Major (Мажор)", true to "Minor (Минор)").forEachIndexed { idx, (isMin, title) ->
                    val active = keyMinor == isMin
                    Box(
                        modifier = registerTab(idx)
                            .weight(1f)
                            .clip(CircleShape)
                            .appleBouncyClick { keyMinor = isMin }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = StudioTextPrimary) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Частота дискр.:", style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary)
                listOf(44100 to "44.1 kHz", 48000 to "48 kHz").forEach { (sr, label) ->
                    val active = sampleRate == sr
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(active = active, accent = StudioCyan, shape = RoundedCornerShape(9.dp))
                            .appleBouncyClick { sampleRate = sr }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(label, style = MonoReadoutSmall, color = StudioTextPrimary) }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onDismiss) { Text("Отмена") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onSave(num, den, keyRoot, keyMinor, sampleRate) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
                ) { Text("Сохранить", color = StudioObsidian, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/**
 * Search and Select Track Dialog (Guide p. 51).
 */
@Composable
fun TrackSearchDialog(
    tracks: List<TrackWithDetails>,
    onSelectTrack: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = tracks.filterIndexed { idx, tw ->
        query.isBlank() || tw.track.name.contains(query, ignoreCase = true) || "${idx + 1}".contains(query)
    }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 400.dp
    ) {
        Column(modifier = Modifier.width(380.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Поиск и выбор дорожки", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Имя или номер дорожки…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Column(modifier = Modifier.height(220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                filtered.forEachIndexed { idx, tw ->
                    val color = trackColorForIndex(tw.track.colorIndex)
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .liquidGlassCard(cornerRadius = 11.dp, accent = color)
                            .appleBouncyClick(pressedScale = 0.97f) { onSelectTrack(tw.track.id); onDismiss() }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
                        Text("#${tw.track.orderIndex + 1}", style = MonoReadoutSmall, color = StudioTextSecondary)
                        Text(tw.track.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, modifier = Modifier.weight(1f))
                        Text(tw.track.instrumentShortLabel, style = MonoReadoutSmall, color = color)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onDismiss) { Text("Закрыть") }
            }
        }
    }
}



@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .liquidGlassCard(cornerRadius = 11.dp, accent = StudioCyan, highlighted = checked)
            .appleBouncyClick(pressedScale = 0.97f, onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}
