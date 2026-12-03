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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.appleBouncyClick
import com.example.ui.theme.liquidGlassCapsule
import com.example.ui.theme.liquidGlassCard
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object AuraDoublerParams {
    const val WIDTH = "width"
    const val DETUNE = "detune" // 0..15 cents (+/-)
    const val DELAY_MS = "delay_ms" // 10..38 ms
    const val LOW_CUT_HZ = "low_cut_hz" // 80..800 Hz
    const val TONE_HZ = "tone_hz" // 2500..14000 Hz
    const val MIX = "mix"

    val parameterSpecs: List<PluginParamSpec> = listOf(
        PluginParamSpec(
            id = WIDTH,
            name = "Ширина",
            min = 0f,
            max = 1f,
            defaultValue = 0.85f,
            unit = "%"
        ),
        PluginParamSpec(
            id = DETUNE,
            name = "Детюн",
            min = 0f,
            max = 15f,
            defaultValue = 8.5f,
            unit = "ct",
            formatter = { v -> String.format(Locale.US, "±%.1f ct", v) }
        ),
        PluginParamSpec(
            id = DELAY_MS,
            name = "Задержка",
            min = 10f,
            max = 38f,
            defaultValue = 22f,
            unit = "мс",
            formatter = { v -> "${v.roundToInt()} мс" }
        ),
        PluginParamSpec(
            id = LOW_CUT_HZ,
            name = "Low Cut",
            min = 80f,
            max = 800f,
            defaultValue = 220f,
            unit = "Гц",
            formatter = { v -> "${v.roundToInt()} Гц" }
        ),
        PluginParamSpec(
            id = TONE_HZ,
            name = "Тон ВЧ",
            min = 2500f,
            max = 14000f,
            defaultValue = 8500f,
            unit = "Гц",
            formatter = { v -> String.format(Locale.US, "%.1f кГц", v / 1000f) }
        ),
        PluginParamSpec(
            id = MIX,
            name = "Mix",
            min = 0f,
            max = 1f,
            defaultValue = 0.42f,
            unit = "%"
        )
    )

    fun defaultParams(): Map<String, Float> = parameterSpecs.associate { it.id to it.defaultValue }
}

object AuraDoublerPresets {
    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "pop_chorus_wide",
            name = "Pop Chorus Wide",
            params = mapOf(
                AuraDoublerParams.WIDTH to 0.95f,
                AuraDoublerParams.DETUNE to 9.5f,
                AuraDoublerParams.DELAY_MS to 24f,
                AuraDoublerParams.LOW_CUT_HZ to 240f,
                AuraDoublerParams.TONE_HZ to 9500f,
                AuraDoublerParams.MIX to 0.46f
            )
        ),
        AuraPluginPreset(
            id = "subtle_vocal_polish",
            name = "Subtle Vocal Polish",
            params = mapOf(
                AuraDoublerParams.WIDTH to 0.65f,
                AuraDoublerParams.DETUNE to 5.0f,
                AuraDoublerParams.DELAY_MS to 14f,
                AuraDoublerParams.LOW_CUT_HZ to 280f,
                AuraDoublerParams.TONE_HZ to 7800f,
                AuraDoublerParams.MIX to 0.26f
            )
        ),
        AuraPluginPreset(
            id = "lofi_dream_double",
            name = "Lo-Fi Dream Double",
            params = mapOf(
                AuraDoublerParams.WIDTH to 0.88f,
                AuraDoublerParams.DETUNE to 12.5f,
                AuraDoublerParams.DELAY_MS to 32f,
                AuraDoublerParams.LOW_CUT_HZ to 340f,
                AuraDoublerParams.TONE_HZ to 4200f,
                AuraDoublerParams.MIX to 0.55f
            )
        ),
        AuraPluginPreset(
            id = "thick_hook",
            name = "Thick Hook",
            params = mapOf(
                AuraDoublerParams.WIDTH to 1.0f,
                AuraDoublerParams.DETUNE to 14.0f,
                AuraDoublerParams.DELAY_MS to 28f,
                AuraDoublerParams.LOW_CUT_HZ to 180f,
                AuraDoublerParams.TONE_HZ to 11000f,
                AuraDoublerParams.MIX to 0.58f
            )
        )
    )
}

object AuraDoublerPlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_DOUBLER,
        name = "AuraDoubler",
        shortDescription = "Стерео-даблер вокала с независимой задержкой, встречным микро-детюном и фильтром LowCut/Tone в духе Soundtoys MicroShift.",
        kind = PluginKind.EFFECT,
        category = PluginCategory.VOCAL,
        badge = "DOUBLE",
        accentColor = 0xFFA855F7L,
        parameters = AuraDoublerParams.parameterSpecs,
        quickTileParamIds = listOf(
            AuraDoublerParams.WIDTH,
            AuraDoublerParams.DETUNE,
            AuraDoublerParams.DELAY_MS,
            AuraDoublerParams.MIX
        ),
        presets = AuraDoublerPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraDoublerInstance(sampleRate)
}

/**
 * RT-safe Dual-Voice Stereo Micro-Pitch Vocal Doubler (`aura_doubler`).
 *
 * - Strictly ZERO allocations inside [processStereo].
 * - Left doubled voice: `-detune` cents + staggered delay (`0.82 * delayMs`) + slow organic LFO wander.
 * - Right doubled voice: `+detune` cents + staggered delay (`1.14 * delayMs`) + inverted LFO wander.
 * - Independent Low-Cut + High-Cut tone shaping on doubled voices so lows never muddy the mix.
 */
