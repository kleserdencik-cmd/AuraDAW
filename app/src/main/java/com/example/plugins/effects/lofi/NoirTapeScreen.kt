package com.example.plugins.effects.lofi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.StudioGlassAlertDialog
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val NoirOrange = Color(0xFFF97316)
private val ModNoiseAmber = Color(0xFFF59E0B)
private val ModWobbleCyan = Color(0xFF38BDF8)
private val ModDistortCoral = Color(0xFFFB7185)
private val ModDigitalViolet = Color(0xFFA78BFA)
private val ModSpaceBlue = Color(0xFF60A5FA)
private val ModMagneticGold = Color(0xFFEAB308)

/**
 * RC-20 Retro Color-inspired Liquid Glass editor for **NoirTape** (`aura_noir_tape`):
 * 6 vertical color-coded module cards (`NOISE`, `WOBBLE`, `DISTORT`, `DIGITAL`, `SPACE`, `MAGNETIC`),
 * draggable vertical faders, live activity LED meters, and master `MAGNITUDE` + `Tone` strip.
 */
@Composable
fun NoirTapeScreen(ctx: PluginUiContext) {
    val params = ctx.params
    val defaults = remember { NoirTapeParams.defaultParams() }
    var showPresetBrowser by remember { mutableStateOf(false) }

    val liveLevels = remember { FloatArray(6) }
    var meterTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            NoirTapeMeterBus.readInto(liveLevels)
            meterTick++
            delay(40L)
        }
    }

    fun p(key: String): Float = params[key] ?: defaults[key] ?: 0f

    val mag = p(NoirTapeParams.MAGNITUDE).coerceIn(0f, 1f)
    val lowCut = p(NoirTapeParams.TONE_LOW_CUT).coerceIn(0f, 1f)
    val highCut = p(NoirTapeParams.TONE_HIGH_CUT).coerceIn(0f, 1f)
    val outGain = p(NoirTapeParams.OUTPUT_GAIN).coerceIn(0f, 1.5f)

    val activePresetIndex = remember(ctx.presetId) {
        NoirTapePresets.allPresets.indexOfFirst { it.id == ctx.presetId || it.name == ctx.presetId }
    }
    val activePresetName = remember(ctx.presetId, activePresetIndex) {
        when {
            activePresetIndex >= 0 -> NoirTapePresets.allPresets[activePresetIndex].name
            !ctx.presetId.isNullOrBlank() && ctx.presetId != "Default" -> ctx.presetId
            else -> "Noir 1948 Detective"
        }
    }

    val activeCount = listOf(
        NoirTapeParams.NOISE_ON,
        NoirTapeParams.WOBBLE_ON,
        NoirTapeParams.DISTORT_ON,
        NoirTapeParams.DIGITAL_ON,
        NoirTapeParams.SPACE_ON,
        NoirTapeParams.MAGNETIC_ON
    ).count { p(it) >= 0.5f }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("noirtape_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==================== TOP BAR: PRESETS & ACTIVE MODULES ====================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 16.dp, accent = NoirOrange, highlighted = true)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = NoirOrange)
                        .testTag("noirtape_prev_preset")
                        .appleBouncyClick {
                            val list = NoirTapePresets.allPresets
                            val idx = if (activePresetIndex <= 0) list.lastIndex else activePresetIndex - 1
                            ctx.onSelectPreset(list[idx])
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий пресет", tint = NoirOrange, modifier = Modifier.size(18.dp))
                }

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .height(34.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = NoirOrange, selected = true)
                        .testTag("noirtape_preset_btn")
                        .appleBouncyClick { showPresetBrowser = true }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$activePresetName ▾",
                        color = StudioTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassCapsule(shape = CircleShape, accent = NoirOrange)
                        .testTag("noirtape_next_preset")
                        .appleBouncyClick {
                            val list = NoirTapePresets.allPresets
                            val idx = if (activePresetIndex < 0) 0 else (activePresetIndex + 1) % list.size
                            ctx.onSelectPreset(list[idx])
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Следующий пресет", tint = NoirOrange, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.width(8.dp))

            Text(
                text = "Модули: $activeCount/6",
                color = NoirOrange,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NoirOrange.copy(alpha = 0.14f))
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            )
        }

        // ==================== 6 VERTICAL COLORED RC-20 MODULE CARDS ====================
        @Suppress("UNUSED_EXPRESSION")
        meterTick

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val fitAllSix = maxWidth >= 660.dp
            val rowModifier = if (fitAllSix) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            }
            val cardModifier: @Composable () -> Modifier = {
                if (fitAllSix) Modifier else Modifier.width(114.dp)
            }

            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1. NOISE
                val noiseOn = p(NoirTapeParams.NOISE_ON) >= 0.5f
                val noiseType = NoirNoiseType.fromParam(p(NoirTapeParams.NOISE_TYPE))
                val noiseFollow = p(NoirTapeParams.NOISE_FOLLOW) >= 0.5f
                NoirVerticalModuleCard(
                    title = "NOISE",
                    subtitle = noiseType.shortLabel,
                    accent = ModNoiseAmber,
                    enabled = noiseOn,
                    value = p(NoirTapeParams.NOISE_AMT),
                    effectiveMagnitude = mag,
                    activity = if (noiseOn) liveLevels[0] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.NOISE_ON, if (noiseOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.NOISE_AMT, it) },
                    testTagPrefix = "noirtape_noise",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniCycleChip(
                        label = noiseType.shortLabel,
                        accent = ModNoiseAmber,
                        active = noiseOn,
                        onClick = {
                            val next = (noiseType.index + 1) % NoirNoiseType.entries.size
                            ctx.onParamChange(NoirTapeParams.NOISE_TYPE, next.toFloat())
                        }
                    )
                    NoirMiniToggleChip(
                        label = "Follow",
                        checked = noiseFollow,
                        accent = ModNoiseAmber,
                        onClick = { ctx.onParamChange(NoirTapeParams.NOISE_FOLLOW, if (noiseFollow) 0f else 1f) }
                    )
                }

                // 2. WOBBLE
                val wobbleOn = p(NoirTapeParams.WOBBLE_ON) >= 0.5f
                val wobbleFlut = p(NoirTapeParams.WOBBLE_FLUTTER)
                val wobbleStereo = p(NoirTapeParams.WOBBLE_STEREO) >= 0.5f
                NoirVerticalModuleCard(
                    title = "WOBBLE",
                    subtitle = if (wobbleFlut > 0.5f) "Flutter" else "Wow",
                    accent = ModWobbleCyan,
                    enabled = wobbleOn,
                    value = p(NoirTapeParams.WOBBLE_AMT),
                    effectiveMagnitude = mag,
                    activity = if (wobbleOn) liveLevels[1] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.WOBBLE_ON, if (wobbleOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.WOBBLE_AMT, it) },
                    testTagPrefix = "noirtape_wobble",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniCycleChip(
                        label = if (wobbleFlut < 0.35f) "Wow" else if (wobbleFlut < 0.7f) "Wow+Fl" else "Flutter",
                        accent = ModWobbleCyan,
                        active = wobbleOn,
                        onClick = {
                            val next = when {
                                wobbleFlut < 0.35f -> 0.50f
                                wobbleFlut < 0.70f -> 0.85f
                                else -> 0.15f
                            }
                            ctx.onParamChange(NoirTapeParams.WOBBLE_FLUTTER, next)
                        }
                    )
                    NoirMiniToggleChip(
                        label = if (wobbleStereo) "Stereo" else "Mono",
                        checked = wobbleStereo,
                        accent = ModWobbleCyan,
                        onClick = { ctx.onParamChange(NoirTapeParams.WOBBLE_STEREO, if (wobbleStereo) 0f else 1f) }
                    )
                }

                // 3. DISTORT
                val distOn = p(NoirTapeParams.DISTORT_ON) >= 0.5f
                val distType = NoirDistortType.fromParam(p(NoirTapeParams.DISTORT_TYPE))
                NoirVerticalModuleCard(
                    title = "DISTORT",
                    subtitle = distType.label,
                    accent = ModDistortCoral,
                    enabled = distOn,
                    value = p(NoirTapeParams.DISTORT_AMT),
                    effectiveMagnitude = mag,
                    activity = if (distOn) liveLevels[2] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.DISTORT_ON, if (distOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.DISTORT_AMT, it) },
                    testTagPrefix = "noirtape_distort",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniCycleChip(
                        label = distType.label,
                        accent = ModDistortCoral,
                        active = distOn,
                        onClick = {
                            val next = (distType.index + 1) % NoirDistortType.entries.size
                            ctx.onParamChange(NoirTapeParams.DISTORT_TYPE, next.toFloat())
                        }
                    )
                    Spacer(Modifier.height(22.dp))
                }

                // 4. DIGITAL
                val digOn = p(NoirTapeParams.DIGITAL_ON) >= 0.5f
                val digSmooth = p(NoirTapeParams.DIGITAL_SMOOTH)
                NoirVerticalModuleCard(
                    title = "DIGITAL",
                    subtitle = "Lo-Fi",
                    accent = ModDigitalViolet,
                    enabled = digOn,
                    value = p(NoirTapeParams.DIGITAL_AMT),
                    effectiveMagnitude = mag,
                    activity = if (digOn) liveLevels[3] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.DIGITAL_ON, if (digOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.DIGITAL_AMT, it) },
                    testTagPrefix = "noirtape_digital",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniCycleChip(
                        label = "Smooth ${(digSmooth * 100f).roundToInt()}%",
                        accent = ModDigitalViolet,
                        active = digOn,
                        onClick = {
                            val next = when {
                                digSmooth < 0.35f -> 0.65f
                                digSmooth < 0.78f -> 0.90f
                                else -> 0.25f
                            }
                            ctx.onParamChange(NoirTapeParams.DIGITAL_SMOOTH, next)
                        }
                    )
                    Spacer(Modifier.height(22.dp))
                }

                // 5. SPACE
                val spaceOn = p(NoirTapeParams.SPACE_ON) >= 0.5f
                val spaceStereo = p(NoirTapeParams.SPACE_STEREO) >= 0.5f
                NoirVerticalModuleCard(
                    title = "SPACE",
                    subtitle = "Spring",
                    accent = ModSpaceBlue,
                    enabled = spaceOn,
                    value = p(NoirTapeParams.SPACE_AMT),
                    effectiveMagnitude = mag,
                    activity = if (spaceOn) liveLevels[4] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.SPACE_ON, if (spaceOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.SPACE_AMT, it) },
                    testTagPrefix = "noirtape_space",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniToggleChip(
                        label = if (spaceStereo) "Stereo" else "Mono",
                        checked = spaceStereo,
                        accent = ModSpaceBlue,
                        onClick = { ctx.onParamChange(NoirTapeParams.SPACE_STEREO, if (spaceStereo) 0f else 1f) }
                    )
                    Spacer(Modifier.height(22.dp))
                }

                // 6. MAGNETIC
                val magOn = p(NoirTapeParams.MAGNETIC_ON) >= 0.5f
                val magWear = p(NoirTapeParams.MAGNETIC_WEAR)
                NoirVerticalModuleCard(
                    title = "MAGNETIC",
                    subtitle = "Wear",
                    accent = ModMagneticGold,
                    enabled = magOn,
                    value = p(NoirTapeParams.MAGNETIC_AMT),
                    effectiveMagnitude = mag,
                    activity = if (magOn) liveLevels[5] else 0f,
                    onToggle = { ctx.onParamChange(NoirTapeParams.MAGNETIC_ON, if (magOn) 0f else 1f) },
                    onValueChange = { ctx.onParamChange(NoirTapeParams.MAGNETIC_AMT, it) },
                    testTagPrefix = "noirtape_magnetic",
                    modifier = if (fitAllSix) Modifier.weight(1f) else cardModifier()
                ) {
                    NoirMiniCycleChip(
                        label = "Wear ${(magWear * 100f).roundToInt()}%",
                        accent = ModMagneticGold,
                        active = magOn,
                        onClick = {
                            val next = when {
                                magWear < 0.30f -> 0.45f
                                magWear < 0.65f -> 0.80f
                                else -> 0.20f
                            }
                            ctx.onParamChange(NoirTapeParams.MAGNETIC_WEAR, next)
                        }
                    )
                    Spacer(Modifier.height(22.dp))
                }
            }
        }

        // ==================== MASTER STRIP: MAGNITUDE + TONE LOW/HIGH CUT + OUTPUT ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = NoirOrange, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MAGNITUDE (МАСТЕР-ИНТЕНСИВНОСТЬ)",
                    color = NoirOrange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "${(mag * 100f).roundToInt()}%",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Slider(
                value = mag,
                onValueChange = { ctx.onParamChange(NoirTapeParams.MAGNITUDE, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .testTag("noirtape_magnitude_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = NoirOrange,
                    activeTrackColor = NoirOrange,
                    inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioRotaryKnob(
                    label = "Tone LowCut",
                    value = lowCut,
                    valueText = NoirTapeParams.formatFreqHz(NoirTapeParams.lowCutNormToHz(lowCut)),
                    accent = ModMagneticGold,
                    diameter = 48.dp,
                    onValueChange = { ctx.onParamChange(NoirTapeParams.TONE_LOW_CUT, it) }
                )
                StudioRotaryKnob(
                    label = "Tone HighCut",
                    value = highCut,
                    valueText = NoirTapeParams.formatFreqHz(NoirTapeParams.highCutNormToHz(highCut)),
                    accent = ModMagneticGold,
                    diameter = 48.dp,
                    onValueChange = { ctx.onParamChange(NoirTapeParams.TONE_HIGH_CUT, it) }
                )
                StudioRotaryKnob(
                    label = "Output Gain",
                    value = (outGain / 1.5f).coerceIn(0f, 1f),
                    valueText = "${(outGain * 100f).roundToInt()}%",
                    accent = NoirOrange,
                    diameter = 48.dp,
                    onValueChange = { ctx.onParamChange(NoirTapeParams.OUTPUT_GAIN, it * 1.5f) }
                )
            }
        }
    }

    // ==================== LIQUID GLASS PRESET BROWSER (10 PRESETS) ====================
    if (showPresetBrowser) {
        StudioGlassAlertDialog(
            onDismissRequest = { showPresetBrowser = false },
            accentRim = NoirOrange,
            maxWidth = 500.dp,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Пресеты NoirTape (10)", color = StudioTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Винтажный цвет, кассета, дождь, нуар и лоу-фай", color = StudioTextSecondary, fontSize = 11.sp)
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(NoirTapePresets.allPresets, key = { _, pr -> pr.id }) { _, pr ->
                        val selected = pr.id == ctx.presetId || pr.name == ctx.presetId
                        val prMag = ((pr.params[NoirTapeParams.MAGNITUDE] ?: 0.8f) * 100f).roundToInt()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassCard(
                                    cornerRadius = 12.dp,
                                    accent = if (selected) NoirOrange else Color.White,
                                    highlighted = selected
                                )
                                .appleBouncyClick {
                                    ctx.onSelectPreset(pr)
                                    showPresetBrowser = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = pr.name,
                                    color = if (selected) NoirOrange else StudioTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Mag $prMag%",
                                    color = NoirOrange.copy(alpha = 0.85f),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(NoirOrange.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = "Выбран", tint = NoirOrange, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .liquidGlassCapsule(shape = RoundedCornerShape(12.dp), accent = NoirOrange, selected = true)
                        .appleBouncyClick { showPresetBrowser = false }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Закрыть", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun NoirVerticalModuleCard(
    title: String,
    subtitle: String,
    accent: Color,
    enabled: Boolean,
    value: Float,
    effectiveMagnitude: Float,
    activity: Float,
    onToggle: () -> Unit,
    onValueChange: (Float) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    footerControls: @Composable () -> Unit
) {
    val activeAccent = if (enabled) accent else StudioTextMuted
    Column(
        modifier = modifier
            .liquidGlassCard(
                cornerRadius = 16.dp,
                accent = activeAccent,
                highlighted = enabled
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("${testTagPrefix}_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ON/OFF Power toggle pill
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (enabled) accent else Color(0xFF1A1E28))
                .border(1.dp, if (enabled) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f), CircleShape)
                .testTag("${testTagPrefix}_toggle")
                .appleBouncyClick(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PowerSettingsNew,
                contentDescription = "Вкл/выкл $title",
                tint = if (enabled) Color.Black else StudioTextMuted,
                modifier = Modifier.size(16.dp)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = if (enabled) Color.White else StudioTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp,
                maxLines = 1
            )
            Text(
                text = subtitle,
                color = activeAccent.copy(alpha = 0.85f),
                fontSize = 9.sp,
                maxLines = 1
            )
        }

        // Live activity LED bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            val actFrac = (activity * 1.4f).coerceIn(0f, 1f)
            if (enabled && actFrac > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(actFrac)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent)
                )
            }
        }

        // Draggable glowing vertical fader
        NoirVerticalFader(
            value = value.coerceIn(0f, 1f),
            scaledPreview = (value * effectiveMagnitude).coerceIn(0f, 1f),
            accent = activeAccent,
            enabled = enabled,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .testTag("${testTagPrefix}_fader")
        )

        Text(
            text = "${(value * 100f).roundToInt()}%",
            color = if (enabled) accent else StudioTextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            footerControls()
        }
    }
}

