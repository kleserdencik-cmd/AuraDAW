package com.example.ui.components

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BrowserFavoriteEntity
import com.example.data.CustomPatchEntity
import com.example.data.SampleFolderEntity
import com.example.plugin.BrowserLoopItem
import com.example.plugin.BrowserOneShotItem
import com.example.plugin.SoundBrowserCatalog
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginPreset
import com.example.plugins.AuraPluginRegistry
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.viewmodel.LoopChordsMode

private enum class BrowserTab(val label: String) {
    PATCHES("Патчи"),
    LOOPS("Лупы"),
    ONE_SHOTS("One-Shot"),
    YOUR_SOUNDS("Мои"),
    FAVORITES("★"),
    RECENTS("Недавние"),
    FOLDERS("Папки"),
    PACKS("Пакеты")
}

private data class SampleFileEntry(val name: String, val uri: Uri)

private data class BrowserPluginPresetItem(
    val key: String,
    val descriptor: AuraPluginDescriptor,
    val preset: AuraPluginPreset
)

/**
 * Full Logic Pro for iPad Multi-Section Sound Browser (Guide pp. 69-92):
 * Patches, Loops (w/ chords & key), One-Shots, Your Sounds (Custom Patches), Favorites, Recents,
 * Sample Folders (SAF OpenDocumentTree + Flat View + MediaPlayer audition), Sound Library Packs,
 * All Filters (Paired Descriptors), Find Similar, Replace Mode, Preview Volume, and .mid SAF import.
 */
