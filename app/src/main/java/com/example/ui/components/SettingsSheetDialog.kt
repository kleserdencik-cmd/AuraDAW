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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.audio.KlopfgeistConfig
import com.example.audio.ProjectTuningConfig
import com.example.data.MoveAutomationWithRegions
import com.example.midi.AppSettingsConfig
import com.example.midi.ExternalMidiDeviceInfo
import com.example.midi.GridLinePlacement
import com.example.midi.RegionColorMode
import androidx.compose.foundation.shape.CircleShape
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioAapPurple
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanBright
import com.example.ui.theme.StudioGlassModal
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import com.example.ui.theme.liquidGlassFloatingWindow
import com.example.viewmodel.CountInLength
import com.example.viewmodel.RecordingCycleBehavior
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Clean AuraDAW Settings Modal: App Settings & Project Settings (Audio, MIDI, Metronome, A440 Tuning + Global Transpose).
 */
@Composable
fun SettingsSheetDialog(
    appSettings: AppSettingsConfig,
    klopfgeistConfig: KlopfgeistConfig,
    tuningConfig: ProjectTuningConfig,
    sampleRate: Int,
    countInLength: CountInLength,
    recordingCycleOn: RecordingCycleBehavior,
    recordingCycleOff: RecordingCycleBehavior,
    moveAutomationMode: MoveAutomationWithRegions,
    midiDevices: List<ExternalMidiDeviceInfo>,
    virtualMidiIn: Boolean,
    virtualMidiOut: Boolean,
    onUpdateAppSettings: ((AppSettingsConfig) -> AppSettingsConfig) -> Unit,
    onUpdateKlopfgeist: ((KlopfgeistConfig) -> KlopfgeistConfig) -> Unit,
    onUpdateTuning: ((ProjectTuningConfig) -> ProjectTuningConfig) -> Unit,
    onSetSampleRate: (Int) -> Unit,
    onSetCountInLength: (CountInLength) -> Unit,
    onSetRecordingCycleOn: (RecordingCycleBehavior) -> Unit,
    onSetRecordingCycleOff: (RecordingCycleBehavior) -> Unit,
    onSetMoveAutomationMode: (MoveAutomationWithRegions) -> Unit,
    onToggleVirtualMidiIn: () -> Unit,
    onToggleVirtualMidiOut: () -> Unit,
    onTestMetronomeClick: () -> Unit,
    onDismiss: () -> Unit
) {
    var topTab by remember { mutableIntStateOf(0) } // 0 = App Settings, 1 = Project Settings
    var appCategory by remember { mutableIntStateOf(0) }
    var projectCategory by remember { mutableIntStateOf(0) }

    val appCategories = listOf("Общие", "Аудио", "Запись", "MIDI", "Автоматизация", "Вид / Glass")
    val projectCategories = listOf("Общие", "Аудио", "Запись", "Метроном", "Строй (440 Hz)")
    val glass = appSettings.liquidGlassEnabled

    StudioGlassModal(
        onDismiss = onDismiss,
        accentRim = StudioCyan,
        cornerRadius = 26.dp,
        maxWidth = 760.dp,
        maxHeight = 680.dp,
        enabled = glass,
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .fillMaxHeight(0.86f)
            .testTag("settings_sheet_dialog")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = StudioCyanBright, modifier = Modifier.size(20.dp))
                    Text("Настройки AuraDAW", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = StudioTextPrimary)
                }

                LiquidSlidingPillRow(
                    selectedIndex = topTab,
                    itemCount = 2,
                    accentColor = StudioCyan,
                    pillHeight = 32.dp,
                    itemSpacing = 4.dp
                ) { registerTab ->
                    listOf("Настройки приложения", "Настройки проекта").forEachIndexed { idx, label ->
                        val selected = topTab == idx
                        Box(
                            modifier = registerTab(idx)
                                .clip(CircleShape)
                                .appleBouncyClick { topTab = idx }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("settings_tab_$idx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else StudioTextSecondary
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(active = false, shape = CircleShape, enabled = glass)
                        .appleBouncyClick(onClick = onDismiss)
                        .testTag("settings_close_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    modifier = Modifier
                        .width(164.dp)
                        .fillMaxHeight()
                        .liquidGlassCard(cornerRadius = 14.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val cats = if (topTab == 0) appCategories else projectCategories
                    val activeIdx = if (topTab == 0) appCategory else projectCategory
                    cats.forEachIndexed { idx, name ->
                        val active = idx == activeIdx
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassCapsule(active = active, accent = StudioCyan, shape = RoundedCornerShape(10.dp), enabled = glass)
                                .appleBouncyClick {
                                    if (topTab == 0) appCategory = idx else projectCategory = idx
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("settings_cat_${topTab}_$idx")
                        ) {
                            Text(
                                text = name,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else StudioTextSecondary
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .liquidGlassCard(cornerRadius = 14.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (topTab == 0) {
                        when (appCategory) {
                            0 -> {
                                SettingsSectionTitle("Общие настройки приложения")
                                SettingsToggleRow(
                                    title = "Работа аудио в фоне",
                                    subtitle = "Продолжать воспроизведение при переключении приложений",
                                    checked = appSettings.runInBackground,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(runInBackground = v) } }
                                )
                                SettingsToggleRow(
                                    title = "Выделять регионы при выборе дорожки",
                                    subtitle = "Автоматически выделять все регионы выбранной дорожки",
                                    checked = appSettings.selectRegionsOnTrackSelection,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(selectRegionsOnTrackSelection = v) } }
                                )
                                SettingsToggleRow(
                                    title = "Выбирать дорожку при нажатии на регион",
                                    subtitle = "Активировать дорожку при выборе любого её региона",
                                    checked = appSettings.selectTrackOnRegionSelection,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(selectTrackOnRegionSelection = v) } }
                                )
                            }
                            1 -> {
                                SettingsSectionTitle("Аудиоустройства и I/O буфер")
                                Text(
                                    "Размер аудио-буфера: ${appSettings.ioBufferSize} сэмплов (${(appSettings.ioBufferSize * 1000 / 44100)} мс · Float32)",
                                    fontSize = 12.sp,
                                    color = StudioTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf(
                                        512 to "Low Latency (512)",
                                        1024 to "Balanced (1024)",
                                        2048 to "Safe (2048)"
                                    ).forEach { (sz, label) ->
                                        SettingsChoiceChip(
                                            label = label,
                                            selected = appSettings.ioBufferSize == sz,
                                            onClick = { onUpdateAppSettings { it.copy(ioBufferSize = sz) } }
                                        )
                                    }
                                }
                                SettingsToggleRow(
                                    title = "Multi-Core DSP (Многопоточный рендер)",
                                    subtitle = "Параллельный рендер дорожек и эффектов на 2–3 аудиопотоках с ADPF",
                                    checked = appSettings.multiCoreDsp,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(multiCoreDsp = v) } }
                                )
                                SettingsSliderRow(
                                    label = "Входное усиление (Input Gain)",
                                    valueText = String.format(Locale.US, "%+.1f dB", appSettings.inputGainDb),
                                    value = ((appSettings.inputGainDb + 12f) / 36f).coerceIn(0f, 1f),
                                    onValueChange = { f -> onUpdateAppSettings { it.copy(inputGainDb = -12f + f * 36f) } }
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                SettingsToggleRow(
                                    title = "Программный мониторинг",
                                    subtitle = "Слышать эффекты и инструменты в реальном времени при записи",
                                    checked = appSettings.softwareMonitoring,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(softwareMonitoring = v) } }
                                )
                                SettingsToggleRow(
                                    title = "Автомониторинг входа",
                                    subtitle = "Автоматически переключать мониторинг при старте записи",
                                    checked = appSettings.autoInputMonitoring,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(autoInputMonitoring = v) } }
                                )
                                SettingsToggleRow(
                                    title = "Автозаморозка дорожек",
                                    subtitle = "Автоматическая заморозка неактивных ресурсоёмких дорожек",
                                    checked = appSettings.autoFreeze,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(autoFreeze = v) } }
                                )
                            }
                            2 -> {
                                SettingsSectionTitle("Формат записи WAV и перекрытия MIDI")
                                Text("Разрядность WAV (Bit Depth)", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(16 to "16-bit", 24 to "24-bit", 32 to "32-bit Float").forEach { (bits, lbl) ->
                                        SettingsChoiceChip(
                                            label = lbl,
                                            selected = appSettings.recordBitDepth == bits,
                                            onClick = { onUpdateAppSettings { it.copy(recordBitDepth = bits) } }
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                Text("Перекрытие MIDI при включённом цикле", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    RecordingCycleBehavior.entries.forEach { b ->
                                        SettingsChoiceChip(b.label, recordingCycleOn == b) { onSetRecordingCycleOn(b) }
                                    }
                                }
                                Text("Перекрытие MIDI при выключенном цикле", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    RecordingCycleBehavior.entries.forEach { b ->
                                        SettingsChoiceChip(b.label, recordingCycleOff == b) { onSetRecordingCycleOff(b) }
                                    }
                                }
                            }
                            3 -> {
                                SettingsSectionTitle("Внешние и виртуальные MIDI-порты")
                                SettingsToggleRow("Виртуальный MIDI-вход", "Принимать MIDI от других приложений", virtualMidiIn) { onToggleVirtualMidiIn() }
                                SettingsToggleRow("Виртуальный MIDI-выход", "Отправлять MIDI наружу", virtualMidiOut) { onToggleVirtualMidiOut() }
                                Text(
                                    text = if (midiDevices.isEmpty()) "Подключённые USB/BT MIDI-контроллеры не найдены"
                                    else "Активные MIDI-устройства: ${midiDevices.joinToString { it.name }}",
                                    fontSize = 11.sp,
                                    color = StudioCyanBright
                                )
                            }
                            4 -> {
                                SettingsSectionTitle("Автоматизация при перемещении регионов")
                                Text("Переносить автоматизацию вместе с регионами", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MoveAutomationWithRegions.entries.forEach { m ->
                                        SettingsChoiceChip(m.label, moveAutomationMode == m) { onSetMoveAutomationMode(m) }
                                    }
                                }
                            }
                            5 -> {
                                SettingsSectionTitle("Интерфейс и отображение")
                                SettingsToggleRow(
                                    title = "Полупрозрачный стиль панелей",
                                    subtitle = "Мягкая подсветка контуров и панелей управления",
                                    checked = appSettings.liquidGlassEnabled,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(liquidGlassEnabled = v) } }
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                Text("Цвет новых регионов", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RegionColorMode.entries.forEach { rm ->
                                        SettingsChoiceChip(rm.label, appSettings.regionColorMode == rm) {
                                            onUpdateAppSettings { it.copy(regionColorMode = rm) }
                                        }
                                    }
                                }
                                Text("Линии сетки (Grid Lines)", fontSize = 12.sp, color = StudioTextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GridLinePlacement.entries.forEach { gp ->
                                        SettingsChoiceChip(gp.label, appSettings.gridLinePlacement == gp) {
                                            onUpdateAppSettings { it.copy(gridLinePlacement = gp) }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        when (projectCategory) {
                            0 -> {
                                SettingsSectionTitle("Общие настройки проекта")
                                SettingsToggleRow(
                                    title = "Загружать только нужные плагины",
                                    subtitle = "Экономия RAM и CPU для неактивных дорожек",
                                    checked = appSettings.loadOnlyNeededPlugins,
                                    onCheckedChange = { v -> onUpdateAppSettings { it.copy(loadOnlyNeededPlugins = v) } }
                                )
                            }
                            1 -> {
                                SettingsSectionTitle("Частота дискретизации проекта")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(44100 to "44.1 kHz", 48000 to "48.0 kHz").forEach { (sr, lbl) ->
                                        SettingsChoiceChip(lbl, sampleRate == sr) { onSetSampleRate(sr) }
                                    }
                                }
                                Text(
                                    "Аудиодвижок синхронизирован с частотой $sampleRate Гц.",
                                    fontSize = 11.sp,
                                    color = StudioTextSecondary
                                )
                            }
                            2 -> {
                                SettingsSectionTitle("Отсчёт перед записью (Count-In)")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    CountInLength.entries.forEach { ci ->
                                        SettingsChoiceChip(ci.label, countInLength == ci) { onSetCountInLength(ci) }
                                    }
                                }
                            }
                            3 -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SettingsSectionTitle("Метроном (Click DSP)")
                                    Button(
                                        onClick = onTestMetronomeClick,
                                        colors = ButtonDefaults.buttonColors(containerColor = StudioAapPurple),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Тест клика", fontSize = 11.sp)
                                    }
                                }
                                SettingsToggleRow("Сильная доля такта (Bar)", "MIDI Note ${klopfgeistConfig.barNote}", klopfgeistConfig.barEnabled) { v ->
                                    onUpdateKlopfgeist { it.copy(barEnabled = v) }
                                }
                                SettingsToggleRow("Доля (Beat)", "MIDI Note ${klopfgeistConfig.beatNote}", klopfgeistConfig.beatEnabled) { v ->
                                    onUpdateKlopfgeist { it.copy(beatEnabled = v) }
                                }
                                SettingsToggleRow("Деления 1/16 (Division)", "MIDI Note ${klopfgeistConfig.divisionNote}", klopfgeistConfig.divisionEnabled) { v ->
                                    onUpdateKlopfgeist { it.copy(divisionEnabled = v) }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                SettingsSliderRow(
                                    label = "Тембр клика (Мягкий ↔ Звонкий)",
                                    valueText = "${(klopfgeistConfig.tone * 100).roundToInt()}%",
                                    value = klopfgeistConfig.tone,
                                    onValueChange = { v -> onUpdateKlopfgeist { it.copy(tone = v) } }
                                )
                                SettingsSliderRow(
                                    label = "Громкость метронома",
                                    valueText = "${(klopfgeistConfig.volume * 100).roundToInt()}%",
                                    value = klopfgeistConfig.volume,
                                    onValueChange = { v -> onUpdateKlopfgeist { it.copy(volume = v) } }
                                )
                            }
                            4 -> {
                                SettingsSectionTitle("Строй проекта (A440 Гц) и транспонирование")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .liquidGlassCard(cornerRadius = 12.dp, accent = StudioPlayGreen, highlighted = true)
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("Эталонная частота A4", fontSize = 11.sp, color = StudioTextSecondary)
                                        Text(
                                            String.format(Locale.US, "%.1f Гц (%+.1f ct)  ·  Трансп. %+d пт", tuningConfig.referenceA4Hz, tuningConfig.tuneCents, tuningConfig.globalTranspose),
                                            style = MonoReadoutSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                            color = StudioPlayGreen
                                        )
                                    }
                                    TextButton(onClick = { onUpdateTuning { ProjectTuningConfig() } }) {
                                        Text("Сброс 440 Гц", fontSize = 11.sp, color = StudioCyanBright)
                                    }
                                }
                                SettingsSliderRow(
                                    label = "Тонкая подстройка (−50..+50 ct)",
                                    valueText = String.format(Locale.US, "%+.1f ct", tuningConfig.tuneCents),
                                    value = ((tuningConfig.tuneCents + 50f) / 100f).coerceIn(0f, 1f),
                                    onValueChange = { f -> onUpdateTuning { it.copy(tuneCents = -50f + f * 100f) } }
                                )
                                SettingsSliderRow(
                                    label = "Общее транспонирование (−12..+12 полутонов)",
                                    valueText = "${if (tuningConfig.globalTranspose >= 0) "+" else ""}${tuningConfig.globalTranspose} пт",
                                    value = ((tuningConfig.globalTranspose + 12) / 24f).coerceIn(0f, 1f),
                                    onValueChange = { f -> onUpdateTuning { it.copy(globalTranspose = ((f * 24f).roundToInt() - 12).coerceIn(-12, 12)) } }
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
private fun SettingsSectionTitle(text: String) {
    Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = StudioCyanBright)
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioTextPrimary)
            Text(subtitle, fontSize = 10.sp, color = StudioTextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = StudioCyan)
        )
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 11.sp, color = StudioTextSecondary)
            Text(valueText, style = MonoReadoutSmall, color = StudioCyanBright)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(thumbColor = StudioCyanBright, activeTrackColor = StudioCyan)
        )
    }
}

@Composable
private fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    accent: Color = StudioCyan,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .liquidGlassCapsule(active = selected, accent = accent, shape = RoundedCornerShape(10.dp))
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else StudioTextSecondary
        )
    }
}
