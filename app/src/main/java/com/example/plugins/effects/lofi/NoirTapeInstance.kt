package com.example.plugins.effects.lofi

import com.example.plugins.AuraEffectInstance
import com.example.plugins.AuraEffectPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind

/**
 * Lock-free live activity meter bus for the 6 RC-20-style vertical module cards in [NoirTapeScreen].
 */
object NoirTapeMeterBus {
    private val levels = FloatArray(6)

    fun publish(m0: Float, m1: Float, m2: Float, m3: Float, m4: Float, m5: Float) {
        levels[0] = levels[0] * 0.72f + m0.coerceIn(0f, 1f) * 0.28f
        levels[1] = levels[1] * 0.72f + m1.coerceIn(0f, 1f) * 0.28f
        levels[2] = levels[2] * 0.72f + m2.coerceIn(0f, 1f) * 0.28f
        levels[3] = levels[3] * 0.72f + m3.coerceIn(0f, 1f) * 0.28f
        levels[4] = levels[4] * 0.72f + m4.coerceIn(0f, 1f) * 0.28f
        levels[5] = levels[5] * 0.72f + m5.coerceIn(0f, 1f) * 0.28f
    }

    fun readInto(dst: FloatArray) {
        val n = minOf(dst.size, 6)
        for (i in 0 until n) dst[i] = levels[i]
    }
}

/**
 * Flagship 6-Module Vintage / Lo-Fi / Noir Processor Plugin (`aura_noir_tape`)
 * inspired by XLN Audio RC-20 Retro Color.
 */
object NoirTapePlugin : AuraEffectPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_NOIR_TAPE,
        name = "NoirTape",
        shortDescription = "6-модульный винтажный / Lo-Fi / Нуар процессор (Noise, Wobble, Distort, Digital, Space, Magnetic + Magnitude)",
        kind = PluginKind.EFFECT,
        category = PluginCategory.SATURATION_LOFI,
        badge = "RETRO",
        accentColor = 0xFFF97316L,
        parameters = NoirTapeParams.allSpecs,
        quickTileParamIds = listOf(
            NoirTapeParams.MAGNITUDE,
            NoirTapeParams.WOBBLE_AMT,
            NoirTapeParams.NOISE_AMT,
            NoirTapeParams.DISTORT_AMT
        ),
        presets = NoirTapePresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraEffectInstance =
        NoirTapeInstance(sampleRate)
}

/**
 * RT-safe 6-module vintage processor with strictly ZERO allocations inside [processStereo].
 */
class NoirTapeInstance(private val sampleRate: Float) : AuraEffectInstance {

    override val pluginId: String = AuraPluginIds.AURA_NOIR_TAPE

    // Pre-allocated 6 DSP engines + scratch stereo pair
    private val noiseMod = NoirNoiseModule(sampleRate)
    private val wobbleMod = NoirWobbleModule(sampleRate)
    private val distortDigitalMod = NoirDistortAndDigitalModule(sampleRate)
    private val spaceMod = NoirSpaceModule(sampleRate)
    private val magneticToneMod = NoirMagneticAndToneModule(sampleRate)
    private val pair = FloatArray(2)
    private val noisePair = FloatArray(2)

    // Volatile parameter cache
    @Volatile private var pMagnitude = 0.78f
    @Volatile private var pToneLowCut = NoirTapeParams.hzToLowCutNorm(65f)
    @Volatile private var pToneHighCut = NoirTapeParams.hzToHighCutNorm(11500f)
    @Volatile private var pOutputGain = 1.0f

    @Volatile private var pNoiseOn = true
    @Volatile private var pNoiseAmt = 0.28f
    @Volatile private var pNoiseType = NoirNoiseType.VINYL_CRACKLE
    @Volatile private var pNoiseFollow = true

    @Volatile private var pWobbleOn = true
    @Volatile private var pWobbleAmt = 0.34f
    @Volatile private var pWobbleFlutter = 0.35f
    @Volatile private var pWobbleStereo = true

    @Volatile private var pDistortOn = true
    @Volatile private var pDistortAmt = 0.26f
    @Volatile private var pDistortType = NoirDistortType.TAPE

