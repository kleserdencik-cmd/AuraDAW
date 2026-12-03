package com.example.plugins.alchemy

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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fourth Flagship Modular Synthesizer Plugin: **AuraAlchemy** (`aura_alchemy`).
 *
 * Hybrid **Granular Cloud + Modal Physical Modeling** touchscreen synthesizer
 * inspired by Apple Sample Alchemy, Serum 2 Granular, Arturia Pigments 7 Modal, and Dawesome.
 * Pure Kotlin, zero C++/NDK, strictly ZERO heap allocations inside [AuraAlchemyInstance.renderStereo].
 */
object AuraAlchemyPlugin : AuraInstrumentPlugin {

    override val descriptor: AuraPluginDescriptor = AuraPluginDescriptor(
        id = AuraPluginIds.AURA_ALCHEMY,
        name = "AuraAlchemy",
        shortDescription = "Гибридный гранулярно-модальный тач-синтезатор (Sample Alchemy / Pigments 7): импорт MP3/WAV, запись с микрофона, 5 физических резонаторов",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "ALCHEMY",
        accentColor = 0xFFC084FCL,
        supportsExternalLibraries = true,
        supportedExtensions = listOf("wav", "mp3", "m4a", "ogg", "flac"),
        parameters = AlchemyParams.allSpecs,
        quickTileParamIds = listOf(
            AlchemyParams.MACRO_ATMOSPHERE,
            AlchemyParams.MACRO_MOTION,
            AlchemyParams.MACRO_SPARKLE,
            AlchemyParams.MACRO_DARKNESS
        ),
        presets = AuraAlchemyPresets.allPresets
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraAlchemyInstance(sampleRate)
}

/**
 * RT-safe 6-voice Hybrid Granular + Modal synthesizer engine.
 * - Control-rate updates every 32 samples (`CONTROL_BLOCK = 32`) with one-pole parameter smoothing.
 * - Capped at 6 polyphonic voices (smart voice stealing: quietest releasing voice first) and 16 grains.
 * - Strictly zero heap allocations & `1e-15f` denormal flush inside [renderStereo].
 */
class AuraAlchemyInstance(private val sampleRate: Float) : AuraInstrumentInstance {

    override val pluginId: String = AuraPluginIds.AURA_ALCHEMY

