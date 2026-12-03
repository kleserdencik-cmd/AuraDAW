package com.example.plugins.sampler

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.sampler.kontakt.GroupAnalysisSummary
import com.example.plugins.sampler.kontakt.KontaktGroupAnalyzer
import com.example.plugins.sampler.kontakt.SamplerLegatoMode
import com.example.plugins.sampler.kontakt.SamplerLiveGroupRegistry
import com.example.plugins.sampler.kontakt.SamplerLiveGroupState
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.abs
import kotlin.math.roundToInt

private val GroupAccentTeal = Color(0xFF00D4B4)
private val GroupAccentCoral = Color(0xFFFF6B4A)
private val GroupAccentViolet = Color(0xFF9B7BFF)
private val GroupAccentSky = Color(0xFF38BDF8)

/**
 * Studio-dark Material 3 modal bottom sheet providing live Mute, Solo, Volume, Pan, Role
 * classification, True Legato interval mapping (`-12..+12` semitones), Legato mode switching,
 * and clean `.multisample` export (with optional muted-group stripping) for ANY loaded instrument.
 *
 * Every control mutates [SamplerLiveGroupRegistry.LiveInstrumentBundle.state] lock-free in place,
 * applying changes immediately on the active real-time audio thread with zero allocations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstrumentGroupManagerSheet(
    bundle: SamplerLiveGroupRegistry.LiveInstrumentBundle,
    onDismiss: () -> Unit,
    onAnalysisUpdated: (GroupAnalysisSummary) -> Unit = {},
    onRequestExportMultisample: (excludeMutedGroups: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val state = bundle.state
    val instrument = bundle.instrument

    // Local revision counter mirrors state.revision so Compose recomposes immediately on mutations.
    var rev by remember(state) { mutableIntStateOf(state.revision.get()) }
    var excludeMutedOnExport by remember { mutableStateOf(true) }
    var currentAnalysis by remember(bundle) {
        mutableStateOf(KontaktGroupAnalyzer.analyzeSummary(instrument.groups, instrument.regions, state))
    }

    fun syncAfterMutation(recomputeAnalysis: Boolean = true) {
        rev = state.revision.get()
        if (recomputeAnalysis) {
            val updated = KontaktGroupAnalyzer.analyzeSummary(instrument.groups, instrument.regions, state)
            currentAnalysis = updated
            onAnalysisUpdated(updated)
        }
    }

    // Read snapshot values keyed on `rev`
    val audibleCount = remember(rev, state) {
        (0 until state.groupCount).count { state.isGroupAudible(it) }
    }
    val mutedCount = remember(rev, state) {
        (0 until state.groupCount).count { state.muted[it] }
    }
    val hasLegatoGroups = remember(rev, state) { state.hasAnyLegatoGroups }
    val currentLegatoMode = remember(rev, state) { state.getLegatoMode() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioPanel,
        contentColor = StudioTextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.65f),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(42.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(StudioBorder)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 14.dp)
                .testTag("instrument_group_manager_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ============================================================
            // HEADER
            // ============================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GroupAccentCoral.copy(alpha = 0.16f))
                            .border(1.dp, GroupAccentCoral.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = GroupAccentCoral,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Менеджер групп и True Legato",
                            color = StudioTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${instrument.presetName} · Активно $audibleCount из ${state.groupCount}" +
                                if (mutedCount > 0) " (Muted: $mutedCount)" else "",
                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                            color = StudioTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("group_mgr_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Закрыть менеджер групп",
                        tint = StudioTextSecondary
                    )
                }
            }

            // ============================================================
            // OVERLAP DIAGNOSTICS STRIP
            // ============================================================
            if (currentAnalysis.hasOverlappingGroups && currentAnalysis.warningMessage.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioSoloAmber.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, StudioSoloAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_mgr_overlap_notice")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = StudioSoloAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = currentAnalysis.warningMessage,
                            color = StudioTextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }

            // ============================================================
            // QUICK ACTION BUTTONS
            // ============================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickActionChip(
                    label = "Авто-разметка",
                    icon = Icons.Default.AutoAwesome,
                    accent = GroupAccentViolet,
                    testTag = "group_mgr_auto_tag_btn",
                    onClick = {
                        val updated = KontaktGroupAnalyzer.reanalyzeLiveState(instrument, state)
                        rev = state.revision.get()
                        currentAnalysis = updated
                        onAnalysisUpdated(updated)
                    }
                )
                QuickActionChip(
                    label = "Включить все",
                    icon = Icons.Default.DoneAll,
                    accent = StudioPlayGreen,
                    testTag = "group_mgr_enable_all_btn",
                    onClick = {
                        state.enableAllUnmuted()
                        syncAfterMutation(recomputeAnalysis = true)
                    }
                )
                QuickActionChip(
                    label = "Соло только Sustain",
                    icon = Icons.Default.FilterAlt,
                    accent = StudioSoloAmber,
                    testTag = "group_mgr_solo_sustain_btn",
                    onClick = {
                        state.soloOnlySustain()
                        syncAfterMutation(recomputeAnalysis = true)
                    }
                )
            }

            // ============================================================
            // LEGATO MODE SWITCHER (visible whenever LEGATO_INTERVAL groups exist)
            // ============================================================
            if (hasLegatoGroups) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioObsidian,
                    border = BorderStroke(1.dp, GroupAccentViolet.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_mgr_legato_mode_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Режим легато (Legato Engine)",
                                color = StudioTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = currentLegatoMode.label,
                                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = GroupAccentViolet
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SamplerLegatoMode.entries.forEach { mode ->
                                val selected = currentLegatoMode == mode
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) GroupAccentViolet.copy(alpha = 0.24f) else StudioPanelHigh,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) GroupAccentViolet else StudioBorder
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            state.setLegatoMode(mode)
                                            syncAfterMutation(recomputeAnalysis = false)
                                        }
                                        .testTag("group_mgr_legato_${mode.name.lowercase()}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) StudioTextPrimary else StudioTextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ============================================================
            // GROUPS LIST
            // ============================================================
            if (state.groupCount == 0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StudioObsidian,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "В загруженном инструменте нет отдельных групп.",
                        color = StudioTextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 390.dp)
                        .testTag("group_mgr_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(count = state.groupCount, key = { idx -> "grp_$idx" }) { idx ->
                        // Force read from `rev` so each row reflects live mutations immediately
                        val currentRev = rev
                        GroupManagerRowCard(
                            index = idx,
                            state = state,
                            revToken = currentRev,
                            onMutated = { recompute -> syncAfterMutation(recompute) }
                        )
                    }
                }
            }

            HorizontalDivider(color = StudioBorder)

            // ============================================================
            // FOOTER: CLEAN EXPORT TO .MULTISAMPLE
            // ============================================================
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { excludeMutedOnExport = !excludeMutedOnExport }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = excludeMutedOnExport,
                        onCheckedChange = { excludeMutedOnExport = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = GroupAccentTeal,
                            uncheckedColor = StudioTextMuted,
                            checkmarkColor = Color.Black
                        ),
                        modifier = Modifier.testTag("group_mgr_exclude_muted_checkbox")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Не сохранять заглушённые (Muted) группы",
                            color = StudioTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        val hintText = if (excludeMutedOnExport && mutedCount > 0) {
                            "При экспорте будет исключено групп: $mutedCount (их сэмплы не попадут в архив)"
                        } else {
                            "Экспортируются только выбранные группы, их роли, громкость, панорама и легато"
                        }
                        Text(
                            text = hintText,
                            color = StudioTextMuted,
                            fontSize = 10.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = { onRequestExportMultisample(excludeMutedOnExport) },
                    enabled = !excludeMutedOnExport || mutedCount < state.groupCount || state.groupCount == 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GroupAccentTeal,
                        contentColor = Color.Black,
                        disabledContainerColor = StudioPanelHigh,
                        disabledContentColor = StudioTextMuted
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("group_mgr_export_multisample_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Сохранить в .multisample",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                color = StudioTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GroupManagerRowCard(
    index: Int,
    state: SamplerLiveGroupState,
    @Suppress("UNUSED_PARAMETER") revToken: Int,
    onMutated: (recomputeAnalysis: Boolean) -> Unit
) {
    val name = state.groupNames.getOrElse(index) { "Group ${index + 1}" }
    val range = state.groupRanges.getOrNull(index)
    val isMuted = state.muted.getOrElse(index) { false }
    val isSolo = state.solo.getOrElse(index) { false }
    val isAudible = state.isGroupAudible(index)
    val volume = state.volumeLinear.getOrElse(index) { 1f }
    val pan = state.pan.getOrElse(index) { 0f }
    val role = state.getRole(index)
    val intervalSt = state.intervalSemitones.getOrElse(index) { 0 }

    val roleColor = roleBadgeColor(role)
    var roleMenuExpanded by remember(index) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isAudible) StudioPanelHigh else StudioObsidian,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isSolo -> StudioSoloAmber.copy(alpha = 0.75f)
                isMuted -> StudioDangerRed.copy(alpha = 0.35f)
                else -> StudioBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_row_$index")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Group Name + Zone/KeyRange Meta + Mute (M) & Solo (S)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (isAudible) 1f else 0.55f)
                ) {
                    Text(
                        text = name,
                        color = StudioTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val zoneCount = range?.zoneCount ?: 0
                    val keyLabel = range?.keyRangeLabel ?: "—"
                    Text(
                        text = "$zoneCount зон · $keyLabel",
                        style = MonoReadoutSmall.copy(fontSize = 10.sp),
                        color = StudioTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MuteSoloChip(
                        label = "M",
                        active = isMuted,
                        activeColor = StudioDangerRed,
                        contentDescription = "Заглушить группу $name",
                        testTag = "group_mute_$index",
                        onClick = {
                            state.setMuted(index, !isMuted)
                            onMutated(true)
                        }
                    )
                    MuteSoloChip(
                        label = "S",
                        active = isSolo,
                        activeColor = StudioSoloAmber,
                        contentDescription = "Солировать группу $name",
                        testTag = "group_solo_$index",
                        onClick = {
                            state.setSolo(index, !isSolo)
                            onMutated(true)
                        }
                    )
                }
            }

            // Row 2: Compact Volume & Pan Sliders
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isAudible) 1f else 0.55f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Volume
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Vol", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                        Text(
                            text = "${(volume * 100f).roundToInt()}%",
                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = GroupAccentTeal
                        )
                    }
                    Slider(
                        value = volume,
                        onValueChange = {
                            state.setVolume(index, it)
                            onMutated(false)
                        },
                        valueRange = 0f..2f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .testTag("group_vol_$index"),
                        colors = SliderDefaults.colors(
                            thumbColor = GroupAccentTeal,
                            activeTrackColor = GroupAccentTeal,
                            inactiveTrackColor = StudioObsidian
                        )
                    )
                }

                // Pan
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Pan", style = MonoReadoutSmall.copy(fontSize = 9.sp), color = StudioTextMuted)
                        Text(
                            text = formatPanLabel(pan),
                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = StudioCyan
                        )
                    }
                    Slider(
                        value = pan,
                        onValueChange = {
                            val snapped = if (abs(it) < 0.04f) 0f else it
                            state.setPan(index, snapped)
                            onMutated(false)
                        },
                        valueRange = -1f..1f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .testTag("group_pan_$index"),
                        colors = SliderDefaults.colors(
                            thumbColor = StudioCyan,
                            activeTrackColor = StudioCyan,
                            inactiveTrackColor = StudioObsidian
                        )
                    )
                }
            }

            // Row 3: Role Dropdown + Inline Semitone Interval Stepper (-12..+12) for LEGATO_INTERVAL
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = roleColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, roleColor.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { roleMenuExpanded = true }
                            .testTag("group_role_$index")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Роль: ${roleDisplayLabel(role)}",
                                color = roleColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Выбрать роль группы",
                                tint = roleColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = roleMenuExpanded,
                        onDismissRequest = { roleMenuExpanded = false },
                        modifier = Modifier.background(StudioPanel)
                    ) {
                        SamplerGroupRole.entries.forEach { candidate ->
                            val cColor = roleBadgeColor(candidate)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = roleDisplayLabel(candidate),
                                        color = if (candidate == role) cColor else StudioTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (candidate == role) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    roleMenuExpanded = false
                                    state.setRole(index, candidate)
                                    if (candidate == SamplerGroupRole.LEGATO_INTERVAL &&
                                        state.getLegatoMode() == SamplerLegatoMode.OFF
                                    ) {
                                        state.setLegatoMode(SamplerLegatoMode.TRUE_LEGATO)
                                    }
                                    onMutated(true)
                                }
                            )
                        }
                    }
                }

                // Inline Semitone Interval Stepper (-12..+12) when Role == LEGATO_INTERVAL
                if (role == SamplerGroupRole.LEGATO_INTERVAL) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StudioLcdBg,
                        border = BorderStroke(1.dp, GroupAccentViolet.copy(alpha = 0.65f)),
                        modifier = Modifier.testTag("group_interval_stepper_$index")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    state.setIntervalSemitones(index, (intervalSt - 1).coerceIn(-12, 12))
                                    onMutated(false)
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("group_interval_dec_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Remove,
                                    contentDescription = "Уменьшить интервал",
                                    tint = StudioTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = formatIntervalLabel(intervalSt),
                                style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = GroupAccentViolet,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("group_interval_value_$index")
                            )
                            IconButton(
                                onClick = {
                                    state.setIntervalSemitones(index, (intervalSt + 1).coerceIn(-12, 12))
                                    onMutated(false)
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("group_interval_inc_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Увеличить интервал",
                                    tint = StudioTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MuteSoloChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) activeColor.copy(alpha = 0.25f) else StudioObsidian,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) activeColor else StudioBorder
        ),
        modifier = Modifier
            .size(width = 44.dp, height = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = if (active) activeColor else StudioTextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun roleDisplayLabel(role: SamplerGroupRole): String = when (role) {
    SamplerGroupRole.SUSTAIN -> "Sustain"
    SamplerGroupRole.RELEASE -> "Release"
    SamplerGroupRole.LEGATO_INTERVAL -> "Legato"
    SamplerGroupRole.KEYSWITCH_ARTICULATION -> "Keyswitch"
    SamplerGroupRole.MIC_LAYER -> "Mic Layer"
}

private fun roleBadgeColor(role: SamplerGroupRole): Color = when (role) {
    SamplerGroupRole.SUSTAIN -> GroupAccentTeal
    SamplerGroupRole.RELEASE -> Color(0xFFFFB020)
    SamplerGroupRole.LEGATO_INTERVAL -> GroupAccentViolet
    SamplerGroupRole.KEYSWITCH_ARTICULATION -> GroupAccentCoral
    SamplerGroupRole.MIC_LAYER -> GroupAccentSky
}

private fun formatPanLabel(pan: Float): String {
    val pct = (pan * 50f).roundToInt()
    return when {
        pct == 0 -> "C"
        pct < 0 -> "L${abs(pct)}"
        else -> "R$pct"
    }
}

private fun formatIntervalLabel(semitones: Int): String = when {
    semitones > 0 -> "+$semitones st"
    semitones < 0 -> "$semitones st"
    else -> "0 st"
}
