package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioLoopIndigo
import com.example.ui.theme.StudioMuteRed
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard

/**
 * Callbacks bundle for Logic Pro Region & Empty-Track Context Menus (Guide pp. 131-178).
 */
data class ArrangerRegionActions(
    val onCopyRegions: (Boolean) -> Unit = {},
    val onPasteRegions: (Long?, Double?) -> Unit = { _, _ -> },
    val onMoveToPlayhead: () -> Unit = {},
    val onShuffleRegions: (Boolean) -> Unit = {},
    val onTrimRegion: (String) -> Unit = {},
    val onRepeatRegions: () -> Unit = {},
    val onToggleMuteSelected: () -> Unit = {},
    val onToggleLoopSelected: () -> Unit = {},
    val onSplitAtPlayhead: () -> Unit = {},
    val onSplitByLocators: () -> Unit = {},
    val onSplitAllUnderPlayhead: () -> Unit = {},
    val onJoinSelected: () -> Unit = {},
    val onCycleSectionOp: (String) -> Unit = {},
    val onApplyGlobalChords: (Long) -> Unit = {},
    val onSeparateByPitch: (Long) -> Unit = {},
    val onSeparateByKitPiece: () -> Unit = {},
    val onConvertRegionType: (DefaultRegionType) -> Unit = {},
    val onCopyRegionsToLiveLoops: () -> Unit = {},
    val onCopyCycleToLiveLoops: () -> Unit = {},
    val onOpenBounceInPlace: () -> Unit = {},
    val onOpenNormalizeGain: () -> Unit = {},
    val onCreateTypedRegion: (Long, Double, DefaultRegionType) -> Unit = { _, _, _ -> },
    val onSelectAllOnTrack: (Long) -> Unit = {},
    val onSelectAllFollowing: (Boolean) -> Unit = {},
    val onSelectInsideCycle: () -> Unit = {},
    val onRenameByTracks: () -> Unit = {},
    val onColorByTracks: () -> Unit = {},
    val onDeleteSelected: () -> Unit = {}
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RegionContextMenuDialog(
    clip: MidiClipEntity,
    hasClipboard: Boolean,
    actions: ArrangerRegionActions,
    onDismiss: () -> Unit
) {
    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 520.dp,
        title = {
            Column {
                Text("Меню региона: ${clip.name}", color = StudioTextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "${clip.regionTypeEnum.label} · старт ${"%.1f".format(clip.startBeat)} · длина ${"%.1f".format(clip.lengthBeats)} долей",
                    fontSize = 11.sp,
                    color = StudioTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContextSectionTitle("Редактирование и буфер")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill("Вырезать") { actions.onCopyRegions(true); onDismiss() }
                    ActionPill("Копировать") { actions.onCopyRegions(false); onDismiss() }
                    if (hasClipboard) ActionPill("Вставить") { actions.onPasteRegions(clip.trackId, null); onDismiss() }
                    ActionPill("К курсору") { actions.onMoveToPlayhead(); onDismiss() }
                    ActionPill("Повторить") { actions.onRepeatRegions(); onDismiss() }
                    ActionPill(if (clip.isMuted) "Включить" else "Заглушить", StudioMuteRed) { actions.onToggleMuteSelected(); onDismiss() }
                    ActionPill(if (clip.isLooped) "Петля Выкл" else "Петля Вкл", StudioLoopIndigo) { actions.onToggleLoopSelected(); onDismiss() }
                }

                HorizontalDivider(color = StudioBorder)
                ContextSectionTitle("Смещение, обрезка, разрез и склейка")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill("Сдвиг ←") { actions.onShuffleRegions(true); onDismiss() }
                    ActionPill("Сдвиг →") { actions.onShuffleRegions(false); onDismiss() }
                    ActionPill("Обрезка до след.") { actions.onTrimRegion("TRIM_TO_NEXT"); onDismiss() }
                    ActionPill("Обрезка до пред.") { actions.onTrimRegion("TRIM_TO_PREV"); onDismiss() }
                    ActionPill("Обрезать по циклу") { actions.onTrimRegion("CROP_CYCLE"); onDismiss() }
                    ActionPill("Разрез по курсору") { actions.onSplitAtPlayhead(); onDismiss() }
                    ActionPill("Разрез по циклу") { actions.onSplitByLocators(); onDismiss() }
                    ActionPill("Склеить выделенные", StudioPlayGreen) { actions.onJoinSelected(); onDismiss() }
                }

                HorizontalDivider(color = StudioBorder)
                ContextSectionTitle("Аудио, обработка и конвертация")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill("Свести на месте", StudioCyan) { actions.onOpenBounceInPlace(); onDismiss() }
                    if (clip.audioFilePath != null) {
                        ActionPill("Нормализовать", StudioCyan) { actions.onOpenNormalizeGain(); onDismiss() }
                    }
                    ActionPill("Применить аккорды") { actions.onApplyGlobalChords(clip.id); onDismiss() }
                    if (clip.audioFilePath == null) {
                        ActionPill("Разделить по нотам") { actions.onSeparateByPitch(clip.id); onDismiss() }
                        if (clip.regionTypeEnum == DefaultRegionType.PATTERN) {
                            ActionPill("Разделить по ударным", StudioCyan) { actions.onSeparateByKitPiece(); onDismiss() }
                        }
                        if (clip.regionTypeEnum != DefaultRegionType.MIDI) {
                            ActionPill("→ MIDI-регион") { actions.onConvertRegionType(DefaultRegionType.MIDI); onDismiss() }
                        }
                        if (clip.regionTypeEnum != DefaultRegionType.PATTERN) {
                            ActionPill("→ Паттерн") { actions.onConvertRegionType(DefaultRegionType.PATTERN); onDismiss() }
                        }
                        if (clip.regionTypeEnum != DefaultRegionType.SESSION_PLAYER) {
                            ActionPill("→ Генератор партий") { actions.onConvertRegionType(DefaultRegionType.SESSION_PLAYER); onDismiss() }
                        }
                    }
                    ActionPill("→ Live Loops", StudioLoopIndigo) { actions.onCopyRegionsToLiveLoops(); onDismiss() }
                }

                HorizontalDivider(color = StudioBorder)
                ContextSectionTitle("Организация")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill("Имя по треку") { actions.onRenameByTracks(); onDismiss() }
                    ActionPill("Цвет по треку") { actions.onColorByTracks(); onDismiss() }
                    ActionPill("Выбрать последующие") { actions.onSelectAllFollowing(true); onDismiss() }
                    ActionPill("Удалить", StudioMuteRed) { actions.onDeleteSelected(); onDismiss() }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть", color = StudioTextSecondary) }
        }
    )
}

