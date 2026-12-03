package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.audio.StepPatternConfig
import com.example.audio.StepPatternsLibrary
import androidx.compose.foundation.layout.Box
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard

/**
 * Step Sequencer Patterns & Templates Browser (Logic Pro for iPad Guide pp. 304-305).
 */
@Composable
fun StepPatternsBrowserDialog(
    currentPattern: StepPatternConfig,
    projectKeyRoot: Int,
    userTemplates: Map<String, String>,
    trackTemplateJson: String,
    trackName: String,
    onLoadPattern: (StepPatternConfig) -> Unit,
    onSaveUserTemplate: (String) -> Unit,
    onSaveTrackTemplate: () -> Unit,
    onClearTrackTemplate: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var templateName by remember { mutableStateOf("") }

    val filteredPresets = remember(selectedCategory, searchQuery) {
        StepPatternsLibrary.PRESETS.filter { preset ->
            val catMatch = selectedCategory == "All" || preset.category == selectedCategory
            val qMatch = searchQuery.isBlank() ||
                preset.name.contains(searchQuery, ignoreCase = true) ||
                preset.description.contains(searchQuery, ignoreCase = true)
            catMatch && qMatch
        }
    }

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 24.dp,
        maxWidth = 560.dp,
        maxHeight = 640.dp,
        modifier = Modifier.testTag("step_patterns_browser_dialog")
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Браузер паттернов Step Sequencer",
                    color = StudioTextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule()
                        .appleBouncyClick(onClick = onDismiss)
                        .testTag("close_patterns_browser_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextSecondary, modifier = Modifier.size(18.dp))
                }
            }

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Поиск паттернов и шаблонов...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("patterns_browser_search")
                )

                Spacer(Modifier.height(8.dp))

                // Category filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StepPatternsLibrary.CATEGORIES.forEach { cat ->
                        val active = cat == selectedCategory
                        Box(
                            modifier = Modifier
                                .liquidGlassCapsule(selected = active, accent = StudioCyan)
                                .appleBouncyClick { selectedCategory = cat }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("pattern_cat_$cat")
                        ) {
                            Text(
                                text = cat,
                                color = if (active) StudioCyan else StudioTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Save current pattern as User Template or Track Default Template
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassCard(cornerRadius = 14.dp)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = templateName,
                        onValueChange = { templateName = it },
                        placeholder = { Text("Имя шаблона...", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (templateName.isNotBlank()) {
                                onSaveUserTemplate(templateName.trim())
                                templateName = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                        modifier = Modifier.testTag("save_user_pattern_template_btn")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Сохранить", fontSize = 11.sp)
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Track Template row (Guide p. 305: Save / Clear Template for Track)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onSaveTrackTemplate,
                        modifier = Modifier.weight(1f).testTag("save_track_step_template_btn")
                    ) {
                        Text("Шаблон для «$trackName»", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (trackTemplateJson.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                onLoadPattern(StepPatternConfig.fromJson(trackTemplateJson, false, projectKeyRoot))
                                onDismiss()
                            },
                            modifier = Modifier.testTag("load_track_step_template_btn")
                        ) {
                            Text("Загрузить", fontSize = 11.sp, color = StudioPlayGreen)
                        }
                        IconButton(
                            onClick = onClearTrackTemplate,
                            modifier = Modifier.size(36.dp).testTag("clear_track_step_template_btn")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Очистить шаблон дорожки", tint = StudioTextMuted)
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = StudioBorder)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (userTemplates.isNotEmpty() && (selectedCategory == "All" || selectedCategory == "Templates")) {
                        item {
                            Text("ПОЛЬЗОВАТЕЛЬСКИЕ ШАБЛОНЫ", color = StudioSoloAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        items(userTemplates.entries.toList()) { (name, json) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassCard(cornerRadius = 13.dp, accent = StudioSoloAmber, highlighted = true)
                                    .appleBouncyClick {
                                        onLoadPattern(StepPatternConfig.fromJson(json, false, projectKeyRoot))
                                        onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(name, color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Пользовательский шаблон", color = StudioTextMuted, fontSize = 10.sp)
                                }
                                Text("Загрузить", color = StudioSoloAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    items(filteredPresets, key = { it.id }) { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassCard(cornerRadius = 13.dp)
                                .appleBouncyClick {
                                    onLoadPattern(preset.build(projectKeyRoot))
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("pattern_preset_${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(preset.name, color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Surface(
                                        color = StudioCyan.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            preset.category,
                                            color = StudioCyan,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(preset.description, color = StudioTextMuted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("Выбрать", color = StudioPlayGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
        }
    }
}
