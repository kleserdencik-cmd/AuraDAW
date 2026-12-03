package com.example.plugins.wavetable

import com.example.audio.FastDspMath
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Flagship Wavetable Synthesizer Plugin (`aura_wave`) inspired by Vital / Serum 2.
 * Pure Kotlin, RT-safe, zero-allocation audio loop, `.vital` & `.wav` support.
 */
object AuraWavePlugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_WAVE,
        name = "AuraWave",
        shortDescription = "Wavetable-синтезатор (Vital / Serum): 2 Mip-Map осциллятора, ZDF SVF, 64-pt LFO, .vital / .wav",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "WAVETABLE",
        accentColor = 0xFF38BDF8L,
        supportsExternalLibraries = true,
        supportedExtensions = listOf("vital", "wav"),
        parameters = AuraWaveParams.paramSpecs,
        quickTileParamIds = listOf(
            AuraWaveParams.OSC1_POS,
            AuraWaveParams.CUTOFF,
            AuraWaveParams.LFO1_MOD,
            AuraWaveParams.ENV1_REL
        ),
        presets = AuraWavePresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraWaveInstance(sampleRate)
}

/**
 * RT-safe 12-voice Wavetable Synthesizer engine.
 *
 * Guarantees:
 * - Zero object allocations inside [renderStereo] (all 12 voices, unison phase arrays, LFO curves,
 *   mod matrix arrays, and Hyper/Dimension delay lines are pre-allocated on construction).
 * - Band-limited 8-level mip-mapped wavetable playback (2048 samples/frame, up to 64 frames).
 * - Cytomic Zero-Delay Feedback SVF (LP12 / LP24 2-stage / BP12 / HP12 / Notch) with internal drive.
 * - Guaranteed finite output (DC blocker + soft ceiling + NaN/Infinity guard).
 */
