package com.example.plugins.effects.vocal

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import com.example.plugins.ui.PluginUiContext
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.theme.MonoReadoutSmall
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioSoloAmber
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

object VocalRiderParams {
    const val TARGET_DB = "target_db"
    const val NOISE_FLOOR_DB = "noise_floor_db"
    const val MAX_BOOST_DB = "max_boost_db"
    const val MAX_CUT_DB = "max_cut_db"
    const val SPEED = "speed" // 0 = Slow, 1 = Fast
    const val OUTPUT_TRIM_DB = "output_trim_db"

    val parameterSpecs: List<PluginParamSpec> = listOf(
        PluginParamSpec(
            id = TARGET_DB,
            name = "Цель",
            min = -24f,
            max = -6f,
            defaultValue = -14f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "%.1f дБ", v) }
        ),
        PluginParamSpec(
            id = NOISE_FLOOR_DB,
            name = "Порог шума",
            min = -60f,
            max = -20f,
            defaultValue = -42f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "%.0f дБ", v) }
        ),
        PluginParamSpec(
            id = MAX_BOOST_DB,
            name = "Макс. +",
            min = 0f,
            max = 12f,
            defaultValue = 6f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "+%.1f дБ", v) }
        ),
        PluginParamSpec(
            id = MAX_CUT_DB,
            name = "Макс. -",
            min = 0f,
            max = 12f,
            defaultValue = 6f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "-%.1f дБ", v) }
        ),
        PluginParamSpec(
            id = SPEED,
            name = "Скорость",
            min = 0f,
            max = 1f,
            defaultValue = 0f,
            valueLabels = listOf("Slow", "Fast")
        ),
        PluginParamSpec(
            id = OUTPUT_TRIM_DB,
            name = "Выход",
            min = -12f,
            max = 12f,
            defaultValue = 0f,
            unit = "дБ",
            formatter = { v ->
                if (v >= 0f) String.format(Locale.US, "+%.1f дБ", v)
                else String.format(Locale.US, "%.1f дБ", v)
            }
        )
    )

    fun defaultParams(): Map<String, Float> = parameterSpecs.associate { it.id to it.defaultValue }
}

object VocalRiderPresets {
    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "lead_vocal_steady",
            name = "Ровный лид-вокал",
            params = mapOf(
                VocalRiderParams.TARGET_DB to -14f,
                VocalRiderParams.NOISE_FLOOR_DB to -42f,
                VocalRiderParams.MAX_BOOST_DB to 6f,
                VocalRiderParams.MAX_CUT_DB to 6f,
                VocalRiderParams.SPEED to 0f,
                VocalRiderParams.OUTPUT_TRIM_DB to 0f
            )
        ),
        AuraPluginPreset(
            id = "rap_fast_rider",
            name = "Рэп / Быстрый фейдер",
            params = mapOf(
                VocalRiderParams.TARGET_DB to -11f,
                VocalRiderParams.NOISE_FLOOR_DB to -38f,
                VocalRiderParams.MAX_BOOST_DB to 7f,
                VocalRiderParams.MAX_CUT_DB to 8f,
                VocalRiderParams.SPEED to 1f,
                VocalRiderParams.OUTPUT_TRIM_DB to 0f
            )
        ),
        AuraPluginPreset(
            id = "soft_ballad",
            name = "Баллада / Мягкий",
            params = mapOf(
                VocalRiderParams.TARGET_DB to -16f,
                VocalRiderParams.NOISE_FLOOR_DB to -46f,
                VocalRiderParams.MAX_BOOST_DB to 8f,
                VocalRiderParams.MAX_CUT_DB to 4.5f,
                VocalRiderParams.SPEED to 0f,
                VocalRiderParams.OUTPUT_TRIM_DB to 0f
            )
        ),
        AuraPluginPreset(
            id = "podcast_voice",
            name = "Диктор / Подкаст",
            params = mapOf(
                VocalRiderParams.TARGET_DB to -13f,
                VocalRiderParams.NOISE_FLOOR_DB to -36f,
                VocalRiderParams.MAX_BOOST_DB to 9f,
                VocalRiderParams.MAX_CUT_DB to 6f,
                VocalRiderParams.SPEED to 1f,
                VocalRiderParams.OUTPUT_TRIM_DB to 1f
            )
        )
    )
}

object VocalRiderMeterBus {
    @Volatile var riderGainDb: Float = 0f
    @Volatile var inputRmsDb: Float = -60f
    @Volatile var outputRmsDb: Float = -60f
    @Volatile var isNoiseHold: Boolean = true
}

object VocalRiderPlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_VOCAL_RIDER,
        name = "VocalRider",
        shortDescription = "Автоматический вокальный фейдер с защитой пауз Noise Floor в духе Waves Vocal Rider.",
        kind = PluginKind.EFFECT,
        category = PluginCategory.VOCAL,
        badge = "RIDER",
        accentColor = 0xFF22C55EL,
        parameters = VocalRiderParams.parameterSpecs,
        quickTileParamIds = listOf(
            VocalRiderParams.TARGET_DB,
            VocalRiderParams.NOISE_FLOOR_DB,
            VocalRiderParams.MAX_BOOST_DB,
            VocalRiderParams.MAX_CUT_DB
        ),
        presets = VocalRiderPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = VocalRiderInstance(sampleRate)
}

/**
 * RT-safe Automatic Vocal Fader Rider (`aura_vocal_rider`).
 *
 * - Strictly ZERO allocations inside [processStereo].
 * - Tracks vocal RMS level against [targetDb]; below [noiseFloorDb] the rider freezes so breaths
 *   and room noise in pauses are NEVER boosted!
 */
class VocalRiderInstance(private val sampleRate: Float = 44100f) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_VOCAL_RIDER

    @Volatile private var targetDb = -14f
    @Volatile private var noiseFloorDb = -42f
    @Volatile private var maxBoostDb = 6f
    @Volatile private var maxCutDb = 6f
    @Volatile private var fastMode = false
    @Volatile private var outputTrimDb = 0f

    private var rmsSqState = 0f
    private var outRmsSqState = 0f
    private var currentRiderDb = 0f
    private var holdActive = true

    private val rmsCoeffFast = 1f - exp((-1.0 / (0.045 * sampleRate)).toDouble()).toFloat()
    private val rmsCoeffSlow = 1f - exp((-1.0 / (0.140 * sampleRate)).toDouble()).toFloat()
    private val faderCoeffFast = 1f - exp((-1.0 / (0.065 * sampleRate)).toDouble()).toFloat()
    private val faderCoeffSlow = 1f - exp((-1.0 / (0.240 * sampleRate)).toDouble()).toFloat()

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            VocalRiderParams.TARGET_DB -> targetDb = value.coerceIn(-24f, -6f)
            VocalRiderParams.NOISE_FLOOR_DB -> noiseFloorDb = value.coerceIn(-60f, -20f)
            VocalRiderParams.MAX_BOOST_DB -> maxBoostDb = value.coerceIn(0f, 12f)
            VocalRiderParams.MAX_CUT_DB -> maxCutDb = value.coerceIn(0f, 12f)
            VocalRiderParams.SPEED -> fastMode = value >= 0.5f
            VocalRiderParams.OUTPUT_TRIM_DB -> outputTrimDb = value.coerceIn(-12f, 12f)
        }
    }

    override fun reset() {
        rmsSqState = 0f
        outRmsSqState = 0f
        currentRiderDb = 0f
        holdActive = true
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val target = targetDb
        val floor = noiseFloorDb
        val boostCap = maxBoostDb
        val cutCap = maxCutDb
        val rmsC = if (fastMode) rmsCoeffFast else rmsCoeffSlow
        val faderC = if (fastMode) faderCoeffFast else faderCoeffSlow
        val trimLinear = 10.0.pow((outputTrimDb / 20.0)).toFloat()

        for (i in 0 until frames) {
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            val mono = 0.5f * (inL + inR)
            val sq = mono * mono
            rmsSqState += (sq - rmsSqState) * rmsC
            val rms = sqrt(rmsSqState.coerceAtLeast(1e-10f))
            val inDb = 20f * log10(rms)

            // Hysteresis around noise floor so pauses freeze fader instead of pumping breaths
            if (holdActive) {
                if (inDb > floor + 1.5f) holdActive = false
            } else {
                if (inDb < floor - 1.0f) holdActive = true
            }

            if (!holdActive) {
                val desiredDb = (target - inDb).coerceIn(-cutCap, boostCap)
                currentRiderDb += (desiredDb - currentRiderDb) * faderC
            } else {
                // In pauses: hold fader steady (clamp safely to new range if user moves maxBoost/maxCut)
                currentRiderDb = currentRiderDb.coerceIn(-cutCap, boostCap)
            }

            val gainLin = 10.0.pow((currentRiderDb / 20.0)).toFloat() * trimLinear
            val outL = (inL * gainLin).coerceIn(-1.5f, 1.5f)
            val outR = (inR * gainLin).coerceIn(-1.5f, 1.5f)
            left[i] = outL
            right[i] = outR

            val outMono = 0.5f * (outL + outR)
            outRmsSqState += (outMono * outMono - outRmsSqState) * rmsC
        }

        VocalRiderMeterBus.riderGainDb = currentRiderDb
        VocalRiderMeterBus.inputRmsDb = (20f * log10(sqrt(rmsSqState.coerceAtLeast(1e-10f)))).coerceIn(-60f, 0f)
        VocalRiderMeterBus.outputRmsDb = (20f * log10(sqrt(outRmsSqState.coerceAtLeast(1e-10f)))).coerceIn(-60f, 0f)
        VocalRiderMeterBus.isNoiseHold = holdActive
    }
}

