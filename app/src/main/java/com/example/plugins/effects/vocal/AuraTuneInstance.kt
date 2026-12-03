package com.example.plugins.effects.vocal

import com.example.audio.ScaleCatalog
import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object AuraTuneParams {
    const val RETUNE_SPEED = "retune_speed"
    const val CORRECTION = "correction"
    const val HUMANIZE = "humanize"
    const val TRANSPOSE = "transpose"
    const val FORMANT = "formant"
    const val MIX = "mix"
    const val SCALE_ROOT = "scale_root"
    const val SCALE_INDEX = "scale_index"
    const val SYNC_PROJECT_SCALE = "sync_project_scale"

    val parameterSpecs: List<PluginParamSpec> = listOf(
        PluginParamSpec(
            id = RETUNE_SPEED,
            name = "Retune",
            min = 0f,
            max = 150f,
            defaultValue = 35f,
            unit = "мс",
            formatter = { v -> if (v < 2f) "0 мс (Hard)" else "${v.roundToInt()} мс" }
        ),
        PluginParamSpec(
            id = CORRECTION,
            name = "Коррекция",
            min = 0f,
            max = 1f,
            defaultValue = 0.85f,
            unit = "%"
        ),
        PluginParamSpec(
            id = HUMANIZE,
            name = "Humanize",
            min = 0f,
            max = 1f,
            defaultValue = 0.30f,
            unit = "%"
        ),
        PluginParamSpec(
            id = TRANSPOSE,
            name = "Транспоз.",
            min = -12f,
            max = 12f,
            defaultValue = 0f,
            unit = "пт",
            formatter = { v ->
                val i = v.roundToInt()
                if (i > 0) "+$i пт" else "$i пт"
            }
        ),
        PluginParamSpec(
            id = FORMANT,
            name = "Форманта",
            min = -1f,
            max = 1f,
            defaultValue = 0f,
            unit = "%",
            formatter = { v ->
                val pct = (v * 100f).roundToInt()
                if (pct > 0) "+$pct%" else "$pct%"
            }
        ),
        PluginParamSpec(
            id = MIX,
            name = "Mix",
            min = 0f,
            max = 1f,
            defaultValue = 1f,
            unit = "%"
        ),
        PluginParamSpec(
            id = SCALE_ROOT,
            name = "Тоника",
            min = 0f,
            max = 11f,
            defaultValue = 0f,
            valueLabels = ScaleCatalog.NOTE_NAMES.toList()
        ),
        PluginParamSpec(
            id = SCALE_INDEX,
            name = "Лад",
            min = 0f,
            max = (VocalScaleSnapper.ALL_SCALE_OPTIONS.size - 1).toFloat(),
            defaultValue = 1f,
            valueLabels = VocalScaleSnapper.ALL_SCALE_OPTIONS.map { it.shortLabel }
        ),
        PluginParamSpec(
            id = SYNC_PROJECT_SCALE,
            name = "Синхр. лада",
            min = 0f,
            max = 1f,
            defaultValue = 1f,
            valueLabels = listOf("Ручной", "Проект")
        )
    )

    fun defaultParams(): Map<String, Float> = parameterSpecs.associate { it.id to it.defaultValue }
}

