package com.example.viewmodel

import com.example.audio.AudioClipStore
import com.example.audio.AudioEngine
import com.example.audio.AudioGraphSnapshot
import com.example.audio.ChordAnalyzer
import com.example.audio.ChordProgressionPreset
import com.example.data.CellQuantizeStart
import com.example.data.ChordItemEntity
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.LiveLoopCellEntity
import com.example.data.LiveLoopSceneEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.plugin.BrowserLoopItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Modular controller handling:
 * 1. Global Chord Track, Region Chords, Chord Progressions, Chord Groups, Chord ID & Key Analysis (Guide pp. 150-163)
 * 2. Live Loops Grid cells, scenes, quantized triggering, queuing, divider activation & Tracks<->Grid bridging (Guide pp. 180-200)
 */
class LiveLoopsAndChordsController(
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val clipStore: AudioClipStore,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val showToast: (String) -> Unit,
    private val pushGraphUpdate: () -> Unit,
    private val saveUndoSnapshot: () -> Unit
) {

    // ======================== GLOBAL CHORD TRACK (pp. 150-163) ========================

    fun addChordAtPlayhead(playheadBeat: Double) {
        val snap = uiState.value.activeSnapshot ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val snappedStart = (kotlin.math.floor(playheadBeat / barLen) * barLen).coerceAtLeast(0.0)
        val nextExisting = snap.chords.filter { it.startBeat > snappedStart }.minByOrNull { it.startBeat }
        val len = nextExisting?.let { minOf(barLen, it.startBeat - snappedStart) } ?: barLen
        scope.launch {
            saveUndoSnapshot()
            val id = repository.addChord(
                ChordItemEntity(
                    projectId = snap.project.id,
                    startBeat = snappedStart,
                    lengthBeats = len.coerceAtLeast(1.0),
                    rootPitch = snap.project.keyRoot,
                    quality = if (snap.project.keyIsMinor) "Min" else "Maj"
                )
            )
            uiState.update {
                it.copy(
                    showGlobalTracks = true,
                    selectedChordIds = setOf(id),
                    editingChordId = id,
                    inspectorLevel = InspectorLevel.CHORD
                )
            }
            previewChordByEntity(
                ChordItemEntity(projectId = snap.project.id, startBeat = snappedStart, rootPitch = snap.project.keyRoot, quality = if (snap.project.keyIsMinor) "Min" else "Maj")
            )
        }
    }

    fun updateChord(chord: ChordItemEntity) {
        scope.launch {
            repository.updateChord(chord)
            regenerateSessionPlayerRegionsFollowingChords()
        }
    }

    fun deleteSelectedChords() {
        val ids = uiState.value.selectedChordIds
        if (ids.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            ids.forEach { repository.deleteChord(it) }
            uiState.update { it.copy(selectedChordIds = emptySet(), editingChordId = null) }
            regenerateSessionPlayerRegionsFollowingChords()
        }
    }

    fun previewChordByEntity(chord: ChordItemEntity) {
        val track = uiState.value.selectedTrack?.track ?: uiState.value.activeSnapshot?.tracks?.firstOrNull()?.track ?: return
        val notes = ChordAnalyzer.chordToMidiVoicing(chord, 54)
        scope.launch {
            notes.forEach { audioEngine.auditionNoteOn(track.id, it, 92) }
            delay(520)
            notes.forEach { audioEngine.auditionNoteOff(track.id, it) }
        }
    }

    fun applyChordProgression(preset: ChordProgressionPreset, startBeat: Double = 0.0) {
        val snap = uiState.value.activeSnapshot ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val chords = ChordAnalyzer.buildProgression(
            projectId = snap.project.id,
            preset = preset,
            startBeat = startBeat,
            barLengthBeats = barLen,
            keyRoot = snap.project.keyRoot,
            keyIsMinor = snap.project.keyIsMinor
        )
        scope.launch {
            saveUndoSnapshot()
            repository.replaceProjectChords(snap.project.id, chords)
            uiState.update { it.copy(showGlobalTracks = true) }
            regenerateSessionPlayerRegionsFollowingChords()
            showToast("Прогрессия ${preset.label} добавлена на Chord Track")
        }
    }

    fun groupSelectedChords() {
        val snap = uiState.value.activeSnapshot ?: return
        val ids = uiState.value.selectedChordIds
        if (ids.size < 2) return
        val gid = System.currentTimeMillis()
        val updated = snap.chords.filter { it.id in ids }.map { it.copy(groupId = gid) }
        scope.launch {
            saveUndoSnapshot()
            repository.updateChords(updated)
            showToast("Аккорды объединены в группу (${updated.size})")
        }
    }

    fun ungroupSelectedChords() {
        val snap = uiState.value.activeSnapshot ?: return
        val ids = uiState.value.selectedChordIds
        val targetGroupIds = snap.chords.filter { it.id in ids }.mapNotNull { it.groupId }.toSet()
        val updated = snap.chords.filter { it.id in ids || (it.groupId != null && it.groupId in targetGroupIds) }
            .map { it.copy(groupId = null) }
        if (updated.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateChords(updated)
            showToast("Группа аккордов расформирована")
        }
    }

    fun scaleChordRhythm(factor: Double) {
        val snap = uiState.value.activeSnapshot ?: return
        val selected = snap.chords.filter { it.id in uiState.value.selectedChordIds }.ifEmpty { snap.chords }.sortedBy { it.startBeat }
        if (selected.isEmpty()) return
        val origin = selected.first().startBeat
        var cursor = origin
        val updated = selected.map { c ->
            val newLen = (c.lengthBeats * factor).coerceIn(0.5, 32.0)
            c.copy(startBeat = cursor, lengthBeats = newLen).also { cursor += newLen }
        }
        scope.launch {
            saveUndoSnapshot()
            repository.updateChords(updated)
            regenerateSessionPlayerRegionsFollowingChords()
            showToast(if (factor > 1.0) "Ритм аккордов замедлен (×2)" else "Ритм аккордов ускорен (÷2)")
        }
    }

    fun analyzeKeySignatureFromChords() {
        val snap = uiState.value.activeSnapshot ?: return
        val target = snap.chords.filter { it.id in uiState.value.selectedChordIds }.ifEmpty { snap.chords }
        if (target.isEmpty()) {
            showToast("Нет аккордов для анализа тональности")
            return
        }
        val (root, isMinor) = ChordAnalyzer.analyzeKeySignature(target)
        scope.launch {
            repository.updateProject(snap.project.copy(keyRoot = root, keyIsMinor = isMinor))
            val label = "${com.example.data.MUSICAL_KEY_ROOTS[root]} ${if (isMinor) "min" else "maj"}"
            showToast("Определена тональность: $label")
        }
    }

    /**
     * Chord ID: Analyze MIDI notes in selected region(s) and apply detected chords to Region & Chord Track (Guide p. 163).
     */
    fun analyzeRegionChordsAndApply(applyToGlobalTrack: Boolean) {
        val snap = uiState.value.activeSnapshot ?: return
        val clips = uiState.value.selectedClips
        if (clips.isEmpty()) return
        val beatsPerBar = snap.project.timeSigNumerator.coerceIn(2, 12)
        scope.launch {
            saveUndoSnapshot()
            val allDetected = mutableListOf<ChordItemEntity>()
            for (cw in clips) {
                val detected = ChordAnalyzer.analyzeChordsFromMidiNotes(
                    projectId = snap.project.id,
                    regionStartBeat = cw.clip.startBeat,
                    regionLengthBeats = cw.clip.lengthBeats,
                    notes = cw.notes,
                    beatsPerBar = beatsPerBar
                )
                if (detected.isNotEmpty()) {
                    allDetected.addAll(detected)
                    repository.updateClip(
                        cw.clip.copy(regionChordsJson = ChordAnalyzer.serializeRegionChords(detected))
                    )
                }
            }
            if (allDetected.isEmpty()) {
                showToast("Chord ID: в регионе недостаточно нот для распознавания аккордов")
                return@launch
            }
            if (applyToGlobalTrack) {
                repository.addChords(allDetected)
                uiState.update { it.copy(showGlobalTracks = true) }
            }
            showToast("Chord ID: распознано аккордов — ${allDetected.size}")
        }
    }

    fun applyGlobalChordsToRegion(clipId: Long) {
        val snap = uiState.value.activeSnapshot ?: return
        val cw = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId } ?: return
        val matching = snap.chords.filter {
            it.startBeat < cw.clip.startBeat + cw.clip.lengthBeats && (it.startBeat + it.lengthBeats) > cw.clip.startBeat
        }
        scope.launch {
            repository.updateClip(
                cw.clip.copy(
                    regionChordsJson = ChordAnalyzer.serializeRegionChords(matching),
                    pitchSource = com.example.data.PitchSourceMode.REGION_CHORDS.name
                )
            )
            regenerateSessionPlayerRegionsFollowingChords()
            showToast("Аккорды с Chord Track применены к региону")
        }
    }

    suspend fun regenerateSessionPlayerRegionsFollowingChords() {
        val snap = uiState.value.activeSnapshot ?: return
        val latestChords = repository.getProjectSnapshotOnce(snap.project.id)?.chords ?: snap.chords
        for (tw in snap.tracks) {
            for (cw in tw.clips) {
                val chordsToUse = if (cw.clip.pitchSourceEnum == com.example.data.PitchSourceMode.REGION_CHORDS && cw.clip.regionChordsJson.isNotBlank()) {
                    ChordAnalyzer.parseRegionChords(cw.clip.regionChordsJson, snap.project.id)
                } else {
                    latestChords
                }
                if (cw.clip.regionTypeEnum == DefaultRegionType.SESSION_PLAYER) {
                    val fallbackType = when {
                        tw.track.isDrumTrack -> com.example.data.SessionPlayerType.DRUMS
                        tw.track.iconKey == com.example.data.TrackIconType.BASS.key -> com.example.data.SessionPlayerType.BASS
                        else -> com.example.data.SessionPlayerType.KEYBOARD
                    }
                    val cfg = com.example.audio.SessionPlayerConfig.fromJson(cw.clip.sessionPlayerJson, fallbackType)
                    val newNotes = com.example.audio.SessionPlayerEngine.generateNotes(
                        clipId = cw.clip.id,
                        config = cfg,
                        regionStartBeat = cw.clip.startBeat,
                        lengthBeats = cw.clip.lengthBeats,
                        projectKeyRoot = snap.project.keyRoot,
                        projectIsMinor = snap.project.keyIsMinor,
                        chords = chordsToUse
                    )
                    repository.replaceClipNotes(cw.clip.id, newNotes)
                } else if (cw.clip.regionTypeEnum == DefaultRegionType.PATTERN && cw.clip.patternJson.isNotBlank()) {
                    val pat = com.example.audio.StepPatternConfig.fromJson(cw.clip.patternJson, tw.track.isDrumTrack, snap.project.keyRoot)
                    if (pat.pitchSourceEnum == com.example.data.PitchSourceMode.CHORD_TRACK || pat.pitchSourceEnum == com.example.data.PitchSourceMode.REGION_CHORDS) {
                        val newNotes = com.example.audio.StepSequencerEngine.compilePatternToNotes(
                            pattern = pat,
                            clipId = cw.clip.id,
                            clipStartBeat = cw.clip.startBeat,
                            clipLengthBeats = cw.clip.lengthBeats,
                            chords = chordsToUse,
                            projectKeyRoot = snap.project.keyRoot,
                            projectKeyIsMinor = snap.project.keyIsMinor
                        )
                        repository.replaceClipNotes(cw.clip.id, newNotes)
                    }
                }
            }
        }
    }

    // ======================== LIVE LOOPS GRID (pp. 180-200) ========================

    fun triggerOrQueueCell(cell: LiveLoopCellEntity) {
        val state = uiState.value
        when (state.liveLoopsMode) {
            LiveLoopsMode.EDIT -> {
                uiState.update {
                    it.copy(
                        selectedLiveCellIds = setOf(cell.id),
                        selectedTrackId = cell.trackId,
                        inspectorLevel = InspectorLevel.CELL
                    )
                }
                return
            }
            LiveLoopsMode.QUEUE -> {
                uiState.update { s ->
                    val nextQ = s.queuedLiveCellsByTrack.toMutableMap()
                    if (nextQ[cell.trackId] == cell.id) nextQ.remove(cell.trackId) else nextQ[cell.trackId] = cell.id
                    s.copy(queuedLiveCellsByTrack = nextQ)
                }
                return
            }
            LiveLoopsMode.RECORD -> {
                toggleCellRecording(cell)
                return
            }
            LiveLoopsMode.TRIGGER -> {
                val activeOnTrack = state.activeLiveCellsByTrack[cell.trackId]?.first
                if (activeOnTrack == cell.id && cell.triggerModeEnum != com.example.data.CellTriggerMode.RETRIGGER) {
                    // Stop this cell
                    stopLiveCellOnTrack(cell.trackId)
                } else {
                    startLiveCell(cell)
                }
            }
        }
    }

    fun startLiveCell(cell: LiveLoopCellEntity) {
        val nowBeat = audioEngine.playheadBeat.value
        val qBeats = resolveQuantizeBeats(cell.qStartEnum)
        val origin = if (qBeats > 0.0 && !uiState.value.liveLoopsSmartPickup) {
            ceil(nowBeat / qBeats) * qBeats
        } else {
            nowBeat
        }
        uiState.update { s ->
            val nextActive = s.activeLiveCellsByTrack.toMutableMap()
            nextActive[cell.trackId] = cell.id to origin
            val nextQueued = s.queuedLiveCellsByTrack.toMutableMap().apply { remove(cell.trackId) }
            s.copy(
                activeLiveCellsByTrack = nextActive,
                queuedLiveCellsByTrack = nextQueued,
                tracksUsingLiveLoops = s.tracksUsingLiveLoops + cell.trackId
            )
        }
        pushGraphUpdate()
        if (!audioEngine.isPlaying.value) audioEngine.play()
    }

    fun stopLiveCellOnTrack(trackId: Long) {
        uiState.update { s ->
            val nextActive = s.activeLiveCellsByTrack.toMutableMap().apply { remove(trackId) }
            s.copy(activeLiveCellsByTrack = nextActive)
        }
        pushGraphUpdate()
    }

    fun triggerScene(sceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val state = uiState.value
        if (state.liveLoopsMode == LiveLoopsMode.EDIT) {
            uiState.update { it.copy(selectedLiveSceneIndex = sceneIndex) }
            return
        }
        val sceneCells = snap.liveLoopCells.filter { it.sceneIndex == sceneIndex }
        if (state.liveLoopsMode == LiveLoopsMode.QUEUE) {
            uiState.update { s ->
                val nextQ = s.queuedLiveCellsByTrack.toMutableMap()
                sceneCells.forEach { nextQ[it.trackId] = it.id }
                s.copy(queuedLiveCellsByTrack = nextQ)
            }
            return
        }
        if (sceneCells.isEmpty()) {
            stopAllLiveCells()
            return
        }
        val nowBeat = audioEngine.playheadBeat.value
        val nextActive = state.activeLiveCellsByTrack.toMutableMap()
        val nextUsing = state.tracksUsingLiveLoops.toMutableSet()
        // Stop tracks that have no cell in this scene, start cells in this scene
        snap.tracks.forEach { tw ->
            val match = sceneCells.firstOrNull { it.trackId == tw.track.id }
            if (match != null) {
                nextActive[tw.track.id] = match.id to nowBeat
                nextUsing.add(tw.track.id)
            } else {
                nextActive.remove(tw.track.id)
            }
        }
        uiState.update {
            it.copy(
                activeLiveCellsByTrack = nextActive,
                queuedLiveCellsByTrack = emptyMap(),
                tracksUsingLiveLoops = nextUsing
            )
        }
        pushGraphUpdate()
        if (!audioEngine.isPlaying.value) audioEngine.play()
    }

    fun triggerAllQueuedCells() {
        val snap = uiState.value.activeSnapshot ?: return
        val queued = uiState.value.queuedLiveCellsByTrack
        if (queued.isEmpty()) return
        val nowBeat = audioEngine.playheadBeat.value
        val nextActive = uiState.value.activeLiveCellsByTrack.toMutableMap()
        val nextUsing = uiState.value.tracksUsingLiveLoops.toMutableSet()
        queued.forEach { (trackId, cellId) ->
            if (snap.liveLoopCells.any { it.id == cellId }) {
                nextActive[trackId] = cellId to nowBeat
                nextUsing.add(trackId)
            }
        }
        uiState.update {
            it.copy(
                activeLiveCellsByTrack = nextActive,
                queuedLiveCellsByTrack = emptyMap(),
                tracksUsingLiveLoops = nextUsing
            )
        }
        pushGraphUpdate()
        if (!audioEngine.isPlaying.value) audioEngine.play()
    }

    fun stopAllLiveCells() {
        uiState.update { it.copy(activeLiveCellsByTrack = emptyMap()) }
        pushGraphUpdate()
    }

    fun toggleTrackLiveLoopsActivation(trackId: Long) {
        uiState.update { s ->
            val currentlyLive = trackId in s.tracksUsingLiveLoops
            val nextUsing = if (currentlyLive) s.tracksUsingLiveLoops - trackId else s.tracksUsingLiveLoops + trackId
            val nextActive = if (currentlyLive) s.activeLiveCellsByTrack - trackId else s.activeLiveCellsByTrack
            s.copy(tracksUsingLiveLoops = nextUsing, activeLiveCellsByTrack = nextActive)
        }
        pushGraphUpdate()
    }

    fun toggleAllTracksActivationToRegions() {
        val snap = uiState.value.activeSnapshot ?: return
        val anyLive = uiState.value.tracksUsingLiveLoops.isNotEmpty()
        uiState.update { s ->
            if (anyLive) {
                s.copy(tracksUsingLiveLoops = emptySet(), activeLiveCellsByTrack = emptyMap())
            } else {
                s.copy(tracksUsingLiveLoops = snap.tracks.map { it.track.id }.toSet())
            }
        }
        pushGraphUpdate()
    }

    private fun toggleCellRecording(cell: LiveLoopCellEntity) {
        val currentRec = uiState.value.recordingLiveCellId
        if (currentRec == cell.id) {
            uiState.update { it.copy(recordingLiveCellId = null) }
            startLiveCell(cell)
            showToast("Запись ячейки «${cell.name}» завершена — воспроизведение")
        } else {
            uiState.update {
                it.copy(
                    recordingLiveCellId = cell.id,
                    selectedTrackId = cell.trackId,
                    selectedLiveCellIds = setOf(cell.id)
                )
            }
            if (!audioEngine.isPlaying.value) audioEngine.play()
            showToast("Запись в ячейку «${cell.name}» — играйте на поверхности или MIDI")
        }
    }

    fun recordLiveNoteIntoCell(pitch: Int, velocity: Int) {
        val cellId = uiState.value.recordingLiveCellId ?: return
        val snap = uiState.value.activeSnapshot ?: return
        val cell = snap.liveLoopCells.firstOrNull { it.id == cellId } ?: return
        val len = cell.cellLengthBeats.coerceAtLeast(1.0)
        val localBeat = (audioEngine.playheadBeat.value % len)
        val existing = AudioGraphSnapshot.parseNotesSpec(cell.notesSpec).map {
            MidiNoteEntity(clipId = 0L, pitch = it.pitch, startBeat = it.startBeat, durationBeats = it.durationBeats, velocity = it.velocity)
        }.toMutableList()
        existing.add(MidiNoteEntity(clipId = 0L, pitch = pitch, startBeat = localBeat, durationBeats = 0.5, velocity = velocity))
        val newSpec = AudioGraphSnapshot.serializeNotesSpec(existing)
        scope.launch {
            repository.updateLiveLoopCell(cell.copy(notesSpec = newSpec))
        }
    }

    fun createEmptyCell(trackId: Long, sceneIndex: Int, regionType: DefaultRegionType) {
        val snap = uiState.value.activeSnapshot ?: return
        val defaults = uiState.value.cellDefaults
        val track = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val notesSpec = if (regionType == DefaultRegionType.SESSION_PLAYER) {
            val generated = ChordAnalyzer.generateSessionPlayerNotes(
                clipId = 0L,
                clipStartBeat = 0.0,
                clipLengthBeats = defaults.cellLengthBeats,
                chords = snap.chords,
                isBassInstrument = track.iconKey == com.example.data.TrackIconType.BASS.key,
                isDrumInstrument = track.isDrumTrack
            )
            AudioGraphSnapshot.serializeNotesSpec(generated)
        } else ""
        scope.launch {
            saveUndoSnapshot()
            val id = repository.addLiveLoopCell(
                LiveLoopCellEntity(
                    projectId = snap.project.id,
                    trackId = trackId,
                    sceneIndex = sceneIndex,
                    name = "${track.name} ${sceneIndex + 1}",
                    regionType = regionType.name,
                    cellLengthBeats = defaults.cellLengthBeats,
                    loopLengthBeats = defaults.cellLengthBeats,
                    recordMode = defaults.recordMode,
                    recLengthMode = defaults.recLengthMode,
                    atRecEndMode = defaults.atRecEndMode,
                    triggerMode = defaults.triggerMode,
                    quantizeStart = defaults.quantizeStart,
                    notesSpec = notesSpec
                )
            )
            uiState.update { it.copy(selectedLiveCellIds = setOf(id), inspectorLevel = InspectorLevel.CELL) }
        }
    }

    fun addBrowserLoopToLiveLoops(loop: BrowserLoopItem, targetTrackId: Long? = null, sceneIndex: Int? = null) {
        val snap = uiState.value.activeSnapshot ?: return
        val trackId = targetTrackId ?: uiState.value.selectedTrack?.track?.id ?: snap.tracks.firstOrNull()?.track?.id ?: return
        val usedScenes = snap.liveLoopCells.filter { it.trackId == trackId }.map { it.sceneIndex }.toSet()
        val targetScene = sceneIndex ?: (0..15).firstOrNull { it !in usedScenes } ?: 0
        val notesSpec = loop.notes.joinToString(";") { (p, s, d, v) -> "$p:$s:$d:$v" }
        scope.launch {
            saveUndoSnapshot()
            val id = repository.addLiveLoopCell(
                LiveLoopCellEntity(
                    projectId = snap.project.id,
                    trackId = trackId,
                    sceneIndex = targetScene,
                    name = loop.name,
                    regionType = DefaultRegionType.MIDI.name,
                    cellLengthBeats = loop.lengthBeats,
                    loopLengthBeats = loop.lengthBeats,
                    notesSpec = notesSpec
                )
            )
            uiState.update { it.copy(selectedLiveCellIds = setOf(id)) }
            showToast("Луп «${loop.name}» добавлен в ячейку сцены ${targetScene + 1}")
        }
    }

    fun copySelectedRegionsToLiveLoopsScene() {
        val snap = uiState.value.activeSnapshot ?: return
        val clips = uiState.value.selectedClips
        if (clips.isEmpty()) {
            showToast("Выберите регионы для копирования в Live Loops")
            return
        }
        val nextScene = ((snap.liveLoopCells.maxOfOrNull { it.sceneIndex } ?: -1) + 1).coerceAtMost(15)
        scope.launch {
            saveUndoSnapshot()
            for (cw in clips) {
                repository.addLiveLoopCell(
                    LiveLoopCellEntity(
                        projectId = snap.project.id,
                        trackId = cw.clip.trackId,
                        sceneIndex = nextScene,
                        name = cw.clip.name,
                        regionType = cw.clip.regionType,
                        colorIndex = cw.clip.colorIndex,
                        cellLengthBeats = cw.clip.lengthBeats,
                        loopLengthBeats = cw.clip.lengthBeats,
                        audioFilePath = cw.clip.audioFilePath,
                        notesSpec = AudioGraphSnapshot.serializeNotesSpec(cw.notes)
                    )
                )
            }
            showToast("Регионы скопированы в сцену ${nextScene + 1} Live Loops")
        }
    }

    fun copyCycleSectionToLiveLoopsScene() {
        val snap = uiState.value.activeSnapshot ?: return
        val cStart = snap.project.loopStartBeat
        val cEnd = snap.project.loopEndBeat
        val cLen = (cEnd - cStart).coerceAtLeast(1.0)
        val nextScene = ((snap.liveLoopCells.maxOfOrNull { it.sceneIndex } ?: -1) + 1).coerceAtMost(15)
        scope.launch {
            saveUndoSnapshot()
            var created = 0
            for (tw in snap.tracks) {
                val overlapping = tw.clips.filter { it.clip.startBeat < cEnd && it.clip.effectiveEndBeat > cStart }
                if (overlapping.isEmpty()) continue
                val notes = overlapping.flatMap { cw ->
                    cw.notes.mapNotNull { n ->
                        val g = cw.clip.startBeat + n.startBeat
                        if (g >= cStart && g < cEnd) n.copy(startBeat = g - cStart) else null
                    }
                }
                val first = overlapping.first().clip
                repository.addLiveLoopCell(
                    LiveLoopCellEntity(
                        projectId = snap.project.id,
                        trackId = tw.track.id,
                        sceneIndex = nextScene,
                        name = first.name,
                        regionType = first.regionType,
                        cellLengthBeats = cLen,
                        loopLengthBeats = cLen,
                        audioFilePath = first.audioFilePath,
                        notesSpec = AudioGraphSnapshot.serializeNotesSpec(notes)
                    )
                )
                created++
            }
            if (created > 0) showToast("Секция цикла ($created дор.) добавлена в сцену ${nextScene + 1}")
            else showToast("В зоне цикла нет регионов")
        }
    }

    fun copySceneToTracksAtPlayhead(sceneIndex: Int, insertAndShift: Boolean) {
        val snap = uiState.value.activeSnapshot ?: return
        val cells = snap.liveLoopCells.filter { it.sceneIndex == sceneIndex }
        if (cells.isEmpty()) return
        val playhead = audioEngine.playheadBeat.value
        val sceneLen = cells.maxOf { it.cellLengthBeats }.coerceAtLeast(1.0)
        scope.launch {
            saveUndoSnapshot()
            if (insertAndShift) {
                val toShift = snap.tracks.flatMap { it.clips }.map { it.clip }.filter { it.startBeat >= playhead }
                if (toShift.isNotEmpty()) {
                    repository.updateClips(toShift.map { it.copy(startBeat = it.startBeat + sceneLen) })
                }
            }
            for (cell in cells) {
                val clipId = repository.addClip(
                    MidiClipEntity(
                        trackId = cell.trackId,
                        name = cell.name,
                        startBeat = playhead,
                        lengthBeats = cell.cellLengthBeats,
                        regionType = cell.regionType,
                        colorIndex = cell.colorIndex,
                        audioFilePath = cell.audioFilePath,
                        gainDb = cell.gainDb,
                        transpose = cell.transpose
                    )
                )
                val notes = AudioGraphSnapshot.parseNotesSpec(cell.notesSpec).map {
                    MidiNoteEntity(clipId = clipId, pitch = it.pitch, startBeat = it.startBeat, durationBeats = it.durationBeats, velocity = it.velocity)
                }
                if (notes.isNotEmpty()) repository.replaceClipNotes(clipId, notes)
            }
            showToast(if (insertAndShift) "Сцена ${sceneIndex + 1} вставлена со сдвигом" else "Сцена ${sceneIndex + 1} скопирована на playhead")
        }
    }

    fun convertCellToMidi(cell: LiveLoopCellEntity) {
        scope.launch {
            repository.updateLiveLoopCell(cell.copy(regionType = DefaultRegionType.MIDI.name))
            showToast("Ячейка «${cell.name}» конвертирована в MIDI")
        }
    }

    fun deleteLiveCell(cellId: Long) {
        scope.launch {
            saveUndoSnapshot()
            repository.deleteLiveLoopCell(cellId)
            uiState.update {
                it.copy(
                    selectedLiveCellIds = it.selectedLiveCellIds - cellId,
                    activeLiveCellsByTrack = it.activeLiveCellsByTrack.filterValues { v -> v.first != cellId }
                )
            }
            pushGraphUpdate()
        }
    }

    fun updateLiveCell(cell: LiveLoopCellEntity) {
        scope.launch {
            repository.updateLiveLoopCell(cell)
            pushGraphUpdate()
        }
    }

    private fun resolveQuantizeBeats(cellQ: CellQuantizeStart): Double {
        val effective = if (cellQ == CellQuantizeStart.GLOBAL) uiState.value.liveLoopsQuantizeStart else cellQ
        return if (effective.beats > 0.0) effective.beats else 0.0
    }
}
