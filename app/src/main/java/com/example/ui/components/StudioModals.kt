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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.DefaultRegionType
import com.example.data.MUSICAL_KEY_ROOTS
import com.example.data.ProjectEntity
import com.example.data.SessionPlayerStyle
import com.example.data.SessionPlayerType
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TrackColorPalette
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.viewmodel.ExportStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Logic Pro for iPad Projects Browser & New Project Chooser (Guide pp. 33-39):
 * - New Empty Project with customizable Settings (BPM, Time Sig, Key, Sample Rate)
 * - Demo Song creator, Rename, Duplicate, Delete, Get Info, and Audio Quick Look Preview!
 */
@Composable
fun MediaBayDialog(
    projects: List<ProjectEntity>,
    activeProjectId: Long?,
    quickLookProjectId: Long?,
    exportStatus: ExportStatus,
    onDismiss: () -> Unit,
    onSelectProject: (Long) -> Unit,
    onToggleQuickLook: (Long) -> Unit,
    onCreateEmpty: (String, Double, Int, Int, Int, Boolean, Int) -> Unit,
    onCreateDemo: () -> Unit,
    onRenameProject: (Long, String) -> Unit,
    onDuplicateProject: (Long) -> Unit,
    onDeleteProject: (Long) -> Unit,
    onExportWav: () -> Unit,
    onCreateLiveLoopsStarter: (String) -> Unit = {},
    onCreateStarterTemplate: (String) -> Unit = {}
) {
    var newName by remember { mutableStateOf("") }
    var showNewSettings by remember { mutableStateOf(false) }
    var newBpm by remember { mutableDoubleStateOf(120.0) }
    var newTimeNum by remember { mutableIntStateOf(4) }
    var newKeyRoot by remember { mutableIntStateOf(0) }
    var newKeyMinor by remember { mutableStateOf(false) }
    var newSampleRate by remember { mutableIntStateOf(44100) }

    var infoProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 680.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.mediabay_title), style = MaterialTheme.typography.headlineSmall, color = StudioTextPrimary)
                Box(
                    modifier = Modifier.size(34.dp).liquidGlassCapsule(active = false, shape = CircleShape).appleBouncyClick(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(18.dp)) }
            }

            // WAV Export Card
            Column(
                modifier = Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyan, highlighted = true).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, tint = StudioCyan)
                        Column {
                            Text("Экспорт стерео-микса (WAV)", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                            Text("Офлайн-рендеринг текущего проекта", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                        }
                    }
                    Button(
                        onClick = onExportWav,
                        enabled = exportStatus !is ExportStatus.Rendering,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCyan, contentColor = Color.Black),
                        modifier = Modifier.testTag("export_wav_button")
                    ) { Text(stringResource(R.string.mediabay_export_wav)) }
                }
                when (exportStatus) {
                    is ExportStatus.Rendering -> LinearProgressIndicator(progress = { exportStatus.progress }, modifier = Modifier.fillMaxWidth(), color = StudioCyan, trackColor = StudioObsidian)
                    is ExportStatus.Success -> Text("Готово: ${exportStatus.savedPath}", style = MonoReadoutSmall, color = StudioPlayGreen)
                    is ExportStatus.Error -> Text("Ошибка: ${exportStatus.message}", style = MaterialTheme.typography.bodySmall, color = StudioMuteRed)
                    ExportStatus.Idle -> Unit
                }
            }

            // New Project Creator + New Project Settings toggle + Live Loops Starter Grids (Guide p. 184)
            Column(
                modifier = Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 14.dp, accent = StudioCyan).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            placeholder = { Text("Название нового проекта…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { showNewSettings = !showNewSettings }) {
                            Text(if (showNewSettings) "Параметры ▲" else "Параметры ▾")
                        }
                        Button(
                            onClick = {
                                onCreateEmpty(newName.ifBlank { "Track ${projects.size + 1}" }, newBpm, newTimeNum, 4, newKeyRoot, newKeyMinor, newSampleRate)
                                newName = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioPlayGreen, contentColor = Color.Black),
                            modifier = Modifier.testTag("create_empty_project_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.mediabay_new_empty))
                        }
                        OutlinedButton(onClick = onCreateDemo) { Text(stringResource(R.string.mediabay_new_demo), color = StudioCyan) }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Loops Starter:", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextSecondary)
                        listOf("Deep House", "Trap & 808", "Chill Lo-Fi").forEach { tpl ->
                            OutlinedButton(
                                onClick = { onCreateLiveLoopsStarter(tpl) },
                                modifier = Modifier.height(30.dp).testTag("starter_grid_${tpl.lowercase().replace(" ", "_")}"),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text("▦ $tpl", fontSize = 11.sp, color = StudioLoopIndigo)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Шаблоны треков:", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextSecondary)
                        listOf(
                            "electronic" to "⚡ Electronic Beat 126",
                            "hiphop" to "🔥 Hip-Hop / Trap 140",
                            "lofi" to "☁ Lo-Fi Chill 84"
                        ).forEach { (id, label) ->
                            OutlinedButton(
                                onClick = { onCreateStarterTemplate(id) },
                                modifier = Modifier.height(30.dp).testTag("starter_template_$id"),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text(label, fontSize = 11.sp, color = StudioCyan)
                            }
                        }
                    }

                    if (showNewSettings) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("BPM: ${newBpm.toInt()}", style = MonoReadoutSmall, color = StudioCyan, modifier = Modifier.clickable { newBpm = if (newBpm >= 140) 90.0 else newBpm + 10.0 })
                            Text("Размер: $newTimeNum/4", style = MonoReadoutSmall, color = StudioTextPrimary, modifier = Modifier.clickable { newTimeNum = if (newTimeNum >= 6) 3 else newTimeNum + 1 })
                            Text("Тон.: ${MUSICAL_KEY_ROOTS[newKeyRoot]}${if (newKeyMinor) "m" else ""}", style = MonoReadoutSmall, color = StudioLoopIndigo, modifier = Modifier.clickable { newKeyRoot = (newKeyRoot + 1) % 12 })
                            Text(if (newKeyMinor) "Минор" else "Мажор", style = MonoReadoutSmall, color = StudioTextSecondary, modifier = Modifier.clickable { newKeyMinor = !newKeyMinor })
                            Text("${newSampleRate / 1000.0}kHz", style = MonoReadoutSmall, color = StudioTextSecondary, modifier = Modifier.clickable { newSampleRate = if (newSampleRate == 44100) 48000 else 44100 })
                        }
                    }
                }

                // Saved Local Projects with Quick Look Audio Preview, Rename, Info, Duplicate, Delete
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(projects, key = { it.id }) { proj ->
                        val isActive = proj.id == activeProjectId
                        val isPreviewing = proj.id == quickLookProjectId
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .liquidGlassCard(cornerRadius = 12.dp, accent = StudioCyan, highlighted = isActive)
                                .appleBouncyClick(pressedScale = 0.97f) { onSelectProject(proj.id) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                IconButton(
                                    onClick = { onToggleQuickLook(proj.id) },
                                    modifier = Modifier.size(34.dp).clip(CircleShape).background(if (isPreviewing) StudioPlayGreen.copy(alpha = 0.25f) else StudioObsidian)
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewing) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = "Quick Look превью",
                                        tint = if (isPreviewing) StudioPlayGreen else StudioCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(proj.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                                        if (isActive) Text("АКТИВЕН", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                                    }
                                    Text(
                                        "${proj.bpm.toInt()} BPM · ${proj.timeSigNumerator}/${proj.timeSigDenominator} · ${proj.keySignatureLabel} · ${proj.sampleRate / 1000.0}kHz",
                                        style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                        color = StudioTextSecondary
                                    )
                                }
                            }
                            Row {
                                IconButton(onClick = { infoProject = proj }) { Icon(Icons.Default.Info, contentDescription = "Свойства", tint = StudioCyan, modifier = Modifier.size(17.dp)) }
                                IconButton(onClick = { renameTarget = proj }) { Icon(Icons.Default.Edit, contentDescription = "Переименовать", tint = StudioTextSecondary, modifier = Modifier.size(17.dp)) }
                                IconButton(onClick = { onDuplicateProject(proj.id) }) { Icon(Icons.Default.ContentCopy, contentDescription = "Дублировать", tint = StudioTextSecondary, modifier = Modifier.size(17.dp)) }
                                IconButton(onClick = { onDeleteProject(proj.id) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить", tint = StudioMuteRed, modifier = Modifier.size(17.dp)) }
                            }
                        }
                    }
                }
        }
    }

    infoProject?.let { p ->
        val fmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
        StudioGlassAlertDialog(
            onDismissRequest = { infoProject = null },
            title = { Text("Свойства проекта: ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Темп: ${p.bpm} BPM", style = MonoReadoutSmall)
                    Text("Размер: ${p.timeSigNumerator}/${p.timeSigDenominator}", style = MonoReadoutSmall)
                    Text("Тональность: ${p.keySignatureLabel}", style = MonoReadoutSmall)
                    Text("Частота дискретизации: ${p.sampleRate} Hz", style = MonoReadoutSmall)
                    Text("Длина проекта: ${p.projectEndBars} тактов", style = MonoReadoutSmall)
                    Text("ID проекта: #${p.id}", style = MonoReadoutSmall)
                    Text("Изменён: ${fmt.format(Date(p.updatedAt))}", style = MonoReadoutSmall)
                }
            },
            confirmButton = { Button(onClick = { infoProject = null }) { Text("Закрыть") } }
        )
    }

    renameTarget?.let { p ->
        var draft by remember(p.id) { mutableStateOf(p.name) }
        StudioGlassAlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать проект") },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true) },
            confirmButton = { Button(onClick = { onRenameProject(p.id, draft); renameTarget = null }) { Text("Сохранить") } },
            dismissButton = { OutlinedButton(onClick = { renameTarget = null }) { Text("Отмена") } }
        )
    }
}

