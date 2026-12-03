package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.BrowserFavoriteEntity
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.LocalStudioUiPrefs
import com.example.ui.theme.LocalStudioUiPrefsStore
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.appleBouncyClick

/**
 * Unified dark pro-studio Plugin Library Browser for AuraDAW.
 * Automatically renders every instrument and effect registered in [AuraPluginRegistry].
 */
@Composable
fun PluginLibrarySheet(
    initialTab: PluginKind,
    targetTrackName: String?,
    activeInstrumentPluginId: String?,
    isReplacingEffect: Boolean,
    browserFavorites: List<BrowserFavoriteEntity>,
    onSelectPlugin: (AuraPluginDescriptor) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<PluginCategory?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var pinnedOnly by remember { mutableStateOf(false) }

    val uiPrefs = LocalStudioUiPrefs.current
    val prefsStore = LocalStudioUiPrefsStore.current
    val pinnedIds = uiPrefs.pinnedPluginIds

    LaunchedEffect(activeTab) {
        selectedCategory = null
    }

    val favoriteIds = remember(browserFavorites) {
        browserFavorites
            .filter { it.isFavorite && it.itemId.startsWith("plugin:") }
            .map { it.itemId.removePrefix("plugin:") }
            .toSet()
    }

    val recentPlugins = remember(browserFavorites, activeTab) {
        val pool = AuraPluginRegistry.byKind(activeTab).associateBy { it.id }
        browserFavorites
            .filter { it.lastUsedAt > 0L && it.itemId.startsWith("plugin:") }
            .sortedByDescending { it.lastUsedAt }
            .mapNotNull { pool[it.itemId.removePrefix("plugin:")] }
            .take(5)
    }

    val filteredPlugins = remember(activeTab, searchQuery, selectedCategory, favoritesOnly, pinnedOnly, favoriteIds, pinnedIds) {
        val q = searchQuery.trim().lowercase()
        AuraPluginRegistry.byKind(activeTab).filter { desc ->
            val catOk = selectedCategory == null || desc.category == selectedCategory
            val favOk = !favoritesOnly || desc.id in favoriteIds
            val pinOk = !pinnedOnly || desc.id in pinnedIds
            val queryOk = q.isEmpty() ||
                desc.name.lowercase().contains(q) ||
                desc.shortDescription.lowercase().contains(q) ||
                desc.badge.lowercase().contains(q) ||
                desc.category.label.lowercase().contains(q)
            catOk && favOk && pinOk && queryOk
        }.sortedWith(compareByDescending { it.id in pinnedIds })
    }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 760.dp,
        maxHeight = 680.dp,
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .fillMaxHeight(0.86f)
            .testTag("plugin_library_sheet")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                    Icon(
                        imageVector = Icons.Filled.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isReplacingEffect) "Заменить эффект" else "Библиотека плагинов",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF1F5F9)
                        )
                        if (!targetTrackName.isNullOrBlank()) {
                            Text(
                                text = "Дорожка: $targetTrackName",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }

                    // Two primary tabs: Instruments / Effects with Liquid Sliding Pill
                    val pluginTabs = listOf(
                        Triple(PluginKind.INSTRUMENT, "Инструменты (${AuraPluginRegistry.instruments.size})", Icons.Filled.Piano),
                        Triple(PluginKind.EFFECT, "Эффекты (${AuraPluginRegistry.effects.size})", Icons.Filled.GraphicEq)
                    )
                    val activeTabIdx = if (activeTab == PluginKind.INSTRUMENT) 0 else 1
                    LiquidSlidingPillRow(
                        selectedIndex = activeTabIdx,
                        itemCount = pluginTabs.size,
                        accentColor = StudioCyan,
                        pillHeight = 32.dp,
                        itemSpacing = 4.dp,
                        containerPadding = 3.dp
                    ) { registerItem ->
                        pluginTabs.forEachIndexed { idx, (kind, label, icon) ->
                            val selected = idx == activeTabIdx
                            Row(
                                modifier = registerItem(idx)
                                    .height(32.dp)
                                    .clip(CircleShape)
                                    .appleBouncyClick(glowColor = StudioCyan) { activeTab = kind }
                                    .padding(horizontal = 12.dp)
                                    .testTag(if (kind == PluginKind.INSTRUMENT) "plugin_tab_instruments" else "plugin_tab_effects"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) Color.White else Color(0xFF94A3B8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else Color(0xFFCBD5E1)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("plugin_library_close")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Закрыть библиотеку плагинов",
                            tint = Color(0xFFCBD5E1)
                        )
                    }
                }

                HorizontalDivider(color = Color(0xFF262C3B))

                // Search + Favorites + Category Chips
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("plugin_library_search"),
                            placeholder = {
                                Text("Поиск по названию, категории или формату…", fontSize = 13.sp, color = Color(0xFF64748B))
                            },
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Очистить поиск", tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = Color(0xFF2D3548),
                                focusedContainerColor = Color(0xFF0F131B),
                                unfocusedContainerColor = Color(0xFF0F131B),
                                focusedTextColor = Color(0xFFF1F5F9),
                                unfocusedTextColor = Color(0xFFF1F5F9)
                            )
                        )

                        FilterChip(
                            selected = pinnedOnly,
                            onClick = { pinnedOnly = !pinnedOnly },
                            modifier = Modifier.testTag("plugin_library_pinned_filter"),
                            label = { Text("Закреп.", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (pinnedOnly) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1B2130),
                                labelColor = Color(0xFFCBD5E1),
                                selectedContainerColor = StudioCyan.copy(alpha = 0.22f),
                                selectedLabelColor = StudioCyan,
                                selectedLeadingIconColor = StudioCyan
                            )
                        )

                        FilterChip(
                            selected = favoritesOnly,
                            onClick = { favoritesOnly = !favoritesOnly },
                            modifier = Modifier.testTag("plugin_library_favorites_filter"),
                            label = { Text("Избранное", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1B2130),
                                labelColor = Color(0xFFCBD5E1),
                                selectedContainerColor = Color(0xFF3B2F14),
                                selectedLabelColor = Color(0xFFFBBF24),
                                selectedLeadingIconColor = Color(0xFFFBBF24)
                            )
                        )
                    }

                    // Category filter row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("Все", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1B2130),
                                labelColor = Color(0xFF94A3B8),
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        PluginCategory.forKind(activeTab).forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                label = { Text(cat.label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color(0xFF1B2130),
                                    labelColor = Color(0xFF94A3B8),
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    // Recent plugins horizontal strip
                    if (recentPlugins.isNotEmpty() && searchQuery.isBlank() && !favoritesOnly) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "НЕДАВНИЕ:",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF64748B)
                            )
                            recentPlugins.forEach { rec ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF1C2232),
                                    border = BorderStroke(1.dp, Color(rec.accentColor).copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .clickable { onSelectPlugin(rec) }
                                        .testTag("plugin_recent_${rec.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(rec.accentColor))
                                        )
                                        Text(
                                            text = rec.name,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFE2E8F0)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF23293A))

                // Plugin Cards Grid
                if (filteredPlugins.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = when {
                                    pinnedOnly -> "Нет закреплённых плагинов"
                                    favoritesOnly -> "В избранном пока нет плагинов"
                                    else -> "Плагины не найдены"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFFCBD5E1)
                            )
                            Text(
                                text = "Измените поисковый запрос или выберите другую категорию.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF64748B)
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 250.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredPlugins, key = { it.id }) { desc ->
                            PluginLibraryCard(
                                descriptor = desc,
                                isActiveOnTrack = activeTab == PluginKind.INSTRUMENT && desc.id == activeInstrumentPluginId,
                                isFavorite = desc.id in favoriteIds,
                                isPinned = desc.id in pinnedIds,
                                onSelect = { onSelectPlugin(desc) },
                                onToggleFavorite = { onToggleFavorite(desc.id) },
                                onTogglePin = { prefsStore.togglePinnedPlugin(desc.id) }
                            )
                        }
                    }
                }
            }
    }
}

