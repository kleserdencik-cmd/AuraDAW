package com.example.plugins.sampler

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

private val AutoMapAccent = Color(0xFF9B7BFF)
private val AutoMapTeal = Color(0xFF00D4B4)

/**
 * Interactive preview & configuration dialog for [FolderAutoMapper].
 * Allows live adjustment of instrument name, octave shift (-1 / 0 / +1), Auto Key Range,
 * and CC1 Dynamic Crossfade before loading into AuraSampler or exporting to `.multisample`.
 */
@Composable
fun SamplerAutoMapDialog(
    preview: FolderAutoMapper.AutoMapPreview,
    isBusy: Boolean,
    busyProgress: Float,
    busyStatus: String,
    onOptionsChange: (FolderAutoMapper.AutoMapOptions) -> Unit,
    onLoadIntoSampler: () -> Unit,
    onSaveMultisample: () -> Unit,
    onDismiss: () -> Unit
) {
    val opts = preview.options
    val hasDynamicLayers = preview.dynamicLayerLabels.size >= 2

    StudioGlassAlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        accentRim = AutoMapAccent,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AutoMapAccent.copy(alpha = 0.18f))
                        .border(1.dp, AutoMapAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AutoMapAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column {
                    Text(
                        text = "Авто-маппинг папки",
                        color = StudioTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Умная сборка инструмента в .multisample",
                        color = StudioTextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("automap_preview_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Instrument Name Input
                OutlinedTextField(
                    value = opts.instrumentName,
                    onValueChange = { if (!isBusy) onOptionsChange(opts.copy(instrumentName = it)) },
                    label = { Text("Название инструмента", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automap_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AutoMapAccent,
                        unfocusedBorderColor = StudioBorder,
                        focusedContainerColor = StudioObsidian,
                        unfocusedContainerColor = StudioObsidian,
                        focusedTextColor = StudioTextPrimary,
                        unfocusedTextColor = StudioTextPrimary,
                        focusedLabelColor = AutoMapAccent,
                        unfocusedLabelColor = StudioTextMuted
                    ),
                    shape = RoundedCornerShape(9.dp)
                )

                // Compact Stats Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatTile(
                        label = "ФАЙЛОВ",
                        value = "${preview.totalFiles}",
                        accent = StudioCyan,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "НОТ",
                        value = "${preview.recognizedNoteCount}/${preview.totalFiles}",
                        accent = if (preview.unrecognizedNoteCount == 0 && preview.totalFiles > 0) StudioPlayGreen else StudioSoloAmber,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "ДИНАМИКА",
                        value = if (preview.dynamicLayerLabels.isEmpty()) "1 слой" else "${preview.dynamicLayerLabels.size} сл.",
                        accent = AutoMapTeal,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "RR",
                        value = if (preview.maxRoundRobinCount > 1) "${preview.maxRoundRobinCount}x" else "—",
                        accent = AutoMapAccent,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Detected Dynamic Layers & Groups Summary
                if (preview.groups.isNotEmpty() || preview.dynamicLayerLabels.isNotEmpty()) {
                    val groupsDesc = preview.groups.joinToString(" · ") { g ->
                        val roleTag = when (g.role) {
                            SamplerGroupRole.RELEASE -> "REL"
                            SamplerGroupRole.MIC_LAYER -> "MIC"
                            SamplerGroupRole.LEGATO_INTERVAL -> "LEG"
                            else -> ""
                        }
                        if (roleTag.isNotEmpty()) "${g.name} [$roleTag]" else g.name
                    }
                    val dynDesc = if (preview.dynamicLayerLabels.isNotEmpty()) {
                        "Слои: ${preview.dynamicLayerLabels.joinToString(" → ")}"
                    } else null
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Группы: $groupsDesc",
                                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                color = StudioTextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dynDesc != null) {
                                Text(
                                    text = dynDesc,
                                    style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                    color = AutoMapTeal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Chromatic Fallback Warning Banner
                preview.warningMessage?.let { warn ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioSoloAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, StudioSoloAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("automap_warning_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = "Предупреждение",
                                tint = StudioSoloAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = warn,
                                color = StudioSoloAmber,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                // Octave Shift Toggle (-1 / 0 / +1)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Сдвиг октавы (C3 / C4)",
                        color = StudioTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-1 to "-1", 0 to "0", 1 to "+1").forEach { (shift, label) ->
                            val selected = opts.octaveShift == shift
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (selected) AutoMapAccent.copy(alpha = 0.24f) else StudioObsidian,
                                border = BorderStroke(
                                    width = if (selected) 1.2.dp else 1.dp,
                                    color = if (selected) AutoMapAccent else StudioBorder
                                ),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .clickable(enabled = !isBusy) {
                                        onOptionsChange(opts.copy(octaveShift = shift))
                                    }
                                    .testTag("automap_octave_$shift")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                        color = if (selected) AutoMapAccent else StudioTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // Checkboxes: Auto Key Range & CC1 Dynamic Crossfade
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable(enabled = !isBusy) {
                                onOptionsChange(opts.copy(autoKeyRange = !opts.autoKeyRange))
                            }
                            .padding(vertical = 2.dp)
                            .testTag("automap_auto_key_range"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = opts.autoKeyRange,
                            onCheckedChange = { if (!isBusy) onOptionsChange(opts.copy(autoKeyRange = it)) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = AutoMapTeal,
                                uncheckedColor = StudioTextMuted,
                                checkmarkColor = Color.Black
                            )
                        )
                        Column {
                            Text("Авто-диапазон клавиш", color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("Заполнять пробелы между сэмплами по середине", color = StudioTextMuted, fontSize = 10.sp)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable(enabled = !isBusy) {
                                onOptionsChange(opts.copy(cc1DynamicCrossfade = !opts.cc1DynamicCrossfade))
                            }
                            .padding(vertical = 2.dp)
                            .testTag("automap_cc1_xfade"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = opts.cc1DynamicCrossfade,
                            onCheckedChange = { if (!isBusy) onOptionsChange(opts.copy(cc1DynamicCrossfade = it)) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = AutoMapAccent,
                                uncheckedColor = StudioTextMuted,
                                checkmarkColor = Color.Black
                            )
                        )
                        Column {
                            Text("Кроссфейд динамики по CC1", color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (hasDynamicLayers) {
                                    "Equal-Power кроссфейд между слоями (${preview.dynamicLayerLabels.joinToString("/")})"
                                } else {
                                    "Активируется при наличии 2+ динамических слоёв (pp/mf/ff, v1/v2)"
                                },
                                color = if (hasDynamicLayers && opts.cc1DynamicCrossfade) AutoMapAccent else StudioTextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                // Compact Mapped Zones Preview
                if (preview.plannedRegions.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = StudioObsidian,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp)
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            itemsIndexed(preview.plannedRegions.take(64)) { _, r ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(StudioPanelHigh.copy(alpha = 0.65f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = r.item.displayName,
                                        color = StudioTextPrimary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    val keyDesc = if (r.loKey == r.hiKey) {
                                        midiToLabel(r.rootKey)
                                    } else {
                                        "${midiToLabel(r.rootKey)} (${midiToLabel(r.loKey)}–${midiToLabel(r.hiKey)})"
                                    }
                                    val dynTag = when {
                                        r.ccCrossfade.isEnabled -> "CC1"
                                        r.loVel > 0 || r.hiVel < 127 -> "V${r.loVel}-${r.hiVel}"
                                        else -> ""
                                    }
                                    val rrTag = if (r.rrLength > 1) " RR${r.rrPosition}" else ""
                                    Text(
                                        text = "$keyDesc${if (dynTag.isNotEmpty()) " · $dynTag" else ""}$rrTag",
                                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        color = if (r.noteRecognized) AutoMapTeal else StudioSoloAmber
                                    )
                                }
                            }
                        }
                    }
                }

                // Busy Progress Bar
                if (isBusy) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = busyStatus.ifBlank { "Обработка…" },
                                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                color = AutoMapAccent
                            )
                            Text(
                                text = "${(busyProgress.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = StudioTextSecondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { busyProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = AutoMapAccent,
                            trackColor = StudioObsidian
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onSaveMultisample,
                    enabled = !isBusy && preview.plannedRegions.isNotEmpty(),
                    border = BorderStroke(1.dp, AutoMapAccent.copy(alpha = 0.75f)),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("automap_save_btn")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, tint = AutoMapAccent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Сохранить в .multisample", color = AutoMapAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onLoadIntoSampler,
                    enabled = !isBusy && preview.plannedRegions.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AutoMapTeal,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("automap_load_btn")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Загрузить в сэмплер", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isBusy,
                border = BorderStroke(1.dp, StudioBorder),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 42.dp)
            ) {
                Text("Отмена", color = StudioTextSecondary, fontSize = 11.sp)
            }
        }
    )
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = StudioObsidian,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MonoReadoutSmall.copy(fontSize = 8.sp, letterSpacing = 0.5.sp),
                color = StudioTextMuted
            )
            Text(
                text = value,
                style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )
        }
    }
}

private fun midiToLabel(midi: Int): String {
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val c = midi.coerceIn(0, 127)
    return "${names[c % 12]}${(c / 12) - 1}"
}
