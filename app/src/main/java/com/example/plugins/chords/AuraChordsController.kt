package com.example.plugins.chords

import android.content.Context
import android.net.Uri
import com.example.audio.AudioEngine
import com.example.audio.ScaleCatalog
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.data.TrackWithDetails
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginParamsJson
import com.example.viewmodel.LiveMidiRecorder
import com.example.viewmodel.QuantizeGrid
import com.example.viewmodel.StudioNoteHistory
import com.example.viewmodel.StudioUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random

/**
 * Self-contained ViewModel controller for **AuraChords** (Cthulhu + Scaler 3).
 * Owns its own [StateFlow] so `StudioUiState` constructor stays completely untouched!
 */
internal class AuraChordsController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val liveRecorder: LiveMidiRecorder,
    private val noteHistory: StudioNoteHistory,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val onPendingClipSelected: (Long) -> Unit = {}
) {
    private val _state = MutableStateFlow(AuraChordsState())
    val state: StateFlow<AuraChordsState> = _state.asStateFlow()

    private var arpJob: Job? = null
    private var strumJob: Job? = null
    private var quickAuditionJob: Job? = null
    private var previewJob: Job? = null
    private var activeLivePitches: List<Int> = emptyList()
    private val soundingLivePitches = LinkedHashSet<Int>()
    private val soundingArpPitches = LinkedHashSet<Int>()
    private var activeLiveTrackId: Long? = null
    private var heldPadIndex: Int? = null
    private var livePressGeneration: Long = 0L
    private var liveRandom = Random(System.currentTimeMillis())

    /**
     * Syncs AuraChords state whenever the selected track changes or its persisted JSON updates.
     */
    fun syncFromSelectedTrack(track: TrackEntity?) {
        if (track == null) return
        val cur = _state.value
        val parsed = AuraChordsTrackConfig.fromJson(track.midiFxConfigJson)
        if (cur.trackId != track.id) {
            stopLiveArpAndRelease()
            stopProgressionPreview()
            _state.value = AuraChordsState(
                trackId = track.id,
                activeTab = cur.activeTab,
                config = parsed,
                lastSelectedChord = parsed.resolvedPads().firstOrNull()
            )
        } else if (parsed.toJson() != cur.config.toJson()) {
            _state.update { it.copy(config = parsed) }
        }
    }

    private fun updateAndPersistConfig(transform: (AuraChordsTrackConfig) -> AuraChordsTrackConfig) {
        val track = uiState.value.selectedTrack?.track ?: return
        val currentCfg = if (_state.value.trackId == track.id) {
            _state.value.config
        } else {
            AuraChordsTrackConfig.fromJson(track.midiFxConfigJson)
        }
        val nextCfg = transform(currentCfg)
        _state.update { it.copy(trackId = track.id, config = nextCfg) }
        val json = nextCfg.toJson()
        scope.launch {
            repository.updateTrack(track.copy(midiFxConfigJson = json))
        }
    }

    /**
     * Updates a specific track's AuraChords MIDI FX config (used by the PluginTilesDrawer tile!).
     */
    fun updateTrackMidiFxConfig(trackId: Long, transform: (AuraChordsTrackConfig) -> AuraChordsTrackConfig) {
        val track = uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val curCfg = AuraChordsTrackConfig.fromJson(track.midiFxConfigJson)
        val nextCfg = transform(curCfg)
        if (_state.value.trackId == trackId) {
            _state.update { it.copy(config = nextCfg) }
        }
        val json = nextCfg.toJson()
        scope.launch {
            repository.updateTrack(track.copy(midiFxConfigJson = json))
        }
    }

    fun setActiveTab(tab: Int) {
        _state.update { it.copy(activeTab = tab.coerceIn(0, 1)) }
    }

    fun selectBank(bankId: String) {
        val bank = AuraChordBankCatalog.findById(bankId)
        stopLiveArpAndRelease()
        updateAndPersistConfig { cfg ->
            cfg.copy(
                bankId = bank.id,
                transposeRoot = bank.defaultRoot,
                scaleId = bank.defaultScaleId
            )
        }
        _state.update { it.copy(lastVoicedPitches = emptyList(), lastSelectedChord = bank.chords.firstOrNull()) }
    }

    fun setTransposeRoot(rootPc: Int) {
        val clamped = ((rootPc % 12) + 12) % 12
        updateAndPersistConfig { it.copy(transposeRoot = clamped) }
    }

    fun setScaleId(scaleId: String) {
        updateAndPersistConfig { it.copy(scaleId = scaleId) }
    }

    fun setVoiceLeadingMode(mode: VoiceLeadingMode) {
        updateAndPersistConfig { it.copy(voiceLeading = mode) }
    }

    fun cycleVoiceLeadingMode() {
        val cur = _state.value.config.voiceLeading
        val all = VoiceLeadingMode.entries
        setVoiceLeadingMode(all[(all.indexOf(cur) + 1) % all.size])
    }

    fun setVoicingStyle(style: VoicingStyle) {
        updateAndPersistConfig { it.copy(voicing = style) }
    }

    fun setStrumMs(ms: Float) {
        updateAndPersistConfig { it.copy(strumMs = ms.coerceIn(0f, 45f)) }
    }

    fun setHumanize(amount: Float) {
        updateAndPersistConfig { it.copy(humanize = amount.coerceIn(0f, 1f)) }
    }

    fun toggleMidiFxEnabled() {
        updateAndPersistConfig { cfg ->
            val nextEn = !cfg.enabled
            // When enabling MIDI FX for the first time with both modes off, activate Chord Trigger
            val nextCt = if (nextEn && !cfg.chordTriggerEnabled && !cfg.arpEnabled) true else cfg.chordTriggerEnabled
            cfg.copy(enabled = nextEn, chordTriggerEnabled = nextCt)
        }
    }

    fun toggleChordTriggerMode() {
        updateAndPersistConfig { cfg ->
            val nextCt = !cfg.chordTriggerEnabled
            cfg.copy(
                chordTriggerEnabled = nextCt,
                enabled = if (nextCt) true else (cfg.arpEnabled && cfg.enabled)
            )
        }
    }

    fun toggleArpEnabled() {
        val willEnable = !_state.value.config.arpEnabled
        if (!willEnable) {
            stopLiveArpAndRelease()
        }
        updateAndPersistConfig { cfg ->
            cfg.copy(
                arpEnabled = willEnable,
                enabled = if (willEnable) true else (cfg.chordTriggerEnabled && cfg.enabled)
            )
        }
    }

    fun toggleLatchEnabled() {
        val willEnable = !_state.value.config.latchEnabled
        if (!willEnable) {
            stopLiveArpAndRelease()
        }
        updateAndPersistConfig { it.copy(latchEnabled = willEnable) }
    }

    fun selectArpMotion(motionId: String) {
        val preset = AuraArpMotionCatalog.findById(motionId)
        updateAndPersistConfig { cfg ->
            cfg.copy(
                arpMotionId = preset.id,
                arpLength = preset.length,
                arpRate = preset.rate,
                arpSwing = preset.swing,
                arpGate = preset.gate,
                arpSteps = preset.steps
            )
        }
    }

    fun setArpLength(len: Int) = updateAndPersistConfig { it.copy(arpLength = len.coerceIn(4, 16)) }
    fun setArpRate(rate: ArpGridRate) = updateAndPersistConfig { it.copy(arpRate = rate) }
    fun setArpSwing(swing: Float) = updateAndPersistConfig { it.copy(arpSwing = swing.coerceIn(0f, 0.60f)) }
    fun setArpGate(gate: Float) = updateAndPersistConfig { it.copy(arpGate = gate.coerceIn(0.15f, 1f)) }

    fun updateArpStep(stepIndex: Int, transform: (ArpStepSpec) -> ArpStepSpec) {
        updateAndPersistConfig { cfg ->
            val list = cfg.arpSteps.toMutableList()
            while (list.size < 16) list.add(ArpStepSpec())
            if (stepIndex in 0..15) {
                list[stepIndex] = transform(list[stepIndex])
            }
            cfg.copy(arpSteps = list)
        }
    }

    // ==================== LIVE PAD PLAY + RECORDING ====================

    fun onPadPressed(padIndex: Int, chord: ChordPadSpec) {
        val trackDetails = uiState.value.selectedTrack ?: return
        val cfg = _state.value.config
        stopProgressionPreview()

        // If Latch is active and user taps the already latched pad, toggle it OFF!
        if (cfg.latchEnabled && _state.value.latchedPadIndex == padIndex) {
            stopLiveArpAndRelease()
            return
        }

        val prevVoicing = _state.value.lastVoicedPitches.takeIf { it.isNotEmpty() }
        val voiced = VoiceLeadingEngine.voiceChord(
            chord = chord,
            previousVoicing = prevVoicing,
            voiceLeadingMode = cfg.voiceLeading,
            voicingStyle = cfg.voicing,
            baseOctave = uiState.value.playSurfaceOctave.coerceIn(3, 5)
        )

        heldPadIndex = padIndex
        _state.update {
            it.copy(
                activePadIndex = padIndex,
                latchedPadIndex = if (cfg.latchEnabled) padIndex else null,
                lastSelectedChord = chord,
                lastVoicedPitches = voiced
            )
        }

        // Always stop any prior live notes or arp cleanly before starting the new pad!
        if (cfg.arpEnabled) {
            startLiveArpLoop(trackDetails, voiced)
        } else {
            arpJob?.cancel()
            arpJob = null
            releaseLiveNotesOnly()
            playVoicedChordLive(trackDetails, voiced, cfg)
        }
    }

    fun onPadReleased(padIndex: Int) {
        val cfg = _state.value.config
        if (heldPadIndex != null && heldPadIndex != padIndex) {
            // Another pad became active before this finger lifted — don't cut off the newer pad!
            return
        }
        heldPadIndex = null
        if (cfg.latchEnabled) {
            // Keep latched notes / arp running until next pad press or latch off!
            _state.update { it.copy(activePadIndex = null) }
            return
        }
        _state.update { it.copy(activePadIndex = null) }
        if (cfg.arpEnabled) {
            stopLiveArpAndRelease()
        } else {
            releaseLiveNotesOnly()
        }
    }

    private fun playVoicedChordLive(
        trackDetails: TrackWithDetails,
        voiced: List<Int>,
        cfg: AuraChordsTrackConfig
    ) {
        // Always cancel any pending strum coroutine & bump generation so NO stale delayed NoteOn can ever fire!
        livePressGeneration++
        val myGen = livePressGeneration
        strumJob?.cancel()
        strumJob = null

        val uniqueVoiced = voiced.distinct()
        val trackId = trackDetails.track.id
        activeLiveTrackId = trackId
        activeLivePitches = uniqueVoiced
        val strumMs = cfg.strumMs.coerceIn(0f, 45f).toLong()
        val hum = cfg.humanize.coerceIn(0f, 1f)
        val recording = uiState.value.isRecording && audioEngine.isPlaying.value
        val beatNow = audioEngine.playheadBeat.value
        val qGrid = uiState.value.quantizeGrid
        val replaceMode = uiState.value.isReplaceRecordingMode

        if (strumMs <= 0L) {
            uniqueVoiced.forEach { pitch ->
                val jitterVel = if (hum > 0.01f) (liveRandom.nextInt(-10, 11) * hum).toInt() else 0
                val vel = (102 + jitterVel).coerceIn(32, 127)
                soundingLivePitches.add(pitch)
                audioEngine.auditionNoteOn(trackId, pitch, vel, bypassMidiFx = true)
                if (recording) {
                    val armed = uiState.value.activeSnapshot?.tracks
                        ?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
                    val targets = armed.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
                    targets.forEach { t ->
                        liveRecorder.onNotePressed(t, pitch, beatNow, vel, qGrid, replaceMode)
                    }
                } else {
                    liveRecorder.captureFlashbackNoteOn(trackId, pitch, beatNow, vel, false)
                    if (!uiState.value.hasMidiFlashback) uiState.update { it.copy(hasMidiFlashback = true) }
                }
            }
            return
        }

        strumJob = scope.launch {
            uniqueVoiced.forEachIndexed { idx, pitch ->
                if (idx > 0) delay(strumMs)
                if (!isActive || myGen != livePressGeneration) return@launch
                val jitterVel = if (hum > 0.01f) (liveRandom.nextInt(-10, 11) * hum).toInt() else 0
                val vel = (102 + jitterVel).coerceIn(32, 127)
                soundingLivePitches.add(pitch)
                audioEngine.auditionNoteOn(trackId, pitch, vel, bypassMidiFx = true)
                if (recording) {
                    val armed = uiState.value.activeSnapshot?.tracks
                        ?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
                    val targets = armed.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
                    val strumBeats = (idx * strumMs / 1000.0) * ((uiState.value.activeSnapshot?.project?.bpm ?: 120.0) / 60.0)
                    targets.forEach { t ->
                        liveRecorder.onNotePressed(t, pitch, beatNow + strumBeats, vel, qGrid, replaceMode)
                    }
                } else {
                    liveRecorder.captureFlashbackNoteOn(trackId, pitch, beatNow, vel, false)
                    if (!uiState.value.hasMidiFlashback) uiState.update { it.copy(hasMidiFlashback = true) }
                }
            }
        }
    }

    private fun releaseLiveNotesOnly() {
        // CRITICAL: Invalidate generation & cancel pending strum BEFORE releasing pitches so zero late notes hang!
        livePressGeneration++
        strumJob?.cancel()
        strumJob = null

        val tid = activeLiveTrackId ?: return
        val pitchesToRelease = LinkedHashSet<Int>(soundingLivePitches.size + soundingArpPitches.size + activeLivePitches.size).apply {
            addAll(soundingLivePitches)
            addAll(soundingArpPitches)
            addAll(activeLivePitches)
        }
        soundingLivePitches.clear()
        soundingArpPitches.clear()
        activeLivePitches = emptyList()
        if (pitchesToRelease.isEmpty()) return

        val recording = uiState.value.isRecording
        val beatNow = audioEngine.playheadBeat.value
        val qGrid = uiState.value.quantizeGrid
        val replaceMode = uiState.value.isReplaceRecordingMode
        val trackDetails = uiState.value.selectedTrack

        pitchesToRelease.forEach { p ->
            audioEngine.auditionNoteOff(tid, p, bypassMidiFx = true)
            if (recording && trackDetails != null) {
                val armed = uiState.value.activeSnapshot?.tracks
                    ?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
                val targets = armed.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
                targets.forEach { t -> liveRecorder.onNoteReleased(t, p, beatNow, qGrid, replaceMode) }
            } else {
                liveRecorder.captureFlashbackNoteOff(tid, p, beatNow)
            }
        }
    }

    private fun startLiveArpLoop(trackDetails: TrackWithDetails, initialVoiced: List<Int>) {
        arpJob?.cancel()
        releaseLiveNotesOnly()
        val trackId = trackDetails.track.id
        activeLiveTrackId = trackId

        arpJob = scope.launch {
            var stepCounter = 0
            var soundingPitches = emptyList<Int>()
            try {
                while (isActive) {
                    val curState = _state.value
                    val cfg = curState.config
                    val voiced = curState.lastVoicedPitches.ifEmpty { initialVoiced }
                    val patLen = cfg.arpLength.coerceIn(4, 16)
                    val stepIdx = stepCounter % patLen
                    val spec = cfg.arpSteps.getOrNull(stepIdx) ?: ArpStepSpec()

                    val bpm = uiState.value.activeSnapshot?.project?.bpm?.coerceIn(40.0, 240.0) ?: 120.0
                    val stepBeats = cfg.arpRate.stepBeats
                    val baseStepMs = (stepBeats * 60_000.0 / bpm).coerceAtLeast(35.0)
                    val swingFactor = if (stepCounter % 2 == 0) {
                        1.0 + cfg.arpSwing * 0.48
                    } else {
                        1.0 - cfg.arpSwing * 0.48
                    }
                    val actualStepMs = (baseStepMs * swingFactor).coerceAtLeast(30.0).toLong()
                    val gateMs = (actualStepMs * cfg.arpGate.coerceIn(0.15f, 0.98f)).toLong().coerceAtLeast(20L)

                    _state.update { it.copy(playingArpStep = stepIdx) }

                    if (spec.enabled) {
                        if (spec.tie && soundingPitches.isNotEmpty()) {
                            // Sustain tied notes smoothly across this step!
                            delay(actualStepMs)
                        } else {
                            // Release previous sounding step
                            soundingPitches.forEach { p ->
                                soundingArpPitches.remove(p)
                                audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true)
                            }
                            val pitches = AuraArpEngine.resolveStepPitches(
                                sortedVoiced = voiced,
                                selector = spec.noteSelector,
                                octaveOffset = spec.octaveOffset,
                                random = liveRandom
                            ).distinct()
                            val hum = cfg.humanize.coerceIn(0f, 1f)
                            val velJitter = if (hum > 0.01f) (liveRandom.nextInt(-10, 11) * hum).toInt() else 0
                            val vel = (spec.velocity + velJitter).coerceIn(24, 127)
                            val beatNow = audioEngine.playheadBeat.value
                            val recording = uiState.value.isRecording && audioEngine.isPlaying.value
                            val durBeats = (stepBeats * cfg.arpGate).coerceAtLeast(0.08)

                            pitches.forEach { p ->
                                soundingArpPitches.add(p)
                                audioEngine.auditionNoteOn(trackId, p, vel, bypassMidiFx = true)
                                if (recording) {
                                    val armed = uiState.value.activeSnapshot?.tracks
                                        ?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
                                    val targets = armed.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
                                    targets.forEach { t ->
                                        liveRecorder.recordCapturedNote(
                                            t, p, beatNow, durBeats, vel, QuantizeGrid.OFF,
                                            uiState.value.isReplaceRecordingMode
                                        )
                                    }
                                } else {
                                    liveRecorder.captureFlashbackNoteOn(trackId, p, beatNow, vel, true)
                                }
                            }
                            soundingPitches = pitches

                            delay(gateMs)
                            // Check if next step is tied; if not, release gate!
                            val nextStep = _state.value.config.arpSteps.getOrNull((stepIdx + 1) % patLen)
                            if (nextStep == null || !nextStep.enabled || !nextStep.tie) {
                                soundingPitches.forEach { p ->
                                    soundingArpPitches.remove(p)
                                    audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true)
                                }
                                soundingPitches = emptyList()
                            }
                            val restMs = (actualStepMs - gateMs).coerceAtLeast(0L)
                            if (restMs > 0L) delay(restMs)
                        }
                    } else {
                        soundingPitches.forEach { p ->
                            soundingArpPitches.remove(p)
                            audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true)
                        }
                        soundingPitches = emptyList()
                        delay(actualStepMs)
                    }
                    stepCounter++
                }
            } finally {
                // CRITICAL: Always release sounding arp notes even on CancellationException!
                soundingPitches.forEach { p ->
                    soundingArpPitches.remove(p)
                    audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true)
                }
            }
        }
    }

    fun stopLiveArpAndRelease() {
        arpJob?.cancel()
        arpJob = null
        quickAuditionJob?.cancel()
        quickAuditionJob = null
        releaseLiveNotesOnly()
        activeLiveTrackId?.let { tid ->
            // Safety release all active voices if latched
            if (_state.value.latchedPadIndex != null) {
                for (p in _state.value.lastVoicedPitches.distinct()) {
                    audioEngine.auditionNoteOff(tid, p, bypassMidiFx = true)
                }
            }
        }
        heldPadIndex = null
        _state.update { it.copy(activePadIndex = null, latchedPadIndex = null, playingArpStep = -1) }
    }

    // ==================== AUDITION SINGLE CHORD (SUGGEST POPOVER) ====================

    fun auditionChordQuick(chord: ChordPadSpec) {
        val trackId = uiState.value.selectedTrack?.track?.id ?: return
        val cfg = _state.value.config
        val voiced = VoiceLeadingEngine.voiceChord(
            chord = chord,
            previousVoicing = _state.value.lastVoicedPitches.takeIf { it.isNotEmpty() },
            voiceLeadingMode = cfg.voiceLeading,
            voicingStyle = cfg.voicing,
            baseOctave = 4
        ).distinct()
        quickAuditionJob?.cancel()
        quickAuditionJob = scope.launch {
            val triggered = mutableListOf<Int>()
            try {
                val strum = cfg.strumMs.coerceIn(0f, 35f).toLong()
                voiced.forEachIndexed { idx, p ->
                    if (strum > 0L && idx > 0) delay(strum)
                    if (!isActive) return@launch
                    triggered.add(p)
                    audioEngine.auditionNoteOn(trackId, p, 98, bypassMidiFx = true)
                }
                delay(540)
            } finally {
                triggered.forEach { p -> audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true) }
            }
        }
    }

    // ==================== PROGRESSION STRIP & LOOPED PREVIEW ====================

    fun addChordToProgression(chord: ChordPadSpec) {
        updateAndPersistConfig { cfg ->
            if (cfg.progression.size >= 8) return@updateAndPersistConfig cfg
            val slot = ProgressionSlot(
                id = "ps_${System.currentTimeMillis()}_${cfg.progression.size}",
                chord = chord,
                lengthBeats = 4.0
            )
            cfg.copy(progression = cfg.progression + slot)
        }
        _state.update { it.copy(lastSelectedChord = chord) }
    }

    fun cycleProgressionSlotLength(slotId: String) {
        updateAndPersistConfig { cfg ->
            cfg.copy(progression = cfg.progression.map { if (it.id == slotId) it.cycleLength() else it })
        }
    }

    fun removeProgressionSlot(slotId: String) {
        updateAndPersistConfig { cfg ->
            cfg.copy(progression = cfg.progression.filterNot { it.id == slotId })
        }
    }

    fun moveProgressionSlot(fromIdx: Int, toIdx: Int) {
        updateAndPersistConfig { cfg ->
            val list = cfg.progression.toMutableList()
            if (fromIdx !in list.indices || toIdx !in list.indices) return@updateAndPersistConfig cfg
            val item = list.removeAt(fromIdx)
            list.add(toIdx, item)
            cfg.copy(progression = list)
        }
    }

    fun clearProgression() {
        stopProgressionPreview()
        updateAndPersistConfig { it.copy(progression = emptyList()) }
    }

    fun toggleProgressionPreview() {
        if (_state.value.isPreviewingProgression) {
            stopProgressionPreview()
            return
        }
        val trackId = uiState.value.selectedTrack?.track?.id ?: return
        val cfg = _state.value.config
        val prog = cfg.progression
        if (prog.isEmpty()) {
            uiState.update { it.copy(toastMessage = "Добавьте аккорды в ленту прогрессии (кнопка +)") }
            return
        }

        stopLiveArpAndRelease()
        _state.update { it.copy(isPreviewingProgression = true, previewingSlotIndex = 0) }

        previewJob = scope.launch {
            while (isActive) {
                val curCfg = _state.value.config
                val curProg = curCfg.progression
                if (curProg.isEmpty()) break
                val bpm = uiState.value.activeSnapshot?.project?.bpm?.coerceIn(40.0, 240.0) ?: 120.0
                val baked = AuraArpEngine.bakeProgression(curProg, curCfg, bpm = bpm)
                val totalBeats = curProg.sumOf { it.lengthBeats }.coerceAtLeast(1.0)
                val slotStarts = DoubleArray(curProg.size)
                var acc = 0.0
                for (i in curProg.indices) {
                    slotStarts[i] = acc
                    acc += curProg[i].lengthBeats
                }

                // Event-driven playback at 12ms resolution
                val loopStartMs = System.currentTimeMillis()
                val msPerBeat = 60_000.0 / bpm
                val triggeredOn = BooleanArray(baked.size)
                val triggeredOff = BooleanArray(baked.size)

                while (isActive) {
                    val elapsedBeats = (System.currentTimeMillis() - loopStartMs) / msPerBeat
                    if (elapsedBeats >= totalBeats) break

                    // Update active previewing slot indicator
                    var activeSlot = 0
                    for (i in slotStarts.indices) {
                        if (elapsedBeats >= slotStarts[i]) activeSlot = i
                    }
                    if (_state.value.previewingSlotIndex != activeSlot) {
                        _state.update { it.copy(previewingSlotIndex = activeSlot) }
                    }

                    for (i in baked.indices) {
                        val n = baked[i]
                        if (!triggeredOn[i] && elapsedBeats >= n.startBeat) {
                            triggeredOn[i] = true
                            audioEngine.auditionNoteOn(trackId, n.pitch, n.velocity, bypassMidiFx = true)
                        }
                        if (triggeredOn[i] && !triggeredOff[i] && elapsedBeats >= n.startBeat + n.durationBeats) {
                            triggeredOff[i] = true
                            audioEngine.auditionNoteOff(trackId, n.pitch, bypassMidiFx = true)
                        }
                    }
                    delay(12)
                }

                // Release any lingering notes at loop end
                for (i in baked.indices) {
                    if (triggeredOn[i] && !triggeredOff[i]) {
                        audioEngine.auditionNoteOff(trackId, baked[i].pitch, bypassMidiFx = true)
                    }
                }
            }
        }
    }

    fun stopProgressionPreview() {
        previewJob?.cancel()
        previewJob = null
        val trackId = uiState.value.selectedTrack?.track?.id
        if (_state.value.isPreviewingProgression && trackId != null) {
            for (p in 24..100) {
                audioEngine.auditionNoteOff(trackId, p, bypassMidiFx = true)
            }
        }
        _state.update { it.copy(isPreviewingProgression = false, previewingSlotIndex = -1) }
    }

    // ==================== IMPORT .MID FILE INTO PADS ====================

    fun importMidiFileUri(uri: Uri, displayName: String?) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        MidiFileParser.parse(stream, maxPads = 12)
                    }
                }.getOrNull()
            }
            if (result == null || result.chords.isEmpty()) {
                uiState.update { it.copy(toastMessage = "В файле .mid не найдено аккордов") }
                return@launch
            }
            val bankName = (displayName ?: "MIDI Import")
                .substringBeforeLast('.')
                .take(28)
            updateAndPersistConfig { cfg ->
                cfg.copy(
                    bankId = AuraChordsTrackConfig.CUSTOM_MIDI_BANK_ID,
                    transposeRoot = 0,
                    customBankName = bankName,
                    customChords = result.chords
                )
            }
            _state.update { it.copy(lastSelectedChord = result.chords.firstOrNull()) }
            uiState.update { it.copy(toastMessage = "Импортировано ${result.chords.size} аккордов из «$bankName»") }
        }
    }

    // ==================== 1-TAP EXPORT TO TIMELINE (WITH UNDO!) ====================

    fun bakeProgressionToClip() {
        val snapshot = uiState.value.activeSnapshot ?: return
        val trackDetails = uiState.value.selectedTrack ?: return
        if (trackDetails.track.isAudioTrack) {
            uiState.update { it.copy(toastMessage = "Выберите MIDI-дорожку для вставки аккордов") }
            return
        }
        val cfg = _state.value.config
        val prog = cfg.progression.ifEmpty {
            // Convenience fallback: use first 4 pads of current bank if progression strip is empty
            cfg.resolvedPads().take(4).mapIndexed { i, c -> ProgressionSlot("auto_$i", c, 4.0) }
        }
        if (prog.isEmpty()) return

        stopProgressionPreview()
        val bpm = snapshot.project.bpm.coerceIn(40.0, 240.0)
        val bakedNotes = AuraArpEngine.bakeProgression(prog, cfg, bpm = bpm)
        if (bakedNotes.isEmpty()) return

        val totalBeats = prog.sumOf { it.lengthBeats }.coerceAtLeast(4.0)
        val neededBeats = ceil(totalBeats / 4.0) * 4.0
        val rawStartBeat = floor(audioEngine.playheadBeat.value / 4.0) * 4.0
        val bankLabel = if (cfg.bankId == AuraChordsTrackConfig.CUSTOM_MIDI_BANK_ID) {
            cfg.customBankName ?: "AuraChords"
        } else {
            AuraChordBankCatalog.findById(cfg.bankId).name
        }
        val desiredName = if (cfg.arpEnabled) "Arp · $bankLabel" else "Chords · $bankLabel"

        scope.launch {
            val curSelectedClip = trackDetails.clips.firstOrNull { it.clip.id == uiState.value.selectedClipId }
            val reuseEmptyClip = curSelectedClip != null &&
                curSelectedClip.clip.regionTypeEnum == DefaultRegionType.MIDI &&
                curSelectedClip.notes.isEmpty()

            val targetClipId: Long
            val clipName: String
            if (reuseEmptyClip && curSelectedClip != null) {
                val baseClip = curSelectedClip.clip
                targetClipId = baseClip.id
                clipName = baseClip.name
                val nextLen = maxOf(baseClip.lengthBeats, neededBeats)
                if (nextLen > baseClip.lengthBeats) {
                    repository.updateClip(baseClip.copy(lengthBeats = nextLen))
                }
            } else {
                // Avoid burying the new clip underneath an existing clip at the same startBeat
                val collidesAtStart = trackDetails.clips.any { c ->
                    rawStartBeat >= c.clip.startBeat && rawStartBeat < c.clip.startBeat + c.clip.lengthBeats
                }
                val startBeat = if (collidesAtStart) {
                    val lastEnd = trackDetails.clips.maxOfOrNull { it.clip.startBeat + it.clip.lengthBeats } ?: 0.0
                    ceil(lastEnd / 4.0) * 4.0
                } else {
                    rawStartBeat
                }
                val newClip = MidiClipEntity(
                    trackId = trackDetails.track.id,
                    name = desiredName,
                    startBeat = startBeat,
                    lengthBeats = neededBeats
                )
                targetClipId = repository.addClip(newClip)
                clipName = newClip.name
                noteHistory.pushCreatedClip(targetClipId)
            }

            val entities = bakedNotes.map { n ->
                MidiNoteEntity(
                    clipId = targetClipId,
                    pitch = n.pitch.coerceIn(0, 96),
                    startBeat = n.startBeat,
                    durationBeats = n.durationBeats,
                    velocity = n.velocity.coerceIn(1, 127)
                )
            }
            repository.replaceClipNotes(targetClipId, entities)

            // Guard against Room's async Flow overwriting selectedClipId before the new clip arrives
            onPendingClipSelected(targetClipId)
            uiState.update {
                it.copy(
                    selectedTrackId = trackDetails.track.id,
                    selectedClipId = targetClipId,
                    selectedClipIds = setOf(targetClipId),
                    editingCellInEditorId = null,
                    canUndo = noteHistory.canUndo,
                    canRedo = noteHistory.canRedo,
                    toastMessage = "Вставлено ${entities.size} нот в клип «$clipName»"
                )
            }

            if (cfg.enabled && (cfg.arpEnabled || cfg.chordTriggerEnabled)) {
                _state.update { it.copy(showDisableMidiFxPrompt = true) }
            }
        }
    }

    fun dismissDisableMidiFxPrompt(disableLiveMidiFx: Boolean) {
        _state.update { it.copy(showDisableMidiFxPrompt = false) }
        if (disableLiveMidiFx) {
            updateAndPersistConfig { it.copy(enabled = false) }
            uiState.update { it.copy(toastMessage = "Живой MIDI FX отключён во избежание двойного звучания") }
        }
    }

    /**
     * Generates a bassline strictly following the progression roots, either onto a brand-new
     * bass MIDI track (auto-selecting an AuraDiva / AuraWave bass preset!) or onto the currently selected track.
     */
    fun generateBassLineFromProgression(style: BassLineStyle, createNewBassTrack: Boolean) {
        val snapshot = uiState.value.activeSnapshot ?: return
        val cfg = _state.value.config
        val prog = cfg.progression.ifEmpty {
            cfg.resolvedPads().take(4).mapIndexed { i, c -> ProgressionSlot("auto_$i", c, 4.0) }
        }
        if (prog.isEmpty()) return

        val bassNotes = AuraArpEngine.generateBassLine(prog, style)
        if (bassNotes.isEmpty()) return

        val totalBeats = prog.sumOf { it.lengthBeats }.coerceAtLeast(4.0)
        val startBeat = floor(audioEngine.playheadBeat.value / 4.0) * 4.0
        _state.update { it.copy(showBassGeneratorDialog = false) }

        scope.launch {
            val targetTrackId: Long
            var createdTrackId: Long? = null

            if (createNewBassTrack) {
                // Choose an authentic bass preset from AuraDiva or AuraWave depending on bass style!
                val useWave = style == BassLineStyle.HOUSE_BOUNCE || style == BassLineStyle.PULSE_8
                val pluginId = if (useWave) AuraPluginIds.AURA_WAVE else AuraPluginIds.AURA_DIVA
                val desc = AuraPluginRegistry.getInstrumentDescriptor(pluginId)
                val bassPreset = desc.presets.firstOrNull {
                    it.name.contains("Bass", ignoreCase = true) || it.name.contains("Sub", ignoreCase = true)
                } ?: desc.presets.firstOrNull()
                val params = desc.defaultParams().toMutableMap().apply {
                    bassPreset?.params?.let { putAll(it) }
                }

                val newTrack = TrackEntity(
                    projectId = snapshot.project.id,
                    orderIndex = snapshot.tracks.size,
                    name = "Бас · ${style.labelRu}",
                    colorIndex = (snapshot.tracks.size + 3) % 8,
                    instrumentPluginId = desc.id,
                    instrumentParamsJson = PluginParamsJson.serialize(params),
                    instrumentPresetId = bassPreset?.id,
                    volume = 0.82f,
                    iconKey = TrackIconType.BASS.key,
                    defaultRegionType = DefaultRegionType.MIDI.name
                )
                targetTrackId = repository.addTrack(newTrack)
                createdTrackId = targetTrackId
            } else {
                val sel = uiState.value.selectedTrack
                if (sel == null || sel.track.isAudioTrack) {
                    uiState.update { it.copy(toastMessage = "Выберите MIDI-дорожку или создайте новый бас-трек") }
                    return@launch
                }
                targetTrackId = sel.track.id
            }

            val clip = MidiClipEntity(
                trackId = targetTrackId,
                name = "Bass · ${style.labelRu}",
                startBeat = startBeat,
                lengthBeats = ceil(totalBeats / 4.0) * 4.0
            )
            val clipId = repository.addClip(clip)
            val entities = bassNotes.map { n ->
                MidiNoteEntity(
                    clipId = clipId,
                    pitch = n.pitch.coerceIn(24, 72),
                    startBeat = n.startBeat,
                    durationBeats = n.durationBeats,
                    velocity = n.velocity.coerceIn(1, 127)
                )
            }
            repository.replaceClipNotes(clipId, entities)

            if (createdTrackId != null) {
                noteHistory.pushCreatedTrack(createdTrackId)
            } else {
                noteHistory.pushCreatedClip(clipId)
            }

            uiState.update {
                it.copy(
                    selectedTrackId = targetTrackId,
                    selectedClipId = clipId,
                    canUndo = noteHistory.canUndo,
                    canRedo = noteHistory.canRedo,
                    toastMessage = "Бас-партия (${style.labelRu}) добавлена на таймлайн"
                )
            }
        }
    }

    // ==================== POPOVERS ====================

    fun setShowSuggestPopover(show: Boolean) = _state.update { it.copy(showSuggestPopover = show) }
    fun setShowBassGeneratorDialog(show: Boolean) = _state.update { it.copy(showBassGeneratorDialog = show) }

    fun getCurrentSuggestions(scaleRoot: Int, scaleId: String): VoiceLeadingEngine.ChordSuggestionGroups {
        val scale = ScaleCatalog.findById(scaleId)
        val anchorChord = _state.value.config.progression.lastOrNull()?.chord
            ?: _state.value.lastSelectedChord
            ?: _state.value.config.resolvedPads().firstOrNull()
        return VoiceLeadingEngine.suggestNextChords(anchorChord, scaleRoot, scale)
    }

    fun onCleared() {
        stopLiveArpAndRelease()
        stopProgressionPreview()
    }
}