object AuraTunePresets {
    val allPresets: List<AuraPluginPreset> = listOf(
        AuraPluginPreset(
            id = "natural_vocal",
            name = "Natural Vocal",
            params = mapOf(
                AuraTuneParams.RETUNE_SPEED to 92f,
                AuraTuneParams.CORRECTION to 0.72f,
                AuraTuneParams.HUMANIZE to 0.68f,
                AuraTuneParams.TRANSPOSE to 0f,
                AuraTuneParams.FORMANT to 0f,
                AuraTuneParams.MIX to 1f
            )
        ),
        AuraPluginPreset(
            id = "pop_studio",
            name = "Pop Studio",
            params = mapOf(
                AuraTuneParams.RETUNE_SPEED to 28f,
                AuraTuneParams.CORRECTION to 0.90f,
                AuraTuneParams.HUMANIZE to 0.35f,
                AuraTuneParams.TRANSPOSE to 0f,
                AuraTuneParams.FORMANT to 0.08f,
                AuraTuneParams.MIX to 1f
            )
        ),
        AuraPluginPreset(
            id = "hard_rap_autotune",
            name = "Hard Rap Auto-Tune",
            params = mapOf(
                AuraTuneParams.RETUNE_SPEED to 0f,
                AuraTuneParams.CORRECTION to 1.0f,
                AuraTuneParams.HUMANIZE to 0.0f,
                AuraTuneParams.TRANSPOSE to 0f,
                AuraTuneParams.FORMANT to 0.05f,
                AuraTuneParams.MIX to 1f
            )
        ),
        AuraPluginPreset(
            id = "deep_formant",
            name = "Deep Formant",
            params = mapOf(
                AuraTuneParams.RETUNE_SPEED to 18f,
                AuraTuneParams.CORRECTION to 0.95f,
                AuraTuneParams.HUMANIZE to 0.18f,
                AuraTuneParams.TRANSPOSE to -3f,
                AuraTuneParams.FORMANT to -0.58f,
                AuraTuneParams.MIX to 1f
            )
        )
    )
}

object AuraTunePlugin : AuraEffectPlugin {
    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_TUNE,
        name = "AuraTune",
        shortDescription = "2-в-1: Live Auto-Tune (YIN + защита согласных) и Редактор нот вокала (Лайт-Melodyne).",
        kind = PluginKind.EFFECT,
        category = PluginCategory.VOCAL,
        badge = "PITCH",
        accentColor = 0xFFEC4899L,
        parameters = AuraTuneParams.parameterSpecs,
        quickTileParamIds = listOf(
            AuraTuneParams.RETUNE_SPEED,
            AuraTuneParams.CORRECTION,
            AuraTuneParams.HUMANIZE,
            AuraTuneParams.MIX
        ),
        presets = AuraTunePresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance = AuraTuneInstance(sampleRate)
}

/**
 * RT-Safe Live Auto-Tune DSP Engine (`aura_tune`).
 *
 * - Strictly ZERO heap allocations inside [processStereo].
 * - YIN fundamental pitch tracker running every 256 samples over a 2048-sample ring buffer
 *   with a dedicated analysis-only 75..1100 Hz band-pass pre-filter.
 * - Consonant / sibilance protection: unvoiced / high-HF frames smoothly bypass pitch shifting
 *   so diction ("S / Sh / F / T" and breaths) stays crystal clear.
 * - Phase-locked dual-grain Hann-windowed overlap-add pitch shifter with cubic Hermite interpolation
 *   plus 3-band vocal formant color shifter.
 */
class AuraTuneInstance(private val sampleRate: Float = 44100f) : AuraEffectInstance {
    override val pluginId: String = AuraPluginIds.AURA_TUNE

    // Parameters
    @Volatile private var retuneSpeedMs = 35f
    @Volatile private var correction = 0.85f
    @Volatile private var humanize = 0.30f
    @Volatile private var transposeSemi = 0f
    @Volatile private var formantShift = 0f
    @Volatile private var mix = 1f
    @Volatile private var manualRoot = 0
    @Volatile private var manualScaleIdx = 1
    @Volatile private var syncProjectScale = true

    // Cached scale mask (12 pitch classes) — updated only when scale/root changes
    private val scaleMask = BooleanArray(12) { true }
    private var cachedRoot = -1
    private var cachedScaleId = ""

    // Power-of-2 ring buffers (4096 samples = ~93 ms @ 44.1 kHz)
    private val ringSize = 4096
    private val ringMask = ringSize - 1
    private val ringL = FloatArray(ringSize)
    private val ringR = FloatArray(ringSize)
    private val analysisRawRing = FloatArray(ringSize)
    private val analysisBpRing = FloatArray(ringSize)
    private var writePos = 0