    @Volatile private var pDigitalOn = false
    @Volatile private var pDigitalAmt = 0.25f
    @Volatile private var pDigitalSmooth = 0.65f

    @Volatile private var pSpaceOn = true
    @Volatile private var pSpaceAmt = 0.22f
    @Volatile private var pSpaceStereo = true

    @Volatile private var pMagneticOn = true
    @Volatile private var pMagneticAmt = 0.24f
    @Volatile private var pMagneticWear = 0.35f

    private var smoothMag = pMagnitude

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            NoirTapeParams.MAGNITUDE -> pMagnitude = value.coerceIn(0f, 1f)
            NoirTapeParams.TONE_LOW_CUT -> pToneLowCut = value.coerceIn(0f, 1f)
            NoirTapeParams.TONE_HIGH_CUT -> pToneHighCut = value.coerceIn(0f, 1f)
            NoirTapeParams.OUTPUT_GAIN -> pOutputGain = value.coerceIn(0f, 1.5f)

            NoirTapeParams.NOISE_ON -> pNoiseOn = value >= 0.5f
            NoirTapeParams.NOISE_AMT -> pNoiseAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.NOISE_TYPE -> pNoiseType = NoirNoiseType.fromParam(value)
            NoirTapeParams.NOISE_FOLLOW -> pNoiseFollow = value >= 0.5f

            NoirTapeParams.WOBBLE_ON -> pWobbleOn = value >= 0.5f
            NoirTapeParams.WOBBLE_AMT -> pWobbleAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.WOBBLE_FLUTTER -> pWobbleFlutter = value.coerceIn(0f, 1f)
            NoirTapeParams.WOBBLE_STEREO -> pWobbleStereo = value >= 0.5f

            NoirTapeParams.DISTORT_ON -> pDistortOn = value >= 0.5f
            NoirTapeParams.DISTORT_AMT -> pDistortAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.DISTORT_TYPE -> pDistortType = NoirDistortType.fromParam(value)

            NoirTapeParams.DIGITAL_ON -> pDigitalOn = value >= 0.5f
            NoirTapeParams.DIGITAL_AMT -> pDigitalAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.DIGITAL_SMOOTH -> pDigitalSmooth = value.coerceIn(0f, 1f)

            NoirTapeParams.SPACE_ON -> pSpaceOn = value >= 0.5f
            NoirTapeParams.SPACE_AMT -> pSpaceAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.SPACE_STEREO -> pSpaceStereo = value >= 0.5f

            NoirTapeParams.MAGNETIC_ON -> pMagneticOn = value >= 0.5f
            NoirTapeParams.MAGNETIC_AMT -> pMagneticAmt = value.coerceIn(0f, 1f)
            NoirTapeParams.MAGNETIC_WEAR -> pMagneticWear = value.coerceIn(0f, 1f)