@Composable
private fun NoirVerticalFader(
    value: Float,
    scaledPreview: Float,
    accent: Color,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0C0E14))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.35f else 0.12f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val next = (1f - offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                    onValueChange(next)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val next = (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                    onValueChange(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 8.dp, horizontal = 10.dp)) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val trackW = 10f

            // Track recess
            drawRoundRect(
                color = Color.White.copy(alpha = 0.08f),
                topLeft = Offset(cx - trackW * 0.5f, 0f),
                size = Size(trackW, h),
                cornerRadius = CornerRadius(5f, 5f)
            )

            // Active Magnitude-scaled fill bar
            val fillH = (scaledPreview * h).coerceIn(0f, h)
            if (enabled && fillH > 1f) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(accent, accent.copy(alpha = 0.35f)),
                        startY = h - fillH,
                        endY = h
                    ),
                    topLeft = Offset(cx - trackW * 0.5f, h - fillH),
                    size = Size(trackW, fillH),
                    cornerRadius = CornerRadius(5f, 5f)
                )
            }

            // Fader cap at actual parameter position
            val capY = ((1f - value) * h).coerceIn(6f, h - 6f)
            drawRoundRect(
                color = if (enabled) Color(0xFF252A36) else Color(0xFF181B22),
                topLeft = Offset(cx - 16f, capY - 7f),
                size = Size(32f, 14f),
                cornerRadius = CornerRadius(5f, 5f)
            )
            drawLine(
                color = if (enabled) accent else StudioTextMuted,
                start = Offset(cx - 11f, capY),
                end = Offset(cx + 11f, capY),
                strokeWidth = 2.4f
            )
        }
    }
}

@Composable
private fun NoirMiniCycleChip(
    label: String,
    accent: Color,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .liquidGlassCapsule(
                shape = RoundedCornerShape(8.dp),
                accent = accent,
                selected = active
            )
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Color.White else StudioTextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NoirMiniToggleChip(
    label: String,
    checked: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (checked) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            .appleBouncyClick(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (checked) accent else StudioTextSecondary,
            fontSize = 9.sp,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