    // Analysis-only 55..1550 Hz pre-filter
    private val preHp = VocalBiquad().apply { setHighPass(55f, 0.707f, sampleRate) }
    private val preLp = VocalBiquad().apply { setLowPass(1550f, 0.707f, sampleRate) }
    private val yin = YinPitchDetector(
        sampleRate = sampleRate,
        windowSize = 1024,
        minFreqHz = 55f,
        maxFreqHz = 1500f,
        yinThreshold = 0.20f
    )
    private var samplesSinceAnalysis = 0
    private val analysisHop = 256

    // Pitch smoothing & Humanize tracker
    private var targetRatio = 1f
    private var currentRatio = 1f
    private var wetBlendEnv = 0f // 1 = pitch shift active, 0 = consonant protection bypass
    private var lastTargetNote = -1
    private var noteHoldSamples = 0
    private var lastDetectedMidi = 69f
    private var lastTargetMidi = 69f
    private var lastCentsError = 0f

    // Dual-tap phase-locked Hann delay-line pitch shifter (DAFX / Eventide / PSOLA)
    // Phasor advances at exact rate (1 - currentRatio) / delaySpanSamples so instantaneous
    // read speed = 1 - d(delay)/dt = currentRatio with zero clicks at win == 0 wrap!
    private var shifterPhase = 0f // [0, 1)
    private var delaySpanSamples = (sampleRate * 0.024f).coerceIn(512f, 1600f)
    private var targetDelaySpanSamples = delaySpanSamples
    private val minBaseDelay = 16f

    // Formant 3-band spectral tilt / resonance shaping (L/R stereo biquads)
    private val formantLowL = VocalBiquad()
    private val formantLowR = VocalBiquad()
    private val formantMidL = VocalBiquad()
    private val formantMidR = VocalBiquad()
    private val formantHighL = VocalBiquad()
    private val formantHighR = VocalBiquad()
    private var lastFormantConfigured = -999f