class AuraWaveInstance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_WAVE

    companion object {
        private const val MAX_VOICES = 8
        private const val MAX_UNISON = 7
        private const val HYPER_BUF_SIZE = 2048
        private const val HYPER_BUF_MASK = HYPER_BUF_SIZE - 1
        private const val DIM_BUF_SIZE = 512
        private const val DIM_BUF_MASK = DIM_BUF_SIZE - 1
        private const val MIDI_TABLE_OFFSET = 12
        private const val MIDI_TABLE_SIZE = 161
        private val MIDI_FREQ_TABLE = FloatArray(MIDI_TABLE_SIZE) { idx ->
            val midi = idx - MIDI_TABLE_OFFSET
            (440.0 * 2.0.pow((midi - 69) / 12.0)).toFloat()
        }
        private val assetLoaderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "AuraWave-AssetLoader").apply { isDaemon = true }
        }
    }

    private val invSampleRate = 1f / sampleRate.coerceAtLeast(8000f)

    // Pre-allocated voice pool (ZERO allocations in renderStereo)
    private val voices = Array(MAX_VOICES) { WaveVoice(it) }
    private var voiceAgeCounter = 0L

    // Mono legato note stack (pre-allocated)
    private val heldNotes = IntArray(16)
    private var heldNoteCount = 0
    private var lastMonoPitch = 60f

    // Global performance state
    @Volatile private var pitchBendSemitones = 0f
    @Volatile private var sustainPressed = false
    @Volatile private var tuningOffsetCents = 0f
    @Volatile private var hostBpm = 120.0

    // Custom loaded wavetables (from `.vital` or `.wav` import)
    @Volatile private var customOsc1Table: MipMappedWavetable? = null
    @Volatile private var customOsc2Table: MipMappedWavetable? = null
    @Volatile private var loadedLibraryPath: String? = null

    // Global free-running LFO phases
    private var globalLfo1Phase = 0f
    private var globalLfo2Phase = 0f

    // Pre-allocated 64-point LFO curves (`0f..1f`)
    private val lfo1Curve = FloatArray(64)
    private val lfo2Curve = FloatArray(64)

    // Pre-allocated 6-slot Mod Matrix
    private val modSrc = IntArray(AuraWaveParams.MOD_SLOT_COUNT)
    private val modDst = IntArray(AuraWaveParams.MOD_SLOT_COUNT)
    private val modAmt = FloatArray(AuraWaveParams.MOD_SLOT_COUNT)

    // Pre-allocated unison spread helper arrays (computed once per block)
    private val osc1UniOffsets = FloatArray(MAX_UNISON)
    private val osc1UniPanL = FloatArray(MAX_UNISON)
    private val osc1UniPanR = FloatArray(MAX_UNISON)
    private val osc2UniOffsets = FloatArray(MAX_UNISON)
    private val osc2UniPanL = FloatArray(MAX_UNISON)
    private val osc2UniPanR = FloatArray(MAX_UNISON)

    // Pre-allocated Hyper / Dimension FX buffers
    private val hyperDelayL = FloatArray(HYPER_BUF_SIZE)
    private val hyperDelayR = FloatArray(HYPER_BUF_SIZE)
    private var hyperWriteIdx = 0
    private var hyperLfoPhase = 0f
    private val dimDelayL = FloatArray(DIM_BUF_SIZE)
    private val dimDelayR = FloatArray(DIM_BUF_SIZE)
    private var dimWriteIdx = 0

    // Output DC blocker state
    private var dcPrevInL = 0f
    private var dcPrevOutL = 0f
    private var dcPrevInR = 0f
    private var dcPrevOutR = 0f

    // Parameters (primitives for RT zero-boxing reads)
    @Volatile private var osc1On = true
    @Volatile private var osc1WtIdx = 0
    @Volatile private var osc1Pos = 0.28f
    @Volatile private var osc1Oct = 0
    @Volatile private var osc1Semi = 0
    @Volatile private var osc1Uni = 3
    @Volatile private var osc1Detune = 0.24f
    @Volatile private var osc1Spread = 0.72f
    @Volatile private var osc1WarpMode = 0
    @Volatile private var osc1Warp = 0f
    @Volatile private var osc1Level = 0.80f
    @Volatile private var osc1Pan = 0f

    @Volatile private var osc2On = true
    @Volatile private var osc2WtIdx = 1
    @Volatile private var osc2Pos = 0.45f
    @Volatile private var osc2Oct = 0
    @Volatile private var osc2Semi = 0
    @Volatile private var osc2Fine = 0f
    @Volatile private var osc2Uni = 2
    @Volatile private var osc2Detune = 0.18f
    @Volatile private var osc2Spread = 0.65f
    @Volatile private var osc2WarpMode = 0
    @Volatile private var osc2Warp = 0f
    @Volatile private var osc2Level = 0.42f
    @Volatile private var osc2Pan = 0f

    @Volatile private var subShape = 0
    @Volatile private var subOct = -1
    @Volatile private var subLevel = 0.28f
    @Volatile private var noiseType = 0
    @Volatile private var noiseLevel = 0.05f

    @Volatile private var fltType = 1
    @Volatile private var cutoffNorm = 0.72f
    @Volatile private var resonance = 0.22f
    @Volatile private var fltDrive = 0.18f
    @Volatile private var fltKeyTrack = 0.30f
    @Volatile private var fltEnv2Amt = 0.35f

    @Volatile private var env1Atk = 0.05f
    @Volatile private var env1Dec = 0.42f
    @Volatile private var env1Sus = 0.78f
    @Volatile private var env1Rel = 0.34f

    @Volatile private var env2Atk = 0.03f
    @Volatile private var env2Dec = 0.38f
    @Volatile private var env2Sus = 0.22f
    @Volatile private var env2Rel = 0.30f

    @Volatile private var lfo1Shape = 0
    @Volatile private var lfo1Sync = 1f
    @Volatile private var lfo1Rate = 0.43f
    @Volatile private var lfo1Trig = true
    @Volatile private var lfo1Mod = 0.32f

    @Volatile private var lfo2Shape = 1
    @Volatile private var lfo2Sync = 1f
    @Volatile private var lfo2Rate = 0.28f
    @Volatile private var lfo2Trig = false
    @Volatile private var lfo2Mod = 0.25f

    @Volatile private var monoMode = false
    @Volatile private var glideNorm = 0.08f

    @Volatile private var hyperMix = 0.24f
    @Volatile private var hyperDetune = 0.35f
    @Volatile private var hyperDim = 0.32f

    @Volatile private var distType = 0
    @Volatile private var distDrive = 0.18f
    @Volatile private var distMix = 0.16f

    @Volatile private var masterGain = 0.78f

    init {
        AuraWaveParams.fillLfoPresetCurve(0, lfo1Curve)
        AuraWaveParams.fillLfoPresetCurve(1, lfo2Curve)
        modSrc[0] = 1
        modDst[0] = 0
        modAmt[0] = 0.25f
        for ((k, v) in AuraWaveParams.defaultParams()) {
            setParameter(k, v)
        }
    }

    override fun setBpm(bpm: Double) {
        if (bpm.isFinite() && bpm > 20.0) {
            hostBpm = bpm.coerceIn(30.0, 300.0)
        }
    }

    override fun setPitchBend(semitones: Float) {
        if (semitones.isFinite()) pitchBendSemitones = semitones.coerceIn(-24f, 24f)
    }

    override fun setSustain(pressed: Boolean) {
        val wasPressed = sustainPressed
        sustainPressed = pressed
        if (wasPressed && !pressed) {
            for (v in voices) {
                if (v.active && v.sustained) {
                    v.sustained = false
                    v.release()
                }
            }
        }
    }

    override fun setTuningOffsetCents(cents: Float) {
        if (cents.isFinite()) tuningOffsetCents = cents.coerceIn(-200f, 200f)
    }

    override fun loadLibraryAsset(path: String?, bank: Int, preset: Int) {
        if (path == loadedLibraryPath) return
        loadedLibraryPath = path
        if (path.isNullOrBlank()) {
            customOsc1Table = null
            customOsc2Table = null
            return
        }
        assetLoaderExecutor.execute {
            applyLibraryFileSync(path)
        }
    }

    override fun loadLibraryAssetSync(path: String?, bank: Int, preset: Int) {
        if (path == loadedLibraryPath && (path == null || customOsc1Table != null)) return
        loadedLibraryPath = path
        if (path.isNullOrBlank()) {
            customOsc1Table = null
            customOsc2Table = null
            return
        }
        applyLibraryFileSync(path)
    }

    private fun applyLibraryFileSync(path: String) {
        val file = File(path)
        if (!file.exists() || !file.isFile) return
        val lower = path.lowercase()
        when {
            lower.endsWith(".wav") -> {
                val cached = AuraWavetableBank.getCustom(path)
                    ?: VitalPresetImporter.loadWavetableFromWavFile(file)?.also {
                        AuraWavetableBank.putCustom(path, it)
                    }
                if (cached != null) {
                    customOsc1Table = cached
                }
            }
            lower.endsWith(".vital") -> {
                val cached1 = AuraWavetableBank.getCustom("$path#osc1")
                val cached2 = AuraWavetableBank.getCustom("$path#osc2")
                if (cached1 != null || cached2 != null) {
                    customOsc1Table = cached1
                    customOsc2Table = cached2
                } else {
                    val res = VitalPresetImporter.importVitalFile(file)
                    if (res != null) {
                        customOsc1Table = res.osc1Table
                        customOsc2Table = res.osc2Table
                    }
                }
            }
        }
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AuraWaveParams.OSC1_ON -> osc1On = value >= 0.5f
            AuraWaveParams.OSC1_WT -> osc1WtIdx = value.roundToInt().coerceIn(0, AuraWavetableBank.BUILTIN_COUNT - 1)
            AuraWaveParams.OSC1_POS -> osc1Pos = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC1_OCT -> osc1Oct = value.roundToInt().coerceIn(-2, 2)
            AuraWaveParams.OSC1_SEMI -> osc1Semi = value.roundToInt().coerceIn(-12, 12)
            AuraWaveParams.OSC1_UNI -> osc1Uni = value.roundToInt().coerceIn(1, MAX_UNISON)
            AuraWaveParams.OSC1_DETUNE -> osc1Detune = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC1_SPREAD -> osc1Spread = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC1_WARP_MODE -> osc1WarpMode = value.roundToInt().coerceIn(0, 4)
            AuraWaveParams.OSC1_WARP -> osc1Warp = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC1_LEVEL -> osc1Level = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC1_PAN -> osc1Pan = value.coerceIn(-1f, 1f)

            AuraWaveParams.OSC2_ON -> osc2On = value >= 0.5f
            AuraWaveParams.OSC2_WT -> osc2WtIdx = value.roundToInt().coerceIn(0, AuraWavetableBank.BUILTIN_COUNT - 1)
            AuraWaveParams.OSC2_POS -> osc2Pos = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC2_OCT -> osc2Oct = value.roundToInt().coerceIn(-2, 2)
            AuraWaveParams.OSC2_SEMI -> osc2Semi = value.roundToInt().coerceIn(-12, 12)
            AuraWaveParams.OSC2_FINE -> osc2Fine = value.coerceIn(-50f, 50f)
            AuraWaveParams.OSC2_UNI -> osc2Uni = value.roundToInt().coerceIn(1, MAX_UNISON)
            AuraWaveParams.OSC2_DETUNE -> osc2Detune = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC2_SPREAD -> osc2Spread = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC2_WARP_MODE -> osc2WarpMode = value.roundToInt().coerceIn(0, 4)
            AuraWaveParams.OSC2_WARP -> osc2Warp = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC2_LEVEL -> osc2Level = value.coerceIn(0f, 1f)
            AuraWaveParams.OSC2_PAN -> osc2Pan = value.coerceIn(-1f, 1f)

            AuraWaveParams.SUB_SHAPE -> subShape = value.roundToInt().coerceIn(0, 3)
            AuraWaveParams.SUB_OCT -> subOct = value.roundToInt().coerceIn(-2, 0)
            AuraWaveParams.SUB_LEVEL -> subLevel = value.coerceIn(0f, 1f)
            AuraWaveParams.NOISE_TYPE -> noiseType = value.roundToInt().coerceIn(0, 2)
            AuraWaveParams.NOISE_LEVEL -> noiseLevel = value.coerceIn(0f, 1f)

            AuraWaveParams.FLT_TYPE -> fltType = value.roundToInt().coerceIn(0, 4)
            AuraWaveParams.CUTOFF -> cutoffNorm = value.coerceIn(0f, 1f)
            AuraWaveParams.RESONANCE -> resonance = value.coerceIn(0f, 0.96f)
            AuraWaveParams.FLT_DRIVE -> fltDrive = value.coerceIn(0f, 1f)
            AuraWaveParams.FLT_KEYTRACK -> fltKeyTrack = value.coerceIn(0f, 1f)
            AuraWaveParams.FLT_ENV2 -> fltEnv2Amt = value.coerceIn(-1f, 1f)

            AuraWaveParams.ENV1_ATK -> env1Atk = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV1_DEC -> env1Dec = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV1_SUS -> env1Sus = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV1_REL -> env1Rel = value.coerceIn(0f, 1f)

            AuraWaveParams.ENV2_ATK -> env2Atk = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV2_DEC -> env2Dec = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV2_SUS -> env2Sus = value.coerceIn(0f, 1f)
            AuraWaveParams.ENV2_REL -> env2Rel = value.coerceIn(0f, 1f)

            AuraWaveParams.LFO1_SHAPE -> {
                val idx = value.roundToInt().coerceIn(0, 6)
                lfo1Shape = idx
                if (idx < 6) AuraWaveParams.fillLfoPresetCurve(idx, lfo1Curve)
            }
            AuraWaveParams.LFO1_SYNC -> lfo1Sync = value.coerceIn(0f, 1f)
            AuraWaveParams.LFO1_RATE -> lfo1Rate = value.coerceIn(0f, 1f)
            AuraWaveParams.LFO1_TRIG -> lfo1Trig = value >= 0.5f
            AuraWaveParams.LFO1_MOD -> lfo1Mod = value.coerceIn(0f, 1f)

            AuraWaveParams.LFO2_SHAPE -> {
                val idx = value.roundToInt().coerceIn(0, 6)
                lfo2Shape = idx
                if (idx < 6) AuraWaveParams.fillLfoPresetCurve(idx, lfo2Curve)
            }
            AuraWaveParams.LFO2_SYNC -> lfo2Sync = value.coerceIn(0f, 1f)
            AuraWaveParams.LFO2_RATE -> lfo2Rate = value.coerceIn(0f, 1f)
            AuraWaveParams.LFO2_TRIG -> lfo2Trig = value >= 0.5f
            AuraWaveParams.LFO2_MOD -> lfo2Mod = value.coerceIn(0f, 1f)

            AuraWaveParams.MONO_MODE -> monoMode = value >= 0.5f
            AuraWaveParams.GLIDE -> glideNorm = value.coerceIn(0f, 1f)

            AuraWaveParams.HYPER_MIX -> hyperMix = value.coerceIn(0f, 1f)
            AuraWaveParams.HYPER_DETUNE -> hyperDetune = value.coerceIn(0f, 1f)
            AuraWaveParams.HYPER_DIM -> hyperDim = value.coerceIn(0f, 1f)

            AuraWaveParams.DIST_TYPE -> distType = value.roundToInt().coerceIn(0, 2)
            AuraWaveParams.DIST_DRIVE -> distDrive = value.coerceIn(0f, 1f)
            AuraWaveParams.DIST_MIX -> distMix = value.coerceIn(0f, 1f)

            AuraWaveParams.MASTER_GAIN -> masterGain = value.coerceIn(0f, 1f)

            else -> parseDynamicParam(paramId, value)
        }
    }

    private fun parseDynamicParam(paramId: String, value: Float) {
        // Mod matrix: mod1_src..mod6_amt
        if (paramId.startsWith("mod") && paramId.length >= 8) {
            val slot = paramId[3] - '1'
            if (slot in 0 until AuraWaveParams.MOD_SLOT_COUNT) {
                when {
                    paramId.endsWith("_src") -> modSrc[slot] = value.roundToInt().coerceIn(0, 4)
                    paramId.endsWith("_dst") -> modDst[slot] = value.roundToInt().coerceIn(0, 7)
                    paramId.endsWith("_amt") -> modAmt[slot] = value.coerceIn(-1f, 1f)
                }
                return
            }
        }
        // Custom drawable 64-point LFO curves: lfo1_p0..lfo1_p63 / lfo2_p0..lfo2_p63
        if (paramId.startsWith("lfo1_p")) {
            val idx = paramId.substring(6).toIntOrNull()
            if (idx != null && idx in 0 until 64) {
                lfo1Curve[idx] = value.coerceIn(0f, 1f)
            }
        } else if (paramId.startsWith("lfo2_p")) {
            val idx = paramId.substring(6).toIntOrNull()
            if (idx != null && idx in 0 until 64) {
                lfo2Curve[idx] = value.coerceIn(0f, 1f)
            }
        }
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        val clamped = semitoneOffset.coerceIn(-48f, 48f)
        for (v in voices) {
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
        val clampedPitch = pitch.coerceIn(0, 127)

        if (monoMode) {
            pushHeldNote(clampedPitch)
            val v = voices[0]
            val legato = v.active && v.gate
            // Quiet any extra poly voices when switching into mono
            for (i in 1 until MAX_VOICES) {
                if (voices[i].active) voices[i].release()
            }
            if (legato) {
                v.noteId = noteId
                v.note = clampedPitch
                v.targetMidi = clampedPitch.toFloat()
                v.velocity = vel
                v.sustained = false
                v.mpeBendTarget = 0f
            } else {
                val startMidi = if (glideNorm > 0.02f) lastMonoPitch else clampedPitch.toFloat()
                v.trigger(noteId, clampedPitch, startMidi, vel, ++voiceAgeCounter)
            }
            lastMonoPitch = clampedPitch.toFloat()
            return
        }

        // Polyphonic mode: reuse exact noteId (or same pitch when noteId == 0) or pick idle / oldest voice
        var chosen: WaveVoice? = null
        for (v in voices) {
            if (v.active && ((noteId != 0L && v.noteId == noteId) || (noteId == 0L && v.note == clampedPitch))) {
                chosen = v
                break
            }
        }
        if (chosen == null) {
            for (v in voices) {
                if (!v.active) {
                    chosen = v
                    break
                }
            }
        }
        if (chosen == null) {
            var oldest = voices[0]
            for (i in 1 until MAX_VOICES) {
                val cand = voices[i]
                if ((!cand.gate && oldest.gate) || (cand.gate == oldest.gate && cand.age < oldest.age)) {
                    oldest = cand
                }
            }
            chosen = oldest
        }
        val startMidi = if (glideNorm > 0.02f) lastMonoPitch else clampedPitch.toFloat()
        chosen.trigger(noteId, clampedPitch, startMidi, vel, ++voiceAgeCounter)
        lastMonoPitch = clampedPitch.toFloat()
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        val clampedPitch = pitch.coerceIn(0, 127)
        if (monoMode) {
            removeHeldNote(clampedPitch)
            val v = voices[0]
            if (heldNoteCount > 0) {
                val prevNote = heldNotes[heldNoteCount - 1]
                v.note = prevNote
                v.targetMidi = prevNote.toFloat()
                lastMonoPitch = prevNote.toFloat()
            } else if (v.active) {
                if (sustainPressed) v.sustained = true else v.release()
            }
            return
        }

        for (v in voices) {
            val matches = if (noteId != 0L) v.noteId == noteId else v.note == clampedPitch
            if (v.active && matches && v.gate) {
                if (sustainPressed) {
                    v.sustained = true
                } else {
                    v.release()
                }
            }
        }
    }

    override fun allNotesOff() {
        heldNoteCount = 0
        sustainPressed = false
        for (v in voices) {
            v.reset()
        }
    }

    override fun getActiveVoiceCount(): Int {
        var count = 0
        for (v in voices) if (v.active) count++
        return count
    }

    private fun pushHeldNote(pitch: Int) {
        removeHeldNote(pitch)
        if (heldNoteCount < heldNotes.size) {
            heldNotes[heldNoteCount++] = pitch
        } else {
            for (i in 0 until heldNotes.size - 1) heldNotes[i] = heldNotes[i + 1]
            heldNotes[heldNotes.size - 1] = pitch
        }
    }

    private fun removeHeldNote(pitch: Int) {
        var idx = -1
        for (i in 0 until heldNoteCount) {
            if (heldNotes[i] == pitch) {
                idx = i
                break
            }
        }
        if (idx >= 0) {
            for (i in idx until heldNoteCount - 1) heldNotes[i] = heldNotes[i + 1]
            heldNoteCount--
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val count = frames.coerceAtMost(minOf(left.size, right.size))
        if (count <= 0) return

        // Snapshot tables & rates once per block (zero allocations)
        val table1 = customOsc1Table ?: AuraWavetableBank.getBuiltin(osc1WtIdx)
        val table2 = customOsc2Table ?: AuraWavetableBank.getBuiltin(osc2WtIdx)

        val lfo1Inc = AuraWaveParams.lfoRateToHz(lfo1Sync, lfo1Rate, hostBpm) * invSampleRate
        val lfo2Inc = AuraWaveParams.lfoRateToHz(lfo2Sync, lfo2Rate, hostBpm) * invSampleRate

        val e1AtkStep = 1f / (AuraWaveParams.envNormToSec(env1Atk, 0.001f, 4f) * sampleRate)
        val e1DecStep = 1f / (AuraWaveParams.envNormToSec(env1Dec, 0.004f, 5f) * sampleRate)
        val e1RelStep = 1f / (AuraWaveParams.envNormToSec(env1Rel, 0.006f, 6f) * sampleRate)
        val e1Sus = env1Sus

        val e2AtkStep = 1f / (AuraWaveParams.envNormToSec(env2Atk, 0.001f, 4f) * sampleRate)
        val e2DecStep = 1f / (AuraWaveParams.envNormToSec(env2Dec, 0.004f, 5f) * sampleRate)
        val e2RelStep = 1f / (AuraWaveParams.envNormToSec(env2Rel, 0.006f, 6f) * sampleRate)
        val e2Sus = env2Sus

        val glideCoeff = if (glideNorm <= 0.005f) {
            1f
        } else {
            val glideSec = 0.005f + glideNorm * glideNorm * 0.85f
            (1f - exp((-1f / (glideSec * sampleRate)).toDouble()).toFloat()).coerceIn(0.0002f, 1f)
        }
        val mpeSmoothCoeff = (1.0 - exp(-1.0 / (0.003 * sampleRate.toDouble()))).toFloat().coerceIn(0.001f, 1f)

        val bendAndTuneSemis = pitchBendSemitones + tuningOffsetCents * 0.01f
        val osc1Transpose = osc1Oct * 12f + osc1Semi
        val osc2Transpose = osc2Oct * 12f + osc2Semi + osc2Fine * 0.01f
        val subTranspose = subOct * 12f

        // Check if any mod matrix slot actively uses LFO 1; if not, LFO1_MOD subtly drives Cutoff+Pos
        var hasExplicitLfo1Slot = false
        for (s in 0 until AuraWaveParams.MOD_SLOT_COUNT) {
            if (modSrc[s] == 1 && abs(modAmt[s]) > 0.005f) {
                hasExplicitLfo1Slot = true
                break
            }
        }

        // Precompute unison offsets & stereo pans ONCE per block for Osc 1 & Osc 2 (zero pow() in sample loop)
        val o1Uni = osc1Uni.coerceIn(1, MAX_UNISON)
        val o2Uni = osc2Uni.coerceIn(1, MAX_UNISON)
        fillUnisonArrays(o1Uni, osc1Detune, osc1Spread, osc1UniOffsets, osc1UniPanL, osc1UniPanR)
        fillUnisonArrays(o2Uni, osc2Detune, osc2Spread, osc2UniOffsets, osc2UniPanL, osc2UniPanR)
        val o1NormGain = 1f / kotlin.math.sqrt(o1Uni.toDouble()).toFloat()
        val o2NormGain = 1f / kotlin.math.sqrt(o2Uni.toDouble()).toFloat()

        // Pan gains for Osc 1 & Osc 2
        val o1PanL = ((1f - osc1Pan) * 0.5f).coerceIn(0f, 1f) * 1.414f
        val o1PanR = ((1f + osc1Pan) * 0.5f).coerceIn(0f, 1f) * 1.414f
        val o2PanL = ((1f - osc2Pan) * 0.5f).coerceIn(0f, 1f) * 1.414f
        val o2PanR = ((1f + osc2Pan) * 0.5f).coerceIn(0f, 1f) * 1.414f

        val hyperM = hyperMix
        val hyperD = hyperDetune
        val dimM = hyperDim
        val dType = distType
        val dDrive = distDrive
        val dMix = distMix
        val outGain = masterGain * 0.48f

        val anyActive = hasAnyActiveVoice()

        for (i in 0 until count) {
            // Advance global free-running LFOs
            globalLfo1Phase += lfo1Inc
            if (globalLfo1Phase >= 1f) globalLfo1Phase -= 1f
            globalLfo2Phase += lfo2Inc
            if (globalLfo2Phase >= 1f) globalLfo2Phase -= 1f

            var sumL = 0f
            var sumR = 0f

            if (anyActive) {
                for (vi in 0 until MAX_VOICES) {
                    val v = voices[vi]
                    if (!v.active) continue

                    // 1. Advance Envelopes
                    val ampEnv = v.stepEnv1(e1AtkStep, e1DecStep, e1Sus, e1RelStep)
                    if (!v.active) continue
                    val modEnv = v.stepEnv2(e2AtkStep, e2DecStep, e2Sus, e2RelStep)

                    // 2. Advance Voice LFOs
                    val lfo1Val = if (lfo1Trig) {
                        v.lfo1Phase += lfo1Inc
                        if (v.lfo1Phase >= 1f) v.lfo1Phase -= 1f
                        sampleLfoCurve(lfo1Curve, v.lfo1Phase)
                    } else {
                        sampleLfoCurve(lfo1Curve, globalLfo1Phase)
                    }
                    val lfo2Val = if (lfo2Trig) {
                        v.lfo2Phase += lfo2Inc
                        if (v.lfo2Phase >= 1f) v.lfo2Phase -= 1f
                        sampleLfoCurve(lfo2Curve, v.lfo2Phase)
                    } else {
                        sampleLfoCurve(lfo2Curve, globalLfo2Phase)
                    }

                    // Scale LFOs cleanly by their Depth control (0..1) so Mod Matrix amounts stay 1:1 exact
                    val lfo1Depth = lfo1Mod.coerceIn(0f, 1f)
                    val lfo2Depth = lfo2Mod.coerceIn(0f, 1f)
                    val lfo1Bipolar = (lfo1Val * 2f - 1f) * lfo1Depth
                    val lfo2Bipolar = (lfo2Val * 2f - 1f) * lfo2Depth

                    // 3. Evaluate 6-slot Mod Matrix (zero allocation)
                    var modOsc1Pos = 0f
                    var modOsc2Pos = 0f
                    var modOsc1Warp = 0f
                    var modCutoff = 0f
                    var modReso = 0f
                    var modPitch = 0f
                    var modPan = 0f
                    var modLevel = 0f
                    var modLevelGate = 1f

                    for (s in 0 until AuraWaveParams.MOD_SLOT_COUNT) {
                        val src = modSrc[s]
                        if (src == 0) continue
                        val amt = modAmt[s]
                        if (abs(amt) < 0.001f) continue
                        val dst = modDst[s]
                        if (dst == 7 && (src == 1 || src == 2)) {
                            // Rhythmic LFO -> Level gating (Stutter House / Tremolo) without clipping above 1.0
                            val lfoUni = if (src == 1) lfo1Val else lfo2Val
                            val depth = (abs(amt) * (if (src == 1) lfo1Depth else lfo2Depth)).coerceIn(0f, 1f)
                            val gated = if (amt >= 0f) {
                                (1f - depth) + depth * lfoUni
                            } else {
                                (1f - depth) + depth * (1f - lfoUni)
                            }
                            modLevelGate *= gated
                            continue
                        }
                        val srcSig = when (src) {
                            1 -> lfo1Bipolar
                            2 -> lfo2Bipolar
                            3 -> modEnv
                            4 -> v.velocity
                            else -> 0f
                        }
                        val delta = srcSig * amt
                        when (dst) {
                            0 -> modOsc1Pos += delta
                            1 -> modOsc2Pos += delta
                            2 -> modOsc1Warp += delta
                            3 -> modCutoff += delta
                            4 -> modReso += delta * 0.5f
                            5 -> {
                                // Env 2 -> Pitch gets a full 2-octave punch range (Log Drum / Montagem Funk / Slap);
                                // LFO -> Pitch stays in +/- 12 st range for smooth analog drift & vibrato.
                                modPitch += if (src == 3) delta * 24f else delta * 12f
                            }
                            6 -> modPan += delta
                            7 -> modLevel += delta
                        }
                    }

                    // Fallback musical routing when LFO1_MOD is turned up on quick tile with no explicit LFO1 slot
                    if (!hasExplicitLfo1Slot && lfo1Mod > 0.02f) {
                        modCutoff += (lfo1Val - 0.5f) * lfo1Mod * 0.35f
                        modOsc1Pos += (lfo1Val - 0.5f) * lfo1Mod * 0.25f
                    }

                    // 4. Glide & per-note MPE pitch smoothing (~3 ms)
                    v.currentMidi += (v.targetMidi - v.currentMidi) * glideCoeff
                    v.mpeBendSmooth += (v.mpeBendTarget - v.mpeBendSmooth) * mpeSmoothCoeff
                    val midiPitch = v.currentMidi + bendAndTuneSemis + v.mpeBendSmooth + modPitch

                    // 5. Render Osc 2 first (so FM 2 -> 1 can use Osc 2's audio-rate sample!)
                    var osc2L = 0f
                    var osc2R = 0f
                    var osc2FmSample = 0f
                    if (osc2On || (osc1On && osc1WarpMode == 4)) {
                        val f2 = midiToFreqFast(midiPitch + osc2Transpose)
                        val pos2 = (osc2Pos + modOsc2Pos).coerceIn(0f, 1f)
                        val warp2 = osc2Warp
                        val wMode2 = osc2WarpMode
                        for (u in 0 until o2Uni) {
                            val freqU = f2 * osc2UniOffsets[u]
                            val incU = (freqU * invSampleRate).coerceIn(0.00001f, 0.48f)
                            var p = v.osc2Phases[u] + incU
                            if (p >= 1f) p -= floor(p)
                            v.osc2Phases[u] = p
                            val warpedP = applyPhaseWarp(p, wMode2, warp2, 0f)
                            val smp = table2.sample(incU, pos2, warpedP)
                            if (u == 0) osc2FmSample = smp
                            osc2L += smp * osc2UniPanL[u]
                            osc2R += smp * osc2UniPanR[u]
                        }
                        if (osc2On) {
                            val g2 = osc2Level * o2NormGain
                            osc2L *= g2 * o2PanL
                            osc2R *= g2 * o2PanR
                        } else {
                            osc2L = 0f
                            osc2R = 0f
                        }
                    }

                    // 6. Render Osc 1
                    var osc1L = 0f
                    var osc1R = 0f
                    if (osc1On) {
                        val f1 = midiToFreqFast(midiPitch + osc1Transpose)
                        val pos1 = (osc1Pos + modOsc1Pos).coerceIn(0f, 1f)
                        val warp1 = (osc1Warp + modOsc1Warp).coerceIn(0f, 1f)
                        val wMode1 = osc1WarpMode
                        for (u in 0 until o1Uni) {
                            val freqU = f1 * osc1UniOffsets[u]
                            val incU = (freqU * invSampleRate).coerceIn(0.00001f, 0.48f)
                            var p = v.osc1Phases[u] + incU
                            if (p >= 1f) p -= floor(p)
                            v.osc1Phases[u] = p
                            val warpedP = applyPhaseWarp(p, wMode1, warp1, osc2FmSample)
                            val smp = table1.sample(incU, pos1, warpedP)
                            osc1L += smp * osc1UniPanL[u]
                            osc1R += smp * osc1UniPanR[u]
                        }
                        val g1 = osc1Level * o1NormGain
                        osc1L *= g1 * o1PanL
                        osc1R *= g1 * o1PanR
                    }

                    // 7. Sub Oscillator
                    var subSmp = 0f
                    if (subLevel > 0.001f) {
                        val fSub = midiToFreqFast(midiPitch + subTranspose)
                        var sp = v.subPhase + (fSub * invSampleRate).coerceIn(0.00001f, 0.45f)
                        if (sp >= 1f) sp -= 1f
                        v.subPhase = sp
                        subSmp = when (subShape) {
                            0 -> fastSin01(sp)
                            1 -> 1f - 4f * abs(sp - 0.5f)
                            2 -> 2f * sp - 1f
                            else -> if (sp < 0.5f) 1f else -1f
                        } * subLevel * 0.72f
                    }

                    // 8. Noise Generator (White / Paul Kellet Pink / Vinyl Dust)
                    var nSmp = 0f
                    if (noiseLevel > 0.001f) {
                        nSmp = v.nextNoise(noiseType) * noiseLevel * 0.48f
                    }

                    var vL = osc1L + osc2L + subSmp + nSmp
                    var vR = osc1R + osc2R + subSmp + nSmp

                    // 9. Cytomic ZDF SVF Filter with Drive, KeyTrack, Env2 & Mod (4-sample control-rate coeff cache)
                    val driveGain = 1f + fltDrive * 4.5f
                    if (fltDrive > 0.01f) {
                        vL = fastTanh(vL * driveGain)
                        vR = fastTanh(vR * driveGain)
                    }

                    if ((i and 31) == 0 || v.svfDirty) {
                        val keyTrackOffset = ((midiPitch - 60f) / 60f) * fltKeyTrack * 0.35f
                        val effCutNorm = (cutoffNorm + fltEnv2Amt * modEnv + modCutoff + keyTrackOffset).coerceIn(0.01f, 0.995f)
                        val effCutHz = 20f * FastDspMath.fastPow2(effCutNorm * 9.965784f)
                        val effReso = (resonance + modReso).coerceIn(0f, 0.96f)
                        val g = FastDspMath.fastTan((3.1415927f * effCutHz * invSampleRate).coerceIn(0.001f, 1.48f))
                        val k = (2f - 1.94f * effReso).coerceIn(0.06f, 2f)
                        val a1 = 1f / (1f + g * (g + k))
                        val a2 = g * a1
                        val a3 = g * a2
                        v.svfG = g
                        v.svfK = k
                        v.svfA1 = a1
                        v.svfA2 = a2
                        v.svfA3 = a3
                        v.svfDirty = false
                    }

                    vL = v.processSvfL(vL, fltType, v.svfG, v.svfK, v.svfA1, v.svfA2, v.svfA3)
                    vR = v.processSvfR(vR, fltType, v.svfG, v.svfK, v.svfA1, v.svfA2, v.svfA3)

                    // 10. Voice Amplitude, Velocity, LFO Gate & Mod Pan
                    val vGain = ampEnv * v.velocity * modLevelGate * (1f + modLevel * 0.65f).coerceIn(0.05f, 1.8f)
                    val pShift = modPan.coerceIn(-1f, 1f)
                    val panGainL = ((1f - pShift) * 0.5f).coerceIn(0f, 1f) * 1.414f
                    val panGainR = ((1f + pShift) * 0.5f).coerceIn(0f, 1f) * 1.414f

                    sumL += vL * vGain * panGainL
                    sumR += vR * vGain * panGainR
                }
            }

            // 11. Built-in Distortion FX (Soft Tube / Hard Clip / Wavefold)
            if (dMix > 0.005f) {
                val dry = 1f - dMix
                val wetL = applyDistortion(sumL, dType, dDrive)
                val wetR = applyDistortion(sumR, dType, dDrive)
                sumL = sumL * dry + wetL * dMix
                sumR = sumR * dry + wetR * dMix
            }

            // 12. Built-in Hyper / Dimension Stereo FX
            if (hyperM > 0.005f || dimM > 0.005f) {
                hyperDelayL[hyperWriteIdx] = sumL
                hyperDelayR[hyperWriteIdx] = sumR

                if (hyperM > 0.005f) {
                    hyperLfoPhase += (0.45f + hyperD * 2.2f) * invSampleRate
                    if (hyperLfoPhase >= 1f) hyperLfoPhase -= 1f
                    val lfoA = FastDspMath.fastSin01(hyperLfoPhase)
                    val lfoB = FastDspMath.fastSin01(hyperLfoPhase + 0.25f)
                    val depth = (12f + hyperD * 85f)
                    val baseDelay = 160f + hyperD * 140f

                    val tapL1 = readDelayLinear(hyperDelayL, hyperWriteIdx, baseDelay + lfoA * depth, HYPER_BUF_MASK)
                    val tapL2 = readDelayLinear(hyperDelayR, hyperWriteIdx, baseDelay * 1.27f - lfoB * depth, HYPER_BUF_MASK)
                    val tapR1 = readDelayLinear(hyperDelayR, hyperWriteIdx, baseDelay - lfoA * depth, HYPER_BUF_MASK)
                    val tapR2 = readDelayLinear(hyperDelayL, hyperWriteIdx, baseDelay * 1.31f + lfoB * depth, HYPER_BUF_MASK)

                    val wetL = (tapL1 + tapL2) * 0.5f
                    val wetR = (tapR1 + tapR2) * 0.5f
                    val dryH = 1f - hyperM * 0.45f
                    sumL = sumL * dryH + wetL * hyperM * 0.75f
                    sumR = sumR * dryH + wetR * hyperM * 0.75f
                }
                hyperWriteIdx = (hyperWriteIdx + 1) and HYPER_BUF_MASK

                if (dimM > 0.005f) {
                    val monoIn = (sumL + sumR) * 0.5f
                    val dTapL = dimDelayL[(dimWriteIdx - 173) and DIM_BUF_MASK]
                    val dTapR = dimDelayR[(dimWriteIdx - 241) and DIM_BUF_MASK]
                    dimDelayL[dimWriteIdx] = monoIn + dTapR * 0.28f
                    dimDelayR[dimWriteIdx] = monoIn - dTapL * 0.28f
                    dimWriteIdx = (dimWriteIdx + 1) and DIM_BUF_MASK
                    sumL += (dTapL - dTapR) * dimM * 0.34f
                    sumR += (dTapR - dTapL) * dimM * 0.34f
                }
            }

            // 13. DC Blocker + Soft Limiter + Finite Guard
            val dcL = sumL - dcPrevInL + 0.995f * dcPrevOutL
            dcPrevInL = sumL
            dcPrevOutL = if (dcL.isFinite()) dcL else 0f

            val dcR = sumR - dcPrevInR + 0.995f * dcPrevOutR
            dcPrevInR = sumR
            dcPrevOutR = if (dcR.isFinite()) dcR else 0f

            val finalL = FastDspMath.softKneeLimit085(dcPrevOutL * outGain)
            val finalR = FastDspMath.softKneeLimit085(dcPrevOutR * outGain)

            left[i] = if (finalL.isFinite()) finalL else 0f
            right[i] = if (finalR.isFinite()) finalR else 0f
        }
    }

    private fun hasAnyActiveVoice(): Boolean {
        for (v in voices) if (v.active) return true
        return false
    }

    private fun fillUnisonArrays(
        count: Int,
        detune: Float,
        spread: Float,
        offsetsOut: FloatArray,
        panLOut: FloatArray,
        panROut: FloatArray
    ) {
        if (count <= 1) {
            offsetsOut[0] = 1f
            panLOut[0] = 1f
            panROut[0] = 1f
            return
        }
        val maxSemis = detune * 0.65f // up to +/- 65 cents spread
        val half = (count - 1) * 0.5f
        for (u in 0 until count) {
            val norm = (u - half) / half // -1f..+1f
            val semiOff = norm * maxSemis
            offsetsOut[u] = 2.0.pow(semiOff / 12.0).toFloat()
            val p = norm * spread
            panLOut[u] = ((1f - p) * 0.5f).coerceIn(0.05f, 1f) * 1.414f
            panROut[u] = ((1f + p) * 0.5f).coerceIn(0.05f, 1f) * 1.414f
        }
    }

    private fun applyPhaseWarp(phase: Float, mode: Int, amount: Float, fmMod: Float): Float {
        if (mode == 0 || amount <= 0.001f) return phase
        return when (mode) {
            1 -> { // Bend +/- (rational curve — zero pow() calls on RT thread)
                val k = 1f + amount * 3.5f
                if (phase < 0.5f) {
                    val t = phase * 2f
                    0.5f * (t / (k - (k - 1f) * t))
                } else {
                    val u = 1f - (phase - 0.5f) * 2f
                    0.5f + 0.5f * (1f - u / (k - (k - 1f) * u))
                }
            }
            2 -> { // Sync
                val ratio = 1f + amount * 5.0f
                val scaled = phase * ratio
                scaled - floor(scaled)
            }
            3 -> { // PWM / Squeeze
                val split = (0.5f - amount * 0.42f).coerceIn(0.06f, 0.5f)
                if (phase < split) {
                    (phase / split) * 0.5f
                } else {
                    0.5f + ((phase - split) / (1f - split)) * 0.5f
                }
            }
            4 -> { // FM (Osc 2 -> Osc 1)
                val p = phase + fmMod * amount * 0.72f
                p - floor(p)
            }
            else -> phase
        }
    }

    private fun applyDistortion(x: Float, type: Int, drive: Float): Float {
        val gain = 1f + drive * 9.5f
        return when (type) {
            0 -> { // Soft Tube (asymmetric warm saturation)
                val shaped = x * gain + 0.14f * drive * x * x
                fastTanh(shaped) * 0.92f
            }
            1 -> { // Hard Clip
                (x * gain).coerceIn(-0.92f, 0.92f)
            }
            else -> { // Wavefold
                val folded = FastDspMath.fastSinRad(x * (1f + drive * 5.2f))
                FastDspMath.fastTanh(folded * 1.25f)
            }
        }
    }

    private fun sampleLfoCurve(curve: FloatArray, phase01: Float): Float {
        val pos = phase01.coerceIn(0f, 0.9999f) * 63f
        val i0 = pos.toInt().coerceIn(0, 62)
        val frac = pos - i0
        val v0 = curve[i0]
        val v1 = curve[i0 + 1]
        return v0 + (v1 - v0) * frac
    }

    private fun readDelayLinear(buf: FloatArray, writeIdx: Int, delaySamples: Float, mask: Int): Float {
        val d = delaySamples.coerceIn(1f, (mask - 2).toFloat())
        val readPos = writeIdx - d
        val i0 = floor(readPos).toInt()
        val frac = readPos - i0
        val s0 = buf[i0 and mask]
        val s1 = buf[(i0 + 1) and mask]
        return s0 + (s1 - s0) * frac
    }

    private fun midiToFreqFast(midi: Float): Float {
        val clamped = midi.coerceIn(-12f, 136f)
        val shifted = clamped + MIDI_TABLE_OFFSET
        val idx = shifted.toInt().coerceIn(0, MIDI_TABLE_SIZE - 2)
        val frac = shifted - idx
        val u = frac * 0.057762265f
        val mult = 1f + u * (1f + u * (0.5f + u * 0.16666667f))
        return MIDI_FREQ_TABLE[idx] * mult
    }

    private fun fastSin01(phase01: Float): Float {
        val p = phase01 - floor(phase01)
        val t = if (p < 0.5f) p * 2f else (p - 0.5f) * 2f
        val raw = if (p < 0.5f) 4f * t * (1f - t) else -4f * t * (1f - t)
        return 0.225f * (raw * abs(raw) - raw) + raw
    }

    private fun fastTanh(x: Float): Float {
        val c = x.coerceIn(-3.0f, 3.0f)
        val x2 = c * c
        return c * (27f + x2) / (27f + 9f * x2)
    }

    /**
     * Pre-allocated per-voice state container.
     */
    private class WaveVoice(seedIndex: Int) {
        var active = false
        var gate = false
        var sustained = false
        var noteId = 0L
        var note = 60
        var currentMidi = 60f
        var targetMidi = 60f
        var mpeBendTarget = 0f
        var mpeBendSmooth = 0f
        var velocity = 0.8f
        var age = 0L

        val osc1Phases = FloatArray(MAX_UNISON)
        val osc2Phases = FloatArray(MAX_UNISON)
        var subPhase = 0f

        var lfo1Phase = 0f
        var lfo2Phase = 0f

        // Envelope 1 (Amp)
        var env1Stage = 0 // 0=idle, 1=atk, 2=dec, 3=sus, 4=rel
        var env1Val = 0f

        // Envelope 2 (Mod)
        var env2Stage = 0
        var env2Val = 0f

        // Cytomic SVF Left & Right, 2 stages for true LP 24dB + control-rate coeff cache
        var svf1Ic1L = 0f; var svf1Ic2L = 0f
        var svf2Ic1L = 0f; var svf2Ic2L = 0f
        var svf1Ic1R = 0f; var svf1Ic2R = 0f
        var svf2Ic1R = 0f; var svf2Ic2R = 0f
        var svfG = 0.25f; var svfK = 1.5f; var svfA1 = 0.5f; var svfA2 = 0.125f; var svfA3 = 0.03f
        var svfDirty = true

        // Noise generator state (xorshift32 + Paul Kellet pink filter + vinyl dust)
        var rngState: Int = 0x12345678 xor ((seedIndex + 1) * 0x9E3779B9.toInt())
        var pinkB0 = 0f; var pinkB1 = 0f; var pinkB2 = 0f
        var vinylPop = 0f

        fun trigger(noteId: Long, pitch: Int, startMidi: Float, vel: Float, ageStamp: Long) {
            active = true
            gate = true
            sustained = false
            this.noteId = noteId
            note = pitch
            currentMidi = startMidi
            targetMidi = pitch.toFloat()
            mpeBendTarget = 0f
            mpeBendSmooth = 0f
            velocity = vel
            age = ageStamp

            // Spread initial unison phases slightly to avoid harsh click / phase stacking
            for (u in 0 until MAX_UNISON) {
                osc1Phases[u] = (u * 0.142857f) % 1f
                osc2Phases[u] = ((u + 3) * 0.142857f) % 1f
            }
            subPhase = 0f
            lfo1Phase = 0f
            lfo2Phase = 0f

            env1Stage = 1
            env2Stage = 1
            env2Val = 0f

            svf1Ic1L = 0f; svf1Ic2L = 0f; svf2Ic1L = 0f; svf2Ic2L = 0f
            svf1Ic1R = 0f; svf1Ic2R = 0f; svf2Ic1R = 0f; svf2Ic2R = 0f
            svfDirty = true
        }

        fun release() {
            gate = false
            sustained = false
            if (active) {
                env1Stage = 4
                env2Stage = 4
            }
        }

        fun reset() {
            active = false
            gate = false
            sustained = false
            noteId = 0L
            mpeBendTarget = 0f
            mpeBendSmooth = 0f
            env1Stage = 0
            env1Val = 0f
            env2Stage = 0
            env2Val = 0f
            svf1Ic1L = 0f; svf1Ic2L = 0f; svf2Ic1L = 0f; svf2Ic2L = 0f
            svf1Ic1R = 0f; svf1Ic2R = 0f; svf2Ic1R = 0f; svf2Ic2R = 0f
        }

        fun stepEnv1(atkStep: Float, decStep: Float, sus: Float, relStep: Float): Float {
            when (env1Stage) {
                1 -> {
                    env1Val += atkStep
                    if (env1Val >= 1f) {
                        env1Val = 1f
                        env1Stage = 2
                    }
                }
                2 -> {
                    env1Val -= (env1Val - sus).coerceAtLeast(0.002f) * (decStep * 3.2f).coerceAtMost(1f)
                    if (env1Val <= sus + 0.0005f) {
                        env1Val = sus
                        env1Stage = 3
                    }
                }
                3 -> {
                    env1Val = sus
                }
                4 -> {
                    env1Val -= (env1Val.coerceAtLeast(0.002f)) * (relStep * 3.5f).coerceAtMost(1f)
                    if (env1Val <= FastDspMath.VOICE_KILL_EPS) {
                        env1Val = 0f
                        env1Stage = 0
                        active = false
                    }
                }
                else -> {
                    env1Val = 0f
                    active = false
                }
            }
            return env1Val
        }

        fun stepEnv2(atkStep: Float, decStep: Float, sus: Float, relStep: Float): Float {
            when (env2Stage) {
                1 -> {
                    env2Val += atkStep
                    if (env2Val >= 1f) {
                        env2Val = 1f
                        env2Stage = 2
                    }
                }
                2 -> {
                    env2Val -= (env2Val - sus).coerceAtLeast(0.002f) * (decStep * 3.2f).coerceAtMost(1f)
                    if (env2Val <= sus + 0.0005f) {
                        env2Val = sus
                        env2Stage = 3
                    }
                }
                3 -> env2Val = sus
                4 -> {
                    env2Val -= (env2Val.coerceAtLeast(0.002f)) * (relStep * 3.5f).coerceAtMost(1f)
                    if (env2Val <= FastDspMath.VOICE_KILL_EPS) {
                        env2Val = 0f
                        env2Stage = 0
                    }
                }
                else -> env2Val = 0f
            }
            return env2Val
        }

        fun nextNoise(type: Int): Float {
            var x = rngState
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            rngState = x
            val white = (x.toFloat() / Int.MAX_VALUE.toFloat())
            return when (type) {
                0 -> white
                1 -> { // Pink approximation
                    pinkB0 = 0.99765f * pinkB0 + white * 0.0990460f
                    pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                    pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                    (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.22f
                }
                else -> { // Vinyl Dust (warm filtered hiss + rare crackle pops)
                    pinkB0 = 0.92f * pinkB0 + white * 0.12f
                    if ((x and 0x7FFF) < 14) {
                        vinylPop = if ((x and 0x10000) != 0) 0.9f else -0.9f
                    }
                    vinylPop *= 0.84f
                    (pinkB0 * 0.5f + vinylPop * 0.8f).coerceIn(-1f, 1f)
                }
            }
        }

        fun processSvfL(v0: Float, type: Int, g: Float, k: Float, a1: Float, a2: Float, a3: Float): Float {
            val v3 = v0 - svf1Ic2L
            val v1 = a1 * svf1Ic1L + a2 * v3
            val v2 = svf1Ic2L + a2 * svf1Ic1L + a3 * v3
            svf1Ic1L = (2f * v1 - svf1Ic1L).coerceIn(-12f, 12f)
            svf1Ic2L = (2f * v2 - svf1Ic2L).coerceIn(-12f, 12f)

            return when (type) {
                0 -> v2 // LP 12
                1 -> { // LP 24 (2nd cascaded SVF stage)
                    val s3 = v2 - svf2Ic2L
                    val s1 = a1 * svf2Ic1L + a2 * s3
                    val s2 = svf2Ic2L + a2 * svf2Ic1L + a3 * s3
                    svf2Ic1L = (2f * s1 - svf2Ic1L).coerceIn(-12f, 12f)
                    svf2Ic2L = (2f * s2 - svf2Ic2L).coerceIn(-12f, 12f)
                    s2
                }
                2 -> v1 // BP 12
                3 -> v0 - k * v1 - v2 // HP 12
                else -> v0 - k * v1 // Notch
            }
        }

        fun processSvfR(v0: Float, type: Int, g: Float, k: Float, a1: Float, a2: Float, a3: Float): Float {
            val v3 = v0 - svf1Ic2R
            val v1 = a1 * svf1Ic1R + a2 * v3
            val v2 = svf1Ic2R + a2 * svf1Ic1R + a3 * v3
            svf1Ic1R = (2f * v1 - svf1Ic1R).coerceIn(-12f, 12f)
            svf1Ic2R = (2f * v2 - svf1Ic2R).coerceIn(-12f, 12f)

            return when (type) {
                0 -> v2
                1 -> {
                    val s3 = v2 - svf2Ic2R
                    val s1 = a1 * svf2Ic1R + a2 * s3
                    val s2 = svf2Ic2R + a2 * svf2Ic1R + a3 * s3
                    svf2Ic1R = (2f * s1 - svf2Ic1R).coerceIn(-12f, 12f)
                    svf2Ic2R = (2f * s2 - svf2Ic2R).coerceIn(-12f, 12f)
                    s2
                }
                2 -> v1
                3 -> v0 - k * v1 - v2
                else -> v0 - k * v1
            }
        }
    }
}
