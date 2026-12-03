package com.example.plugins.sampler

import com.example.audio.FastDspMath
import kotlin.math.abs

/**
 * Zero-allocation, pre-allocated voice state and pure DSP primitives for the Universal Sampler Core.
 *
 * Every field is a flat primitive or reference to an immutable [SamplerRegion]/[SamplerGroup].
 * ZERO heap allocations occur during `reset`, `trigger`, `release`, `choke`, or `renderBlock`.
 */
internal class UniversalSamplerVoice {

    companion object {
        const val ENV_IDLE = 0
        const val ENV_DELAY = 1
        const val ENV_ATTACK = 2
        const val ENV_HOLD = 3
        const val ENV_DECAY = 4
        const val ENV_SUSTAIN = 5
        const val ENV_RELEASE = 6
        const val ENV_CHOKE = 7

        private const val INV_SHORT_MAX = 1.0f / 32768.0f
    }

    // --- Voice Identity & Lifecycle ---
    var active: Boolean = false
    var noteId: Long = 0L
    var ageCounter: Long = 0L
    var pitch: Int = 60
    var velocity01: Float = 1f
    var velocity127: Int = 100
    var sustainedByPedal: Boolean = false
    var isReleaseTriggerVoice: Boolean = false
    var region: SamplerRegion? = null
    var group: SamplerGroup? = null

    // --- Sample Playback State ---
    var position: Double = 0.0
    var baseRate: Double = 1.0
    var isReverse: Boolean = false
    var hasReleasedLoop: Boolean = false
    var startBound: Int = 0
    var endBound: Int = 0
    var loopStartBound: Int = 0
    var loopEndBound: Int = 0
    var loopXfadeLen: Int = 0

    // --- MPE & Pitch Randomization ---
    var mpeBendTarget: Float = 0f
    var mpeBendSmooth: Float = 0f

    // --- Static Gains & Pan (pre-computed at noteOn via LUTs) ---
    var baseAmpGain: Float = 1f
    var staticXfadeGain: Float = 1f // velocity xfade * key xfade
    var basePan: Float = 0f         // -1..+1
    var ccXfadeSmooth: Float = 1f   // block-smoothed dynamic CC crossfade

    // --- Amp DAHDSR Envelope (LUT-curved attack & decay/release + zero-click choke) ---
    var envStage: Int = ENV_IDLE
    var envLevel: Float = 0f
    var envPhase: Float = 0f          // 0..1 progress inside DELAY / ATTACK / HOLD / DECAY / RELEASE
    var envStartLevel: Float = 0f     // start level for smooth decay/release LUT interpolation
    var ampDelayInc: Float = 1f
    var ampAttackInc: Float = 0.01f
    var ampHoldInc: Float = 1f
    var ampDecayInc: Float = 0.001f
    var ampSustainLevel: Float = 1f
    var ampReleaseInc: Float = 0.001f
    var ampChokeStep: Float = 0.01f

    // --- Mod DAHDSR Envelope (block-rate for Filter Cutoff & Pitch) ---
    var modEnvActive: Boolean = false
    var modEnvStage: Int = ENV_IDLE
    var modEnvLevel: Float = 0f
    var modEnvPhase: Float = 0f
    var modEnvStartLevel: Float = 0f
    var modDelayInc: Float = 1f
    var modAttackInc: Float = 0.01f
    var modHoldInc: Float = 1f
    var modDecayInc: Float = 0.001f
    var modSustainLevel: Float = 0f
    var modReleaseInc: Float = 0.001f

    // --- Dual LFOs (block-rate ModLFO + VibLFO with delay + fade ramp) ---
    var modLfoPhase: Float = 0f
    var modLfoDelayRemSec: Float = 0f
    var modLfoFadeElapsedSec: Float = 0f
    var vibLfoPhase: Float = 0f
    var vibLfoDelayRemSec: Float = 0f
    var vibLfoFadeElapsedSec: Float = 0f

    // --- Pre-Allocated Direct-From-Disk (DFD) Streaming Slot (allocated outside RT) ---
    var dfdSlot: DfdStreamSlot? = null

    // --- Per-Voice Stereo Multi-Mode Cytomic TPT SVF (2 cascaded stages for 24 dB LP_4P) ---
    var ic1eqL: Float = 0f
    var ic2eqL: Float = 0f
    var ic1eqR: Float = 0f
    var ic2eqR: Float = 0f
    // Stage 2 (used only for LP_4P 24 dB/oct)
    var ic1eqL2: Float = 0f
    var ic2eqL2: Float = 0f
    var ic1eqR2: Float = 0f
    var ic2eqR2: Float = 0f

    // --- Last Output & Steal Micro-Fade (3 ms clickless voice stealing) ---
    var lastOutL: Float = 0f
    var lastOutR: Float = 0f
    var stealFadeSamples: Int = 0
    var stealFadeTotal: Int = 1
    var stealFadePrevL: Float = 0f
    var stealFadePrevR: Float = 0f