private val RiderGreen = Color(0xFF22C55E)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VocalRiderScreen(ctx: PluginUiContext) {
    val defaults = remember { VocalRiderParams.defaultParams() }
    fun p(key: String): Float = ctx.params[key] ?: defaults[key] ?: 0f

    val targetDb = p(VocalRiderParams.TARGET_DB).coerceIn(-24f, -6f)
    val noiseFloorDb = p(VocalRiderParams.NOISE_FLOOR_DB).coerceIn(-60f, -20f)
    val maxBoost = p(VocalRiderParams.MAX_BOOST_DB).coerceIn(0f, 12f)
    val maxCut = p(VocalRiderParams.MAX_CUT_DB).coerceIn(0f, 12f)
    val fastMode = p(VocalRiderParams.SPEED) >= 0.5f
    val outTrim = p(VocalRiderParams.OUTPUT_TRIM_DB).coerceIn(-12f, 12f)

    var liveRiderDb by remember { mutableFloatStateOf(0f) }
    var liveInDb by remember { mutableFloatStateOf(-60f) }
    var liveOutDb by remember { mutableFloatStateOf(-60f) }
    var noiseHold by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        while (true) {
            liveRiderDb = VocalRiderMeterBus.riderGainDb
            liveInDb = VocalRiderMeterBus.inputRmsDb
            liveOutDb = VocalRiderMeterBus.outputRmsDb
            noiseHold = VocalRiderMeterBus.isNoiseHold
            delay(36L)
        }
    }

    val animatedFaderDb by animateFloatAsState(
        targetValue = liveRiderDb.coerceIn(-12f, 12f),
        animationSpec = tween(durationMillis = 55),
        label = "vocal_rider_fader"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vocal_rider_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Presets + Slow/Fast + Noise Hold LED
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = RiderGreen, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = !fastMode, accent = RiderGreen)
                            .appleBouncyClick { ctx.onParamChange(VocalRiderParams.SPEED, 0f) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("vocal_rider_slow_btn")
                    ) {
                        Text("Slow", color = if (!fastMode) RiderGreen else StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = fastMode, accent = RiderGreen)
                            .appleBouncyClick { ctx.onParamChange(VocalRiderParams.SPEED, 1f) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("vocal_rider_fast_btn")
                    ) {
                        Text("Fast", color = if (fastMode) RiderGreen else StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (noiseHold) StudioSoloAmber.copy(alpha = 0.18f) else RiderGreen.copy(alpha = 0.22f))
                        .border(1.dp, if (noiseHold) StudioSoloAmber.copy(alpha = 0.6f) else RiderGreen, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (noiseHold) "ПАУЗА • ФЕЙДЕР ЗАФИКСИРОВАН" else "АКТИВЕН • ВЕДЁТ ВОКАЛ",
                        style = MonoReadoutSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (noiseHold) StudioSoloAmber else RiderGreen
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                VocalRiderPresets.allPresets.forEach { preset ->
                    val selected = ctx.presetId == preset.name || ctx.presetId == preset.id
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = selected, accent = RiderGreen)
                            .appleBouncyClick { ctx.onSelectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(preset.name, color = if (selected) RiderGreen else StudioTextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Main Body: Animated Motorized Running Vertical Fader + Control Knobs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = RiderGreen)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Animated Running Vertical Rider Fader (-12 .. +12 dB) + In/Out meters
            Column(
                modifier = Modifier
                    .width(122.dp)
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC060D12))
                    .border(1.dp, RiderGreen.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = String.format(Locale.US, "%+.1f дБ", animatedFaderDb),
                    style = MonoReadoutSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = if (abs(animatedFaderDb) > 0.2f) RiderGreen else StudioTextPrimary
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val trackX = w * 0.5f
                        val topY = 8.dp.toPx()
                        val botY = h - 8.dp.toPx()
                        val span = (botY - topY).coerceAtLeast(10f)
                        val zeroY = topY + span * 0.5f

                        // Input & Output RMS bars on left & right of fader track
                        val inNorm = ((liveInDb + 60f) / 60f).coerceIn(0f, 1f)
                        val outNorm = ((liveOutDb + 60f) / 60f).coerceIn(0f, 1f)
                        val barW = 7.dp.toPx()
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.08f),
                            topLeft = Offset(6.dp.toPx(), topY),
                            size = Size(barW, span),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawRoundRect(
                            color = StudioCyan.copy(alpha = 0.85f),
                            topLeft = Offset(6.dp.toPx(), botY - span * inNorm),
                            size = Size(barW, span * inNorm),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.08f),
                            topLeft = Offset(w - 6.dp.toPx() - barW, topY),
                            size = Size(barW, span),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawRoundRect(
                            color = RiderGreen.copy(alpha = 0.90f),
                            topLeft = Offset(w - 6.dp.toPx() - barW, botY - span * outNorm),
                            size = Size(barW, span * outNorm),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )

                        // Center fader groove
                        val grooveW = 6.dp.toPx()
                        drawRoundRect(
                            color = Color(0xFF141D26),
                            topLeft = Offset(trackX - grooveW * 0.5f, topY),
                            size = Size(grooveW, span),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )

                        // Allowed boost/cut range window highlight
                        val boostTopY = zeroY - (maxBoost / 12f) * (span * 0.5f)
                        val cutBotY = zeroY + (maxCut / 12f) * (span * 0.5f)
                        drawRoundRect(
                            color = RiderGreen.copy(alpha = 0.28f),
                            topLeft = Offset(trackX - grooveW * 0.5f, boostTopY),
                            size = Size(grooveW, (cutBotY - boostTopY).coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )

                        // 0 dB tick mark
                        drawLine(
                            color = Color.White.copy(alpha = 0.45f),
                            start = Offset(trackX - 18.dp.toPx(), zeroY),
                            end = Offset(trackX + 18.dp.toPx(), zeroY),
                            strokeWidth = 1.dp.toPx()
                        )

                        // Motorized fader cap position
                        val normCap = ((12f - animatedFaderDb) / 24f).coerceIn(0f, 1f)
                        val capY = topY + normCap * span
                        val capW = 34.dp.toPx()
                        val capH = 18.dp.toPx()
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(Color(0xFF334155), Color(0xFF0F172A))
                            ),
                            topLeft = Offset(trackX - capW * 0.5f, capY - capH * 0.5f),
                            size = Size(capW, capH),
                            cornerRadius = CornerRadius(5.dp.toPx())
                        )
                        drawLine(
                            color = if (noiseHold) StudioSoloAmber else RiderGreen,
                            start = Offset(trackX - capW * 0.38f, capY),
                            end = Offset(trackX + capW * 0.38f, capY),
                            strokeWidth = 2.5.dp.toPx()
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("IN", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioCyan)
                    Text("RIDER", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = StudioTextMuted)
                    Text("OUT", style = MonoReadoutSmall.copy(fontSize = 8.sp), color = RiderGreen)
                }
            }

            // Right: Knobs grid
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val targetSpec = VocalRiderParams.parameterSpecs[0]
                val floorSpec = VocalRiderParams.parameterSpecs[1]
                val boostSpec = VocalRiderParams.parameterSpecs[2]
                val cutSpec = VocalRiderParams.parameterSpecs[3]
                val outSpec = VocalRiderParams.parameterSpecs[5]

                StudioRotaryKnob(
                    label = "ЦЕЛЬ (TARGET)",
                    value = targetSpec.normalize(targetDb),
                    valueText = targetSpec.formatValue(targetDb),
                    accent = RiderGreen,
                    diameter = 74.dp,
                    onValueChange = { ctx.onParamChange(VocalRiderParams.TARGET_DB, targetSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "NOISE FLOOR",
                    value = floorSpec.normalize(noiseFloorDb),
                    valueText = floorSpec.formatValue(noiseFloorDb),
                    accent = StudioSoloAmber,
                    diameter = 74.dp,
                    onValueChange = { ctx.onParamChange(VocalRiderParams.NOISE_FLOOR_DB, floorSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "MAX BOOST",
                    value = boostSpec.normalize(maxBoost),
                    valueText = boostSpec.formatValue(maxBoost),
                    accent = RiderGreen,
                    diameter = 66.dp,
                    onValueChange = { ctx.onParamChange(VocalRiderParams.MAX_BOOST_DB, boostSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "MAX CUT",
                    value = cutSpec.normalize(maxCut),
                    valueText = cutSpec.formatValue(maxCut),
                    accent = StudioCyan,
                    diameter = 66.dp,
                    onValueChange = { ctx.onParamChange(VocalRiderParams.MAX_CUT_DB, cutSpec.denormalize(it)) }
                )
                StudioRotaryKnob(
                    label = "ВЫХОД",
                    value = outSpec.normalize(outTrim),
                    valueText = outSpec.formatValue(outTrim),
                    accent = StudioTextPrimary,
                    diameter = 66.dp,
                    onValueChange = { ctx.onParamChange(VocalRiderParams.OUTPUT_TRIM_DB, outSpec.denormalize(it)) }
                )
            }
        }
    }
}
