package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.audio.ExportBitDepth
import com.example.audio.ExportCompletedResult
import com.example.audio.ExportFileFormat
import com.example.audio.ExportNormalizeMode
import com.example.audio.ExportRequestConfig
import androidx.compose.foundation.shape.CircleShape
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioRecordCrimson
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.liquidGlassFloatingWindow
import com.example.viewmodel.ExportStatus

/**
 * Full Logic Pro for iPad Export & Share Dialog (Guide pp. 409-416) styled with Liquid Glass.
 * Supports WAV (16/24/32f), AIFF, M4A (AAC 64-320 kbps), Standard MIDI (.mid), Stems (.zip),
 * Cycle/Custom Range, Processing Details, Song Info Metadata, and Android System Share Sheet.
 */
@Composable
fun ExportOptionsDialog(
    projectName: String,
    cycleStartBar: Int,
    cycleEndBar: Int,
    projectEndBars: Int,
    masteringEnabled: Boolean,
    exportStatus: ExportStatus,
    lastCompletedExport: ExportCompletedResult?,
    liquidGlassEnabled: Boolean,
    onStartExport: (ExportRequestConfig) -> Unit,
    onShareExport: (ExportCompletedResult) -> Unit,
    onDismiss: () -> Unit
) {
    var config by remember(projectName) {
        mutableStateOf(
            ExportRequestConfig(
                fileName = projectName.ifBlank { "AuraDAW_Mix" },
                startBar = cycleStartBar.coerceAtLeast(1),
                endBar = cycleEndBar.coerceAtLeast(cycleStartBar + 1),
                includeMasteringAssistant = masteringEnabled,
                songTitle = projectName
            )
        )
    }
    var showMetadata by remember { mutableStateOf(false) }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 620.dp,
        enabled = liquidGlassEnabled,
        modifier = Modifier
            .fillMaxWidth(0.88f)
            .testTag("export_options_dialog")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Экспорт проекта", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                    Text("WAV · MP3 · M4A (AAC) · MIDI · Стемы (ZIP)", fontSize = 11.sp, color = StudioCyanBright)
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(active = false, shape = CircleShape, enabled = liquidGlassEnabled)
                        .appleBouncyClick(onClick = onDismiss)
                        .testTag("export_close_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Format selector (Apple iOS 26 Liquid Sliding Pill)
                Text("Формат файла", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioTextSecondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    LiquidSlidingPillRow(
                        selectedIndex = ExportFileFormat.entries.indexOf(config.format),
                        itemCount = ExportFileFormat.entries.size,
                        accentColor = StudioCyan,
                        pillHeight = 32.dp,
                        itemSpacing = 4.dp
                    ) { registerTab ->
                        ExportFileFormat.entries.forEachIndexed { idx, fmt ->
                            val active = config.format == fmt
                            Box(
                                modifier = registerTab(idx)
                                    .clip(CircleShape)
                                    .appleBouncyClick { config = config.copy(format = fmt) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("export_fmt_${fmt.name}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(fmt.label, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = Color.White)
                            }
                        }
                    }
                }

                // File name
                OutlinedTextField(
                    value = config.fileName,
                    onValueChange = { config = config.copy(fileName = it) },
                    label = { Text("Имя файла") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Format-specific quality controls
                when (config.format) {
                    ExportFileFormat.WAV, ExportFileFormat.STEMS_ZIP -> {
                        Text("Разрядность PCM", fontSize = 12.sp, color = StudioTextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExportBitDepth.entries.forEach { bd ->
                                ExportChip(bd.label, config.bitDepth == bd) { config = config.copy(bitDepth = bd) }
                            }
                        }
                    }
                    ExportFileFormat.MP3 -> {
                        Text("Битрейт MP3", fontSize = 12.sp, color = StudioTextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(128, 192, 256, 320).forEach { br ->
                                ExportChip("$br кбит/с", config.mp3BitRateKbps == br) { config = config.copy(mp3BitRateKbps = br) }
                            }
                        }
                    }
                    ExportFileFormat.M4A_AAC -> {
                        Text("Битрейт AAC", fontSize = 12.sp, color = StudioTextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(128, 192, 256, 320).forEach { br ->
                                ExportChip("$br кбит/с", config.aacBitRateKbps == br) { config = config.copy(aacBitRateKbps = br) }
                            }
                        }
                    }
                    ExportFileFormat.MIDI -> {
                        ExportSwitchRow(
                            "Только выбранные MIDI-дорожки",
                            config.selectedTracksOnly
                        ) { config = config.copy(selectedTracksOnly = it) }
                    }
                }

                if (config.format == ExportFileFormat.STEMS_ZIP) {
                    ExportSwitchRow(
                        "Экспортировать только выделенные дорожки",
                        config.selectedTracksOnly
                    ) { config = config.copy(selectedTracksOnly = it) }
                }

                // Range & Processing Details for Audio / Stems
                if (config.format != ExportFileFormat.MIDI) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassCard(cornerRadius = 12.dp)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Диапазон и параметры обработки", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright)
                        ExportSwitchRow("Весь проект целиком (1..$projectEndBars такт)", config.entireProjectLength) {
                            config = config.copy(entireProjectLength = it)
                        }
                        if (!config.entireProjectLength) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Такты:", fontSize = 11.sp, color = StudioTextSecondary)
                                ExportStepper("Начало", config.startBar, 1, projectEndBars) { s ->
                                    config = config.copy(startBar = s, endBar = maxOf(config.endBar, s + 1))
                                }
                                ExportStepper("Конец", config.endBar, config.startBar + 1, projectEndBars + 4) { e ->
                                    config = config.copy(endBar = e)
                                }
                            }
                        }

                        ExportSwitchRow("Включить аудио-хвост (+1.5 с)", config.includeAudioTail) {
                            config = config.copy(includeAudioTail = it)
                        }
                        ExportSwitchRow("Включить мастеринг-ассистент", config.includeMasteringAssistant) {
                            config = config.copy(includeMasteringAssistant = it)
                        }
                        ExportSwitchRow("Включить эффекты мастера (Master FX)", config.includeMasterFx) {
                            config = config.copy(includeMasterFx = it)
                        }
                        ExportSwitchRow("Автоматизация громкости и панорамы", config.includeVolumePanAutomation) {
                            config = config.copy(includeVolumePanAutomation = it)
                        }
                        ExportSwitchRow("Повторный проход цикла (прогрев реверба/дилея)", config.bounceSecondCyclePass) {
                            config = config.copy(bounceSecondCyclePass = it)
                        }

                        Text("Нормализация", fontSize = 11.sp, color = StudioTextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            ExportNormalizeMode.entries.forEach { nm ->
                                ExportChip(nm.label, config.normalizeMode == nm) { config = config.copy(normalizeMode = nm) }
                            }
                        }
                    }

                    // Collapsible Song Metadata (Title, Artist, Composer, ISRC)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassCard(cornerRadius = 12.dp)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showMetadata = !showMetadata },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Метаданные трека (теги / ISRC)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioTextPrimary)
                            Text(if (showMetadata) "Свернуть ▴" else "Раскрыть ▾", fontSize = 11.sp, color = StudioCyanBright)
                        }
                        if (showMetadata) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = config.songTitle,
                                    onValueChange = { config = config.copy(songTitle = it) },
                                    label = { Text("Название") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = config.songArtist,
                                    onValueChange = { config = config.copy(songArtist = it) },
                                    label = { Text("Исполнитель") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = config.songComposer,
                                    onValueChange = { config = config.copy(songComposer = it) },
                                    label = { Text("Композитор") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = config.songIsrc,
                                    onValueChange = { config = config.copy(songIsrc = it) },
                                    label = { Text("ISRC код") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Live Export Status & Share Card
                when (exportStatus) {
                    is ExportStatus.Rendering -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Рендеринг микса… ${(exportStatus.progress * 100).toInt()}%",
                                style = MonoReadoutSmall,
                                color = StudioCyanBright
                            )
                            LinearProgressIndicator(
                                progress = { exportStatus.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                color = StudioCyanBright
                            )
                        }
                    }
                    is ExportStatus.Success -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassCard(cornerRadius = 12.dp, accent = StudioPlayGreen, highlighted = true)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Экспорт завершён!", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = StudioPlayGreen)
                                Text(exportStatus.savedPath, fontSize = 11.sp, color = StudioTextSecondary)
                            }
                            if (lastCompletedExport != null) {
                                Button(
                                    onClick = { onShareExport(lastCompletedExport) },
                                    colors = ButtonDefaults.buttonColors(containerColor = StudioPlayGreen),
                                    modifier = Modifier.testTag("export_share_btn")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.Black)
                                    Spacer(Modifier.width(5.dp))
                                    Text("Поделиться…", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                }
                            }
                        }
                    }
                    is ExportStatus.Error -> {
                        Text("Ошибка: ${exportStatus.message}", fontSize = 12.sp, color = StudioRecordCrimson)
                    }
                    ExportStatus.Idle -> Unit
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { onStartExport(config) },
                    enabled = exportStatus !is ExportStatus.Rendering,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                    modifier = Modifier.testTag("export_start_btn")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(17.dp), tint = Color.Black)
                    Spacer(Modifier.width(6.dp))
                    Text("Экспортировать ${config.format.label}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                }
            }
        }
    }
}

@Composable
private fun ExportChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .liquidGlassCapsule(active = selected, accent = StudioAapPurple, shape = RoundedCornerShape(10.dp))
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = Color.White)
    }
}

@Composable
private fun ExportSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = StudioTextPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = StudioCyan)
        )
    }
}

@Composable
private fun ExportStepper(label: String, value: Int, minVal: Int, maxVal: Int, onChange: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .liquidGlassCapsule(active = false, shape = RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text("$label:", fontSize = 10.sp, color = StudioTextSecondary)
        Text("−", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright, modifier = Modifier.appleBouncyClick { onChange((value - 1).coerceAtLeast(minVal)) }.padding(horizontal = 4.dp))
        Text("$value", style = MonoReadoutSmall, color = Color.White)
        Text("+", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright, modifier = Modifier.appleBouncyClick { onChange((value + 1).coerceAtMost(maxVal)) }.padding(horizontal = 4.dp))
    }
}