    fun clearImmediate() {
        active = false
        region = null
        group = null
        dfdSlot?.release()
        envStage = ENV_IDLE
        envLevel = 0f
        envPhase = 0f
        modEnvActive = false
        modEnvStage = ENV_IDLE
        modEnvLevel = 0f
        sustainedByPedal = false
        isReleaseTriggerVoice = false
        stealFadeSamples = 0
        lastOutL = 0f
        lastOutR = 0f
        resetFilters()
    }

    fun resetFilters() {
        ic1eqL = 0f
        ic2eqL = 0f
        ic1eqR = 0f
        ic2eqR = 0f
        ic1eqL2 = 0f
        ic2eqL2 = 0f
        ic1eqR2 = 0f
        ic2eqR2 = 0f
    }

    fun triggerRelease() {
        hasReleasedLoop = true
        if (envStage != ENV_IDLE && envStage != ENV_CHOKE && envStage != ENV_RELEASE) {
            envStartLevel = envLevel
            envPhase = 0f
            envStage = ENV_RELEASE
        }
        if (modEnvActive && modEnvStage != ENV_IDLE && modEnvStage != ENV_RELEASE) {
            modEnvStartLevel = modEnvLevel
            modEnvPhase = 0f
            modEnvStage = ENV_RELEASE
        }
    }

    fun triggerChoke(chokeSamples: Int) {
        sustainedByPedal = false
        if (envStage != ENV_CHOKE) {
            envStage = ENV_CHOKE
            val denom = chokeSamples.coerceAtLeast(16).toFloat()
            ampChokeStep = (envLevel / denom).coerceAtLeast(0.0005f)
        }
    }

    /**
     * Advances the Mod DAHDSR envelope by [frames] samples (block-rate, zero allocations).
     */
    fun advanceModEnvBlock(frames: Int) {
        if (!modEnvActive) return
        val dt = frames.toFloat()
        when (modEnvStage) {
            ENV_DELAY -> {
                modEnvPhase += modDelayInc * dt
                if (modEnvPhase >= 1f) {
                    modEnvPhase = 0f
                    modEnvStage = ENV_ATTACK
                }
                modEnvLevel = 0f
            }
            ENV_ATTACK -> {
                modEnvPhase += modAttackInc * dt
                if (modEnvPhase >= 1f) {
                    modEnvPhase = 0f
                    modEnvLevel = 1f
                    modEnvStage = if (modHoldInc < 0.999f) ENV_HOLD else ENV_DECAY
                    modEnvStartLevel = 1f
                } else {
                    modEnvLevel = SamplerDspLuts.expAttackCurve(modEnvPhase)
                }
            }
            ENV_HOLD -> {
                modEnvLevel = 1f
                modEnvPhase += modHoldInc * dt
                if (modEnvPhase >= 1f) {
                    modEnvPhase = 0f
                    modEnvStartLevel = 1f
                    modEnvStage = ENV_DECAY
                }
            }
            ENV_DECAY -> {
                modEnvPhase += modDecayInc * dt
                if (modEnvPhase >= 1f) {
                    modEnvPhase = 1f
                    modEnvLevel = modSustainLevel
                    modEnvStage = ENV_SUSTAIN
                } else {
                    val decayShape = SamplerDspLuts.expDecayCurve(modEnvPhase)
                    modEnvLevel = modSustainLevel + (modEnvStartLevel - modSustainLevel) * decayShape
                }
            }
            ENV_SUSTAIN -> {
                modEnvLevel = modSustainLevel
            }
            ENV_RELEASE -> {
                modEnvPhase += modReleaseInc * dt
                if (modEnvPhase >= 1f) {
                    modEnvLevel = 0f
                    modEnvStage = ENV_IDLE
                    modEnvActive = false
                } else {
                    modEnvLevel = modEnvStartLevel * SamplerDspLuts.expDecayCurve(modEnvPhase)
                }
            }
            else -> {
                modEnvLevel = 0f
                modEnvActive = false
            }
        }
    }