    init {
        refreshScaleMaskIfNeeded()
        updateFormantFilters(0f)
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraTuneParams.RETUNE_SPEED -> retuneSpeedMs = value.coerceIn(0f, 150f)
            AuraTuneParams.CORRECTION -> correction = value.coerceIn(0f, 1f)
            AuraTuneParams.HUMANIZE -> humanize = value.coerceIn(0f, 1f)
            AuraTuneParams.TRANSPOSE -> transposeSemi = value.coerceIn(-12f, 12f)
            AuraTuneParams.FORMANT -> formantShift = value.coerceIn(-1f, 1f)
            AuraTuneParams.MIX -> mix = value.coerceIn(0f, 1f)
            AuraTuneParams.SCALE_ROOT -> manualRoot = value.roundToInt().coerceIn(0, 11)
            AuraTuneParams.SCALE_INDEX -> manualScaleIdx = value.roundToInt().coerceIn(0, VocalScaleSnapper.ALL_SCALE_OPTIONS.lastIndex)
            AuraTuneParams.SYNC_PROJECT_SCALE -> syncProjectScale = value >= 0.5f
        }
    }

    override fun reset() {
        ringL.fill(0f)
        ringR.fill(0f)
        analysisRawRing.fill(0f)
        analysisBpRing.fill(0f)
        writePos = 0
        samplesSinceAnalysis = 0
        targetRatio = 1f
        currentRatio = 1f
        wetBlendEnv = 0f
        lastTargetNote = -1
        noteHoldSamples = 0
        shifterPhase = 0f
        delaySpanSamples = (sampleRate * 0.024f).coerceIn(512f, 1600f)
        targetDelaySpanSamples = delaySpanSamples
        preHp.reset()
        preLp.reset()
        yin.reset()
        formantLowL.reset(); formantLowR.reset()
        formantMidL.reset(); formantMidR.reset()
        formantHighL.reset(); formantHighR.reset()
    }

    private fun refreshScaleMaskIfNeeded() {
        val root: Int
        val scaleId: String
        if (syncProjectScale) {
            root = AuraTuneProjectScaleBus.currentRoot()
            scaleId = AuraTuneProjectScaleBus.currentScaleId()
        } else {
            root = manualRoot
            scaleId = VocalScaleSnapper.scaleForIndex(manualScaleIdx).id
        }
        if (root != cachedRoot || scaleId != cachedScaleId) {
            cachedRoot = root
            cachedScaleId = scaleId
            val def = ScaleCatalog.findById(scaleId)
            VocalScaleSnapper.fillScaleMask(root, def, scaleMask)
        }
    }

    private fun updateFormantFilters(shift: Float) {
        if (abs(shift - lastFormantConfigured) < 0.004f) return
        lastFormantConfigured = shift
        // Positive formant => brighter, lighter vocal tract (cut low chest, boost 1.8..3.4 kHz formants)
        // Negative formant => deeper, larger vocal tract (boost 280..500 Hz chest, soften upper formants)
        val lowGain = (-shift * 6.5f).coerceIn(-8f, 8f)
        val midFreq = (1350f * 2.0.pow((shift * 0.45).toDouble()).toFloat()).coerceIn(750f, 2400f)
        val midGain = (shift * 4.5f).coerceIn(-6f, 6f)
        val highGain = (shift * 5.5f).coerceIn(-7f, 7f)

        formantLowL.setPeaking(340f, 0.9f, lowGain, sampleRate)
        formantLowR.setPeaking(340f, 0.9f, lowGain, sampleRate)
        formantMidL.setPeaking(midFreq, 1.4f, midGain, sampleRate)
        formantMidR.setPeaking(midFreq, 1.4f, midGain, sampleRate)
        formantHighL.setPeaking(3100f, 1.1f, highGain, sampleRate)
        formantHighR.setPeaking(3100f, 1.1f, highGain, sampleRate)
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        refreshScaleMaskIfNeeded()
        updateFormantFilters(formantShift)

        val transposeRatio = 2.0.pow((transposeSemi / 12.0)).toFloat().coerceIn(0.5f, 2.0f)
        val hasManualTranspose = abs(transposeSemi) > 0.05f
        val applyFormant = abs(formantShift) > 0.02f
        val wetMix = mix
        val dryMix = 1f - wetMix

        // Smooth voicing/consonant crossfade (~5 ms) to eliminate clicks on consonant boundaries
        val voiceAttackCoeff = 1f - exp((-1.0 / (0.004 * sampleRate)).toDouble()).toFloat()
        val voiceReleaseCoeff = 1f - exp((-1.0 / (0.007 * sampleRate)).toDouble()).toFloat()

        var blockPeak = 0f

        for (i in 0 until frames) {
            val inL = if (left[i].isFinite()) left[i] else 0f
            val inR = if (right[i].isFinite()) right[i] else 0f
            val mono = 0.5f * (inL + inR)
            val absM = abs(mono)
            if (absM > blockPeak) blockPeak = absM

            // Write dry stereo + pre-filtered mono into ring buffers
            ringL[writePos] = inL
            ringR[writePos] = inR
            analysisRawRing[writePos] = mono
            analysisBpRing[writePos] = preLp.process(preHp.process(mono))
            writePos = (writePos + 1) and ringMask

            // Periodic YIN analysis every 256 samples (~5.8 ms)
            samplesSinceAnalysis++
            if (samplesSinceAnalysis >= analysisHop) {
                samplesSinceAnalysis = 0
                runPitchAnalysis(transposeRatio, hasManualTranspose)
            }

            // Compute effective retune smoothing time (with Humanize relaxing retune on sustained notes)
            val sustainedFactor = if (noteHoldSamples > (sampleRate * 0.11f).toInt()) {
                ((noteHoldSamples - sampleRate * 0.11f) / (sampleRate * 0.25f)).coerceIn(0f, 1f)
            } else 0f
            val effectiveSpeedMs = retuneSpeedMs + humanize * sustainedFactor * 110f
            val ratioSmoothCoeff = if (effectiveSpeedMs <= 1.2f) {
                0.35f // Instant hard auto-tune snap
            } else {
                (1f - exp((-1.0 / ((effectiveSpeedMs * 0.001f) * sampleRate)).toDouble()).toFloat())
                    .coerceIn(0.0004f, 0.35f)
            }

            // Smooth pitch ratio toward target
            currentRatio += (targetRatio - currentRatio) * ratioSmoothCoeff
            if (!currentRatio.isFinite()) currentRatio = 1f
            currentRatio = currentRatio.coerceIn(0.5f, 2.0f)

            // Activate pitch shifter whenever voiced correction OR manual transpose is requested
            val wantPitchShift = if ((yin.isVoiced && correction > 0.005f) || hasManualTranspose) 1f else 0f
            val envCoeff = if (wantPitchShift > wetBlendEnv) voiceAttackCoeff else voiceReleaseCoeff
            wetBlendEnv += (wantPitchShift - wetBlendEnv) * envCoeff

            // Smoothly adopt pitch-locked delay span when no steep wrap is occurring
            delaySpanSamples += (targetDelaySpanSamples - delaySpanSamples) * 0.0015f
            val span = delaySpanSamples.coerceIn(256f, 2400f)

            // Advance dual-tap phasor at exact rate (1 - currentRatio) / span:
            //   currentRatio > 1 (shift UP)   => phase decreases => delay shrinks at (1 - R) samples/sample
            //   currentRatio < 1 (shift DOWN) => phase increases => delay grows   at (1 - R) samples/sample
            // Instantaneous playback speed = 1 - d(delay)/dt = currentRatio identically!
            shifterPhase += (1f - currentRatio) / span
            if (shifterPhase >= 1f) shifterPhase -= 1f
            else if (shifterPhase < 0f) shifterPhase += 1f

            val phaseA = shifterPhase
            val phaseB = if (phaseA >= 0.5f) phaseA - 0.5f else phaseA + 0.5f

            val delayA = minBaseDelay + phaseA * span
            val delayB = minBaseDelay + phaseB * span

            // Complementary raised-cosine Hann weights:
            //   winA(0) = winA(1) = 0 (silent at Tap A wrap)
            //   winB(0) = winB(1) = 0 (silent at Tap B wrap)
            //   winA + winB == 1.0 identically (zero amplitude ripple!)
            val winA = 0.5f * (1f - cos((2.0 * PI * phaseA).toDouble()).toFloat())
            val winB = 1f - winA

            val shiftL = readHermite(ringL, delayA) * winA + readHermite(ringL, delayB) * winB
            val shiftR = readHermite(ringR, delayA) * winA + readHermite(ringR, delayB) * winB

            // Blend shifted signal with pristine dry consonant signal
            var procL = inL * (1f - wetBlendEnv) + shiftL * wetBlendEnv
            var procR = inR * (1f - wetBlendEnv) + shiftR * wetBlendEnv

            // Optional formant spectral tilt/resonance shaping
            if (applyFormant) {
                val fL = formantHighL.process(formantMidL.process(formantLowL.process(procL)))
                val fR = formantHighR.process(formantMidR.process(formantLowR.process(procR)))
                val fBlend = if (hasManualTranspose) 1f else (0.55f + 0.45f * wetBlendEnv)
                procL = procL * (1f - fBlend) + fL * fBlend
                procR = procR * (1f - fBlend) + fR * fBlend
            }

            val outL = inL * dryMix + procL * wetMix
            val outR = inR * dryMix + procR * wetMix
            left[i] = if (outL.isFinite()) outL.coerceIn(-1.5f, 1.5f) else 0f
            right[i] = if (outR.isFinite()) outR.coerceIn(-1.5f, 1.5f) else 0f
        }

        AuraTuneMeterBus.inputLevel = blockPeak.coerceIn(0f, 1.5f)
    }

    private fun runPitchAnalysis(transposeRatio: Float, hasManualTranspose: Boolean) {
        yin.analyzeFromRing(analysisRawRing, analysisBpRing, writePos, ringMask)

        if (yin.isVoiced && yin.detectedHz > 55f) {
            val midiFloat = VocalScaleSnapper.hzToMidiFloat(yin.detectedHz)
            val snappedMidi = VocalScaleSnapper.snapMidiFloatToMask(midiFloat, scaleMask)
            val snappedInt = snappedMidi.roundToInt()

            if (snappedInt == lastTargetNote) {
                noteHoldSamples += analysisHop
            } else {
                lastTargetNote = snappedInt
                noteHoldSamples = 0
            }

            val rawErrSemis = snappedMidi - midiFloat
            val centsErr = -rawErrSemis * 100f // negative = flat, positive = sharp
            // Humanize reduces hard pull on tiny vibrato excursions during sustained notes
            val vibratoPass = if (humanize > 0.01f && noteHoldSamples > (sampleRate * 0.10f).toInt() && abs(rawErrSemis) < 0.45f) {
                1f - humanize * 0.65f
            } else 1f

            val appliedSemis = rawErrSemis * correction * vibratoPass
            val totalRatio = (2.0.pow((appliedSemis / 12.0)).toFloat() * transposeRatio).coerceIn(0.5f, 2.0f)
            targetRatio = totalRatio

            // Lock delaySpan to an EVEN integer multiple of the detected pitch period (2*m*P):
            // then Tap A and Tap B are separated by 0.5*span = m*P (exact whole periods => 100% in phase!)
            val periodSamples = (sampleRate / yin.detectedHz).coerceIn(30f, 750f)
            val halfMult = max(1, (sampleRate * 0.014f / periodSamples).roundToInt())
            targetDelaySpanSamples = (periodSamples * (halfMult * 2)).coerceIn(360f, 2200f)

            lastDetectedMidi = midiFloat
            lastTargetMidi = snappedMidi + transposeSemi
            lastCentsError = centsErr

            AuraTuneMeterBus.inputHz = yin.detectedHz
            AuraTuneMeterBus.inputMidiFloat = midiFloat
            AuraTuneMeterBus.targetMidiFloat = snappedMidi + transposeSemi
            AuraTuneMeterBus.centsError = centsErr
            AuraTuneMeterBus.appliedCents = appliedSemis * 100f
            AuraTuneMeterBus.voicingConfidence = yin.voicingConfidence
            AuraTuneMeterBus.isVoiced = true
            AuraTuneMeterBus.isConsonantBypass = false
            AuraTuneMeterBus.pushHistory(centsErr, centsErr + appliedSemis * 100f)
        } else {
            // Unvoiced or consonant: preserve manual transpose if active, else return cleanly toward 1.0
            targetRatio = if (hasManualTranspose) transposeRatio else 1f
            noteHoldSamples = 0
            AuraTuneMeterBus.voicingConfidence = yin.voicingConfidence
            AuraTuneMeterBus.isVoiced = false
            AuraTuneMeterBus.isConsonantBypass = yin.isConsonant
            AuraTuneMeterBus.pushHistory(0f, 0f)
        }
    }

    private fun readHermite(buf: FloatArray, delaySamples: Float): Float {
        val readPos = writePos.toFloat() - delaySamples
        val i0 = kotlin.math.floor(readPos).toInt()
        val frac = readPos - i0
        val y0 = buf[(i0 - 1) and ringMask]
        val y1 = buf[i0 and ringMask]
        val y2 = buf[(i0 + 1) and ringMask]
        val y3 = buf[(i0 + 2) and ringMask]
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        return ((c3 * frac + c2) * frac + c1) * frac + c0
    }
}
