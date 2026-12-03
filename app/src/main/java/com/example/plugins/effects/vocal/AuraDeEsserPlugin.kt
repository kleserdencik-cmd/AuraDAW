package com.example.plugins.effects.vocal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

object AuraDeEsserParams {
    const val FREQ = "freq"
    const val THRESHOLD = "threshold"
    const val RANGE = "range"
    const val MODE = "mode" // 0 = Split-Band, 1 = Wideband
    const val LISTEN_S = "listen_s" // 0 = Off, 1 = Listen Sibilance

    val parameterSpecs: List<PluginParamSpec> = listOf(
        PluginParamSpec(
            id = FREQ,
            name = "Частота S",
            min = 4000f,
            max = 11000f,
            defaultValue = 6800f,
            unit = "Гц",
            formatter = { v -> String.format(Locale.US, "%.1f кГц", v / 1000f) }
        ),
        PluginParamSpec(
            id = THRESHOLD,
            name = "Порог",
            min = -48f,
            max = 0f,
            defaultValue = -22f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "%.1f дБ", v) }
        ),
        PluginParamSpec(
            id = RANGE,
            name = "Макс. GR",
            min = 0f,
            max = 18f,
            defaultValue = 8.5f,
            unit = "дБ",
            formatter = { v -> String.format(Locale.US, "-%.1f дБ", v) }
        ),
        PluginParamSpec(
            id = MODE,
            name = "Режим",
            min = 0f,
            max = 1f,
            defaultValue = 0f,
            valueLabels = listOf("Split-Band", "Wideband")
        ),
        PluginParamSpec(
            id = LISTEN_S,
            name = "Listen S",
            min = 0f,
            max = 1f,
            defaultValue = 0f,
            valueLabels = listOf("Выкл", "Listen S")
        )
    )

    fun defaultParams(): Map<String, Float> = parameterSpecs.associate { it.id to it.defaultValue }
}

object AuraDeEsserPresets {
    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "smooth_male_s",
            name = "Мягкий мужской вокал",
            params = mapOf(
                AuraDeEsserParams.FREQ to 5800f,
                AuraDeEsserParams.THRESHOLD to -21f,
                AuraDeEsserParams.RANGE to 7.5f,
                AuraDeEsserParams.MODE to 0f,
                AuraDeEsserParams.LISTEN_S to 0f
            )
        ),
        AuraPluginPreset(
            id = "crisp_female_s",
            name = "Чистый женский вокал",
            params = mapOf(
                AuraDeEsserParams.FREQ to 7600f,
                AuraDeEsserParams.THRESHOLD to -24f,
                AuraDeEsserParams.RANGE to 9.0f,
                AuraDeEsserParams.MODE to 0f,
                AuraDeEsserParams.LISTEN_S to 0f
            )
        ),
        AuraPluginPreset(
            id = "aggressive_pop",
            name = "Агрессивный Pop / Rap",
            params = mapOf(
                AuraDeEsserParams.FREQ to 6600f,
                AuraDeEsserParams.THRESHOLD to -28f,
                AuraDeEsserParams.RANGE to 13.5f,
                AuraDeEsserParams.MODE to 0f,
                AuraDeEsserParams.LISTEN_S to 0f
            )
        ),
        AuraPluginPreset(
            id = "wideband_gentle",
            name = "Wideband Мягкий",
            params = mapOf(
                AuraDeEsserParams.FREQ to 7000f,
                AuraDeEsserParams.THRESHOLD to -20f,
                AuraDeEsserParams.RANGE to 6.0f,
                AuraDeEsserParams.MODE to 1f,
                AuraDeEsserParams.LISTEN_S to 0f
            )
        )
    )
}

object AuraDeEsserMeterBus {
    @Volatile var gainReductionDb: Float = 0f
    @Volatile var sibilanceLevelDb: Float = -60f
    const val HIST_SIZE = 48
    val grHistory = FloatArray(HIST_SIZE)
    @Volatile var writeIdx = 0

    fun pushGr(grDb: Float) {
        val idx = writeIdx % HIST_SIZE
        grHistory[idx] = grDb.coerceIn(0f, 18f)
        writeIdx = (idx + 1) % HIST_SIZE
    }
}

object AuraDeEsserPlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_DEESSER,
        name = "AuraDeEsser",
        shortDescription = "Студийный де-эссер (Split-Band / Wideband, 4–11 кГц, Listen S) в духе FabFilter Pro-DS.",
        kind = PluginKind.EFFECT,
        category = PluginCategory.VOCAL,
        badge = "DE-ESS",
        accentColor = 0xFF38BDF8L,
        parameters = AuraDeEsserParams.parameterSpecs,
        quickTileParamIds = listOf(
            AuraDeEsserParams.FREQ,
            AuraDeEsserParams.THRESHOLD,
            AuraDeEsserParams.RANGE,
            AuraDeEsserParams.MODE
        ),
        presets = AuraDeEsserPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraDeEsserInstance(sampleRate)
}

/**
 * RT-safe Split-Band / Wideband De-Esser with sidechain bandpass (4..11 kHz) and Listen S audition.
 * Strictly zero heap allocations inside [processStereo].
 */
class AuraDeEsserInstance(private val sampleRate: Float = 44100f) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_DEESSER

    @Volatile private var freqHz = 6800f
    @Volatile private var thresholdDb = -22f
    @Volatile private var rangeDb = 8.5f
    @Volatile private var widebandMode = false
    @Volatile private var listenS = false

    private val scBandL = VocalBiquad()
    private val scBandR = VocalBiquad()
    private val splitLpL = VocalBiquad()
    private val splitLpR = VocalBiquad()
    private var lastConfiguredFreq = -1f

    private var scEnv = 0f
    private var gainLinear = 1f
    private var sampleCounter = 0

    private val attackCoeff = 1f - exp((-1.0 / (0.0006 * sampleRate)).toDouble()).toFloat()
    private val releaseCoeff = 1f - exp((-1.0 / (0.042 * sampleRate)).toDouble()).toFloat()
    private val gainSmoothAttack = 1f - exp((-1.0 / (0.0012 * sampleRate)).toDouble()).toFloat()
    private val gainSmoothRelease = 1f - exp((-1.0 / (0.055 * sampleRate)).toDouble()).toFloat()

    init {
        configureFilters(freqHz)
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraDeEsserParams.FREQ -> freqHz = value.coerceIn(4000f, 11000f)
            AuraDeEsserParams.THRESHOLD -> thresholdDb = value.coerceIn(-48f, 0f)
            AuraDeEsserParams.RANGE -> rangeDb = value.coerceIn(0f, 18f)
            AuraDeEsserParams.MODE -> widebandMode = value >= 0.5f
            AuraDeEsserParams.LISTEN_S -> listenS = value >= 0.5f
        }
    }

    override fun reset() {
        scBandL.reset(); scBandR.reset()
        splitLpL.reset(); splitLpR.reset()
        scEnv = 0f
        gainLinear = 1f
        sampleCounter = 0
    }

    private fun configureFilters(targetFreq: Float) {
        if (abs(targetFreq - lastConfiguredFreq) < 5f) return
        lastConfiguredFreq = targetFreq
        scBandL.setBandPass(targetFreq, 1.85f, sampleRate)
        scBandR.setBandPass(targetFreq, 1.85f, sampleRate)
        val splitCorner = (targetFreq * 0.48f).coerceIn(1800f, 5200f)
        splitLpL.setLowPass(splitCorner, 0.707f, sampleRate)
        splitLpR.setLowPass(splitCorner, 0.707f, sampleRate)
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        configureFilters(freqHz)
        val thresh = thresholdDb
        val maxRange = rangeDb
        val isWide = widebandMode
        val soloS = listenS

        var maxGrDb = 0f
        var maxSc = 1e-5f

        for (i in 0 until frames) {
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f

            // Sidechain sibilance detector (4..11 kHz bandpass)
            val sL = scBandL.process(inL)
            val sR = scBandR.process(inR)
            val det = max(abs(sL), abs(sR))
            if (det > maxSc) maxSc = det

            val envCoeff = if (det > scEnv) attackCoeff else releaseCoeff
            scEnv += (det - scEnv) * envCoeff
            val scDb = 20f * log10(scEnv.coerceAtLeast(1e-5f))

            // Compute desired gain reduction (soft knee 3 dB, 4:1 ratio above threshold, capped at rangeDb)
            val over = scDb - thresh
            val rawGrDb = if (over > 0f) (over * 0.78f).coerceAtMost(maxRange) else 0f
            val targetGain = 10.0.pow((-rawGrDb / 20.0)).toFloat().coerceIn(0.1f, 1f)

            val gCoeff = if (targetGain < gainLinear) gainSmoothAttack else gainSmoothRelease
            gainLinear += (targetGain - gainLinear) * gCoeff

            val currentGrDb = (-20f * log10(gainLinear.coerceAtLeast(1e-4f))).coerceIn(0f, 18f)
            if (currentGrDb > maxGrDb) maxGrDb = currentGrDb

            if (soloS) {
                // Audition the isolated sibilance band being detected/removed
                left[i] = (sL * 1.45f).coerceIn(-1.5f, 1.5f)
                right[i] = (sR * 1.45f).coerceIn(-1.5f, 1.5f)
            } else if (isWide) {
                left[i] = (inL * gainLinear).coerceIn(-1.5f, 1.5f)
                right[i] = (inR * gainLinear).coerceIn(-1.5f, 1.5f)
            } else {
                // Split-Band: phase-complementary LP split so lo + hi == in identically when GR = 0,
                // while attenuating ONLY HF sibilance and preserving warm low/mid vocal body!
                val loL = splitLpL.process(inL)
                val loR = splitLpR.process(inR)
                val hiL = inL - loL
                val hiR = inR - loR
                left[i] = (loL + hiL * gainLinear).coerceIn(-1.5f, 1.5f)
                right[i] = (loR + hiR * gainLinear).coerceIn(-1.5f, 1.5f)
            }

            sampleCounter++
            if (sampleCounter >= 1024) {
                sampleCounter = 0
                AuraDeEsserMeterBus.pushGr(maxGrDb)
            }
        }

        AuraDeEsserMeterBus.gainReductionDb = maxGrDb
        AuraDeEsserMeterBus.sibilanceLevelDb = (20f * log10(maxSc)).coerceIn(-60f, 0f)
    }
}