@Composable
private fun PluginLibraryTabPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color(0xFF0A0D14) else Color(0xFF94A3B8),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color(0xFF0A0D14) else Color(0xFFCBD5E1)
            )
        }
    }
}

@Composable
private fun PluginLibraryCard(
    descriptor: AuraPluginDescriptor,
    isActiveOnTrack: Boolean,
    isFavorite: Boolean,
    isPinned: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePin: () -> Unit
) {
    val accent = Color(descriptor.accentColor)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = when {
            isActiveOnTrack -> Color(0xFF1F273B)
            isPinned -> Color(0xFF182436)
            else -> Color(0xFF1A1F2D)
        },
        border = BorderStroke(
            width = if (isActiveOnTrack || isPinned) 1.5.dp else 1.dp,
            color = when {
                isActiveOnTrack -> accent
                isPinned -> StudioCyan.copy(alpha = 0.65f)
                else -> Color(0xFF2B3246)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .appleBouncyClick(glowColor = accent, onClick = onSelect)
            .testTag("plugin_card_${descriptor.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            // Left accent bar
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(accent)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = descriptor.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF8FAFC),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = accent.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = descriptor.badge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (isActiveOnTrack) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = Color(0xFF14532D)
                        ) {
                            Text(
                                text = "АКТИВЕН",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF86EFAC),
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Text(
                    text = descriptor.shortDescription,
                    fontSize = 11.5.sp,
                    color = Color(0xFF94A3B8),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = descriptor.category.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF64748B)
                    )
                    if (descriptor.supportsExternalLibraries && descriptor.supportedExtensions.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = Color(0xFF242B3D)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    tint = Color(0xFF93C5FD),
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = descriptor.supportedExtensions.joinToString(" / ") { ext ->
                                        if (ext.startsWith(".")) ext else ".$ext"
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF93C5FD)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${descriptor.parameters.size} пар.",
                        fontSize = 10.sp,
                        color = Color(0xFF64748B)
                    )
                }
            }

            Column(
                modifier = Modifier.align(Alignment.Top),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("plugin_pin_${descriptor.id}")
                ) {
                    Icon(
                        imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (isPinned) "Открепить плагин" else "Закрепить плагин",
                        tint = if (isPinned) StudioCyan else Color(0xFF64748B),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("plugin_fav_${descriptor.id}")
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isFavorite) "Убрать из избранного" else "В избранное",
                        tint = if (isFavorite) Color(0xFFFBBF24) else Color(0xFF64748B),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
