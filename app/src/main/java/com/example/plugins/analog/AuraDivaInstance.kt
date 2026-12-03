package com.example.plugins.analog

import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lock-free, zero-allocation live audio scope snapshot bus shared between [AuraDivaInstance]
 * (audio thread writer) and [DivaOscilloscopeCanvas] (Compose UI reader).
 */
object AuraDivaScopeBus {
    const val SCOPE_POINTS = 128
    private val buffer = FloatArray(SCOPE_POINTS)
    private val revision = AtomicInteger(0)
    @Volatile var peakLevel: Float = 0f
        private set

    fun pushFromBlock(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        // Find a rising zero-crossing for rock-solid triggered oscilloscope display
        var start = 0
        val searchLimit = (frames - SCOPE_POINTS).coerceAtLeast(0)
        for (i in 1 until searchLimit) {
            val prev = (left[i - 1] + right[i - 1]) * 0.5f
            val curr = (left[i] + right[i]) * 0.5f
            if (prev <= 0f && curr > 0f) {
                start = i
                break
            }
        }
        var peak = 0f
        val step = if (frames - start >= SCOPE_POINTS * 2) 2 else 1
        for (i in 0 until SCOPE_POINTS) {
            val idx = (start + i * step).coerceAtMost(frames - 1)
            val s = ((left[idx] + right[idx]) * 0.5f).coerceIn(-1.2f, 1.2f)
            val clean = if (s.isFinite()) s else 0f
            buffer[i] = clean
            val a = abs(clean)
            if (a > peak) peak = a
        }
        peakLevel = peakLevel * 0.72f + peak * 0.28f
        revision.incrementAndGet()
    }

    fun readInto(dst: FloatArray): Int {
        val n = minOf(dst.size, SCOPE_POINTS)
        for (i in 0 until n) {
            dst[i] = buffer[i]
        }
        return revision.get()
    }
}

/**
 * Flagship Vintage Virtual-Analog Synthesizer Plugin (`aura_diva`) inspired by
 * u-he Diva / Minimoog / Roland Juno-60 / Korg MS-20 / TB-303.
 */
object AuraDivaPlugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_DIVA,
        name = "AuraDiva",
        shortDescription = "Тёплый винтажный VA-синтезатор (Diva / Minimoog / Juno-60): 3 PolyBLEP VCO, 5 легендарных фильтров, Vintage Drift, Juno BBD Chorus и XY-пэд",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "ANALOG",
        accentColor = 0xFFF59E0BL,
        supportsExternalLibraries = false,
        supportedExtensions = emptyList(),
        parameters = AuraDivaParams.allSpecs,
        quickTileParamIds = listOf(
            AuraDivaParams.CUTOFF,
            AuraDivaParams.RESONANCE,
            AuraDivaParams.VINTAGE,
            AuraDivaParams.CHORUS_MODE
        ),
        presets = AuraDivaPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraDivaInstance(sampleRate)
}

/**
 * RT-safe 12-voice Virtual-Analog Synthesizer engine.
 *
 * Guarantees:
 * - Zero object allocations inside [renderStereo].
 * - 3 band-limited PolyBLEP VCOs with PWM, Hard Sync (`Osc 2 → Osc 1`), Cross-Mod FM (`Osc 3 → Pitch / Filter`),
 *   Sub-oscillator (`Sine`/`Square`, `-1/-2` oct), and Pink/White Analog Noise.
 * - Per-voice `Vintage / Drift` component tolerances + slow analog drift (`0.08..0.25 Hz`) + stereo voice spread.
 * - 5 authentic per-voice analog filters: Moog Ladder, Juno OTA + HPF, MS-20 Korg-35, TB-303 Diode, Formant `A→U`.
 * - 2 Exponential RC Envelopes + 2 LFOs with BPM Sync & Delay/Fade-in (`0..1.5 s`).
 * - Post-mix Juno-60 BBD Chorus (`OFF / I / II / I+II`), Analog Warmth, and BPM-synced Vintage Tape Delay.
 */