    /**
     * Renders this single voice directly into pre-allocated [outL]/[outR] accumulation buffers.
     * STRICT ZERO-ALLOCATION hot path: only primitive math + pre-computed LUT lookups.
     */
    fun renderInto(
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        sampleRate: Float,
        nyquistLimit: Float,
        globalPitchScale: Double,
        macroCutoffHz: Float,
        macroQAdd: Float,
        macroVelToFilter: Float,
        macroFilterOverride: Int, // -1 = use region filter, 0..5 = override SamplerFilterType
        macroStereoWidth: Float,
        masterOutGain: Float,
        ccSmooth: FloatArray,
        blockMpeCoeff: Float,
        blockSec: Float
    ) {
        val reg = region ?: run {
            active = false
            return
        }
        val grp = group
        val bufL = reg.buffer.dataL
        val bufR = reg.buffer.dataR
        val isStereoBuf = bufR != null && bufR.size >= bufL.size
        if (bufL.size < 2) {
            active = false
            region = null
            group = null
            return
        }

        // 1. Advance Mod Envelope & LFOs at block rate
        if (modEnvActive) advanceModEnvBlock(frames)

        var modLfoVal = 0f
        if (reg.modLfo.isActive) {
            if (modLfoDelayRemSec > 0f) {
                modLfoDelayRemSec = (modLfoDelayRemSec - blockSec).coerceAtLeast(0f)
            } else {
                val fadeMul = if (reg.modLfo.fadeSec > 0.001f) {
                    modLfoFadeElapsedSec = (modLfoFadeElapsedSec + blockSec).coerceAtMost(reg.modLfo.fadeSec)
                    (modLfoFadeElapsedSec / reg.modLfo.fadeSec).coerceIn(0f, 1f)
                } else {
                    1f
                }
                modLfoVal = FastDspMath.fastSin01(modLfoPhase) * fadeMul
                modLfoPhase += reg.modLfo.freqHz * blockSec
                if (modLfoPhase >= 1f) modLfoPhase -= modLfoPhase.toInt().toFloat()
            }
        }

        var vibLfoVal = 0f
        val cc1 = ccSmooth[1]
        val vibCcIdx = reg.vibLfo.depthCcNumber.coerceIn(0, 127)
        val vibCcVal = ccSmooth[vibCcIdx]
        val vibActive = reg.vibLfo.isActive || (vibCcVal > 0.01f && reg.vibLfo.freqHz > 0.01f)
        if (vibActive) {
            if (vibLfoDelayRemSec > 0f) {
                vibLfoDelayRemSec = (vibLfoDelayRemSec - blockSec).coerceAtLeast(0f)
            } else {
                val fadeMul = if (reg.vibLfo.fadeSec > 0.001f) {
                    vibLfoFadeElapsedSec = (vibLfoFadeElapsedSec + blockSec).coerceAtMost(reg.vibLfo.fadeSec)
                    (vibLfoFadeElapsedSec / reg.vibLfo.fadeSec).coerceIn(0f, 1f)
                } else {
                    1f
                }
                vibLfoVal = FastDspMath.fastSin01(vibLfoPhase) * fadeMul
                val vFreq = if (reg.vibLfo.freqHz > 0.01f) reg.vibLfo.freqHz else 5.4f
                vibLfoPhase += vFreq * blockSec
                if (vibLfoPhase >= 1f) vibLfoPhase -= vibLfoPhase.toInt().toFloat()
            }
        }

        // 2. Evaluate Dynamic Modulation Matrix (block-rate, zero allocations)
        var modPitchCents = 0f
        var modCutoffCents = 0f
        var modResAdd = 0f
        var modAmpDb = 0f
        var modAmpLinearMul = 1f
        var modPanAdd = 0f
        var extraVibDepthCents = 0f
        var extraModDepthScale = 1f

        if (reg.hasModEnv) {
            modCutoffCents += modEnvLevel * reg.modEnvToFilterCents
            modPitchCents += modEnvLevel * reg.modEnvToPitchCents
        }
        if (modLfoVal != 0f) {
            modPitchCents += modLfoVal * (reg.modLfo.toPitchCents + cc1 * reg.modLfo.cc1ToPitchCents)
            modCutoffCents += modLfoVal * (reg.modLfo.toFilterCents + cc1 * reg.modLfo.cc1ToFilterCents)
            modAmpDb += modLfoVal * reg.modLfo.toVolumeDb
        }
        if (vibLfoVal != 0f) {
            val vibDepth = reg.vibLfo.toPitchCents + vibCcVal * reg.vibLfo.cc1ToPitchCents
            modPitchCents += vibLfoVal * vibDepth
        }

        val routes = reg.modRoutes
        for (ri in routes.indices) {
            val route = routes[ri]
            val srcVal = when (route.source) {
                ModSource.CC1_MOD_WHEEL -> ccSmooth[1]
                ModSource.CC7_VOLUME -> ccSmooth[7]
                ModSource.CC11_EXPRESSION -> ccSmooth[11]
                ModSource.CC74_BRIGHTNESS -> ccSmooth[74]
                ModSource.CUSTOM_CC -> if (route.ccNumber in 0..127) ccSmooth[route.ccNumber] else 0f
                ModSource.VELOCITY -> velocity01
                ModSource.KEY_TRACK -> (pitch - 60) / 60f
                ModSource.AFTERTOUCH -> ccSmooth[1]
                ModSource.MOD_ENV -> modEnvLevel
                ModSource.MOD_LFO -> modLfoVal
                ModSource.VIB_LFO -> vibLfoVal
                ModSource.PITCH_BEND -> 0f
            }
            val shaped = if (route.bipolar) (srcVal * 2f - 1f) else srcVal
            val delta = shaped * route.amount
            when (route.destination) {
                ModDestination.PITCH_CENTS -> modPitchCents += delta
                ModDestination.FILTER_CUTOFF_CENTS -> modCutoffCents += delta
                ModDestination.FILTER_RESONANCE -> modResAdd += delta
                ModDestination.AMP_GAIN_DB -> modAmpDb += delta
                ModDestination.AMP_LINEAR_SCALE -> modAmpLinearMul *= (srcVal * route.amount).coerceIn(0f, 4f)
                ModDestination.PAN -> modPanAdd += delta
                ModDestination.VIB_LFO_DEPTH -> extraVibDepthCents += delta
                ModDestination.MOD_LFO_DEPTH -> extraModDepthScale += delta
            }
        }
        if (extraVibDepthCents != 0f && vibLfoVal != 0f) {
            modPitchCents += vibLfoVal * extraVibDepthCents
        }
        if (extraModDepthScale != 1f && modLfoVal != 0f) {
            modCutoffCents += modLfoVal * reg.modLfo.toFilterCents * (extraModDepthScale - 1f)
        }

        // 3. Evaluate Dynamic CC Crossfade (Equal-Power LUT) for orchestral/multi-dynamic layers
        var targetCcXf = 1f
        if (reg.hasDynamicCcXfade) {
            val ccVal127 = ccSmooth[reg.ccCrossfade.ccNumber] * 127f
            targetCcXf *= reg.ccCrossfade.evaluate(ccVal127)
        }
        if (grp != null && grp.ccCrossfade.isEnabled && grp.ccCrossfade.ccNumber in 0..127) {
            val ccVal127 = ccSmooth[grp.ccCrossfade.ccNumber] * 127f
            targetCcXf *= grp.ccCrossfade.evaluate(ccVal127)
        }
        ccXfadeSmooth += (targetCcXf - ccXfadeSmooth) * 0.25f
        if (ccXfadeSmooth < 0.0002f && targetCcXf < 0.0002f) {
            // Still advance position & envelope so dynamic layers stay phase-aligned!
            advanceSilentBlock(frames, globalPitchScale, modPitchCents, blockMpeCoeff, reg)
            return
        }

        // 4. Compute Pitch Step (baseRate * globalPitch * MPE * LFO/ModEnv/ModMatrix cents LUT)
        val hasMpe = abs(mpeBendTarget) > 1e-4f || abs(mpeBendSmooth) > 1e-4f
        if (hasMpe) {
            mpeBendSmooth += (mpeBendTarget - mpeBendSmooth) * blockMpeCoeff
        }
        val mpeScale = if (hasMpe) FastDspMath.fastPow2(mpeBendSmooth / 12.0f).toDouble() else 1.0
        val modPitchRatio = if (abs(modPitchCents) > 0.05f) {
            SamplerDspLuts.centsToRatioFast(modPitchCents).toDouble()
        } else {
            1.0
        }
        val stepAbs = (baseRate * globalPitchScale * mpeScale * modPitchRatio).coerceIn(0.03125, 16.0)
        val step = if (isReverse) -stepAbs else stepAbs

        // 5. Compute Multi-Mode Cytomic TPT SVF Filter Coefficients (once per block -> ZERO per-sample trig!)
        val effFilterType = if (macroFilterOverride >= 0) {
            SamplerFilterType.fromIndex(macroFilterOverride)
        } else {
            reg.filterType
        }
        val velScale = 1.0f - macroVelToFilter * (1.0f - velocity01) * 0.82f
        val baseFc = if (reg.filterCutoffHz < macroCutoffHz) reg.filterCutoffHz else macroCutoffHz
        // Key tracking + velocity tracking + mod envelope + LFO + CC74 brightness offset
        val keyTrackCents = (pitch - reg.rootKey) * reg.filterKeyTrackCents
        val velTrackCents = velocity01 * reg.filterVelTrackCents
        val cc74OffsetCents = (ccSmooth[74] - 0.5f) * 4800f // CC74 neutral at 0.5 (64/127)
        val totalFilterCents = modCutoffCents + keyTrackCents + velTrackCents + cc74OffsetCents
        val fcModRatio = if (abs(totalFilterCents) > 1f) SamplerDspLuts.centsToRatioFast(totalFilterCents) else 1f
        val fc = (baseFc * velScale * fcModRatio).coerceIn(35f, nyquistLimit)
        val q = (reg.filterResonanceQ + macroQAdd + modResAdd).coerceIn(0.707f, 12f)

        val bypassFilter = effFilterType == SamplerFilterType.BYPASS ||
            (effFilterType == SamplerFilterType.LP_2P && fc >= nyquistLimit * 0.96f && q <= 0.85f)

        val g = if (bypassFilter) 0f else FastDspMath.fastTan((3.1415927f * fc / sampleRate).coerceIn(0.001f, 1.38f))
        val k = if (bypassFilter) 1f else (1.0f / q)
        val a1 = if (bypassFilter) 0f else (1.0f / (1.0f + g * (g + k)))
        val a2 = g * a1
        val a3 = g * a2

        // 6. Compute Final Pan (-3 dB Pan Law LUT) & Expression/Volume Gain (CC7 * CC11 * ModAmpDb)
        val effPan = (basePan + modPanAdd + (ccSmooth[10] - 0.5f) * 2f).coerceIn(-1f, 1f)
        val panL = SamplerDspLuts.panGainL(effPan)
        val panR = SamplerDspLuts.panGainR(effPan)
        val ccVolGain = ccSmooth[7] * ccSmooth[11]
        val modAmpLin = if (abs(modAmpDb) > 0.02f) SamplerDspLuts.dbToLinearFast(modAmpDb) else 1f
        val voiceGain = baseAmpGain * staticXfadeGain * ccXfadeSmooth * ccVolGain * modAmpLin * modAmpLinearMul * masterOutGain
        val gL = panL * voiceGain
        val gR = panR * voiceGain

        // 7. Sample Loop, Crossfade & DFD Streaming Bounds
        val dfd = reg.buffer.dfdSource
        val slot = if (dfd != null) dfdSlot else null
        val preloadLen = bufL.size
        if (dfd != null && slot != null) {
            // Proactively prefetch next DFD page ahead of playhead (zero allocations)
            val lookaheadFrames = (frames.toDouble() * stepAbs).toInt().coerceAtLeast(1024) + (DfdSampleSource.PAGE_FRAMES / 2)
            val probeFrame = if (!isReverse) {
                (position.toInt() + lookaheadFrames).coerceAtMost(endBound - 1)
            } else {
                (position.toInt() - lookaheadFrames).coerceAtLeast(startBound)
            }
            if (probeFrame >= preloadLen) {
                slot.requestPageForFrame(probeFrame)
            }
        }
        val startOff = startBound
        val endOff = endBound
        val lastValidIdx = (endOff - 1).coerceAtLeast(startOff)
        val loopStart = loopStartBound
        val loopEnd = loopEndBound
        val loopLen = (loopEnd - loopStart).toDouble()
        val loopMode = reg.loopMode
        val canLoop = loopLen > 2.0 && (
            loopMode == SampleLoopMode.LOOP_CONTINUOUS ||
                (loopMode == SampleLoopMode.LOOP_SUSTAIN && !hasReleasedLoop)
            )
        val xfadeLen = if (canLoop && !isReverse) loopXfadeLen else 0
        val xfadeStartPos = (loopEnd - xfadeLen).toDouble()
        val xfadeInv = if (xfadeLen > 0) 1.0f / xfadeLen.toFloat() else 0f

        var pos = position
        var env = envLevel
        var eStage = envStage
        var ePhase = envPhase
        var eStart = envStartLevel
        var ic1L = ic1eqL
        var ic2L = ic2eqL
        var ic1R = ic1eqR
        var ic2R = ic2eqR
        var ic1L2 = ic1eqL2
        var ic2L2 = ic2eqL2
        var ic1R2 = ic1eqR2
        var ic2R2 = ic2eqR2
        var stealRem = stealFadeSamples
        val stealTotInv = 1.0f / stealFadeTotal.coerceAtLeast(1)
        var lastL = lastOutL
        var lastR = lastOutR

        for (i in 0 until frames) {
            // --- A. DAHDSR Amp Envelope (Pre-Computed LUT Curves!) ---
            when (eStage) {
                ENV_DELAY -> {
                    ePhase += ampDelayInc
                    env = 0f
                    if (ePhase >= 1f) {
                        ePhase = 0f
                        eStage = ENV_ATTACK
                    }
                }
                ENV_ATTACK -> {
                    ePhase += ampAttackInc
                    if (ePhase >= 1f) {
                        ePhase = 0f
                        env = 1f
                        eStart = 1f
                        eStage = if (ampHoldInc < 0.999f) ENV_HOLD else ENV_DECAY
                    } else {
                        env = SamplerDspLuts.expAttackCurve(ePhase)
                    }
                }
                ENV_HOLD -> {
                    env = 1f
                    ePhase += ampHoldInc
                    if (ePhase >= 1f) {
                        ePhase = 0f
                        eStart = 1f
                        eStage = ENV_DECAY
                    }
                }
                ENV_DECAY -> {
                    ePhase += ampDecayInc
                    if (ePhase >= 1f) {
                        ePhase = 1f
                        env = ampSustainLevel
                        eStage = ENV_SUSTAIN
                    } else {
                        val decayCurve = SamplerDspLuts.expDecayCurve(ePhase)
                        env = ampSustainLevel + (eStart - ampSustainLevel) * decayCurve
                    }
                }
                ENV_SUSTAIN -> {
                    env = ampSustainLevel
                }
                ENV_RELEASE -> {
                    ePhase += ampReleaseInc
                    if (ePhase >= 1f) {
                        env = 0f
                        active = false
                        break
                    } else {
                        env = eStart * SamplerDspLuts.expDecayCurve(ePhase)
                        if (env < FastDspMath.VOICE_KILL_EPS && ePhase > 0.5f) {
                            env = 0f
                            active = false
                            break
                        }
                    }
                }
                ENV_CHOKE -> {
                    env -= ampChokeStep
                    if (env <= 0f) {
                        env = 0f
                        active = false
                        break
                    }
                }
                else -> {
                    active = false
                    break
                }
            }

            // Skip sample fetch during DELAY stage (zero CPU waste!)
            if (eStage == ENV_DELAY) {
                if (stealRem > 0) {
                    val fade = stealRem * stealTotInv
                    outL[i] += stealFadePrevL * fade
                    outR[i] += stealFadePrevR * fade
                    stealRem--
                }
                continue
            }

            // --- B. Bounds & Looping ---
            if (pos.isNaN()) {
                active = false
                break
            }
            if (canLoop) {
                if (!isReverse && pos >= loopEnd) {
                    pos = loopStart + ((pos - loopStart) % loopLen)
                } else if (isReverse && pos < loopStart) {
                    pos = loopEnd - ((loopStart - pos) % loopLen)
                    if (pos >= loopEnd) pos = loopEnd - 1.0
                }
            }
            val i1 = pos.toInt()
            if (i1 < startOff || i1 >= endOff) {
                active = false
                break
            }

            // --- C. 4-Point Cubic Hermite Interpolation (+ Equal-Power Loop Crossfade!) ---
            val frac = (pos - i1).toFloat()
            val i0: Int
            val i2: Int
            val i3: Int
            if (canLoop) {
                i0 = (if (i1 - 1 < loopStart && pos >= loopStart) loopEnd - 1 else (i1 - 1).coerceAtLeast(startOff)).coerceIn(0, lastValidIdx)
                i2 = (if (i1 + 1 >= loopEnd) loopStart else i1 + 1).coerceIn(0, lastValidIdx)
                i3 = (if (i2 + 1 >= loopEnd) loopStart else i2 + 1).coerceIn(0, lastValidIdx)
            } else {
                i0 = (i1 - 1).coerceIn(startOff, lastValidIdx)
                i2 = (i1 + 1).coerceIn(startOff, lastValidIdx)
                i3 = (i1 + 2).coerceIn(startOff, lastValidIdx)
            }

            var sL: Float
            var sR: Float
            if (slot == null || (i0 < preloadLen && i1 < preloadLen && i2 < preloadLen && i3 < preloadLen)) {
                // Fast direct RAM array path (zero branch overhead inside inner sample loop)
                sL = SamplerDspMath.hermite4(
                    bufL[i0] * INV_SHORT_MAX,
                    bufL[i1] * INV_SHORT_MAX,
                    bufL[i2] * INV_SHORT_MAX,
                    bufL[i3] * INV_SHORT_MAX,
                    frac
                )
                sR = if (isStereoBuf) {
                    val rArr = bufR
                    SamplerDspMath.hermite4(
                        rArr[i0] * INV_SHORT_MAX,
                        rArr[i1] * INV_SHORT_MAX,
                        rArr[i2] * INV_SHORT_MAX,
                        rArr[i3] * INV_SHORT_MAX,
                        frac
                    )
                } else {
                    sL
                }
            } else {
                // Lock-free DFD disk-page path (hybrid RAM preload head + double-buffered DFD pages)
                val l0 = (if (i0 < preloadLen) bufL[i0] else slot.readSampleL(i0)) * INV_SHORT_MAX
                val l1 = (if (i1 < preloadLen) bufL[i1] else slot.readSampleL(i1)) * INV_SHORT_MAX
                val l2 = (if (i2 < preloadLen) bufL[i2] else slot.readSampleL(i2)) * INV_SHORT_MAX
                val l3 = (if (i3 < preloadLen) bufL[i3] else slot.readSampleL(i3)) * INV_SHORT_MAX
                sL = SamplerDspMath.hermite4(l0, l1, l2, l3, frac)
                sR = if (isStereoBuf) {
                    val rArr = bufR
                    val r0 = (if (i0 < preloadLen) rArr[i0] else slot.readSampleR(i0)) * INV_SHORT_MAX
                    val r1 = (if (i1 < preloadLen) rArr[i1] else slot.readSampleR(i1)) * INV_SHORT_MAX
                    val r2 = (if (i2 < preloadLen) rArr[i2] else slot.readSampleR(i2)) * INV_SHORT_MAX
                    val r3 = (if (i3 < preloadLen) rArr[i3] else slot.readSampleR(i3)) * INV_SHORT_MAX
                    SamplerDspMath.hermite4(r0, r1, r2, r3, frac)
                } else {
                    sL
                }
            }

            // Equal-Power Loop Crossfade near loopEnd (blends seamlessly with pre-loopStart tail!)
            if (xfadeLen > 0 && pos >= xfadeStartPos) {
                val xPos = pos - xfadeStartPos // 0..xfadeLen
                val t = (xPos.toFloat() * xfadeInv).coerceIn(0f, 1f)
                val altPos = (loopStart - xfadeLen) + xPos
                if (altPos >= startOff && altPos < endOff - 1) {
                    val ai1 = altPos.toInt()
                    val aFrac = (altPos - ai1).toFloat()
                    val ai0 = (ai1 - 1).coerceIn(startOff, lastValidIdx)
                    val ai2 = (ai1 + 1).coerceIn(startOff, lastValidIdx)
                    val ai3 = (ai1 + 2).coerceIn(startOff, lastValidIdx)
                    val altL = if (slot == null || ai3 < preloadLen) {
                        SamplerDspMath.hermite4(
                            bufL[ai0] * INV_SHORT_MAX,
                            bufL[ai1] * INV_SHORT_MAX,
                            bufL[ai2] * INV_SHORT_MAX,
                            bufL[ai3] * INV_SHORT_MAX,
                            aFrac
                        )
                    } else {
                        SamplerDspMath.hermite4(
                            (if (ai0 < preloadLen) bufL[ai0] else slot.readSampleL(ai0)) * INV_SHORT_MAX,
                            (if (ai1 < preloadLen) bufL[ai1] else slot.readSampleL(ai1)) * INV_SHORT_MAX,
                            (if (ai2 < preloadLen) bufL[ai2] else slot.readSampleL(ai2)) * INV_SHORT_MAX,
                            (if (ai3 < preloadLen) bufL[ai3] else slot.readSampleL(ai3)) * INV_SHORT_MAX,
                            aFrac
                        )
                    }
                    val altR = if (isStereoBuf) {
                        val rArr = bufR
                        if (slot == null || ai3 < preloadLen) {
                            SamplerDspMath.hermite4(
                                rArr[ai0] * INV_SHORT_MAX,
                                rArr[ai1] * INV_SHORT_MAX,
                                rArr[ai2] * INV_SHORT_MAX,
                                rArr[ai3] * INV_SHORT_MAX,
                                aFrac
                            )
                        } else {
                            SamplerDspMath.hermite4(
                                (if (ai0 < preloadLen) rArr[ai0] else slot.readSampleR(ai0)) * INV_SHORT_MAX,
                                (if (ai1 < preloadLen) rArr[ai1] else slot.readSampleR(ai1)) * INV_SHORT_MAX,
                                (if (ai2 < preloadLen) rArr[ai2] else slot.readSampleR(ai2)) * INV_SHORT_MAX,
                                (if (ai3 < preloadLen) rArr[ai3] else slot.readSampleR(ai3)) * INV_SHORT_MAX,
                                aFrac
                            )
                        }
                    } else {
                        altL
                    }
                    val fadeOut = SamplerDspLuts.equalPowerOut(t)
                    val fadeIn = SamplerDspLuts.equalPowerIn(t)
                    sL = sL * fadeOut + altL * fadeIn
                    sR = sR * fadeOut + altR * fadeIn
                }
            }

            // --- D. Per-Voice Multi-Mode Cytomic TPT SVF Filter ---
            var fL: Float
            var fR: Float
            if (bypassFilter) {
                fL = sL
                fR = sR
            } else {
                val v3L = sL - ic2L
                val v1L = a1 * ic1L + a2 * v3L
                val v2L = ic2L + a2 * ic1L + a3 * v3L
                ic1L = 2f * v1L - ic1L
                ic2L = 2f * v2L - ic2L

                fL = when (effFilterType) {
                    SamplerFilterType.LP_2P -> v2L
                    SamplerFilterType.LP_4P -> {
                        val v3L2 = v2L - ic2L2
                        val v1L2 = a1 * ic1L2 + a2 * v3L2
                        val v2L2 = ic2L2 + a2 * ic1L2 + a3 * v3L2
                        ic1L2 = 2f * v1L2 - ic1L2
                        ic2L2 = 2f * v2L2 - ic2L2
                        v2L2
                    }
                    SamplerFilterType.HP_2P -> sL - k * v1L - v2L
                    SamplerFilterType.BP_2P -> v1L
                    SamplerFilterType.NOTCH -> sL - k * v1L
                    SamplerFilterType.BYPASS -> sL
                }

                if (isStereoBuf) {
                    val v3R = sR - ic2R
                    val v1R = a1 * ic1R + a2 * v3R
                    val v2R = ic2R + a2 * ic1R + a3 * v3R
                    ic1R = 2f * v1R - ic1R
                    ic2R = 2f * v2R - ic2R

                    fR = when (effFilterType) {
                        SamplerFilterType.LP_2P -> v2R
                        SamplerFilterType.LP_4P -> {
                            val v3R2 = v2R - ic2R2
                            val v1R2 = a1 * ic1R2 + a2 * v3R2
                            val v2R2 = ic2R2 + a2 * ic1R2 + a3 * v3R2
                            ic1R2 = 2f * v1R2 - ic1R2
                            ic2R2 = 2f * v2R2 - ic2R2
                            v2R2
                        }
                        SamplerFilterType.HP_2P -> sR - k * v1R - v2R
                        SamplerFilterType.BP_2P -> v1R
                        SamplerFilterType.NOTCH -> sR - k * v1R
                        SamplerFilterType.BYPASS -> sR
                    }
                } else {
                    fR = fL
                }
            }

            // --- E. Voice Gain, Stereo Width, and Clickless Steal Crossfade ---
            var vOutL = fL * env * gL
            var vOutR = fR * env * gR

            if (macroStereoWidth != 1.0f) {
                val mid = (vOutL + vOutR) * 0.5f
                val side = (vOutL - vOutR) * 0.5f * macroStereoWidth
                vOutL = mid + side
                vOutR = mid - side
            }

            lastL = vOutL
            lastR = vOutR

            if (stealRem > 0) {
                val fade = stealRem * stealTotInv
                vOutL += stealFadePrevL * fade
                vOutR += stealFadePrevR * fade
                stealRem--
            }

            outL[i] += vOutL
            outR[i] += vOutR

            pos += step
        }

        // Flush denormals at block end to prevent ARM CPU slowdown on quiet filter tails
        ic1eqL = FastDspMath.flushDenormal(ic1L)
        ic2eqL = FastDspMath.flushDenormal(ic2L)
        ic1eqR = FastDspMath.flushDenormal(ic1R)
        ic2eqR = FastDspMath.flushDenormal(ic2R)
        ic1eqL2 = FastDspMath.flushDenormal(ic1L2)
        ic2eqL2 = FastDspMath.flushDenormal(ic2L2)
        ic1eqR2 = FastDspMath.flushDenormal(ic1R2)
        ic2eqR2 = FastDspMath.flushDenormal(ic2R2)

        position = pos
        envLevel = env
        envStage = eStage
        envPhase = ePhase
        envStartLevel = eStart
        stealFadeSamples = stealRem
        lastOutL = lastL
        lastOutR = lastR

        if (!active) {
            region = null
            group = null
            dfdSlot?.release()
        }
    }

