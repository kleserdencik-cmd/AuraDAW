package com.example.plugins.sampler

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.sampler.kontakt.GroupAnalysisSummary
import com.example.plugins.sampler.kontakt.SamplerLiveGroupRegistry
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioDangerRed
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioLcdBg
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelHigh
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val SamplerAccent = Color(0xFF00D4B4)
private val SamplerSfzBadge = Color(0xFFFFB020)
private val SamplerMsBadge = Color(0xFF9B7BFF)
private val SamplerDsBadge = Color(0xFF38BDF8)
private val SamplerNkiBadge = Color(0xFFFF6B4A)

/**
 * Flagship bespoke Compose editor for **AuraSampler** (.sf2 / .sfz multi-sampler).
 * Registered in [com.example.plugins.ui.PluginCustomUiRegistry].
 */
@Composable
fun AuraSamplerScreen(ctx: PluginUiContext) {
    val context = LocalContext.current
    val libraries by SamplerLibraryManager.libraries.collectAsState()
    val scope = rememberCoroutineScope()

    val currentLibPath = ctx.libraryPath
    val (currentBank, currentPreset) = remember(ctx.presetId) {
        SamplerPresetRef.parseBankPreset(ctx.presetId)
    }

    var presets by remember(currentLibPath) { mutableStateOf<List<SamplerPresetRef>>(emptyList()) }
    var isListingPresets by remember(currentLibPath) { mutableStateOf(false) }
    var presetSearch by remember { mutableStateOf("") }
    var libraryToDelete by remember { mutableStateOf<SamplerLibraryEntry?>(null) }

    // Async operation status for .multisample Export & Smart Folder Auto-Mapper
    var ioBusy by remember { mutableStateOf(false) }
    var ioProgress by remember { mutableStateOf(0f) }
    var ioStage by remember { mutableStateOf("") }
    var ioBannerMessage by remember { mutableStateOf<String?>(null) }
    var ioBannerError by remember { mutableStateOf(false) }

    // Auto-Map preview state
    var autoMapPreview by remember { mutableStateOf<FolderAutoMapper.AutoMapPreview?>(null) }
    var pendingSaveFromAutoMap by remember { mutableStateOf(false) }
    var pendingSaveExcludeMuted by remember { mutableStateOf(false) }

    // Live telemetry polling (voice count, active keyswitch, loading state, key map, Decent Sampler UI, Group Manager)
    var activeVoices by remember { mutableIntStateOf(0) }
    var activeKeyswitch by remember { mutableIntStateOf(-1) }
    var loadedMeta by remember { mutableStateOf<SamplerTelemetry.LoadedMeta?>(null) }
    var decentBundle by remember { mutableStateOf<DecentLoadedUiBundle?>(null) }
    var liveGroupBundle by remember { mutableStateOf<SamplerLiveGroupRegistry.LiveInstrumentBundle?>(null) }
    var liveGroupAnalysisOverride by remember(currentLibPath, currentBank, currentPreset) {
        mutableStateOf<GroupAnalysisSummary?>(null)
    }
    var showGroupManagerSheet by remember { mutableStateOf(false) }
    var showDecentCustomUi by remember(currentLibPath, currentBank, currentPreset) { mutableStateOf(true) }

    // SAF Launcher: Export current instrument or Auto-Mapped instrument to `.multisample`
    val saveMultisampleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { targetUri ->
        val fromAutoMap = pendingSaveFromAutoMap
        val excludeMuted = pendingSaveExcludeMuted
        pendingSaveFromAutoMap = false
        pendingSaveExcludeMuted = false
        if (targetUri == null) return@rememberLauncherForActivityResult

        scope.launch {
            ioBusy = true
            ioProgress = 0.05f
            ioStage = "Подготовка .multisample…"
            ioBannerMessage = null
            ioBannerError = false

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val activeBundle = if (!fromAutoMap) liveGroupBundle else null
                    val inst: SamplerInstrument = if (fromAutoMap) {
                        val preview = autoMapPreview ?: error("Нет данных авто-маппинга")
                        FolderAutoMapper.buildInstrument(context, preview) { p, msg ->
                            ioProgress = p * 0.45f
                            ioStage = msg
                        } ?: error("Не удалось декодировать аудиофайлы из папки")
                    } else {
                        activeBundle?.instrument ?: run {
                            val path = currentLibPath?.takeIf { it.isNotBlank() }
                                ?: error("Сначала загрузите инструмент")
                            SamplerLibraryManager.loadInstrumentBlocking(path, currentBank, currentPreset) { p, msg ->
                                ioProgress = p * 0.35f
                                ioStage = msg
                            } ?: error("Не удалось прочитать текущий инструмент для экспорта")
                        }
                    }

                    MultisampleSaver.saveToUri(
                        context = context,
                        uri = targetUri,
                        instrument = inst,
                        macroParams = ctx.params,
                        excludeMutedGroups = !fromAutoMap && excludeMuted,
                        liveGroupState = activeBundle?.state,
                        onProgress = { p, msg ->
                            ioProgress = 0.45f + p * 0.55f
                            ioStage = msg
                        }
                    ).getOrThrow()
                    inst.presetName
                }
            }

            ioBusy = false
            ioProgress = 0f
            ioStage = ""
            result.fold(
                onSuccess = { savedName ->
                    if (fromAutoMap) autoMapPreview = null
                    ioBannerError = false
                    ioBannerMessage = "Сохранено в .multisample: $savedName"
                },
                onFailure = { err ->
                    ioBannerError = true
                    ioBannerMessage = err.message ?: "Ошибка сохранения .multisample"
                }
            )
        }
    }

    // SAF Launcher: Pick a folder for Smart Auto-Mapper (zero storage permissions)
    val autoMapFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            ioBusy = true
            ioProgress = 0.08f
            ioStage = "Сканирование папки…"
            ioBannerMessage = null
            ioBannerError = false

            val preview = withContext(Dispatchers.IO) {
                FolderAutoMapper.scanDocumentTree(
                    context = context,
                    treeUri = treeUri,
                    onProgress = { p, msg ->
                        ioProgress = p
                        ioStage = msg
                    }
                )
            }

            ioBusy = false
            ioProgress = 0f
            ioStage = ""
            if (preview.totalFiles == 0) {
                ioBannerError = true
                ioBannerMessage = "В выбранной папке не найдены аудиофайлы (.wav, .flac, .ogg)"
            } else {
                autoMapPreview = preview
            }
        }
    }

    LaunchedEffect(currentLibPath) {
        if (!currentLibPath.isNullOrBlank()) {
            isListingPresets = true
            presets = SamplerLibraryManager.listPresets(currentLibPath)
            isListingPresets = false
        } else {
            presets = emptyList()
        }
    }

    LaunchedEffect(currentLibPath, currentBank, currentPreset) {
        while (true) {
            activeVoices = SamplerTelemetry.getActiveVoices(currentLibPath, currentBank, currentPreset)
            activeKeyswitch = SamplerTelemetry.getActiveKeyswitch(currentLibPath, currentBank, currentPreset)
            loadedMeta = SamplerTelemetry.getMeta(currentLibPath, currentBank, currentPreset)
            decentBundle = DecentUiRegistry.get(currentLibPath, currentBank, currentPreset)
            liveGroupBundle = SamplerLiveGroupRegistry.get(currentLibPath, currentBank, currentPreset)
            delay(80L)
        }
    }

    val params = ctx.params
    val specsById = remember(ctx.descriptor) { ctx.descriptor.parameters.associateBy { it.id } }
    fun pVal(id: String): Float = params[id] ?: specsById[id]?.defaultValue ?: 0.5f

    val attackVal = pVal("attack")
    val decayVal = pVal("decay")
    val sustainVal = pVal("sustain")
    val releaseVal = pVal("release")
    val cutoffVal = pVal("cutoff")
    val resVal = pVal("resonance")
    val velCutVal = pVal("vel_to_filter")
    val filterModeIdx = pVal("filter_mode").roundToInt().coerceIn(0, 5)
    val dynamicsCc1Val = pVal("dynamics_cc1")
    val gainVal = pVal("gain")
    val transposeVal = pVal("transpose")
    val fineVal = pVal("fine_tune")
    val widthVal = pVal("stereo_width")
    val velCurveIdx = pVal("vel_curve").roundToInt().coerceIn(0, 2)

    val trackId = ctx.trackId

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_sampler_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ============================================================
        // 1. TOP SECTION: LIBRARY & PRESET MANAGER
        // ============================================================
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = StudioPanelHigh,
            border = BorderStroke(1.dp, SamplerAccent.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header row: status + Voices counter + Import buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SamplerAccent.copy(alpha = 0.16f))
                                .border(1.dp, SamplerAccent.copy(alpha = 0.6f), RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = SamplerAccent, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = loadedMeta?.presetName?.takeIf { it.isNotBlank() }
                                        ?: libraries.firstOrNull { it.filePath == currentLibPath }?.name
                                        ?: "Библиотека не выбрана",
                                    color = StudioTextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (loadedMeta?.isLoading == true || isListingPresets) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = SamplerAccent
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Voices: $activeVoices/${AuraSamplerInstance.MAX_VOICES}",
                                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = if (activeVoices > 0) StudioPlayGreen else StudioTextSecondary,
                                    modifier = Modifier.testTag("sampler_voices_counter")
                                )
                                loadedMeta?.let { meta ->
                                    if (!meta.errorMessage.isNullOrBlank()) {
                                        Text(
                                            text = "· ${meta.errorMessage}",
                                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                            color = StudioDangerRed,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    } else if (meta.zoneCount > 0) {
                                        Text(
                                            text = "· ${meta.zoneCount} зон",
                                            style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                            color = StudioTextMuted
                                        )
                                        if (meta.formatTag.isNotBlank()) {
                                            val fmtColor = when (meta.formatTag) {
                                                "SF3" -> StudioCyan
                                                "SFZ" -> SamplerSfzBadge
                                                "MS" -> SamplerMsBadge
                                                "DS" -> SamplerDsBadge
                                                "NKI" -> SamplerNkiBadge
                                                else -> SamplerAccent
                                            }
                                            EngineFeatureBadge(meta.formatTag, fmtColor)
                                        }
                                        if (meta.hasDfdStreams) {
                                            EngineFeatureBadge("DFD", StudioCyan)
                                        }
                                        if (meta.hasRoundRobin) {
                                            EngineFeatureBadge("RR", StudioPlayGreen)
                                        }
                                        if (meta.keyswitchKeys.any { it }) {
                                            EngineFeatureBadge("KS", StudioSoloAmber)
                                        }
                                        if (meta.hasCcCrossfade) {
                                            EngineFeatureBadge("XF", StudioCyan)
                                        }
                                        if (meta.hasReleaseTriggers) {
                                            EngineFeatureBadge("RT", SamplerSfzBadge)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Compact Import Actions
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ImportActionPill(
                            label = "+ Файл (.sf2/.ms/.ds/.nki)",
                            icon = Icons.Default.AudioFile,
                            accent = SamplerAccent,
                            testTag = "sampler_import_sf2_btn",
                            onClick = { trackId?.let { ctx.onRequestImportSf2?.invoke(it) } }
                        )
                        ImportActionPill(
                            label = "+ Папка",
                            icon = Icons.Default.FolderOpen,
                            accent = SamplerSfzBadge,
                            testTag = "sampler_import_sfz_folder_btn",
                            onClick = { trackId?.let { ctx.onRequestImportSfzFolder?.invoke(it) } }
                        )
                        ImportActionPill(
                            label = "+ .zip",
                            icon = Icons.Default.Archive,
                            accent = StudioCyan,
                            testTag = "sampler_import_sfz_zip_btn",
                            onClick = { trackId?.let { ctx.onRequestImportSfzZip?.invoke(it) } }
                        )
                    }
                }

                // Native .multisample Tools Row: Auto-Map Folder + Group Manager + Save Instrument (.multisample)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ImportActionPill(
                        label = "Авто-маппинг папки",
                        icon = Icons.Default.AutoAwesome,
                        accent = SamplerMsBadge,
                        testTag = "sampler_automap_folder_btn",
                        onClick = { if (!ioBusy) autoMapFolderLauncher.launch(null) }
                    )
                    if (liveGroupBundle != null) {
                        val grpCount = liveGroupBundle?.state?.groupCount ?: 0
                        ImportActionPill(
                            label = "Группы ($grpCount)",
                            icon = Icons.Default.Tune,
                            accent = SamplerNkiBadge,
                            testTag = "sampler_group_manager_btn",
                            onClick = { showGroupManagerSheet = true }
                        )
                    }
                    if (!currentLibPath.isNullOrBlank()) {
                        ImportActionPill(
                            label = "Сохранить .multisample",
                            icon = Icons.Default.Save,
                            accent = SamplerAccent,
                            testTag = "sampler_save_multisample_btn",
                            onClick = {
                                if (!ioBusy) {
                                    pendingSaveFromAutoMap = false
                                    pendingSaveExcludeMuted = false
                                    val baseName = loadedMeta?.presetName?.takeIf { it.isNotBlank() }
                                        ?: libraries.firstOrNull { it.filePath == currentLibPath }?.name
                                        ?: "Instrument"
                                    val safe = MultisampleSaver.sanitizeFileComponent(baseName).ifBlank { "Instrument" }
                                    saveMultisampleLauncher.launch("$safe.multisample")
                                }
                            }
                        )
                    }
                }

                // Overlapping Groups / True Legato Alert Banner with Quick Jump to Group Manager
                val hasOverlapWarning = liveGroupAnalysisOverride?.hasOverlappingGroups
                    ?: loadedMeta?.hasOverlappingGroups
                    ?: false
                val overlapSummaryText = liveGroupAnalysisOverride?.warningMessage?.takeIf { it.isNotBlank() }
                    ?: loadedMeta?.overlapSummary?.takeIf { it.isNotBlank() }
                    ?: "Обнаружены перекрывающиеся слои. Откройте Менеджер групп для настройки."
                if (hasOverlapWarning && liveGroupBundle != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioSoloAmber.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, StudioSoloAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sampler_overlap_warning_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                text = overlapSummaryText,
                                color = StudioTextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = StudioSoloAmber.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, StudioSoloAmber),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .clickable { showGroupManagerSheet = true }
                                    .testTag("sampler_overlap_open_groups_btn")
                            ) {
                                Text(
                                    text = "Группы",
                                    color = StudioSoloAmber,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Async Export / Auto-Map Progress & Result Banner
                if (ioBusy && autoMapPreview == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sampler_io_progress"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ioStage.ifBlank { "Обработка…" },
                                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                color = SamplerMsBadge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${(ioProgress.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = StudioTextSecondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { ioProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = SamplerMsBadge,
                            trackColor = StudioObsidian
                        )
                    }
                } else if (!ioBannerMessage.isNullOrBlank()) {
                    val bannerColor = if (ioBannerError) StudioDangerRed else StudioPlayGreen
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = bannerColor.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, bannerColor.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { ioBannerMessage = null }
                            .testTag("sampler_io_banner")
                    ) {
                        Text(
                            text = ioBannerMessage.orEmpty(),
                            color = bannerColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Async Loading Progress Strip (non-blocking SFZ v2 / SF3 Ogg decode progress)
                if (loadedMeta?.isLoading == true) {
                    val progress = loadedMeta?.loadProgress?.coerceIn(0.05f, 1f) ?: 0.1f
                    val stage = loadedMeta?.loadStage?.takeIf { it.isNotBlank() } ?: "Загрузка инструмента…"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sampler_loading_progress"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stage,
                                style = MonoReadoutSmall.copy(fontSize = 10.sp),
                                color = SamplerAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${(progress * 100f).roundToInt()}%",
                                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = StudioTextSecondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = SamplerAccent,
                            trackColor = StudioObsidian
                        )
                    }
                }

                if (libraries.isEmpty()) {
                    // Polished Empty State Card
                    SamplerEmptyLibraryCard(
                        onImportSf2 = { trackId?.let { ctx.onRequestImportSf2?.invoke(it) } },
                        onImportSfzFolder = { trackId?.let { ctx.onRequestImportSfzFolder?.invoke(it) } },
                        onImportSfzZip = { trackId?.let { ctx.onRequestImportSfzZip?.invoke(it) } }
                    )
                } else {
                    // Installed Libraries Horizontal Ribbon
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(libraries, key = { idx, lib -> "${idx}_${lib.id}" }) { _, lib ->
                            val isSelected = lib.filePath == currentLibPath
                            val badgeColor = when (lib.format) {
                                SamplerLibraryFormat.SF2 -> SamplerAccent
                                SamplerLibraryFormat.SF3 -> StudioCyan
                                SamplerLibraryFormat.MULTISAMPLE -> SamplerMsBadge
                                SamplerLibraryFormat.DECENT_SAMPLER -> SamplerDsBadge
                                SamplerLibraryFormat.NKI -> SamplerNkiBadge
                                else -> SamplerSfzBadge
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) badgeColor.copy(alpha = 0.16f) else StudioLcdBg,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) badgeColor else StudioBorder
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (!isSelected) {
                                            ctx.onSelectLibraryAndPreset?.invoke(lib.filePath, "0:0")
                                        }
                                    }
                                    .testTag("sampler_lib_card_${lib.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = badgeColor.copy(alpha = 0.22f)
                                    ) {
                                        Text(
                                            text = lib.format.badge,
                                            style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = badgeColor,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = lib.name,
                                            color = StudioTextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = lib.sizeLabel,
                                            style = MonoReadoutSmall.copy(fontSize = 9.sp),
                                            color = StudioTextMuted
                                        )
                                    }
                                    IconButton(
                                        onClick = { libraryToDelete = lib },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Удалить библиотеку",
                                            tint = StudioTextMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Banks & Presets List (for selected SF2 or multi-SFZ library)
                    if (!currentLibPath.isNullOrBlank()) {
                        val filteredPresets = remember(presets, presetSearch) {
                            val q = presetSearch.trim().lowercase()
                            if (q.isEmpty()) presets
                            else presets.filter {
                                it.name.lowercase().contains(q) || it.displayCode.contains(q)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = presetSearch,
                                onValueChange = { presetSearch = it },
                                placeholder = { Text("Поиск банка / пресета (${presets.size})…", fontSize = 11.sp, color = StudioTextMuted) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = StudioTextMuted, modifier = Modifier.size(16.dp)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("sampler_preset_search"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SamplerAccent,
                                    unfocusedBorderColor = StudioBorder,
                                    focusedContainerColor = StudioObsidian,
                                    unfocusedContainerColor = StudioObsidian,
                                    focusedTextColor = StudioTextPrimary,
                                    unfocusedTextColor = StudioTextPrimary
                                ),
                                shape = RoundedCornerShape(9.dp)
                            )

                            Button(
                                onClick = { trackId?.let { ctx.onAuditionChord?.invoke(it) } },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SamplerAccent,
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("sampler_audition_chord_btn")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Предпрослушивание", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Тест", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (filteredPresets.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StudioObsidian,
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (filteredPresets.size <= 3) (filteredPresets.size * 44 + 12).dp else 164.dp)
                            ) {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    itemsIndexed(filteredPresets, key = { idx, pr -> "${pr.bank}:${pr.preset}:$idx" }) { _, pr ->
                                        val isActive = pr.bank == currentBank && pr.preset == currentPreset
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(if (isActive) SamplerAccent.copy(alpha = 0.2f) else Color.Transparent)
                                                .border(
                                                    width = if (isActive) 1.dp else 0.dp,
                                                    color = if (isActive) SamplerAccent.copy(alpha = 0.7f) else Color.Transparent,
                                                    shape = RoundedCornerShape(7.dp)
                                                )
                                                .clickable {
                                                    ctx.onSelectLibraryAndPreset?.invoke(currentLibPath, pr.idKey)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = pr.displayCode,
                                                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                    color = if (isActive) SamplerAccent else StudioTextMuted
                                                )
                                                Text(
                                                    text = pr.name,
                                                    color = if (isActive) StudioTextPrimary else StudioTextSecondary,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isActive && loadedMeta?.isLoading == true) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(12.dp),
                                                    strokeWidth = 1.8.dp,
                                                    color = SamplerAccent
                                                )
                                            } else if (isActive) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(SamplerAccent)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ============================================================
        // 2. DECENT SAMPLER DYNAMIC UI OR STANDARD AURASAMPLER ENGINE
        // ============================================================
        val activeDsBundle = decentBundle
        val hasCustomDsUi = activeDsBundle != null && activeDsBundle.ui.hasVisibleUi
        if (hasCustomDsUi) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sampler_ds_view_switcher"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (showDecentCustomUi) SamplerDsBadge.copy(alpha = 0.22f) else StudioObsidian,
                    border = BorderStroke(1.dp, if (showDecentCustomUi) SamplerDsBadge else StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showDecentCustomUi = true }
                        .testTag("sampler_tab_decent_ui")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = "Интерфейс библиотеки (DS)",
                            color = if (showDecentCustomUi) SamplerDsBadge else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (showDecentCustomUi) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (!showDecentCustomUi) SamplerAccent.copy(alpha = 0.22f) else StudioObsidian,
                    border = BorderStroke(1.dp, if (!showDecentCustomUi) SamplerAccent else StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showDecentCustomUi = false }
                        .testTag("sampler_tab_engine_ui")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = "Движок AuraSampler",
                            color = if (!showDecentCustomUi) SamplerAccent else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (!showDecentCustomUi) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (hasCustomDsUi && showDecentCustomUi) {
            DecentSamplerPanel(
                bundle = activeDsBundle!!,
                onMacroParamChange = ctx.onParamChange
            )
        } else {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 680.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AdsrEnvelopeCard(
                        attack = attackVal,
                        decay = decayVal,
                        sustain = sustainVal,
                        release = releaseVal,
                        specsById = specsById,
                        onParamChange = ctx.onParamChange,
                        modifier = Modifier.weight(1.25f)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilterControlCard(
                            cutoff = cutoffVal,
                            resonance = resVal,
                            velToFilter = velCutVal,
                            filterModeIdx = filterModeIdx,
                            dynamicsCc1 = dynamicsCc1Val,
                            specsById = specsById,
                            onParamChange = ctx.onParamChange
                        )
                        TuningAndPlayCard(
                            transpose = transposeVal,
                            fineTune = fineVal,
                            stereoWidth = widthVal,
                            gain = gainVal,
                            velCurveIdx = velCurveIdx,
                            sustainHoldActive = ctx.sustainHoldActive,
                            specsById = specsById,
                            onParamChange = ctx.onParamChange,
                            onToggleSustainHold = {
                                trackId?.let { tid -> ctx.onToggleSustainHold?.invoke(tid, !ctx.sustainHoldActive) }
                            }
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AdsrEnvelopeCard(
                        attack = attackVal,
                        decay = decayVal,
                        sustain = sustainVal,
                        release = releaseVal,
                        specsById = specsById,
                        onParamChange = ctx.onParamChange
                    )
                    FilterControlCard(
                        cutoff = cutoffVal,
                        resonance = resVal,
                        velToFilter = velCutVal,
                        filterModeIdx = filterModeIdx,
                        dynamicsCc1 = dynamicsCc1Val,
                        specsById = specsById,
                        onParamChange = ctx.onParamChange
                    )
                    TuningAndPlayCard(
                        transpose = transposeVal,
                        fineTune = fineVal,
                        stereoWidth = widthVal,
                        gain = gainVal,
                        velCurveIdx = velCurveIdx,
                        sustainHoldActive = ctx.sustainHoldActive,
                        specsById = specsById,
                        onParamChange = ctx.onParamChange,
                        onToggleSustainHold = {
                            trackId?.let { tid -> ctx.onToggleSustainHold?.invoke(tid, !ctx.sustainHoldActive) }
                        }
                    )
                }
            }
        }
        }

        // ============================================================
        // 3. INTERACTIVE SFZ KEYSWITCH ARTICULATIONS STRIP
        // ============================================================
        val ksMeta = loadedMeta
        if (ksMeta != null && ksMeta.keyswitchKeys.any { it }) {
            KeyswitchArticulationsCard(
                keyswitchKeys = ksMeta.keyswitchKeys,
                keyswitchLabels = ksMeta.keyswitchLabels,
                activeKeyswitch = activeKeyswitch,
                onSelectKeyswitch = { ksMidi ->
                    trackId?.let { tid -> ctx.onAuditionNote?.invoke(tid, ksMidi) }
                }
            )
        }

        // ============================================================
        // 4. COMPACT KEY MAP STRIP (88 KEYS, INTERACTIVE AUDITION)
        // ============================================================
        KeyMapStripCard(
            coveredKeys = loadedMeta?.coveredKeys ?: BooleanArray(128),
            keyswitchKeys = loadedMeta?.keyswitchKeys ?: BooleanArray(128),
            activeKeyswitch = activeKeyswitch,
            keyswitchLabels = loadedMeta?.keyswitchLabels ?: emptyMap(),
            decentKeyboardColors = activeDsBundle?.ui?.keyboardColors.orEmpty(),
            onTapKey = { pitch -> trackId?.let { tid -> ctx.onAuditionNote?.invoke(tid, pitch) } }
        )
    }

    // Group Manager & True Legato Wizard Sheet
    val activeGroupBundle = liveGroupBundle
    if (showGroupManagerSheet && activeGroupBundle != null) {
        InstrumentGroupManagerSheet(
            bundle = activeGroupBundle,
            onDismiss = { showGroupManagerSheet = false },
            onAnalysisUpdated = { updated -> liveGroupAnalysisOverride = updated },
            onRequestExportMultisample = { excludeMuted ->
                if (!ioBusy) {
                    showGroupManagerSheet = false
                    pendingSaveFromAutoMap = false
                    pendingSaveExcludeMuted = excludeMuted
                    val baseName = activeGroupBundle.instrument.presetName.takeIf { it.isNotBlank() }
                        ?: loadedMeta?.presetName?.takeIf { it.isNotBlank() }
                        ?: "Instrument"
                    val safe = MultisampleSaver.sanitizeFileComponent(baseName).ifBlank { "Instrument" }
                    saveMultisampleLauncher.launch("$safe.multisample")
                }
            }
        )
    }

    // Smart Folder Auto-Mapper Preview & Configuration Dialog
    autoMapPreview?.let { currentPreview ->
        SamplerAutoMapDialog(
            preview = currentPreview,
            isBusy = ioBusy,
            busyProgress = ioProgress,
            busyStatus = ioStage,
            onOptionsChange = { newOpts ->
                autoMapPreview = FolderAutoMapper.computePreview(currentPreview.items, newOpts)
            },
            onLoadIntoSampler = {
                scope.launch {
                    ioBusy = true
                    ioProgress = 0.05f
                    ioStage = "Сборка инструмента…"
                    ioBannerMessage = null
                    ioBannerError = false

                    val loadResult = withContext(Dispatchers.IO) {
                        runCatching {
                            val inst = FolderAutoMapper.buildInstrument(context, currentPreview) { p, msg ->
                                ioProgress = p * 0.55f
                                ioStage = msg
                            } ?: error("Не удалось декодировать аудиофайлы")

                            val targetFile = SamplerLibraryManager.createManagedMultisampleTarget(
                                context = context,
                                baseName = currentPreview.options.instrumentName
                            )
                            MultisampleSaver.saveToFile(
                                instrument = inst,
                                targetFile = targetFile,
                                macroParams = ctx.params,
                                onProgress = { p, msg ->
                                    ioProgress = 0.55f + p * 0.45f
                                    ioStage = msg
                                }
                            ).getOrThrow()

                            SamplerLibraryManager.registerSavedMultisample(
                                context = context,
                                file = targetFile,
                                displayName = inst.presetName
                            )
                        }
                    }

                    ioBusy = false
                    ioProgress = 0f
                    ioStage = ""
                    loadResult.fold(
                        onSuccess = { entry ->
                            autoMapPreview = null
                            ioBannerError = false
                            ioBannerMessage = "Загружен инструмент: ${entry.name} (${entry.sizeLabel})"
                            ctx.onSelectLibraryAndPreset?.invoke(entry.filePath, "0:0")
                        },
                        onFailure = { err ->
                            ioBannerError = true
                            ioBannerMessage = err.message ?: "Ошибка сборки инструмента"
                        }
                    )
                }
            },
            onSaveMultisample = {
                pendingSaveFromAutoMap = true
                val safe = MultisampleSaver.sanitizeFileComponent(currentPreview.options.instrumentName)
                    .ifBlank { "AutoMapped" }
                saveMultisampleLauncher.launch("$safe.multisample")
            },
            onDismiss = { autoMapPreview = null }
        )
    }

    // Confirm library deletion dialog
    libraryToDelete?.let { entry ->
        StudioGlassAlertDialog(
            onDismissRequest = { libraryToDelete = null },
            accentRim = StudioDangerRed,
            title = { Text("Удалить библиотеку?", color = StudioTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Библиотека «${entry.name}» (${entry.sizeLabel}) будет удалена из локального хранилища AuraDAW.",
                    color = StudioTextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(active = true, accent = StudioDangerRed, shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick(glowColor = StudioDangerRed) {
                            scope.launch { SamplerLibraryManager.deleteLibrary(entry) }
                            libraryToDelete = null
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Удалить", color = StudioDangerRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp))
                        .appleBouncyClick { libraryToDelete = null }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Отмена", color = StudioTextSecondary, fontSize = 12.sp)
                }
            }
        )
    }
}

@Composable
private fun ImportActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(14.dp))
            Text(label, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SamplerEmptyLibraryCard(
    onImportSf2: () -> Unit,
    onImportSfzFolder: () -> Unit,
    onImportSfzZip: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioObsidian,
        border = BorderStroke(1.dp, SamplerAccent.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sampler_empty_state")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.LibraryMusic,
                contentDescription = null,
                tint = SamplerAccent,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = "Импортируйте библиотеку живых инструментов",
                color = StudioTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Поддерживаются Native Instruments Kontakt 1–4.1 (.nki, .nkm, .ncw, монолиты), Decent Sampler (.dspreset, .dslibrary с динамическим UI), .multisample (Bitwig / Studio One + DFD), SoundFont 2/3 (.sf2, .sf3 Ogg), SFZ v2 (папка или .zip) и авто-маппинг папки.",
                color = StudioTextSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onImportSf2,
                    colors = ButtonDefaults.buttonColors(containerColor = SamplerAccent, contentColor = Color.Black),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Файл .sf2/.ds/.nki", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onImportSfzFolder,
                    border = BorderStroke(1.dp, SamplerSfzBadge.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = SamplerSfzBadge, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Папка .sfz/.ds/.nki", fontSize = 12.sp, color = SamplerSfzBadge)
                }
                OutlinedButton(
                    onClick = onImportSfzZip,
                    border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(Icons.Default.Archive, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Архив .zip", fontSize = 12.sp, color = StudioCyan)
                }
            }
        }
    }
}

@Composable
private fun AdsrEnvelopeCard(
    attack: Float,
    decay: Float,
    sustain: Float,
    release: Float,
    specsById: Map<String, com.example.plugins.PluginParamSpec>,
    onParamChange: (String, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "AMP ENVELOPE (ADSR)",
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                color = SamplerAccent
            )

            // Interactive ADSR Canvas
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioObsidian)
                    .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                    .pointerInput(attack, decay, sustain, release) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val xFrac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val dx = dragAmount.x / size.width.coerceAtLeast(1)
                            val dy = -dragAmount.y / size.height.coerceAtLeast(1)
                            when {
                                xFrac < 0.28f -> onParamChange("attack", (attack + dx * 2.5f).coerceIn(0f, 1f))
                                xFrac < 0.56f -> {
                                    onParamChange("decay", (decay + dx * 2.5f).coerceIn(0f, 1f))
                                    onParamChange("sustain", (sustain + dy * 1.4f).coerceIn(0f, 1f))
                                }
                                xFrac < 0.74f -> onParamChange("sustain", (sustain + dy * 1.4f).coerceIn(0f, 1f))
                                else -> onParamChange("release", (release + dx * 2.5f).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .testTag("sampler_adsr_canvas")
            ) {
                val padX = 14f
                val padY = 14f
                val w = (size.width - padX * 2f).coerceAtLeast(10f)
                val h = (size.height - padY * 2f).coerceAtLeast(10f)
                val baseY = padY + h

                // Subtle grid lines
                for (i in 1..3) {
                    val gy = padY + h * (i / 4f)
                    drawLine(Color(0xFF1F2736), Offset(padX, gy), Offset(padX + w, gy), strokeWidth = 1f)
                }

                val x0 = padX
                val xA = x0 + w * (0.04f + attack * 0.24f)
                val xD = xA + w * (0.06f + decay * 0.24f)
                val xS = xD + w * 0.18f
                val xR = (xS + w * (0.06f + release * 0.22f)).coerceAtMost(padX + w)
                val yS = baseY - h * sustain.coerceIn(0f, 1f)

                val fillPath = Path().apply {
                    moveTo(x0, baseY)
                    lineTo(xA, padY)
                    lineTo(xD, yS)
                    lineTo(xS, yS)
                    lineTo(xR, baseY)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(SamplerAccent.copy(alpha = 0.35f), SamplerAccent.copy(alpha = 0.03f)),
                        startY = padY,
                        endY = baseY
                    )
                )

                val strokePath = Path().apply {
                    moveTo(x0, baseY)
                    lineTo(xA, padY)
                    lineTo(xD, yS)
                    lineTo(xS, yS)
                    lineTo(xR, baseY)
                }
                drawPath(
                    path = strokePath,
                    color = SamplerAccent,
                    style = Stroke(width = 3f, cap = StrokeCap.Round)
                )

                // Control handle nodes
                listOf(
                    Offset(xA, padY),
                    Offset(xD, yS),
                    Offset(xS, yS),
                    Offset(xR, baseY)
                ).forEach { pt ->
                    drawCircle(color = StudioObsidian, radius = 6.5f, center = pt)
                    drawCircle(color = SamplerAccent, radius = 4.5f, center = pt)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf("attack" to attack, "decay" to decay, "sustain" to sustain, "release" to release).forEach { (id, v) ->
                    val spec = specsById[id]
                    StudioRotaryKnob(
                        label = spec?.name ?: id.uppercase(),
                        value = spec?.normalize(v) ?: v,
                        valueText = spec?.formatValue(v) ?: "${(v * 100).roundToInt()}%",
                        accent = SamplerAccent,
                        diameter = 50.dp,
                        onValueChange = { norm -> onParamChange(id, spec?.denormalize(norm) ?: norm) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineFeatureBadge(label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.55f))
    ) {
        Text(
            text = label,
            style = MonoReadoutSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
            color = accent,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun FilterControlCard(
    cutoff: Float,
    resonance: Float,
    velToFilter: Float,
    filterModeIdx: Int,
    dynamicsCc1: Float,
    specsById: Map<String, com.example.plugins.PluginParamSpec>,
    onParamChange: (String, Float) -> Unit
) {
    val filterModes = listOf("Auto", "LP12", "LP24", "HP12", "BP12", "Notch")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ФИЛЬТР И ДИНАМИКА (CYTOMIC SVF)",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                    color = StudioCyan
                )
                Text(
                    text = specsById["cutoff"]?.formatValue(cutoff) ?: "",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = StudioTextPrimary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                filterModes.forEachIndexed { idx, label ->
                    val active = idx == filterModeIdx
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (active) StudioCyan.copy(alpha = 0.22f) else StudioObsidian,
                        border = BorderStroke(1.dp, if (active) StudioCyan else StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onParamChange("filter_mode", idx.toFloat()) }
                            .testTag("sampler_filter_mode_$idx")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (active) StudioCyan else StudioTextSecondary,
                                fontSize = 9.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf(
                    "cutoff" to cutoff,
                    "resonance" to resonance,
                    "vel_to_filter" to velToFilter,
                    "dynamics_cc1" to dynamicsCc1
                ).forEach { (id, v) ->
                    val spec = specsById[id]
                    StudioRotaryKnob(
                        label = spec?.name ?: id,
                        value = spec?.normalize(v) ?: v,
                        valueText = spec?.formatValue(v) ?: "",
                        accent = if (id == "dynamics_cc1") SamplerAccent else StudioCyan,
                        diameter = 46.dp,
                        onValueChange = { norm -> onParamChange(id, spec?.denormalize(norm) ?: norm) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TuningAndPlayCard(
    transpose: Float,
    fineTune: Float,
    stereoWidth: Float,
    gain: Float,
    velCurveIdx: Int,
    sustainHoldActive: Boolean,
    specsById: Map<String, com.example.plugins.PluginParamSpec>,
    onParamChange: (String, Float) -> Unit,
    onToggleSustainHold: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "СТРОЙ И ИГРА",
                style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                color = StudioSoloAmber
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf(
                    "transpose" to transpose,
                    "fine_tune" to fineTune,
                    "stereo_width" to stereoWidth,
                    "gain" to gain
                ).forEach { (id, v) ->
                    val spec = specsById[id]
                    StudioRotaryKnob(
                        label = spec?.name ?: id,
                        value = spec?.normalize(v) ?: v,
                        valueText = spec?.formatValue(v) ?: "",
                        accent = StudioSoloAmber,
                        diameter = 46.dp,
                        onValueChange = { norm -> onParamChange(id, spec?.denormalize(norm) ?: norm) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Velocity Curve selector
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Vel:", style = MonoReadoutSmall.copy(fontSize = 10.sp), color = StudioTextMuted)
                    listOf("Soft", "Linear", "Hard").forEachIndexed { idx, label ->
                        val active = idx == velCurveIdx
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (active) StudioSoloAmber.copy(alpha = 0.24f) else StudioObsidian,
                            border = BorderStroke(1.dp, if (active) StudioSoloAmber else StudioBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onParamChange("vel_curve", idx.toFloat()) }
                        ) {
                            Text(
                                text = label,
                                color = if (active) StudioSoloAmber else StudioTextSecondary,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Sustain Hold toggle
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (sustainHoldActive) SamplerAccent.copy(alpha = 0.25f) else StudioObsidian,
                    border = BorderStroke(1.dp, if (sustainHoldActive) SamplerAccent else StudioBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleSustainHold)
                        .testTag("sampler_sustain_hold_btn")
                ) {
                    Text(
                        text = if (sustainHoldActive) "Sustain ● ON" else "Sustain Hold",
                        color = if (sustainHoldActive) SamplerAccent else StudioTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyMapStripCard(
    coveredKeys: BooleanArray,
    keyswitchKeys: BooleanArray = BooleanArray(128),
    activeKeyswitch: Int = -1,
    keyswitchLabels: Map<Int, String> = emptyMap(),
    decentKeyboardColors: List<DecentKeyboardColor> = emptyList(),
    onTapKey: (Int) -> Unit
) {
    val firstKey = 21 // A0
    val lastKey = 108 // C8
    val totalKeys = lastKey - firstKey + 1

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "KEY MAP (A0 – C8 · нажмите для прослушивания)",
                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp),
                    color = StudioTextSecondary
                )
                val coveredCount = coveredKeys.count { it }
                val activeKsLabel = keyswitchLabels[activeKeyswitch]?.takeIf { it.isNotBlank() }
                val rightStatus = when {
                    activeKsLabel != null -> "KS: $activeKsLabel · $coveredCount кл."
                    activeKeyswitch in 0..127 -> "KS #$activeKeyswitch · $coveredCount кл."
                    coveredCount > 0 -> "$coveredCount клавиш активно"
                    else -> "нет сэмплов"
                }
                Text(
                    text = rightStatus,
                    style = MonoReadoutSmall.copy(fontSize = 9.sp),
                    color = if (activeKeyswitch in 0..127) StudioSoloAmber else if (coveredCount > 0) SamplerAccent else StudioTextMuted
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioObsidian)
                    .border(1.dp, StudioBorder, RoundedCornerShape(6.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val idx = ((offset.x / size.width.coerceAtLeast(1)) * totalKeys).toInt().coerceIn(0, totalKeys - 1)
                            onTapKey(firstKey + idx)
                        }
                    }
                    .testTag("sampler_keymap_strip")
            ) {
                val keyW = size.width / totalKeys.toFloat()
                for (i in 0 until totalKeys) {
                    val midi = firstKey + i
                    val semitone = midi % 12
                    val isBlack = semitone == 1 || semitone == 3 || semitone == 6 || semitone == 8 || semitone == 10
                    val covered = coveredKeys[midi]
                    val isKs = keyswitchKeys[midi]
                    val isActiveKs = isKs && midi == activeKeyswitch
                    val dsColorOverlay = decentKeyboardColors.lastOrNull { midi in it.loNote..it.hiNote }
                    val x = i * keyW

                    val fillColor = when {
                        isActiveKs -> StudioSoloAmber
                        dsColorOverlay != null -> Color(dsColorOverlay.colorArgb).copy(alpha = if (isBlack) 0.72f else 0.90f)
                        isKs && isBlack -> Color(0xFF9C6B14)
                        isKs -> StudioSoloAmber.copy(alpha = 0.55f)
                        covered && isBlack -> Color(0xFF008F7A)
                        covered -> SamplerAccent.copy(alpha = 0.78f)
                        isBlack -> Color(0xFF151922)
                        else -> Color(0xFF2A3142)
                    }
                    val h = if (isBlack) size.height * 0.62f else size.height
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(x + 0.5f, 0f),
                        size = Size((keyW - 1f).coerceAtLeast(1f), h),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                    // Subtle C-octave marker dots
                    if (semitone == 0) {
                        drawCircle(
                            color = if (covered || isKs) Color.Black else StudioTextMuted,
                            radius = 1.6f,
                            center = Offset(x + keyW * 0.5f, size.height - 5f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyswitchArticulationsCard(
    keyswitchKeys: BooleanArray,
    keyswitchLabels: Map<Int, String>,
    activeKeyswitch: Int,
    onSelectKeyswitch: (Int) -> Unit
) {
    val ksList = remember(keyswitchKeys, keyswitchLabels) {
        val out = ArrayList<Pair<Int, String>>()
        for (midi in 0..127) {
            if (keyswitchKeys[midi]) {
                val noteName = midiNoteToLabel(midi)
                val label = keyswitchLabels[midi]?.takeIf { it.isNotBlank() } ?: "Articulation $noteName"
                out.add(midi to label)
            }
        }
        out
    }
    if (ksList.isEmpty()) return

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sampler_keyswitch_strip"),
        shape = RoundedCornerShape(12.dp),
        color = StudioPanelHigh,
        border = BorderStroke(1.dp, StudioSoloAmber.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ARTICULATIONS / KEYSWITCHES",
                style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                color = StudioSoloAmber
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(ksList, key = { _, item -> item.first }) { _, (ksMidi, label) ->
                    val isActive = ksMidi == activeKeyswitch
                    val noteTag = midiNoteToLabel(ksMidi)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isActive) StudioSoloAmber.copy(alpha = 0.24f) else StudioObsidian,
                        border = BorderStroke(
                            width = if (isActive) 1.5.dp else 1.dp,
                            color = if (isActive) StudioSoloAmber else StudioBorder
                        ),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectKeyswitch(ksMidi) }
                            .testTag("sampler_ks_btn_$ksMidi")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = if (isActive) StudioSoloAmber else StudioSoloAmber.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = noteTag,
                                    style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = if (isActive) Color.Black else StudioSoloAmber,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Text(
                                text = label,
                                color = if (isActive) StudioTextPrimary else StudioTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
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

private val NOTE_NAMES_SHARP = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private fun midiNoteToLabel(midi: Int): String {
    val clamped = midi.coerceIn(0, 127)
    val octave = (clamped / 12) - 1
    return "${NOTE_NAMES_SHARP[clamped % 12]}$octave"
}

