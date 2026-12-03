package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.content.Intent
import com.example.audio.AudioClipStore
import com.example.audio.AudioEngine
import com.example.audio.AudioGraphSnapshot
import com.example.audio.AudioRecorderEngine
import com.example.audio.AudioTunerEngine
import com.example.audio.ChordAnalyzer
import com.example.audio.CustomChordSpec
import com.example.audio.ExportCompletedResult
import com.example.audio.ExportRequestConfig
import com.example.audio.ExtendedFxConfig
import com.example.audio.KlopfgeistConfig
import com.example.audio.MasteringAnalyzer
import com.example.audio.MasteringAssistantState
import com.example.audio.ProjectExportEngine
import com.example.audio.ProjectTuningConfig
import com.example.audio.RemixFxState
import com.example.audio.SAMPLE_RATE
import com.example.audio.StereoPeakLevel
import com.example.audio.TunerReading
import com.example.audio.WavExporter
import com.example.data.CellQuantizeStart
import com.example.data.CustomPatchEntity
import com.example.data.DawDatabase
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.EffectType
import com.example.data.GlobalTempoEvent
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.TrackEffectEntity
import com.example.data.TrackEntity
import com.example.data.TrackStackType
import com.example.midi.AppSettingsConfig
import com.example.midi.AppSettingsStore
import com.example.midi.ExternalMidiManager
import com.example.midi.IncomingMidiMessage
import com.example.midi.LearnMidiAssignment
import com.example.midi.LearnMidiTargetType
import com.example.midi.MidiControlBehavior
import com.example.plugin.BrowserLoopItem
import com.example.plugin.BrowserOneShotItem
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamsJson
import com.example.plugins.effects.StudioEffectPlugins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.round

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val database = DawDatabase.getInstance(application)
    private val repository = DawRepository(database.dawDao())
    val clipStore = AudioClipStore(application)
    private val wavExporter = WavExporter(application, clipStore)
    private val projectExportEngine = ProjectExportEngine(application, clipStore)
    private val audioEngine = AudioEngine(clipStore, application)
    private val audioRecorder = AudioRecorderEngine()
    val tunerEngine = AudioTunerEngine()

    private val noteHistory = StudioNoteHistory(maxEntries = 30)
    private val liveRecorder = LiveMidiRecorder(repository, viewModelScope)
    private val pluginController = StudioPluginController(repository)
    private val trackActions = TrackActionsController(application, repository)
    private val externalMidiManager = ExternalMidiManager(application, ::handleExternalMidiMessage)

    private val activeProjectId = MutableStateFlow<Long?>(null)
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    val isPlaying: StateFlow<Boolean> = audioEngine.isPlaying
    val playheadBeat: StateFlow<Double> = audioEngine.playheadBeat
    val meterLevels: StateFlow<Map<Long, StereoPeakLevel>> = audioEngine.meterLevels
    val peakHoldLevels: StateFlow<Map<Long, StereoPeakLevel>> = audioEngine.peakHoldLevels
    val cellProgress: StateFlow<Map<Long, Float>> = audioEngine.cellProgress
    val cpuLoadPercent: StateFlow<Int> = audioEngine.cpuLoadPercent
    val audioInputPeak: StateFlow<Float> = audioRecorder.inputPeak
    val tunerReading: StateFlow<TunerReading> = tunerEngine.reading

    // Dedicated Vocal Pitch Editor state (kept outside StudioUiState to avoid constructor bloat)
    private val _pitchEditorClipId = MutableStateFlow<Long?>(null)
    val pitchEditorClipId: StateFlow<Long?> = _pitchEditorClipId.asStateFlow()

    // Protects newly inserted clips (e.g. from AuraChords) against stale Room snapshot resets
    @Volatile
    private var pendingSelectedClipId: Long? = null

    // Dedicated AuraChords MIDI composer controller & state (outside StudioUiState!)
    internal val auraChords = com.example.plugins.chords.AuraChordsController(
        context = application,
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        liveRecorder = liveRecorder,
        noteHistory = noteHistory,
        uiState = _uiState,
        onPendingClipSelected = { cid -> pendingSelectedClipId = cid }
    )
    val auraChordsState: StateFlow<com.example.plugins.chords.AuraChordsState> = auraChords.state

    // Dedicated AuraOrbit generative & polyrhythmic sequencer controller & state
    internal val auraOrbit = com.example.plugins.orbit.AuraOrbitController(
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        uiState = _uiState,
        noteHistory = noteHistory,
        onPendingClipSelected = { cid -> pendingSelectedClipId = cid }
    )
    val auraOrbitState: StateFlow<com.example.plugins.orbit.AuraOrbitState> = auraOrbit.state

    data class TrackFreezeProgress(
        val trackId: Long,
        val trackName: String,
        val progress: Float
    )

    private val _freezeProgress = MutableStateFlow<TrackFreezeProgress?>(null)
    val freezeProgress: StateFlow<TrackFreezeProgress?> = _freezeProgress.asStateFlow()
    private var freezeJob: Job? = null

    fun resetAllPeakHolds() = audioEngine.resetAllPeakHolds()

    fun readDspTelemetry(outInts: IntArray, outPeak: FloatArray) {
        audioEngine.readDspTelemetry(outInts, outPeak)
    }

    fun readCpuProfilerSnapshot(): com.example.audio.CpuProfilerSnapshot =
        audioEngine.readCpuProfilerSnapshot()

    private var countInJob: Job? = null
    private val noteRepeatJobs = HashMap<Int, Job>()
    private var audioRecordingStartBeat: Double = 0.0
    private var audioRecordingTrackId: Long? = null
    private val heldMidiChordPitches = mutableSetOf<Int>()

    val liveLoopsAndChords = LiveLoopsAndChordsController(
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        clipStore = clipStore,
        uiState = _uiState,
        showToast = { msg -> _uiState.update { it.copy(toastMessage = msg) } },
        pushGraphUpdate = ::pushGraphSnapshot,
        saveUndoSnapshot = { _uiState.value.selectedClipId?.let(::pushUndoSnapshot) }
    )

    val regionOps = RegionOperationsController(
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        clipStore = clipStore,
        uiState = _uiState,
        showToast = { msg -> _uiState.update { it.copy(toastMessage = msg) } },
        saveUndoSnapshot = { _uiState.value.selectedClipId?.let(::pushUndoSnapshot) }
    )

    val editorAndSession = EditorAndSessionController(
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        clipStore = clipStore,
        uiState = _uiState,
        showToast = { msg -> _uiState.update { it.copy(toastMessage = msg) } },
        pushGraphUpdate = ::pushGraphSnapshot,
        saveUndoSnapshot = { _uiState.value.selectedClipId?.let(::pushUndoSnapshot) }
    )

    val mixerAndAuto = MixerAndAutomationController(
        scope = viewModelScope,
        repository = repository,
        audioEngine = audioEngine,
        uiState = _uiState,
        showToast = { msg -> _uiState.update { it.copy(toastMessage = msg) } },
        pushGraphUpdate = ::pushGraphSnapshot
    )

    init {
        val loadedSettings = AppSettingsStore.loadAppSettings(application)
        val loadedLearnMidi = AppSettingsStore.loadLearnMidi(application)
        _uiState.update {
            it.copy(
                part5 = it.part5.copy(
                    appSettings = loadedSettings,
                    learnMidiAssignments = loadedLearnMidi
                ),
                selectRegionsOnTrackSelection = loadedSettings.selectRegionsOnTrackSelection
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            com.example.plugins.sampler.SamplerLibraryManager.init(application)
        }
        audioEngine.setBufferFrames(loadedSettings.ioBufferSize)
        audioEngine.setMultiCoreEnabled(loadedSettings.multiCoreDsp)
        audioEngine.startEngine()
        externalMidiManager.start()

        // Publish meter/playhead/CPU snapshots strictly OFF the RT audio thread at 25 FPS (40 ms) to prevent GC pauses
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                audioEngine.publishUiSnapshotsOffRt()
                delay(40L)
            }
        }

        viewModelScope.launch { repository.allProjects.collect { list -> _uiState.update { it.copy(projects = list) } } }
        viewModelScope.launch { repository.customPatches.collect { list -> _uiState.update { it.copy(customPatches = list) } } }
        viewModelScope.launch { repository.browserFavorites.collect { list -> _uiState.update { it.copy(browserFavorites = list) } } }
        viewModelScope.launch { repository.sampleFolders.collect { list -> _uiState.update { it.copy(sampleFolders = list) } } }
        viewModelScope.launch { externalMidiManager.devices.collect { d -> _uiState.update { it.copy(midiDevices = d) } } }
        viewModelScope.launch { externalMidiManager.lastActivityTimestamp.collect { ts -> _uiState.update { it.copy(lastMidiActivityMs = ts) } } }
        viewModelScope.launch { externalMidiManager.lastNoteSummary.collect { s -> _uiState.update { it.copy(lastMidiNoteSummary = s) } } }

        viewModelScope.launch { audioRecorder.hasAudioFlashback.collect { has -> _uiState.update { it.copy(hasAudioFlashback = has) } } }

        viewModelScope.launch {
            activeProjectId.filterNotNull().flatMapLatest { id -> repository.observeProjectSnapshot(id) }.collect { snapshot ->
                if (snapshot != null) {
                    _uiState.update { state ->
                        val validTrackId = snapshot.tracks.firstOrNull { it.track.id == state.selectedTrackId }?.track?.id
                            ?: snapshot.tracks.firstOrNull()?.track?.id
                        val allClips = snapshot.tracks.flatMap { it.clips }
                        val pending = pendingSelectedClipId
                        val validClipId = when {
                            pending != null && allClips.any { it.clip.id == pending } -> {
                                pendingSelectedClipId = null
                                pending
                            }
                            pending != null && state.selectedClipId == pending -> pending
                            else -> allClips.firstOrNull { it.clip.id == state.selectedClipId }?.clip?.id
                                ?: snapshot.tracks.firstOrNull { it.track.id == validTrackId }?.clips?.firstOrNull()?.clip?.id
                        }
                        state.copy(isLoading = false, activeSnapshot = snapshot, selectedTrackId = validTrackId, selectedClipId = validClipId)
                    }
                    com.example.plugins.effects.vocal.AuraTuneProjectScaleBus.update(
                        root = snapshot.project.keyRoot,
                        scaleId = if (snapshot.project.keyIsMinor) "natural_minor" else "major"
                    )
                    auraChords.syncFromSelectedTrack(_uiState.value.selectedTrack?.track)
                    auraOrbit.syncFromSelectedTrack(_uiState.value.selectedTrack?.track)
                    // Preload any frozen tracks' WAV buffers off the RT audio thread so playback is instant
                    val frozenPaths = snapshot.tracks.mapNotNull { tw ->
                        if (tw.track.isFrozen && !tw.track.frozenAudioPath.isNullOrBlank()) tw.track.frozenAudioPath else null
                    }
                    if (frozenPaths.isNotEmpty()) {
                        viewModelScope.launch(Dispatchers.IO) {
                            frozenPaths.forEach { path -> clipStore.preloadAsync(path) }
                        }
                    }
                    pushGraphSnapshot()
                }
            }
        }
        viewModelScope.launch { activeProjectId.value = repository.ensureInitialProject() }
    }

    private fun pushGraphSnapshot() {
        val state = _uiState.value
        val snap = state.activeSnapshot ?: return
        if (state.quickLookProjectId != null) return
        val metEnabled = when (state.metronomeBehavior) {
            MetronomeBehavior.SIMPLE -> snap.project.isMetronomeEnabled
            MetronomeBehavior.CLICK_WHILE_RECORDING -> snap.project.isMetronomeEnabled && state.isRecording
            MetronomeBehavior.ONLY_DURING_COUNT_IN -> false
            MetronomeBehavior.CLICK_WHILE_PLAYING -> snap.project.isMetronomeEnabled
        }
        audioEngine.updateGraph(
            AudioGraphSnapshot.fromProjectSnapshot(
                snapshot = snap,
                effectiveMetronomeActive = metEnabled,
                activeLiveCellIdsByTrack = state.activeLiveCellsByTrack,
                tracksUsingLiveLoops = state.tracksUsingLiveLoops,
                extendedFxConfigs = state.extendedFxConfigs,
                tuningConfig = state.tuningConfig,
                klopfgeistConfig = state.klopfgeistConfig
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        countInJob?.cancel()
        noteRepeatJobs.values.forEach { it.cancel() }
        auraChords.onCleared()
        externalMidiManager.release()
        audioRecorder.release()
        tunerEngine.stop()
        audioEngine.release()
    }

    fun pauseForBackground() {
        countInJob?.cancel()
        stopQuickLookPreview()
        audioRecorder.stopFlashbackMonitor()
        finishAudioRecordingIfActive()
        tunerEngine.stop()
        if (audioEngine.isPlaying.value) audioEngine.pause()
        if (_uiState.value.isRecording) {
            _uiState.update { it.copy(isRecording = false, countInBeatRemaining = 0, recordingLiveCellId = null) }
            liveRecorder.clearActiveNotes()
            pushGraphSnapshot()
        }
    }

    private fun handleExternalMidiMessage(msg: IncomingMidiMessage) {
        val state = _uiState.value

        // 1. Learn MIDI Capture Mode (Guide pp. 460-470)
        if (state.isLearnMidiActive) {
            when (msg) {
                is IncomingMidiMessage.ControlChange -> {
                    captureLearnMidiAssignment(channel = msg.channel, ccOrNote = msg.controller, isNote = false)
                    return
                }
                is IncomingMidiMessage.NoteOn -> {
                    if (!state.learnMidiIgnoreNotes) {
                        captureLearnMidiAssignment(channel = msg.channel, ccOrNote = msg.pitch, isNote = true)
                        return
                    }
                }
                else -> Unit
            }
        }

        // 2. Execute Matched Learn MIDI Assignments in Real Time
        val matched = when (msg) {
            is IncomingMidiMessage.ControlChange -> state.learnMidiAssignments.filter {
                !it.isNoteMessage && it.channel == msg.channel && it.ccOrNote == msg.controller
            }
            is IncomingMidiMessage.NoteOn -> state.learnMidiAssignments.filter {
                it.isNoteMessage && it.channel == msg.channel && it.ccOrNote == msg.pitch
            }
            else -> emptyList()
        }
        if (matched.isNotEmpty()) {
            val rawVal = when (msg) {
                is IncomingMidiMessage.ControlChange -> msg.value
                is IncomingMidiMessage.NoteOn -> msg.velocity
                else -> 127
            }
            matched.forEach { a -> applyLearnMidiValue(a, rawVal) }
            if (msg is IncomingMidiMessage.ControlChange) return
        }

        val track = state.activeSnapshot?.tracks?.firstOrNull { it.track.isRecordArmed || it.track.isInputMonitoring }
            ?: state.selectedTrack ?: return
        when (msg) {
            is IncomingMidiMessage.NoteOn -> playSurfaceNoteOn(msg.pitch, msg.velocity)
            is IncomingMidiMessage.NoteOff -> playSurfaceNoteOff(msg.pitch)
            is IncomingMidiMessage.PitchBend -> setPitchBend(msg.normalized)
            is IncomingMidiMessage.ControlChange -> {
                val norm = (msg.value / 127f).coerceIn(0f, 1f)
                audioEngine.setControlChange(track.track.id, msg.controller, norm)
                if (msg.controller == 64) setSustain(msg.value >= 64)
                else if (msg.controller == 1) setModWheel(norm)
                else if (msg.controller == 7) updateTrackById(track.track.id) { it.copy(volume = norm * 1.1f) }
            }
        }
    }

    // --- Transport, Count-In, Recording (Audio + MIDI) & Flashback Capture ---
    fun togglePlayPause() {
        stopQuickLookPreview()
        if (audioEngine.isPlaying.value) {
            audioEngine.pause()
            audioRecorder.stopFlashbackMonitor()
            finishAudioRecordingIfActive()
            _uiState.update { it.copy(isRecording = false, countInBeatRemaining = 0, recordingLiveCellId = null) }
            liveRecorder.clearActiveNotes()
            pushGraphSnapshot()
        } else {
            val startBeat = playheadBeat.value
            _uiState.update { it.copy(lastPlayStartBeat = startBeat) }
            val selectedAudio = _uiState.value.selectedTrack?.track?.isAudioTrack == true
            if (selectedAudio) {
                audioRecorder.startFlashbackMonitor(startBeat)
            }
            audioEngine.play()
        }
    }

    fun playFromLastStartPosition() {
        stopQuickLookPreview()
        val lastStart = _uiState.value.lastPlayStartBeat
        audioEngine.seekToBeat(lastStart)
        audioEngine.play()
    }

    fun toggleRecord(hasAudioRecordPermission: Boolean = true) {
        stopQuickLookPreview()
        if (_uiState.value.isRecording || countInJob?.isActive == true) {
            countInJob?.cancel()
            finishAudioRecordingIfActive()
            _uiState.update { it.copy(isRecording = false, countInBeatRemaining = 0) }
            liveRecorder.clearActiveNotes()
            pushGraphSnapshot()
            return
        }
        val state = _uiState.value
        val project = state.activeSnapshot?.project ?: return
        val audioTarget = state.activeSnapshot.tracks.firstOrNull { it.track.isAudioTrack && it.track.isRecordArmed }
            ?: state.selectedTrack?.takeIf { it.track.isAudioTrack }

        if (audioTarget != null && !hasAudioRecordPermission) {
            _uiState.update { it.copy(toastMessage = "Для записи аудио разрешите доступ к микрофону") }
            return
        }

        audioRecorder.stopFlashbackMonitor()
        liveRecorder.startNewRecordingSession()
        _uiState.update {
            it.copy(
                bottomDrawer = if (audioTarget == null && it.bottomDrawer == BottomDrawerMode.NONE) BottomDrawerMode.PLAY_SURFACES else it.bottomDrawer,
                lastPlayStartBeat = playheadBeat.value
            )
        }

        val beginRec = {
            if (audioTarget != null) {
                val started = audioRecorder.startRecording()
                if (started) {
                    audioRecordingStartBeat = playheadBeat.value
                    audioRecordingTrackId = audioTarget.track.id
                }
            }
            _uiState.update {
                it.copy(
                    countInBeatRemaining = 0,
                    isRecording = true,
                    toastMessage = if (audioTarget != null) "Запись аудио: ${audioTarget.track.name}" else "Запись MIDI активна"
                )
            }
            pushGraphSnapshot()
            if (!audioEngine.isPlaying.value) audioEngine.play()
        }

        val countInBeats = if (state.isCountInEnabled && state.countInLength != CountInLength.OFF && !audioEngine.isPlaying.value) {
            if (state.countInLength == CountInLength.BAR_1) project.timeSigNumerator.coerceIn(2, 8)
            else if (state.countInLength == CountInLength.BARS_2) project.timeSigNumerator.coerceIn(2, 8) * 2
            else state.countInLength.beats
        } else 0

        if (countInBeats > 0) {
            countInJob = viewModelScope.launch {
                val beatMs = (60_000.0 / project.bpm).toLong().coerceIn(200L, 1500L)
                for (rem in countInBeats downTo 1) {
                    _uiState.update { it.copy(countInBeatRemaining = rem) }
                    audioEngine.triggerCountInClick(accent = rem % project.timeSigNumerator.coerceIn(2, 8) == 0 || rem == countInBeats)
                    delay(beatMs)
                }
                beginRec()
            }
        } else {
            beginRec()
        }
    }

    private fun finishAudioRecordingIfActive() {
        val trackId = audioRecordingTrackId ?: return
        audioRecordingTrackId = null
        val pcm = audioRecorder.stopRecordingAndDrainPcm()
        if (pcm.size < SAMPLE_RATE / 8) return
        val snap = _uiState.value.activeSnapshot ?: return
        val track = snap.tracks.firstOrNull { it.track.id == trackId } ?: return
        val bpm = snap.project.bpm.coerceIn(40.0, 240.0)
        val durationBeats = ((pcm.size.toDouble() / SAMPLE_RATE.toDouble()) * (bpm / 60.0)).coerceAtLeast(1.0)
        val startBeat = audioRecordingStartBeat
        viewModelScope.launch {
            val wavPath = clipStore.saveRecordingPcm16Wav("rec_${track.track.name}", pcm)
            val clipId = repository.addClip(
                MidiClipEntity(
                    trackId = trackId,
                    name = "Audio ${track.clips.size + 1}",
                    startBeat = startBeat,
                    lengthBeats = durationBeats,
                    regionType = DefaultRegionType.AUDIO.name,
                    audioFilePath = wavPath
                )
            )
            _uiState.update { it.copy(selectedClipId = clipId, selectedClipIds = setOf(clipId), toastMessage = "Аудио-регион сохранён") }
        }
    }

    /**
     * Flashback Capture: Materialize previously played Audio or MIDI into a real region (Guide pp. 123-124).
     */
    fun triggerFlashbackCapture() {
        val snap = _uiState.value.activeSnapshot ?: return
        val selectedTrack = _uiState.value.selectedTrack ?: return
        if (selectedTrack.track.isAudioTrack && _uiState.value.hasAudioFlashback) {
            val captured = audioRecorder.consumeFlashbackAudio()
            if (captured != null) {
                val (startBeat, pcm) = captured
                val durBeats = ((pcm.size.toDouble() / SAMPLE_RATE.toDouble()) * (snap.project.bpm / 60.0)).coerceAtLeast(1.0)
                viewModelScope.launch {
                    val wavPath = clipStore.saveRecordingPcm16Wav("flashback_${selectedTrack.track.name}", pcm)
                    val cid = repository.addClip(
                        MidiClipEntity(
                            trackId = selectedTrack.track.id,
                            name = "Flashback Audio",
                            startBeat = startBeat,
                            lengthBeats = durBeats,
                            regionType = DefaultRegionType.AUDIO.name,
                            audioFilePath = wavPath
                        )
                    )
                    _uiState.update { it.copy(selectedClipId = cid, selectedClipIds = setOf(cid), hasAudioFlashback = false, toastMessage = "Flashback Capture: аудио сохранено!") }
                }
                return
            }
        }
        val midiEvents = liveRecorder.consumeFlashbackEvents()
        if (midiEvents.isNotEmpty()) {
            val minBeat = floor(midiEvents.minOf { it.beat } / 4.0) * 4.0
            val maxEnd = midiEvents.maxOf { it.beat + it.durationBeats }
            val len = ((maxEnd - minBeat).coerceAtLeast(4.0))
            val targetTrackId = midiEvents.last().trackId
            viewModelScope.launch {
                val cid = repository.addClip(
                    MidiClipEntity(
                        trackId = targetTrackId,
                        name = "Flashback MIDI",
                        startBeat = minBeat.coerceAtLeast(0.0),
                        lengthBeats = len,
                        regionType = DefaultRegionType.MIDI.name
                    )
                )
                val notes = midiEvents.map { ev ->
                    MidiNoteEntity(
                        clipId = cid,
                        pitch = ev.pitch.coerceIn(0, 96),
                        startBeat = (ev.beat - minBeat).coerceAtLeast(0.0),
                        durationBeats = ev.durationBeats.coerceAtLeast(0.125),
                        velocity = ev.velocity.coerceIn(1, 127)
                    )
                }
                repository.replaceClipNotes(cid, notes)
                _uiState.update { it.copy(selectedClipId = cid, selectedClipIds = setOf(cid), hasMidiFlashback = false, toastMessage = "Flashback Capture: ${notes.size} нот сохранено!") }
            }
            return
        }
        _uiState.update { it.copy(toastMessage = "Flashback буфер пуст — сыграйте на инструменте или микрофоне") }
    }

    fun stopPlayback() {
        countInJob?.cancel()
        audioRecorder.stopFlashbackMonitor()
        finishAudioRecordingIfActive()
        audioEngine.stop()
        _uiState.update { it.copy(isRecording = false, countInBeatRemaining = 0, recordingLiveCellId = null) }
        liveRecorder.clearActiveNotes()
        pushGraphSnapshot()
    }

    fun returnToZero() {
        val project = _uiState.value.activeSnapshot?.project
        val targetBeat = if (project != null && project.isLoopEnabled) {
            project.loopStartBeat.coerceAtLeast(0.0)
        } else {
            0.0
        }
        audioEngine.seekToBeat(targetBeat)
    }
    fun seekToBeat(beat: Double) = audioEngine.seekToBeat(beat)
    fun toggleCountIn() = _uiState.update { it.copy(isCountInEnabled = !it.isCountInEnabled) }
    fun setCountInLength(len: CountInLength) = _uiState.update { it.copy(countInLength = len, isCountInEnabled = len != CountInLength.OFF) }
    fun setMetronomeBehavior(b: MetronomeBehavior) { _uiState.update { it.copy(metronomeBehavior = b) }; pushGraphSnapshot() }
    fun toggleReplaceRecordingMode() = _uiState.update { it.copy(isReplaceRecordingMode = !it.isReplaceRecordingMode) }
    fun setRecordingBehaviors(cycleOn: RecordingCycleBehavior, cycleOff: RecordingCycleBehavior) {
        _uiState.update { it.copy(recordingCycleOnBehavior = cycleOn, recordingCycleOffBehavior = cycleOff) }
    }
    fun copyPlayheadPosition() = _uiState.update { it.copy(copiedPositionBeat = playheadBeat.value, toastMessage = "Позиция playhead скопирована") }
    fun pastePlayheadPosition() { _uiState.value.copiedPositionBeat?.let { audioEngine.seekToBeat(it) } }
    fun copyRegionPositionAndLength(clip: MidiClipEntity) = _uiState.update {
        it.copy(copiedPositionBeat = clip.startBeat, copiedLengthBeats = clip.lengthBeats, toastMessage = "Позиция и длина скопированы")
    }
    fun setCatchPlayheadMode(mode: CatchPlayheadMode) = _uiState.update { it.copy(catchPlayheadMode = mode) }
    fun triggerCatchPlayheadNow() = _uiState.update { it.copy(catchNowPulse = System.currentTimeMillis()) }

    fun toggleLoop() {
        val project = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch { repository.updateProject(project.copy(isLoopEnabled = !project.isLoopEnabled)) }
    }

    fun updateLoopRange(startBeat: Double, endBeat: Double) {
        val project = _uiState.value.activeSnapshot?.project ?: return
        val safeStart = startBeat.coerceAtLeast(0.0)
        viewModelScope.launch { repository.updateProject(project.copy(loopStartBeat = safeStart, loopEndBeat = endBeat.coerceAtLeast(safeStart + 2.0))) }
    }

    fun toggleMetronome() {
        val project = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch { repository.updateProject(project.copy(isMetronomeEnabled = !project.isMetronomeEnabled)) }
    }

    fun setBpm(bpm: Double) {
        val project = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch { repository.updateProject(project.copy(bpm = bpm.coerceIn(40.0, 240.0))) }
    }

    fun updateProjectSignatures(timeSigNum: Int, timeSigDen: Int, keyRoot: Int, keyIsMinor: Boolean, sampleRate: Int) {
        val project = _uiState.value.activeSnapshot?.project ?: return
        val safeRoot = ((keyRoot % 12) + 12) % 12
        viewModelScope.launch {
            repository.updateProject(
                project.copy(
                    timeSigNumerator = timeSigNum.coerceIn(2, 12),
                    timeSigDenominator = timeSigDen,
                    keyRoot = safeRoot,
                    keyIsMinor = keyIsMinor,
                    sampleRate = sampleRate
                )
            )
            _uiState.update {
                it.copy(
                    showSignaturesDialog = false,
                    pianoRollScaleQuantizeRoot = safeRoot,
                    pianoRollScaleQuantizeName = if (keyIsMinor) "Natural Minor (Aeolian)" else "Major (Ionian)",
                    playSurface = it.playSurface.copy(
                        playSurfaceRootNote = safeRoot,
                        playSurfaceScale = if (keyIsMinor) MusicalScale.MINOR else MusicalScale.MAJOR
                    ),
                    toastMessage = "Параметры проекта обновлены"
                )
            }
            com.example.plugins.effects.vocal.AuraTuneProjectScaleBus.update(
                root = safeRoot,
                scaleId = if (keyIsMinor) "natural_minor" else "major"
            )
        }
    }

    fun syncScaleSelection(root: Int, scaleId: String) {
        val safeRoot = ((root % 12) + 12) % 12
        val catalogScale = com.example.audio.ScaleCatalog.findById(scaleId)
        com.example.plugins.effects.vocal.AuraTuneProjectScaleBus.update(safeRoot, catalogScale.id)
        val mappedPlayScale = when (catalogScale.id) {
            "chromatic" -> MusicalScale.CHROMATIC
            "major" -> MusicalScale.MAJOR
            "minor_pentatonic" -> MusicalScale.MINOR_PENT
            "dorian" -> MusicalScale.DORIAN
            else -> if (3 in catalogScale.intervals) MusicalScale.MINOR else MusicalScale.MAJOR
        }
        val isMinorLike = catalogScale.id != "major" && (3 in catalogScale.intervals)
        val matchedInspectorScale = com.example.audio.ChordAnalyzer.ALL_SCALES.keys.firstOrNull { key ->
            key.equals(catalogScale.name, ignoreCase = true) ||
                key.startsWith(catalogScale.shortLabel, ignoreCase = true)
        } ?: if (isMinorLike) "Natural Minor (Aeolian)" else "Major (Ionian)"

        _uiState.update {
            it.copy(
                pianoRollScaleQuantizeRoot = safeRoot,
                pianoRollScaleQuantizeName = matchedInspectorScale,
                playSurface = it.playSurface.copy(
                    playSurfaceRootNote = safeRoot,
                    playSurfaceScale = mappedPlayScale
                )
            )
        }
        val project = _uiState.value.activeSnapshot?.project ?: return
        if (project.keyRoot != safeRoot || project.keyIsMinor != isMinorLike) {
            viewModelScope.launch {
                repository.updateProject(project.copy(keyRoot = safeRoot, keyIsMinor = isMinorLike))
            }
        }
    }

    fun setProjectEndBars(bars: Int) {
        val project = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch { repository.updateProject(project.copy(projectEndBars = bars.coerceIn(8, 128))) }
    }

    fun setMasterVolume(volume: Float) {
        val project = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch { repository.updateProject(project.copy(masterVolume = volume.coerceIn(0f, 1.25f))) }
    }

    // --- Working Areas, View Control Bar & Customization ---
    fun toggleInspector() = _uiState.update { it.copy(isInspectorVisible = !it.isInspectorVisible, isBrowserVisible = if (!it.isInspectorVisible) false else it.isBrowserVisible, savedHiddenLayout = null) }
    fun toggleBrowser() = _uiState.update { it.copy(isBrowserVisible = !it.isBrowserVisible, isInspectorVisible = if (!it.isBrowserVisible) false else it.isInspectorVisible, savedHiddenLayout = null) }
    fun toggleQuickFader() = _uiState.update { it.copy(isQuickFaderVisible = !it.isQuickFaderVisible, savedHiddenLayout = null) }
    fun toggleSecondFader() = _uiState.update { it.copy(showSecondFader = !it.showSecondFader) }
    fun toggleInspectorPinned() = _uiState.update { it.copy(isInspectorPinned = !it.isInspectorPinned) }
    fun setMainWorkspaceView(view: MainWorkspaceView) = _uiState.update { it.copy(mainWorkspaceView = view) }
    fun setInspectorLevel(level: InspectorLevel) = _uiState.update { it.copy(inspectorLevel = level) }
    fun setInspectorLevelRegion(isRegion: Boolean) = _uiState.update { it.copy(inspectorLevel = if (isRegion) InspectorLevel.REGION else InspectorLevel.TRACK) }
    fun toggleShowGlobalTracks() = _uiState.update { it.copy(showGlobalTracks = !it.showGlobalTracks) }
    fun toggleGlobalChordsTrack() = _uiState.update { it.copy(showGlobalChordsTrack = !it.showGlobalChordsTrack) }
    fun toggleGlobalSignatureTrack() = _uiState.update { it.copy(showGlobalSignatureTrack = !it.showGlobalSignatureTrack) }
    fun setTracksSnapToGrid(enabled: Boolean) = _uiState.update { it.copy(tracksSnapToGrid = enabled) }
    fun setTracksSnapAuto(auto: Boolean) = _uiState.update { it.copy(tracksSnapAuto = auto) }
    fun setTracksSnapAutoMode(mode: TracksSnapAutoMode) = _uiState.update { it.copy(tracksSnapAuto = true, tracksSnapAutoMode = mode) }
    fun setTracksSnapManualValue(v: TracksSnapValue) = _uiState.update { it.copy(tracksSnapAuto = false, tracksSnapManualValue = v) }
    fun setTrackRowHeightDp(dp: Float) = _uiState.update { it.copy(trackRowHeightDp = dp.coerceIn(58f, 150f)) }
    fun toggleSelectRegionsOnTrackSelection() = _uiState.update { it.copy(selectRegionsOnTrackSelection = !it.selectRegionsOnTrackSelection) }
    fun setLiveLoopsMode(mode: LiveLoopsMode) = _uiState.update { it.copy(liveLoopsMode = mode) }
    fun setLiveLoopsQuantizeStart(q: CellQuantizeStart) = _uiState.update { it.copy(liveLoopsQuantizeStart = q) }
    fun toggleLiveLoopsSmartPickup() = _uiState.update { it.copy(liveLoopsSmartPickup = !it.liveLoopsSmartPickup) }
    fun updateCellDefaults(transform: (CellDefaultsConfig) -> CellDefaultsConfig) = _uiState.update { it.copy(cellDefaults = transform(it.cellDefaults)) }
    fun updateControlBarConfig(transform: (ControlBarConfig) -> ControlBarConfig) = _uiState.update { it.copy(controlBarConfig = transform(it.controlBarConfig)) }
    fun updateTrackHeaderConfig(transform: (TrackHeaderConfig) -> TrackHeaderConfig) = _uiState.update { it.copy(trackHeaderConfig = transform(it.trackHeaderConfig)) }

    fun toggleDoubleTapViewControlBar() {
        _uiState.update { state ->
            val saved = state.savedHiddenLayout
            if (saved != null) {
                state.copy(
                    isBrowserVisible = saved.isBrowserVisible,
                    isInspectorVisible = saved.isInspectorVisible,
                    isQuickFaderVisible = saved.isQuickFaderVisible,
                    bottomDrawer = saved.bottomDrawer,
                    isBottomDrawerExpanded = saved.isBottomDrawerExpanded,
                    savedHiddenLayout = null
                )
            } else {
                val anyOpen = state.isBrowserVisible || state.isInspectorVisible || state.isQuickFaderVisible || state.bottomDrawer != BottomDrawerMode.NONE
                if (!anyOpen) return@update state
                state.copy(
                    savedHiddenLayout = SavedWorkspaceLayout(
                        state.isBrowserVisible, state.isInspectorVisible, state.isQuickFaderVisible, state.bottomDrawer, state.isBottomDrawerExpanded
                    ),
                    isBrowserVisible = false,
                    isInspectorVisible = false,
                    isQuickFaderVisible = false,
                    bottomDrawer = BottomDrawerMode.NONE,
                    isBottomDrawerExpanded = false
                )
            }
        }
    }

    fun toggleBottomDrawer(mode: BottomDrawerMode) {
        _uiState.update { state ->
            if (state.bottomDrawer == mode) state.copy(bottomDrawer = BottomDrawerMode.NONE, isBottomDrawerExpanded = false)
            else state.copy(bottomDrawer = mode, isBottomDrawerExpanded = mode == BottomDrawerMode.MIXER && state.isBottomDrawerExpanded, savedHiddenLayout = null)
        }
    }

    fun setDrawerHeightFraction(fraction: Float) = _uiState.update { it.copy(drawerHeightFraction = fraction.coerceIn(0.26f, 0.72f), isBottomDrawerExpanded = false) }
    fun toggleBottomDrawerExpanded() = _uiState.update { it.copy(isBottomDrawerExpanded = !it.isBottomDrawerExpanded) }
    fun closeBottomDrawer() = _uiState.update { it.copy(bottomDrawer = BottomDrawerMode.NONE, isBottomDrawerExpanded = false) }

    // --- Tracks Area Function Bar, Stacks, Solo Clear/Recall ---
    fun setTracksFunctionMode(mode: TracksFunctionMode) = _uiState.update { it.copy(tracksFunctionMode = mode, selectedTrackIds = if (mode == TracksFunctionMode.SELECT) it.selectedTrackIds else emptySet()) }
    fun setCopyModifierActive(active: Boolean) = _uiState.update { it.copy(isCopyModifierActive = active) }
    fun toggleShowOutputTrack() = _uiState.update { it.copy(showOutputTrack = !it.showOutputTrack) }
    fun setDuplicateTrackWithContent(withContent: Boolean) = _uiState.update { it.copy(duplicateTrackWithContent = withContent) }

    fun toggleTrackMultiSelect(trackId: Long) {
        _uiState.update { state ->
            val next = if (trackId in state.selectedTrackIds) state.selectedTrackIds - trackId else state.selectedTrackIds + trackId
            state.copy(selectedTrackIds = next)
        }
    }

    fun selectAllTracks(selectAll: Boolean) {
        val ids = if (selectAll) _uiState.value.activeSnapshot?.tracks?.map { it.track.id }.orEmpty().toSet() else emptySet()
        _uiState.update { it.copy(selectedTrackIds = ids) }
    }

    fun invertTrackSelection() {
        val all = _uiState.value.activeSnapshot?.tracks?.map { it.track.id }.orEmpty().toSet()
        _uiState.update { it.copy(selectedTrackIds = all - it.selectedTrackIds) }
    }

    fun clearOrRecallSolo() {
        val tracks = _uiState.value.activeSnapshot?.tracks?.map { it.track } ?: return
        val currentlySoloed = tracks.filter { it.isSolo }.map { it.id }.toSet()
        viewModelScope.launch {
            if (currentlySoloed.isNotEmpty()) {
                _uiState.update { it.copy(savedSoloTrackIds = currentlySoloed) }
                repository.updateTracks(tracks.map { if (it.isSolo) it.copy(isSolo = false) else it })
            } else {
                val recall = _uiState.value.savedSoloTrackIds
                if (recall.isNotEmpty()) {
                    repository.updateTracks(tracks.map { if (it.id in recall) it.copy(isSolo = true) else it })
                }
            }
        }
    }

    fun selectTrack(trackId: Long) {
        val state = _uiState.value
        val track = state.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }
        val firstClip = track?.clips?.firstOrNull()?.clip?.id
        val autoSurface = if (!state.playSurfaceLocked && track?.track?.isDrumTrack == true) {
            PlaySurfaceMode.DRUM_PADS
        } else state.playSurfaceMode
        val autoClipIds = if (state.selectRegionsOnTrackSelection) track?.clips?.map { it.clip.id }?.toSet().orEmpty() else state.selectedClipIds
        _uiState.update {
            it.copy(
                selectedTrackId = trackId,
                selectedClipId = firstClip ?: it.selectedClipId,
                selectedClipIds = autoClipIds,
                playSurface = it.playSurface.copy(playSurfaceMode = autoSurface)
            )
        }
        auraChords.syncFromSelectedTrack(track?.track)
        auraOrbit.syncFromSelectedTrack(track?.track)
        pushGraphSnapshot()
    }

    fun openAuraChordsForTrack(trackId: Long) {
        selectTrack(trackId)
        _uiState.update {
            it.copy(
                bottomDrawer = BottomDrawerMode.PLAY_SURFACES,
                playSurface = it.playSurface.copy(playSurfaceMode = PlaySurfaceMode.CHORD_STRIPS)
            )
        }
    }

    fun openAuraOrbitForTrack(trackId: Long) {
        selectTrack(trackId)
        _uiState.update {
            it.copy(
                bottomDrawer = BottomDrawerMode.PLAY_SURFACES,
                playSurface = it.playSurface.copy(playSurfaceMode = PlaySurfaceMode.ORBIT)
            )
        }
    }

    fun selectClip(trackId: Long, clipId: Long, additive: Boolean = false) {
        _uiState.update { state ->
            val nextIds = if (additive) {
                if (clipId in state.selectedClipIds) state.selectedClipIds - clipId else state.selectedClipIds + clipId
            } else {
                setOf(clipId)
            }
            state.copy(selectedTrackId = trackId, selectedClipId = clipId, selectedClipIds = nextIds)
        }
    }

    fun selectChord(chordId: Long, additive: Boolean = false) {
        _uiState.update { s ->
            val next = if (additive) {
                if (chordId in s.selectedChordIds) s.selectedChordIds - chordId else s.selectedChordIds + chordId
            } else setOf(chordId)
            s.copy(selectedChordIds = next, inspectorLevel = InspectorLevel.CHORD)
        }
    }

    fun openClipInPianoRoll(trackId: Long, clipId: Long) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track
        if (track?.isFrozen == true) {
            _uiState.update { it.copy(toastMessage = "Дорожка заморожена (❄) — разморозьте для редактирования") }
            return
        }
        _uiState.update {
            it.copy(
                selectedTrackId = trackId,
                selectedClipId = clipId,
                editingCellInEditorId = null,
                bottomDrawer = BottomDrawerMode.PIANO_ROLL,
                isBottomDrawerExpanded = true
            )
        }
    }

    // --- Editors, Piano Roll, Live Loops Multi-Select, Session Player & Step Sequencer UI State (pp. 201-300) ---
    fun setPianoRollToolMode(mode: com.example.data.PianoRollToolMode) = _uiState.update {
        val legacyTool = when (mode) {
            com.example.data.PianoRollToolMode.TRIM -> PianoRollTool.RESIZE
            com.example.data.PianoRollToolMode.PENCIL, com.example.data.PianoRollToolMode.BRUSH -> PianoRollTool.DRAW
            com.example.data.PianoRollToolMode.VELOCITY -> PianoRollTool.MOVE
        }
        it.copy(pianoRollToolMode = mode, pianoRollTool = legacyTool)
    }
    fun togglePianoRollSelectMode() = _uiState.update { it.copy(pianoRollSelectMode = !it.pianoRollSelectMode) }
    fun togglePianoRollCopyMode() = _uiState.update { it.copy(pianoRollCopyMode = !it.pianoRollCopyMode) }
    fun togglePianoRollNoteLabels() = _uiState.update { it.copy(pianoRollShowNoteLabels = !it.pianoRollShowNoteLabels) }
    fun setPianoRollNoteColorMode(mode: com.example.data.NoteColorMode) = _uiState.update { it.copy(pianoRollNoteColorMode = mode) }
    fun setSelectedNoteIds(ids: Set<Long>) = _uiState.update {
        it.copy(
            selectedNoteIds = ids,
            inspectorLevel = if (ids.isNotEmpty()) InspectorLevel.NOTE else it.inspectorLevel
        )
    }
    fun toggleEditorAutomationView() = _uiState.update { it.copy(editorAutomationView = !it.editorAutomationView) }
    fun setEditorAutomationParam(param: String) = _uiState.update { it.copy(editorAutomationParam = param) }
    fun setEditorCatchPlayheadMode(mode: CatchPlayheadMode) = _uiState.update { it.copy(editorCatchPlayheadMode = mode) }
    fun toggleLiveLoopsMultiSelect() = _uiState.update { it.copy(liveLoopsMultiSelectMode = !it.liveLoopsMultiSelectMode) }
    fun setShowBounceCellsDialog(show: Boolean) = _uiState.update { it.copy(showBounceCellsDialog = show) }
    fun closeCellEditorMode() = _uiState.update { it.copy(editingCellInEditorId = null) }
    fun setStepSequencerLearnMode(mode: String) = _uiState.update { it.copy(stepSequencerLearnMode = mode) }
    fun setStepSequencerSelectedRowId(rowId: String?) = _uiState.update { it.copy(stepSequencerSelectedRowId = rowId) }
    fun toggleStepSequencerLiveRecord() = _uiState.update { it.copy(stepSequencerLiveRecord = !it.stepSequencerLiveRecord) }
    fun toggleStepSequencerMidiIn() = _uiState.update { it.copy(stepSequencerMidiIn = !it.stepSequencerMidiIn, stepMidiInCursor = 0) }
    fun toggleStepLiveRecVelocity() = _uiState.update { it.copy(stepLiveRecVelocity = !it.stepLiveRecVelocity) }
    fun toggleStepLiveRecNoteLength() = _uiState.update { it.copy(stepLiveRecNoteLength = !it.stepLiveRecNoteLength) }
    fun toggleStepLiveRecQuantize() = _uiState.update { it.copy(stepLiveRecQuantize = !it.stepLiveRecQuantize) }
    fun toggleStepLiveRecMpe() = _uiState.update { it.copy(stepLiveRecMpe = !it.stepLiveRecMpe) }
    fun toggleStepSelectMode() = _uiState.update { it.copy(stepSelectMode = !it.stepSelectMode) }
    fun selectStepCell(rowId: String, stepIndex: Int) = _uiState.update {
        it.copy(
            stepSequencerSelectedRowId = rowId,
            selectedStepCoord = rowId to stepIndex,
            inspectorLevel = if (it.isInspectorVisible) InspectorLevel.STEP_SEQ else it.inspectorLevel,
            stepInspectorTab = 2
        )
    }
    fun toggleStepVerticalAutoZoom() = _uiState.update { it.copy(stepVerticalAutoZoom = !it.stepVerticalAutoZoom) }
    fun toggleStepZoomFocusedRow() = _uiState.update { it.copy(stepZoomFocusedRow = !it.stepZoomFocusedRow) }
    fun setShowStepPatternsBrowser(show: Boolean) = _uiState.update { it.copy(showStepPatternsBrowser = show) }
    fun setStepInspectorTab(tab: Int) = _uiState.update { it.copy(stepInspectorTab = tab.coerceIn(0, 2), inspectorLevel = InspectorLevel.STEP_SEQ) }
    fun setStepMidiInCursor(step: Int) = _uiState.update { it.copy(stepMidiInCursor = step.coerceAtLeast(0)) }

    // --- Play Surfaces, Side Controls, Note Repeat & Fretboard ---
    fun setPlaySurfaceMode(mode: PlaySurfaceMode) = _uiState.update { it.copy(playSurface = it.playSurface.copy(playSurfaceMode = mode)) }
    fun togglePlaySurfaceLock() = _uiState.update { it.copy(playSurface = it.playSurface.copy(playSurfaceLocked = !it.playSurfaceLocked)) }
    fun toggleSideControls() = _uiState.update { it.copy(playSurface = it.playSurface.copy(showSideControls = !it.showSideControls)) }
    fun setSideControlMode(mode: SideControlMode) = _uiState.update { it.copy(playSurface = it.playSurface.copy(sideControlMode = mode)) }
    fun setNoteRepeatRate(rate: NoteRepeatRate) = _uiState.update { it.copy(playSurface = it.playSurface.copy(noteRepeatRate = rate)) }
    fun setNoteRepeatGate(gate: Float) = _uiState.update { it.copy(playSurface = it.playSurface.copy(noteRepeatGate = gate.coerceIn(0.15f, 0.95f))) }
    fun setVelocityMode(mode: VelocityInputMode) = _uiState.update { it.copy(playSurface = it.playSurface.copy(velocityMode = mode)) }
    fun setFixedVelocity(vel: Int) = _uiState.update { it.copy(playSurface = it.playSurface.copy(fixedVelocity = vel.coerceIn(10, 127))) }
    fun shiftPlaySurfaceOctave(delta: Int) = _uiState.update { it.copy(playSurface = it.playSurface.copy(playSurfaceOctave = (it.playSurfaceOctave + delta).coerceIn(1, 6))) }
    fun setPlaySurfaceRootNote(root: Int) = _uiState.update { it.copy(playSurface = it.playSurface.copy(playSurfaceRootNote = ((root % 12) + 12) % 12)) }
    fun setPlaySurfaceScale(scale: MusicalScale) = _uiState.update { it.copy(playSurface = it.playSurface.copy(playSurfaceScale = scale)) }
    fun setKeyboardSize(size: SurfaceSizePreset) = _uiState.update { it.copy(playSurface = it.playSurface.copy(keyboardSize = size)) }
    fun toggleShowKeyNoteNames() = _uiState.update { it.copy(playSurface = it.playSurface.copy(showKeyNoteNames = !it.showKeyNoteNames)) }
    fun togglePolyPitchBend() = _uiState.update { it.copy(playSurface = it.playSurface.copy(polyPitchBend = !it.polyPitchBend)) }
    fun setDrumPadSize(size: SurfaceSizePreset) = _uiState.update { it.copy(playSurface = it.playSurface.copy(drumPadSize = size)) }
    fun toggleShowDrumIcons() = _uiState.update { it.copy(playSurface = it.playSurface.copy(showDrumIcons = !it.showDrumIcons)) }
    fun toggleShowGmDrumNames() = _uiState.update { it.copy(playSurface = it.playSurface.copy(showGmDrumNames = !it.showGmDrumNames)) }
    fun shiftDrumBank(delta: Int) = _uiState.update { it.copy(playSurface = it.playSurface.copy(drumBankOffset = (it.drumBankOffset + delta).coerceIn(0, 2))) }
    fun setFretboardLayout(preset: FretboardLayoutPreset) = _uiState.update {
        it.copy(playSurface = it.playSurface.copy(fretboardLayout = preset, fretboardTunings = preset.openStringsMidi))
    }
    fun updateFretboardStringTuning(stringIndex: Int, deltaSemitones: Int) {
        _uiState.update { state ->
            val updated = state.fretboardTunings.toMutableList()
            if (stringIndex in updated.indices) updated[stringIndex] = (updated[stringIndex] + deltaSemitones).coerceIn(24, 84)
            state.copy(playSurface = state.playSurface.copy(fretboardTunings = updated))
        }
    }
    fun shiftFretboardTranspose(delta: Int) = _uiState.update { it.copy(playSurface = it.playSurface.copy(fretboardTranspose = (it.fretboardTranspose + delta).coerceIn(-12, 12))) }
    fun toggleFretlessMode() = _uiState.update { it.copy(playSurface = it.playSurface.copy(fretlessMode = !it.fretlessMode)) }

    fun setPitchBend(normalized: Float) {
        val clamped = normalized.coerceIn(-1f, 1f)
        _uiState.update { it.copy(playSurface = it.playSurface.copy(pitchBendNormalized = clamped)) }
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        audioEngine.setPitchBend(trackId, clamped * 2f)
    }

    fun setModWheel(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        _uiState.update { it.copy(playSurface = it.playSurface.copy(modWheelValue = clamped)) }
        val sel = _uiState.value.selectedTrack?.track
        if (sel != null) {
            audioEngine.setControlChange(sel.id, 1, clamped)
            if (sel.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER) {
                updateTrack { it.withInstrumentParam("dynamics_cc1", clamped) }
                return
            }
        }
        updateTrack { it.withInstrumentParam("cutoff", (0.25f + clamped * 0.72f).coerceIn(0f, 1f)) }
    }

    fun setSustain(pressed: Boolean) {
        val effective = pressed || _uiState.value.sustainLocked
        _uiState.update { it.copy(playSurface = it.playSurface.copy(sustainActive = effective)) }
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        audioEngine.setSustain(trackId, effective)
    }

    fun toggleSustainLock() {
        val nextLock = !_uiState.value.sustainLocked
        _uiState.update { it.copy(playSurface = it.playSurface.copy(sustainLocked = nextLock, sustainActive = nextLock)) }
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        audioEngine.setSustain(trackId, nextLock)
    }

    fun playSurfaceNoteOn(pitch: Int, rawVelocity: Int = 108) {
        val state = _uiState.value
        val trackDetails = state.selectedTrack ?: return
        val velocity = if (state.velocityMode == VelocityInputMode.FIXED) state.fixedVelocity else rawVelocity.coerceIn(20, 127)
        if (state.showSideControls && state.sideControlMode == SideControlMode.NOTE_REPEAT) {
            noteRepeatJobs[pitch]?.cancel()
            noteRepeatJobs[pitch] = viewModelScope.launch {
                val bpm = state.activeSnapshot?.project?.bpm ?: 120.0
                while (isActive) {
                    val cur = _uiState.value
                    val stepMs = ((60_000.0 / bpm) * cur.noteRepeatRate.stepBeats).toLong().coerceAtLeast(45L)
                    val onMs = (stepMs * cur.noteRepeatGate).toLong().coerceAtLeast(25L)
                    triggerSingleNoteOn(trackDetails, pitch, velocity)
                    delay(onMs)
                    triggerSingleNoteOff(trackDetails, pitch)
                    delay((stepMs - onMs).coerceAtLeast(15L))
                }
            }
            return
        }
        triggerSingleNoteOn(trackDetails, pitch, velocity)
    }

    fun playSurfaceNoteOff(pitch: Int) {
        noteRepeatJobs.remove(pitch)?.cancel()
        val trackDetails = _uiState.value.selectedTrack ?: return
        triggerSingleNoteOff(trackDetails, pitch)
    }

    fun toggleSpotErase() = _uiState.update { it.copy(playSurface = it.playSurface.copy(spotEraseActive = !it.spotEraseActive)) }
    fun toggleChordStripsEditMode() = _uiState.update { it.copy(playSurface = it.playSurface.copy(chordStripsEditMode = !it.chordStripsEditMode)) }
    fun updateCustomChordStrip(index: Int, spec: CustomChordSpec) {
        _uiState.update { s ->
            val list = s.customChordStrips.toMutableList()
            if (index in list.indices) list[index] = spec
            s.copy(playSurface = s.playSurface.copy(customChordStrips = list))
        }
    }
    fun resetCustomChordStripsToProjectKey() {
        val proj = _uiState.value.activeSnapshot?.project ?: return
        _uiState.update { it.copy(playSurface = it.playSurface.copy(customChordStrips = ChordAnalyzer.defaultCustomChordStrips(proj.keyRoot, proj.keyIsMinor))) }
    }

    private fun triggerSingleNoteOn(trackDetails: com.example.data.TrackWithDetails, pitch: Int, velocity: Int) {
        val state = _uiState.value
        // MIDI Chord Input capture when editing a Global Chord (Guide p. 155)
        if (state.midiChordCaptureActive && state.editingChordId != null) {
            heldMidiChordPitches.add(pitch)
            val recognized = ChordAnalyzer.recognizeChordFromMidiPitches(heldMidiChordPitches)
            val existing = state.activeSnapshot?.chords?.firstOrNull { it.id == state.editingChordId }
            if (recognized != null && existing != null) {
                liveLoopsAndChords.updateChord(
                    existing.copy(
                        rootPitch = recognized.rootPitch,
                        quality = recognized.quality,
                        extensions = recognized.extensions,
                        bassPitch = recognized.bassPitch
                    )
                )
            }
        }

        // Step Sequencer Learn (Add / Assign) hook (Guide p. 288)
        if (state.stepSequencerLearnMode != "OFF" && editorAndSession.handleStepSequencerLearnPitch(pitch)) {
            audioEngine.auditionNoteOn(trackDetails.track.id, pitch, velocity)
            return
        }

        // Step Sequencer Live Record & MIDI In Step Record hooks (Guide pp. 301-302)
        if (state.stepSequencerLiveRecord && editorAndSession.handleStepSequencerLiveNoteOn(pitch, velocity)) {
            audioEngine.auditionNoteOn(trackDetails.track.id, pitch, velocity)
            return
        }
        if (state.stepSequencerMidiIn && editorAndSession.handleStepSequencerMidiInNoteOn(pitch, velocity)) {
            audioEngine.auditionNoteOn(trackDetails.track.id, pitch, velocity)
            return
        }

        // Spot Erase during playback/recording (Guide p. 113)
        if (state.spotEraseActive && audioEngine.isPlaying.value) {
            liveRecorder.spotErasePitchAtBeat(trackDetails, pitch, playheadBeat.value)
            return
        }

        // Audition primary track
        audioEngine.auditionNoteOn(trackDetails.track.id, pitch, velocity)

        if (state.recordingLiveCellId != null && audioEngine.isPlaying.value) {
            liveLoopsAndChords.recordLiveNoteIntoCell(pitch, velocity)
            return
        }

        if (state.isRecording && audioEngine.isPlaying.value) {
            val armedTracks = state.activeSnapshot?.tracks?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
            val targets = armedTracks.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
            targets.forEach { t ->
                liveRecorder.onNotePressed(
                    t, pitch, playheadBeat.value, velocity, state.quantizeGrid,
                    state.isReplaceRecordingMode
                )
            }
        } else {
            // Rolling MIDI Flashback Capture
            liveRecorder.captureFlashbackNoteOn(
                trackDetails.track.id, pitch, playheadBeat.value, velocity,
                trackDetails.track.isDrumTrack
            )
            if (!state.hasMidiFlashback) _uiState.update { it.copy(hasMidiFlashback = true) }
        }
    }

    private fun triggerSingleNoteOff(trackDetails: com.example.data.TrackWithDetails, pitch: Int) {
        heldMidiChordPitches.remove(pitch)
        editorAndSession.handleStepSequencerLiveNoteOff(pitch)
        editorAndSession.handleStepSequencerMidiInNoteOff(pitch)
        val state = _uiState.value
        audioEngine.auditionNoteOff(trackDetails.track.id, pitch)

        if (state.isRecording) {
            val armedTracks = state.activeSnapshot?.tracks?.filter { it.track.isRecordArmed && !it.track.isAudioTrack }.orEmpty()
            val targets = armedTracks.ifEmpty { listOf(trackDetails) }.distinctBy { it.track.id }
            targets.forEach { t ->
                liveRecorder.onNoteReleased(
                    t, pitch, playheadBeat.value, state.quantizeGrid,
                    state.isReplaceRecordingMode
                )
            }
        } else {
            liveRecorder.captureFlashbackNoteOff(trackDetails.track.id, pitch, playheadBeat.value)
        }
    }

    fun triggerChordStrip(pitches: List<Int>, strumDelayMs: Long = 0L) {
        val trackDetails = _uiState.value.selectedTrack ?: return
        val beatNow = playheadBeat.value
        val recording = _uiState.value.isRecording && audioEngine.isPlaying.value
        val grid = _uiState.value.quantizeGrid
        viewModelScope.launch {
            pitches.forEachIndexed { idx, p ->
                if (strumDelayMs > 0L && idx > 0) delay(strumDelayMs)
                audioEngine.auditionNoteOn(trackDetails.track.id, p, 98)
                if (recording) {
                    liveRecorder.recordCapturedNote(trackDetails, p, beatNow, 1.0, 98, grid, _uiState.value.isReplaceRecordingMode)
                } else {
                    liveRecorder.captureFlashbackNoteOn(trackDetails.track.id, p, beatNow, 98, true)
                    if (!_uiState.value.hasMidiFlashback) _uiState.update { it.copy(hasMidiFlashback = true) }
                }
            }
            if (!_uiState.value.sustainLocked && !_uiState.value.sustainActive) {
                delay(440)
                pitches.forEach { p -> audioEngine.auditionNoteOff(trackDetails.track.id, p) }
            }
        }
    }

    // --- Sound Browser, Loops, Custom Patches, Folders & MIDI Import ---
    fun toggleBrowserReplaceMode() = _uiState.update { it.copy(browserReplaceMode = !it.browserReplaceMode) }
    fun setBrowserPreviewVolume(vol: Float) = _uiState.update { it.copy(browserPreviewVolume = vol.coerceIn(0.1f, 1f)) }
    fun toggleBrowserFlatView() = _uiState.update { it.copy(browserFlatView = !it.browserFlatView) }
    fun setLoopChordsMode(mode: LoopChordsMode) = _uiState.update { it.copy(loopChordsMode = mode) }
    fun toggleSoundPackInstalled(packId: String) {
        _uiState.update { state ->
            val next = if (packId in state.installedSoundPacks) state.installedSoundPacks - packId else state.installedSoundPacks + packId
            state.copy(installedSoundPacks = next)
        }
    }

    fun applyInstrumentPresetFromBrowser(pluginId: String, preset: AuraPluginPreset) {
        val track = _uiState.value.selectedTrack?.track ?: return
        val desc = AuraPluginRegistry.getInstrumentDescriptor(pluginId)
        viewModelScope.launch {
            val baseParams = desc.defaultParams().toMutableMap()
            baseParams.putAll(preset.params)
            val preserveSamplerInstrument = desc.id == com.example.plugins.AuraPluginIds.AURA_SAMPLER &&
                track.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER &&
                track.instrumentPresetId?.contains(':') == true
            repository.updateTrack(
                track.copy(
                    instrumentPluginId = desc.id,
                    instrumentParamsJson = PluginParamsJson.serialize(baseParams),
                    instrumentPresetId = if (preserveSamplerInstrument) track.instrumentPresetId else preset.id
                )
            )
            repository.markBrowserItemUsed("preset:${desc.id}:${preset.id}")
            auditionNoteQuick(track.id, if (desc.id == AuraPluginIds.DRUMS_BASIC) 36 else 60, (104 * _uiState.value.browserPreviewVolume).toInt().coerceIn(25, 127))
            _uiState.update { it.copy(toastMessage = "Загружен пресет «${preset.name}» (${desc.name})") }
        }
    }

    fun saveSelectedTrackAsCustomPatch(name: String) {
        val track = _uiState.value.selectedTrack?.track ?: return
        viewModelScope.launch {
            val toast = trackActions.saveTrackAsCustomPatch(track, name)
            _uiState.update { it.copy(toastMessage = toast) }
        }
    }

    fun applyCustomPatch(patch: CustomPatchEntity) {
        val track = _uiState.value.selectedTrack?.track ?: return
        viewModelScope.launch {
            val toast = trackActions.applyCustomPatch(track, patch)
            auditionNoteQuick(track.id, 60, (104 * _uiState.value.browserPreviewVolume).toInt())
            _uiState.update { it.copy(toastMessage = toast) }
        }
    }

    fun renameCustomPatch(patch: CustomPatchEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch { repository.updateCustomPatch(patch.copy(name = newName.trim())) }
    }

    fun deleteCustomPatch(id: Long) = viewModelScope.launch { repository.deleteCustomPatch(id) }
    fun toggleBrowserFavorite(itemKey: String) = viewModelScope.launch { repository.toggleBrowserFavorite(itemKey) }

    fun auditionLoop(loop: BrowserLoopItem) {
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        val bpm = _uiState.value.activeSnapshot?.project?.bpm ?: 120.0
        val beatMs = (60_000.0 / bpm).toLong()
        viewModelScope.launch {
            loop.notes.filter { it.startBeat < 4.0 }.sortedBy { it.startBeat }.take(8).forEach { n ->
                auditionNoteQuick(trackId, n.pitch, (n.velocity * _uiState.value.browserPreviewVolume).toInt().coerceIn(25, 127))
                delay((beatMs / 4).coerceIn(70L, 180L))
            }
        }
    }

    fun placeLoopAtPlayhead(loop: BrowserLoopItem) {
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        viewModelScope.launch {
            val clipId = trackActions.insertLoopAtPlayhead(trackId, loop, playheadBeat.value)
            _uiState.update { it.copy(selectedClipId = clipId, toastMessage = "Луп «${loop.name}» вставлен на плейхед") }
        }
    }

    fun createTrackWithLoop(loop: BrowserLoopItem) {
        val snap = _uiState.value.activeSnapshot ?: return
        viewModelScope.launch {
            val (trackId, clipId) = trackActions.createTrackWithLoop(snap, loop, playheadBeat.value)
            _uiState.update { it.copy(selectedTrackId = trackId, selectedClipId = clipId, toastMessage = "Создана дорожка с лупом «${loop.name}»") }
        }
    }

    fun placeOneShotAtPlayhead(oneShot: BrowserOneShotItem) {
        val trackId = _uiState.value.selectedTrack?.track?.id ?: return
        auditionNoteQuick(trackId, oneShot.pitch, (112 * _uiState.value.browserPreviewVolume).toInt())
        viewModelScope.launch {
            val clipId = trackActions.insertOneShotAtPlayhead(trackId, oneShot, playheadBeat.value)
            _uiState.update { it.copy(selectedClipId = clipId, toastMessage = "One-Shot «${oneShot.name}» добавлен") }
        }
    }

    fun addSampleFolder(displayName: String, treeUri: String) {
        viewModelScope.launch {
            repository.addSampleFolder(displayName, treeUri)
            _uiState.update { it.copy(toastMessage = "Папка «$displayName» подключена") }
        }
    }

    fun deleteSampleFolder(id: Long) = viewModelScope.launch { repository.deleteSampleFolder(id) }

    fun importMidiFromUri(uri: Uri) {
        val snap = _uiState.value.activeSnapshot ?: return
        viewModelScope.launch {
            trackActions.importStandardMidiFile(uri, snap).fold(
                onSuccess = { (trackId, msg) -> _uiState.update { it.copy(selectedTrackId = trackId, toastMessage = msg) } },
                onFailure = { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Ошибка импорта MIDI") } }
            )
        }
    }

    // --- Tracks, Stacks, Clips & Zoom ---
    fun addTracks(name: String, instrumentPluginId: String = AuraPluginIds.INIT_SYNTH, regionType: DefaultRegionType, colorIndex: Int, count: Int, openBrowser: Boolean, openPlaySurface: Boolean) {
        val snap = _uiState.value.activeSnapshot ?: return
        viewModelScope.launch {
            val (trackId, clipId) = trackActions.createTracks(snap, name, instrumentPluginId, regionType, colorIndex, count)
            _uiState.update {
                it.copy(
                    selectedTrackId = trackId,
                    selectedClipId = clipId,
                    showAddTrackDialog = false,
                    isBrowserVisible = if (openBrowser) true else it.isBrowserVisible,
                    isInspectorVisible = if (openBrowser) false else it.isInspectorVisible,
                    bottomDrawer = if (openPlaySurface) BottomDrawerMode.PLAY_SURFACES else it.bottomDrawer
                )
            }
        }
    }

    fun duplicateTrack(trackId: Long, withContent: Boolean = _uiState.value.duplicateTrackWithContent) {
        val snap = _uiState.value.activeSnapshot ?: return
        val src = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        viewModelScope.launch {
            val newId = repository.duplicateTrack(snap.project.id, src, withContent)
            _uiState.update { it.copy(selectedTrackId = newId, toastMessage = if (withContent) "Дорожка дублирована с клипами" else "Дорожка дублирована") }
        }
    }

    fun reorderTrack(trackId: Long, moveUp: Boolean) {
        val projectId = _uiState.value.activeSnapshot?.project?.id ?: return
        viewModelScope.launch { repository.reorderTrack(projectId, trackId, moveUp) }
    }

    fun createTrackStackFromSelection(type: TrackStackType) {
        val snap = _uiState.value.activeSnapshot ?: return
        val ids = _uiState.value.selectedTrackIds.ifEmpty { setOfNotNull(_uiState.value.selectedTrackId) }.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val masterId = trackActions.createStack(snap.project.id, ids, type)
            if (masterId != null) {
                _uiState.update {
                    it.copy(
                        selectedTrackId = masterId,
                        tracksFunctionMode = TracksFunctionMode.NORMAL,
                        selectedTrackIds = emptySet(),
                        toastMessage = if (type == TrackStackType.SUMMING) "Создан Summing Stack" else "Создан Folder Stack"
                    )
                }
            }
        }
    }

    fun convertFolderToSumming(trackId: Long) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        viewModelScope.launch {
            trackActions.convertStackToSumming(track)
            _uiState.update { it.copy(toastMessage = "Стек преобразован в Summing Stack") }
        }
    }

    fun flattenTrackStack(masterTrackId: Long) {
        val projectId = _uiState.value.activeSnapshot?.project?.id ?: return
        viewModelScope.launch {
            trackActions.flattenStack(projectId, masterTrackId)
            _uiState.update { it.copy(toastMessage = "Стек расформирован (Flatten)") }
        }
    }

    fun updateTrack(transform: (TrackEntity) -> TrackEntity) {
        val current = _uiState.value.selectedTrack?.track ?: return
        updateTrackById(current.id, transform)
    }

    fun updateTrackById(trackId: Long, transform: (TrackEntity) -> TrackEntity) {
        val snap = _uiState.value.activeSnapshot ?: return
        val current = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val updated = transform(current)

        // Real-time Touch / Latch automation capture during playback (Guide p. 356)
        if (audioEngine.isPlaying.value) {
            if (kotlin.math.abs(updated.volume - current.volume) > 0.002f) {
                mixerAndAuto.recordLiveTouchLatchPoint(trackId, com.example.data.AutomationParams.VOLUME, (updated.volume / 1.25f).coerceIn(0f, 1f))
            }
            if (kotlin.math.abs(updated.pan - current.pan) > 0.004f) {
                mixerAndAuto.recordLiveTouchLatchPoint(trackId, com.example.data.AutomationParams.PAN, ((updated.pan + 1f) * 0.5f).coerceIn(0f, 1f))
            }
            if (updated.isMuted != current.isMuted) {
                mixerAndAuto.recordLiveTouchLatchPoint(trackId, com.example.data.AutomationParams.MUTE, if (updated.isMuted) 1f else 0f)
            }
            if (updated.isSolo != current.isSolo) {
                mixerAndAuto.recordLiveTouchLatchPoint(trackId, com.example.data.AutomationParams.SOLO, if (updated.isSolo) 1f else 0f)
            }
            val oldCutoff = current.instrumentParamsMap()["cutoff"]
            val newCutoff = updated.instrumentParamsMap()["cutoff"]
            if (oldCutoff != null && newCutoff != null && kotlin.math.abs(newCutoff - oldCutoff) > 0.004f) {
                mixerAndAuto.recordLiveTouchLatchPoint(trackId, com.example.data.AutomationParams.CUTOFF, newCutoff.coerceIn(0f, 1f))
            }
        }

        viewModelScope.launch {
            repository.updateTrack(updated)
        }
    }

    fun updateClip(clip: MidiClipEntity) {
        viewModelScope.launch { repository.updateClip(clip) }
    }

    fun updateSelectedClips(transform: (MidiClipEntity) -> MidiClipEntity) {
        val selected = _uiState.value.selectedClips
        if (selected.isEmpty()) return
        viewModelScope.launch {
            repository.updateClips(selected.map { transform(it.clip) })
        }
    }

    fun toggleFreezeTrack(trackId: Long) {
        val state = _uiState.value
        val snap = state.activeSnapshot ?: return
        val trackDetails = snap.tracks.firstOrNull { it.track.id == trackId } ?: return
        val track = trackDetails.track
        if (track.isStackMaster) return

        // Unfreeze immediately and free cached audio file
        if (track.isFrozen) {
            val oldPath = track.frozenAudioPath
            viewModelScope.launch {
                repository.updateTrack(track.copy(isFrozen = false, frozenAudioPath = null))
                withContext(Dispatchers.IO) { clipStore.deleteFrozenFile(oldPath) }
                _uiState.update { it.copy(toastMessage = "Дорожка «${track.name}» разморожена") }
            }
            return
        }

        if (_freezeProgress.value != null) {
            _uiState.update { it.copy(toastMessage = "Дождитесь завершения текущей заморозки") }
            return
        }

        val graph = AudioGraphSnapshot.fromProjectSnapshot(
            snapshot = snap,
            effectiveMetronomeActive = false,
            activeLiveCellIdsByTrack = state.activeLiveCellsByTrack,
            tracksUsingLiveLoops = state.tracksUsingLiveLoops,
            extendedFxConfigs = state.extendedFxConfigs,
            tuningConfig = state.tuningConfig,
            klopfgeistConfig = state.klopfgeistConfig
        )
        val trackSpec = graph.tracks.firstOrNull { it.trackId == trackId } ?: return
        if (trackSpec.notes.isEmpty() && trackSpec.audioRegions.isEmpty() && !trackSpec.orbitConfig.enabled) {
            _uiState.update { it.copy(toastMessage = "На дорожке «${track.name}» нет клипов для заморозки") }
            return
        }

        // Pause transport before offline render so RT thread and offline renderer never contend
        if (audioEngine.isPlaying.value) {
            audioEngine.pause()
        }

        freezeJob?.cancel()
        freezeJob = viewModelScope.launch {
            _freezeProgress.value = TrackFreezeProgress(trackId, track.name, 0f)
            try {
                val res = clipStore.renderFrozenTrackWav(trackSpec, graph) { pct ->
                    _freezeProgress.value = TrackFreezeProgress(trackId, track.name, pct)
                }
                res.onSuccess { wavPath ->
                    val oldPath = track.frozenAudioPath
                    repository.updateTrack(track.copy(isFrozen = true, frozenAudioPath = wavPath))
                    if (!oldPath.isNullOrBlank() && oldPath != wavPath) {
                        withContext(Dispatchers.IO) { clipStore.deleteFrozenFile(oldPath) }
                    }
                    _uiState.update { it.copy(toastMessage = "❄ Дорожка «${track.name}» заморожена (0% CPU)") }
                }.onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Ошибка заморозки: ${err.message ?: "не удалось отрендерить"}") }
                }
            } finally {
                _freezeProgress.value = null
            }
        }
    }

    fun deleteTrack(trackId: Long) {
        val snap = _uiState.value.activeSnapshot ?: return
        if (snap.tracks.size <= 1) {
            _uiState.update { it.copy(toastMessage = "В проекте должна остаться хотя бы одна дорожка") }
            return
        }
        val frozenPath = snap.tracks.firstOrNull { it.track.id == trackId }?.track?.frozenAudioPath
        viewModelScope.launch {
            repository.deleteTrack(trackId)
            if (!frozenPath.isNullOrBlank()) {
                withContext(Dispatchers.IO) { clipStore.deleteFrozenFile(frozenPath) }
            }
        }
    }

    fun addInsertEffect(effectType: EffectType) {
        val track = _uiState.value.selectedTrack ?: return
        val desc = AuraPluginRegistry.getEffectDescriptor(StudioEffectPlugins.pluginIdForEffectType(effectType))
        viewModelScope.launch {
            val msg = pluginController.addOrReplaceEffectPlugin(track, desc, replaceFxId = null)
            _uiState.update { it.copy(showPluginLibrarySheet = false, toastMessage = msg) }
        }
    }

    fun updateEffect(effect: TrackEffectEntity) = viewModelScope.launch { repository.updateEffect(effect) }
    fun deleteEffect(effectId: Long) = viewModelScope.launch { repository.deleteEffect(effectId) }

    fun createClipOnTrack(trackId: Long, startBeat: Double, lengthBeats: Double = 4.0) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId } ?: return
        if (track.track.isFrozen) {
            _uiState.update { it.copy(toastMessage = "Дорожка заморожена (❄)") }
            return
        }
        val snapped = round(startBeat.coerceAtLeast(0.0) * 2.0) / 2.0
        viewModelScope.launch {
            val clipId = repository.addClip(MidiClipEntity(trackId = trackId, name = "${track.track.name} ${track.clips.size + 1}", startBeat = snapped, lengthBeats = lengthBeats))
            _uiState.update { it.copy(selectedTrackId = trackId, selectedClipId = clipId) }
        }
    }

    fun moveClip(clip: MidiClipEntity, newStartBeat: Double) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == clip.trackId }?.track
        if (track?.isFrozen == true || clip.isPositionLocked) return
        val snapStep = _uiState.value.effectiveTracksSnapBeats
        val snapped = if (snapStep > 0.0) (round(newStartBeat.coerceAtLeast(0.0) / snapStep) * snapStep) else newStartBeat.coerceAtLeast(0.0)
        val delta = snapped - clip.startBeat
        viewModelScope.launch {
            if (_uiState.value.isCopyModifierActive) {
                val newId = repository.duplicateClip(clip, snapped)
                _uiState.update { it.copy(selectedClipId = newId, selectedClipIds = setOf(newId), toastMessage = "Регион скопирован") }
            } else {
                repository.updateClip(clip.copy(startBeat = snapped))
                mixerAndAuto.shiftTrackAutomationWithClipMove(clip.trackId, clip.startBeat, clip.effectiveEndBeat, delta)
            }
        }
    }

    fun resizeClip(clip: MidiClipEntity, newLengthBeats: Double) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == clip.trackId }?.track
        if (track?.isFrozen == true) return
        val snapStep = _uiState.value.effectiveTracksSnapBeats.takeIf { it > 0.0 } ?: 0.25
        val snapped = (round(newLengthBeats.coerceAtLeast(0.25) / snapStep) * snapStep).coerceAtLeast(0.25)
        if (_uiState.value.tracksFunctionMode == TracksFunctionMode.STRETCH) {
            regionOps.timeStretchClip(clip.id, snapped)
            return
        }
        viewModelScope.launch { repository.updateClip(clip.copy(lengthBeats = snapped)) }
    }

    fun renameClip(clip: MidiClipEntity, newName: String) {
        if (newName.isBlank()) return
        regionOps.renameSelectedRegionsWithAutoNumbering(newName)
    }

    fun splitClipAtBeat(clip: MidiClipEntity, beat: Double) {
        regionOps.requestSplitClip(clip.id, beat)
    }

    fun duplicateSelectedClip() {
        regionOps.repeatSelectedRegions()
    }

    fun splitSelectedClipAtPlayhead() {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val clip = clipWithNotes.clip
        val splitBeat = playheadBeat.value
        val target = if (splitBeat > clip.startBeat + 0.5 && splitBeat < clip.startBeat + clip.lengthBeats - 0.5) splitBeat else clip.startBeat + clip.lengthBeats / 2.0
        splitClipAtBeat(clip, target)
    }

    fun deleteSelectedClip() {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        viewModelScope.launch { repository.deleteClip(clipWithNotes.clip.id) }
    }

    // --- Piano Roll Notes + Undo/Redo ---
    private fun pushUndoSnapshot(clipId: Long) {
        noteHistory.pushSnapshot(_uiState.value.activeSnapshot, clipId)
        _uiState.update { it.copy(canUndo = noteHistory.canUndo, canRedo = noteHistory.canRedo) }
    }

    fun undo() {
        val entry = noteHistory.popUndo(_uiState.value.activeSnapshot) ?: return
        _uiState.update { it.copy(canUndo = noteHistory.canUndo, canRedo = noteHistory.canRedo) }
        viewModelScope.launch {
            val delTrackId = entry.deleteTrackIdOnUndo
            when {
                delTrackId != null -> repository.deleteTrack(delTrackId)
                entry.deleteClipOnUndo -> repository.deleteClip(entry.clipId)
                else -> repository.replaceClipNotes(entry.clipId, entry.notes)
            }
        }
    }

    fun redo() {
        val entry = noteHistory.popRedo(_uiState.value.activeSnapshot) ?: return
        _uiState.update { it.copy(canUndo = noteHistory.canUndo, canRedo = noteHistory.canRedo) }
        viewModelScope.launch { repository.replaceClipNotes(entry.clipId, entry.notes) }
    }

    fun addNoteInSelectedClip(pitch: Int, rawStartBeat: Double, durationBeats: Double? = null, velocity: Int = 100) {
        addChordNotesInSelectedClip(listOf(pitch), rawStartBeat, durationBeats, velocity)
    }

    fun addChordNotesInSelectedClip(pitches: List<Int>, rawStartBeat: Double, durationBeats: Double? = null, velocity: Int = 100) {
        val (trackWithDetails, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val cleanPitches = pitches.map { it.coerceIn(0, 96) }.distinct()
        if (cleanPitches.isEmpty()) return
        val grid = _uiState.value.quantizeGrid
        val step = grid.stepBeats
        val snappedStart = if (grid == QuantizeGrid.OFF) rawStartBeat.coerceIn(0.0, (clipWithNotes.clip.lengthBeats - 0.125).coerceAtLeast(0.0))
        else (floor(rawStartBeat / step) * step).coerceIn(0.0, (clipWithNotes.clip.lengthBeats - step).coerceAtLeast(0.0))
        val dur = (durationBeats ?: step.coerceAtLeast(0.25)).coerceAtMost((clipWithNotes.clip.lengthBeats - snappedStart).coerceAtLeast(0.125))
        pushUndoSnapshot(clipWithNotes.clip.id)
        cleanPitches.forEach { p -> auditionNoteQuick(trackWithDetails.track.id, p, velocity) }
        viewModelScope.launch {
            val insertedIds = mutableSetOf<Long>()
            cleanPitches.forEach { p ->
                val newId = repository.addNote(
                    MidiNoteEntity(
                        clipId = clipWithNotes.clip.id,
                        pitch = p,
                        startBeat = snappedStart,
                        durationBeats = dur,
                        velocity = velocity.coerceIn(1, 127)
                    )
                )
                if (newId > 0L) insertedIds.add(newId)
            }
            if (insertedIds.isNotEmpty()) {
                _uiState.update { it.copy(selectedNoteIds = insertedIds) }
            }
        }
    }

    /**
     * Commits notes produced by `✏️ Рисовать` (Cymatics SKETCH) or `🎙️ Напеть` (Hum-to-MIDI)
     * as a single Undo snapshot so one tap on Undo reverts the entire stroke/phrase.
     */
    fun addSketchedNotesInSelectedClip(
        drafts: List<com.example.audio.SketchedNoteDraft>,
        toastLabel: String? = null
    ) {
        if (drafts.isEmpty()) return
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val maxLen = clipWithNotes.clip.lengthBeats.coerceAtLeast(4.0)
        pushUndoSnapshot(clipWithNotes.clip.id)
        viewModelScope.launch {
            val insertedIds = mutableSetOf<Long>()
            for (d in drafts) {
                val start = d.startBeat.coerceIn(0.0, (maxLen - 0.0625).coerceAtLeast(0.0))
                val dur = d.durationBeats.coerceIn(0.0625, (maxLen - start).coerceAtLeast(0.0625))
                val newId = repository.addNote(
                    MidiNoteEntity(
                        clipId = clipWithNotes.clip.id,
                        pitch = d.pitch.coerceIn(0, 96),
                        startBeat = start,
                        durationBeats = dur,
                        velocity = d.velocity.coerceIn(1, 127),
                        pitchCurveJson = d.pitchCurveJson
                    )
                )
                if (newId > 0L) insertedIds.add(newId)
            }
            if (insertedIds.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        selectedNoteIds = insertedIds,
                        toastMessage = toastLabel ?: it.toastMessage
                    )
                }
            }
        }
    }

    /**
     * Updates a note's MPE pitch bend curve JSON with Undo support.
     */
    fun updateNotePitchCurve(noteId: Long, pitchCurveJson: String?) {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val existing = clipWithNotes.notes.firstOrNull { it.id == noteId } ?: return
        if (existing.pitchCurveJson == pitchCurveJson) return
        pushUndoSnapshot(clipWithNotes.clip.id)
        viewModelScope.launch {
            repository.updateNote(existing.copy(pitchCurveJson = pitchCurveJson))
        }
    }

    fun applyStrumToSelectedClip(strumMs: Float, strumUp: Boolean) {
        val snapshot = _uiState.value.activeSnapshot ?: return
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val selectedIds = _uiState.value.selectedNoteIds
        val target = clipWithNotes.notes.filter { it.id in selectedIds }.ifEmpty { clipWithNotes.notes }
        if (target.size < 2) return
        val updated = com.example.audio.MidiHumanizeEngine.applyStrumizer(
            notes = target,
            bpm = snapshot.project.bpm,
            strumMs = strumMs,
            strumUp = strumUp,
            clipLengthBeats = clipWithNotes.clip.lengthBeats
        )
        pushUndoSnapshot(clipWithNotes.clip.id)
        viewModelScope.launch {
            repository.updateNotes(updated)
            _uiState.update { it.copy(toastMessage = "Strum применён (${strumMs.toInt()} мс)") }
        }
    }

    fun applyHumanizeToSelectedClip(velocityRange: Int, timingTicks: Int) {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val selectedIds = _uiState.value.selectedNoteIds
        val target = clipWithNotes.notes.filter { it.id in selectedIds }.ifEmpty { clipWithNotes.notes }
        if (target.isEmpty()) return
        val updated = com.example.audio.MidiHumanizeEngine.applyHumanizer(
            notes = target,
            velocityRange = velocityRange,
            timingTicks = timingTicks,
            clipLengthBeats = clipWithNotes.clip.lengthBeats
        )
        pushUndoSnapshot(clipWithNotes.clip.id)
        viewModelScope.launch {
            repository.updateNotes(updated)
            _uiState.update { it.copy(toastMessage = "Humanize применён (${updated.size} нот)") }
        }
    }

    fun cycleClipColor(clip: MidiClipEntity) {
        val nextColor = ((clip.colorIndex ?: 0) + 1) % 8
        viewModelScope.launch {
            repository.updateClip(clip.copy(colorIndex = nextColor))
        }
    }

    fun setClipColor(clip: MidiClipEntity, colorIndex: Int) {
        val safeIdx = ((colorIndex % 8) + 8) % 8
        viewModelScope.launch {
            repository.updateClip(clip.copy(colorIndex = safeIdx))
        }
    }

    fun moveNote(note: MidiNoteEntity, newPitch: Int, newStartBeat: Double, saveUndo: Boolean = true) {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val grid = _uiState.value.quantizeGrid
        val snapped = if (grid == QuantizeGrid.OFF) newStartBeat else round(newStartBeat / grid.stepBeats) * grid.stepBeats
        val clamped = snapped.coerceIn(0.0, (clipWithNotes.clip.lengthBeats - note.durationBeats).coerceAtLeast(0.0))
        if (saveUndo) pushUndoSnapshot(note.clipId)
        viewModelScope.launch { repository.updateNote(note.copy(pitch = newPitch.coerceIn(0, 96), startBeat = clamped)) }
    }

    fun moveNotes(updates: Map<Long, Pair<Int, Double>>, saveUndo: Boolean = true) {
        if (updates.isEmpty()) return
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val clipLen = clipWithNotes.clip.lengthBeats
        val modified = clipWithNotes.notes.mapNotNull { note ->
            val target = updates[note.id] ?: return@mapNotNull null
            val newPitch = target.first.coerceIn(0, 96)
            val newStart = target.second.coerceIn(0.0, (clipLen - note.durationBeats).coerceAtLeast(0.0))
            if (newPitch == note.pitch && kotlin.math.abs(newStart - note.startBeat) < 1e-6) {
                null
            } else {
                note.copy(pitch = newPitch, startBeat = newStart)
            }
        }
        if (modified.isEmpty()) return
        if (saveUndo) pushUndoSnapshot(clipWithNotes.clip.id)
        viewModelScope.launch { repository.updateNotes(modified) }
    }

    fun resizeNote(note: MidiNoteEntity, newDurationBeats: Double, saveUndo: Boolean = true) {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val grid = _uiState.value.quantizeGrid
        val minStep = grid.stepBeats.coerceAtLeast(0.125)
        val snapped = if (grid == QuantizeGrid.OFF) newDurationBeats else round(newDurationBeats / minStep) * minStep
        val clamped = snapped.coerceIn(minStep, (clipWithNotes.clip.lengthBeats - note.startBeat).coerceAtLeast(minStep))
        if (saveUndo) pushUndoSnapshot(note.clipId)
        viewModelScope.launch { repository.updateNote(note.copy(durationBeats = clamped)) }
    }

    fun deleteNote(note: MidiNoteEntity) {
        pushUndoSnapshot(note.clipId)
        _uiState.update { it.copy(selectedNoteIds = it.selectedNoteIds - note.id) }
        viewModelScope.launch { repository.deleteNote(note.id) }
    }

    fun deleteSelectedNotes() {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val ids = _uiState.value.selectedNoteIds
        if (ids.isEmpty()) return
        val toDelete = clipWithNotes.notes.filter { it.id in ids }
        if (toDelete.isEmpty()) return
        pushUndoSnapshot(clipWithNotes.clip.id)
        _uiState.update { it.copy(selectedNoteIds = emptySet()) }
        viewModelScope.launch {
            val remaining = clipWithNotes.notes.filterNot { it.id in ids }
            repository.replaceClipNotes(clipWithNotes.clip.id, remaining)
        }
    }

    fun setNoteVelocity(note: MidiNoteEntity, newVelocity: Int) = viewModelScope.launch { repository.updateNote(note.copy(velocity = newVelocity.coerceIn(1, 127))) }

    fun quantizeSelectedClip() {
        val (_, clipWithNotes) = _uiState.value.selectedClipWithTrack ?: return
        val grid = _uiState.value.quantizeGrid
        if (grid == QuantizeGrid.OFF || clipWithNotes.notes.isEmpty()) return
        val step = grid.stepBeats
        pushUndoSnapshot(clipWithNotes.clip.id)
        val quantized = clipWithNotes.notes.map { n -> n.copy(startBeat = (round(n.startBeat / step) * step).coerceIn(0.0, (clipWithNotes.clip.lengthBeats - step).coerceAtLeast(0.0))) }
        viewModelScope.launch { repository.updateNotes(quantized); _uiState.update { it.copy(toastMessage = "Квантизация применена (${grid.label})") } }
    }

    fun auditionNoteOn(trackId: Long, pitch: Int, velocity: Int = 105) = audioEngine.auditionNoteOn(trackId, pitch, velocity)
    fun auditionNoteOff(trackId: Long, pitch: Int) = audioEngine.auditionNoteOff(trackId, pitch)
    private fun auditionNoteQuick(trackId: Long, pitch: Int, velocity: Int) {
        viewModelScope.launch { audioEngine.auditionNoteOn(trackId, pitch, velocity); delay(190); audioEngine.auditionNoteOff(trackId, pitch) }
    }

    fun setArrangerZoom(zoom: Float) = _uiState.update { it.copy(arrangerZoomX = zoom.coerceIn(0.45f, 3.0f)) }
    fun setPianoRollZoom(zoomX: Float? = null, zoomY: Float? = null) = _uiState.update { it.copy(pianoRollZoomX = (zoomX ?: it.pianoRollZoomX).coerceIn(0.55f, 3.0f), pianoRollZoomY = (zoomY ?: it.pianoRollZoomY).coerceIn(0.65f, 2.2f)) }
    fun setPianoRollTool(tool: PianoRollTool) = _uiState.update { it.copy(pianoRollTool = tool) }
    fun setQuantizeGrid(grid: QuantizeGrid) = _uiState.update { it.copy(quantizeGrid = grid) }

    // --- Modals, MIDI Settings & Modular Plugin Library ---
    fun setShowMediaBay(show: Boolean) { if (!show) stopQuickLookPreview(); _uiState.update { it.copy(showMediaBaySheet = show) } }
    fun setShowAddTrackDialog(show: Boolean) = _uiState.update { it.copy(showAddTrackDialog = show) }
    fun setShowBpmDialog(show: Boolean) = _uiState.update { it.copy(showBpmDialog = show) }
    fun setShowSignaturesDialog(show: Boolean) = _uiState.update { it.copy(showSignaturesDialog = show) }
    fun setShowCustomizeControlBar(show: Boolean) = _uiState.update { it.copy(showCustomizeControlBarDialog = show) }
    fun setShowTunerDialog(show: Boolean) { if (!show) tunerEngine.stop(); _uiState.update { it.copy(showTunerDialog = show) } }
    fun setShowMidiSettings(show: Boolean) { if (show) externalMidiManager.refreshDevices(); _uiState.update { it.copy(showMidiSettingsDialog = show) } }
    fun setShowTrackSearch(show: Boolean) = _uiState.update { it.copy(showTrackSearchDialog = show) }
    fun setShowRecordingSettings(show: Boolean) = _uiState.update { it.copy(showRecordingSettingsDialog = show) }
    fun setShowBounceInPlace(show: Boolean) = _uiState.update { it.copy(showBounceInPlaceDialog = show) }
    fun setShowNormalizeGain(show: Boolean) = _uiState.update { it.copy(showNormalizeGainDialog = show) }
    fun setEditingChordId(chordId: Long?) = _uiState.update { it.copy(editingChordId = chordId, midiChordCaptureActive = false) }
    fun toggleMidiChordCapture() = _uiState.update { it.copy(midiChordCaptureActive = !it.midiChordCaptureActive) }
    fun dismissPendingSplitRequest() = _uiState.update { it.copy(pendingSplitRequest = null) }
    fun toggleVirtualMidiIn() { val next = !_uiState.value.virtualMidiInEnabled; externalMidiManager.setVirtualMidiInEnabled(next); _uiState.update { it.copy(virtualMidiInEnabled = next) } }
    fun toggleVirtualMidiOut() = _uiState.update { it.copy(virtualMidiOutEnabled = !it.virtualMidiOutEnabled) }
    fun refreshMidiDevices() = externalMidiManager.refreshDevices()
    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }
    fun dismissExportStatus() = _uiState.update { it.copy(exportStatus = ExportStatus.Idle) }

    fun openPluginLibrary(
        tab: PluginKind = PluginKind.INSTRUMENT,
        trackId: Long? = null,
        replaceFxId: Long? = null
    ) {
        _uiState.update {
            it.copy(
                showPluginLibrarySheet = true,
                pluginLibraryInitialTab = tab,
                pluginLibraryTargetTrackId = trackId ?: it.selectedTrack?.track?.id,
                pluginLibraryReplaceFxId = replaceFxId
            )
        }
    }

    fun closePluginLibrary() {
        _uiState.update {
            it.copy(showPluginLibrarySheet = false, pluginLibraryReplaceFxId = null)
        }
    }

    fun selectPluginFromLibrary(descriptor: AuraPluginDescriptor) {
        val state = _uiState.value
        val targetTrackId = state.pluginLibraryTargetTrackId ?: state.selectedTrack?.track?.id
        if (targetTrackId == com.example.audio.MASTER_BUS_ID && descriptor.kind == PluginKind.EFFECT) {
            val msg = mixerAndAuto.addOutputFxPlugin(descriptor)
            _uiState.update {
                it.copy(
                    showPluginLibrarySheet = false,
                    pluginLibraryReplaceFxId = null,
                    toastMessage = msg
                )
            }
            return
        }
        val trackDetails = state.activeSnapshot?.tracks?.firstOrNull { it.track.id == targetTrackId }
            ?: state.selectedTrack
            ?: return
        val replaceFxId = state.pluginLibraryReplaceFxId
        viewModelScope.launch {
            val msg = when (descriptor.kind) {
                PluginKind.INSTRUMENT -> pluginController.assignInstrumentPlugin(trackDetails.track, descriptor)
                PluginKind.EFFECT -> pluginController.addOrReplaceEffectPlugin(trackDetails, descriptor, replaceFxId)
            }
            _uiState.update {
                it.copy(
                    showPluginLibrarySheet = false,
                    pluginLibraryReplaceFxId = null,
                    toastMessage = msg
                )
            }
        }
    }

    fun updateTrackInstrumentParam(trackId: Long, paramId: String, value: Float) {
        updateTrackById(trackId) { it.withInstrumentParam(paramId, value) }
    }

    fun updateTrackInstrumentParamsBatch(trackId: Long, params: Map<String, Float>) {
        updateTrackById(trackId) { it.withInstrumentParams(params) }
    }

    fun applyTrackInstrumentPreset(trackId: Long, preset: AuraPluginPreset) {
        val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        viewModelScope.launch {
            val msg = pluginController.applyInstrumentPreset(track, preset)
            _uiState.update { it.copy(toastMessage = msg) }
        }
    }

    fun setTrackInstrumentLibraryPath(trackId: Long, path: String?) {
        updateTrackById(trackId) { it.copy(instrumentLibraryPath = path) }
    }

    fun updateEffectParam(effect: TrackEffectEntity, paramId: String, value: Float) {
        updateEffect(effect.withParam(paramId, value))
    }

    fun toggleEffectBypass(effect: TrackEffectEntity) {
        updateEffect(effect.copy(isBypassed = !effect.isBypassed))
    }

    fun applyEffectPreset(effect: TrackEffectEntity, preset: AuraPluginPreset) {
        viewModelScope.launch {
            val msg = pluginController.applyEffectPreset(effect, preset)
            _uiState.update { it.copy(toastMessage = msg) }
        }
    }

    fun togglePluginFavorite(pluginId: String) {
        viewModelScope.launch { repository.toggleBrowserFavorite("plugin:$pluginId") }
    }

    // --- Projects, Quick Look Preview & WAV Export ---
    fun toggleQuickLookPreview(projectId: Long) {
        if (_uiState.value.quickLookProjectId == projectId) {
            stopQuickLookPreview()
        } else {
            viewModelScope.launch {
                val ok = trackActions.startQuickLookPreview(projectId, audioEngine)
                if (ok) _uiState.update { it.copy(quickLookProjectId = projectId) }
            }
        }
    }

    fun stopQuickLookPreview() {
        if (_uiState.value.quickLookProjectId != null) {
            trackActions.stopQuickLookPreview(_uiState.value.activeSnapshot, audioEngine)
            _uiState.update { it.copy(quickLookProjectId = null) }
        }
    }

    fun switchProject(projectId: Long) {
        stopQuickLookPreview()
        stopPlayback()
        noteHistory.clear()
        _uiState.update { it.copy(canUndo = false, canRedo = false, showMediaBaySheet = false) }
        activeProjectId.value = projectId
    }

    fun createNewEmptyProject(name: String, bpm: Double = 120.0, timeSigNum: Int = 4, timeSigDen: Int = 4, keyRoot: Int = 0, keyIsMinor: Boolean = false, sampleRate: Int = 44100) {
        stopQuickLookPreview(); stopPlayback()
        viewModelScope.launch {
            val id = repository.createEmptyProject(name.ifBlank { "New Project" }, bpm, timeSigNum, timeSigDen, keyRoot, keyIsMinor, sampleRate)
            activeProjectId.value = id
            _uiState.update { it.copy(showMediaBaySheet = false, toastMessage = "Создан проект «${name.ifBlank { "New Project" }}»") }
        }
    }

    fun renameProject(projectId: Long, newName: String) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        if (newName.isBlank()) return
        viewModelScope.launch { repository.updateProject(proj.copy(name = newName.trim())) }
    }

    fun createNewDemoProject() {
        stopQuickLookPreview(); stopPlayback()
        viewModelScope.launch {
            val id = repository.createDemoProject("Neon Sketch #${_uiState.value.projects.size + 1}")
            activeProjectId.value = id
            _uiState.update { it.copy(showMediaBaySheet = false, toastMessage = "Демо-проект загружен") }
        }
    }

    fun createLiveLoopsStarterProject(templateName: String) {
        stopQuickLookPreview(); stopPlayback()
        viewModelScope.launch {
            val id = repository.createLiveLoopsStarterProject(templateName)
            activeProjectId.value = id
            _uiState.update {
                it.copy(
                    showMediaBaySheet = false,
                    mainWorkspaceView = MainWorkspaceView.LIVE_LOOPS,
                    toastMessage = "Live Loops Starter Grid «$templateName» создан"
                )
            }
        }
    }

    fun duplicateProject(projectId: Long) {
        val proj = _uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            val newId = repository.duplicateProject(projectId, "${proj.name} Copy")
            activeProjectId.value = newId
            _uiState.update { it.copy(toastMessage = "Проект дублирован") }
        }
    }

    fun deleteProject(projectId: Long) {
        val all = _uiState.value.projects
        if (all.size <= 1) { _uiState.update { it.copy(toastMessage = "Нельзя удалить последний проект") }; return }
        viewModelScope.launch {
            if (activeProjectId.value == projectId) { stopPlayback(); activeProjectId.value = all.first { it.id != projectId }.id }
            repository.deleteProject(projectId)
        }
    }

    fun createStarterTemplateProject(templateId: String) {
        stopQuickLookPreview(); stopPlayback()
        viewModelScope.launch {
            val id = repository.createStarterTemplateProject(templateId)
            activeProjectId.value = id
            val label = when (templateId) {
                "hiphop" -> "Hip-Hop / Trap"
                "lofi" -> "Lo-Fi Chill"
                else -> "Electronic Beat"
            }
            _uiState.update {
                it.copy(
                    showMediaBaySheet = false,
                    mainWorkspaceView = MainWorkspaceView.TRACKS,
                    toastMessage = "Шаблон «$label» загружен"
                )
            }
        }
    }

    // --- Mastering Assistant (Real DSP Analysis + Real-Time Stereo Out Chain) ---
    fun setShowMasteringAssistant(show: Boolean) = _uiState.update { it.copy(showMasteringAssistantDialog = show) }

    fun updateMasteringState(transform: (MasteringAssistantState) -> MasteringAssistantState) {
        _uiState.update { state ->
            val next = transform(state.masteringState)
            audioEngine.updateMasteringState(next)
            state.copy(masteringState = next)
        }
    }

    fun runMasteringAnalysis() {
        val state = _uiState.value
        val snap = state.activeSnapshot ?: return
        if (state.isAnalyzingMaster) return
        val graph = AudioGraphSnapshot.fromProjectSnapshot(snapshot = snap)
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingMaster = true) }
            val (mixL, mixR) = wavExporter.renderMixForAnalysis(graph, maxBeats = 16.0)
            val analyzed = MasteringAnalyzer.analyzeMix(mixL, mixR, _uiState.value.masteringState)
            audioEngine.updateMasteringState(analyzed)
            _uiState.update {
                it.copy(
                    isAnalyzingMaster = false,
                    masteringState = analyzed,
                    toastMessage = "Mastering Assistant откалиброван (${String.format(java.util.Locale.US, "%.1f", analyzed.estimatedOutputLufs)} LUFS)"
                )
            }
        }
    }

    // --- Remix FX (Real-Time Multi-Touch Master Bus Performance FX) ---
    fun updateRemixFx(transform: (RemixFxState) -> RemixFxState) {
        _uiState.update { state ->
            val next = transform(state.remixFxState)
            audioEngine.updateRemixFxState(next)
            state.copy(remixFxState = next)
        }
    }

    fun resetRemixFx() {
        val fresh = RemixFxState()
        audioEngine.updateRemixFxState(fresh)
        _uiState.update { it.copy(remixFxState = fresh) }
    }

    // --- Quick Help Mode (?) ---
    fun toggleQuickHelp() = _uiState.update { it.copy(quickHelpEnabled = !it.quickHelpEnabled) }

    // --- External Library / Sample Import for Modular Instrument Plugins & AuraSampler ---
    fun importInstrumentLibraryForTrack(trackId: Long, uri: Uri) {
        viewModelScope.launch {
            val track = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track
            if (track?.instrumentPluginId == com.example.plugins.AuraPluginIds.AURA_SAMPLER) {
                importSamplerResult(trackId, com.example.plugins.sampler.SamplerLibraryManager.importAnyFile(getApplication(), uri))
                return@launch
            }
            val imported = clipStore.importAudioUriAsWav(uri)
            if (imported == null) {
                val pathStr = uri.toString()
                setTrackInstrumentLibraryPath(trackId, pathStr)
                _uiState.update { it.copy(toastMessage = "Библиотека подключена") }
                return@launch
            }
            val (filePath, sampleName) = imported
            setTrackInstrumentLibraryPath(trackId, filePath)
            _uiState.update { it.copy(toastMessage = "Файл «$sampleName» загружен в плагин") }
        }
    }

    fun importSf2ForTrack(trackId: Long, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Импорт .sf2 библиотеки…") }
            val result = com.example.plugins.sampler.SamplerLibraryManager.importSf2(getApplication(), uri)
            importSamplerResult(trackId, result)
        }
    }

    fun importSfzZipForTrack(trackId: Long, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Распаковка SFZ архива…") }
            val result = com.example.plugins.sampler.SamplerLibraryManager.importSfzZip(getApplication(), uri)
            importSamplerResult(trackId, result)
        }
    }

    fun importSfzFolderForTrack(trackId: Long, treeUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Копирование SFZ папки…") }
            val result = com.example.plugins.sampler.SamplerLibraryManager.importSfzFolder(getApplication(), treeUri)
            importSamplerResult(trackId, result)
        }
    }

    fun importVitalPresetForTrack(trackId: Long, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Импорт пресета .vital…") }
            val result = com.example.plugins.wavetable.AuraWaveLibraryManager.importVitalFromUri(getApplication(), uri)
            result.fold(
                onSuccess = { (file, parsed) ->
                    updateTrackById(trackId) { tr ->
                        tr.copy(
                            instrumentPluginId = com.example.plugins.AuraPluginIds.AURA_WAVE,
                            instrumentParamsJson = com.example.plugins.PluginParamsJson.serialize(parsed.params),
                            instrumentLibraryPath = file.absolutePath,
                            instrumentPresetId = parsed.name
                        )
                    }
                    _uiState.update { it.copy(toastMessage = "Пресет Vital «${parsed.name}» загружен в AuraWave") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Ошибка импорта .vital") }
                }
            )
        }
    }

    fun importWavetableForTrack(trackId: Long, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Загрузка и Mip-Map анализ WAV-таблицы…") }
            val result = com.example.plugins.wavetable.AuraWaveLibraryManager.importWavetableFromUri(getApplication(), uri)
            result.fold(
                onSuccess = { (file, wt) ->
                    updateTrackById(trackId) { tr ->
                        tr.copy(
                            instrumentPluginId = com.example.plugins.AuraPluginIds.AURA_WAVE,
                            instrumentLibraryPath = file.absolutePath,
                            instrumentPresetId = wt.name
                        )
                    }
                    _uiState.update { it.copy(toastMessage = "Волновая таблица «${wt.name}» (${wt.frameCount} кадров) загружена") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Ошибка импорта WAV-таблицы") }
                }
            )
        }
    }

    private suspend fun importSamplerResult(
        trackId: Long,
        result: Result<com.example.plugins.sampler.SamplerLibraryEntry>
    ) {
        result.fold(
            onSuccess = { entry ->
                val presets = com.example.plugins.sampler.SamplerLibraryManager.listPresets(entry.filePath)
                val firstPreset = presets.firstOrNull()
                val firstPresetKey = firstPreset?.idKey ?: "0:0"
                val (bank, preset) = com.example.plugins.sampler.SamplerPresetRef.parseBankPreset(firstPresetKey)

                // Pre-validate loading the first preset off the main thread BEFORE saving to Room,
                // so a corrupted or out-of-memory .sf2 file can NEVER cause a crash loop on relaunch!
                val validated = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    try {
                        com.example.plugins.sampler.SamplerLibraryManager.loadPresetBlocking(entry.filePath, bank, preset)
                    } catch (_: OutOfMemoryError) {
                        com.example.plugins.sampler.SamplerSampleCache.clear()
                        null
                    } catch (_: Throwable) {
                        null
                    }
                }
                if (validated == null) {
                    com.example.plugins.sampler.SamplerLibraryManager.deleteLibrary(entry)
                    _uiState.update {
                        it.copy(toastMessage = "Не удалось загрузить пресеты из «${entry.name}» (неподдерживаемый формат или нехватка памяти)")
                    }
                    return
                }
                selectSamplerLibraryAndPresetInternal(trackId, entry.filePath, firstPresetKey)
                _uiState.update {
                    it.copy(toastMessage = "Импортировано: ${entry.name} (${entry.format.badge}, ${entry.sizeLabel})")
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(toastMessage = err.message ?: "Ошибка импорта библиотеки")
                }
            }
        )
    }

    fun selectSamplerLibraryAndPreset(trackId: Long, libraryPath: String, presetId: String) {
        viewModelScope.launch {
            selectSamplerLibraryAndPresetInternal(trackId, libraryPath, presetId)
        }
    }

    private suspend fun selectSamplerLibraryAndPresetInternal(
        trackId: Long,
        libraryPath: String,
        presetId: String
    ) {
        val current = _uiState.value.activeSnapshot?.tracks?.firstOrNull { it.track.id == trackId }?.track ?: return
        val restoredParamsJson = if (libraryPath.endsWith(".multisample", ignoreCase = true)) {
            withContext(Dispatchers.IO) {
                val ext = com.example.plugins.sampler.MultisampleLoader.readEngineExtension(java.io.File(libraryPath))
                ext?.let { PluginParamsJson.serialize(it.toMacroParamsMap()) }
            }
        } else {
            null
        }
        repository.updateTrack(
            current.copy(
                instrumentLibraryPath = libraryPath,
                instrumentPresetId = presetId,
                instrumentParamsJson = restoredParamsJson ?: current.instrumentParamsJson
            )
        )
    }

    fun auditionSamplerChord(trackId: Long) {
        viewModelScope.launch {
            val chord = listOf(60, 64, 67, 72)
            chord.forEachIndexed { idx, p ->
                if (idx > 0) delay(35)
                audioEngine.auditionNoteOn(trackId, p, 96)
            }
            delay(520)
            chord.forEach { p -> audioEngine.auditionNoteOff(trackId, p) }
        }
    }

    fun auditionSamplerNote(trackId: Long, pitch: Int) {
        viewModelScope.launch {
            audioEngine.auditionNoteOn(trackId, pitch.coerceIn(0, 127), 102)
            delay(360)
            audioEngine.auditionNoteOff(trackId, pitch.coerceIn(0, 127))
        }
    }

    fun toggleSamplerSustainHold(trackId: Long, active: Boolean) {
        _uiState.update { it.copy(playSurface = it.playSurface.copy(sustainLocked = active, sustainActive = active)) }
        audioEngine.setSustain(trackId, active)
    }

    /**
     * Dumps MIDI notes generated by a plugin (e.g. AuraSlice "Dump MIDI") into the track's current
     * MIDI clip (reusing an existing selected MIDI clip or creating a new bar-aligned clip) with full Undo support.
     */
    fun dumpPluginMidiToClip(
        trackId: Long,
        notes: List<com.example.plugins.ui.PluginDumpedMidiNote>,
        totalBeats: Double,
        clipTitle: String
    ) {
        if (notes.isEmpty()) return
        val snapshot = _uiState.value.activeSnapshot ?: return
        val trackDetails = snapshot.tracks.firstOrNull { it.track.id == trackId } ?: return
        if (trackDetails.track.isAudioTrack) {
            _uiState.update { it.copy(toastMessage = "Выберите MIDI-дорожку для Dump MIDI") }
            return
        }
        val neededBeats = kotlin.math.ceil(totalBeats.coerceAtLeast(4.0) / 4.0) * 4.0
        val rawStartBeat = kotlin.math.floor(audioEngine.playheadBeat.value / 4.0) * 4.0

        viewModelScope.launch {
            val curSelectedClip = trackDetails.clips.firstOrNull { it.clip.id == _uiState.value.selectedClipId }
            val reuseSelectedMidi = curSelectedClip != null &&
                curSelectedClip.clip.regionTypeEnum == DefaultRegionType.MIDI

            val targetClipId: Long
            val clipName: String
            if (reuseSelectedMidi && curSelectedClip != null) {
                val baseClip = curSelectedClip.clip
                targetClipId = baseClip.id
                clipName = baseClip.name
                pushUndoSnapshot(targetClipId)
                val nextLen = maxOf(baseClip.lengthBeats, neededBeats)
                if (nextLen > baseClip.lengthBeats) {
                    repository.updateClip(baseClip.copy(lengthBeats = nextLen))
                }
            } else {
                val collidesAtStart = trackDetails.clips.any { c ->
                    rawStartBeat >= c.clip.startBeat && rawStartBeat < c.clip.startBeat + c.clip.lengthBeats
                }
                val startBeat = if (collidesAtStart) {
                    val lastEnd = trackDetails.clips.maxOfOrNull { it.clip.startBeat + it.clip.lengthBeats } ?: 0.0
                    kotlin.math.ceil(lastEnd / 4.0) * 4.0
                } else {
                    rawStartBeat
                }
                val newClip = MidiClipEntity(
                    trackId = trackId,
                    name = clipTitle.ifBlank { "AuraSlice MIDI" },
                    startBeat = startBeat,
                    lengthBeats = neededBeats
                )
                targetClipId = repository.addClip(newClip)
                clipName = newClip.name
                noteHistory.pushCreatedClip(targetClipId)
            }

            val entities = notes.map { n ->
                MidiNoteEntity(
                    clipId = targetClipId,
                    pitch = n.pitch.coerceIn(0, 96),
                    startBeat = n.startBeat.coerceAtLeast(0.0),
                    durationBeats = n.durationBeats.coerceAtLeast(0.0625),
                    velocity = n.velocity.coerceIn(1, 127)
                )
            }
            repository.replaceClipNotes(targetClipId, entities)

            pendingSelectedClipId = targetClipId
            _uiState.update {
                it.copy(
                    selectedTrackId = trackId,
                    selectedClipId = targetClipId,
                    selectedClipIds = setOf(targetClipId),
                    canUndo = noteHistory.canUndo,
                    canRedo = noteHistory.canRedo,
                    toastMessage = "Dump MIDI: ${entities.size} нот → «$clipName»"
                )
            }
        }
    }

    fun exportCurrentProjectToWav() {
        val state = _uiState.value
        val snap = state.activeSnapshot ?: return
        val graph = AudioGraphSnapshot.fromProjectSnapshot(
            snapshot = snap,
            extendedFxConfigs = state.extendedFxConfigs,
            tuningConfig = state.tuningConfig,
            klopfgeistConfig = state.klopfgeistConfig
        )
        viewModelScope.launch {
            _uiState.update { it.copy(exportStatus = ExportStatus.Rendering(0f)) }
            wavExporter.exportToWav(snap.project.name, graph, state.masteringState) { p ->
                _uiState.update { it.copy(exportStatus = ExportStatus.Rendering(p)) }
            }.fold(
                onSuccess = { path -> _uiState.update { it.copy(exportStatus = ExportStatus.Success(path), toastMessage = "WAV сохранён: $path") } },
                onFailure = { err -> _uiState.update { it.copy(exportStatus = ExportStatus.Error(err.message ?: "Ошибка экспорта WAV")) } }
            )
        }
    }

    // ==================== STUDIO SETTINGS, TUNING, METRONOME, FX & EXPORT ====================

    fun setShowSettingsDialog(show: Boolean) {
        if (show) externalMidiManager.refreshDevices()
        _uiState.update { it.copy(part5 = it.part5.copy(showSettingsDialog = show)) }
    }

    fun setShowExportDialog(show: Boolean) {
        if (!show) _uiState.update { it.copy(exportStatus = ExportStatus.Idle, part5 = it.part5.copy(showExportDialog = false)) }
        else _uiState.update { it.copy(part5 = it.part5.copy(showExportDialog = true)) }
    }

    fun setShowLearnMidiDialog(show: Boolean) {
        _uiState.update {
            it.copy(
                part5 = it.part5.copy(
                    showLearnMidiDialog = show,
                    isLearnMidiActive = if (!show) false else it.isLearnMidiActive
                )
            )
        }
    }

    fun updateAppSettings(transform: (AppSettingsConfig) -> AppSettingsConfig) {
        var newBufferSize = -1
        var newMultiCore: Boolean? = null
        _uiState.update { state ->
            val next = transform(state.appSettings)
            if (next.ioBufferSize != state.appSettings.ioBufferSize) {
                newBufferSize = next.ioBufferSize
            }
            if (next.multiCoreDsp != state.appSettings.multiCoreDsp) {
                newMultiCore = next.multiCoreDsp
            }
            AppSettingsStore.saveAppSettings(getApplication(), next)
            state.copy(
                part5 = state.part5.copy(appSettings = next),
                selectRegionsOnTrackSelection = next.selectRegionsOnTrackSelection
            )
        }
        if (newBufferSize > 0) {
            audioEngine.setBufferFrames(newBufferSize)
        }
        newMultiCore?.let { audioEngine.setMultiCoreEnabled(it) }
    }

    fun updateKlopfgeist(transform: (KlopfgeistConfig) -> KlopfgeistConfig) {
        _uiState.update { state -> state.copy(part5 = state.part5.copy(klopfgeistConfig = transform(state.klopfgeistConfig))) }
        pushGraphSnapshot()
    }

    fun testMetronomeClick() {
        audioEngine.triggerCountInClick(accent = true)
    }

    fun updateTuning(transform: (ProjectTuningConfig) -> ProjectTuningConfig) {
        _uiState.update { state -> state.copy(part5 = state.part5.copy(tuningConfig = transform(state.tuningConfig))) }
        pushGraphSnapshot()
    }

    fun setProjectSampleRate(rate: Int) {
        val proj = _uiState.value.activeSnapshot?.project ?: return
        viewModelScope.launch {
            repository.updateProject(proj.copy(sampleRate = rate))
            _uiState.update { it.copy(toastMessage = "Частота проекта: $rate Гц") }
        }
    }

    fun updateExtendedFxConfig(
        effectId: Long,
        fallback: ExtendedFxConfig,
        transform: (ExtendedFxConfig) -> ExtendedFxConfig
    ) {
        _uiState.update { state ->
            val cur = state.extendedFxConfigs[effectId]?.takeIf { it::class == fallback::class } ?: fallback
            val next = transform(cur)
            state.copy(part5 = state.part5.copy(extendedFxConfigs = state.extendedFxConfigs + (effectId to next)))
        }
        pushGraphSnapshot()
    }

    // --- Full Project Export & System Share ---
    fun runProjectExport(config: ExportRequestConfig) {
        val state = _uiState.value
        val snap = state.activeSnapshot ?: return
        val graph = AudioGraphSnapshot.fromProjectSnapshot(
            snapshot = snap,
            extendedFxConfigs = state.extendedFxConfigs,
            tuningConfig = state.tuningConfig,
            klopfgeistConfig = state.klopfgeistConfig
        )
        viewModelScope.launch {
            _uiState.update { it.copy(exportStatus = ExportStatus.Rendering(0f), part5 = it.part5.copy(lastCompletedExport = null)) }
            projectExportEngine.export(
                config = config,
                snapshot = snap,
                graph = graph,
                masteringState = state.masteringState,
                selectedTrackIds = state.selectedTrackIds
            ) { p ->
                _uiState.update { it.copy(exportStatus = ExportStatus.Rendering(p)) }
            }.fold(
                onSuccess = { res ->
                    _uiState.update {
                        it.copy(
                            exportStatus = ExportStatus.Success(res.displayLocation),
                            part5 = it.part5.copy(lastCompletedExport = res),
                            toastMessage = "Экспортировано: ${res.displayLocation}"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(exportStatus = ExportStatus.Error(err.message ?: "Ошибка экспорта"))
                    }
                }
            )
        }
    }

    fun buildExportShareIntent(result: ExportCompletedResult): Intent =
        projectExportEngine.buildShareIntent(result)

    // --- Learn MIDI Assignments Management & Live Execution (Guide pp. 460-470) ---
    fun toggleLearnMidiActive() = _uiState.update { it.copy(part5 = it.part5.copy(isLearnMidiActive = !it.isLearnMidiActive)) }
    fun setLearnMidiPendingTarget(target: LearnMidiTargetType) = _uiState.update { it.copy(part5 = it.part5.copy(learnMidiPendingTarget = target)) }
    fun toggleLearnMidiPreferFocused() = _uiState.update { it.copy(part5 = it.part5.copy(learnMidiPreferFocusedTrack = !it.learnMidiPreferFocusedTrack)) }
    fun toggleLearnMidiIgnoreNotes() = _uiState.update { it.copy(part5 = it.part5.copy(learnMidiIgnoreNotes = !it.learnMidiIgnoreNotes)) }

    fun addManualLearnMidiAssignment(target: LearnMidiTargetType, cc: Int) {
        captureLearnMidiAssignment(channel = 0, ccOrNote = cc.coerceIn(0, 127), isNote = false, explicitTarget = target)
    }

    private fun captureLearnMidiAssignment(
        channel: Int,
        ccOrNote: Int,
        isNote: Boolean,
        explicitTarget: LearnMidiTargetType? = null
    ) {
        val state = _uiState.value
        val target = explicitTarget ?: state.learnMidiPendingTarget
        val track = state.selectedTrack?.track
        val assignment = LearnMidiAssignment(
            id = "lm_${System.currentTimeMillis()}_${ccOrNote}",
            targetType = target,
            targetLabel = if (state.learnMidiPreferFocusedTrack || track == null) target.label else "${track.name}: ${target.label}",
            pinnedTrackId = if (state.learnMidiPreferFocusedTrack) null else track?.id,
            isFocusedTrack = state.learnMidiPreferFocusedTrack,
            channel = channel,
            ccOrNote = ccOrNote,
            isNoteMessage = isNote
        )
        val updated = state.learnMidiAssignments.filterNot {
            it.channel == channel && it.ccOrNote == ccOrNote && it.isNoteMessage == isNote && it.targetType == target
        } + assignment
        AppSettingsStore.saveLearnMidi(getApplication(), updated)
        _uiState.update {
            it.copy(
                part5 = it.part5.copy(
                    learnMidiAssignments = updated,
                    isLearnMidiActive = false
                ),
                toastMessage = "Привязано: ${assignment.displayMidiControl} → ${assignment.targetLabel}"
            )
        }
    }

    fun updateLearnMidiAssignment(updatedItem: LearnMidiAssignment) {
        val next = _uiState.value.learnMidiAssignments.map { if (it.id == updatedItem.id) updatedItem else it }
        AppSettingsStore.saveLearnMidi(getApplication(), next)
        _uiState.update { it.copy(part5 = it.part5.copy(learnMidiAssignments = next)) }
    }

    fun deleteLearnMidiAssignment(id: String) {
        val next = _uiState.value.learnMidiAssignments.filterNot { it.id == id }
        AppSettingsStore.saveLearnMidi(getApplication(), next)
        _uiState.update { it.copy(part5 = it.part5.copy(learnMidiAssignments = next)) }
    }

    fun deleteProjectLearnMidiAssignments() {
        val next = _uiState.value.learnMidiAssignments.filterNot { it.pinnedTrackId != null }
        AppSettingsStore.saveLearnMidi(getApplication(), next)
        _uiState.update { it.copy(part5 = it.part5.copy(learnMidiAssignments = next), toastMessage = "Назначения проекта удалены") }
    }

    fun deleteAllLearnMidiAssignments() {
        AppSettingsStore.saveLearnMidi(getApplication(), emptyList())
        _uiState.update { it.copy(part5 = it.part5.copy(learnMidiAssignments = emptyList()), toastMessage = "Все MIDI-назначения очищены") }
    }

    private fun applyLearnMidiValue(a: LearnMidiAssignment, rawVal: Int) {
        val state = _uiState.value
        val targetTrack = if (a.isFocusedTrack) {
            state.selectedTrack
        } else {
            state.activeSnapshot?.tracks?.firstOrNull { it.track.id == a.pinnedTrackId } ?: state.selectedTrack
        }

        val rawNorm = (rawVal.coerceIn(0, 127) / 127f)
        val shaped = if (a.invert) 1f - rawNorm else rawNorm
        val mapped = (a.rangeMin + shaped * (a.rangeMax - a.rangeMin)).coerceIn(0f, 1f)
        val pressed = rawVal >= 64

        fun resolveContinuous(): Float = when (a.behavior) {
            MidiControlBehavior.ABSOLUTE -> mapped
            MidiControlBehavior.TOGGLE -> if (pressed) a.rangeMax else a.rangeMin
        }

        when (a.targetType) {
            LearnMidiTargetType.TRACK_VOLUME -> targetTrack?.let { tw ->
                val nextVol = resolveContinuous() * 1.25f
                updateTrackById(tw.track.id) { it.copy(volume = nextVol) }
            }
            LearnMidiTargetType.TRACK_PAN -> targetTrack?.let { tw ->
                val nextPan = resolveContinuous() * 2f - 1f
                updateTrackById(tw.track.id) { it.copy(pan = nextPan.coerceIn(-1f, 1f)) }
            }
            LearnMidiTargetType.TRACK_MUTE -> if (pressed) {
                targetTrack?.let { tw -> updateTrackById(tw.track.id) { it.copy(isMuted = !tw.track.isMuted) } }
            }
            LearnMidiTargetType.TRACK_SOLO -> if (pressed) {
                targetTrack?.let { tw -> updateTrackById(tw.track.id) { it.copy(isSolo = !tw.track.isSolo) } }
            }
            LearnMidiTargetType.SYNTH_CUTOFF -> targetTrack?.let { tw ->
                updateTrackInstrumentParam(tw.track.id, "cutoff", resolveContinuous())
            }
            LearnMidiTargetType.SYNTH_RESONANCE -> targetTrack?.let { tw ->
                val secondParam = tw.track.instrumentDescriptor().parameters.getOrNull(1)?.id ?: "wave"
                updateTrackInstrumentParam(tw.track.id, secondParam, resolveContinuous())
            }
            LearnMidiTargetType.FX_PARAM_1 -> targetTrack?.effects?.firstOrNull()?.let { fx ->
                updateEffectParam(fx, "p1", resolveContinuous())
            }
            LearnMidiTargetType.FX_PARAM_2 -> targetTrack?.effects?.firstOrNull()?.let { fx ->
                updateEffectParam(fx, "p2", resolveContinuous())
            }
            LearnMidiTargetType.FX_PARAM_3 -> targetTrack?.effects?.firstOrNull()?.let { fx ->
                updateEffectParam(fx, "p3", resolveContinuous())
            }
            LearnMidiTargetType.REMIX_FILTER_X -> updateRemixFx { it.copy(filterActive = true, filterX = mapped) }
            LearnMidiTargetType.REMIX_REPEAT_X -> updateRemixFx { it.copy(repeatActive = true, repeatX = mapped) }
            LearnMidiTargetType.TRANSPORT_PLAY -> if (pressed) togglePlayPause()
            LearnMidiTargetType.TRANSPORT_STOP -> if (pressed) stopPlayback()
            LearnMidiTargetType.TRANSPORT_RECORD -> if (pressed) toggleRecord(hasAudioRecordPermission = true)
            LearnMidiTargetType.TRANSPORT_CYCLE -> if (pressed) toggleLoop()
        }
    }

    // --- Tempo Track Operations: Average, Extend Left, Curves ---
    fun replaceTempoTrackByAverage() {
        val proj = _uiState.value.activeSnapshot?.project ?: return
        val events = GlobalTempoEvent.parseList(proj.globalTempoJson)
        if (events.isEmpty()) return
        val avg = ((events.map { it.bpm } + proj.bpm).average()).coerceIn(40.0, 240.0)
        viewModelScope.launch {
            repository.updateProject(proj.copy(bpm = round(avg * 2.0) / 2.0, globalTempoJson = "[]"))
            _uiState.update { it.copy(toastMessage = "Tempo Track заменён средним темпом (${avg.toInt()} BPM)") }
        }
    }

    fun extendTempoEventLeft() {
        val proj = _uiState.value.activeSnapshot?.project ?: return
        val events = GlobalTempoEvent.parseList(proj.globalTempoJson)
        val first = events.firstOrNull() ?: return
        viewModelScope.launch {
            repository.updateProject(
                proj.copy(
                    bpm = first.bpm,
                    globalTempoJson = GlobalTempoEvent.toJsonString(events.drop(1))
                )
            )
            _uiState.update { it.copy(toastMessage = "Extend Left: начальный темп = ${first.bpm.toInt()} BPM") }
        }
    }

    fun cycleTempoEventCurve(eventId: String) {
        val proj = _uiState.value.activeSnapshot?.project ?: return
        val events = GlobalTempoEvent.parseList(proj.globalTempoJson)
        val updated = events.map { ev ->
            if (ev.id == eventId) {
                val nextCurve = when {
                    ev.curve < -0.1f -> 0f
                    ev.curve < 0.1f -> 0.55f
                    else -> -0.55f
                }
                ev.copy(curve = nextCurve)
            } else ev
        }
        viewModelScope.launch {
            repository.updateProject(proj.copy(globalTempoJson = GlobalTempoEvent.toJsonString(updated)))
        }
    }

    fun nudgePlayheadBars(deltaBars: Int) {
        val num = _uiState.value.activeSnapshot?.project?.timeSigNumerator ?: 4
        val next = (playheadBeat.value + deltaBars * num).coerceAtLeast(0.0)
        seekToBeat(next)
    }

    // ── Vocal Suite: AuraTune Lite-Melodyne & Audio Track WAV Import ──

    fun openVocalPitchEditorForClip(clipId: Long) {
        val snap = _uiState.value.activeSnapshot ?: return
        val clip = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId }?.clip
        if (clip == null || clip.audioFilePath.isNullOrBlank()) {
            _uiState.update { it.copy(toastMessage = "Выберите аудиоклип с записью вокала") }
            return
        }
        _pitchEditorClipId.value = clip.id
    }

    fun openVocalPitchEditorForTrack(trackId: Long) {
        val snap = _uiState.value.activeSnapshot ?: return
        val trackDetails = snap.tracks.firstOrNull { it.track.id == trackId }
            ?: _uiState.value.selectedTrack
        val selectedClipId = _uiState.value.selectedClipId
        val targetClip = trackDetails?.clips?.firstOrNull {
            it.clip.id == selectedClipId && !it.clip.audioFilePath.isNullOrBlank()
        }?.clip ?: trackDetails?.clips?.firstOrNull { !it.clip.audioFilePath.isNullOrBlank() }?.clip
            ?: snap.tracks.flatMap { it.clips }.firstOrNull { !it.clip.audioFilePath.isNullOrBlank() }?.clip

        if (targetClip == null) {
            _uiState.update { it.copy(toastMessage = "Запишите вокал или импортируйте .wav на аудиодорожку") }
            return
        }
        _pitchEditorClipId.value = targetClip.id
    }

    fun closeVocalPitchEditor() {
        _pitchEditorClipId.value = null
    }

    fun applyVocalPitchEdits(clipId: Long, tunedPath: String, pitchEditsJson: String) {
        val snap = _uiState.value.activeSnapshot ?: return
        val clip = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId }?.clip ?: return
        viewModelScope.launch {
            clipStore.invalidateCache(tunedPath)
            repository.updateClip(
                clip.copy(
                    tunedAudioPath = tunedPath,
                    pitchEditsJson = pitchEditsJson
                )
            )
            _pitchEditorClipId.value = null
            _uiState.update { it.copy(toastMessage = "Вокал обновлён (AuraTune TD-PSOLA)") }
            pushGraphSnapshot()
        }
    }

    fun resetVocalPitchEdits(clipId: Long) {
        val snap = _uiState.value.activeSnapshot ?: return
        val clip = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId }?.clip ?: return
        viewModelScope.launch {
            clip.tunedAudioPath?.let { oldPath ->
                clipStore.invalidateCache(oldPath)
                runCatching { java.io.File(oldPath).delete() }
            }
            repository.updateClip(
                clip.copy(
                    tunedAudioPath = null,
                    pitchEditsJson = null
                )
            )
            _uiState.update { it.copy(toastMessage = "Вокал сброшен к исходной записи") }
            pushGraphSnapshot()
        }
    }

    fun importVocalWavToAudioTrack(trackId: Long, uri: Uri) {
        val snap = _uiState.value.activeSnapshot ?: return
        val trackDetails = snap.tracks.firstOrNull { it.track.id == trackId } ?: return
        val bpm = snap.project.bpm.coerceIn(40.0, 240.0)
        val startBeat = playheadBeat.value.coerceAtLeast(0.0)
        viewModelScope.launch {
            val imported = clipStore.importAudioUriAsWav(uri)
            if (imported == null) {
                _uiState.update { it.copy(toastMessage = "Не удалось импортировать аудиофайл (.wav)") }
                return@launch
            }
            val (savedPath, displayName) = imported
            val decoded = withContext(Dispatchers.IO) { clipStore.loadWavSync(savedPath) }
            val durationSec = if (decoded != null && decoded.sampleRate > 0) {
                decoded.frameCount.toDouble() / decoded.sampleRate.toDouble()
            } else 4.0
            val durationBeats = (durationSec * (bpm / 60.0)).coerceAtLeast(1.0)
            val clipName = displayName.take(22).ifBlank {
                "Vocal ${trackDetails.clips.size + 1}"
            }
            val clipId = repository.addClip(
                MidiClipEntity(
                    trackId = trackId,
                    name = clipName,
                    startBeat = startBeat,
                    lengthBeats = durationBeats,
                    regionType = DefaultRegionType.AUDIO.name,
                    audioFilePath = savedPath
                )
            )
            _uiState.update {
                it.copy(
                    selectedTrackId = trackId,
                    selectedClipId = clipId,
                    selectedClipIds = setOf(clipId),
                    toastMessage = "Вокал импортирован на «${trackDetails.track.name}»"
                )
            }
            pushGraphSnapshot()
        }
    }
}