    /**
     * Advances phase & envelope while a dynamic CC-crossfade layer is currently muted (gain ~0),
     * keeping multi-dynamic orchestral layers phase-locked when CC1 fades them back in!
     */
    private fun advanceSilentBlock(
        frames: Int,
        globalPitchScale: Double,
        modPitchCents: Float,
        blockMpeCoeff: Float,
        reg: SamplerRegion
    ) {
        val dt = frames.toFloat()
        when (envStage) {
            ENV_DELAY -> {
                envPhase += ampDelayInc * dt
                if (envPhase >= 1f) { envPhase = 0f; envStage = ENV_ATTACK }
            }
            ENV_ATTACK -> {
                envPhase += ampAttackInc * dt
                if (envPhase >= 1f) {
                    envPhase = 0f; envLevel = 1f; envStartLevel = 1f
                    envStage = if (ampHoldInc < 0.999f) ENV_HOLD else ENV_DECAY
                } else envLevel = SamplerDspLuts.expAttackCurve(envPhase)
            }
            ENV_HOLD -> {
                envPhase += ampHoldInc * dt
                if (envPhase >= 1f) { envPhase = 0f; envStartLevel = 1f; envStage = ENV_DECAY }
            }
            ENV_DECAY -> {
                envPhase += ampDecayInc * dt
                if (envPhase >= 1f) { envPhase = 1f; envLevel = ampSustainLevel; envStage = ENV_SUSTAIN }
                else envLevel = ampSustainLevel + (envStartLevel - ampSustainLevel) * SamplerDspLuts.expDecayCurve(envPhase)
            }
            ENV_RELEASE -> {
                envPhase += ampReleaseInc * dt
                if (envPhase >= 1f) { envLevel = 0f; active = false; region = null; group = null; return }
                envLevel = envStartLevel * SamplerDspLuts.expDecayCurve(envPhase)
            }
            ENV_CHOKE -> {
                envLevel -= ampChokeStep * dt
                if (envLevel <= 0f) { envLevel = 0f; active = false; region = null; group = null; return }
            }
        }
        val hasMpe = abs(mpeBendTarget) > 1e-4f || abs(mpeBendSmooth) > 1e-4f
        if (hasMpe) mpeBendSmooth += (mpeBendTarget - mpeBendSmooth) * blockMpeCoeff
        val mpeScale = if (hasMpe) FastDspMath.fastPow2(mpeBendSmooth / 12.0f).toDouble() else 1.0
        val modPitchRatio = if (abs(modPitchCents) > 0.05f) SamplerDspLuts.centsToRatioFast(modPitchCents).toDouble() else 1.0
        val stepAbs = (baseRate * globalPitchScale * mpeScale * modPitchRatio).coerceIn(0.03125, 16.0)
        position += (if (isReverse) -stepAbs else stepAbs) * frames.toDouble()
        val loopLen = (loopEndBound - loopStartBound).toDouble()
        val canLoop = loopLen > 2.0 && (
            reg.loopMode == SampleLoopMode.LOOP_CONTINUOUS ||
                (reg.loopMode == SampleLoopMode.LOOP_SUSTAIN && !hasReleasedLoop)
            )
        if (canLoop && !isReverse && position >= loopEndBound) {
            position = loopStartBound + ((position - loopStartBound) % loopLen)
        } else if (canLoop && isReverse && position < loopStartBound) {
            position = loopEndBound - ((loopStartBound - position) % loopLen)
            if (position >= loopEndBound) position = (loopEndBound - 1).toDouble()
        } else if (position < startBound || position >= endBound) {
            active = false
            region = null
            group = null
        }
    }
}
