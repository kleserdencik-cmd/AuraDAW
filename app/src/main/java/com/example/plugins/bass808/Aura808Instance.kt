package com.example.plugins.bass808

import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Flagship Monophonic 808 & Kick Designer Plugin (`aura_808`), inspired by SubLab XL / Kick 3.
 * Ships with 20 presets for Phonk, Electro, and Blown Out of Mix.
 */
object Aura808Plugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_808,
        name = "Aura808",
        shortDescription = "Флагманский 808 и Kick-дизайнер (SubLab XL / Kick 3): моно-саб с фазовым сбросом, Pitch-огибающая, Click-транзиент, X-Sub, 7 режимов дисторшна и 20 пресетов Phonk / Electro / Blown Out",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "808/KICK",
        accentColor = 0xFFFF3B5CL,
        supportsExternalLibraries = false,
        supportedExtensions = emptyList(),
        parameters = Aura808Params.allSpecs,
        quickTileParamIds = listOf(
            Aura808Params.PITCH_AMOUNT,
            Aura808Params.AMP_DECAY_MS,
            Aura808Params.DRIVE,
            Aura808Params.LPF_CUTOFF
        ),
        presets = Aura808Presets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        Aura808Instance(sampleRate)
}

/**
 * Strictly Monophonic (1-voice), Zero-Allocation 808 & Kick Designer DSP Engine.
 *
 * Guarantees:
 * - Zero object allocations inside [renderStereo].
 * - Single monophonic voice so sub-bass never overlaps or creates phase cancellation mud.
 * - Oscillator phase resets cleanly to 0.0 on every new note (except active Legato Slide),
 *   ensuring identical punch on every single kick/808 hit.
 * - Full MIDI + MPE per-note pitch bend ([setNotePitchBend]) + portamento Glide support.
 */