@Composable
internal fun EmptyTrackContextMenuDialog(
    trackId: Long,
    beat: Double,
    hasClipboard: Boolean,
    actions: ArrangerRegionActions,
    onDismiss: () -> Unit
) {
    StudioGlassAlertDialog(
        onDismissRequest = onDismiss,
        accentRim = StudioCyan,
        maxWidth = 460.dp,
        title = { Text("Создать регион (доля ${"%.1f".format(beat)})", color = StudioTextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionMenuRow("Создать MIDI-регион") { actions.onCreateTypedRegion(trackId, beat, DefaultRegionType.MIDI); onDismiss() }
                ActionMenuRow("Создать Pattern-регион (Step Sequencer)") { actions.onCreateTypedRegion(trackId, beat, DefaultRegionType.PATTERN); onDismiss() }
                ActionMenuRow("Создать Pattern Generator регион (по Chord Track)") { actions.onCreateTypedRegion(trackId, beat, DefaultRegionType.SESSION_PLAYER); onDismiss() }
                if (hasClipboard) {
                    ActionMenuRow("Вставить скопированные регионы сюда") { actions.onPasteRegions(trackId, beat); onDismiss() }
                }
                ActionMenuRow("Выделить все регионы на дорожке") { actions.onSelectAllOnTrack(trackId); onDismiss() }
                ActionMenuRow("Выделить регионы внутри Cycle") { actions.onSelectInsideCycle(); onDismiss() }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = StudioGraphite)) {
                Text("Отмена", color = StudioTextPrimary)
            }
        }
    )
}

@Composable
private fun ContextSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary, fontWeight = FontWeight.Bold)
}

@Composable
private fun ActionPill(label: String, accent: Color = StudioTextPrimary, onClick: () -> Unit) {
    val isAccent = accent != StudioTextPrimary
    Box(
        modifier = Modifier
            .liquidGlassCapsule(selected = isAccent, accent = if (isAccent) accent else StudioCyan)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
            .testTag("ctx_${label.lowercase().replace(" ", "_")}")
    ) {
        Text(label, fontSize = 11.sp, color = accent, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ActionMenuRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(cornerRadius = 13.dp)
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text(label, fontSize = 12.sp, color = StudioTextPrimary, fontWeight = FontWeight.Medium)
    }
}
