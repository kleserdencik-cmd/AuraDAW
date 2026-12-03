package com.example.plugins.fm

import com.example.audio.FastDspMath
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Third Flagship Modular Synthesizer Plugin: **AuraDX** (`aura_dx`).
 * Authentic 6-operator Yamaha DX7 / Dexed-class FM synthesizer in pure Kotlin,
 * zero C++/NDK, strictly zero heap allocations inside [AuraDxInstance.renderStereo],
 * with full `.syx` bank import (`VMEM 4104B` / `Raw 4096B` / `VCED 163B`).
 */
object AuraDxPlugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_DX,
        name = "AuraDX",
        shortDescription = "6-операторный FM-синтезатор (Yamaha DX7 / Dexed): 32 алгоритма, 4-ступ. EG, Pitch EG, импорт .syx банков",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "FM-6OP",
        accentColor = 0xFF14B8A6L,
        supportsExternalLibraries = true,
        supportedExtensions = listOf("syx"),
        parameters = AuraDxParams.allSpecs,
        quickTileParamIds = listOf(
            AuraDxParams.FM_BRIGHT,
            AuraDxParams.MACRO_ATTACK,
            AuraDxParams.MACRO_DECAY,
            AuraDxParams.CHORUS
        ),
        presets = AuraDxPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraDxInstance(sampleRate)
}

/**
 * RT-safe 16-voice 6-operator Yamaha DX7 FM engine.
 *
 * Strictly ZERO heap allocations inside [renderStereo]:
 * - Pre-allocated 16-voice pool with flat primitive arrays (`FloatArray(6)`, `IntArray(6)`).
 * - Precomputed 4096-point sine LUT with branchless linear interpolation.
 * - All 32 classic Yamaha DX7 algorithms with authentic 2-sample averaged feedback loop.
 * - 4-stage DX7 operator EGs (`R1..R4`, `L1..L4`) + 4-stage Pitch EG + LFO + Keyboard Level Scaling.
 * - 4 studio macros (`FM Bright`, `Attack/Snap`, `Decay/Tail`, `Stereo Chorus`) + `Warm Tone` LP.
 */