private val DeEssSky = Color(0xFF38BDF8)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraDeEsserScreen(ctx: PluginUiContext) {
    val defaults = remember { AuraDeEsserParams.defaultParams() }
    fun p(key: String): Float = ctx.params[key] ?: defaults[key] ?: 0f

    val freq = p(AuraDeEsserParams.FREQ).coerceIn(4000f, 11000f)
    val threshold = p(AuraDeEsserParams.THRESHOLD).coerceIn(-48f, 0f)
    val range = p(AuraDeEsserParams.RANGE).coerceIn(0f, 18f)
    val isWide = p(AuraDeEsserParams.MODE) >= 0.5f
    val listenS = p(AuraDeEsserParams.LISTEN_S) >= 0.5f

    var liveGrDb by remember { mutableFloatStateOf(0f) }
    var liveSibDb by remember { mutableFloatStateOf(-60f) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            liveGrDb = AuraDeEsserMeterBus.gainReductionDb
            liveSibDb = AuraDeEsserMeterBus.sibilanceLevelDb
            tick++
            delay(40L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_deesser_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Mode + Listen S + Presets bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = if (listenS) StudioSoloAmber else DeEssSky, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = !isWide, accent = DeEssSky)
                            .appleBouncyClick { ctx.onParamChange(AuraDeEsserParams.MODE, 0f) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("deesser_mode_split")
                    ) {
                        Text("Split-Band", color = if (!isWide) DeEssSky else StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = isWide, accent = DeEssSky)
                            .appleBouncyClick { ctx.onParamChange(AuraDeEsserParams.MODE, 1f) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("deesser_mode_wide")
                    ) {
                        Text("Wideband", color = if (isWide) DeEssSky else StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Listen S audition toggle
                Row(
                    modifier = Modifier
                        .liquidGlassCapsule(selected = listenS, accent = StudioSoloAmber)
                        .appleBouncyClick { ctx.onParamChange(AuraDeEsserParams.LISTEN_S, if (listenS) 0f else 1f) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("deesser_listen_s_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.Headphones,
                        contentDescription = "Прослушать шипящие",
                        tint = if (listenS) StudioSoloAmber else StudioTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (listenS) "LISTEN S • ВКЛ" else "Listen S",
                        color = if (listenS) StudioSoloAmber else StudioTextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Preset chips
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AuraDeEsserPresets.allPresets.forEach { preset ->
                    val selected = ctx.presetId == preset.name || ctx.presetId == preset.id
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = selected, accent = DeEssSky)
                            .appleBouncyClick { ctx.onSelectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(preset.name, color = if (selected) DeEssSky else StudioTextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Live Sibilance Activity & Gain Reduction Visualizer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DeEssSky)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ПОДАВЛЕНИЕ ШИПЯЩИХ («С / Ш / Ц»)",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = DeEssSky
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = String.format(Locale.US, "S-вход: %.1f дБ", liveSibDb),
                        style = MonoReadoutSmall.copy(fontSize = 10.sp),
                        color = StudioTextSecondary
                    )
                    Text(
                        text = String.format(Locale.US, "GR: -%.1f дБ", liveGrDb),
                        style = MonoReadoutSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        color = if (liveGrDb > 0.4f) StudioSoloAmber else DeEssSky
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC060C16))
                    .border(1.dp, DeEssSky.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val unusedTick = tick
                    val w = size.width
                    val h = size.height

                    // Band center frequency indicator window (4..11 kHz)
                    val freqNorm = ((freq - 4000f) / 7000f).coerceIn(0f, 1f)
                    val bandCenterX = w * (0.28f + freqNorm * 0.58f)
                    val bandWidth = w * 0.16f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, DeEssSky.copy(alpha = 0.22f), Color.Transparent),
                            startX = bandCenterX - bandWidth,
                            endX = bandCenterX + bandWidth
                        ),
                        topLeft = Offset(bandCenterX - bandWidth, 0f),
                        size = Size(bandWidth * 2f, h)
                    )
                    drawLine(
                        color = DeEssSky.copy(alpha = 0.45f),
                        start = Offset(bandCenterX, 0f),
                        end = Offset(bandCenterX, h),
                        strokeWidth = 1.2.dp.toPx()
                    )

                    // Scrolling GR history curve from top downward (FabFilter Pro-DS style)
                    val hist = AuraDeEsserMeterBus.grHistory
                    val wIdx = AuraDeEsserMeterBus.writeIdx
                    val n = AuraDeEsserMeterBus.HIST_SIZE
                    val grPath = Path()
                    val fillPath = Path()
                    fillPath.moveTo(0f, 0f)
                    for (k in 0 until n) {
                        val sampleGr = hist[(wIdx + k) % n]
                        val x = (k.toFloat() / (n - 1).coerceAtLeast(1)) * w
                        val y = (sampleGr / 18f).coerceIn(0f, 1f) * (h * 0.85f)
                        if (k == 0) grPath.moveTo(x, y) else grPath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    fillPath.lineTo(w, 0f)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            listOf(StudioSoloAmber.copy(alpha = 0.42f), DeEssSky.copy(alpha = 0.08f))
                        )
                    )
                    drawPath(
                        path = grPath,
                        color = if (unusedTick >= 0) StudioSoloAmber else DeEssSky,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Right-edge live GR vertical bar
                    val barW = 10.dp.toPx()
                    val barH = (liveGrDb / 18f).coerceIn(0f, 1f) * (h - 12.dp.toPx())
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.08f),
                        topLeft = Offset(w - barW - 8.dp.toPx(), 6.dp.toPx()),
                        size = Size(barW, h - 12.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    if (barH > 1f) {
                        drawRoundRect(
                            color = StudioSoloAmber,
                            topLeft = Offset(w - barW - 8.dp.toPx(), 6.dp.toPx()),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }
                }
            }
        }

        // Primary Knobs Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DeEssSky)
                .padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val freqSpec = AuraDeEsserParams.parameterSpecs[0]
            val threshSpec = AuraDeEsserParams.parameterSpecs[1]
            val rangeSpec = AuraDeEsserParams.parameterSpecs[2]

            StudioRotaryKnob(
                label = "ЧАСТОТА S",
                value = freqSpec.normalize(freq),
                valueText = freqSpec.formatValue(freq),
                accent = DeEssSky,
                diameter = 78.dp,
                onValueChange = { ctx.onParamChange(AuraDeEsserParams.FREQ, freqSpec.denormalize(it)) }
            )
            StudioRotaryKnob(
                label = "ПОРОГ",
                value = threshSpec.normalize(threshold),
                valueText = threshSpec.formatValue(threshold),
                accent = StudioSoloAmber,
                diameter = 86.dp,
                onValueChange = { ctx.onParamChange(AuraDeEsserParams.THRESHOLD, threshSpec.denormalize(it)) }
            )
            StudioRotaryKnob(
                label = "МАКС. GR",
                value = rangeSpec.normalize(range),
                valueText = rangeSpec.formatValue(range),
                accent = DeEssSky,
                diameter = 78.dp,
                onValueChange = { ctx.onParamChange(AuraDeEsserParams.RANGE, rangeSpec.denormalize(it)) }
            )
        }
    }
}