@Composable
fun SoundBrowserPanel(
    selectedTrackName: String?,
    customPatches: List<CustomPatchEntity>,
    favorites: List<BrowserFavoriteEntity>,
    sampleFolders: List<SampleFolderEntity>,
    installedPacks: Set<String>,
    replaceMode: Boolean,
    previewVolume: Float,
    flatView: Boolean,
    loopChordsMode: LoopChordsMode,
    onApplyInstrumentPreset: (String, AuraPluginPreset) -> Unit,
    onAuditionInstrumentPreset: (String, AuraPluginPreset) -> Unit,
    onApplyCustomPatch: (CustomPatchEntity) -> Unit,
    onDeleteCustomPatch: (Long) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onAuditionLoop: (BrowserLoopItem) -> Unit,
    onPlaceLoopAtPlayhead: (BrowserLoopItem) -> Unit,
    onCreateTrackWithLoop: (BrowserLoopItem) -> Unit,
    onPlaceOneShot: (BrowserOneShotItem) -> Unit,
    onToggleReplaceMode: () -> Unit,
    onPreviewVolumeChange: (Float) -> Unit,
    onToggleFlatView: () -> Unit,
    onLoopChordsModeChange: (LoopChordsMode) -> Unit,
    onToggleSoundPack: (String) -> Unit,
    onRequestAddSampleFolder: () -> Unit,
    onDeleteSampleFolder: (Long) -> Unit,
    onRequestImportMidi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(BrowserTab.PATCHES) }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Все") }
    var selectedDescriptors by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFiltersDialog by remember { mutableStateOf(false) }

    val favSet = remember(favorites) { favorites.filter { it.isFavorite }.map { it.itemId }.toSet() }
    val recentKeys = remember(favorites) { favorites.sortedByDescending { it.lastUsedAt }.map { it.itemId } }

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) {
        onDispose { mediaPlayer?.release(); mediaPlayer = null }
    }

    fun previewAudioUri(uri: Uri) {
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(context, uri)
                setVolume(previewVolume, previewVolume)
                prepare()
                start()
            }
        } catch (_: Exception) {
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(8.dp)
            .testTag("sound_browser_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header + SAF MIDI Import + All Filters
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(17.dp))
                Column {
                    Text("Браузер", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                    Text(selectedTrackName ?: "—", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = false, accent = StudioCyan, shape = RoundedCornerShape(9.dp))
                        .appleBouncyClick(onClick = onRequestImportMidi)
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("browser_import_midi_btn")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Default.FileUpload, contentDescription = "Импорт MIDI", tint = StudioCyan, modifier = Modifier.size(13.dp))
                        Text(".mid", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                    }
                }
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(
                            active = selectedDescriptors.isNotEmpty(),
                            accent = StudioCyan,
                            shape = RoundedCornerShape(9.dp)
                        )
                        .appleBouncyClick { showFiltersDialog = true }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("browser_filters_btn")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Default.FilterList, contentDescription = "Фильтры", tint = StudioTextPrimary, modifier = Modifier.size(13.dp))
                        if (selectedDescriptors.isNotEmpty()) {
                            Text("${selectedDescriptors.size}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                        }
                    }
                }
            }
        }

        // Section Tabs (Apple iOS 26 Liquid Sliding Pill)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidSlidingPillRow(
                selectedIndex = BrowserTab.entries.indexOf(activeTab),
                itemCount = BrowserTab.entries.size,
                accentColor = StudioCyan,
                pillHeight = 28.dp,
                itemSpacing = 2.dp
            ) { registerTab ->
                BrowserTab.entries.forEachIndexed { idx, tab ->
                    val active = activeTab == tab
                    Box(
                        modifier = registerTab(idx)
                            .clip(CircleShape)
                            .appleBouncyClick { activeTab = tab }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) StudioTextPrimary else StudioTextSecondary
                        )
                    }
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск звуков, лупов, тегов…", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = StudioTextMuted, modifier = Modifier.size(15.dp)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("sound_browser_search")
        )

        // Active Descriptor Chips
        if (selectedDescriptors.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                selectedDescriptors.forEach { d ->
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioLoopIndigo.copy(alpha = 0.22f))
                            .border(1.dp, StudioLoopIndigo, RoundedCornerShape(5.dp))
                            .clickable { selectedDescriptors = selectedDescriptors - d }.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text("$d ×", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioLoopIndigo) }
                }
            }
        }

        val allPresetItems = remember {
            AuraPluginRegistry.instruments.flatMap { desc ->
                desc.presets.map { pr ->
                    BrowserPluginPresetItem(
                        key = "preset:${desc.id}:${pr.id}",
                        descriptor = desc,
                        preset = pr
                    )
                }
            }
        }
        val categories = remember {
            listOf("Все") + AuraPluginRegistry.instruments.map { it.name }.distinct()
        }

        // Body per active tab
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (activeTab) {
                BrowserTab.PATCHES, BrowserTab.FAVORITES, BrowserTab.RECENTS -> {
                    if (activeTab == BrowserTab.PATCHES) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                categories.forEach { cat ->
                                    val act = cat == selectedCategory
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                            .background(if (act) StudioCyan.copy(alpha = 0.2f) else StudioObsidian)
                                            .border(1.dp, if (act) StudioCyan else StudioBorder, RoundedCornerShape(6.dp))
                                            .clickable { selectedCategory = cat }.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(cat, style = MaterialTheme.typography.labelSmall, color = if (act) StudioTextPrimary else StudioTextSecondary) }
                                }
                            }
                        }
                    }
                    val list = allPresetItems.filter { item ->
                        val tabOk = when (activeTab) {
                            BrowserTab.FAVORITES -> item.key in favSet
                            BrowserTab.RECENTS -> item.key in recentKeys
                            else -> selectedCategory == "Все" || item.descriptor.name == selectedCategory
                        }
                        val qOk = query.isBlank() ||
                            item.preset.name.contains(query, true) ||
                            item.descriptor.name.contains(query, true) ||
                            item.descriptor.category.label.contains(query, true)
                        tabOk && qOk
                    }
                    items(list, key = { it.key }) { item ->
                        PluginPresetRowCard(
                            item = item,
                            isFavorite = item.key in favSet,
                            onApply = { onApplyInstrumentPreset(item.descriptor.id, item.preset) },
                            onAudition = { onAuditionInstrumentPreset(item.descriptor.id, item.preset) },
                            onToggleFav = { onToggleFavorite(item.key) }
                        )
                    }
                }
                BrowserTab.LOOPS -> {
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Аккорды лупа:", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioObsidian)
                                    .border(1.dp, StudioBorder, RoundedCornerShape(5.dp))
                                    .clickable {
                                        val all = LoopChordsMode.entries
                                        onLoopChordsModeChange(all[(all.indexOf(loopChordsMode) + 1) % all.size])
                                    }.padding(horizontal = 7.dp, vertical = 3.dp)
                            ) { Text(loopChordsMode.label, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan) }
                        }
                    }
                    val loops = SoundBrowserCatalog.loops.filter { l ->
                        l.soundPackId in installedPacks &&
                            (query.isBlank() || l.name.contains(query, true) || l.genre.contains(query, true) || l.descriptors.any { it.contains(query, true) }) &&
                            (selectedDescriptors.isEmpty() || selectedDescriptors.all { d -> l.descriptors.any { it.equals(d, true) } })
                    }
                    items(loops, key = { it.id }) { loop ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(StudioPanel)
                                .border(1.dp, StudioBorder, RoundedCornerShape(9.dp)).padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(loop.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${loop.kind.label} · ${loop.genre} · ${loop.bpm} BPM · ${loop.keyLabel}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                                    if (loop.chords.isNotEmpty()) {
                                        Text("Аккорды: ${loop.chords.joinToString(" - ")}", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioLoopIndigo)
                                    }
                                }
                                Row {
                                    IconButton(onClick = { onToggleFavorite(loop.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(if (loop.id in favSet) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = "Избранное", tint = StudioSoloAmber, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(onClick = { onAuditionLoop(loop) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Слушать", tint = StudioPlayGreen, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                MiniBrowserAction("На плейхед") { onPlaceLoopAtPlayhead(loop) }
                                MiniBrowserAction("+ Новый трек") { onCreateTrackWithLoop(loop) }
                            }
                        }
                    }
                }
                BrowserTab.ONE_SHOTS -> {
                    val itemsList = SoundBrowserCatalog.oneShots.filter { o ->
                        query.isBlank() || o.name.contains(query, true) || o.category.contains(query, true)
                    }
                    items(itemsList, key = { it.id }) { os ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioPanel)
                                .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                                .clickable { onPlaceOneShot(os) }.padding(8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(os.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                                Text("${os.category} · ${os.descriptors.joinToString(" · ")}", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextSecondary)
                            }
                            Icon(Icons.Default.Add, contentDescription = "Добавить", tint = StudioCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                BrowserTab.YOUR_SOUNDS -> {
                    if (customPatches.isEmpty()) {
                        item {
                            Text("Сохраните настройки любого трека из Инспектора («Сохранить патч»), и они появятся здесь.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                        }
                    }
                    items(customPatches, key = { it.id }) { cp ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioPanel)
                                .border(1.dp, StudioAapPurple.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .clickable { onApplyCustomPatch(cp) }.padding(8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cp.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                                val instName = AuraPluginRegistry.getInstrumentDescriptor(cp.instrumentPluginId).name
                                Text("${cp.category} · $instName", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioAapPurple)
                            }
                            IconButton(onClick = { onDeleteCustomPatch(cp.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                BrowserTab.FOLDERS -> {
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            MiniBrowserAction("+ Папка сэмплов (SAF)", onClick = onRequestAddSampleFolder)
                            MiniBrowserAction(if (flatView) "Flat View: ВКЛ" else "Flat View: ВЫКЛ", onClick = onToggleFlatView)
                        }
                    }
                    items(sampleFolders, key = { it.id }) { folder ->
                        val files = remember(folder.treeUri, flatView) { listAudioFilesInTree(context, Uri.parse(folder.treeUri)) }
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(StudioPanel)
                                .border(1.dp, StudioBorder, RoundedCornerShape(8.dp)).padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = StudioLoopIndigo, modifier = Modifier.size(15.dp))
                                    Text("${folder.displayName} (${files.size})", style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { onDeleteSampleFolder(folder.id) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить папку", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                                }
                            }
                            files.take(if (flatView) 20 else 8).forEach { sf ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(StudioObsidian)
                                        .clickable { previewAudioUri(sf.uri) }.padding(horizontal = 6.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(sf.name, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Прослушать", tint = StudioPlayGreen, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
                BrowserTab.PACKS -> {
                    items(SoundBrowserCatalog.soundPacks, key = { it.id }) { pack ->
                        val installed = pack.id in installedPacks
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(StudioPanel)
                                .border(1.dp, if (installed) StudioCyan.copy(alpha = 0.5f) else StudioBorder, RoundedCornerShape(9.dp)).padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(pack.name, style = MaterialTheme.typography.labelLarge, color = StudioTextPrimary)
                            Text(pack.subtitle, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${pack.genre} · ${pack.itemCount} звуков · ${pack.sizeMb} МБ", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
                                if (!pack.isBuiltIn) {
                                    MiniBrowserAction(if (installed) "Удалить" else "Установить") { onToggleSoundPack(pack.id) }
                                } else {
                                    Text("Базовый", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioPlayGreen)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Browser Controls: Replace Mode + Preview Volume
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(StudioObsidian)
                .border(1.dp, StudioBorder, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.clip(RoundedCornerShape(5.dp))
                    .background(if (replaceMode) StudioCyan.copy(alpha = 0.25f) else StudioPanel)
                    .clickable(onClick = onToggleReplaceMode).padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(if (replaceMode) "Заменить" else "Добавить", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = if (replaceMode) StudioCyan else StudioTextSecondary)
            }
            Text("VOL", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextSecondary)
            Slider(
                value = previewVolume,
                onValueChange = onPreviewVolumeChange,
                valueRange = 0.1f..1f,
                modifier = Modifier.weight(1f).height(20.dp),
                colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = StudioCyan)
            )
        }
    }

    if (showFiltersDialog) {
        SoundBrowserFiltersDialog(
            selectedDescriptors = selectedDescriptors,
            onToggleDescriptor = { desc, opposite ->
                selectedDescriptors = if (desc in selectedDescriptors) {
                    selectedDescriptors - desc
                } else {
                    (selectedDescriptors - setOfNotNull(opposite)) + desc
                }
            },
            onClearAll = { selectedDescriptors = emptySet() },
            onDismiss = { showFiltersDialog = false }
        )
    }
}

@Composable
private fun PluginPresetRowCard(
    item: BrowserPluginPresetItem,
    isFavorite: Boolean,
    onApply: () -> Unit,
    onAudition: () -> Unit,
    onToggleFav: () -> Unit
) {
    val desc = item.descriptor
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(StudioPanel)
            .border(1.dp, StudioBorder, RoundedCornerShape(9.dp)).clickable(onClick = onApply)
            .padding(8.dp).testTag("sound_patch_${item.preset.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.preset.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${desc.name} · ${desc.category.label}", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onToggleFav, modifier = Modifier.size(28.dp)) {
                Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = "Избранное", tint = StudioSoloAmber, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onAudition, modifier = Modifier.size(30.dp).clip(CircleShape).background(StudioPanelHigh)) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Слушать", tint = StudioPlayGreen, modifier = Modifier.size(16.dp))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(desc.badge, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan)
            Text("Загрузить", style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = StudioLoopIndigo)
        }
    }
}

@Composable
private fun MiniBrowserAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(StudioObsidian)
            .border(1.dp, StudioCyan.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
            .clickable(onClick = onClick).padding(horizontal = 7.dp, vertical = 4.dp)
    ) { Text(label, style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioCyan) }
}

private fun listAudioFilesInTree(context: Context, treeUri: Uri): List<SampleFileEntry> {
    val result = mutableListOf<SampleFileEntry>()
    try {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        context.contentResolver.query(childrenUri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime.startsWith("audio/") || name.endsWith(".wav", true) || name.endsWith(".mp3", true) || name.endsWith(".m4a", true)) {
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    result.add(SampleFileEntry(name, fileUri))
                }
            }
        }
    } catch (_: Exception) {
    }
    return result
}