class Aura808Instance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_808

    companion object {
        private const val AMP_IDLE = 0
        private const val AMP_ATTACK = 1
        private const val AMP_HOLD = 2
        private const val AMP_DECAY = 3
        private const val AMP_SUSTAIN = 4
        private const val AMP_RELEASE = 5
        private const val MAX_HELD_NOTES = 16
        private const val SCRATCH_SIZE = 512
        private const val DECLICK_SAMPLES = 28 // ~0.6 ms clickless retrigger blend
    }

    private val invSr = 1.0 / sampleRate.coerceAtLeast(8000f).toDouble()
    private val invSrF = invSr.toFloat()

    // Pre-allocated scratch buffer for scope pushing (strictly zero allocations in renderStereo)
    private val scopeScratch = FloatArray(SCRATCH_SIZE)

    // Pre-allocated last-note-priority held note stack for Mono & Legato Slide
    private val heldPitches = IntArray(MAX_HELD_NOTES)
    private val heldNoteIds = LongArray(MAX_HELD_NOTES)
    private val heldVelocities = FloatArray(MAX_HELD_NOTES)
    private var heldCount = 0

    // Single monophonic voice state
    private var voiceActive = false
    private var activeNoteId = 0L
    private var activePitch = 36
    private var voiceVelocity = 1f
    private var currentPitchNote = 36f
    private var targetPitchNote = 36f
    private var subPhase = 0.0 // phase in [0.0, 2.0) so sub-octave (0.5x) stays strictly phase-locked!

    // Pitch envelope state
    private var pitchEnvElapsedSec = 0f
    private var pitchEnvActive = false

    // Amp AHDSR envelope state
    private var ampStage = AMP_IDLE
    private var ampLevel = 0f
    private var holdSamplesRemaining = 0

    // Anti-click short crossfade on hard retrigger while new phase starts at 0.0
    private var declickRemaining = 0
    private var declickStartSample = 0f
    private var lastPostVoiceSample = 0f

    // MPE & MIDI performance controls
    @Volatile private var mpeBendTarget = 0f
    private var mpeBendSmoothed = 0f
    @Volatile private var pitchBendSemitones = 0f
    @Volatile private var sustainPressed = false
    @Volatile private var tuningOffsetCents = 0f
    private var sustainDeferredRelease = false

    // Pre-allocated DSP processors
    private val clickEngine = Aura808ClickEngine(sampleRate)
    private val distortion = Aura808DistortionStage(sampleRate)
    private val lowpass = Aura808ZdfLowpass(sampleRate)
    private val punchEq = Aura808PunchEq(sampleRate)

    // Output DC blocker state (~18 Hz)
    private var outDcPrevIn = 0f
    private var outDcPrevOut = 0f

    // ==================== ATOMIC-SAFE PARAMETER CACHE ====================
    @Volatile private var pSubWave = Aura808Wave.SAT_SINE
    @Volatile private var pSubOctave = 0
    @Volatile private var pSubFineCents = 0f
    @Volatile private var pSubLevel = 0.92f

    @Volatile private var pPitchAmount = 24f
    @Volatile private var pPitchDecayMs = 42f
    @Volatile private var pPitchCurve = 0.72f

    @Volatile private var pAmpAttackMs = 1.2f
    @Volatile private var pAmpHoldMs = 45f
    @Volatile private var pAmpDecayMs = 820f
    @Volatile private var pAmpSustain = 0.25f
    @Volatile private var pAmpReleaseMs = 110f

    @Volatile private var pGlideMs = 55f
    @Volatile private var pLegatoSlide = true

    @Volatile private var pClickType = Aura808ClickType.ANALOG_SNAP
    @Volatile private var pClickLevel = 0.42f
    @Volatile private var pClickDecayMs = 16f
    @Volatile private var pClickTone = 0.58f
    @Volatile private var pClickPitch = 0f

    @Volatile private var pXSubMode = Aura808XSubMode.HARMONIC_2ND
    @Volatile private var pXSubLevel = 0.30f

    @Volatile private var pDriveMode = Aura808DriveMode.OVERDRIVE
    @Volatile private var pDrive = 0.48f
    @Volatile private var pDriveTone = 0.62f
    @Volatile private var pDriveMix = 0.78f
    @Volatile private var pSubProtect = 0.35f

    @Volatile private var pLpfCutoff = 0.82f
    @Volatile private var pLpfRes = 0.14f
    @Volatile private var pPunchEq = 0.40f
    @Volatile private var pClipperCeiling = 0.32f
    @Volatile private var pMasterGain = 0.86f

    init {
        // Initialize with default preset ("Memphis Drift 808") parameters
        val firstPreset = Aura808Presets.allPresets.firstOrNull()?.params ?: Aura808Params.defaultParams()
        for ((k, v) in firstPreset) {
            setParameter(k, v)
        }
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            Aura808Params.SUB_WAVE -> pSubWave = Aura808Wave.fromParam(value)
            Aura808Params.SUB_OCTAVE -> pSubOctave = value.roundToInt().coerceIn(-2, 1)
            Aura808Params.SUB_FINE_CENTS -> pSubFineCents = value.coerceIn(-50f, 50f)
            Aura808Params.SUB_LEVEL -> pSubLevel = value.coerceIn(0f, 1f)

            Aura808Params.PITCH_AMOUNT -> pPitchAmount = value.coerceIn(0f, 48f)
            Aura808Params.PITCH_DECAY_MS -> pPitchDecayMs = value.coerceIn(5f, 250f)
            Aura808Params.PITCH_CURVE -> pPitchCurve = value.coerceIn(0f, 1f)

            Aura808Params.AMP_ATTACK_MS -> pAmpAttackMs = value.coerceIn(0.5f, 30f)
            Aura808Params.AMP_HOLD_MS -> pAmpHoldMs = value.coerceIn(0f, 500f)
            Aura808Params.AMP_DECAY_MS -> pAmpDecayMs = value.coerceIn(40f, 4000f)
            Aura808Params.AMP_SUSTAIN -> pAmpSustain = value.coerceIn(0f, 1f)
            Aura808Params.AMP_RELEASE_MS -> pAmpReleaseMs = value.coerceIn(5f, 1200f)

            Aura808Params.GLIDE_MS -> pGlideMs = value.coerceIn(0f, 400f)
            Aura808Params.LEGATO_SLIDE -> pLegatoSlide = value >= 0.5f

            Aura808Params.CLICK_TYPE -> pClickType = Aura808ClickType.fromParam(value)
            Aura808Params.CLICK_LEVEL -> pClickLevel = value.coerceIn(0f, 1f)
            Aura808Params.CLICK_DECAY_MS -> pClickDecayMs = value.coerceIn(2f, 80f)
            Aura808Params.CLICK_TONE -> pClickTone = value.coerceIn(0f, 1f)
            Aura808Params.CLICK_PITCH -> pClickPitch = value.coerceIn(-12f, 24f)

            Aura808Params.XSUB_MODE -> pXSubMode = Aura808XSubMode.fromParam(value)
            Aura808Params.XSUB_LEVEL -> pXSubLevel = value.coerceIn(0f, 1f)

            Aura808Params.DRIVE_MODE -> pDriveMode = Aura808DriveMode.fromParam(value)
            Aura808Params.DRIVE -> pDrive = value.coerceIn(0f, 1f)
            Aura808Params.DRIVE_TONE -> pDriveTone = value.coerceIn(0f, 1f)
            Aura808Params.DRIVE_MIX -> pDriveMix = value.coerceIn(0f, 1f)
            Aura808Params.SUB_PROTECT -> pSubProtect = value.coerceIn(0f, 1f)

            Aura808Params.LPF_CUTOFF -> pLpfCutoff = value.coerceIn(0f, 1f)
            Aura808Params.LPF_RES -> pLpfRes = value.coerceIn(0f, 0.85f)
            Aura808Params.PUNCH_EQ -> pPunchEq = value.coerceIn(0f, 1f)
            Aura808Params.CLIPPER_CEILING -> pClipperCeiling = value.coerceIn(0f, 1f)
            Aura808Params.MASTER_GAIN -> pMasterGain = value.coerceIn(0f, 1.2f)
        }
    }

    override fun setPitchBend(semitones: Float) {
        pitchBendSemitones = semitones.coerceIn(-24f, 24f)
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        if (voiceActive && activeNoteId == noteId) {
            mpeBendTarget = semitoneOffset.coerceIn(-48f, 48f)
        }
    }

    override fun setSustain(pressed: Boolean) {
        val wasPressed = sustainPressed
        sustainPressed = pressed
        if (wasPressed && !pressed && sustainDeferredRelease) {
            sustainDeferredRelease = false
            if (heldCount == 0 && voiceActive) {
                enterRelease()
            }
        }
    }

    override fun setTuningOffsetCents(cents: Float) {
        tuningOffsetCents = cents.coerceIn(-200f, 200f)
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        val vel = velocity.coerceIn(0.08f, 1f)
        val hadHeld = heldCount > 0
        pushHeld(noteId, pitch, vel)

        val isLegatoTransition = pLegatoSlide && hadHeld && voiceActive && ampStage != AMP_IDLE
        sustainDeferredRelease = false
        activeNoteId = noteId
        activePitch = pitch
        voiceVelocity = vel
        targetPitchNote = pitch.toFloat()

        if (isLegatoTransition) {
            // Legato Slide mode: do NOT reset phase, do NOT retrigger pitch kick punch or click!
            // Keep sub oscillator phase continuous and glide smoothly toward the new note.
            if (pGlideMs < 1f) {
                currentPitchNote = targetPitchNote
            }
            // If previously releasing, smoothly return to active sustain/decay level
            if (ampStage == AMP_RELEASE) {
                ampStage = if (pAmpSustain > 0.02f) AMP_SUSTAIN else AMP_DECAY
            }
            mpeBendTarget = 0f
        } else {
            // Hard trigger: ALWAYS reset oscillator phase to 0.0 so every 808/kick hits identically!
            if (voiceActive && abs(lastPostVoiceSample) > 0.002f) {
                declickStartSample = lastPostVoiceSample
                declickRemaining = DECLICK_SAMPLES
            } else {
                declickRemaining = 0
            }

            subPhase = 0.0
            currentPitchNote = if (pGlideMs > 1f && (hadHeld || (voiceActive && ampLevel > 0.05f))) {
                currentPitchNote
            } else {
                targetPitchNote
            }
            mpeBendTarget = 0f
            mpeBendSmoothed = 0f

            // Retrigger Pitch Envelope
            pitchEnvElapsedSec = 0f
            pitchEnvActive = pPitchAmount > 0.05f

            // Retrigger AHDSR Amp Envelope
            voiceActive = true
            ampStage = AMP_ATTACK
            ampLevel = 0f
            holdSamplesRemaining = ((pAmpHoldMs * 0.001f) * sampleRate).roundToInt().coerceAtLeast(0)

            // Retrigger Procedural Click / Transient
            clickEngine.trigger(pClickType, pClickDecayMs, pClickPitch)
        }
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        removeHeld(noteId, pitch)
        if (heldCount > 0) {
            // Return to previous held note cleanly (classic mono 808 slide-back)
            val topIdx = heldCount - 1
            val prevPitch = heldPitches[topIdx]
            val prevId = heldNoteIds[topIdx]
            activeNoteId = prevId
            activePitch = prevPitch
            targetPitchNote = prevPitch.toFloat()
            if (pGlideMs < 1f) {
                currentPitchNote = targetPitchNote
            }
            mpeBendTarget = 0f
        } else {
            if (sustainPressed) {
                sustainDeferredRelease = true
            } else if (voiceActive) {
                enterRelease()
            }
        }
    }

    override fun allNotesOff() {
        heldCount = 0
        sustainDeferredRelease = false
        voiceActive = false
        ampStage = AMP_IDLE
        ampLevel = 0f
        pitchEnvActive = false
        declickRemaining = 0
        lastPostVoiceSample = 0f
        mpeBendTarget = 0f
        mpeBendSmoothed = 0f
        clickEngine.reset()
        distortion.reset()
        lowpass.reset()
        punchEq.reset()
        outDcPrevIn = 0f
        outDcPrevOut = 0f
    }

    override fun getActiveVoiceCount(): Int = if (voiceActive) 1 else 0

    private fun enterRelease() {
        // For pure one-shot kicks (sustain == 0), let the natural short decay finish if it's already nearly done,
        // or smoothly release using ampReleaseMs when releasing sustained 808s!
        if (ampStage != AMP_IDLE) {
            ampStage = AMP_RELEASE
        }
    }

    private fun pushHeld(noteId: Long, pitch: Int, vel: Float) {
        // Remove existing duplicate first so newest press sits on top
        removeHeld(noteId, pitch)
        if (heldCount >= MAX_HELD_NOTES) {
            for (i in 1 until MAX_HELD_NOTES) {
                heldPitches[i - 1] = heldPitches[i]
                heldNoteIds[i - 1] = heldNoteIds[i]
                heldVelocities[i - 1] = heldVelocities[i]
            }
            heldCount = MAX_HELD_NOTES - 1
        }
        heldPitches[heldCount] = pitch
        heldNoteIds[heldCount] = noteId
        heldVelocities[heldCount] = vel
        heldCount++
    }

    private fun removeHeld(noteId: Long, pitch: Int) {
        var i = 0
        while (i < heldCount) {
            val match = if (noteId != 0L) {
                heldNoteIds[i] == noteId || (heldNoteIds[i] == 0L && heldPitches[i] == pitch)
            } else {
                heldPitches[i] == pitch
            }
            if (match) {
                for (j in i + 1 until heldCount) {
                    heldPitches[j - 1] = heldPitches[j]
                    heldNoteIds[j - 1] = heldNoteIds[j]
                    heldVelocities[j - 1] = heldVelocities[j]
                }
                heldCount--
            } else {
                i++
            }
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return

        // Snapshot parameters once per block for zero overhead
        val wave = pSubWave
        val subOctSemis = pSubOctave * 12f
        val fineSemis = (pSubFineCents + tuningOffsetCents) * 0.01f
        val subLevel = pSubLevel

        val pitchAmt = pPitchAmount
        val pitchDecaySec = (pPitchDecayMs * 0.001f).coerceAtLeast(0.005f)
        val pitchCurve = pPitchCurve
        // Exponential shape exponent: 1.0 (linear-like) up to 7.5 (ultra-snappy exponential kick transient)
        val pitchShapeExp = 1.2f + pitchCurve * 6.3f

        val attackInc = 1f / ((pAmpAttackMs * 0.001f) * sampleRate).coerceAtLeast(16f)
        val decaySec = (pAmpDecayMs * 0.001f).coerceAtLeast(0.04f)
        val decayMul = exp(-5.3f / (decaySec * sampleRate).coerceAtLeast(32f))
        val sustainLvl = pAmpSustain
        val releaseSec = (pAmpReleaseMs * 0.001f).coerceAtLeast(0.005f)
        val releaseMul = exp(-6.2f / (releaseSec * sampleRate).coerceAtLeast(24f))

        val glideCoeff = if (pGlideMs <= 1f) {
            1f
        } else {
            1f - exp((-1f / ((pGlideMs * 0.001f * 0.28f) * sampleRate)).toDouble()).toFloat()
        }

        val clickType = pClickType
        val clickLevel = pClickLevel
        val clickTone = pClickTone

        val xSubMode = pXSubMode
        val xSubLevel = pXSubLevel

        val driveMode = pDriveMode
        val drive = pDrive
        val driveTone = pDriveTone
        val driveMix = pDriveMix
        val subProtect = pSubProtect

        val lpfCutoffHz = Aura808Params.lpfNormToHz(pLpfCutoff)
        val lpfRes = pLpfRes
        val punchEqAmt = pPunchEq
        val clipperSlam = pClipperCeiling
        val masterGain = pMasterGain

        // Output clipper pre-gain & threshold (0 -> subtle safety ceiling; 1 -> Blown Out wall-of-bass!)
        val clipPreGain = 1f + clipperSlam * 2.45f
        val clipThreshold = (1.0f - clipperSlam * 0.24f).coerceIn(0.68f, 1.0f)
        val clipMakeup = if (clipperSlam > 0.02f) (0.94f / clipThreshold).coerceAtMost(1.25f) else 1f

        var lastFreqHz = 0f
        var lastPitchNorm = 0f
        var maxClipAmt = 0f
        var scratchIdx = 0

        for (i in 0 until frames) {
            if (!voiceActive && declickRemaining <= 0) {
                if (scratchIdx < SCRATCH_SIZE) scopeScratch[scratchIdx++] = 0f
                continue
            }

            // 1. Advance AHDSR Amp Envelope
            var env = ampLevel
            when (ampStage) {
                AMP_ATTACK -> {
                    env += attackInc
                    if (env >= 1f) {
                        env = 1f
                        ampStage = if (holdSamplesRemaining > 0) AMP_HOLD else AMP_DECAY
                    }
                }
                AMP_HOLD -> {
                    env = 1f
                    holdSamplesRemaining--
                    if (holdSamplesRemaining <= 0) {
                        ampStage = AMP_DECAY
                    }
                }
                AMP_DECAY -> {
                    if (sustainLvl <= 0.002f) {
                        env *= decayMul
                        if (env < com.example.audio.FastDspMath.VOICE_KILL_EPS) {
                            env = 0f
                            ampStage = AMP_IDLE
                            voiceActive = false
                        }
                    } else {
                        env = sustainLvl + (env - sustainLvl) * decayMul
                        if (abs(env - sustainLvl) < 0.0005f) {
                            env = sustainLvl
                            ampStage = AMP_SUSTAIN
                        }
                    }
                }
                AMP_SUSTAIN -> {
                    env = sustainLvl
                }
                AMP_RELEASE -> {
                    env *= releaseMul
                    if (env < com.example.audio.FastDspMath.VOICE_KILL_EPS) {
                        env = 0f
                        ampStage = AMP_IDLE
                        voiceActive = false
                    }
                }
                else -> {
                    env = 0f
                    voiceActive = false
                }
            }
            ampLevel = env

            // 2. Portamento Glide + MPE Pitch Bend + Fast Polynomial Pitch Envelope (zero per-sample pow!)
            currentPitchNote += (targetPitchNote - currentPitchNote) * glideCoeff
            mpeBendSmoothed += (mpeBendTarget - mpeBendSmoothed) * 0.015f

            var pitchEnvSemis = 0f
            if (pitchEnvActive) {
                val u = (pitchEnvElapsedSec / pitchDecaySec).coerceIn(0f, 1f)
                if (u >= 1f) {
                    pitchEnvActive = false
                    lastPitchNorm = 0f
                } else {
                    val b = 1f - u
                    val b2 = b * b
                    val b3 = b2 * b
                    val b4 = b2 * b2
                    val e = pitchShapeExp.coerceIn(1f, 4f)
                    val shaped = when {
                        e <= 2f -> b + (b2 - b) * (e - 1f)
                        e <= 3f -> b2 + (b3 - b2) * (e - 2f)
                        else -> b3 + (b4 - b3) * (e - 3f)
                    }
                    pitchEnvSemis = pitchAmt * shaped
                    lastPitchNorm = shaped
                    pitchEnvElapsedSec += invSrF
                }
            } else {
                lastPitchNorm = 0f
            }

            val totalMidiNote = currentPitchNote + subOctSemis + fineSemis + pitchBendSemitones + mpeBendSmoothed + pitchEnvSemis
            val freqHz = com.example.audio.FastDspMath.midiToFreqFast(totalMidiNote)
                .coerceIn(18f, sampleRate * 0.42f)
            lastFreqHz = freqHz

            // 3. Advance phase in [0.0, 2.0) so Sub-Octave (0.5x) & 2nd Harmonic (2.0x) are 100% phase-locked
            val phaseInc = freqHz * invSr
            val subRaw = Aura808Math.evalSubWave(wave, subPhase)

            // X-Sub Harmonic Layer (phase-locked to subPhase via 4096-pt LUT, zero sin())
            var xSubRaw = 0f
            if (xSubLevel > 0.002f) {
                val phF = subPhase.toFloat()
                xSubRaw = when (xSubMode) {
                    Aura808XSubMode.OCT_DOWN -> com.example.audio.FastDspMath.fastSin01(phF * 0.5f)
                    Aura808XSubMode.HARMONIC_2ND -> com.example.audio.FastDspMath.fastSin01(phF * 2f)
                    Aura808XSubMode.OCT_AND_2ND -> {
                        com.example.audio.FastDspMath.fastSin01(phF * 0.5f) * 0.60f +
                            com.example.audio.FastDspMath.fastSin01(phF * 2f) * 0.45f
                    }
                }
            }

            subPhase += phaseInc
            if (subPhase >= 2.0) subPhase -= 2.0

            // 4. Procedural Click / Transient Layer
            val clickRaw = if (clickLevel > 0.002f) {
                clickEngine.nextSample(clickType, clickTone) * clickLevel * 0.85f
            } else {
                0f
            }

            // Combine Sub + X-Sub (shaped by Amp Env) + Transient Click
            val bodySample = (subRaw * subLevel + xSubRaw * xSubLevel * 0.55f) * env
            var sig = (bodySample + clickRaw) * (0.45f + 0.55f * voiceVelocity)

            // Seamless 0.6ms retrigger anti-click crossfade (preserves exact phase-0 start!)
            if (declickRemaining > 0) {
                val frac = declickRemaining.toFloat() / DECLICK_SAMPLES.toFloat()
                sig = sig * (1f - frac) + declickStartSample * frac
                declickRemaining--
            }
            lastPostVoiceSample = sig

            // 5. Split-Band 7-Mode Distortion / Saturation
            sig = distortion.process(
                input = sig,
                mode = driveMode,
                drive = drive,
                toneNorm = driveTone,
                mix = driveMix,
                subProtectNorm = subProtect
            )

            // 6. Resonant ZDF Lowpass Filter
            if (pLpfCutoff < 0.99f || lpfRes > 0.02f) {
                sig = lowpass.process(sig, lpfCutoffHz, lpfRes)
            }

            // 7. 65 Hz Chest-Punch EQ
            sig = punchEq.process(sig, punchEqAmt)

            // 8. Final DC Blocker (~18 Hz) to protect subwoofers & prevent reverb crackle
            val dcOut = com.example.audio.FastDspMath.flushDenormal(sig - outDcPrevIn + 0.9974f * outDcPrevOut)
            outDcPrevIn = sig
            outDcPrevOut = dcOut
            sig = dcOut

            // 9. Output Clipper ("Clip Slam" for Blown Out of Mix loudness without harsh wraparound)
            val preClip = sig * clipPreGain
            val absPre = abs(preClip)
            if (absPre > clipThreshold) {
                val excess = (absPre - clipThreshold)
                val clipRatio = (excess / clipThreshold).coerceIn(0f, 1f)
                if (clipRatio > maxClipAmt) maxClipAmt = clipRatio
                val sign = if (preClip >= 0f) 1f else -1f
                val knee = 0.08f * (1f - clipperSlam * 0.78f)
                sig = sign * (clipThreshold + knee * com.example.audio.FastDspMath.fastTanh(excess / knee.coerceAtLeast(0.015f)))
            } else {
                sig = preClip
            }

            // Final master gain & transparent headroom limiter (calibrated for clean layering with chords!)
            val outSample = Aura808Math.softLimit(sig * clipMakeup * masterGain * 0.62f)
            val clean = if (outSample.isFinite()) outSample else 0f

            // Strictly mono-centered sub-bass output into stereo bus
            left[i] += clean
            right[i] += clean

            if (scratchIdx < SCRATCH_SIZE) {
                scopeScratch[scratchIdx++] = clean
            }
        }

        // Push live telemetry to UI oscilloscope bus (zero allocations)
        Aura808ScopeBus.pushFromBlock(
            monoBlock = scopeScratch,
            frames = scratchIdx,
            freqHz = if (voiceActive) lastFreqHz else 0f,
            pitchEnvNorm = if (voiceActive) lastPitchNorm else 0f,
            ampEnv = if (voiceActive) ampLevel else 0f,
            clipAmt = maxClipAmt
        )
    }
}