            // Legacy fallback mapping
            "param1" -> pMagnitude = value.coerceIn(0f, 1f)
            "param2" -> pWobbleAmt = value.coerceIn(0f, 1f)
            "param3" -> pDistortAmt = value.coerceIn(0f, 1f)
        }
    }

    override fun reset() {
        noiseMod.reset()
        wobbleMod.reset()
        distortDigitalMod.reset()
        spaceMod.reset()
        magneticToneMod.reset()
    }

    override fun processStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        val n = minOf(frames, left.size, right.size)

        val targetMag = pMagnitude
        val lowCutHz = NoirTapeParams.lowCutNormToHz(pToneLowCut)
        val highCutHz = NoirTapeParams.highCutNormToHz(pToneHighCut)
        val outGain = pOutputGain

        val noiseOn = pNoiseOn; val noiseAmt = pNoiseAmt; val noiseType = pNoiseType; val noiseFollow = pNoiseFollow
        val wobbleOn = pWobbleOn; val wobbleAmt = pWobbleAmt; val wobbleFlut = pWobbleFlutter; val wobbleStereo = pWobbleStereo
        val distortOn = pDistortOn; val distortAmt = pDistortAmt; val distortType = pDistortType
        val digitalOn = pDigitalOn; val digitalAmt = pDigitalAmt; val digitalSmooth = pDigitalSmooth
        val spaceOn = pSpaceOn; val spaceAmt = pSpaceAmt; val spaceStereo = pSpaceStereo
        val magOn = pMagneticOn; val magAmt = pMagneticAmt; val magWear = pMagneticWear

        var pk0 = 0f; var pk1 = 0f; var pk2 = 0f; var pk3 = 0f; var pk4 = 0f; var pk5 = 0f

        for (i in 0 until n) {
            var sL = if (left[i].isFinite()) left[i].coerceIn(-4f, 4f) else 0f
            var sR = if (right[i].isFinite()) right[i].coerceIn(-4f, 4f) else 0f

            // Smooth Magnitude macro slider (instant clean zero when already at 0)
            if (targetMag <= 0.0005f && smoothMag <= 0.0005f) {
                smoothMag = 0f
            } else {
                smoothMag += (targetMag - smoothMag) * 0.006f
            }
            val mag = smoothMag

            // Exact clean pass-through when Magnitude == 0
            if (mag <= 0.0005f) {
                val outL = sL * outGain
                val outR = sR * outGain
                left[i] = if (outL.isFinite()) outL.coerceIn(-2.5f, 2.5f) else 0f
                right[i] = if (outR.isFinite()) outR.coerceIn(-2.5f, 2.5f) else 0f
                continue
            }

            // 1. WOBBLE (Analog Wow & Flutter delay line)
            val effWobble = if (wobbleOn) wobbleAmt * mag else 0f
            val a1 = wobbleMod.processSample(sL, sR, effWobble, wobbleFlut, wobbleStereo, pair)
            sL = pair[0]; sR = pair[1]
            if (a1 > pk1) pk1 = a1

            // 2. DISTORT (Tube / Tape / Crunch)
            val effDistort = if (distortOn) distortAmt * mag else 0f
            val a2 = distortDigitalMod.processDistort(sL, sR, effDistort, distortType, pair)
            sL = pair[0]; sR = pair[1]
            if (a2 > pk2) pk2 = a2

            // 3. DIGITAL (Bit/SR crusher + Smooth LP)
            val effDigital = if (digitalOn) digitalAmt * mag else 0f
            val a3 = distortDigitalMod.processDigital(sL, sR, effDigital, digitalSmooth, pair)
            sL = pair[0]; sR = pair[1]
            if (a3 > pk3) pk3 = a3

            // 4. NOISE (Procedural Vinyl / Rain / Tape Hiss + Follow envelope)
            val effNoise = if (noiseOn) noiseAmt * mag else 0f
            val a0 = noiseMod.nextStereo(sL, sR, noiseType, effNoise, noiseFollow, noisePair)
            sL += noisePair[0]; sR += noisePair[1]
            if (a0 > pk0) pk0 = (a0 * 4f).coerceIn(0f, 1f)

            // 5. SPACE (Compact Vintage Spring / Room Reverb)
            val effSpace = if (spaceOn) spaceAmt * mag else 0f
            val a4 = spaceMod.processSample(sL, sR, effSpace, spaceStereo, pair)
            sL = pair[0]; sR = pair[1]
            if (a4 > pk4) pk4 = a4

            // 6. MAGNETIC (Tape Wear / Soft Dropouts) + Master Tone (LowCut / HighCut)
            val effMag = if (magOn) magAmt * mag else 0f
            val a5 = magneticToneMod.processMagnetic(sL, sR, effMag, magWear, pair)
            sL = pair[0]; sR = pair[1]
            if (a5 > pk5) pk5 = (a5 * 2.5f).coerceIn(0f, 1f)

            magneticToneMod.processMasterTone(sL, sR, lowCutHz, highCutHz, mag, pair)
            val finalL = noirFastTanh(pair[0] * outGain)
            val finalR = noirFastTanh(pair[1] * outGain)

            left[i] = if (finalL.isFinite()) finalL else 0f
            right[i] = if (finalR.isFinite()) finalR else 0f
        }

        NoirTapeMeterBus.publish(pk0, pk1, pk2, pk3, pk4, pk5)
    }
}