class AuraDxInstance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_DX

    companion object {
        private const val MAX_VOICES = 10
        private const val OP_COUNT = 6
        private const val SINE_SIZE = 4096
        private const val SINE_MASK = SINE_SIZE - 1
        private const val CHORUS_BUF_SIZE = 2048
        private const val CHORUS_BUF_MASK = CHORUS_BUF_SIZE - 1
        private const val MOD_INDEX_MAX_CYCLES = 2.15f // ~13.5 rad full DX7 modulation index

        // Precomputed 4096-point sine lookup table (+1 wrap point for branchless lerp)
        private val SINE_LUT = FloatArray(SINE_SIZE + 1) { i ->
            sin(2.0 * PI * (i and SINE_MASK) / SINE_SIZE).toFloat()
        }

        // Precomputed DX7 logarithmic Output Level table (0..99 -> 0f..1f)
        private val LEVEL_LUT = FloatArray(100) { ol ->
            if (ol <= 0) 0f
            else {
                val mapped = if (ol < 20) ol * 1.5f - 10f else ol.toFloat()
                2.0.pow((mapped - 99.0) * 0.125).toFloat().coerceIn(0f, 1f)
            }
        }

        // Precomputed DX7 EG rate (0..99) -> time in seconds to traverse 99 log-level units
        private val EG_TIME_SEC_LUT = FloatArray(100) { r ->
            (0.0014 * 11000.0.pow((99 - r) / 99.0)).toFloat()
        }

        // Exact semitone frequency table (-24..+148 MIDI notes)
        private const val MIDI_OFFSET = 24
        private const val MIDI_TABLE_SIZE = 176
        private val MIDI_FREQ_LUT = FloatArray(MIDI_TABLE_SIZE) { i ->
            (440.0 * 2.0.pow((i - MIDI_OFFSET - 69) / 12.0)).toFloat()
        }

        // DX7 feedback scale per setting 0..7 (classic power-of-2 bitshift scaling in cycles)
        private val FEEDBACK_CYCLES = floatArrayOf(
            0f, 0.025f, 0.055f, 0.115f, 0.23f, 0.45f, 0.88f, 1.55f
        )

        // DX7 LFO speed (0..99) -> Hz (~0.06 Hz .. ~36 Hz)
        private val LFO_HZ_LUT = FloatArray(100) { s ->
            (0.06 * 560.0.pow(s / 99.0)).toFloat().coerceIn(0.05f, 38f)
        }

        // DX7 LFO AMS scaling (0..3)
        private val AMS_DEPTH = floatArrayOf(0f, 0.22f, 0.52f, 0.92f)

        // DX7 LFO PMS scaling (0..7) in semitones at PMD=99
        private val PMS_SEMITONES = floatArrayOf(0f, 0.15f, 0.35f, 0.70f, 1.25f, 2.20f, 3.80f, 6.50f)

        private val syxLoaderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "AuraDX-SyxLoader").apply { isDaemon = true }
        }
    }

    private val invSampleRate = 1f / sampleRate.coerceAtLeast(8000f)

    // Pre-allocated 16-voice pool & per-block scratch buffers (ZERO allocations in renderStereo)
    private val voices = Array(MAX_VOICES) { DxVoice() }
    private var voiceAgeCounter = 0L
    private val opOutScratch = FloatArray(OP_COUNT)
    private val blockOpGain = FloatArray(OP_COUNT)
    private val blockOpModCycles = FloatArray(OP_COUNT)
    private val blockOpFreqBase = FloatArray(OP_COUNT)

    // Global performance controls
    @Volatile private var pitchBendSemitones = 0f
    @Volatile private var sustainPressed = false
    @Volatile private var tuningOffsetCents = 0f

    // .syx loading state
    @Volatile private var loadedSyxPath: String? = null
    @Volatile private var loadedSyxVoiceIdx: Int = -1
    @Volatile private var hasExplicitOperatorParams: Boolean = false
    private val syxLoadGen = AtomicInteger(0)

    // 4 Studio Macros + Warm Tone + Master
    @Volatile private var pFmBright = 0f
    @Volatile private var pMacroAttack = 0f
    @Volatile private var pMacroDecay = 0f
    @Volatile private var pChorus = 0.35f
    @Volatile private var pWarmTone = AuraDxParams.hzToWarmToneNorm(14000f)
    @Volatile private var pMasterGain = 0.86f

    // Global DX7 patch parameters
    @Volatile private var pAlgorithm = 4 // Alg 5 (DX7 E.PIANO 1 default)
    @Volatile private var pFeedback = 3
    @Volatile private var pOscSync = true
    @Volatile private var pTranspose = 0

    // Pitch EG (0..99, 50 = center)
    private val pPegR = IntArray(4) { 99 }
    private val pPegL = IntArray(4) { 50 }

    // LFO
    @Volatile private var pLfoSpeed = 34
    @Volatile private var pLfoDelay = 0
    @Volatile private var pLfoPmd = 0
    @Volatile private var pLfoAmd = 0
    @Volatile private var pLfoSync = false
    @Volatile private var pLfoWave = 4
    @Volatile private var pLfoPms = 3

    // Flat primitive arrays for 6 operators (index 0 = OP1 .. 5 = OP6)
    private val opOn = BooleanArray(OP_COUNT) { true }
    private val opMode = IntArray(OP_COUNT) { 0 }
    private val opCoarse = IntArray(OP_COUNT) { 1 }
    private val opFine = IntArray(OP_COUNT) { 0 }
    private val opDetune = IntArray(OP_COUNT) { 0 }
    private val opLevel = IntArray(OP_COUNT) { if (it == 0) 99 else 0 }
    private val opR1 = IntArray(OP_COUNT) { 96 }
    private val opR2 = IntArray(OP_COUNT) { 62 }
    private val opR3 = IntArray(OP_COUNT) { 45 }
    private val opR4 = IntArray(OP_COUNT) { 62 }
    private val opL1 = IntArray(OP_COUNT) { 99 }
    private val opL2 = IntArray(OP_COUNT) { 82 }
    private val opL3 = IntArray(OP_COUNT) { 68 }
    private val opL4 = IntArray(OP_COUNT) { 0 }
    private val opVelSens = IntArray(OP_COUNT) { 2 }
    private val opAms = IntArray(OP_COUNT) { 0 }
    private val opRateScale = IntArray(OP_COUNT) { 2 }
    private val opBreakPoint = IntArray(OP_COUNT) { 39 }
    private val opLeftDepth = IntArray(OP_COUNT) { 0 }
    private val opRightDepth = IntArray(OP_COUNT) { 18 }
    private val opLeftCurve = IntArray(OP_COUNT) { 0 }
    private val opRightCurve = IntArray(OP_COUNT) { 0 }

    // Global free-running LFO state
    private var globalLfoPhase = 0f
    private var globalLfoSh = 0f
    private var rngState = 0x6D2B79F5

    // Post-mix 80s Stereo Chorus buffers (pre-allocated)
    private val chorusBufL = FloatArray(CHORUS_BUF_SIZE)
    private val chorusBufR = FloatArray(CHORUS_BUF_SIZE)
    private var chorusWriteIdx = 0
    private var chorusLfoPhase = 0f
    private var smoothChorus = 0.35f

    // Warm Tone 2-pole smooth LP filter state
    private var lp1L = 0f; private var lp2L = 0f
    private var lp1R = 0f; private var lp2R = 0f
    private var cachedWarmNorm = -1f
    private var cachedWarmCoeff = 0.9f

    // Output DC blocker state
    private var dcInL = 0f; private var dcOutL = 0f
    private var dcInR = 0f; private var dcOutR = 0f

    init {
        // Initialize with iconic DX7 E.PIANO 1 default preset
        val initPreset = AuraDxPresets.defaultPreset()
        for ((k, v) in initPreset.params) {
            applyParamInternal(k, v, markExplicit = false)
        }
    }

    override fun setPitchBend(semitones: Float) {
        if (semitones.isFinite()) pitchBendSemitones = semitones.coerceIn(-24f, 24f)
    }

    override fun setSustain(pressed: Boolean) {
        val was = sustainPressed
        sustainPressed = pressed
        if (was && !pressed) {
            for (v in voices) {
                if (v.active && v.sustained && !v.keyHeld) {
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
        if (path == loadedSyxPath && preset == loadedSyxVoiceIdx) return
        val wasSwitching = loadedSyxPath != null
        loadedSyxPath = path
        loadedSyxVoiceIdx = preset
        val gen = syxLoadGen.incrementAndGet()
        if (path.isNullOrBlank()) return

        // If operator params were already loaded explicitly on initial track load (not a live bank switch),
        // avoid clobbering user's customized operator/mute edits!
        if (!wasSwitching && hasExplicitOperatorParams) return

        syxLoaderExecutor.execute {
            if (gen != syxLoadGen.get()) return@execute
            val syxBank = Dx7SysexLibraryManager.getOrLoadBank(path) ?: return@execute
            val voice = syxBank.voices.getOrNull(preset.coerceIn(0, syxBank.voices.lastIndex)) ?: return@execute
            if (gen == syxLoadGen.get()) {
                applyDx7VoicePatch(voice, preserveMacros = true)
            }
        }
    }

    override fun loadLibraryAssetSync(path: String?, bank: Int, preset: Int) {
        if (path == loadedSyxPath && preset == loadedSyxVoiceIdx) return
        loadedSyxPath = path
        loadedSyxVoiceIdx = preset
        syxLoadGen.incrementAndGet()
        if (path.isNullOrBlank()) return
        if (hasExplicitOperatorParams) return

        val syxBank = Dx7SysexLibraryManager.getOrLoadBank(path)
            ?: Dx7SysexParser.parseFile(File(path))
            ?: return
        val voice = syxBank.voices.getOrNull(preset.coerceIn(0, syxBank.voices.lastIndex)) ?: return
        applyDx7VoicePatch(voice, preserveMacros = true)
    }

    /** Directly applies an unpacked Yamaha DX7 voice patch to the engine (thread-safe volatile/array write). */
    fun applyDx7VoicePatch(voice: Dx7VoicePatch, preserveMacros: Boolean = true) {
        pAlgorithm = voice.algorithm.coerceIn(0, 31)
        pFeedback = voice.feedback.coerceIn(0, 7)
        pOscSync = voice.oscKeySync
        pTranspose = (voice.transpose.coerceIn(0, 48) - 24).coerceIn(-24, 24)
        pPegR[0] = voice.pegR1.coerceIn(0, 99)
        pPegR[1] = voice.pegR2.coerceIn(0, 99)
        pPegR[2] = voice.pegR3.coerceIn(0, 99)
        pPegR[3] = voice.pegR4.coerceIn(0, 99)
        pPegL[0] = voice.pegL1.coerceIn(0, 99)
        pPegL[1] = voice.pegL2.coerceIn(0, 99)
        pPegL[2] = voice.pegL3.coerceIn(0, 99)
        pPegL[3] = voice.pegL4.coerceIn(0, 99)
        pLfoSpeed = voice.lfoSpeed.coerceIn(0, 99)
        pLfoDelay = voice.lfoDelay.coerceIn(0, 99)
        pLfoPmd = voice.lfoPmd.coerceIn(0, 99)
        pLfoAmd = voice.lfoAmd.coerceIn(0, 99)
        pLfoSync = voice.lfoSync
        pLfoWave = voice.lfoWave.coerceIn(0, 5)
        pLfoPms = voice.pitchModSens.coerceIn(0, 7)

        for (i in 0 until OP_COUNT) {
            val op = voice.operators.getOrElse(i) { Dx7OperatorPatch() }
            opOn[i] = true
            opMode[i] = op.oscMode.coerceIn(0, 1)
            opCoarse[i] = op.freqCoarse.coerceIn(0, 31)
            opFine[i] = op.freqFine.coerceIn(0, 99)
            opDetune[i] = op.detune.coerceIn(-7, 7)
            opLevel[i] = op.outputLevel.coerceIn(0, 99)
            opR1[i] = op.r1.coerceIn(0, 99)
            opR2[i] = op.r2.coerceIn(0, 99)
            opR3[i] = op.r3.coerceIn(0, 99)
            opR4[i] = op.r4.coerceIn(0, 99)
            opL1[i] = op.l1.coerceIn(0, 99)
            opL2[i] = op.l2.coerceIn(0, 99)
            opL3[i] = op.l3.coerceIn(0, 99)
            opL4[i] = op.l4.coerceIn(0, 99)
            opVelSens[i] = op.velSens.coerceIn(0, 7)
            opAms[i] = op.ampModSens.coerceIn(0, 3)
            opRateScale[i] = op.rateScale.coerceIn(0, 7)
            opBreakPoint[i] = op.breakPoint.coerceIn(0, 99)
            opLeftDepth[i] = op.leftDepth.coerceIn(0, 99)
            opRightDepth[i] = op.rightDepth.coerceIn(0, 99)
            opLeftCurve[i] = op.leftCurve.coerceIn(0, 3)
            opRightCurve[i] = op.rightCurve.coerceIn(0, 3)
        }
        if (!preserveMacros) {
            pFmBright = 0f
            pMacroAttack = 0f
            pMacroDecay = 0f
            pChorus = 0.20f
            pWarmTone = AuraDxParams.hzToWarmToneNorm(14500f)
        }
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        applyParamInternal(paramId, value, markExplicit = true)
    }

    private fun applyParamInternal(paramId: String, value: Float, markExplicit: Boolean) {
        when (paramId) {
            AuraDxParams.FM_BRIGHT -> pFmBright = value.coerceIn(-1f, 1f)
            AuraDxParams.MACRO_ATTACK -> pMacroAttack = value.coerceIn(-1f, 1f)
            AuraDxParams.MACRO_DECAY -> pMacroDecay = value.coerceIn(-1f, 1f)
            AuraDxParams.CHORUS -> pChorus = value.coerceIn(0f, 1f)
            AuraDxParams.WARM_TONE -> pWarmTone = value.coerceIn(0f, 1f)
            AuraDxParams.MASTER_GAIN -> pMasterGain = value.coerceIn(0f, 1.5f)

            AuraDxParams.ALGORITHM -> {
                pAlgorithm = value.roundToInt().coerceIn(0, 31)
                if (markExplicit) hasExplicitOperatorParams = true
            }
            AuraDxParams.FEEDBACK -> pFeedback = value.roundToInt().coerceIn(0, 7)
            AuraDxParams.OSC_SYNC -> pOscSync = value >= 0.5f
            AuraDxParams.TRANSPOSE -> pTranspose = value.roundToInt().coerceIn(-24, 24)

            AuraDxParams.PEG_R1 -> pPegR[0] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_R2 -> pPegR[1] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_R3 -> pPegR[2] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_R4 -> pPegR[3] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_L1 -> pPegL[0] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_L2 -> pPegL[1] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_L3 -> pPegL[2] = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.PEG_L4 -> pPegL[3] = value.roundToInt().coerceIn(0, 99)

            AuraDxParams.LFO_SPEED -> pLfoSpeed = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.LFO_DELAY -> pLfoDelay = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.LFO_PMD -> pLfoPmd = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.LFO_AMD -> pLfoAmd = value.roundToInt().coerceIn(0, 99)
            AuraDxParams.LFO_SYNC -> pLfoSync = value >= 0.5f
            AuraDxParams.LFO_WAVE -> pLfoWave = value.roundToInt().coerceIn(0, 5)
            AuraDxParams.LFO_PMS -> pLfoPms = value.roundToInt().coerceIn(0, 7)

            else -> {
                // Parse `op1_lvl`..`op6_rc` with zero regex overhead
                if (paramId.length >= 6 && paramId[0] == 'o' && paramId[1] == 'p' && paramId[3] == '_') {
                    val idx = paramId[2] - '1'
                    if (idx in 0 until OP_COUNT) {
                        if (markExplicit) hasExplicitOperatorParams = true
                        val iv = value.roundToInt()
                        when (paramId.substring(4)) {
                            "on" -> opOn[idx] = value >= 0.5f
                            "mode" -> opMode[idx] = iv.coerceIn(0, 1)
                            "coarse" -> opCoarse[idx] = iv.coerceIn(0, 31)
                            "fine" -> opFine[idx] = iv.coerceIn(0, 99)
                            "det" -> opDetune[idx] = iv.coerceIn(-7, 7)
                            "lvl" -> opLevel[idx] = iv.coerceIn(0, 99)
                            "r1" -> opR1[idx] = iv.coerceIn(0, 99)
                            "r2" -> opR2[idx] = iv.coerceIn(0, 99)
                            "r3" -> opR3[idx] = iv.coerceIn(0, 99)
                            "r4" -> opR4[idx] = iv.coerceIn(0, 99)
                            "l1" -> opL1[idx] = iv.coerceIn(0, 99)
                            "l2" -> opL2[idx] = iv.coerceIn(0, 99)
                            "l3" -> opL3[idx] = iv.coerceIn(0, 99)
                            "l4" -> opL4[idx] = iv.coerceIn(0, 99)
                            "vel" -> opVelSens[idx] = iv.coerceIn(0, 7)
                            "ams" -> opAms[idx] = iv.coerceIn(0, 3)
                            "rs" -> opRateScale[idx] = iv.coerceIn(0, 7)
                            "bp" -> opBreakPoint[idx] = iv.coerceIn(0, 99)
                            "ld" -> opLeftDepth[idx] = iv.coerceIn(0, 99)
                            "rd" -> opRightDepth[idx] = iv.coerceIn(0, 99)
                            "lc" -> opLeftCurve[idx] = iv.coerceIn(0, 3)
                            "rc" -> opRightCurve[idx] = iv.coerceIn(0, 3)
                        }
                    }
                }
            }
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
        val note = pitch.coerceIn(0, 127)
        val vel = velocity.coerceIn(0.05f, 1f)
        val slot = allocateVoice(noteId, note)
        slot.trigger(
            noteId = noteId,
            note = note,
            velocity = vel,
            age = ++voiceAgeCounter,
            resetPhases = pOscSync,
            opL4 = opL4,
            pegL4 = pPegL[3]
        )
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        val note = pitch.coerceIn(0, 127)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            val matches = if (noteId != 0L) v.noteId == noteId else v.note == note
            if (v.active && matches && v.keyHeld) {
                v.keyHeld = false
                if (sustainPressed) {
                    v.sustained = true
                } else {
                    v.release()
                }
            }
        }
    }

    override fun allNotesOff() {
        sustainPressed = false
        for (i in 0 until MAX_VOICES) {
            voices[i].reset()
        }
        chorusBufL.fill(0f)
        chorusBufR.fill(0f)
        lp1L = 0f; lp2L = 0f; lp1R = 0f; lp2R = 0f
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in 0 until MAX_VOICES) {
            if (voices[i].active) c++
        }
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val count = frames.coerceAtMost(minOf(left.size, right.size))
        if (count <= 0) return

        // Snapshot algorithm & block-rate coefficients (ZERO allocations)
        val alg = Dx7Algorithms.get(pAlgorithm)
        val carriersMask = alg.carriersMask
        val fbScale = FEEDBACK_CYCLES[pFeedback.coerceIn(0, 7)]
        val fbSrcOp = alg.feedbackSourceOp
        val fbDstOp = alg.feedbackTargetOp
        val carrierNorm = alg.carrierNormGain

        // Studio macro offsets
        val fmBright = pFmBright.coerceIn(-1f, 1f)
        val modBrightMult = if (fmBright >= 0f) 1f + fmBright * 1.45f else (1f + fmBright * 0.85f).coerceAtLeast(0.12f)
        val atkRateShift = (pMacroAttack * 26f).roundToInt()
        val decRateShift = (-pMacroDecay * 22f).roundToInt()

        // Precompute per-operator block-rate frequency ratios / fixed Hz and base gains
        for (op in 0 until OP_COUNT) {
            val isCarrier = ((carriersMask ushr op) and 1) != 0
            val baseLvl = if (opOn[op]) LEVEL_LUT[opLevel[op].coerceIn(0, 99)] else 0f
            blockOpGain[op] = baseLvl
            blockOpModCycles[op] = if (isCarrier) baseLvl else baseLvl * MOD_INDEX_MAX_CYCLES * modBrightMult

            blockOpFreqBase[op] = if (opMode[op] == 1) {
                AuraDxParams.computeFixedHz(opCoarse[op], opFine[op])
            } else {
                // Include subtle DX7 detune (-7..+7 => ~+/- 11 cents micro-detune for rich thickness)
                val detMult = 1f + opDetune[op] * 0.00095f
                AuraDxParams.computeRatio(opCoarse[op], opFine[op]) * detMult
            }
        }

        // LFO block-rate params
        val lfoHz = LFO_HZ_LUT[pLfoSpeed.coerceIn(0, 99)]
        val lfoInc = lfoHz * invSampleRate
        val lfoDelaySec = if (pLfoDelay <= 0) 0f else (0.04f + (pLfoDelay / 99f) * (pLfoDelay / 99f) * 3.0f)
        val lfoWave = pLfoWave
        val lfoSync = pLfoSync
        val lfoPmdSemi = (pLfoPmd / 99f) * PMS_SEMITONES[pLfoPms.coerceIn(0, 7)]
        val lfoAmdAmt = pLfoAmd / 99f

        // Pitch EG block-rate check (fast bypass if all 4 levels == 50)
        val pegActive = pPegL[0] != 50 || pPegL[1] != 50 || pPegL[2] != 50 || pPegL[3] != 50
        val pegRate0 = (99f / (EG_TIME_SEC_LUT[pPegR[0].coerceIn(0, 99)] * sampleRate)).coerceAtLeast(1e-5f)
        val pegRate1 = (99f / (EG_TIME_SEC_LUT[pPegR[1].coerceIn(0, 99)] * sampleRate)).coerceAtLeast(1e-5f)
        val pegRate2 = (99f / (EG_TIME_SEC_LUT[pPegR[2].coerceIn(0, 99)] * sampleRate)).coerceAtLeast(1e-5f)
        val pegRate3 = (99f / (EG_TIME_SEC_LUT[pPegR[3].coerceIn(0, 99)] * sampleRate)).coerceAtLeast(1e-5f)

        val globalTransposeSemis = pTranspose + pitchBendSemitones + tuningOffsetCents * 0.01f

        // Warm Tone 2-pole LP coefficient (cached per norm)
        val wNorm = pWarmTone
        if (abs(wNorm - cachedWarmNorm) > 0.001f) {
            val wHz = AuraDxParams.warmToneNormToHz(wNorm)
            cachedWarmCoeff = (1f - exp((-2.0 * PI * wHz / sampleRate))).toFloat().coerceIn(0.05f, 0.99f)
            cachedWarmNorm = wNorm
        }
        val warmCoeff = cachedWarmCoeff
        val useWarmLp = wNorm < 0.985f

        val targetChorus = pChorus
        val outGain = pMasterGain * 0.42f * carrierNorm

        // Precompute per-voice block-rate KLS, velocity scaling, and note frequency
        var anyActive = false
        for (vi in 0 until MAX_VOICES) {
            val v = voices[vi]
            if (!v.active) continue
            anyActive = true
            val baseNote = v.note + globalTransposeSemis
            v.baseFreqHz = midiToFreqFast(baseNote)

            for (op in 0 until OP_COUNT) {
                // Velocity sensitivity (DX7 0..7)
                val vs = opVelSens[op]
                val velScale = if (vs <= 0) 1f else {
                    val depth = vs * 0.125f // up to 87.5% dynamic range
                    (1f - depth) + depth * v.velocity
                }
                // Keyboard Level Scaling (tames high-register FM harshness)
                val klsScale = computeKlsScale(
                    midiNote = v.note,
                    bp = opBreakPoint[op],
                    leftDepth = opLeftDepth[op],
                    rightDepth = opRightDepth[op],
                    leftCurve = opLeftCurve[op],
                    rightCurve = opRightCurve[op]
                )
                v.opDynScale[op] = velScale * klsScale

                // Rate scaling + Attack/Decay studio macros
                val rsBoost = (((v.note - 21).coerceAtLeast(0) * opRateScale[op]) * 0.055f).roundToInt()
                val effR1 = (opR1[op] + rsBoost + atkRateShift).coerceIn(0, 99)
                val effR2 = (opR2[op] + rsBoost + decRateShift).coerceIn(0, 99)
                val effR3 = (opR3[op] + rsBoost + decRateShift).coerceIn(0, 99)
                val effR4 = (opR4[op] + rsBoost + decRateShift).coerceIn(0, 99)
                v.opStep1[op] = 99f / (EG_TIME_SEC_LUT[effR1] * sampleRate)
                v.opStep2[op] = 99f / (EG_TIME_SEC_LUT[effR2] * sampleRate)
                v.opStep3[op] = 99f / (EG_TIME_SEC_LUT[effR3] * sampleRate)
                v.opStep4[op] = 99f / (EG_TIME_SEC_LUT[effR4] * sampleRate)
            }
        }

        val chorusInc = 0.68f * invSampleRate
        val msToSamples = sampleRate * 0.001f

        for (s in 0 until count) {
            val ctrlTick = (s and 31) == 0
            // Advance global free-running LFO at control rate (32 samples)
            if (ctrlTick) {
                globalLfoPhase += lfoInc * 32f
                if (globalLfoPhase >= 1f) {
                    globalLfoPhase -= 1f
                    globalLfoSh = nextRandomBipolar()
                }
            }

            var mixMono = 0f

            if (anyActive) {
                for (vi in 0 until MAX_VOICES) {
                    val v = voices[vi]
                    if (!v.active) continue

                    // 1-2. Control-rate (32-sample) LFO, Pitch EG, MPE smoothing & pitch ratio
                    if (ctrlTick || v.ctrlDirty) {
                        v.ctrlDirty = false
                        v.noteAgeSec += invSampleRate * 32f
                        val lfoFade = if (lfoDelaySec <= 0.001f) 1f else (v.noteAgeSec / lfoDelaySec).coerceIn(0f, 1f)
                        val lfoRaw = if (lfoSync) {
                            v.lfoPhase += lfoInc * 32f
                            if (v.lfoPhase >= 1f) {
                                v.lfoPhase -= 1f
                                v.lfoSh = nextRandomBipolar()
                            }
                            evalLfo(lfoWave, v.lfoPhase, v.lfoSh)
                        } else {
                            evalLfo(lfoWave, globalLfoPhase, globalLfoSh)
                        }

                        val ctrlMpeAlpha = (mpeSmoothCoeff * 32f).coerceAtMost(1f)
                        v.mpeBendSmooth += (v.mpeBendTarget - v.mpeBendSmooth) * ctrlMpeAlpha
                        var pitchSemiMod = lfoRaw * lfoPmdSemi * lfoFade + v.mpeBendSmooth
                        if (pegActive) {
                            val pegLvl = v.stepPitchEg(pegRate0 * 32f, pegRate1 * 32f, pegRate2 * 32f, pegRate3 * 32f, pPegL)
                            val d = (pegLvl - 50f) * 0.02f // -1..+1
                            pitchSemiMod += d * (14f + 34f * d * d)
                        }
                        v.cachedPitchMult = if (abs(pitchSemiMod) > 0.001f) {
                            fastSemitoneRatio(pitchSemiMod)
                        } else {
                            1f
                        }
                        v.cachedLfoUni = (lfoRaw * 0.5f + 0.5f) * lfoAmdAmt * lfoFade
                    }
                    val pitchMult = v.cachedPitchMult
                    val lfoUni = v.cachedLfoUni

                    // 3. Evaluate all 6 operators in reverse DX7 order: OP6 (5) -> OP1 (0)
                    var voiceOut = 0f
                    var anyCarrierAlive = false

                    for (op in 5 downTo 0) {
                        val egLog = v.stepOpEg(op, opL1[op], opL2[op], opL3[op], opL4[op])
                        val isCarrier = ((carriersMask ushr op) and 1) != 0
                        if (isCarrier && v.opStage[op] != 0) {
                            anyCarrierAlive = true
                        }

                        if (!opOn[op] || egLog <= 0.1f) {
                            opOutScratch[op] = 0f
                            continue
                        }

                        // Sum phase modulation inputs from active modulators (zero-alloc)
                        var phaseModCycles = 0f
                        val srcs = alg.modSources[op]
                        for (k in srcs.indices) {
                            phaseModCycles += opOutScratch[srcs[k]]
                        }
                        // Add classic DX7 2-sample averaged feedback if this op is feedback target
                        if (op == fbDstOp && fbScale > 0f) {
                            phaseModCycles += (v.fbPrev1 + v.fbPrev2) * 0.5f * fbScale
                        }

                        // Advance operator oscillator phase
                        val freqHz = if (opMode[op] == 1) {
                            blockOpFreqBase[op]
                        } else {
                            v.baseFreqHz * blockOpFreqBase[op] * pitchMult
                        }
                        val inc = (freqHz * invSampleRate).coerceIn(1e-6f, 0.48f)
                        var ph = v.opPhase[op] + inc
                        if (ph >= 1f) ph -= 1f
                        v.opPhase[op] = ph

                        // Fast 4096-pt sine LUT with phase modulation (branchless positive wrap)
                        val sine = lookupSine(ph + phaseModCycles)

                        // Compute operator amplitude from EG log-level (0..99) + AMS + Velocity + KLS
                        val egAmp = lookupLevelLinear(egLog)
                        val amsGain = if (opAms[op] == 0 || lfoUni <= 0.0001f) {
                            1f
                        } else {
                            (1f - lfoUni * AMS_DEPTH[opAms[op].coerceIn(0, 3)]).coerceIn(0.08f, 1f)
                        }
                        val dyn = egAmp * v.opDynScale[op] * amsGain

                        if (isCarrier) {
                            val cOut = sine * dyn * blockOpGain[op]
                            opOutScratch[op] = cOut
                            voiceOut += cOut
                        } else {
                            opOutScratch[op] = sine * dyn * blockOpModCycles[op]
                        }

                        // Capture feedback source history (2-sample DX7 anti-hunting average)
                        if (op == fbSrcOp) {
                            v.fbPrev2 = v.fbPrev1
                            // Normalize feedback tap independent of modulator bright boost so feedback stays authentic
                            v.fbPrev1 = sine * dyn * blockOpGain[op]
                        }
                    }

                    if (!anyCarrierAlive) {
                        v.active = false
                    } else {
                        mixMono += voiceOut
                    }
                }
            }

            // 4. Warm Tone 2-pole smooth LP filter (tames digital aliasing/harshness if lowered)
            var sigL = mixMono
            var sigR = mixMono
            if (useWarmLp) {
                lp1L = flush(lp1L + warmCoeff * (sigL - lp1L))
                lp2L = flush(lp2L + warmCoeff * (lp1L - lp2L))
                sigL = lp2L
                sigR = lp2L
            }

            // 5. Lush 80s Stereo Chorus (DX7 signature stereo width!)
            smoothChorus += (targetChorus - smoothChorus) * 0.004f
            if (smoothChorus > 0.004f) {
                chorusBufL[chorusWriteIdx] = sigL
                chorusBufR[chorusWriteIdx] = sigR

                chorusLfoPhase += chorusInc
                if (chorusLfoPhase >= 1f) chorusLfoPhase -= 1f
                val lfoA = lookupSine(chorusLfoPhase)
                val lfoB = lookupSine(chorusLfoPhase + 0.25f)

                val delayL = (5.2f + lfoA * 2.1f) * msToSamples
                val delayR = (6.1f - lfoB * 2.1f) * msToSamples

                val wetL = readChorusLinear(chorusBufL, chorusWriteIdx, delayL)
                val wetR = readChorusLinear(chorusBufR, chorusWriteIdx, delayR)
                chorusWriteIdx = (chorusWriteIdx + 1) and CHORUS_BUF_MASK

                val dry = 1f - smoothChorus * 0.30f
                val wet = smoothChorus * 0.62f
                sigL = sigL * dry + wetL * wet
                sigR = sigR * dry + wetR * wet
            } else {
                chorusBufL[chorusWriteIdx] = sigL
                chorusBufR[chorusWriteIdx] = sigR
                chorusWriteIdx = (chorusWriteIdx + 1) and CHORUS_BUF_MASK
            }

            // 6. DC blocker + Padé soft analog output ceiling + finite guard
            val dcL = flush(sigL - dcInL + 0.996f * dcOutL)
            dcInL = sigL; dcOutL = dcL
            val dcR = flush(sigR - dcInR + 0.996f * dcOutR)
            dcInR = sigR; dcOutR = dcR

            val finalL = FastDspMath.softKneeLimit085(dcL * outGain)
            val finalR = FastDspMath.softKneeLimit085(dcR * outGain)
            left[s] = if (finalL.isFinite()) finalL else 0f
            right[s] = if (finalR.isFinite()) finalR else 0f
        }
    }

    private val mpeSmoothCoeff: Float = (1.0 - kotlin.math.exp(-1.0 / (0.003 * sampleRate.toDouble()))).toFloat().coerceIn(0.001f, 1f)

    private fun allocateVoice(noteId: Long, note: Int): DxVoice {
        // 1. Reuse idle voice
        for (i in 0 until MAX_VOICES) {
            if (!voices[i].active) return voices[i]
        }
        // 2. Reuse exact same noteId (or same pitch if noteId == 0)
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if ((noteId != 0L && v.noteId == noteId) || (noteId == 0L && v.note == note)) return v
        }
        // 3. Steal oldest releasing voice, else oldest active voice
        var best = voices[0]
        var bestScore = Long.MAX_VALUE
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            val score = if (!v.keyHeld) v.age - 1_000_000L else v.age
            if (score < bestScore) {
                bestScore = score
                best = v
            }
        }
        return best
    }

    /** Branchless 4096-point linearly interpolated sine lookup for arbitrary positive/negative cycles. */
    private fun lookupSine(cycles: Float): Float {
        // Shift into strictly positive domain (modulation index is bounded well within +/- 32 cycles)
        val pos = (cycles + 64f) * SINE_SIZE
        val idx = pos.toInt()
        val frac = pos - idx
        val i0 = idx and SINE_MASK
        val a = SINE_LUT[i0]
        return a + (SINE_LUT[i0 + 1] - a) * frac
    }

    /** Linear interpolation over DX7 0..99 exponential output level table. */
    private fun lookupLevelLinear(logLevel: Float): Float {
        val clamped = logLevel.coerceIn(0f, 99f)
        val i0 = clamped.toInt().coerceIn(0, 98)
        val frac = clamped - i0
        val a = LEVEL_LUT[i0]
        return a + (LEVEL_LUT[i0 + 1] - a) * frac
    }

    /** Basic DX7 Keyboard Level Scaling so high notes stay smooth and musical. */
    private fun computeKlsScale(
        midiNote: Int,
        bp: Int,
        leftDepth: Int,
        rightDepth: Int,
        leftCurve: Int,
        rightCurve: Int
    ): Float {
        val breakMidi = (bp + 21).coerceIn(21, 120) // DX7 BP 39 == C3 (MIDI 60)
        val diff = midiNote - breakMidi
        if (diff == 0) return 1f
        val depth = if (diff < 0) leftDepth else rightDepth
        if (depth <= 0) return 1f
        val curve = if (diff < 0) leftCurve else rightCurve
        val octaves = (abs(diff) / 36f).coerceIn(0f, 1.8f)
        val shape = if (curve == 1 || curve == 2) octaves * octaves else octaves
        val isPositive = curve == 2 || curve == 3
        val dbShift = (depth / 99f) * shape * 14f * (if (isPositive) 0.35f else -1f)
        // Approximate 10^(db/20) cleanly and clamp safely
        return (1f + dbShift * 0.055f).coerceIn(0.20f, 1.35f)
    }

    private fun evalLfo(wave: Int, phase: Float, shVal: Float): Float = when (wave) {
        0 -> 1f - 4f * abs(phase - 0.5f)        // Triangle
        1 -> 1f - 2f * phase                    // Saw Down
        2 -> 2f * phase - 1f                    // Saw Up
        3 -> if (phase < 0.5f) 1f else -1f      // Square
        4 -> lookupSine(phase)                  // Sine
        else -> shVal                           // S&H
    }

    private fun nextRandomBipolar(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x and 0xFFFF) / 32767.5f) - 1f
    }

    private fun readChorusLinear(buf: FloatArray, writeIdx: Int, delaySamples: Float): Float {
        val d = delaySamples.coerceIn(2f, (CHORUS_BUF_SIZE - 4).toFloat())
        val pos = writeIdx - d + CHORUS_BUF_SIZE * 4
        val i0 = pos.toInt()
        val frac = pos - i0
        val a = buf[i0 and CHORUS_BUF_MASK]
        val b = buf[(i0 + 1) and CHORUS_BUF_MASK]
        return a + (b - a) * frac
    }

    private fun midiToFreqFast(midi: Float): Float {
        val clamped = midi.coerceIn(-24f, 148f)
        val shifted = clamped + MIDI_OFFSET
        val idx = shifted.toInt().coerceIn(0, MIDI_TABLE_SIZE - 2)
        val frac = shifted - idx
        val u = frac * 0.057762265f
        val mult = 1f + u * (1f + u * (0.5f + u * 0.16666667f))
        return MIDI_FREQ_LUT[idx] * mult
    }

    /** Fast 2^(semitones/12) ratio using LUT + cubic semitone interpolation. */
    private fun fastSemitoneRatio(semitones: Float): Float {
        val clamped = semitones.coerceIn(-48f, 48f)
        // Center around MIDI 69 (440 Hz)
        return midiToFreqFast(69f + clamped) * (1f / 440f)
    }

    private fun fastTanh(x: Float): Float {
        val c = x.coerceIn(-3.0f, 3.0f)
        val x2 = c * c
        return c * (27f + x2) / (27f + 9f * x2)
    }

    private fun flush(x: Float): Float =
        if (!x.isFinite() || abs(x) < 1e-18f) 0f else x

    /**
     * Pre-allocated 6-operator DX7 polyphonic voice (zero allocations at runtime).
     */
    private class DxVoice {
        var active = false
        var keyHeld = false
        var sustained = false
        var noteId = 0L
        var note = 60
        var velocity = 0.85f
        var age = 0L
        var noteAgeSec = 0f
        var baseFreqHz = 261.63f
        var mpeBendTarget = 0f
        var mpeBendSmooth = 0f

        // Per-operator phase, 4-stage EG state (in DX7 0..99 log-level units), and block-rate tables
        val opPhase = FloatArray(OP_COUNT)
        val opEgLog = FloatArray(OP_COUNT)
        val opStage = IntArray(OP_COUNT) // 0=idle, 1=R1->L1, 2=R2->L2, 3=R3->L3 (sustain), 4=R4->L4
        val opDynScale = FloatArray(OP_COUNT)
        val opStep1 = FloatArray(OP_COUNT)
        val opStep2 = FloatArray(OP_COUNT)
        val opStep3 = FloatArray(OP_COUNT)
        val opStep4 = FloatArray(OP_COUNT)

        // 2-sample averaged feedback memory
        var fbPrev1 = 0f
        var fbPrev2 = 0f

        // 4-stage Pitch EG state
        var pegLog = 50f
        var pegStage = 0 // 0=idle/hold, 1..3=active, 4=release

        // Key-synced LFO phase & 32-sample control-rate cache
        var lfoPhase = 0f
        var lfoSh = 0f
        var ctrlDirty = true
        var cachedPitchMult = 1f
        var cachedLfoUni = 0f

        fun trigger(
            noteId: Long,
            note: Int,
            velocity: Float,
            age: Long,
            resetPhases: Boolean,
            opL4: IntArray,
            pegL4: Int
        ) {
            this.active = true
            this.keyHeld = true
            this.sustained = false
            this.noteId = noteId
            this.note = note
            this.velocity = velocity
            this.age = age
            this.noteAgeSec = 0f
            this.mpeBendTarget = 0f
            this.mpeBendSmooth = 0f
            this.fbPrev1 = 0f
            this.fbPrev2 = 0f
            this.lfoPhase = 0f
            this.ctrlDirty = true
            this.cachedPitchMult = 1f
            this.cachedLfoUni = 0f
            for (op in 0 until OP_COUNT) {
                if (resetPhases) opPhase[op] = 0f
                // Start from L4 (typically 0) smoothly into Stage 1 (R1 -> L1)
                if (opStage[op] == 0) {
                    opEgLog[op] = opL4[op].toFloat().coerceIn(0f, 99f)
                }
                opStage[op] = 1
            }
            pegLog = pegL4.toFloat().coerceIn(0f, 99f)
            pegStage = 1
        }

        fun release() {
            for (op in 0 until OP_COUNT) {
                if (opStage[op] != 0) opStage[op] = 4
            }
            if (pegStage != 0) pegStage = 4
        }

        fun reset() {
            active = false
            keyHeld = false
            sustained = false
            fbPrev1 = 0f
            fbPrev2 = 0f
            pegLog = 50f
            pegStage = 0
            for (op in 0 until OP_COUNT) {
                opPhase[op] = 0f
                opEgLog[op] = 0f
                opStage[op] = 0
            }
        }

        fun stepOpEg(op: Int, l1: Int, l2: Int, l3: Int, l4: Int): Float {
            val st = opStage[op]
            if (st == 0) return 0f
            var cur = opEgLog[op]
            when (st) {
                1 -> {
                    val target = l1.toFloat()
                    val step = opStep1[op]
                    cur = moveEgLevel(cur, target, step, isAttack = target > cur)
                    if (abs(cur - target) <= 0.08f) {
                        cur = target
                        opStage[op] = 2
                    }
                }
                2 -> {
                    val target = l2.toFloat()
                    val step = opStep2[op]
                    cur = moveEgLevel(cur, target, step, isAttack = target > cur)
                    if (abs(cur - target) <= 0.08f) {
                        cur = target
                        opStage[op] = 3
                    }
                }
                3 -> {
                    val target = l3.toFloat()
                    val step = opStep3[op]
                    if (abs(cur - target) > 0.08f) {
                        cur = moveEgLevel(cur, target, step, isAttack = target > cur)
                    } else {
                        cur = target
                        // Self-terminating percussive notes (e.g. EP / Marimba / Bell with L3 == 0)
                        if (l3 == 0 && cur <= 0.1f) {
                            cur = 0f
                            opStage[op] = 0
                        }
                    }
                }
                4 -> {
                    val target = l4.toFloat()
                    val step = opStep4[op]
                    cur = moveEgLevel(cur, target, step, isAttack = target > cur)
                    if ((l4 <= 1 && cur < 14f) || abs(cur - target) <= 0.12f) {
                        cur = if (l4 <= 1) 0f else target
                        if (l4 <= 1) {
                            opStage[op] = 0
                        }
                    }
                }
            }
            opEgLog[op] = cur
            return cur
        }

        fun stepPitchEg(r1: Float, r2: Float, r3: Float, r4: Float, pegL: IntArray): Float {
            if (pegStage == 0) return pegLog
            var cur = pegLog
            when (pegStage) {
                1 -> {
                    val t = pegL[0].toFloat()
                    cur = moveLinear(cur, t, r1)
                    if (abs(cur - t) <= 0.05f) { cur = t; pegStage = 2 }
                }
                2 -> {
                    val t = pegL[1].toFloat()
                    cur = moveLinear(cur, t, r2)
                    if (abs(cur - t) <= 0.05f) { cur = t; pegStage = 3 }
                }
                3 -> {
                    val t = pegL[2].toFloat()
                    if (abs(cur - t) > 0.05f) cur = moveLinear(cur, t, r3) else cur = t
                }
                4 -> {
                    val t = pegL[3].toFloat()
                    cur = moveLinear(cur, t, r4)
                    if (abs(cur - t) <= 0.05f) { cur = t; pegStage = 0 }
                }
            }
            pegLog = cur
            return cur
        }

        private fun moveEgLevel(cur: Float, target: Float, step: Float, isAttack: Boolean): Float {
            return if (isAttack) {
                // Authentic DX7 / Dexed attack curve: leap cleanly out of the sub-audible -75dB floor
                // so slow pads (R1 = 30..45) begin swelling audibly right away without dead-air lag.
                val start = if (cur < 32f && target > 32f) 32f else cur
                val boost = if (start < 55f) 2.2f else 1.35f
                (start + step * boost).coerceAtMost(target)
            } else {
                // Linear in log-dB space => true natural exponential amplitude decay!
                (cur - step).coerceAtLeast(target)
            }
        }

        private fun moveLinear(cur: Float, target: Float, step: Float): Float =
            if (cur < target) (cur + step).coerceAtMost(target) else (cur - step).coerceAtLeast(target)
    }
}