class AuraDoublerInstance(private val sampleRate: Float = 44100f) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_DOUBLER

    @Volatile private var width = 0.85f
    @Volatile private var detuneCents = 8.5f
    @Volatile private var delayMs = 22f
    @Volatile private var lowCutHz = 220f
    @Volatile private var toneHz = 8500f
    @Volatile private var mix = 0.42f

    // Power-of-2 ring buffer (8192 samples = ~185 ms @ 44.1 kHz)
    private val bufSize = 8192
    private val bufMask = bufSize - 1
    private val ringMono = FloatArray(bufSize)
    private var writePos = 0

    // Dual-grain micro-pitch shifter state for Left voice (-detune) and Right voice (+detune)
    private val grainLen = (sampleRate * 0.036f).coerceIn(1024f, 2200f)
    private var phaseL = 0f
    private var phaseR = 0.25f
    private var delLA = 1000f
    private var delLB = 1000f
    private var delRA = 1300f
    private var delRB = 1300f

    // Subtle organic chorus drift LFOs (0.37 Hz & 0.51 Hz)
    private var lfoPhaseL = 0f
    private var lfoPhaseR = 1.7f

    // Tone shaping filters for doubled voices only
    private val hpL = VocalBiquad()
    private val hpR = VocalBiquad()
    private val lpL = VocalBiquad()
    private val lpR = VocalBiquad()
    private var lastLowCut = -1f
    private var lastTone = -1f

    init {
        configureToneFilters(lowCutHz, toneHz)
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraDoublerParams.WIDTH -> width = value.coerceIn(0f, 1f)
            AuraDoublerParams.DETUNE -> detuneCents = value.coerceIn(0f, 15f)
            AuraDoublerParams.DELAY_MS -> delayMs = value.coerceIn(10f, 38f)
            AuraDoublerParams.LOW_CUT_HZ -> lowCutHz = value.coerceIn(80f, 800f)
            AuraDoublerParams.TONE_HZ -> toneHz = value.coerceIn(2500f, 14000f)
            AuraDoublerParams.MIX -> mix = value.coerceIn(0f, 1f)
        }
    }

    override fun reset() {
        ringMono.fill(0f)
        writePos = 0
        phaseL = 0f
        phaseR = 0.25f
        val baseL = (delayMs * 0.82f * 0.001f * sampleRate).coerceIn(200f, 3000f)
        val baseR = (delayMs * 1.14f * 0.001f * sampleRate).coerceIn(200f, 3000f)
        delLA = baseL; delLB = baseL
        delRA = baseR; delRB = baseR
        hpL.reset(); hpR.reset()
        lpL.reset(); lpR.reset()
    }

    private fun configureToneFilters(lc: Float, tn: Float) {
        if (abs(lc - lastLowCut) >= 2f) {
            lastLowCut = lc
            hpL.setHighPass(lc, 0.707f, sampleRate)
            hpR.setHighPass(lc, 0.707f, sampleRate)
        }
        if (abs(tn - lastTone) >= 15f) {
            lastTone = tn
            lpL.setLowPass(tn, 0.707f, sampleRate)
            lpR.setLowPass(tn, 0.707f, sampleRate)
        }
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        configureToneFilters(lowCutHz, toneHz)

        val ratioL = 2.0.pow((-detuneCents / 1200.0)).toFloat()
        val ratioR = 2.0.pow((detuneCents / 1200.0)).toFloat()
        val deltaL = 1f - ratioL
        val deltaR = 1f - ratioR

        val baseDelayL = (delayMs * 0.82f * 0.001f * sampleRate).coerceIn(200f, 3200f)
        val baseDelayR = (delayMs * 1.14f * 0.001f * sampleRate).coerceIn(260f, 3800f)
        val stepPhase = 1f / grainLen
        val lfoIncL = (2.0 * PI * 0.37 / sampleRate).toFloat()
        val lfoIncR = (2.0 * PI * 0.51 / sampleRate).toFloat()
        val modAmpSamples = sampleRate * 0.0011f // ±1.1 ms gentle organic micro-drift

        val wSpread = width
        val wetGain = mix * 0.85f
        val dryGain = 1f - mix * 0.32f
        val maxDelay = (bufSize - 16).toFloat()

        for (i in 0 until frames) {
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            val mono = 0.5f * (inL + inR)

            ringMono[writePos] = mono
            writePos = (writePos + 1) and bufMask

            lfoPhaseL += lfoIncL
            if (lfoPhaseL > (2.0 * PI).toFloat()) lfoPhaseL -= (2.0 * PI).toFloat()
            lfoPhaseR += lfoIncR
            if (lfoPhaseR > (2.0 * PI).toFloat()) lfoPhaseR -= (2.0 * PI).toFloat()

            val modL = sin(lfoPhaseL.toDouble()).toFloat() * modAmpSamples
            val modR = sin(lfoPhaseR.toDouble()).toFloat() * modAmpSamples

            // Left voice (-detune cents)
            val prevPL = phaseL
            phaseL += stepPhase
            if (phaseL >= 1f) phaseL -= 1f
            delLA += deltaL
            delLB += deltaL
            if (prevPL > phaseL) delLA = baseDelayL + grainLen * 0.25f
            if (prevPL < 0.5f && phaseL >= 0.5f) delLB = baseDelayL + grainLen * 0.25f
            if (delLA < 16f || delLA > maxDelay) delLA = baseDelayL + grainLen * 0.25f
            if (delLB < 16f || delLB > maxDelay) delLB = baseDelayL + grainLen * 0.25f

            val wLA = 0.5f * (1f - cos((2.0 * PI * phaseL).toDouble()).toFloat())
            val wLB = 1f - wLA
            var voiceL = readLinear((delLA + modL).coerceIn(8f, maxDelay)) * wLA +
                readLinear((delLB + modL).coerceIn(8f, maxDelay)) * wLB

            // Right voice (+detune cents)
            val prevPR = phaseR
            phaseR += stepPhase
            if (phaseR >= 1f) phaseR -= 1f
            delRA += deltaR
            delRB += deltaR
            if (prevPR > phaseR) delRA = baseDelayR + grainLen * 0.25f
            if (prevPR < 0.5f && phaseR >= 0.5f) delRB = baseDelayR + grainLen * 0.25f
            if (delRA < 16f || delRA > maxDelay) delRA = baseDelayR + grainLen * 0.25f
            if (delRB < 16f || delRB > maxDelay) delRB = baseDelayR + grainLen * 0.25f

            val wRA = 0.5f * (1f - cos((2.0 * PI * phaseR).toDouble()).toFloat())
            val wRB = 1f - wRA
            var voiceR = readLinear((delRA + modR).coerceIn(8f, maxDelay)) * wRA +
                readLinear((delRB + modR).coerceIn(8f, maxDelay)) * wRB

            // Clean LowCut + Tone LP on doubled voices
            voiceL = lpL.process(hpL.process(voiceL))
            voiceR = lpR.process(hpR.process(voiceR))

            // Stereo width pan matrix (width=0 => centered mono double, width=1 => hard L/R wide double)
            val midWet = 0.5f * (voiceL + voiceR)
            val sideWet = 0.5f * (voiceL - voiceR) * wSpread
            val wideL = midWet + sideWet
            val wideR = midWet - sideWet

            val outL = inL * dryGain + wideL * wetGain
            val outR = inR * dryGain + wideR * wetGain
            left[i] = if (outL.isFinite()) outL.coerceIn(-1.5f, 1.5f) else 0f
            right[i] = if (outR.isFinite()) outR.coerceIn(-1.5f, 1.5f) else 0f
        }
    }

    private fun readLinear(delaySamples: Float): Float {
        val pos = writePos.toFloat() - delaySamples
        val i0 = floor(pos).toInt()
        val frac = pos - i0
        val s0 = ringMono[i0 and bufMask]
        val s1 = ringMono[(i0 + 1) and bufMask]
        return s0 + (s1 - s0) * frac
    }
}