    companion object {
        private const val MAX_VOICES = 6
        private const val CONTROL_BLOCK = 32

        private val loaderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "AuraAlchemy-Loader").apply { isDaemon = true }
        }
    }

    // Active audio source buffer swapped atomically (never allocated on RT thread!)
    private val externalBufferRef = AtomicReference<AlchemyAudioBuffer?>(null)
    private val loadGeneration = AtomicInteger(0)
    @Volatile private var loadedLibraryPath: String? = null
    @Volatile private var loadedFileMtime: Long = -1L
    @Volatile private var builtInCacheIndex: Int = -1
    @Volatile private var builtInBuffer: AlchemyAudioBuffer = AlchemyBuiltInSources.get(AlchemySourceId.ANGELIC_CHOIR)

    // Pre-allocated engines & control-block scratch buffers (ZERO RT allocations!)
    private val granular = GranularEngine(sampleRate)
    private val voices = Array(MAX_VOICES) { AlchemyVoice(sampleRate) }
    private val voiceEnvStart = FloatArray(MAX_VOICES)
    private val voiceEnvStep = FloatArray(MAX_VOICES)
    private val subGrainL = FloatArray(CONTROL_BLOCK)
    private val subGrainR = FloatArray(CONTROL_BLOCK)
    private val subGrainMono = FloatArray(CONTROL_BLOCK)
    private val subModalL = FloatArray(CONTROL_BLOCK)
    private val subModalR = FloatArray(CONTROL_BLOCK)
    private val subMixL = FloatArray(CONTROL_BLOCK)
    private val subMixR = FloatArray(CONTROL_BLOCK)
    private val svf = AlchemyStereoSvf(sampleRate)
    private val spaceWash = AlchemySpaceWash(sampleRate)

    // Parameters (primitive volatile fields for lock-free UI -> Audio updates)
    @Volatile private var pMacroAtmos = 0.35f
    @Volatile private var pMacroMotion = 0.30f
    @Volatile private var pMacroSparkle = 0.25f
    @Volatile private var pMacroDark = 0.15f

    @Volatile private var pSourceId = 0
    @Volatile private var pPlayMode = 0
    @Volatile private var pHandleAX = 0.24f
    @Volatile private var pHandleAY = 0.62f
    @Volatile private var pHandleBX = 0.68f
    @Volatile private var pHandleBY = 0.55f
    @Volatile private var pHandleCX = 0.85f
    @Volatile private var pHandleCY = 0.70f

    @Volatile private var pGrainSizeMs = 115f
    @Volatile private var pDensity = 16f
    @Volatile private var pSpray = 0.18f
    @Volatile private var pReverse = 0.12f
    @Volatile private var pPitchSpray = 0.14f
    @Volatile private var pShimmerUp = 0.18f
    @Volatile private var pSubDown = 0.08f
    @Volatile private var pStereoSpread = 0.65f
    @Volatile private var pScanSpeed = 0.45f
    @Volatile private var pArpRate = 1
    @Volatile private var pGrainWindow = 0
    @Volatile private var pRootNote = 60f

    @Volatile private var pEngineBlend = 0.22f
    @Volatile private var pModalMaterial = 1
    @Volatile private var pModalExciter = 2
    @Volatile private var pModalDecay = 1.6f
    @Volatile private var pModalBright = 0.65f
    @Volatile private var pModalInharm = 0.12f

    @Volatile private var pFilterType = 0
    @Volatile private var pFilterCutoff = AlchemyParams.hzToCutoffNorm(12500f)
    @Volatile private var pFilterRes = 0.16f
    @Volatile private var pEnvAttack = 0.14f
    @Volatile private var pEnvDecay = 0.85f
    @Volatile private var pEnvSustain = 0.82f
    @Volatile private var pEnvRelease = 0.95f
    @Volatile private var pLfoRate = 0.55f
    @Volatile private var pLfoDepth = 0.22f
    @Volatile private var pSpaceMix = 0.35f
    @Volatile private var pSaturation = 0.18f
    @Volatile private var pMasterGain = 0.88f

    @Volatile private var pitchBendSemis = 0f
    @Volatile private var tuningOffsetCents = 0f
    @Volatile private var sustainPedal = false
    @Volatile private var currentBpm = 120.0

    // Smoothed control-rate parameters (prevents zipper noise on finger drags!)
    private var smoothCutoffNorm = pFilterCutoff
    private var smoothFilterRes = pFilterRes
    private var smoothSpaceMix = pSpaceMix
    private var smoothSpaceFb = 0.58f
    private var smoothMasterGain = pMasterGain
    private var smoothEngineBlend = pEngineBlend
    private var smoothSaturation = pSaturation

    private var noteAgeCounter = 0L
    private var lfoPhase = 0f
    private var dcX1L = 0f; private var dcY1L = 0f
    private var dcX1R = 0f; private var dcY1R = 0f

    init {
        builtInCacheIndex = 0
        AuraAlchemyPresets.defaultPreset().params.forEach { (k, v) -> setParameter(k, v) }
        smoothCutoffNorm = pFilterCutoff
        smoothFilterRes = pFilterRes
        smoothSpaceMix = pSpaceMix
        smoothMasterGain = pMasterGain
        smoothEngineBlend = pEngineBlend
        smoothSaturation = pSaturation
    }

    override fun setParameter(paramId: String, value: Float) {
        if (!value.isFinite()) return
        when (paramId) {
            AlchemyParams.MACRO_ATMOSPHERE -> pMacroAtmos = value.coerceIn(0f, 1f)
            AlchemyParams.MACRO_MOTION -> pMacroMotion = value.coerceIn(0f, 1f)
            AlchemyParams.MACRO_SPARKLE -> pMacroSparkle = value.coerceIn(0f, 1f)
            AlchemyParams.MACRO_DARKNESS -> pMacroDark = value.coerceIn(0f, 1f)

            AlchemyParams.SOURCE_ID -> {
                val idx = value.roundToInt().coerceIn(0, AlchemySourceId.entries.lastIndex)
                pSourceId = idx
                if (idx != builtInCacheIndex) {
                    builtInCacheIndex = idx
                    val srcEnum = AlchemySourceId.entries[idx]
                    loaderExecutor.execute {
                        builtInBuffer = AlchemyBuiltInSources.get(srcEnum)
                    }
                }
            }
            AlchemyParams.PLAY_MODE -> pPlayMode = value.roundToInt().coerceIn(0, 3)
            AlchemyParams.HANDLE_A_X -> pHandleAX = value.coerceIn(0f, 1f)
            AlchemyParams.HANDLE_A_Y -> pHandleAY = value.coerceIn(0f, 1f)
            AlchemyParams.HANDLE_B_X -> pHandleBX = value.coerceIn(0f, 1f)
            AlchemyParams.HANDLE_B_Y -> pHandleBY = value.coerceIn(0f, 1f)
            AlchemyParams.HANDLE_C_X -> pHandleCX = value.coerceIn(0f, 1f)
            AlchemyParams.HANDLE_C_Y -> pHandleCY = value.coerceIn(0f, 1f)

            AlchemyParams.GRAIN_SIZE_MS -> pGrainSizeMs = value.coerceIn(15f, 350f)
            AlchemyParams.DENSITY -> pDensity = value.coerceIn(2f, 32f)
            AlchemyParams.SPRAY -> pSpray = value.coerceIn(0f, 1f)
            AlchemyParams.REVERSE_CHANCE -> pReverse = value.coerceIn(0f, 1f)
            AlchemyParams.PITCH_SPRAY -> pPitchSpray = value.coerceIn(0f, 1f)
            AlchemyParams.SHIMMER_UP -> pShimmerUp = value.coerceIn(0f, 1f)
            AlchemyParams.SUB_DOWN -> pSubDown = value.coerceIn(0f, 1f)
            AlchemyParams.STEREO_SPREAD -> pStereoSpread = value.coerceIn(0f, 1f)
            AlchemyParams.SCAN_SPEED -> pScanSpeed = value.coerceIn(0.05f, 4.0f)
            AlchemyParams.ARP_RATE -> pArpRate = value.roundToInt().coerceIn(0, 2)
            AlchemyParams.GRAIN_WINDOW -> pGrainWindow = value.roundToInt().coerceIn(0, 2)
            AlchemyParams.ROOT_NOTE -> pRootNote = value.coerceIn(24f, 96f)

            AlchemyParams.ENGINE_BLEND -> pEngineBlend = value.coerceIn(0f, 1f)
            AlchemyParams.MODAL_MATERIAL -> pModalMaterial = value.roundToInt().coerceIn(0, 4)
            AlchemyParams.MODAL_EXCITER -> pModalExciter = value.roundToInt().coerceIn(0, 2)
            AlchemyParams.MODAL_DECAY -> pModalDecay = value.coerceIn(0.1f, 5.5f)
            AlchemyParams.MODAL_BRIGHT -> pModalBright = value.coerceIn(0f, 1f)
            AlchemyParams.MODAL_INHARM -> pModalInharm = value.coerceIn(0f, 1f)

            AlchemyParams.FILTER_TYPE -> pFilterType = value.roundToInt().coerceIn(0, 2)
            AlchemyParams.FILTER_CUTOFF -> pFilterCutoff = value.coerceIn(0f, 1f)
            AlchemyParams.FILTER_RES -> pFilterRes = value.coerceIn(0f, 1f)
            AlchemyParams.ENV_ATTACK -> pEnvAttack = value.coerceIn(0.002f, 3.5f)
            AlchemyParams.ENV_DECAY -> pEnvDecay = value.coerceIn(0.02f, 4.0f)
            AlchemyParams.ENV_SUSTAIN -> pEnvSustain = value.coerceIn(0f, 1f)
            AlchemyParams.ENV_RELEASE -> pEnvRelease = value.coerceIn(0.02f, 4.5f)
            AlchemyParams.LFO_RATE -> pLfoRate = value.coerceIn(0.05f, 8.0f)
            AlchemyParams.LFO_DEPTH -> pLfoDepth = value.coerceIn(0f, 1f)
            AlchemyParams.SPACE_MIX -> pSpaceMix = value.coerceIn(0f, 1f)
            AlchemyParams.SATURATION -> pSaturation = value.coerceIn(0f, 1f)
            AlchemyParams.MASTER_GAIN -> pMasterGain = value.coerceIn(0f, 1.5f)
        }
    }

    override fun setPitchBend(semitones: Float) {
        pitchBendSemis = semitones.coerceIn(-12f, 12f)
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

    override fun setTuningOffsetCents(cents: Float) {
        tuningOffsetCents = cents.coerceIn(-100f, 100f)
    }

    override fun setBpm(bpm: Double) {
        if (bpm.isFinite() && bpm > 20.0) currentBpm = bpm.coerceIn(40.0, 240.0)
    }

    override fun setSustain(pressed: Boolean) {
        sustainPedal = pressed
        if (!pressed) {
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.active && v.sustained && !v.keyHeld) {
                    v.sustained = false
                    v.release()
                }
            }
        }
    }

    override fun loadLibraryAsset(path: String?, bank: Int, preset: Int) {
        val gen = loadGeneration.incrementAndGet()
        if (path.isNullOrBlank()) {
            loadedLibraryPath = null
            loadedFileMtime = -1L
            externalBufferRef.set(null)
            return
        }
        val mtime = runCatching { File(path).lastModified() }.getOrDefault(0L)
        if (path == loadedLibraryPath && mtime == loadedFileMtime && externalBufferRef.get() != null) return
        loadedLibraryPath = path
        loadedFileMtime = mtime
        loaderExecutor.execute {
            val loaded = AlchemyAudioImporter.getCachedOrLoadSync(path)
            if (loadGeneration.get() == gen) {
                externalBufferRef.set(loaded)
            }
        }
    }

    override fun loadLibraryAssetSync(path: String?, bank: Int, preset: Int) {
        loadGeneration.incrementAndGet()
        val srcEnum = AlchemySourceId.entries[pSourceId.coerceIn(0, AlchemySourceId.entries.lastIndex)]
        builtInBuffer = AlchemyBuiltInSources.get(srcEnum)
        builtInCacheIndex = pSourceId
        if (path.isNullOrBlank()) {
            loadedLibraryPath = null
            loadedFileMtime = -1L
            externalBufferRef.set(null)
            return
        }
        loadedLibraryPath = path
        loadedFileMtime = runCatching { File(path).lastModified() }.getOrDefault(0L)
        externalBufferRef.set(AlchemyAudioImporter.getCachedOrLoadSync(path))
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        val vel = velocity.coerceIn(0.05f, 1f)
        val clampedPitch = pitch.coerceIn(12, 115)

        // 1. Reuse existing voice for same noteId (or same pitch when noteId == 0)
        var targetIdx = -1
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            if (v.active && ((noteId != 0L && v.noteId == noteId) || (noteId == 0L && v.note == clampedPitch))) {
                targetIdx = i
                break
            }
        }
        // 2. Otherwise pick an inactive voice
        if (targetIdx < 0) {
            for (i in 0 until MAX_VOICES) {
                if (!voices[i].active) {
                    targetIdx = i
                    break
                }
            }
        }
        // 3. Smart Voice Stealing: prefer quietest releasing voice first, else oldest active voice
        if (targetIdx < 0) {
            var bestRelIdx = -1
            var lowestRelEnv = Float.MAX_VALUE
            for (i in 0 until MAX_VOICES) {
                val v = voices[i]
                if (v.envStage == 4 && v.envLevel < lowestRelEnv) {
                    lowestRelEnv = v.envLevel
                    bestRelIdx = i
                }
            }
            if (bestRelIdx >= 0) {
                targetIdx = bestRelIdx
            } else {
                var oldestAge = Long.MAX_VALUE
                for (i in 0 until MAX_VOICES) {
                    if (voices[i].age < oldestAge) {
                        oldestAge = voices[i].age
                        targetIdx = i
                    }
                }
            }
            granular.releaseVoiceGrains(targetIdx, voices[targetIdx].envLevel)
        }

        val mat = AlchemyModalMaterial.entries[pModalMaterial.coerceIn(0, 4)]
        val effBright = (pModalBright + pMacroSparkle * 0.35f - pMacroDark * 0.32f).coerceIn(0f, 1f)
        voices[targetIdx].noteOn(
            noteId = noteId,
            note = clampedPitch,
            velocity = vel,
            age = ++noteAgeCounter,
            material = mat,
            brightness = effBright
        )
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        for (i in 0 until MAX_VOICES) {
            val v = voices[i]
            val matches = if (noteId != 0L) v.noteId == noteId else v.note == pitch
            if (v.active && matches && v.keyHeld) {
                v.keyHeld = false
                if (sustainPedal) {
                    v.sustained = true
                } else {
                    v.release()
                }
            }
        }
    }

    override fun allNotesOff() {
        sustainPedal = false
        for (i in 0 until MAX_VOICES) voices[i].reset()
        granular.reset()
        svf.reset()
        spaceWash.reset()
        dcX1L = 0f; dcY1L = 0f
        dcX1R = 0f; dcY1R = 0f
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in 0 until MAX_VOICES) if (voices[i].active) c++
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        val count = frames.coerceAtMost(minOf(left.size, right.size))
        if (count <= 0) return

        val activeBuf = externalBufferRef.get() ?: builtInBuffer
        val srcSamples = activeBuf.samples
        val srcLen = srcSamples.size
        val sampleRateRatio = activeBuf.sampleRate.toFloat() / sampleRate

        // Snapshot volatile params once per audio block (lock-free!)
        val mAtmos = pMacroAtmos
        val mMotion = pMacroMotion
        val mSparkle = pMacroSparkle
        val mDark = pMacroDark

        val effGrainSizeMs = (pGrainSizeMs + mAtmos * 95f).coerceIn(15f, 350f)
        val effDensity = (pDensity + mAtmos * 8f).coerceIn(2f, 32f)
        val effStereo = (pStereoSpread + mAtmos * 0.35f).coerceIn(0f, 1f)
        val targetSpaceMix = (pSpaceMix + mAtmos * 0.38f).coerceIn(0f, 0.84f)
        val targetSpaceFb = (0.54f + mAtmos * 0.20f).coerceIn(0.32f, 0.76f)

        val effScanSpeed = (pScanSpeed * (1f + mMotion * 2.2f)).coerceIn(0.05f, 6.0f)
        val effSpray = (pSpray + mMotion * 0.32f).coerceIn(0f, 1f)
        val effReverse = (pReverse + mMotion * 0.36f).coerceIn(0f, 1f)
        val effLfoDepth = (pLfoDepth + mMotion * 0.35f).coerceIn(0f, 1f)

        val effShimmerUp = (pShimmerUp + mSparkle * 0.45f).coerceIn(0f, 0.88f)
        val effModalBright = (pModalBright + mSparkle * 0.36f - mDark * 0.34f).coerceIn(0.04f, 1f)
        val effSubDown = (pSubDown + mDark * 0.40f).coerceIn(0f, 0.82f)
        val targetSat = (pSaturation + mDark * 0.44f).coerceIn(0f, 1f)

        val playMode = AlchemyPlayMode.entries[pPlayMode.coerceIn(0, 3)]
        val arpRate = AlchemyArpRate.entries[pArpRate.coerceIn(0, 2)]
        val modalMat = AlchemyModalMaterial.entries[pModalMaterial.coerceIn(0, 4)]
        val modalExc = AlchemyModalExciter.entries[pModalExciter.coerceIn(0, 2)]
        val filterType = AlchemyFilterType.entries[pFilterType.coerceIn(0, 2)]

        val targetCutoffBase = (pFilterCutoff - mDark * 0.38f + mSparkle * 0.14f).coerceIn(0.04f, 1f)
        val targetFilterRes = pFilterRes.coerceIn(0f, 0.88f)
        val targetBlend = pEngineBlend.coerceIn(0f, 1f)
        val targetMaster = pMasterGain.coerceIn(0f, 1.5f)
        val spaceDamp = (0.36f + mDark * 0.34f).coerceIn(0.16f, 0.78f)
        val effModalDecay = (pModalDecay + mAtmos * 0.9f).coerceIn(0.1f, 5.5f)

        // Advance Morph Ping-Pong & BPM Arp counters
        granular.advanceGlobalScan(count, effScanSpeed, currentBpm, arpRate)

        var activeVoices = 0
        for (vi in 0 until MAX_VOICES) {
            if (voices[vi].active) activeVoices++
        }

        // Fast-path when completely idle (zero active voices, grains, and wash tail)
        if (activeVoices == 0 && !granular.hasActiveGrains() && spaceWash.isSilent()) {
            left.fill(0f, 0, count)
            right.fill(0f, 0, count)
            val scanPos = granular.currentScanPosition(playMode, pHandleAX, pHandleBX, pHandleCX)
            granular.publishTelemetry(srcLen, scanPos, 0f)
            return
        }

        val atkRate = 1f / (pEnvAttack.coerceAtLeast(0.002f) * sampleRate)
        val decRate = 1f / (pEnvDecay.coerceAtLeast(0.02f) * sampleRate)
        val relRate = 1f / (pEnvRelease.coerceAtLeast(0.02f) * sampleRate)
        val susLvl = pEnvSustain.coerceIn(0f, 1f)

        val pitchGlobalShift = pitchBendSemis + tuningOffsetCents * 0.01f
        val rootNote = pRootNote
        val spawnIntervalSamples = (sampleRate / effDensity).coerceAtLeast(280f)
        val chordScaledInterval = if (activeVoices > 2) spawnIntervalSamples * (activeVoices * 0.56f) else spawnIntervalSamples
        val lfoRateHz = pLfoRate * (1f + mMotion * 0.8f)

        val handleAX = pHandleAX; val handleAY = pHandleAY
        val handleBX = pHandleBX; val handleBY = pHandleBY
        val handleCX = pHandleCX; val handleCY = pHandleCY
        val pitchSpray = pPitchSpray
        val grainWindow = pGrainWindow
        val modalInharm = pModalInharm

        // Control-rate smoothing factor (~6 ms time constant per 32-sample sub-block)
        val ctrlSmooth = 0.14f
        val mpeSmooth = 0.22f

        var blockPeak = 0f
        var offset = 0

        // Process in 32-sample control-rate sub-blocks (eliminates per-sample trig/coeff/virtual overhead!)
        while (offset < count) {
            val subLen = minOf(CONTROL_BLOCK, count - offset)
            val invSubLen = 1f / subLen.toFloat()

            // 1. Control-rate LFO (LUT sine) + one-pole parameter smoothing
            lfoPhase += lfoRateHz * (subLen / sampleRate)
            if (lfoPhase >= 1f) lfoPhase -= 1f
            val lfoVal = AlchemyFastMath.sin01(lfoPhase)

            val prevSpaceMix = smoothSpaceMix
            val prevMaster = smoothMasterGain * 0.52f

            smoothCutoffNorm += (targetCutoffBase - smoothCutoffNorm) * ctrlSmooth
            smoothFilterRes += (targetFilterRes - smoothFilterRes) * ctrlSmooth
            smoothSpaceMix += (targetSpaceMix - smoothSpaceMix) * ctrlSmooth
            smoothSpaceFb += (targetSpaceFb - smoothSpaceFb) * ctrlSmooth
            smoothMasterGain += (targetMaster - smoothMasterGain) * ctrlSmooth
            smoothEngineBlend += (targetBlend - smoothEngineBlend) * ctrlSmooth
            smoothSaturation += (targetSat - smoothSaturation) * ctrlSmooth

            val curMaster = smoothMasterGain * 0.52f
            val masterStep = (curMaster - prevMaster) * invSubLen

            // Fast cutoff Hz conversion using fastPow2 (100 * 190^norm == 100 * 2^(norm * 7.569856))
            val effCutoffNorm = (smoothCutoffNorm + lfoVal * effLfoDepth * 0.16f).coerceIn(0.04f, 1f)
            val cutoffHz = (100f * AlchemyFastMath.fastPow2(effCutoffNorm * 7.569856f)).coerceIn(50f, sampleRate * 0.43f)
            svf.setParams(cutoffHz, smoothFilterRes)

            // Equal-power Grain <-> Modal crossfade via LUT
            val blend = smoothEngineBlend.coerceIn(0f, 1f)
            val blendPan = blend * 2f - 1f
            val grainGain = AlchemyFastMath.panLeft(blendPan)
            val modalGain = AlchemyFastMath.panRight(blendPan)
            val needGranular = grainGain > 0.005f || (modalGain > 0.005f && modalExc == AlchemyModalExciter.GRAIN_FEED)
            val needModal = modalGain > 0.005f

            // 2. Control-rate voice pitch, modal resonator params, ADSR ramp, and grain spawning
            for (vi in 0 until MAX_VOICES) {
                val v = voices[vi]
                if (!v.active) {
                    voiceEnvStart[vi] = 0f
                    voiceEnvStep[vi] = 0f
                    continue
                }
                v.mpeBendSmooth += (v.mpeBendTarget - v.mpeBendSmooth) * mpeSmooth
                val totalPitchShift = pitchGlobalShift + v.mpeBendSmooth
                val semitonesFromRoot = (v.note + totalPitchShift) - rootNote
                v.grainPitchRatio = (AlchemyFastMath.fastPow2(semitonesFromRoot / 12f) * sampleRateRatio).coerceIn(0.0625f, 16f)
                val freqHz = (440f * AlchemyFastMath.fastPow2((v.note + totalPitchShift - 69f) / 12f)).coerceIn(20f, sampleRate * 0.42f)
                v.noteFreqHz = freqHz

                if (needModal) {
                    v.modal.updateParameters(
                        freqHz = freqHz,
                        material = modalMat,
                        decaySec = effModalDecay,
                        brightness = effModalBright,
                        inharmonicity = modalInharm
                    )
                }

                val eStart = v.envLevel
                val eEnd = v.advanceEnvelopeControlBlock(subLen, atkRate, decRate, susLvl, relRate)
                voiceEnvStart[vi] = eStart
                voiceEnvStep[vi] = (eEnd - eStart) * invSubLen

                if (!v.active) {
                    granular.releaseVoiceGrains(vi, eStart)
                    continue
                }

                if (needGranular && v.envStage != 0) {
                    v.grainSpawnCounter -= subLen.toFloat()
                    if (v.grainSpawnCounter <= 0f) {
                        v.grainSpawnCounter += chordScaledInterval
                        granular.spawnGrain(
                            voiceIndex = vi,
                            bufferLen = srcLen,
                            basePitchRatio = v.grainPitchRatio,
                            playMode = playMode,
                            aX = handleAX, aY = handleAY,
                            bX = handleBX, bY = handleBY,
                            cX = handleCX, cY = handleCY,
                            grainSizeMs = effGrainSizeMs,
                            spray = effSpray,
                            reverseChance = effReverse,
                            pitchSpray = pitchSpray,
                            shimmerUp = effShimmerUp,
                            subDown = effSubDown,
                            stereoSpread = effStereo,
                            windowType = grainWindow,
                            velocity = v.velocity
                        )
                    }
                }
            }

            // 3. Render Granular Cloud sub-block (Engine A)
            if (needGranular) {
                granular.renderGrainsBlock(
                    samples = srcSamples,
                    voiceEnvStart = voiceEnvStart,
                    voiceEnvStep = voiceEnvStep,
                    outL = subGrainL,
                    outR = subGrainR,
                    frames = subLen
                )
                if (needModal && modalExc == AlchemyModalExciter.GRAIN_FEED) {
                    for (s in 0 until subLen) {
                        subGrainMono[s] = (subGrainL[s] + subGrainR[s]) * 0.5f
                    }
                }
            } else {
                subGrainL.fill(0f, 0, subLen)
                subGrainR.fill(0f, 0, subLen)
            }

            // 4. Render Modal Physical Resonators sub-block (Engine B)
            subModalL.fill(0f, 0, subLen)
            subModalR.fill(0f, 0, subLen)
            if (needModal) {
                for (vi in 0 until MAX_VOICES) {
                    val v = voices[vi]
                    if (!v.active) continue
                    v.modal.processBlockInto(
                        material = modalMat,
                        exciter = modalExc,
                        keyHeld = v.keyHeld || v.sustained,
                        brightness = effModalBright,
                        grainMonoBuf = subGrainMono,
                        freqHz = v.noteFreqHz,
                        envStart = voiceEnvStart[vi],
                        envStep = voiceEnvStep[vi],
                        panL = v.modalPanL,
                        panR = v.modalPanR,
                        outL = subModalL,
                        outR = subModalR,
                        frames = subLen
                    )
                }
            }

            // 5. Blend Granular & Modal
            for (s in 0 until subLen) {
                subMixL[s] = subGrainL[s] * grainGain + subModalL[s] * modalGain
                subMixR[s] = subGrainR[s] * grainGain + subModalR[s] * modalGain
            }

            // 6. Cytomic ZDF SVF Filter (block-level)
            svf.processBlockInPlace(subMixL, subMixR, subLen, filterType)

            // 7. Warm Tape Saturation
            if (smoothSaturation > 0.01f) {
                val satDrive = 1f + smoothSaturation * 2.2f
                val satComp = 1f / (1f + smoothSaturation * 0.52f)
                for (s in 0 until subLen) {
                    subMixL[s] = AlchemyFastMath.fastTanh(subMixL[s] * satDrive) * satComp
                    subMixR[s] = AlchemyFastMath.fastTanh(subMixR[s] * satDrive) * satComp
                }
            }

            // 8. Compact Stereo Space Wash (smoothed mix across sub-block)
            spaceWash.processBlockInPlace(
                bufL = subMixL,
                bufR = subMixR,
                frames = subLen,
                mixStart = prevSpaceMix,
                mixEnd = smoothSpaceMix,
                feedback = smoothSpaceFb,
                damp = spaceDamp
            )

            // 9. Smoothed Master Gain + DC Blocker (1e-15f flush) + Safety Soft Limiter
            var mGain = prevMaster
            for (s in 0 until subLen) {
                val rawL = subMixL[s] * mGain
                val rawR = subMixR[s] * mGain
                mGain += masterStep

                val dcL = rawL - dcX1L + 0.995f * dcY1L
                dcX1L = rawL
                dcY1L = AlchemyFastMath.flush(dcL)

                val dcR = rawR - dcX1R + 0.995f * dcY1R
                dcX1R = rawR
                dcY1R = AlchemyFastMath.flush(dcR)

                val outL = if (dcY1L.isFinite()) FastDspMath.softKneeLimit085(dcY1L * 0.68f) else 0f
                val outR = if (dcY1R.isFinite()) FastDspMath.softKneeLimit085(dcY1R * 0.68f) else 0f
                val dstIdx = offset + s
                left[dstIdx] = outL
                right[dstIdx] = outR

                val p = maxOf(abs(outL), abs(outR))
                if (p > blockPeak) blockPeak = p
            }

            offset += subLen
        }

        val scanPos = granular.currentScanPosition(playMode, handleAX, handleBX, handleCX)
        granular.publishTelemetry(srcLen, scanPos, blockPeak)
    }

    /**
     * Pre-allocated polyphonic voice holding control-rate ADSR, grain spawn scheduler, and a [ModalVoiceResonator].
     */
    private class AlchemyVoice(sampleRate: Float) {
        var active = false
        var keyHeld = false
        var sustained = false
        var noteId = 0L
        var note = 60
        var velocity = 0.85f
        var age = 0L
        var grainPitchRatio = 1f
        var noteFreqHz = 261.63f
        var grainSpawnCounter = 0f
        var mpeBendTarget = 0f
        var mpeBendSmooth = 0f

        var envLevel = 0f
        var envStage = 0 // 0=idle, 1=attack, 2=decay, 3=sustain, 4=release

        val modal = ModalVoiceResonator(sampleRate)
        var modalPanL = 0.707f
        var modalPanR = 0.707f

        fun noteOn(noteId: Long, note: Int, velocity: Float, age: Long, material: AlchemyModalMaterial, brightness: Float) {
            this.active = true
            this.keyHeld = true
            this.sustained = false
            this.noteId = noteId
            this.note = note
            this.velocity = velocity
            this.age = age
            this.mpeBendTarget = 0f
            this.mpeBendSmooth = 0f
            this.grainSpawnCounter = 0f
            this.envStage = 1
            val pan = (((note % 7) - 3) * 0.14f).coerceIn(-0.45f, 0.45f)
            modalPanL = AlchemyFastMath.panLeft(pan)
            modalPanR = AlchemyFastMath.panRight(pan)
            modal.trigger(velocity, brightness, material)
        }

        fun release() {
            if (envStage != 0) envStage = 4
        }

        fun reset() {
            active = false
            keyHeld = false
            sustained = false
            noteId = 0L
            mpeBendTarget = 0f
            mpeBendSmooth = 0f
            envLevel = 0f
            envStage = 0
            modal.reset()
        }

        /** Advances ADSR envelope by [subFrames] samples at control rate (32x cheaper, linearly ramped per sample). */
        fun advanceEnvelopeControlBlock(
            subFrames: Int,
            atkRate: Float,
            decRate: Float,
            susLvl: Float,
            relRate: Float
        ): Float {
            val n = subFrames.toFloat()
            when (envStage) {
                1 -> {
                    envLevel += atkRate * n
                    if (envLevel >= 1f) {
                        envLevel = 1f
                        envStage = 2
                    }
                }
                2 -> {
                    val alpha = (decRate * 4.5f * n).coerceIn(0.0005f, 0.85f)
                    envLevel += (susLvl - envLevel) * alpha
                    if (abs(envLevel - susLvl) < 0.002f) {
                        envLevel = susLvl
                        envStage = 3
                    }
                }
                3 -> {
                    envLevel += (susLvl - envLevel) * (0.002f * n).coerceAtMost(0.25f)
                }
                4 -> {
                    val mult = (1f - (relRate * 4.8f * n).coerceIn(0.0005f, 0.65f))
                    envLevel *= mult
                    if (envLevel <= 0.0008f) {
                        envLevel = 0f
                        envStage = 0
                        active = false
                    }
                }
            }
            return envLevel
        }
    }
}