/**
 * Logic Pro for iPad New Tracks Dialog (Guide pp. 41-43):
 * Choose Track Type (MIDI / Pattern / Audio), DSP Instrument, Number of Tracks (1..8),
 * Color, and post-creation Open Browser / Open Play Surface options.
 */
@Composable
fun AddTrackDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, DefaultRegionType, Int, Int, Boolean, Boolean) -> Unit,
    onCreateSessionPlayer: (SessionPlayerType, SessionPlayerStyle, Boolean) -> Unit = { _, _, _ -> }
) {
    var name by remember { mutableStateOf("") }
    var selectedRegionType by remember { mutableStateOf(DefaultRegionType.MIDI) }
    var selectedPluginId by remember { mutableStateOf(AuraPluginIds.INIT_SYNTH) }
    var selectedColor by remember { mutableIntStateOf(0) }
    var trackCount by remember { mutableIntStateOf(1) }
    var openBrowser by remember { mutableStateOf(false) }
    var openPlaySurface by remember { mutableStateOf(false) }
    var spType by remember { mutableStateOf(SessionPlayerType.KEYBOARD) }
    var spStyle by remember { mutableStateOf(SessionPlayerStyle.KB_BLOCK_CHORDS) }
    var addDefaultChords by remember { mutableStateOf(true) }
    val selectedDesc = remember(selectedPluginId) { AuraPluginRegistry.getInstrumentDescriptor(selectedPluginId) }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 440.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Новые дорожки", style = MaterialTheme.typography.headlineSmall, color = StudioTextPrimary)

            // Track Type Cards (Apple iOS 26 Liquid Sliding Pill)
            LiquidSlidingPillRow(
                selectedIndex = DefaultRegionType.entries.indexOf(selectedRegionType),
                itemCount = DefaultRegionType.entries.size,
                accentColor = StudioCyan,
                pillHeight = 36.dp,
                itemSpacing = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) { registerTab ->
                DefaultRegionType.entries.forEachIndexed { idx, rt ->
                    val active = selectedRegionType == rt
                    Box(
                        modifier = registerTab(idx)
                            .weight(1f)
                            .clip(CircleShape)
                            .appleBouncyClick {
                                selectedRegionType = rt
                                if (rt == DefaultRegionType.PATTERN) selectedPluginId = AuraPluginIds.DRUMS_BASIC
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            rt.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) StudioTextPrimary else StudioTextSecondary
                        )
                    }
                }
            }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(selectedDesc.name) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (selectedRegionType == DefaultRegionType.SESSION_PLAYER) {
                    Text("Тип генератора паттернов", style = MaterialTheme.typography.labelLarge, color = StudioCyan)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SessionPlayerType.entries.forEach { pt ->
                            val active = spType == pt
                            Box(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                    .background(if (active) StudioCyan.copy(alpha = 0.24f) else StudioPanel)
                                    .border(1.dp, if (active) StudioCyan else StudioBorder, RoundedCornerShape(8.dp))
                                    .clickable {
                                        spType = pt
                                        spStyle = SessionPlayerStyle.stylesFor(pt).first()
                                    }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(pt.label, style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary) }
                        }
                    }

                    Text("Стиль паттерна", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SessionPlayerStyle.stylesFor(spType).forEach { st ->
                            val active = spStyle == st
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp))
                                    .background(if (active) StudioLoopIndigo.copy(alpha = 0.22f) else StudioPanel)
                                    .border(1.dp, if (active) StudioLoopIndigo else StudioBorder, RoundedCornerShape(7.dp))
                                    .clickable { spStyle = st }.padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    st.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioTextPrimary
                                )
                                if (active) Icon(Icons.Default.Check, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(15.dp))
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Добавить базовую прогрессию аккордов", style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
                        Switch(checked = addDefaultChords, onCheckedChange = { addDefaultChords = it })
                    }
                } else {
                    // Number of Tracks (1..8)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Количество дорожек", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { trackCount = (trackCount - 1).coerceAtLeast(1) }) { Text("−") }
                            Text("$trackCount", style = MaterialTheme.typography.titleMedium, color = StudioCyan)
                            OutlinedButton(onClick = { trackCount = (trackCount + 1).coerceAtMost(8) }) { Text("+") }
                        }
                    }

                    Text("Плагин-инструмент", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        AuraPluginRegistry.instruments.forEach { desc ->
                            val active = selectedPluginId == desc.id
                            val accent = Color(desc.accentColor)
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .liquidGlassCard(cornerRadius = 12.dp, accent = accent, highlighted = active)
                                    .appleBouncyClick(pressedScale = 0.97f) { selectedPluginId = desc.id }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(desc.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                                    Text("${desc.badge} · ${desc.shortDescription}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary, maxLines = 1)
                                }
                                if (active) Icon(Icons.Default.Check, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackColorPalette.forEachIndexed { idx, c ->
                            Box(
                                modifier = Modifier.size(26.dp).clip(CircleShape).background(c)
                                    .border(if (selectedColor == idx) 2.5.dp else 1.dp, if (selectedColor == idx) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                                    .appleBouncyClick { selectedColor = idx }
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Открыть Браузер звуков", style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
                        Switch(checked = openBrowser, onCheckedChange = { openBrowser = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Открыть Play Surface", style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
                        Switch(checked = openPlaySurface, onCheckedChange = { openPlaySurface = it })
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onDismiss) { Text("Отмена") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (selectedRegionType == DefaultRegionType.SESSION_PLAYER) {
                                onCreateSessionPlayer(spType, spStyle, addDefaultChords)
                                onDismiss()
                            } else {
                                onCreate(name.ifBlank { selectedDesc.name }, selectedPluginId, selectedRegionType, selectedColor, trackCount, openBrowser, openPlaySurface)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCyan, contentColor = Color.Black),
                        modifier = Modifier.testTag("confirm_add_track_btn")
                    ) { Text(if (selectedRegionType == DefaultRegionType.SESSION_PLAYER) "Создать Player" else "Создать ($trackCount)") }
                }
        }
    }
}
