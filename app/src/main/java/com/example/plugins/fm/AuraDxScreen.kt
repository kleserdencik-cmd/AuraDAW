package com.example.plugins.fm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.sampler.SamplerPresetRef
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.LiquidSlidingPillRow
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioPlayGreen
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlin.math.roundToInt

/**
 * Vintage Cyber-Green LCD + Liquid Glass editor for **AuraDX** (`aura_dx`):
 * - Authentic 6-operator Yamaha DX7 FM engine with 32 algorithms & interactive topology Canvas.
 * - Full `.syx` bank import (`VMEM 4104B` / `Raw 4096B` / `VCED 163B`) via system SAF `OpenDocument`.
 * - 20 sculpted built-in presets + Edisyn-style musical `🎲 Mutate` + Undo.
 * - 2 focused tabs: **«Обзор и Макросы»** and **«6 Операторов (Pro)»**.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraDxScreen(ctx: PluginUiContext) {
    val context = LocalContext.current
    val params = ctx.params
    val trackId = ctx.trackId
    val defaults = remember { AuraDxParams.defaultParams() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedOpIndex by remember { mutableIntStateOf(0) } // 0..5 (OP1..OP6)
    var showPresetBrowser by remember { mutableStateOf(false) }
    var browserMode by remember { mutableIntStateOf(0) } // 0 = Built-in (20), 1 = .syx Banks
    var selectedCategory by remember { mutableStateOf<AuraDxPresetCategory?>(null) }
    var showAlgPicker by remember { mutableStateOf(false) }
    var importBanner by remember { mutableStateOf<String?>(null) }
    var installedBanks by remember { mutableStateOf<List<Dx7SysexBank>>(emptyList()) }
    var selectedBankPathInDialog by remember(ctx.libraryPath) { mutableStateOf(ctx.libraryPath) }
    val mutateUndoStack = remember(trackId) { mutableStateListOf<Map<String, Float>>() }

    LaunchedEffect(showPresetBrowser, ctx.libraryPath) {
        installedBanks = Dx7SysexLibraryManager.listInstalledBanks(context)
        if (selectedBankPathInDialog.isNullOrBlank()) {
            selectedBankPathInDialog = installedBanks.firstOrNull()?.filePath
        }
    }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    fun applyBatch(next: Map<String, Float>) {
        val batchCb = ctx.onBatchParamsChange
        if (batchCb != null) {
            batchCb(next)
        } else {
            next.forEach { (k, v) -> ctx.onParamChange(k, v) }
        }
    }

    fun loadSyxVoice(bank: Dx7SysexBank, voiceIndex: Int) {
        val safeIdx = voiceIndex.coerceIn(0, (bank.voices.size - 1).coerceAtLeast(0))
        val voice = bank.voices.getOrNull(safeIdx) ?: return
        val voiceMap = voice.toParamMap(
            fmBright = p(AuraDxParams.FM_BRIGHT),
            macroAttack = p(AuraDxParams.MACRO_ATTACK),
            macroDecay = p(AuraDxParams.MACRO_DECAY),
            chorus = p(AuraDxParams.CHORUS),
            warmTone = p(AuraDxParams.WARM_TONE),
            masterGain = p(AuraDxParams.MASTER_GAIN)
        )
        ctx.onSelectLibraryAndPreset?.invoke(bank.filePath, "0:$safeIdx")
        applyBatch(voiceMap)
    }

    // SAF OpenDocument launcher for .syx bank import (zero StudioUiState bloat!)
    val syxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val result = Dx7SysexLibraryManager.importSysexUri(context, uri)
        result.onSuccess { bank ->
            installedBanks = Dx7SysexLibraryManager.listInstalledBanks(context)
            selectedBankPathInDialog = bank.filePath
            loadSyxVoice(bank, 0)
            importBanner = "Импортирован ${bank.bankName} (${bank.voices.size} прес., ${bank.format.label})"
        }.onFailure { err ->
            importBanner = err.message ?: "Ошибка импорта .syx"
        }
    }

    val activeSyxBank = remember(ctx.libraryPath) {
        Dx7SysexLibraryManager.getOrLoadBank(ctx.libraryPath)
    }
    val activeSyxVoiceIdx = remember(ctx.presetId, activeSyxBank) {
        if (activeSyxBank == null) -1
        else SamplerPresetRef.parseBankPreset(ctx.presetId).second
            .coerceIn(0, (activeSyxBank.voices.size - 1).coerceAtLeast(0))
    }

    val activeBuiltInIdx = remember(ctx.presetId, activeSyxBank) {
        if (activeSyxBank != null) -1
        else AuraDxPresets.allPresets.indexOfFirst { it.id == ctx.presetId }
    }
    val activeBuiltInEntry = remember(ctx.presetId, activeSyxBank) {
        if (activeSyxBank != null) null else AuraDxPresets.entryOf(ctx.presetId)
    }

    val lcdTitle = when {
        activeSyxBank != null && activeSyxVoiceIdx >= 0 ->
            activeSyxBank.voices[activeSyxVoiceIdx].name
        activeBuiltInEntry != null -> activeBuiltInEntry.preset.name
        else -> "DX7 E.PIANO 1"
    }
    val lcdSubtitle = when {
        activeSyxBank != null && activeSyxVoiceIdx >= 0 ->
            "SYX: ${activeSyxBank.bankName}  #${(activeSyxVoiceIdx + 1).toString().padStart(2, '0')}/${activeSyxBank.voices.size}"
        activeBuiltInEntry != null ->
            "${activeBuiltInEntry.primaryCategory.label}  ${activeBuiltInIdx + 1}/${AuraDxPresets.allPresets.size}"
        else -> "Фабричный банк  1/${AuraDxPresets.allPresets.size}"
    }

    val algIndex = p(AuraDxParams.ALGORITHM).roundToInt().coerceIn(0, 31)
    val algSpec = remember(algIndex) { Dx7Algorithms.get(algIndex) }
    val feedbackVal = p(AuraDxParams.FEEDBACK).roundToInt().coerceIn(0, 7)

    var opOnMask = 0
    val opLevels = FloatArray(6)
    for (i in 0 until 6) {
        val n = i + 1
        if (p(AuraDxParams.opKey(n, "on")) >= 0.5f) {
            opOnMask = opOnMask or (1 shl i)
        }
        opLevels[i] = p(AuraDxParams.opKey(n, "lvl")).coerceIn(0f, 99f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auradx_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP VINTAGE CYBER-GREEN LCD & CONTROLS ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DxTeal, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Retro LCD Preset / Bank Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Prev preset / voice
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = DxTeal)
                        .testTag("auradx_prev_preset")
                        .appleBouncyClick {
                            if (activeSyxBank != null && activeSyxBank.voices.isNotEmpty()) {
                                val next = if (activeSyxVoiceIdx <= 0) activeSyxBank.voices.lastIndex else activeSyxVoiceIdx - 1
                                loadSyxVoice(activeSyxBank, next)
                            } else {
                                val list = AuraDxPresets.allPresets
                                val next = if (activeBuiltInIdx <= 0) list.lastIndex else activeBuiltInIdx - 1
                                ctx.onSelectPreset(list[next])
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.ChevronLeft,
                        contentDescription = "Предыдущий пресет",
                        tint = DxCyanGlow,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Cyber-Green LCD Display (tap to open Preset & .syx Bank Browser)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.verticalGradient(listOf(DxLcdBgTop, DxLcdBgBottom)))
                        .border(1.dp, DxTeal.copy(alpha = 0.58f), RoundedCornerShape(12.dp))
                        .testTag("auradx_preset_lcd")
                        .appleBouncyClick {
                            browserMode = if (activeSyxBank != null) 1 else 0
                            showPresetBrowser = true
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = lcdTitle,
                            color = DxMintText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "ALG ${algIndex + 1}",
                            color = DxCyanGlow,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = lcdSubtitle,
                        color = DxTeal.copy(alpha = 0.9f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Next preset / voice
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = DxTeal)
                        .testTag("auradx_next_preset")
                        .appleBouncyClick {
                            if (activeSyxBank != null && activeSyxBank.voices.isNotEmpty()) {
                                val next = (activeSyxVoiceIdx + 1) % activeSyxBank.voices.size
                                loadSyxVoice(activeSyxBank, next)
                            } else {
                                val list = AuraDxPresets.allPresets
                                val next = if (activeBuiltInIdx < 0) 0 else (activeBuiltInIdx + 1) % list.size
                                ctx.onSelectPreset(list[next])
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = "Следующий пресет",
                        tint = DxCyanGlow,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Action strip: + Импорт .syx | 🎲 Mutate | Undo | Alg 1..32 | Аккорд
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // + Импорт .syx
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .liquidGlassCapsule(
                            shape = RoundedCornerShape(11.dp),
                            accent = DxTeal,
                            selected = activeSyxBank != null
                        )
                        .testTag("auradx_import_syx_btn")
                        .appleBouncyClick { syxLauncher.launch(arrayOf("*/*")) }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = "Импорт .syx",
                        tint = DxCyanGlow,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "+ Импорт .syx",
                        color = DxMintText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 🎲 Mutate (Edisyn-style)
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(11.dp), accent = DxModAmber)
                        .testTag("auradx_mutate_btn")
                        .appleBouncyClick {
                            val snapshot = defaults.toMutableMap().apply { putAll(params) }
                            if (mutateUndoStack.size >= 12) mutateUndoStack.removeAt(0)
                            mutateUndoStack.add(snapshot)
                            val mutated = AuraDxMutator.mutate(snapshot)
                            applyBatch(mutated)
                            importBanner = null
                        }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Casino,
                        contentDescription = "Мутация патча",
                        tint = DxModAmber,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Mutate",
                        color = StudioTextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Undo Mutate
                if (mutateUndoStack.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassCapsule(shape = CircleShape, accent = DxModAmber)
                            .testTag("auradx_undo_mutate_btn")
                            .appleBouncyClick {
                                val prev = mutateUndoStack.removeAt(mutateUndoStack.lastIndex)
                                applyBatch(prev)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Отменить мутацию",
                            tint = DxModAmber,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Algorithm Stepper < Alg N >
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(11.dp), accent = DxTeal)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .testTag("auradx_alg_prev")
                            .appleBouncyClick {
                                val next = if (algIndex <= 0) 31 else algIndex - 1
                                ctx.onParamChange(AuraDxParams.ALGORITHM, next.toFloat())
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Пред. алгоритм", tint = DxCyanGlow, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "Alg ${algIndex + 1}/32",
                        color = DxMintText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .testTag("auradx_alg_picker_btn")
                            .appleBouncyClick { showAlgPicker = true }
                            .padding(horizontal = 4.dp)
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .testTag("auradx_alg_next")
                            .appleBouncyClick {
                                val next = (algIndex + 1) % 32
                                ctx.onParamChange(AuraDxParams.ALGORITHM, next.toFloat())
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "След. алгоритм", tint = DxCyanGlow, modifier = Modifier.size(16.dp))
                    }
                }

                // Audition Chord button
                if (trackId != null && ctx.onAuditionChord != null) {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .liquidGlassCapsule(shape = RoundedCornerShape(11.dp), accent = StudioPlayGreen)
                            .testTag("auradx_audition_btn")
                            .appleBouncyClick { ctx.onAuditionChord.invoke(trackId) }
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Прослушать аккорд",
                            tint = StudioPlayGreen,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Аккорд",
                            color = StudioTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Optional inline status banner after .syx import
            importBanner?.let { msg ->
                Text(
                    text = msg,
                    color = DxCyanGlow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ==================== 2-TAB LIQUID PILL SWITCHER ====================
        LiquidSlidingPillRow(
            options = listOf("Обзор и Макросы", "6 Операторов (Pro)"),
            selectedIndex = selectedTab,
            onSelect = { idx, _ -> selectedTab = idx },
            accent = DxTeal,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auradx_tabs")
        ) { _, label, active ->
            Text(
                text = label,
                color = if (active) DxMintText else StudioTextSecondary,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // ==================== ACTIVE TAB CONTENT ====================
        if (selectedTab == 0) {
            AuraDxOverviewTab(
                algIndex = algIndex,
                algSpec = algSpec,
                opOnMask = opOnMask,
                opLevels = opLevels,
                selectedOpIndex = selectedOpIndex,
                feedbackVal = feedbackVal,
                p = ::p,
                onParamChange = ctx.onParamChange,
                onToggleOp = { opIdx ->
                    selectedOpIndex = opIdx
                    val key = AuraDxParams.opKey(opIdx + 1, "on")
                    val curOn = ((opOnMask ushr opIdx) and 1) != 0
                    ctx.onParamChange(key, if (curOn) 0f else 1f)
                },
                onEnableAllOps = {
                    val map = HashMap<String, Float>(6)
                    for (n in 1..6) map[AuraDxParams.opKey(n, "on")] = 1f
                    applyBatch(map)
                }
            )
        } else {
            AuraDxOperatorsProTab(
                algSpec = algSpec,
                selectedOpIndex = selectedOpIndex,
                onSelectOp = { selectedOpIndex = it },
                p = ::p,
                onParamChange = ctx.onParamChange
            )
        }
    }

    // ==================== PRESET & .SYX BANK BROWSER MODAL ====================
    if (showPresetBrowser) {
        val filteredBuiltIn = remember(selectedCategory) {
            if (selectedCategory == null) AuraDxPresets.entries
            else AuraDxPresets.entries.filter { selectedCategory in it.tags }
        }
        val activeDialogBank = installedBanks.firstOrNull { it.filePath == selectedBankPathInDialog }
            ?: installedBanks.firstOrNull()

        StudioGlassAlertDialog(
            onDismissRequest = { showPresetBrowser = false },
            accentRim = DxTeal,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Библиотека AuraDX",
                            color = DxMintText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .height(30.dp)
                                .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = DxTeal)
                                .appleBouncyClick {
                                    syxLauncher.launch(arrayOf("*/*"))
                                }
                                .padding(horizontal = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = DxCyanGlow, modifier = Modifier.size(14.dp))
                            Text("+ .syx", color = DxMintText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    LiquidSlidingPillRow(
                        options = listOf("Фабричные (20)", "Банки .syx (${installedBanks.size})"),
                        selectedIndex = browserMode,
                        onSelect = { idx, _ -> browserMode = idx },
                        accent = DxTeal,
                        modifier = Modifier.fillMaxWidth()
                    ) { _, lbl, active ->
                        Text(
                            text = lbl,
                            color = if (active) DxMintText else StudioTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (browserMode == 0) {
                        // Category filter chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DxFilterChip(
                                label = "Все (20)",
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null }
                            )
                            AuraDxPresetCategory.entries.forEach { cat ->
                                DxFilterChip(
                                    label = cat.label,
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat }
                                )
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(filteredBuiltIn) { _, entry ->
                                val isCurrent = activeSyxBank == null && entry.preset.id == ctx.presetId
                                val algNum = (entry.preset.params[AuraDxParams.ALGORITHM]?.roundToInt() ?: 0) + 1
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isCurrent) DxTeal.copy(alpha = 0.22f)
                                            else Color.White.copy(alpha = 0.04f)
                                        )
                                        .border(
                                            1.dp,
                                            if (isCurrent) DxCyanGlow else Color.White.copy(alpha = 0.08f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .appleBouncyClick {
                                            ctx.onSelectPreset(entry.preset)
                                            showPresetBrowser = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = entry.preset.name,
                                                color = if (isCurrent) DxMintText else StudioTextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "ALG $algNum",
                                                color = DxCyanGlow.copy(alpha = 0.85f),
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = entry.description,
                                            color = StudioTextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCurrent) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = DxCyanGlow, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    } else {
                        // Imported .syx Banks tab
                        if (installedBanks.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Банки .syx ещё не импортированы",
                                    color = StudioTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Нажмите «+ .syx», чтобы загрузить классические банки Yamaha DX7 (VMEM 4104B, Raw 4096B или VCED 163B).",
                                    color = StudioTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        } else {
                            // Bank chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                installedBanks.forEach { bank ->
                                    DxFilterChip(
                                        label = "${bank.bankName} (${bank.voices.size})",
                                        selected = activeDialogBank?.filePath == bank.filePath,
                                        onClick = { selectedBankPathInDialog = bank.filePath }
                                    )
                                }
                            }

                            activeDialogBank?.let { bank ->
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 300.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    itemsIndexed(bank.voices) { idx, voice ->
                                        val isCurrent = activeSyxBank?.filePath == bank.filePath && activeSyxVoiceIdx == idx
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (isCurrent) DxTeal.copy(alpha = 0.24f)
                                                    else Color.White.copy(alpha = 0.04f)
                                                )
                                                .border(
                                                    1.dp,
                                                    if (isCurrent) DxCyanGlow else Color.White.copy(alpha = 0.08f),
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .appleBouncyClick {
                                                    loadSyxVoice(bank, idx)
                                                    showPresetBrowser = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = (idx + 1).toString().padStart(2, '0'),
                                                color = DxCyanGlow,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = voice.name,
                                                color = if (isCurrent) DxMintText else StudioTextPrimary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "ALG ${voice.algorithm + 1}",
                                                color = StudioTextSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            )
                                            if (isCurrent) {
                                                Icon(Icons.Default.Check, contentDescription = null, tint = DxCyanGlow, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = DxTeal)
                        .appleBouncyClick { showPresetBrowser = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Готово", color = DxMintText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // ==================== 32-ALGORITHM PICKER MODAL ====================
    if (showAlgPicker) {
        StudioGlassAlertDialog(
            onDismissRequest = { showAlgPicker = false },
            accentRim = DxTeal,
            title = {
                Text(
                    text = "Выбор алгоритма DX7 (1–32)",
                    color = DxMintText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxItemsInEachRow = 4
                ) {
                    for (i in 0 until 32) {
                        val spec = Dx7Algorithms.ALL[i]
                        val isSel = i == algIndex
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) DxTeal.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.05f))
                                .border(1.dp, if (isSel) DxCyanGlow else Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp))
                                .appleBouncyClick {
                                    ctx.onParamChange(AuraDxParams.ALGORITHM, i.toFloat())
                                    showAlgPicker = false
                                }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${i + 1}",
                                color = if (isSel) DxMintText else StudioTextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${spec.carrierCount}C",
                                color = DxCarrierEmerald,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .liquidGlassCapsule(shape = RoundedCornerShape(10.dp), accent = DxTeal)
                        .appleBouncyClick { showAlgPicker = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Закрыть", color = DxMintText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

// =========================================================================
// TAB 1: ОБЗОР И МАКРОСЫ (INTERACTIVE ALGORITHM DIAGRAM + 4 STUDIO MACROS)
// =========================================================================

@Composable
private fun AuraDxOverviewTab(
    algIndex: Int,
    algSpec: Dx7AlgorithmSpec,
    opOnMask: Int,
    opLevels: FloatArray,
    selectedOpIndex: Int,
    feedbackVal: Int,
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit,
    onToggleOp: (Int) -> Unit,
    onEnableAllOps: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Interactive 32-Algorithm Topology Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DxTeal)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Алгоритм ${algSpec.number}  •  ${algSpec.carrierCount} Carrier",
                    color = DxMintText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                if (opOnMask != 0x3F) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(DxTeal.copy(alpha = 0.22f))
                            .border(1.dp, DxTeal.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .appleBouncyClick { onEnableAllOps() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = DxCyanGlow, modifier = Modifier.size(12.dp))
                        Text("Включить все OP", color = DxMintText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Dx7AlgorithmCanvas(
                algorithmIndex = algIndex,
                opOnMask = opOnMask,
                opLevels = opLevels,
                selectedOpIndex = selectedOpIndex,
                feedback = feedbackVal,
                onToggleOp = onToggleOp
            )
        }

        // 4 Main Studio Macros Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DxTeal)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Студийные макросы",
                color = DxMintText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val bright = p(AuraDxParams.FM_BRIGHT)
                StudioRotaryKnob(
                    label = "FM Bright",
                    value = ((bright + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = AuraDxParams.formatSignedPercent(bright),
                    accent = DxModAmber,
                    diameter = 56.dp,
                    onValueChange = { onParamChange(AuraDxParams.FM_BRIGHT, it * 2f - 1f) }
                )

                val atk = p(AuraDxParams.MACRO_ATTACK)
                StudioRotaryKnob(
                    label = "Attack",
                    value = ((atk + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = AuraDxParams.formatSignedPercent(atk),
                    accent = DxCyanGlow,
                    diameter = 56.dp,
                    onValueChange = { onParamChange(AuraDxParams.MACRO_ATTACK, it * 2f - 1f) }
                )

                val dec = p(AuraDxParams.MACRO_DECAY)
                StudioRotaryKnob(
                    label = "Decay",
                    value = ((dec + 1f) * 0.5f).coerceIn(0f, 1f),
                    valueText = AuraDxParams.formatSignedPercent(dec),
                    accent = DxCarrierEmerald,
                    diameter = 56.dp,
                    onValueChange = { onParamChange(AuraDxParams.MACRO_DECAY, it * 2f - 1f) }
                )

                val warm = p(AuraDxParams.WARM_TONE)
                StudioRotaryKnob(
                    label = "Warm Tone",
                    value = warm.coerceIn(0f, 1f),
                    valueText = AuraDxParams.formatWarmTone(warm),
                    accent = DxTeal,
                    diameter = 56.dp,
                    onValueChange = { onParamChange(AuraDxParams.WARM_TONE, it) }
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Secondary Vintage Stereo & Output Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val chorus = p(AuraDxParams.CHORUS)
                StudioRotaryKnob(
                    label = "Chorus",
                    value = chorus.coerceIn(0f, 1f),
                    valueText = "${(chorus * 100f).roundToInt()}%",
                    accent = DxCyanGlow,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.CHORUS, it) }
                )

                StudioRotaryKnob(
                    label = "Feedback",
                    value = (feedbackVal / 7f).coerceIn(0f, 1f),
                    valueText = "$feedbackVal",
                    accent = DxFeedbackPink,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.FEEDBACK, (it * 7f).roundToInt().toFloat()) }
                )

                val transp = p(AuraDxParams.TRANSPOSE).roundToInt().coerceIn(-24, 24)
                StudioRotaryKnob(
                    label = "Транспон.",
                    value = ((transp + 24f) / 48f).coerceIn(0f, 1f),
                    valueText = if (transp > 0) "+$transp st" else "$transp st",
                    accent = DxModAmber,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.TRANSPOSE, ((it * 48f).roundToInt() - 24).toFloat()) }
                )

                val gain = p(AuraDxParams.MASTER_GAIN)
                StudioRotaryKnob(
                    label = "Выход",
                    value = (gain / 1.5f).coerceIn(0f, 1f),
                    valueText = "${(gain * 100f).roundToInt()}%",
                    accent = DxCarrierEmerald,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.MASTER_GAIN, it * 1.5f) }
                )
            }
        }
    }
}

// =========================================================================
// TAB 2: 6 ОПЕРАТОРОВ (PRO) — PER-OP EG, FREQ, EXPRESSION + LFO & PITCH EG
// =========================================================================

@Composable
private fun AuraDxOperatorsProTab(
    algSpec: Dx7AlgorithmSpec,
    selectedOpIndex: Int,
    onSelectOp: (Int) -> Unit,
    p: (String) -> Float,
    onParamChange: (String, Float) -> Unit
) {
    val opNum = selectedOpIndex + 1
    val isCarrier = algSpec.isCarrier(selectedOpIndex)
    val opAccent = if (isCarrier) DxCarrierEmerald else DxModAmber

    val isOn = p(AuraDxParams.opKey(opNum, "on")) >= 0.5f
    val mode = p(AuraDxParams.opKey(opNum, "mode")).roundToInt().coerceIn(0, 1)
    val coarse = p(AuraDxParams.opKey(opNum, "coarse")).roundToInt().coerceIn(0, 31)
    val fine = p(AuraDxParams.opKey(opNum, "fine")).roundToInt().coerceIn(0, 99)
    val detune = p(AuraDxParams.opKey(opNum, "det")).roundToInt().coerceIn(-7, 7)
    val level = p(AuraDxParams.opKey(opNum, "lvl")).coerceIn(0f, 99f)
    val vel = p(AuraDxParams.opKey(opNum, "vel")).roundToInt().coerceIn(0, 7)
    val rs = p(AuraDxParams.opKey(opNum, "rs")).roundToInt().coerceIn(0, 7)
    val ams = p(AuraDxParams.opKey(opNum, "ams")).roundToInt().coerceIn(0, 3)

    val r1 = p(AuraDxParams.opKey(opNum, "r1")).coerceIn(0f, 99f)
    val r2 = p(AuraDxParams.opKey(opNum, "r2")).coerceIn(0f, 99f)
    val r3 = p(AuraDxParams.opKey(opNum, "r3")).coerceIn(0f, 99f)
    val r4 = p(AuraDxParams.opKey(opNum, "r4")).coerceIn(0f, 99f)
    val l1 = p(AuraDxParams.opKey(opNum, "l1")).coerceIn(0f, 99f)
    val l2 = p(AuraDxParams.opKey(opNum, "l2")).coerceIn(0f, 99f)
    val l3 = p(AuraDxParams.opKey(opNum, "l3")).coerceIn(0f, 99f)
    val l4 = p(AuraDxParams.opKey(opNum, "l4")).coerceIn(0f, 99f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Operator Selector Strip (OP1..OP6)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auradx_op_selector"),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            for (i in 0 until 6) {
                val n = i + 1
                val c = algSpec.isCarrier(i)
                val activeOp = (i == selectedOpIndex)
                val on = p(AuraDxParams.opKey(n, "on")) >= 0.5f
                val badgeColor = if (c) DxCarrierEmerald else DxModAmber
                val m = p(AuraDxParams.opKey(n, "mode")).roundToInt().coerceIn(0, 1)
                val co = p(AuraDxParams.opKey(n, "coarse")).roundToInt().coerceIn(0, 31)
                val fi = p(AuraDxParams.opKey(n, "fine")).roundToInt().coerceIn(0, 99)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (activeOp) badgeColor.copy(alpha = 0.24f)
                            else Color.White.copy(alpha = 0.04f)
                        )
                        .border(
                            1.dp,
                            if (activeOp) badgeColor else Color.White.copy(alpha = 0.09f),
                            RoundedCornerShape(11.dp)
                        )
                        .testTag("auradx_op_tab_$n")
                        .appleBouncyClick { onSelectOp(i) }
                        .padding(vertical = 6.dp, horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (on) badgeColor else DxMutedSlate)
                        )
                        Text(
                            text = "OP$n",
                            color = if (activeOp) DxMintText else if (on) StudioTextPrimary else StudioTextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (on) AuraDxParams.formatOpFreq(m, co, fi) else "OFF",
                        color = if (on) badgeColor else DxFeedbackPink,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }

        // Selected Operator Editor Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = opAccent)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Operator Header: Role + Freq readout + ON/OFF + Ratio/Fixed toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "OP$opNum  •  ${if (isCarrier) "Carrier" else "Modulator"}",
                        color = opAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Частота: ${AuraDxParams.formatOpFreq(mode, coarse, fine)}  (Det ${if (detune > 0) "+$detune" else "$detune"})",
                        color = DxMintText.copy(alpha = 0.85f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Ratio / Fixed Toggle
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(9.dp),
                                accent = DxTeal,
                                selected = mode == 1
                            )
                            .testTag("auradx_op_mode_toggle")
                            .appleBouncyClick {
                                onParamChange(AuraDxParams.opKey(opNum, "mode"), if (mode == 0) 1f else 0f)
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (mode == 0) "Ratio" else "Fixed Hz",
                            color = DxMintText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // ON / OFF Toggle
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .liquidGlassCapsule(
                                shape = RoundedCornerShape(9.dp),
                                accent = if (isOn) DxCarrierEmerald else DxFeedbackPink,
                                selected = isOn
                            )
                            .testTag("auradx_op_on_toggle")
                            .appleBouncyClick {
                                onParamChange(AuraDxParams.opKey(opNum, "on"), if (isOn) 0f else 1f)
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isOn) "ON" else "OFF",
                            color = if (isOn) DxMintText else DxFeedbackPink,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Visual 4-stage DX7 EG Canvas
            Dx7EnvelopeCanvas(
                r1 = r1, r2 = r2, r3 = r3, r4 = r4,
                l1 = l1, l2 = l2, l3 = l3, l4 = l4,
                opNumber = opNum,
                isCarrier = isCarrier
            )

            // EG Rates Row (R1..R4)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "R1 Atk",
                    value = r1 / 99f,
                    valueText = "${r1.roundToInt()}",
                    accent = opAccent,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "r1"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "R2 Dec1",
                    value = r2 / 99f,
                    valueText = "${r2.roundToInt()}",
                    accent = opAccent,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "r2"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "R3 Dec2",
                    value = r3 / 99f,
                    valueText = "${r3.roundToInt()}",
                    accent = opAccent,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "r3"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "R4 Rel",
                    value = r4 / 99f,
                    valueText = "${r4.roundToInt()}",
                    accent = opAccent,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "r4"), (it * 99f).roundToInt().toFloat()) }
                )
            }

            // EG Levels Row (L1..L4)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "L1 Peak",
                    value = l1 / 99f,
                    valueText = "${l1.roundToInt()}",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "l1"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "L2 Brk",
                    value = l2 / 99f,
                    valueText = "${l2.roundToInt()}",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "l2"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "L3 Sus",
                    value = l3 / 99f,
                    valueText = "${l3.roundToInt()}",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "l3"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "L4 End",
                    value = l4 / 99f,
                    valueText = "${l4.roundToInt()}",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "l4"), (it * 99f).roundToInt().toFloat()) }
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Operator Frequency & Level Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "Level",
                    value = level / 99f,
                    valueText = "${level.roundToInt()}",
                    accent = opAccent,
                    diameter = 48.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "lvl"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "Coarse",
                    value = coarse / 31f,
                    valueText = if (mode == 0 && coarse == 0) "0.5" else "$coarse",
                    accent = DxTeal,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "coarse"), (it * 31f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "Fine",
                    value = fine / 99f,
                    valueText = "$fine",
                    accent = DxTeal,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "fine"), (it * 99f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "Detune",
                    value = (detune + 7f) / 14f,
                    valueText = if (detune > 0) "+$detune" else "$detune",
                    accent = DxCyanGlow,
                    diameter = 46.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "det"), ((it * 14f).roundToInt() - 7).toFloat()) }
                )
            }

            // Expression Row (Vel Sens, Rate Scale, AMS)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StudioRotaryKnob(
                    label = "Vel Sens",
                    value = vel / 7f,
                    valueText = "$vel",
                    accent = DxModAmber,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "vel"), (it * 7f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "Rate Scale",
                    value = rs / 7f,
                    valueText = "$rs",
                    accent = DxTeal,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "rs"), (it * 7f).roundToInt().toFloat()) }
                )
                StudioRotaryKnob(
                    label = "AMS",
                    value = ams / 3f,
                    valueText = "$ams",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.opKey(opNum, "ams"), (it * 3f).roundToInt().toFloat()) }
                )
            }
        }

        // Global LFO & Pitch EG Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DxTeal)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val lfoWave = p(AuraDxParams.LFO_WAVE).roundToInt().coerceIn(0, 5)
            val keySync = p(AuraDxParams.OSC_SYNC) >= 0.5f

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LFO и Pitch EG",
                    color = DxMintText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(8.dp), accent = DxTeal, selected = keySync)
                        .appleBouncyClick { onParamChange(AuraDxParams.OSC_SYNC, if (keySync) 0f else 1f) }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (keySync) "Key Sync: ON" else "Key Sync: Free",
                        color = DxMintText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // LFO Wave chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                AuraDxParams.LFO_WAVE_LABELS.forEachIndexed { idx, label ->
                    DxFilterChip(
                        label = label,
                        selected = idx == lfoWave,
                        onClick = { onParamChange(AuraDxParams.LFO_WAVE, idx.toFloat()) }
                    )
                }
            }

            // LFO Knobs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val spd = p(AuraDxParams.LFO_SPEED)
                StudioRotaryKnob(
                    label = "Speed",
                    value = spd / 99f,
                    valueText = "${spd.roundToInt()}",
                    accent = DxCyanGlow,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.LFO_SPEED, (it * 99f).roundToInt().toFloat()) }
                )
                val dly = p(AuraDxParams.LFO_DELAY)
                StudioRotaryKnob(
                    label = "Delay",
                    value = dly / 99f,
                    valueText = "${dly.roundToInt()}",
                    accent = DxTeal,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.LFO_DELAY, (it * 99f).roundToInt().toFloat()) }
                )
                val pmd = p(AuraDxParams.LFO_PMD)
                StudioRotaryKnob(
                    label = "PMD",
                    value = pmd / 99f,
                    valueText = "${pmd.roundToInt()}",
                    accent = DxModAmber,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.LFO_PMD, (it * 99f).roundToInt().toFloat()) }
                )
                val amd = p(AuraDxParams.LFO_AMD)
                StudioRotaryKnob(
                    label = "AMD",
                    value = amd / 99f,
                    valueText = "${amd.roundToInt()}",
                    accent = DxCarrierEmerald,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.LFO_AMD, (it * 99f).roundToInt().toFloat()) }
                )
                val pms = p(AuraDxParams.LFO_PMS).roundToInt().coerceIn(0, 7)
                StudioRotaryKnob(
                    label = "PMS",
                    value = pms / 7f,
                    valueText = "$pms",
                    accent = DxFeedbackPink,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.LFO_PMS, (it * 7f).roundToInt().toFloat()) }
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Compact Pitch EG punch controls (Attack Level PL1, Attack Rate PR1, Decay Rate PR2, Sustain PL3)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val pl1 = p(AuraDxParams.PEG_L1)
                StudioRotaryKnob(
                    label = "PEG L1",
                    value = pl1 / 99f,
                    valueText = "${pl1.roundToInt() - 50}",
                    accent = DxFeedbackPink,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.PEG_L1, (it * 99f).roundToInt().toFloat()) }
                )
                val pr1 = p(AuraDxParams.PEG_R1)
                StudioRotaryKnob(
                    label = "PEG R1",
                    value = pr1 / 99f,
                    valueText = "${pr1.roundToInt()}",
                    accent = DxTeal,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.PEG_R1, (it * 99f).roundToInt().toFloat()) }
                )
                val pr2 = p(AuraDxParams.PEG_R2)
                StudioRotaryKnob(
                    label = "PEG R2",
                    value = pr2 / 99f,
                    valueText = "${pr2.roundToInt()}",
                    accent = DxTeal,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.PEG_R2, (it * 99f).roundToInt().toFloat()) }
                )
                val pl4 = p(AuraDxParams.PEG_L4)
                StudioRotaryKnob(
                    label = "PEG L4",
                    value = pl4 / 99f,
                    valueText = "${pl4.roundToInt() - 50}",
                    accent = DxFeedbackPink,
                    diameter = 42.dp,
                    onValueChange = { onParamChange(AuraDxParams.PEG_L4, (it * 99f).roundToInt().toFloat()) }
                )
            }
        }
    }
}

@Composable
private fun DxFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .liquidGlassCapsule(
                shape = RoundedCornerShape(9.dp),
                accent = DxTeal,
                selected = selected
            )
            .appleBouncyClick { onClick() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) DxMintText else StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