class AuraDivaInstance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_DIVA

    companion object {
        private const val MAX_VOICES = 6
        private const val CONTROL_BLOCK = 32
        private const val TWO_PI = (2.0 * PI).toFloat()
        private const val INV_12 = 1f / 12f
        private const val INV_1200 = 1f / 1200f

        // Deterministic fixed hardware component tolerances per voice slot (like vintage analog voice cards)
        private val VOICE_PITCH_TOL_CENTS = floatArrayOf(
            -9.4f, 6.2f, -4.8f, 11.3f, -7.6f, 5.1f, -10.8f, 8.5f, -5.3f, 9.7f, -6.9f, 4.4f
        )
        private val VOICE_CUTOFF_TOL_FRAC = floatArrayOf(
            0.055f, -0.042f, 0.031f, -0.068f, 0.049f, -0.036f, 0.072f, -0.051f, 0.038f, -0.062f, 0.044f, -0.033f
        )
        private val VOICE_PAN_BASE = floatArrayOf(
            -0.72f, 0.68f, -0.35f, 0.42f, -0.88f, 0.84f, -0.18f, 0.24f, -0.58f, 0.56f, -0.45f, 0.48f
        )
        private val VOICE_DRIFT_RATE_HZ = floatArrayOf(
            0.09f, 0.14f, 0.19f, 0.11f, 0.23f, 0.16f, 0.08f, 0.21f, 0.13f, 0.17f, 0.25f, 0.12f
        )
        private const val MIDI_TABLE_OFFSET = 12
        private const val MIDI_TABLE_SIZE = 161
        private val MIDI_FREQ_TABLE = FloatArray(MIDI_TABLE_SIZE) { idx ->
            val midi = idx - MIDI_TABLE_OFFSET
            (440.0 * 2.0.pow((midi - 69) / 12.0)).toFloat()
        }
    }

    private val invSampleRate = 1f / sampleRate.coerceAtLeast(8000f)

    // Pre-allocated 12-voice pool + block-rate voice pan arrays (strictly zero allocations inside renderStereo)
    private val voices = Array(MAX_VOICES) { DivaVoice(it, sampleRate) }
    private val voicePanL = FloatArray(MAX_VOICES)
    private val voicePanR = FloatArray(MAX_VOICES)
    private var voiceAgeCounter = 0L

    // Pre-allocated held-note stack for Mono / Legato note priority
    private val heldNotes = IntArray(16)
    private val heldVelocities = FloatArray(16)
    private var heldNoteCount = 0
    private var lastMonoPitch = 60f

    // Performance / host state
    @Volatile private var pitchBendSemitones = 0f
    @Volatile private var sustainPressed = false
    @Volatile private var tuningOffsetCents = 0f
    @Volatile private var hostBpm = 120.0

    // Vintage stereo FX units (pre-allocated)
    private val junoChorus = JunoBbdChorus(sampleRate)
    private val vintageFx = DivaVintageFxSection(sampleRate)

    // Output DC blocker states
    private var dcPrevInL = 0f
    private var dcPrevOutL = 0f
    private var dcPrevInR = 0f
    private var dcPrevOutR = 0f

    // ==================== ATOMIC-SAFE PARAMETER CACHE ====================
    @Volatile private var pVoiceMode = 0
    @Volatile private var pUnisonVoices = 3
    @Volatile private var pUnisonDetune = 0.28f
    @Volatile private var pGlideMs = 0f
    @Volatile private var pVintage = 0.35f
    @Volatile private var pVoiceSpread = 0.45f
    @Volatile private var pMasterGain = 0.85f

    // Osc 1..3
    @Volatile private var pOsc1Wave = DivaOscWave.SAW
    @Volatile private var pOsc1Oct = 0
    @Volatile private var pOsc1Semi = 0
    @Volatile private var pOsc1Fine = 0f
    @Volatile private var pOsc1Level = 0.85f
    @Volatile private var pOsc1Pw = 0.50f

    @Volatile private var pOsc2Wave = DivaOscWave.PULSE
    @Volatile private var pOsc2Oct = 0
    @Volatile private var pOsc2Semi = 0
    @Volatile private var pOsc2Fine = 7f
    @Volatile private var pOsc2Level = 0.65f
    @Volatile private var pOsc2Pw = 0.45f

    @Volatile private var pOsc3Wave = DivaOscWave.TRIANGLE
    @Volatile private var pOsc3Oct = -1
    @Volatile private var pOsc3Semi = 0
    @Volatile private var pOsc3Fine = 0f
    @Volatile private var pOsc3Level = 0.0f
    @Volatile private var pOsc3Pw = 0.50f

    // Sync / FM / Sub / Noise
    @Volatile private var pHardSync = false
    @Volatile private var pFmPitch = 0f
    @Volatile private var pFmFilter = 0f
    @Volatile private var pSubWave = DivaSubWave.SINE
    @Volatile private var pSubOct = -1
    @Volatile private var pSubLevel = 0.30f
    @Volatile private var pNoiseType = DivaNoiseType.PINK
    @Volatile private var pNoiseLevel = 0f

    // Filter
    @Volatile private var pFilterModel = DivaFilterModel.MOOG_LADDER
    @Volatile private var pCutoff = AuraDivaParams.hzToCutoffNorm(1100f)
    @Volatile private var pResonance = 0.22f
    @Volatile private var pFilterDrive = 0.18f
    @Volatile private var pFilterEnvAmt = 0.35f
    @Volatile private var pFilterKeyTrack = 0.35f
    @Volatile private var pFilterVel = 0.25f
    @Volatile private var pJunoHpf = 1
    @Volatile private var pJunoSlope12 = false

    // Envelopes
    @Volatile private var pAmpA = 0.012f
    @Volatile private var pAmpD = 0.45f
    @Volatile private var pAmpS = 0.80f
    @Volatile private var pAmpR = 0.35f

    @Volatile private var pFltA = 0.008f
    @Volatile private var pFltD = 0.40f
    @Volatile private var pFltS = 0.25f
    @Volatile private var pFltR = 0.30f

    // LFO 1 & 2
    @Volatile private var pLfo1Shape = DivaLfoShape.SINE
    @Volatile private var pLfo1Rate = 0.55f
    @Volatile private var pLfo1Sync = false
    @Volatile private var pLfo1SyncDiv = 2
    @Volatile private var pLfo1Delay = 0f
    @Volatile private var pLfo1Target = DivaLfoTarget.NONE
    @Volatile private var pLfo1Amt = 0f

    @Volatile private var pLfo2Shape = DivaLfoShape.SINE
    @Volatile private var pLfo2Rate = 5.2f
    @Volatile private var pLfo2Sync = false
    @Volatile private var pLfo2SyncDiv = 4
    @Volatile private var pLfo2Delay = 0f
    @Volatile private var pLfo2Target = DivaLfoTarget.NONE
    @Volatile private var pLfo2Amt = 0f

    // FX
    @Volatile private var pChorusMode = DivaChorusMode.I
    @Volatile private var pWarmth = 0.22f
    @Volatile private var pDelayMix = 0f
    @Volatile private var pDelayFeedback = 0.36f
    @Volatile private var pDelayDiv = 2

    // Smoothed global cutoff & resonance to prevent zipper clicks while dragging XY pad
    private var smoothCutoff = pCutoff
    private var smoothResonance = pResonance
    private var smoothDrive = pFilterDrive

    // Global LFO 1 & 2 free-running phase + S&H state
    private var lfo1Phase = 0f
    private var lfo2Phase = 0f
    private var lfo1ShValue = 0f
    private var lfo2ShValue = 0f
    private var lfoRngState = 0x5A17D1BA

    override fun setPitchBend(semitones: Float) {
        pitchBendSemitones = semitones.coerceIn(-12f, 12f)
    }

    override fun setSustain(pressed: Boolean) {
        val wasPressed = sustainPressed
        sustainPressed = pressed
        if (wasPressed && !pressed) {
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.active && v.sustained && !v.keyHeld) {
                    v.sustained = false
                    v.ampEnv.gateOff()
                    v.fltEnv.gateOff()
                }
            }
        }
    }

    override fun setTuningOffsetCents(cents: Float) {
        tuningOffsetCents = cents.coerceIn(-200f, 200f)
    }

    override fun setBpm(bpm: Double) {
        if (bpm.isFinite()) hostBpm = bpm.coerceIn(40.0, 260.0)
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraDivaParams.VOICE_MODE -> pVoiceMode = value.roundToInt().coerceIn(0, 3)
            AuraDivaParams.UNISON_VOICES -> pUnisonVoices = value.roundToInt().coerceIn(2, 5)
            AuraDivaParams.UNISON_DETUNE -> pUnisonDetune = value.coerceIn(0f, 1f)
            AuraDivaParams.GLIDE_MS -> pGlideMs = value.coerceIn(0f, 500f)
            AuraDivaParams.VINTAGE -> pVintage = value.coerceIn(0f, 1f)
            AuraDivaParams.VOICE_SPREAD -> pVoiceSpread = value.coerceIn(0f, 1f)
            AuraDivaParams.MASTER_GAIN -> pMasterGain = value.coerceIn(0f, 1.5f)

            AuraDivaParams.OSC1_WAVE -> pOsc1Wave = DivaOscWave.fromParam(value)
            AuraDivaParams.OSC1_OCT -> pOsc1Oct = value.roundToInt().coerceIn(-2, 2)
            AuraDivaParams.OSC1_SEMI -> pOsc1Semi = value.roundToInt().coerceIn(-12, 12)
            AuraDivaParams.OSC1_FINE -> pOsc1Fine = value.coerceIn(-50f, 50f)
            AuraDivaParams.OSC1_LEVEL -> pOsc1Level = value.coerceIn(0f, 1f)
            AuraDivaParams.OSC1_PW -> pOsc1Pw = value.coerceIn(0.05f, 0.95f)

            AuraDivaParams.OSC2_WAVE -> pOsc2Wave = DivaOscWave.fromParam(value)
            AuraDivaParams.OSC2_OCT -> pOsc2Oct = value.roundToInt().coerceIn(-2, 2)
            AuraDivaParams.OSC2_SEMI -> pOsc2Semi = value.roundToInt().coerceIn(-12, 12)
            AuraDivaParams.OSC2_FINE -> pOsc2Fine = value.coerceIn(-50f, 50f)
            AuraDivaParams.OSC2_LEVEL -> pOsc2Level = value.coerceIn(0f, 1f)
            AuraDivaParams.OSC2_PW -> pOsc2Pw = value.coerceIn(0.05f, 0.95f)

            AuraDivaParams.OSC3_WAVE -> pOsc3Wave = DivaOscWave.fromParam(value)
            AuraDivaParams.OSC3_OCT -> pOsc3Oct = value.roundToInt().coerceIn(-2, 2)
            AuraDivaParams.OSC3_SEMI -> pOsc3Semi = value.roundToInt().coerceIn(-12, 12)
            AuraDivaParams.OSC3_FINE -> pOsc3Fine = value.coerceIn(-50f, 50f)
            AuraDivaParams.OSC3_LEVEL -> pOsc3Level = value.coerceIn(0f, 1f)
            AuraDivaParams.OSC3_PW -> pOsc3Pw = value.coerceIn(0.05f, 0.95f)

            AuraDivaParams.HARD_SYNC -> pHardSync = value >= 0.5f
            AuraDivaParams.FM_PITCH -> pFmPitch = value.coerceIn(0f, 1f)
            AuraDivaParams.FM_FILTER -> pFmFilter = value.coerceIn(0f, 1f)
            AuraDivaParams.SUB_WAVE -> pSubWave = DivaSubWave.fromParam(value)
            AuraDivaParams.SUB_OCT -> pSubOct = value.roundToInt().coerceIn(-2, -1)
            AuraDivaParams.SUB_LEVEL -> pSubLevel = value.coerceIn(0f, 1f)
            AuraDivaParams.NOISE_TYPE -> pNoiseType = DivaNoiseType.fromParam(value)
            AuraDivaParams.NOISE_LEVEL -> pNoiseLevel = value.coerceIn(0f, 1f)

            AuraDivaParams.FILTER_MODEL -> pFilterModel = DivaFilterModel.fromParam(value)
            AuraDivaParams.CUTOFF -> pCutoff = value.coerceIn(0f, 1f)
            AuraDivaParams.RESONANCE -> pResonance = value.coerceIn(0f, 0.96f)
            AuraDivaParams.FILTER_DRIVE -> pFilterDrive = value.coerceIn(0f, 1f)
            AuraDivaParams.FILTER_ENV_AMT -> pFilterEnvAmt = value.coerceIn(-1f, 1f)
            AuraDivaParams.FILTER_KEY_TRACK -> pFilterKeyTrack = value.coerceIn(0f, 1f)
            AuraDivaParams.FILTER_VEL -> pFilterVel = value.coerceIn(0f, 1f)
            AuraDivaParams.JUNO_HPF -> pJunoHpf = value.roundToInt().coerceIn(0, 3)
            AuraDivaParams.JUNO_SLOPE_12 -> pJunoSlope12 = value >= 0.5f

            AuraDivaParams.AMP_A -> pAmpA = value.coerceIn(0.001f, 4.0f)
            AuraDivaParams.AMP_D -> pAmpD = value.coerceIn(0.004f, 5.0f)
            AuraDivaParams.AMP_S -> pAmpS = value.coerceIn(0f, 1f)
            AuraDivaParams.AMP_R -> pAmpR = value.coerceIn(0.005f, 5.0f)

            AuraDivaParams.FLT_A -> pFltA = value.coerceIn(0.001f, 4.0f)
            AuraDivaParams.FLT_D -> pFltD = value.coerceIn(0.004f, 5.0f)
            AuraDivaParams.FLT_S -> pFltS = value.coerceIn(0f, 1f)
            AuraDivaParams.FLT_R -> pFltR = value.coerceIn(0.005f, 5.0f)

            AuraDivaParams.LFO1_SHAPE -> pLfo1Shape = DivaLfoShape.fromParam(value)
            AuraDivaParams.LFO1_RATE -> pLfo1Rate = value.coerceIn(0.05f, 20f)
            AuraDivaParams.LFO1_SYNC -> pLfo1Sync = value >= 0.5f
            AuraDivaParams.LFO1_SYNC_DIV -> pLfo1SyncDiv = value.roundToInt().coerceIn(0, 6)
            AuraDivaParams.LFO1_DELAY -> pLfo1Delay = value.coerceIn(0f, 1.5f)
            AuraDivaParams.LFO1_TARGET -> pLfo1Target = DivaLfoTarget.fromParam(value)
            AuraDivaParams.LFO1_AMT -> pLfo1Amt = value.coerceIn(-1f, 1f)

            AuraDivaParams.LFO2_SHAPE -> pLfo2Shape = DivaLfoShape.fromParam(value)
            AuraDivaParams.LFO2_RATE -> pLfo2Rate = value.coerceIn(0.05f, 20f)
            AuraDivaParams.LFO2_SYNC -> pLfo2Sync = value >= 0.5f
            AuraDivaParams.LFO2_SYNC_DIV -> pLfo2SyncDiv = value.roundToInt().coerceIn(0, 6)
            AuraDivaParams.LFO2_DELAY -> pLfo2Delay = value.coerceIn(0f, 1.5f)
            AuraDivaParams.LFO2_TARGET -> pLfo2Target = DivaLfoTarget.fromParam(value)
            AuraDivaParams.LFO2_AMT -> pLfo2Amt = value.coerceIn(-1f, 1f)

            AuraDivaParams.CHORUS_MODE -> pChorusMode = DivaChorusMode.fromParam(value)
            AuraDivaParams.WARMTH -> pWarmth = value.coerceIn(0f, 1f)
            AuraDivaParams.DELAY_MIX -> pDelayMix = value.coerceIn(0f, 1f)
            AuraDivaParams.DELAY_FEEDBACK -> pDelayFeedback = value.coerceIn(0f, 0.85f)
            AuraDivaParams.DELAY_DIV -> pDelayDiv = value.roundToInt().coerceIn(0, 4)
        }
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        val clamped = semitoneOffset.coerceIn(-48f, 48f)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active && v.noteId == noteId) {
                v.mpeBendTarget = clamped
            }
        }
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        val vel = velocity.coerceIn(0.05f, 1f)
        val mode = DivaVoiceMode.entries[pVoiceMode.coerceIn(0, 3)]

        when (mode) {
            DivaVoiceMode.MONO, DivaVoiceMode.LEGATO -> {
                val hadHeld = heldNoteCount > 0
                pushHeldNote(pitch, vel)
                val v = voices[0]
                val retrigger = (mode == DivaVoiceMode.MONO) || !hadHeld || !v.active
                val startPitch = if (pGlideMs > 1f && (hadHeld || v.active)) v.currentPitch else pitch.toFloat()
                if (retrigger) {
                    v.start(
                        noteId = noteId,
                        note = pitch,
                        velocity = vel,
                        startPitch = startPitch,
                        unisonDetuneCents = 0f,
                        unisonPan = 0f,
                        gainScale = 1f,
                        age = ++voiceAgeCounter,
                        resetPhases = !v.active
                    )
                } else {
                    // Smooth legato glide without retriggering envelopes
                    v.noteId = noteId
                    v.note = pitch
                    v.targetPitch = pitch.toFloat()
                    v.velocity = vel
                    v.keyHeld = true
                    v.sustained = false
                    v.mpeBendTarget = 0f
                }
                lastMonoPitch = pitch.toFloat()
                // Silence any leftover poly voices cleanly
                for (i in 1 until MAX_VOICES) {
                    if (voices[i].active) {
                        voices[i].keyHeld = false
                        voices[i].sustained = false
                        voices[i].ampEnv.gateOff()
                        voices[i].fltEnv.gateOff()
                    }
                }
            }

            DivaVoiceMode.UNISON -> {
                val count = pUnisonVoices.coerceIn(2, 5)
                val hadHeld = heldNoteCount > 0
                pushHeldNote(pitch, vel)
                val spreadMaxCents = 4f + pUnisonDetune * 28f
                val gainScale = 1f / kotlin.math.sqrt(count.toDouble()).toFloat()
                val glideStart = if (pGlideMs > 1f && hadHeld) lastMonoPitch else pitch.toFloat()
                val isLegatoGlide = hadHeld && pGlideMs > 1f

                // Use dedicated unison slots 0 until count for tight mono-lead/bass unison
                for (u in 0 until count) {
                    val norm = if (count == 1) 0f else (u.toFloat() / (count - 1).toFloat()) * 2f - 1f
                    val detune = norm * spreadMaxCents
                    val pan = norm * (0.25f + pVoiceSpread * 0.70f)
                    val v = voices[u]
                    if (isLegatoGlide && v.active) {
                        v.noteId = noteId
                        v.note = pitch
                        v.targetPitch = pitch.toFloat()
                        v.velocity = vel
                        v.keyHeld = true
                        v.sustained = false
                        v.mpeBendTarget = 0f
                        v.unisonDetuneCents = detune
                        v.unisonPan = pan
                        v.gainScale = gainScale
                    } else {
                        v.start(
                            noteId = noteId,
                            note = pitch,
                            velocity = vel,
                            startPitch = if (v.active && pGlideMs > 1f) v.currentPitch else glideStart,
                            unisonDetuneCents = detune,
                            unisonPan = pan,
                            gainScale = gainScale,
                            age = ++voiceAgeCounter,
                            resetPhases = !v.active
                        )
                    }
                }
                for (i in count until MAX_VOICES) {
                    if (voices[i].active) {
                        voices[i].keyHeld = false
                        voices[i].sustained = false
                        voices[i].ampEnv.gateOff()
                        voices[i].fltEnv.gateOff()
                    }
                }
                lastMonoPitch = pitch.toFloat()
            }

            DivaVoiceMode.POLY -> {
                // Re-use same noteId (or same pitch if noteId == 0) or steal oldest/quietest voice
                val slot = allocatePolyVoice(noteId, pitch)
                val startPitch = if (pGlideMs > 1f) lastMonoPitch else pitch.toFloat()
                slot.start(
                    noteId = noteId,
                    note = pitch,
                    velocity = vel,
                    startPitch = startPitch,
                    unisonDetuneCents = 0f,
                    unisonPan = 0f,
                    gainScale = 0.72f,
                    age = ++voiceAgeCounter,
                    resetPhases = !slot.active
                )
                lastMonoPitch = pitch.toFloat()
            }
        }
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        val mode = DivaVoiceMode.entries[pVoiceMode.coerceIn(0, 3)]
        when (mode) {
            DivaVoiceMode.MONO, DivaVoiceMode.LEGATO, DivaVoiceMode.UNISON -> {
                removeHeldNote(pitch)
                if (heldNoteCount > 0) {
                    // Glide back to previous held note
                    val prevNote = heldNotes[heldNoteCount - 1]
                    val prevVel = heldVelocities[heldNoteCount - 1]
                    val limit = if (mode == DivaVoiceMode.UNISON) pUnisonVoices.coerceIn(2, 5) else 1
                    for (i in 0 until limit) {
                        val v = voices[i]
                        if (v.active) {
                            v.note = prevNote
                            v.targetPitch = prevNote.toFloat()
                            v.velocity = prevVel
                            if (mode == DivaVoiceMode.MONO) {
                                v.ampEnv.gateOn(retrigger = true)
                                v.fltEnv.gateOn(retrigger = true)
                            }
                        }
                    }
                    lastMonoPitch = prevNote.toFloat()
                } else {
                    val limit = if (mode == DivaVoiceMode.UNISON) pUnisonVoices.coerceIn(2, 5) else 1
                    for (i in 0 until limit) {
                        val v = voices[i]
                        if (v.active) {
                            v.keyHeld = false
                            if (sustainPressed) {
                                v.sustained = true
                            } else {
                                v.ampEnv.gateOff()
                                v.fltEnv.gateOff()
                            }
                        }
                    }
                }
            }

            DivaVoiceMode.POLY -> {
                for (i in 0 until MAX_VOICES) {
                    val v = voices[i]
                    val matches = if (noteId != 0L) v.noteId == noteId else v.note == pitch
                    if (v.active && matches && v.keyHeld) {
                        v.keyHeld = false
                        if (sustainPressed) {
                            v.sustained = true
                        } else {
                            v.ampEnv.gateOff()
                            v.fltEnv.gateOff()
                        }
                    }
                }
            }
        }
    }

    override fun allNotesOff() {
        heldNoteCount = 0
        sustainPressed = false
        for (i in 0 until MAX_VOICES) {
            voices[i].reset()
        }
        junoChorus.reset()
        vintageFx.reset()
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in 0 until MAX_VOICES) {
            if (voices[i].active) c++
        }
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        val n = minOf(frames, left.size, right.size)
        for (i in 0 until n) {
            left[i] = 0f
            right[i] = 0f
        }

        // Snapshot volatile params once per block (zero allocations)
        val vintage = pVintage
        val voiceSpread = pVoiceSpread
        val glideMs = pGlideMs
        val ctrlRate = sampleRate / CONTROL_BLOCK.toFloat()
        val glideCtrlCoeff = if (glideMs <= 0.5f) 1f else {
            (1f - com.example.audio.FastDspMath.fastExp(-1f / ((glideMs * 0.001f) * ctrlRate * 0.25f))).coerceIn(0.002f, 1f)
        }

        val osc1Wave = pOsc1Wave
        val osc1SemiTotal = pOsc1Oct * 12f + pOsc1Semi + pOsc1Fine * 0.01f
        val osc1Lvl = pOsc1Level
        val osc1PwBase = pOsc1Pw

        val osc2Wave = pOsc2Wave
        val osc2SemiTotal = pOsc2Oct * 12f + pOsc2Semi + pOsc2Fine * 0.01f
        val osc2Lvl = pOsc2Level
        val osc2PwBase = pOsc2Pw

        val osc3Wave = pOsc3Wave
        val osc3SemiTotal = pOsc3Oct * 12f + pOsc3Semi + pOsc3Fine * 0.01f
        val osc3Lvl = pOsc3Level
        val osc3PwBase = pOsc3Pw

        val hardSync = pHardSync
        val fmPitch = pFmPitch
        val fmFilter = pFmFilter
        val subWave = pSubWave
        val subSemi = pSubOct * 12f
        val subLvl = pSubLevel
        val noiseType = pNoiseType
        val noiseLvl = pNoiseLevel

        val filterModel = pFilterModel
        val targetCutoff = pCutoff
        val targetRes = pResonance
        val targetDrive = pFilterDrive
        val fltEnvAmt = pFilterEnvAmt
        val fltKeyTrack = pFilterKeyTrack
        val fltVelAmt = pFilterVel
        val junoHpf = pJunoHpf
        val junoSlope12 = pJunoSlope12

        // Precompute control-rate (32-sample) RC envelope coefficients once per block
        val ampAtkCoeff = AnalogExpEnv.calcAttackCoeff(pAmpA, ctrlRate)
        val ampDecCoeff = AnalogExpEnv.calcDecayCoeff(pAmpD, ctrlRate)
        val ampS = pAmpS
        val ampRelCoeff = AnalogExpEnv.calcReleaseCoeff(pAmpR, ctrlRate)
        val fltAtkCoeff = AnalogExpEnv.calcAttackCoeff(pFltA, ctrlRate)
        val fltDecCoeff = AnalogExpEnv.calcDecayCoeff(pFltD, ctrlRate)
        val fltS = pFltS
        val fltRelCoeff = AnalogExpEnv.calcReleaseCoeff(pFltR, ctrlRate)

        val lfo1Hz = computeLfoHz(pLfo1Rate, pLfo1Sync, pLfo1SyncDiv)
        val lfo2Hz = computeLfoHz(pLfo2Rate, pLfo2Sync, pLfo2SyncDiv)
        val lfo1Shape = pLfo1Shape
        val lfo2Shape = pLfo2Shape
        val lfo1Delay = pLfo1Delay
        val lfo2Delay = pLfo2Delay
        val lfo1Target = pLfo1Target
        val lfo2Target = pLfo2Target
        val lfo1Amt = pLfo1Amt
        val lfo2Amt = pLfo2Amt

        val globalPitchOffset = pitchBendSemitones + tuningOffsetCents * 0.01f
        val needOsc3 = osc3Lvl > 0.001f || fmPitch > 0.001f || fmFilter > 0.001f
        val needOsc1 = osc1Lvl > 0.001f || hardSync
        val needOsc2 = osc2Lvl > 0.001f
        val needSub = subLvl > 0.001f
        val needNoise = noiseLvl > 0.001f
        val hasFmPitch = fmPitch > 0.001f
        val hasFmFilter = fmFilter > 0.001f
        val ctrlParamSmooth = 0.11f // ~6ms smoothing at control rate

        var anyVoiceActive = false
        for (vIdx in 0 until MAX_VOICES) {
            val v = voices[vIdx]
            if (v.active) {
                anyVoiceActive = true
                val pan = (v.unisonPan + v.voicePanBase * vintage * voiceSpread * 0.65f).coerceIn(-0.95f, 0.95f)
                val panAngle = (pan + 1f) * 0.7853982f // 0 .. pi/2
                voicePanL[vIdx] = com.example.audio.FastDspMath.fastCosRad(panAngle)
                voicePanR[vIdx] = com.example.audio.FastDspMath.fastSinRad(panAngle)
            }
        }

        if (anyVoiceActive) {
            var offset = 0
            while (offset < n) {
                val subLen = minOf(CONTROL_BLOCK, n - offset)
                val invSubLen = 1f / subLen.toFloat()
                val subSec = subLen * invSampleRate

                // 1. Control-rate parameter smoothing & global LFOs (once per 32 samples!)
                smoothCutoff += (targetCutoff - smoothCutoff) * ctrlParamSmooth
                smoothResonance += (targetRes - smoothResonance) * ctrlParamSmooth
                smoothDrive += (targetDrive - smoothDrive) * ctrlParamSmooth

                lfo1Phase += lfo1Hz * subSec
                if (lfo1Phase >= 1f) {
                    lfo1Phase -= kotlin.math.floor(lfo1Phase)
                    lfo1ShValue = nextLfoRandom()
                }
                lfo2Phase += lfo2Hz * subSec
                if (lfo2Phase >= 1f) {
                    lfo2Phase -= kotlin.math.floor(lfo2Phase)
                    lfo2ShValue = nextLfoRandom()
                }
                val lfo1Raw = evalLfo(lfo1Shape, lfo1Phase, lfo1ShValue)
                val lfo2Raw = evalLfo(lfo2Shape, lfo2Phase, lfo2ShValue)

                // 2. Render each active voice across the 32-sample sub-block (cache-friendly voice-outer loop!)
                for (vIdx in 0 until MAX_VOICES) {
                    val v = voices[vIdx]
                    if (!v.active) continue

                    // Control-rate envelopes with smooth per-sample linear ramp across subLen
                    val prevAmpEnv = v.ampEnv.level
                    val nextAmpEnv = v.ampEnv.nextFast(ampAtkCoeff, ampDecCoeff, ampS, ampRelCoeff)
                    if (!v.ampEnv.isActive() && prevAmpEnv < com.example.audio.FastDspMath.VOICE_KILL_EPS) {
                        v.active = false
                        continue
                    }
                    val fltEnvVal = v.fltEnv.nextFast(fltAtkCoeff, fltDecCoeff, fltS, fltRelCoeff)

                    // LFO delay & targets
                    v.noteAgeSec += subSec
                    val lfo1Fade = if (lfo1Delay <= 0.002f) 1f else (v.noteAgeSec / lfo1Delay).coerceIn(0f, 1f)
                    val lfo2Fade = if (lfo2Delay <= 0.002f) 1f else (v.noteAgeSec / lfo2Delay).coerceIn(0f, 1f)
                    val lfo1Val = lfo1Raw * lfo1Amt * lfo1Fade
                    val lfo2Val = lfo2Raw * lfo2Amt * lfo2Fade

                    var modPitchSemi = 0f
                    var modCutoff = 0f
                    var modPwm = 0f
                    var modAmp = 0f

                    when (lfo1Target) {
                        DivaLfoTarget.PITCH -> modPitchSemi += lfo1Val * 2.0f
                        DivaLfoTarget.CUTOFF -> modCutoff += lfo1Val * 0.45f
                        DivaLfoTarget.PWM -> modPwm += lfo1Val * 0.38f
                        DivaLfoTarget.AMP -> modAmp += lfo1Val * 0.45f
                        DivaLfoTarget.NONE -> Unit
                    }
                    when (lfo2Target) {
                        DivaLfoTarget.PITCH -> modPitchSemi += lfo2Val * 2.0f
                        DivaLfoTarget.CUTOFF -> modCutoff += lfo2Val * 0.45f
                        DivaLfoTarget.PWM -> modPwm += lfo2Val * 0.38f
                        DivaLfoTarget.AMP -> modAmp += lfo2Val * 0.45f
                        DivaLfoTarget.NONE -> Unit
                    }

                    // Control-rate Glide, MPE, and Vintage analog drift
                    if (glideCtrlCoeff >= 0.999f) {
                        v.currentPitch = v.targetPitch
                    } else {
                        v.currentPitch += (v.targetPitch - v.currentPitch) * glideCtrlCoeff
                    }
                    v.mpeBendSmooth += (v.mpeBendTarget - v.mpeBendSmooth) * mpeCtrlSmoothCoeff

                    v.driftPhase += v.driftRateHz * subSec
                    if (v.driftPhase >= 1f) v.driftPhase -= 1f
                    val slowDrift = com.example.audio.FastDspMath.fastSin01(v.driftPhase)
                    val vintagePitchCents = vintage * (v.pitchTolCents + slowDrift * 6.5f)
                    val vintageCutoffOffset = vintage * (v.cutoffTolFrac + slowDrift * 0.018f)

                    val baseMidi = v.currentPitch + globalPitchOffset + v.mpeBendSmooth + modPitchSemi +
                        (v.unisonDetuneCents + vintagePitchCents) * 0.01f

                    // Precompute oscillator phase increments ONCE per 32 samples!
                    val dt1Base = if (needOsc1) (midiToFreq(baseMidi + osc1SemiTotal) * invSampleRate).coerceIn(1e-6f, 0.48f) else 0f
                    val dt2 = if (needOsc2) (midiToFreq(baseMidi + osc2SemiTotal) * invSampleRate).coerceIn(1e-6f, 0.48f) else 0f
                    val dt3 = if (needOsc3) (midiToFreq(baseMidi + osc3SemiTotal) * invSampleRate).coerceIn(1e-6f, 0.48f) else 0f
                    val dtSub = if (needSub) (midiToFreq(baseMidi + subSemi) * invSampleRate).coerceIn(1e-6f, 0.45f) else 0f

                    val pw1 = (osc1PwBase + modPwm).coerceIn(0.06f, 0.94f)
                    val pw2 = (osc2PwBase + modPwm).coerceIn(0.06f, 0.94f)
                    val pw3 = (osc3PwBase + modPwm).coerceIn(0.06f, 0.94f)

                    // Update filter coefficients ONCE per 32 samples (or with audio-rate FM approx)
                    val keyTrackOffset = ((v.currentPitch - 60f) * INV_12) * fltKeyTrack * 0.14f
                    val velOffset = (v.velocity - 0.5f) * fltVelAmt * 0.36f
                    val baseCutoffNorm = (smoothCutoff +
                        fltEnvVal * fltEnvAmt * 0.68f +
                        keyTrackOffset +
                        velOffset +
                        modCutoff +
                        vintageCutoffOffset).coerceIn(0f, 1f)
                    v.filter.updateControlCoeffs(filterModel, baseCutoffNorm, smoothResonance, smoothDrive, junoSlope12)

                    val ampMod = (1f + modAmp).coerceIn(0.15f, 1.5f)
                    val voiceGainBase = (0.42f + 0.58f * v.velocity) * v.gainScale * ampMod
                    val panL = voicePanL[vIdx]
                    val panR = voicePanR[vIdx]

                    var curEnv = prevAmpEnv
                    val envStep = (nextAmpEnv - prevAmpEnv) * invSubLen

                    for (s in 0 until subLen) {
                        var osc3Sample = 0f
                        if (needOsc3) {
                            osc3Sample = PolyBlepMath.renderWave(osc3Wave, v.p3, dt3, pw3)
                            v.p3 += dt3
                            if (v.p3 >= 1f) v.p3 -= 1f
                        }

                        var osc1Sample = 0f
                        var osc1Wrapped = false
                        var osc1WrapFrac = 0f
                        if (needOsc1) {
                            // Fast linear FM approximation avoids per-sample pitch table lookups
                            val dt1 = if (hasFmPitch) {
                                (dt1Base * (1f + osc3Sample * fmPitch * 0.85f)).coerceIn(1e-6f, 0.48f)
                            } else {
                                dt1Base
                            }
                            if (osc1Lvl > 0.001f) {
                                osc1Sample = PolyBlepMath.renderWave(osc1Wave, v.p1, dt1, pw1)
                            }
                            v.p1 += dt1
                            if (v.p1 >= 1f) {
                                v.p1 -= 1f
                                osc1Wrapped = true
                                osc1WrapFrac = v.p1 / dt1
                            }
                        }

                        var osc2Sample = 0f
                        if (needOsc2) {
                            if (hardSync && osc1Wrapped) {
                                v.p2 = (osc1WrapFrac * dt2).coerceIn(0f, 0.999f)
                            }
                            osc2Sample = PolyBlepMath.renderWave(osc2Wave, v.p2, dt2, pw2)
                            v.p2 += dt2
                            if (v.p2 >= 1f) v.p2 -= 1f
                        }

                        var subSample = 0f
                        if (needSub) {
                            subSample = if (subWave == DivaSubWave.SINE) {
                                PolyBlepMath.sine(v.pSub)
                            } else {
                                PolyBlepMath.pulse(v.pSub, dtSub, 0.5f)
                            }
                            v.pSub += dtSub
                            if (v.pSub >= 1f) v.pSub -= 1f
                        }

                        var noiseSample = 0f
                        if (needNoise) {
                            noiseSample = if (noiseType == DivaNoiseType.PINK) v.nextPinkNoise() else v.nextWhiteNoise()
                        }

                        val oscMix = (osc1Sample * osc1Lvl +
                            osc2Sample * osc2Lvl +
                            osc3Sample * osc3Lvl +
                            subSample * subLvl +
                            noiseSample * noiseLvl) * 0.34f

                        // Lightweight audio-rate filter FM injection when enabled (zero trig)
                        val fltIn = if (hasFmFilter) oscMix + osc3Sample * fmFilter * 0.28f else oscMix
                        val filtered = v.filter.processSampleCached(fltIn, filterModel, junoHpf, junoSlope12)

                        val outSample = filtered * (curEnv * voiceGainBase)
                        curEnv += envStep

                        val idx = offset + s
                        left[idx] += outSample * panL
                        right[idx] += outSample * panR
                    }

                    if (!v.ampEnv.isActive()) {
                        v.active = false
                    }
                }

                offset += subLen
            }
        }

        // ==================== VINTAGE 80s FX CHAIN ====================
        // 1. Authentic Juno-60 BBD Stereo Chorus (OFF / I / II / I+II)
        junoChorus.processStereo(left, right, n, pChorusMode)

        // 2. Analog Warmth + Vintage BPM-Synced Tape Delay
        vintageFx.processWarmthAndDelay(
            left = left,
            right = right,
            frames = n,
            warmth = pWarmth,
            delayMix = pDelayMix,
            delayFeedback = pDelayFeedback,
            delayDivIndex = pDelayDiv,
            bpm = hostBpm
        )

        // 3. Master Gain (-6 dB poly headroom scaling) + DC Blocker + Transparent Soft-Knee Limiter (>0.85)
        val gain = pMasterGain * 0.52f
        for (i in 0 until n) {
            val rawL = left[i]
            val rawR = right[i]

            val dcL = flushDenormal(rawL - dcPrevInL + 0.996f * dcPrevOutL)
            dcPrevInL = rawL
            dcPrevOutL = dcL

            val dcR = flushDenormal(rawR - dcPrevInR + 0.996f * dcPrevOutR)
            dcPrevInR = rawR
            dcPrevOutR = dcR

            val finalL = com.example.audio.FastDspMath.softKneeLimit085(dcL * gain)
            val finalR = com.example.audio.FastDspMath.softKneeLimit085(dcR * gain)
            left[i] = if (finalL.isFinite()) finalL else 0f
            right[i] = if (finalR.isFinite()) finalR else 0f
        }

        // Publish zero-alloc oscilloscope snapshot for UI
        AuraDivaScopeBus.pushFromBlock(left, right, n)
    }

    private val mpeCtrlSmoothCoeff: Float = (1.0 - kotlin.math.exp(-CONTROL_BLOCK.toDouble() / (0.003 * sampleRate.toDouble()))).toFloat().coerceIn(0.05f, 1f)

    private fun allocatePolyVoice(noteId: Long, note: Int): DivaVoice {
        // 1. Re-use exact same noteId (or same pitch if noteId == 0) if still active
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active && ((noteId != 0L && v.noteId == noteId) || (noteId == 0L && v.note == note))) return v
        }
        // 2. Free slot
        for (i in 0 until MAX_VOICES) {
            if (!voices[i].active) return voices[i]
        }
        // 3. Smart stealing: prefer quietest releasing voice first, else quietest/oldest active voice
        var bestIdx = 0
        var bestScore = Float.MAX_VALUE
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            val releasingPenalty = if (!v.keyHeld || v.ampEnv.isReleasing()) 0f else 10f
            val score = releasingPenalty + v.ampEnv.level * 2f + (v.age.toFloat() * 1e-6f)
            if (score < bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return voices[bestIdx]
    }

    private fun pushHeldNote(pitch: Int, velocity: Float) {
        removeHeldNote(pitch)
        if (heldNoteCount < heldNotes.size) {
            heldNotes[heldNoteCount] = pitch
            heldVelocities[heldNoteCount] = velocity
            heldNoteCount++
        } else {
            for (i in 1 until heldNotes.size) {
                heldNotes[i - 1] = heldNotes[i]
                heldVelocities[i - 1] = heldVelocities[i]
            }
            heldNotes[heldNotes.lastIndex] = pitch
            heldVelocities[heldVelocities.lastIndex] = velocity
        }
    }

    private fun removeHeldNote(pitch: Int) {
        var write = 0
        for (i in 0 until heldNoteCount) {
            if (heldNotes[i] != pitch) {
                heldNotes[write] = heldNotes[i]
                heldVelocities[write] = heldVelocities[i]
                write++
            }
        }
        heldNoteCount = write
    }

    private fun computeLfoHz(rateHz: Float, sync: Boolean, divIdx: Int): Float {
        if (!sync) return rateHz.coerceIn(0.05f, 20f)
        val beats = AuraDivaParams.SYNC_DIV_BEATS[divIdx.coerceIn(0, AuraDivaParams.SYNC_DIV_BEATS.lastIndex)]
        val bps = (hostBpm / 60.0).toFloat()
        return (bps / beats).coerceIn(0.05f, 32f)
    }

    private fun evalLfo(shape: DivaLfoShape, phase: Float, shVal: Float): Float = when (shape) {
        DivaLfoShape.SINE -> com.example.audio.FastDspMath.fastSin01(phase)
        DivaLfoShape.TRIANGLE -> 1f - 4f * abs(phase - 0.5f)
        DivaLfoShape.SAW -> 2f * phase - 1f
        DivaLfoShape.SQUARE -> if (phase < 0.5f) 1f else -1f
        DivaLfoShape.SAMPLE_HOLD -> shVal
    }

    private fun nextLfoRandom(): Float {
        var x = lfoRngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        lfoRngState = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }

    private fun fastSin01(phase01: Float): Float {
        val t = if (phase01 < 0.5f) phase01 * 2f else (phase01 - 0.5f) * 2f
        val raw = if (phase01 < 0.5f) 4f * t * (1f - t) else -4f * t * (1f - t)
        return 0.225f * (raw * abs(raw) - raw) + raw
    }

    private fun midiToFreq(midi: Float): Float {
        val clamped = midi.coerceIn(-12f, 136f)
        val shifted = clamped + MIDI_TABLE_OFFSET
        val idx = shifted.toInt().coerceIn(0, MIDI_TABLE_SIZE - 2)
        val frac = shifted - idx
        val u = frac * 0.057762265f
        val mult = 1f + u * (1f + u * (0.5f + u * 0.16666667f))
        return MIDI_FREQ_TABLE[idx] * mult
    }

    /**
     * Pre-allocated analog voice card (zero heap allocations at runtime).
     */
    private class DivaVoice(slotIndex: Int, sampleRate: Float) {
        val pitchTolCents: Float = VOICE_PITCH_TOL_CENTS[slotIndex % VOICE_PITCH_TOL_CENTS.size]
        val cutoffTolFrac: Float = VOICE_CUTOFF_TOL_FRAC[slotIndex % VOICE_CUTOFF_TOL_FRAC.size]
        val voicePanBase: Float = VOICE_PAN_BASE[slotIndex % VOICE_PAN_BASE.size]
        val driftRateHz: Float = VOICE_DRIFT_RATE_HZ[slotIndex % VOICE_DRIFT_RATE_HZ.size]
        var driftPhase: Float = (slotIndex * 0.27f) % 1f

        var active: Boolean = false
        var keyHeld: Boolean = false
        var sustained: Boolean = false
        var noteId: Long = 0L
        var note: Int = 60
        var targetPitch: Float = 60f
        var currentPitch: Float = 60f
        var mpeBendTarget: Float = 0f
        var mpeBendSmooth: Float = 0f
        var velocity: Float = 0.8f
        var unisonDetuneCents: Float = 0f
        var unisonPan: Float = 0f
        var gainScale: Float = 1f
        var age: Long = 0L
        var noteAgeSec: Float = 0f

        // Oscillator phases
        var p1: Float = 0f
        var p2: Float = 0.17f
        var p3: Float = 0.31f
        var pSub: Float = 0f

        // Per-voice filter & exponential envelopes
        val filter = DivaFilterCore(sampleRate)
        val ampEnv = AnalogExpEnv(sampleRate)
        val fltEnv = AnalogExpEnv(sampleRate)

        // Per-voice Pink/White noise RNG (Paul Kellet 7-pole pinking filter)
        private var rngState: Int = 0x13579BDF + slotIndex * 7919
        private var b0 = 0f
        private var b1 = 0f
        private var b2 = 0f
        private var b3 = 0f
        private var b4 = 0f
        private var b5 = 0f
        private var b6 = 0f

        fun start(
            noteId: Long,
            note: Int,
            velocity: Float,
            startPitch: Float,
            unisonDetuneCents: Float,
            unisonPan: Float,
            gainScale: Float,
            age: Long,
            resetPhases: Boolean
        ) {
            this.active = true
            this.keyHeld = true
            this.sustained = false
            this.noteId = noteId
            this.note = note
            this.targetPitch = note.toFloat()
            this.currentPitch = startPitch
            this.mpeBendTarget = 0f
            this.mpeBendSmooth = 0f
            this.velocity = velocity
            this.unisonDetuneCents = unisonDetuneCents
            this.unisonPan = unisonPan
            this.gainScale = gainScale
            this.age = age
            this.noteAgeSec = 0f
            if (resetPhases) {
                // Free-running analog-like initial phase offset avoids harsh phase-locking
                p1 = ((age * 0.137f) % 1f)
                p2 = ((age * 0.293f + 0.33f) % 1f)
                p3 = ((age * 0.419f + 0.61f) % 1f)
                pSub = 0f
                filter.reset()
            }
            ampEnv.gateOn(retrigger = true)
            fltEnv.gateOn(retrigger = true)
        }

        fun reset() {
            active = false
            keyHeld = false
            sustained = false
            noteId = 0L
            mpeBendTarget = 0f
            mpeBendSmooth = 0f
            noteAgeSec = 0f
            ampEnv.reset()
            fltEnv.reset()
            filter.reset()
        }

        fun nextWhiteNoise(): Float {
            var x = rngState
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            rngState = x
            return ((x and 0xFFFF) / 32767.5f) - 1f
        }

        fun nextPinkNoise(): Float {
            val white = nextWhiteNoise()
            b0 = 0.99886f * b0 + white * 0.0555179f
            b1 = 0.99332f * b1 + white * 0.0750759f
            b2 = 0.96900f * b2 + white * 0.1538520f
            b3 = 0.86650f * b3 + white * 0.3104856f
            b4 = 0.55000f * b4 + white * 0.5329522f
            b5 = -0.7616f * b5 - white * 0.0168980f
            val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f) * 0.16f
            b6 = white * 0.115926f
            return pink.coerceIn(-1f, 1f)
        }
    }
}