private val DoublerPurple = Color(0xFFA855F7)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraDoublerScreen(ctx: PluginUiContext) {
    val defaults = remember { AuraDoublerParams.defaultParams() }
    fun p(key: String): Float = ctx.params[key] ?: defaults[key] ?: 0f

    val width = p(AuraDoublerParams.WIDTH).coerceIn(0f, 1f)
    val detune = p(AuraDoublerParams.DETUNE).coerceIn(0f, 15f)
    val delayMs = p(AuraDoublerParams.DELAY_MS).coerceIn(10f, 38f)
    val lowCut = p(AuraDoublerParams.LOW_CUT_HZ).coerceIn(80f, 800f)
    val tone = p(AuraDoublerParams.TONE_HZ).coerceIn(2500f, 14000f)
    val mix = p(AuraDoublerParams.MIX).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("aura_doubler_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Presets Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DoublerPurple, highlighted = true)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "СТЕРЕО-ДАБЛЕР • L/R MICRO-PITCH",
                    style = MonoReadoutSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = DoublerPurple
                )
                Text(
                    text = String.format(Locale.US, "L -%.1fct / %dмс   •   R +%.1fct / %dмс", detune, (delayMs * 0.82f).roundToInt(), detune, (delayMs * 1.14f).roundToInt()),
                    style = MonoReadoutSmall.copy(fontSize = 9.sp),
                    color = StudioTextSecondary
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AuraDoublerPresets.allPresets.forEach { preset ->
                    val selected = ctx.presetId == preset.name || ctx.presetId == preset.id
                    Box(
                        modifier = Modifier
                            .liquidGlassCapsule(selected = selected, accent = DoublerPurple)
                            .appleBouncyClick { ctx.onSelectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(preset.name, color = if (selected) DoublerPurple else StudioTextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Stereo Stage Arc Visualizer (Center Dry + L/R Detuned Voices)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xCC0A0714))
                .border(1.dp, DoublerPurple.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .padding(10.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val baseY = size.height * 0.88f
                val r = minOf(size.width * 0.44f, size.height * 0.78f)

                // Semi-circle stereo stage arcs
                for (scale in listOf(0.55f, 0.82f, 1f)) {
                    drawArc(
                        color = Color.White.copy(alpha = 0.08f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - r * scale, baseY - r * scale),
                        size = androidx.compose.ui.geometry.Size(r * 2f * scale, r * 2f * scale),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Active spread cone
                val spreadHalfDeg = (18f + width * 66f).coerceIn(18f, 84f)
                drawArc(
                    brush = Brush.radialGradient(
                        listOf(DoublerPurple.copy(alpha = 0.06f), DoublerPurple.copy(alpha = 0.32f * mix + 0.08f)),
                        center = Offset(cx, baseY),
                        radius = r
                    ),
                    startAngle = 270f - spreadHalfDeg,
                    sweepAngle = spreadHalfDeg * 2f,
                    useCenter = true,
                    topLeft = Offset(cx - r, baseY - r),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f)
                )

                // Dry center vocal node
                drawCircle(color = Color.White.copy(alpha = 0.85f), radius = 6.dp.toPx(), center = Offset(cx, baseY - r * 0.78f))

                // Left & Right doubled voice nodes positioned by width + delay depth
                val leftAngleRad = ((270f - spreadHalfDeg) * PI / 180.0)
                val rightAngleRad = ((270f + spreadHalfDeg) * PI / 180.0)
                val depthFactor = (0.55f + ((delayMs - 10f) / 28f) * 0.40f).coerceIn(0.55f, 0.95f)
                val lx = cx + cos(leftAngleRad).toFloat() * r * depthFactor
                val ly = baseY + sin(leftAngleRad).toFloat() * r * depthFactor
                val rx = cx + cos(rightAngleRad).toFloat() * r * depthFactor
                val ry = baseY + sin(rightAngleRad).toFloat() * r * depthFactor

                drawLine(StudioCyan.copy(alpha = 0.45f), Offset(cx, baseY), Offset(lx, ly), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(DoublerPurple.copy(alpha = 0.55f), Offset(cx, baseY), Offset(rx, ry), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)

                val nodeRadius = (7f + (detune / 15f) * 5f).dp.toPx()
                drawCircle(StudioCyan.copy(alpha = 0.30f), radius = nodeRadius * 1.6f, center = Offset(lx, ly))
                drawCircle(StudioCyan, radius = nodeRadius * 0.7f, center = Offset(lx, ly))
                drawCircle(DoublerPurple.copy(alpha = 0.32f), radius = nodeRadius * 1.6f, center = Offset(rx, ry))
                drawCircle(DoublerPurple, radius = nodeRadius * 0.7f, center = Offset(rx, ry))
            }
        }

        // 6 Knobs Grid
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassCard(cornerRadius = 18.dp, accent = DoublerPurple)
                .padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val specs = AuraDoublerParams.parameterSpecs
            StudioRotaryKnob("ШИРИНА", specs[0].normalize(width), specs[0].formatValue(width), DoublerPurple, 76.dp) {
                ctx.onParamChange(AuraDoublerParams.WIDTH, specs[0].denormalize(it))
            }
            StudioRotaryKnob("ДЕТЮН", specs[1].normalize(detune), specs[1].formatValue(detune), StudioCyan, 76.dp) {
                ctx.onParamChange(AuraDoublerParams.DETUNE, specs[1].denormalize(it))
            }
            StudioRotaryKnob("ЗАДЕРЖКА", specs[2].normalize(delayMs), specs[2].formatValue(delayMs), DoublerPurple, 76.dp) {
                ctx.onParamChange(AuraDoublerParams.DELAY_MS, specs[2].denormalize(it))
            }
            StudioRotaryKnob("MIX", specs[5].normalize(mix), specs[5].formatValue(mix), StudioTextPrimary, 76.dp) {
                ctx.onParamChange(AuraDoublerParams.MIX, specs[5].denormalize(it))
            }
            StudioRotaryKnob("LOW CUT", specs[3].normalize(lowCut), specs[3].formatValue(lowCut), StudioTextSecondary, 64.dp) {
                ctx.onParamChange(AuraDoublerParams.LOW_CUT_HZ, specs[3].denormalize(it))
            }
            StudioRotaryKnob("ТОН ВЧ", specs[4].normalize(tone), specs[4].formatValue(tone), StudioTextSecondary, 64.dp) {
                ctx.onParamChange(AuraDoublerParams.TONE_HZ, specs[4].denormalize(it))
            }
        }
    }
}
