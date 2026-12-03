package com.example.viewmodel

import com.example.audio.AudioClipStore
import com.example.audio.AudioEngine
import com.example.audio.AudioGraphSnapshot
import com.example.audio.ChordAnalyzer
import com.example.audio.NormalizeMode
import com.example.audio.SessionPlayerConfig
import com.example.audio.SessionPlayerEngine
import com.example.audio.StepCellData
import com.example.audio.StepPatternConfig
import com.example.audio.StepRowConfig
import com.example.audio.StepSequencerEngine
import com.example.data.CellQuantizeStart
import com.example.data.CellTriggerMode
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.LiveLoopCellEntity
import com.example.data.LiveLoopSceneEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.PitchSourceMode
import com.example.data.SessionPlayerStyle
import com.example.data.SessionPlayerType
import com.example.data.StepEditMode
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginParamsJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

enum class NoteOverlapMode { KEEP, DELETE, SHORTEN }

enum class CellConditionalSelect {
    ALL, ALL_FOLLOWING, ALL_FOLLOWING_SAME_TRACK, ALL_SAME_TRACK, ALL_SAME_SCENE, SAME_COLORED, INVERT
}

enum class NoteConditionalSelect {
    ALL, INVERT, ALL_FOLLOWING, SAME_SUBPOSITION, SAME_PITCH, OVERLAPPED, MUTED
}

/**
 * Modular controller implementing Logic Pro Guide pp. 201-300:
 * - Live Loops Cell & Scene Editing + Bounce Cells in Place (pp. 201-210)
 * - Piano Roll Note Editing, Force Legato, Remove Overlaps, Scale Quantize & Note Inspector (pp. 233-249)
 * - Session Player Editor, Presets, Locking, Preview & Conversions (pp. 253-282)
 * - Step Sequencer Editor, Learn Mode, Page Copy/Paste, Randomize & Conversions (pp. 283-300)
 */
class EditorAndSessionController(
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val clipStore: AudioClipStore,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val showToast: (String) -> Unit,
    private val pushGraphUpdate: () -> Unit,
    private val saveUndoSnapshot: () -> Unit
) {
    // ======================== LIVE LOOPS CELLS & SCENES (pp. 201-210) ========================

    fun toggleCellSelection(cellId: Long, additive: Boolean) {
        val snap = uiState.value.activeSnapshot ?: return
        val cell = snap.liveLoopCells.firstOrNull { it.id == cellId } ?: return
        uiState.update { s ->
            val next = if (additive || s.liveLoopsMultiSelectMode) {
                if (cellId in s.selectedLiveCellIds) s.selectedLiveCellIds - cellId else s.selectedLiveCellIds + cellId
            } else {
                setOf(cellId)
            }
            s.copy(
                selectedLiveCellIds = next,
                selectedTrackId = cell.trackId,
                inspectorLevel = InspectorLevel.CELL
            )
        }
    }

    fun selectCellsConditionally(mode: CellConditionalSelect) {
        val snap = uiState.value.activeSnapshot ?: return
        val all = snap.liveLoopCells
        if (all.isEmpty()) return
        val selected = uiState.value.selectedLiveCellIds
        val anchor = all.firstOrNull { it.id in selected } ?: all.first()
        val nextIds = when (mode) {
            CellConditionalSelect.ALL -> all.map { it.id }.toSet()
            CellConditionalSelect.ALL_FOLLOWING -> all.filter { it.sceneIndex >= anchor.sceneIndex }.map { it.id }.toSet()
            CellConditionalSelect.ALL_FOLLOWING_SAME_TRACK -> all.filter { it.trackId == anchor.trackId && it.sceneIndex >= anchor.sceneIndex }.map { it.id }.toSet()
            CellConditionalSelect.ALL_SAME_TRACK -> all.filter { it.trackId == anchor.trackId }.map { it.id }.toSet()
            CellConditionalSelect.ALL_SAME_SCENE -> all.filter { it.sceneIndex == anchor.sceneIndex }.map { it.id }.toSet()
            CellConditionalSelect.SAME_COLORED -> {
                val targetColor = anchor.colorIndex ?: snap.tracks.firstOrNull { it.track.id == anchor.trackId }?.track?.colorIndex
                all.filter { c ->
                    val cc = c.colorIndex ?: snap.tracks.firstOrNull { it.track.id == c.trackId }?.track?.colorIndex
                    cc == targetColor
                }.map { it.id }.toSet()
            }
            CellConditionalSelect.INVERT -> all.map { it.id }.toSet() - selected
        }
        uiState.update { it.copy(selectedLiveCellIds = nextIds, inspectorLevel = InspectorLevel.CELL) }
    }

    fun copySelectedCells(cut: Boolean = false) {
        val snap = uiState.value.activeSnapshot ?: return
        val cells = snap.liveLoopCells.filter { it.id in uiState.value.selectedLiveCellIds }
        if (cells.isEmpty()) return
        uiState.update { it.copy(liveCellMultiClipboard = cells, liveCellClipboard = cells.first()) }
        if (cut) {
            scope.launch {
                saveUndoSnapshot()
                cells.forEach { repository.deleteLiveLoopCell(it.id) }
                uiState.update { it.copy(selectedLiveCellIds = emptySet()) }
                pushGraphUpdate()
            }
            showToast("Вырезано ячеек: ${cells.size}")
        } else {
            showToast("Скопировано ячеек: ${cells.size}")
        }
    }

    fun pasteCellsAt(targetTrackId: Long, targetSceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val clipboard = uiState.value.liveCellMultiClipboard.ifEmpty {
            listOfNotNull(uiState.value.liveCellClipboard)
        }
        if (clipboard.isEmpty()) return
        val minScene = clipboard.minOf { it.sceneIndex }
        scope.launch {
            saveUndoSnapshot()
            val createdIds = mutableSetOf<Long>()
            for (c in clipboard) {
                val destScene = (targetSceneIndex + (c.sceneIndex - minScene)).coerceIn(0, 31)
                val destTrack = if (clipboard.size == 1) targetTrackId else c.trackId
                val existing = snap.liveLoopCells.firstOrNull { it.trackId == destTrack && it.sceneIndex == destScene }
                if (existing != null) repository.deleteLiveLoopCell(existing.id)
                val newId = repository.addLiveLoopCell(
                    c.copy(id = 0, trackId = destTrack, sceneIndex = destScene)
                )
                createdIds.add(newId)
            }
            uiState.update { it.copy(selectedLiveCellIds = createdIds) }
            pushGraphUpdate()
            showToast("Вставлено ячеек: ${createdIds.size}")
        }
    }

    fun moveCellTo(cellId: Long, targetTrackId: Long, targetSceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val cell = snap.liveLoopCells.firstOrNull { it.id == cellId } ?: return
        scope.launch {
            saveUndoSnapshot()
            val occupant = snap.liveLoopCells.firstOrNull { it.trackId == targetTrackId && it.sceneIndex == targetSceneIndex && it.id != cellId }
            if (occupant != null) {
                // Swap cells
                repository.updateLiveLoopCells(
                    listOf(
                        cell.copy(trackId = targetTrackId, sceneIndex = targetSceneIndex),
                        occupant.copy(trackId = cell.trackId, sceneIndex = cell.sceneIndex)
                    )
                )
            } else {
                repository.updateLiveLoopCell(cell.copy(trackId = targetTrackId, sceneIndex = targetSceneIndex))
            }
            pushGraphUpdate()
        }
    }

    fun muteSelectedCells() {
        val snap = uiState.value.activeSnapshot ?: return
        val cells = snap.liveLoopCells.filter { it.id in uiState.value.selectedLiveCellIds }
        if (cells.isEmpty()) return
        val targetMute = cells.any { !it.isMuted }
        scope.launch {
            repository.updateLiveLoopCells(cells.map { it.copy(isMuted = targetMute) })
            pushGraphUpdate()
        }
    }

    fun normalizeSelectedAudioCells(useLoudness: Boolean = false, targetDb: Float = -1.0f) {
        val snap = uiState.value.activeSnapshot ?: return
        val cells = snap.liveLoopCells.filter { it.id in uiState.value.selectedLiveCellIds && !it.audioFilePath.isNullOrBlank() }
        if (cells.isEmpty()) {
            showToast("Выберите аудио-ячейки для нормализации")
            return
        }
        scope.launch {
            val updated = cells.mapNotNull { c ->
                val path = c.audioFilePath ?: return@mapNotNull null
                val gain = clipStore.computeNormalizationGainDb(path, useLoudness, targetDb)
                c.copy(gainDb = (c.gainDb + gain).coerceIn(-30f, 30f))
            }
            if (updated.isNotEmpty()) {
                repository.updateLiveLoopCells(updated)
                pushGraphUpdate()
                showToast("Нормализовано ячеек: ${updated.size}")
            }
        }
    }

    fun openCellInEditor(cellId: Long) {
        val snap = uiState.value.activeSnapshot ?: return
        val cell = snap.liveLoopCells.firstOrNull { it.id == cellId } ?: return
        uiState.update {
            it.copy(
                editingCellInEditorId = cell.id,
                selectedLiveCellIds = setOf(cell.id),
                selectedTrackId = cell.trackId,
                inspectorLevel = InspectorLevel.CELL,
                bottomDrawer = BottomDrawerMode.PIANO_ROLL,
                isBottomDrawerExpanded = true
            )
        }
    }

    fun bounceSelectedCellsInPlace(
        destinationNewTrack: Boolean,
        sourceAction: String, // MUTE, DELETE, LEAVE
        includeFx: Boolean,
        secondLoopPass: Boolean,
        includeAudioTail: Boolean,
        normalize: Boolean
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val cells = snap.liveLoopCells.filter { it.id in uiState.value.selectedLiveCellIds }
        if (cells.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            val firstTrack = snap.tracks.firstOrNull { it.track.id == cells.first().trackId }?.track ?: return@launch
            val destTrackId = if (destinationNewTrack) {
                repository.addTrack(
                    TrackEntity(
                        projectId = snap.project.id,
                        name = "${firstTrack.name} (Bounce)",
                        orderIndex = snap.tracks.size,
                        instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                        colorIndex = (firstTrack.colorIndex + 1) % 6,
                        defaultRegionType = DefaultRegionType.AUDIO.name,
                        iconKey = TrackIconType.MIC.key
                    )
                )
            } else {
                firstTrack.id
            }
            for (cell in cells) {
                val trackSpec = AudioGraphSnapshot.fromProjectSnapshot(snap).tracks.firstOrNull { it.trackId == cell.trackId } ?: continue
                val notes = AudioGraphSnapshot.parseNotesSpec(cell.notesSpec)
                val synthClip = MidiClipEntity(
                    id = cell.id,
                    trackId = cell.trackId,
                    name = cell.name,
                    startBeat = 0.0,
                    lengthBeats = cell.cellLengthBeats * (if (secondLoopPass) 2.0 else 1.0) + (if (includeAudioTail) 2.0 else 0.0),
                    regionType = cell.regionType,
                    audioFilePath = cell.audioFilePath,
                    gainDb = cell.gainDb,
                    transpose = cell.transpose
                )
                val clipTrackSpec = trackSpec.copy(
                    notes = notes.map { com.example.audio.ScheduledNoteEvent(it.pitch, it.startBeat, it.startBeat + it.durationBeats, it.velocity / 127f) },
                    effects = if (includeFx) trackSpec.effects else emptyList()
                )
                val bouncedPath = clipStore.bounceTrackRangeToWav(
                    baseName = "cell_bounce_${cell.name}",
                    trackSpec = clipTrackSpec,
                    bpm = snap.project.bpm,
                    startBeat = 0.0,
                    lengthBeats = synthClip.lengthBeats,
                    includeEffects = includeFx,
                    includeTail = includeAudioTail,
                    normalizeMode = if (normalize) NormalizeMode.ON else NormalizeMode.OFF
                )
                if (bouncedPath.isNotBlank()) {
                    val destScene = if (destinationNewTrack) cell.sceneIndex else (cell.sceneIndex + 1).coerceAtMost(31)
                    repository.addLiveLoopCell(
                        LiveLoopCellEntity(
                            projectId = snap.project.id,
                            trackId = destTrackId,
                            sceneIndex = destScene,
                            name = "${cell.name} (Audio)",
                            regionType = DefaultRegionType.AUDIO.name,
                            colorIndex = cell.colorIndex,
                            cellLengthBeats = cell.cellLengthBeats,
                            loopLengthBeats = cell.loopLengthBeats,
                            audioFilePath = bouncedPath
                        )
                    )
                    when (sourceAction) {
                        "MUTE" -> repository.updateLiveLoopCell(cell.copy(isMuted = true))
                        "DELETE" -> repository.deleteLiveLoopCell(cell.id)
                    }
                }
            }
            uiState.update { it.copy(showBounceCellsDialog = false) }
            pushGraphUpdate()
            showToast("Bounce Cells in Place завершён (${cells.size} яч.)")
        }
    }

    // --- Live Loops Scene Operations (pp. 204-205) ---

    fun selectScene(sceneIndex: Int, additive: Boolean = false) {
        uiState.update { s ->
            val next = if (additive || s.liveLoopsMultiSelectMode) {
                if (sceneIndex in s.selectedLiveSceneIndices) s.selectedLiveSceneIndices - sceneIndex else s.selectedLiveSceneIndices + sceneIndex
            } else {
                setOf(sceneIndex)
            }
            s.copy(
                selectedLiveSceneIndex = sceneIndex,
                selectedLiveSceneIndices = next,
                inspectorLevel = InspectorLevel.SCENE
            )
        }
    }

    fun copyPlayingCellsToScene(targetSceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val active = uiState.value.activeLiveCellsByTrack
        if (active.isEmpty()) {
            showToast("Нет активных воспроизводимых ячеек")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            var count = 0
            active.forEach { (trackId, pair) ->
                val src = snap.liveLoopCells.firstOrNull { it.id == pair.first } ?: return@forEach
                val occupant = snap.liveLoopCells.firstOrNull { it.trackId == trackId && it.sceneIndex == targetSceneIndex }
                if (occupant != null) repository.deleteLiveLoopCell(occupant.id)
                repository.addLiveLoopCell(src.copy(id = 0, sceneIndex = targetSceneIndex))
                count++
            }
            showToast("Скопировано $count играющих ячеек в сцену ${targetSceneIndex + 1}")
        }
    }

    fun insertEmptySceneAt(sceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        scope.launch {
            saveUndoSnapshot()
            val shiftedCells = snap.liveLoopCells.filter { it.sceneIndex >= sceneIndex }.map { it.copy(sceneIndex = it.sceneIndex + 1) }
            if (shiftedCells.isNotEmpty()) repository.updateLiveLoopCells(shiftedCells)
            val shiftedScenes = snap.liveLoopScenes.filter { it.sceneIndex >= sceneIndex }.map { it.copy(sceneIndex = it.sceneIndex + 1) }
            if (shiftedScenes.isNotEmpty()) repository.updateLiveLoopScenes(shiftedScenes)
            repository.upsertLiveLoopScene(LiveLoopSceneEntity(projectId = snap.project.id, sceneIndex = sceneIndex, name = "Сцена ${sceneIndex + 1}"))
            showToast("Вставлена пустая сцена ${sceneIndex + 1}")
        }
    }

    fun duplicateScene(sceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val target = sceneIndex + 1
        scope.launch {
            saveUndoSnapshot()
            val shiftedCells = snap.liveLoopCells.filter { it.sceneIndex >= target }.map { it.copy(sceneIndex = it.sceneIndex + 1) }
            if (shiftedCells.isNotEmpty()) repository.updateLiveLoopCells(shiftedCells)
            val shiftedScenes = snap.liveLoopScenes.filter { it.sceneIndex >= target }.map { it.copy(sceneIndex = it.sceneIndex + 1) }
            if (shiftedScenes.isNotEmpty()) repository.updateLiveLoopScenes(shiftedScenes)
            val srcScene = snap.liveLoopScenes.firstOrNull { it.sceneIndex == sceneIndex }
            repository.upsertLiveLoopScene(
                LiveLoopSceneEntity(
                    projectId = snap.project.id,
                    sceneIndex = target,
                    name = (srcScene?.name ?: "Сцена ${sceneIndex + 1}") + " Copy",
                    quantizeStart = srcScene?.quantizeStart ?: CellQuantizeStart.GLOBAL.name,
                    triggerMode = srcScene?.triggerMode ?: CellTriggerMode.START_STOP.name
                )
            )
            snap.liveLoopCells.filter { it.sceneIndex == sceneIndex }.forEach { c ->
                repository.addLiveLoopCell(c.copy(id = 0, sceneIndex = target))
            }
            showToast("Сцена ${sceneIndex + 1} продублирована")
        }
    }

    fun reorderScene(sceneIndex: Int, delta: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        val target = (sceneIndex + delta).coerceIn(0, 15)
        if (target == sceneIndex) return
        scope.launch {
            saveUndoSnapshot()
            val swappedCells = snap.liveLoopCells.mapNotNull { c ->
                when (c.sceneIndex) {
                    sceneIndex -> c.copy(sceneIndex = target)
                    target -> c.copy(sceneIndex = sceneIndex)
                    else -> null
                }
            }
            if (swappedCells.isNotEmpty()) repository.updateLiveLoopCells(swappedCells)
            val swappedScenes = snap.liveLoopScenes.mapNotNull { sc ->
                when (sc.sceneIndex) {
                    sceneIndex -> sc.copy(sceneIndex = target)
                    target -> sc.copy(sceneIndex = sceneIndex)
                    else -> null
                }
            }
            if (swappedScenes.isNotEmpty()) repository.updateLiveLoopScenes(swappedScenes)
            uiState.update { it.copy(selectedLiveSceneIndex = target, selectedLiveSceneIndices = setOf(target)) }
        }
    }

    fun renameSelectedScenes(pattern: String) {
        val snap = uiState.value.activeSnapshot ?: return
        val targets = uiState.value.selectedLiveSceneIndices.ifEmpty {
            listOfNotNull(uiState.value.selectedLiveSceneIndex).toSet()
        }.sorted()
        if (targets.isEmpty() || pattern.isBlank()) return
        scope.launch {
            targets.forEachIndexed { idx, sIdx ->
                val resolved = pattern.replace("##", (idx + 1).toString())
                val existing = snap.liveLoopScenes.firstOrNull { it.sceneIndex == sIdx }
                if (existing != null) {
                    repository.updateLiveLoopScene(existing.copy(name = resolved))
                } else {
                    repository.upsertLiveLoopScene(LiveLoopSceneEntity(projectId = snap.project.id, sceneIndex = sIdx, name = resolved))
                }
            }
            showToast("Переименовано сцен: ${targets.size}")
        }
    }

    fun updateSceneSettings(sceneIndex: Int, triggerMode: CellTriggerMode? = null, quantizeStart: CellQuantizeStart? = null) {
        val snap = uiState.value.activeSnapshot ?: return
        scope.launch {
            val existing = snap.liveLoopScenes.firstOrNull { it.sceneIndex == sceneIndex }
            val updated = (existing ?: LiveLoopSceneEntity(projectId = snap.project.id, sceneIndex = sceneIndex, name = "Сцена ${sceneIndex + 1}")).copy(
                triggerMode = triggerMode?.name ?: existing?.triggerMode ?: CellTriggerMode.START_STOP.name,
                quantizeStart = quantizeStart?.name ?: existing?.quantizeStart ?: CellQuantizeStart.GLOBAL.name
            )
            if (existing != null) repository.updateLiveLoopScene(updated) else repository.upsertLiveLoopScene(updated)
        }
    }

    fun deleteScene(sceneIndex: Int) {
        val snap = uiState.value.activeSnapshot ?: return
        scope.launch {
            saveUndoSnapshot()
            snap.liveLoopCells.filter { it.sceneIndex == sceneIndex }.forEach { repository.deleteLiveLoopCell(it.id) }
            snap.liveLoopScenes.firstOrNull { it.sceneIndex == sceneIndex }?.let { repository.deleteLiveLoopScene(it.id) }
            val shiftedCells = snap.liveLoopCells.filter { it.sceneIndex > sceneIndex }.map { it.copy(sceneIndex = it.sceneIndex - 1) }
            if (shiftedCells.isNotEmpty()) repository.updateLiveLoopCells(shiftedCells)
            val shiftedScenes = snap.liveLoopScenes.filter { it.sceneIndex > sceneIndex }.map { it.copy(sceneIndex = it.sceneIndex - 1) }
            if (shiftedScenes.isNotEmpty()) repository.updateLiveLoopScenes(shiftedScenes)
            uiState.update { it.copy(selectedLiveSceneIndex = null, selectedLiveSceneIndices = emptySet()) }
            pushGraphUpdate()
            showToast("Сцена ${sceneIndex + 1} удалена")
        }
    }

    // ======================== PIANO ROLL NOTE OPERATIONS (pp. 233-249) ========================

    fun selectNotesConditionally(mode: NoteConditionalSelect) {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val all = cw.notes
        if (all.isEmpty()) return
        val sel = uiState.value.selectedNoteIds
        val anchor = all.firstOrNull { it.id in sel } ?: all.first()
        val next = when (mode) {
            NoteConditionalSelect.ALL -> all.map { it.id }.toSet()
            NoteConditionalSelect.INVERT -> all.map { it.id }.toSet() - sel
            NoteConditionalSelect.ALL_FOLLOWING -> all.filter { it.startBeat >= anchor.startBeat }.map { it.id }.toSet()
            NoteConditionalSelect.SAME_SUBPOSITION -> {
                val anchorSub = anchor.startBeat % 4.0
                all.filter { abs((it.startBeat % 4.0) - anchorSub) < 0.08 }.map { it.id }.toSet()
            }
            NoteConditionalSelect.SAME_PITCH -> all.filter { it.pitch == anchor.pitch }.map { it.id }.toSet()
            NoteConditionalSelect.OVERLAPPED -> {
                val sorted = all.sortedBy { it.startBeat }
                val overlapIds = mutableSetOf<Long>()
                for (i in sorted.indices) {
                    val a = sorted[i]
                    for (j in i + 1 until sorted.size) {
                        val b = sorted[j]
                        if (b.startBeat < a.startBeat + a.durationBeats - 0.005) {
                            overlapIds.add(a.id); overlapIds.add(b.id)
                        } else break
                    }
                }
                overlapIds
            }
            NoteConditionalSelect.MUTED -> all.filter { it.isMuted }.map { it.id }.toSet()
        }
        uiState.update { it.copy(selectedNoteIds = next, inspectorLevel = if (next.isNotEmpty()) InspectorLevel.NOTE else it.inspectorLevel) }
    }

    fun copySelectedNotes(cut: Boolean = false) {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val chosen = cw.notes.filter { it.id in uiState.value.selectedNoteIds }
        if (chosen.isEmpty()) return
        val minBeat = chosen.minOf { it.startBeat }
        val normalized = chosen.map { it.copy(id = 0, startBeat = it.startBeat - minBeat) }
        uiState.update { it.copy(noteClipboard = normalized) }
        if (cut) {
            scope.launch {
                saveUndoSnapshot()
                chosen.forEach { repository.deleteNote(it.id) }
                uiState.update { it.copy(selectedNoteIds = emptySet()) }
            }
            showToast("Вырезано нот: ${chosen.size}")
        } else {
            showToast("Скопировано нот: ${chosen.size}")
        }
    }

    fun pasteNotesAtPlayhead() {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val clipboard = uiState.value.noteClipboard
        if (clipboard.isEmpty()) return
        val localPlayhead = (audioEngine.playheadBeat.value - cw.clip.startBeat).coerceIn(0.0, (cw.clip.lengthBeats - 0.25).coerceAtLeast(0.0))
        val span = clipboard.maxOf { it.startBeat + it.durationBeats }.coerceAtLeast(0.25)
        scope.launch {
            saveUndoSnapshot()
            val newIds = mutableSetOf<Long>()
            for (n in clipboard) {
                val id = repository.addNote(n.copy(id = 0, clipId = cw.clip.id, startBeat = localPlayhead + n.startBeat))
                newIds.add(id)
            }
            uiState.update { it.copy(selectedNoteIds = newIds) }
            audioEngine.seekToBeat((cw.clip.startBeat + localPlayhead + span).coerceAtLeast(0.0))
            showToast("Вставлено нот: ${newIds.size}")
        }
    }

    fun repeatSelectedNotes() {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val chosen = cw.notes.filter { it.id in uiState.value.selectedNoteIds }
        if (chosen.isEmpty()) return
        val minStart = chosen.minOf { it.startBeat }
        val maxEnd = chosen.maxOf { it.startBeat + it.durationBeats }
        val offset = (maxEnd - minStart).coerceAtLeast(0.25)
        scope.launch {
            saveUndoSnapshot()
            val newIds = mutableSetOf<Long>()
            chosen.forEach { n ->
                val id = repository.addNote(n.copy(id = 0, startBeat = n.startBeat + offset))
                newIds.add(id)
            }
            uiState.update { it.copy(selectedNoteIds = newIds) }
        }
    }

    /**
     * Force Legato (Guide p. 243): extends each selected note so it ends 8 ticks (~0.0167 beats) before the next note.
     */
    fun forceLegatoSelectedNotes() {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds }.ifEmpty { cw.notes }.sortedBy { it.startBeat }
        if (target.size < 2) return
        val gapBeats = 8.0 / 480.0
        val updated = mutableListOf<MidiNoteEntity>()
        for (i in 0 until target.lastIndex) {
            val cur = target[i]
            val next = target.drop(i + 1).firstOrNull { it.startBeat > cur.startBeat + 0.02 } ?: continue
            val newDur = (next.startBeat - cur.startBeat - gapBeats).coerceAtLeast(0.05)
            updated.add(cur.copy(durationBeats = newDur))
        }
        if (updated.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateNotes(updated)
            showToast("Force Legato применён (${updated.size} нот)")
        }
    }

    /**
     * Remove Overlaps with chord handling mode KEEP / DELETE / SHORTEN (Guide p. 243).
     */
    fun removeNoteOverlaps(mode: NoteOverlapMode) {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds }.ifEmpty { cw.notes }.sortedBy { it.startBeat }
        if (target.size < 2) return
        val toUpdate = mutableListOf<MidiNoteEntity>()
        val toDelete = mutableSetOf<Long>()

        for (i in target.indices) {
            val cur = target[i]
            if (cur.id in toDelete) continue
            val curEnd = cur.startBeat + cur.durationBeats
            for (j in i + 1 until target.size) {
                val next = target[j]
                if (next.startBeat >= curEnd - 0.005) break
                val isSamePitch = next.pitch == cur.pitch
                val isChordSimultaneous = abs(next.startBeat - cur.startBeat) < 0.02
                if (isChordSimultaneous && !isSamePitch) {
                    if (mode == NoteOverlapMode.DELETE) toDelete.add(next.id)
                    continue
                }
                if (isSamePitch || mode == NoteOverlapMode.SHORTEN) {
                    val trimmed = (next.startBeat - cur.startBeat - 0.01).coerceAtLeast(0.05)
                    toUpdate.add(cur.copy(durationBeats = trimmed))
                    break
                } else if (mode == NoteOverlapMode.DELETE) {
                    toDelete.add(next.id)
                }
            }
        }
        scope.launch {
            saveUndoSnapshot()
            if (toUpdate.isNotEmpty()) repository.updateNotes(toUpdate.distinctBy { it.id })
            toDelete.forEach { repository.deleteNote(it) }
            showToast("Перекрытия устранены (обновлено: ${toUpdate.size}, удалено: ${toDelete.size})")
        }
    }

    fun transposeSelectedNotes(semitones: Int) {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds }.ifEmpty { cw.notes }
        if (target.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateNotes(target.map { it.copy(pitch = (it.pitch + semitones).coerceIn(0, 127)) })
        }
    }

    fun updateSelectedNotes(transform: (MidiNoteEntity) -> MidiNoteEntity) {
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds }
        if (target.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateNotes(target.map(transform))
        }
    }

    fun quantizeSelectedNotesTime(stepBeats: Double, strengthPct: Int = 100) {
        if (stepBeats <= 0.0) return
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds && !it.isPositionLocked }.ifEmpty { cw.notes.filterNot { it.isPositionLocked } }
        if (target.isEmpty()) return
        val str = (strengthPct / 100.0).coerceIn(0.0, 1.0)
        scope.launch {
            saveUndoSnapshot()
            val updated = target.map { n ->
                val snapped = round(n.startBeat / stepBeats) * stepBeats
                n.copy(startBeat = (n.startBeat + (snapped - n.startBeat) * str).coerceAtLeast(0.0))
            }
            repository.updateNotes(updated)
            showToast("Квантизировано нот: ${updated.size}")
        }
    }

    fun quantizeSelectedNotesToScale(keyRoot: Int, scaleName: String) {
        val safeRoot = ((keyRoot % 12) + 12) % 12
        uiState.update { it.copy(pianoRollScaleQuantizeRoot = safeRoot, pianoRollScaleQuantizeName = scaleName) }
        val cw = uiState.value.selectedClipWithTrack?.second
        if (cw == null) {
            showToast("Лад: ${com.example.data.MUSICAL_KEY_ROOTS[safeRoot]} · $scaleName")
            return
        }
        val target = cw.notes.filter { it.id in uiState.value.selectedNoteIds }.ifEmpty { cw.notes }
        if (target.isEmpty()) {
            showToast("Лад: ${com.example.data.MUSICAL_KEY_ROOTS[safeRoot]} · $scaleName")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            val updated = target.map { n ->
                n.copy(pitch = ChordAnalyzer.quantizePitchToScale(n.pitch, safeRoot, scaleName))
            }
            repository.updateNotes(updated)
            showToast("Scale Quantize: ${com.example.data.MUSICAL_KEY_ROOTS[safeRoot]} $scaleName (${updated.size} нот)")
        }
    }

    // ======================== COMPACT PATTERN GENERATOR ========================

    fun addSessionPlayerTrack(
        playerType: SessionPlayerType,
        style: SessionPlayerStyle,
        addDefaultChords: Boolean
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val (pluginId, paramsJson, icon) = when (playerType) {
            SessionPlayerType.KEYBOARD -> Triple(
                AuraPluginIds.INIT_SYNTH,
                PluginParamsJson.serialize(mapOf("wave" to 0.35f, "cutoff" to 0.72f, "attack" to 0.04f, "release" to 0.45f)),
                TrackIconType.KEYS.key
            )
            SessionPlayerType.BASS -> Triple(
                AuraPluginIds.INIT_SYNTH,
                PluginParamsJson.serialize(mapOf("wave" to 0.65f, "cutoff" to 0.38f, "attack" to 0.02f, "release" to 0.25f)),
                TrackIconType.BASS.key
            )
            SessionPlayerType.DRUMS -> Triple(
                AuraPluginIds.DRUMS_BASIC,
                "{}",
                TrackIconType.DRUMS.key
            )
        }
        val config = SessionPlayerConfig(playerType = playerType.name, style = style.name)
        scope.launch {
            saveUndoSnapshot()
            var chords = snap.chords
            if (addDefaultChords && chords.isEmpty()) {
                val prog = ChordAnalyzer.buildProgression(
                    projectId = snap.project.id,
                    preset = ChordAnalyzer.PROGRESSIONS[1],
                    startBeat = 0.0,
                    barLengthBeats = snap.project.timeSigNumerator.toDouble(),
                    keyRoot = snap.project.keyRoot,
                    keyIsMinor = snap.project.keyIsMinor
                )
                repository.replaceProjectChords(snap.project.id, prog)
                chords = prog
            }
            val trackId = repository.addTrack(
                TrackEntity(
                    projectId = snap.project.id,
                    name = "${playerType.label} (${style.label})",
                    orderIndex = snap.tracks.size,
                    instrumentPluginId = pluginId,
                    instrumentParamsJson = paramsJson,
                    colorIndex = (snap.tracks.size) % 6,
                    defaultRegionType = DefaultRegionType.SESSION_PLAYER.name,
                    iconKey = icon
                )
            )
            val lengthBeats = (snap.project.timeSigNumerator * 8).toDouble()
            val clipId = repository.addClip(
                MidiClipEntity(
                    trackId = trackId,
                    name = style.label,
                    startBeat = 0.0,
                    lengthBeats = lengthBeats,
                    regionType = DefaultRegionType.SESSION_PLAYER.name,
                    pitchSource = PitchSourceMode.CHORD_TRACK.name,
                    sessionPlayerJson = config.toJson()
                )
            )
            val notes = SessionPlayerEngine.generateNotes(
                clipId = clipId,
                config = config,
                regionStartBeat = 0.0,
                lengthBeats = lengthBeats,
                projectKeyRoot = snap.project.keyRoot,
                projectIsMinor = snap.project.keyIsMinor,
                chords = chords
            )
            repository.replaceClipNotes(clipId, notes)
            uiState.update {
                it.copy(
                    selectedTrackId = trackId,
                    selectedClipId = clipId,
                    selectedClipIds = setOf(clipId),
                    showGlobalTracks = it.showGlobalTracks || addDefaultChords,
                    bottomDrawer = BottomDrawerMode.PIANO_ROLL,
                    isBottomDrawerExpanded = true
                )
            }
            showToast("Создан ${playerType.label} — ${style.label}")
        }
    }

    fun updateActiveSessionPlayerConfig(transform: (SessionPlayerConfig) -> SessionPlayerConfig) {
        val snap = uiState.value.activeSnapshot ?: return
        val editingCell = uiState.value.editingCellInEditorId?.let { id -> snap.liveLoopCells.firstOrNull { it.id == id } }
        if (editingCell != null && editingCell.regionTypeEnum == DefaultRegionType.SESSION_PLAYER) {
            val track = snap.tracks.firstOrNull { it.track.id == editingCell.trackId }?.track
            val fallbackType = inferSessionPlayerType(track)
            val current = SessionPlayerConfig.fromJson(editingCell.sessionPlayerJson, fallbackType)
            val updated = transform(current)
            val notes = SessionPlayerEngine.generateNotes(
                clipId = 0L,
                config = updated,
                regionStartBeat = 0.0,
                lengthBeats = editingCell.cellLengthBeats,
                projectKeyRoot = snap.project.keyRoot,
                projectIsMinor = snap.project.keyIsMinor,
                chords = snap.chords
            )
            scope.launch {
                repository.updateLiveLoopCell(
                    editingCell.copy(
                        sessionPlayerJson = updated.toJson(),
                        notesSpec = AudioGraphSnapshot.serializeNotesSpec(notes)
                    )
                )
                pushGraphUpdate()
            }
            return
        }

        val (tw, cw) = uiState.value.selectedClipWithTrack ?: return
        val fallbackType = inferSessionPlayerType(tw.track)
        val current = SessionPlayerConfig.fromJson(cw.clip.sessionPlayerJson, fallbackType)
        val updated = transform(current)
        val chordsToUse = if (cw.clip.pitchSourceEnum == PitchSourceMode.REGION_CHORDS && cw.clip.regionChordsJson.isNotBlank()) {
            ChordAnalyzer.parseRegionChords(cw.clip.regionChordsJson, snap.project.id)
        } else snap.chords

        val notes = SessionPlayerEngine.generateNotes(
            clipId = cw.clip.id,
            config = updated,
            regionStartBeat = cw.clip.startBeat,
            lengthBeats = cw.clip.lengthBeats,
            projectKeyRoot = snap.project.keyRoot,
            projectIsMinor = snap.project.keyIsMinor,
            chords = chordsToUse
        )
        scope.launch {
            repository.updateClip(
                cw.clip.copy(
                    regionType = DefaultRegionType.SESSION_PLAYER.name,
                    sessionPlayerJson = updated.toJson()
                )
            )
            repository.replaceClipNotes(cw.clip.id, notes)
        }
    }

    fun switchSessionPlayerStyle(newStyle: SessionPlayerStyle) {
        updateActiveSessionPlayerConfig { cur ->
            cur.copy(playerType = newStyle.playerType.name, style = newStyle.name)
        }
    }

    // ======================== STEP SEQUENCER (pp. 283-300) ========================

    fun updateActiveStepPattern(transform: (StepPatternConfig) -> StepPatternConfig) {
        val snap = uiState.value.activeSnapshot ?: return
        val editingCell = uiState.value.editingCellInEditorId?.let { id -> snap.liveLoopCells.firstOrNull { it.id == id } }
        if (editingCell != null && editingCell.regionTypeEnum == DefaultRegionType.PATTERN) {
            val track = snap.tracks.firstOrNull { it.track.id == editingCell.trackId }?.track
            val isDrum = track?.isDrumTrack == true
            val current = StepPatternConfig.fromJson(editingCell.patternJson, isDrum, snap.project.keyRoot)
            val updated = transform(current)
            val notes = StepSequencerEngine.compilePatternToNotes(
                pattern = updated,
                clipId = 0L,
                clipStartBeat = 0.0,
                clipLengthBeats = editingCell.cellLengthBeats,
                chords = snap.chords,
                projectKeyRoot = snap.project.keyRoot,
                projectKeyIsMinor = snap.project.keyIsMinor
            )
            scope.launch {
                repository.updateLiveLoopCell(
                    editingCell.copy(
                        patternJson = updated.toJson(),
                        notesSpec = AudioGraphSnapshot.serializeNotesSpec(notes)
                    )
                )
                pushGraphUpdate()
            }
            return
        }

        val (tw, cw) = uiState.value.selectedClipWithTrack ?: return
        val isDrum = tw.track.isDrumTrack
        val current = StepPatternConfig.fromJson(cw.clip.patternJson, isDrum, snap.project.keyRoot)
        val updated = transform(current)
        val chordsToUse = if (cw.clip.pitchSourceEnum == PitchSourceMode.REGION_CHORDS && cw.clip.regionChordsJson.isNotBlank()) {
            ChordAnalyzer.parseRegionChords(cw.clip.regionChordsJson, snap.project.id)
        } else snap.chords
        val notes = StepSequencerEngine.compilePatternToNotes(
            pattern = updated,
            clipId = cw.clip.id,
            clipStartBeat = cw.clip.startBeat,
            clipLengthBeats = cw.clip.lengthBeats,
            chords = chordsToUse,
            projectKeyRoot = snap.project.keyRoot,
            projectKeyIsMinor = snap.project.keyIsMinor
        )
        scope.launch {
            repository.updateClip(
                cw.clip.copy(
                    regionType = DefaultRegionType.PATTERN.name,
                    patternJson = updated.toJson()
                )
            )
            repository.replaceClipNotes(cw.clip.id, notes)
        }
    }

    /**
     * Hook called from StudioViewModel.triggerSingleNoteOn when Step Sequencer Learn mode is ADD or ASSIGN (p. 288).
     */
    fun handleStepSequencerLearnPitch(pitch: Int): Boolean {
        val mode = uiState.value.stepSequencerLearnMode
        if (mode == "OFF") return false
        val isDrum = uiState.value.selectedTrack?.track?.isDrumTrack == true
        val label = if (isDrum) StepSequencerEngine.drumPieceName(pitch) else ChordAnalyzer.midiPitchToName(pitch)
        if (mode == "ADD") {
            updateActiveStepPattern { pat ->
                if (pat.rows.any { !it.isAutomation && it.basePitch == pitch }) return@updateActiveStepPattern pat
                val newRow = StepRowConfig(
                    id = "learn_${pitch}_${System.nanoTime()}",
                    name = label,
                    basePitch = pitch,
                    colorIndex = pat.rows.size % 6,
                    loopEnd = pat.patternLengthSteps - 1,
                    steps = List(pat.patternLengthSteps) { StepCellData() }
                )
                pat.copy(rows = pat.rows + newRow)
            }
            showToast("Learn (Add): добавлена строка $label")
            return true
        } else if (mode == "ASSIGN") {
            val rowId = uiState.value.stepSequencerSelectedRowId
            updateActiveStepPattern { pat ->
                val targetId = rowId ?: pat.rows.firstOrNull { !it.isAutomation }?.id
                pat.copy(rows = pat.rows.map { r -> if (r.id == targetId) r.copy(basePitch = pitch, name = label) else r })
            }
            showToast("Learn (Assign): назначена нота $label")
            return true
        }
        return false
    }

    fun copyStepSequencerPage(pattern: StepPatternConfig, pageIndex: Int, cut: Boolean = false) {
        val perPage = pattern.stepsPerPage
        val start = pageIndex * perPage
        val end = (start + perPage).coerceAtMost(pattern.patternLengthSteps)
        val arr = JSONArray()
        pattern.rows.forEach { row ->
            val rowArr = JSONArray()
            for (s in start until end) {
                rowArr.put(row.steps.getOrElse(s) { StepCellData() }.toJson())
            }
            arr.put(rowArr)
        }
        uiState.update { it.copy(stepSequencerPageClipboard = arr.toString()) }
        if (cut) clearStepSequencerPage(pageIndex)
        else showToast("Страница ${pageIndex + 1} скопирована")
    }

    fun pasteStepSequencerPage(pageIndex: Int) {
        val raw = uiState.value.stepSequencerPageClipboard ?: return
        val arr = try { JSONArray(raw) } catch (_: Exception) { return }
        updateActiveStepPattern { pat ->
            val perPage = pat.stepsPerPage
            val start = pageIndex * perPage
            val newRows = pat.rows.mapIndexed { rIdx, row ->
                val rowArr = arr.optJSONArray(rIdx) ?: return@mapIndexed row
                val mutable = row.steps.toMutableList()
                for (i in 0 until rowArr.length()) {
                    val dest = start + i
                    if (dest in mutable.indices) {
                        mutable[dest] = StepCellData.fromJson(rowArr.optJSONObject(i) ?: continue)
                    }
                }
                row.copy(steps = mutable)
            }
            pat.copy(rows = newRows)
        }
        showToast("Вставлено на страницу ${pageIndex + 1}")
    }

    fun clearStepSequencerPage(pageIndex: Int) {
        updateActiveStepPattern { pat ->
            val perPage = pat.stepsPerPage
            val start = pageIndex * perPage
            val end = (start + perPage).coerceAtMost(pat.patternLengthSteps)
            pat.copy(rows = pat.rows.map { row ->
                row.copy(steps = row.steps.mapIndexed { idx, cell -> if (idx in start until end) StepCellData() else cell })
            })
        }
    }

    private val stepLiveActiveNotes = HashMap<Int, Pair<Int, Double>>() // pitch -> (stepIndex, pressBeat)
    private val stepMidiInHeldPitches = mutableSetOf<Int>()

    /**
     * Step Sequencer Live Record (Guide p. 301): records incoming notes in real-time during playback
     * honoring Velocity, Note Length (Gate + Tie), Quantize (vs Start Offset), and Mono Mode.
     */
    fun handleStepSequencerLiveNoteOn(pitch: Int, velocity: Int): Boolean {
        val state = uiState.value
        if (!state.stepSequencerLiveRecord || !audioEngine.isPlaying.value) return false
        val (tw, cw) = state.selectedClipWithTrack ?: return false
        if (cw.clip.regionTypeEnum != DefaultRegionType.PATTERN) return false
        val isDrum = tw.track.isDrumTrack
        val snap = state.activeSnapshot ?: return false
        val pat = StepPatternConfig.fromJson(cw.clip.patternJson, isDrum, snap.project.keyRoot)
        val stepBeats = pat.stepRateEnum.beatsPerStep.coerceAtLeast(0.0625)
        val localBeat = (audioEngine.playheadBeat.value - cw.clip.startBeat).coerceAtLeast(0.0)
        val exactStepPos = (localBeat / stepBeats) % pat.patternLengthSteps
        val stepIdx = if (state.stepLiveRecQuantize) {
            (round(exactStepPos).toInt() % pat.patternLengthSteps).coerceIn(0, pat.patternLengthSteps - 1)
        } else {
            floor(exactStepPos).toInt().coerceIn(0, pat.patternLengthSteps - 1)
        }
        val startOffset = if (state.stepLiveRecQuantize) 0f else ((exactStepPos - stepIdx).toFloat()).coerceIn(-0.45f, 0.45f)
        val vel = if (state.stepLiveRecVelocity) velocity.coerceIn(1, 127) else 104
        stepLiveActiveNotes[pitch] = stepIdx to localBeat

        updateActiveStepPattern { current ->
            val hasRow = current.rows.any { !it.isAutomation && it.basePitch == pitch }
            val rowsWithPitch = if (hasRow) current.rows else {
                val label = if (isDrum) StepSequencerEngine.drumPieceName(pitch) else ChordAnalyzer.midiPitchToName(pitch)
                current.rows + StepRowConfig(
                    id = "live_${pitch}_${System.nanoTime()}",
                    name = label,
                    basePitch = pitch,
                    colorIndex = current.rows.size % 6,
                    loopEnd = current.patternLengthSteps - 1,
                    steps = List(current.patternLengthSteps) { StepCellData() }
                )
            }
            current.copy(
                rows = rowsWithPitch.map { r ->
                    if (!r.isAutomation && r.basePitch == pitch) {
                        r.copy(steps = r.steps.mapIndexed { idx, cell ->
                            if (idx == stepIdx) cell.copy(on = true, velocity = vel, startOffset = startOffset) else cell
                        })
                    } else if (current.monoMode && !r.isAutomation) {
                        r.copy(steps = r.steps.mapIndexed { idx, cell ->
                            if (idx == stepIdx) cell.copy(on = false) else cell
                        })
                    } else r
                }
            )
        }
        return true
    }

    fun handleStepSequencerLiveNoteOff(pitch: Int) {
        val state = uiState.value
        val recorded = stepLiveActiveNotes.remove(pitch) ?: return
        if (!state.stepLiveRecNoteLength) return
        val cw = state.selectedClipWithTrack?.second ?: return
        val (startStepIdx, pressBeat) = recorded
        val releaseLocal = (audioEngine.playheadBeat.value - cw.clip.startBeat).coerceAtLeast(pressBeat + 0.05)
        updateActiveStepPattern { current ->
            val stepBeats = current.stepRateEnum.beatsPerStep.coerceAtLeast(0.0625)
            val heldSteps = ((releaseLocal - pressBeat) / stepBeats).coerceIn(0.15, 8.0)
            val fullTies = floor(heldSteps).toInt().coerceIn(0, 6)
            val gateVal = (heldSteps - fullTies).toFloat().coerceIn(0.2f, 1.0f)
            current.copy(
                rows = current.rows.map { r ->
                    if (!r.isAutomation && r.basePitch == pitch) {
                        r.copy(steps = r.steps.mapIndexed { idx, cell ->
                            when {
                                idx == startStepIdx -> cell.copy(gate = if (fullTies > 0) 1.0f else gateVal, tie = fullTies > 0)
                                fullTies > 0 && idx in (startStepIdx + 1)..(startStepIdx + fullTies).coerceAtMost(r.steps.lastIndex) ->
                                    cell.copy(on = true, gate = if (idx == startStepIdx + fullTies) gateVal else 1.0f, tie = idx < startStepIdx + fullTies)
                                else -> cell
                            }
                        })
                    } else r
                }
            )
        }
    }

    /**
     * Step Sequencer Step Record (MIDI In, Guide p. 302): supports chord entry on the current cursor step
     * and advances cursor when all keys are released.
     */
    fun handleStepSequencerMidiInNoteOn(pitch: Int, velocity: Int): Boolean {
        val state = uiState.value
        if (!state.stepSequencerMidiIn || audioEngine.isPlaying.value) return false
        val (tw, cw) = state.selectedClipWithTrack ?: return false
        if (cw.clip.regionTypeEnum != DefaultRegionType.PATTERN) return false
        val isDrum = tw.track.isDrumTrack
        stepMidiInHeldPitches.add(pitch)
        val cursor = state.stepMidiInCursor
        val vel = if (state.stepLiveRecVelocity) velocity.coerceIn(1, 127) else 104

        updateActiveStepPattern { current ->
            val stepIdx = cursor.coerceIn(0, current.patternLengthSteps - 1)
            val hasRow = current.rows.any { !it.isAutomation && it.basePitch == pitch }
            val rowsWithPitch = if (hasRow) current.rows else {
                val label = if (isDrum) StepSequencerEngine.drumPieceName(pitch) else ChordAnalyzer.midiPitchToName(pitch)
                current.rows + StepRowConfig(
                    id = "midiin_${pitch}_${System.nanoTime()}",
                    name = label,
                    basePitch = pitch,
                    colorIndex = current.rows.size % 6,
                    loopEnd = current.patternLengthSteps - 1,
                    steps = List(current.patternLengthSteps) { StepCellData() }
                )
            }
            current.copy(
                rows = rowsWithPitch.map { r ->
                    if (!r.isAutomation && r.basePitch == pitch) {
                        r.copy(steps = r.steps.mapIndexed { idx, cell ->
                            if (idx == stepIdx) cell.copy(on = true, velocity = vel) else cell
                        })
                    } else r
                }
            )
        }
        return true
    }

    fun handleStepSequencerMidiInNoteOff(pitch: Int) {
        if (!stepMidiInHeldPitches.remove(pitch)) return
        if (stepMidiInHeldPitches.isEmpty() && uiState.value.stepSequencerMidiIn) {
            val cw = uiState.value.selectedClipWithTrack?.second ?: return
            val snap = uiState.value.activeSnapshot ?: return
            val pat = StepPatternConfig.fromJson(cw.clip.patternJson, false, snap.project.keyRoot)
            uiState.update { it.copy(stepMidiInCursor = (it.stepMidiInCursor + 1) % pat.patternLengthSteps.coerceAtLeast(1)) }
        }
    }

    fun saveStepSequencerTemplate(name: String, pattern: StepPatternConfig) {
        if (name.isBlank()) return
        uiState.update { it.copy(stepSequencerTemplates = it.stepSequencerTemplates + (name.trim() to pattern.toJson())) }
        showToast("Шаблон паттерна «${name.trim()}» сохранён")
    }

    fun saveStepTemplateForTrack(pattern: StepPatternConfig) {
        val tr = uiState.value.selectedTrack?.track ?: return
        scope.launch {
            repository.updateTrack(tr.copy(stepTrackTemplateJson = pattern.toJson()))
            showToast("Шаблон Step Sequencer сохранён для дорожки «${tr.name}»")
        }
    }

    fun clearStepTemplateForTrack() {
        val tr = uiState.value.selectedTrack?.track ?: return
        scope.launch {
            repository.updateTrack(tr.copy(stepTrackTemplateJson = ""))
            showToast("Шаблон дорожки «${tr.name}» очищен")
        }
    }

    fun copySelectedStep(pattern: StepPatternConfig) {
        val (rowId, stepIdx) = uiState.value.selectedStepCoord ?: return
        val cell = pattern.rows.firstOrNull { it.id == rowId }?.steps?.getOrNull(stepIdx) ?: return
        uiState.update { it.copy(stepCellClipboard = cell) }
        showToast("Шаг ${stepIdx + 1} скопирован")
    }

    fun pasteToSelectedStep() {
        val clip = uiState.value.stepCellClipboard ?: return
        val (rowId, stepIdx) = uiState.value.selectedStepCoord ?: return
        updateActiveStepPattern { pat ->
            pat.copy(rows = pat.rows.map { r ->
                if (r.id != rowId) r else r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == stepIdx) clip else c })
            })
        }
        showToast("Шаг вставлен")
    }

    fun repeatSelectedStep() {
        val (rowId, stepIdx) = uiState.value.selectedStepCoord ?: return
        updateActiveStepPattern { pat ->
            pat.copy(rows = pat.rows.map { r ->
                if (r.id != rowId || stepIdx + 1 !in r.steps.indices) r
                else {
                    val src = r.steps[stepIdx]
                    r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == stepIdx + 1) src else c })
                }
            })
        }
    }

    fun clearSelectedStep() {
        val (rowId, stepIdx) = uiState.value.selectedStepCoord ?: return
        updateActiveStepPattern { pat ->
            pat.copy(rows = pat.rows.map { r ->
                if (r.id != rowId) r else r.copy(steps = r.steps.mapIndexed { idx, c -> if (idx == stepIdx) StepCellData() else c })
            })
        }
    }

    fun copyStepRow(row: StepRowConfig) {
        uiState.update { it.copy(stepRowClipboard = row) }
        showToast("Строка «${row.name}» скопирована")
    }

    fun pasteStepRow(targetRowId: String, settingsOnly: Boolean = false) {
        val clip = uiState.value.stepRowClipboard ?: return
        updateActiveStepPattern { pat ->
            pat.copy(rows = pat.rows.map { r ->
                if (r.id != targetRowId) r
                else if (settingsOnly) {
                    r.copy(
                        stepRateOverride = clip.stepRateOverride,
                        playbackDirection = clip.playbackDirection,
                        loopStart = clip.loopStart,
                        loopEnd = clip.loopEnd,
                        swingOffset = clip.swingOffset,
                        midiChannel = clip.midiChannel
                    )
                } else {
                    r.copy(
                        steps = List(r.steps.size) { idx -> clip.steps.getOrElse(idx) { StepCellData() } },
                        stepRateOverride = clip.stepRateOverride,
                        playbackDirection = clip.playbackDirection
                    )
                }
            })
        }
        showToast(if (settingsOnly) "Настройки строки вставлены" else "Строка вставлена")
    }

    // ======================== REGION CONVERSIONS (pp. 251-252, 281-286) ========================

    fun convertSelectedClipToType(targetType: DefaultRegionType) {
        val snap = uiState.value.activeSnapshot ?: return
        val (tw, cw) = uiState.value.selectedClipWithTrack ?: return
        val isDrum = tw.track.isDrumTrack
        scope.launch {
            saveUndoSnapshot()
            when (targetType) {
                DefaultRegionType.MIDI -> {
                    repository.updateClip(cw.clip.copy(regionType = DefaultRegionType.MIDI.name))
                    showToast("Регион «${cw.clip.name}» конвертирован в MIDI")
                }
                DefaultRegionType.PATTERN -> {
                    // Logic Pro p. 286: splits MIDI regions longer than 4 bars (16 beats) into 4-bar pattern regions
                    val maxBeats = (snap.project.timeSigNumerator * 4).toDouble()
                    val chunks = ceil(cw.clip.lengthBeats / maxBeats).toInt().coerceAtLeast(1)
                    if (chunks == 1) {
                        val pat = StepSequencerEngine.convertMidiNotesToPattern(cw.notes, isDrum, cw.clip.lengthBeats)
                        repository.updateClip(cw.clip.copy(regionType = DefaultRegionType.PATTERN.name, patternJson = pat.toJson()))
                    } else {
                        for (c in 0 until chunks) {
                            val localS = c * maxBeats
                            val localE = minOf(cw.clip.lengthBeats, (c + 1) * maxBeats)
                            val chunkLen = (localE - localS).coerceAtLeast(1.0)
                            val chunkNotes = cw.notes.filter { it.startBeat >= localS && it.startBeat < localE }
                                .map { it.copy(startBeat = it.startBeat - localS) }
                            val pat = StepSequencerEngine.convertMidiNotesToPattern(chunkNotes, isDrum, chunkLen)
                            if (c == 0) {
                                repository.updateClip(
                                    cw.clip.copy(lengthBeats = chunkLen, regionType = DefaultRegionType.PATTERN.name, patternJson = pat.toJson())
                                )
                                repository.replaceClipNotes(cw.clip.id, chunkNotes.map { it.copy(id = 0, clipId = cw.clip.id) })
                            } else {
                                val newId = repository.addClip(
                                    cw.clip.copy(
                                        id = 0,
                                        name = "${cw.clip.name} (${c + 1})",
                                        startBeat = cw.clip.startBeat + localS,
                                        lengthBeats = chunkLen,
                                        regionType = DefaultRegionType.PATTERN.name,
                                        patternJson = pat.toJson()
                                    )
                                )
                                repository.replaceClipNotes(newId, chunkNotes.map { it.copy(id = 0, clipId = newId) })
                            }
                        }
                    }
                    showToast("Конвертировано в Pattern Region (${chunks} ч.)")
                }
                DefaultRegionType.SESSION_PLAYER -> {
                    val pType = inferSessionPlayerType(tw.track)
                    val cfg = SessionPlayerConfig.defaultFor(pType)
                    val newNotes = SessionPlayerEngine.generateNotes(
                        clipId = cw.clip.id,
                        config = cfg,
                        regionStartBeat = cw.clip.startBeat,
                        lengthBeats = cw.clip.lengthBeats,
                        projectKeyRoot = snap.project.keyRoot,
                        projectIsMinor = snap.project.keyIsMinor,
                        chords = snap.chords
                    )
                    repository.updateClip(cw.clip.copy(regionType = DefaultRegionType.SESSION_PLAYER.name, sessionPlayerJson = cfg.toJson()))
                    repository.replaceClipNotes(cw.clip.id, newNotes)
                    showToast("Заменено на Pattern Generator (${pType.label})")
                }
                else -> {}
            }
        }
    }

    /**
     * Separate Pattern Region by Kit Piece (Logic Pro Guide p. 286): creates one track & clip per active row.
     */
    fun separatePatternRegionByKitPiece() {
        val snap = uiState.value.activeSnapshot ?: return
        val (tw, cw) = uiState.value.selectedClipWithTrack ?: return
        if (cw.clip.regionTypeEnum != DefaultRegionType.PATTERN) {
            showToast("Выберите Pattern Region для разделения по инструментам")
            return
        }
        val pat = StepPatternConfig.fromJson(cw.clip.patternJson, tw.track.isDrumTrack, snap.project.keyRoot)
        val activeRows = pat.rows.filter { !it.isAutomation && it.steps.any { st -> st.on } }
        if (activeRows.size <= 1) {
            showToast("В паттерне меньше двух активных строк")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            activeRows.forEachIndexed { idx, row ->
                val subTrackId = repository.addTrack(
                    TrackEntity(
                        projectId = snap.project.id,
                        name = "${tw.track.name} - ${row.name}",
                        orderIndex = snap.tracks.size + idx,
                        instrumentPluginId = tw.track.instrumentPluginId,
                        instrumentParamsJson = tw.track.instrumentParamsJson,
                        instrumentLibraryPath = tw.track.instrumentLibraryPath,
                        instrumentPresetId = tw.track.instrumentPresetId,
                        colorIndex = (tw.track.colorIndex + idx) % 6,
                        defaultRegionType = DefaultRegionType.PATTERN.name,
                        iconKey = tw.track.iconKey
                    )
                )
                val singlePat = pat.copy(rows = listOf(row))
                val newClipId = repository.addClip(
                    cw.clip.copy(
                        id = 0,
                        trackId = subTrackId,
                        name = row.name,
                        patternJson = singlePat.toJson()
                    )
                )
                val rowNotes = StepSequencerEngine.compilePatternToNotes(
                    pattern = singlePat,
                    clipId = newClipId,
                    clipStartBeat = cw.clip.startBeat,
                    clipLengthBeats = cw.clip.lengthBeats,
                    chords = snap.chords,
                    projectKeyRoot = snap.project.keyRoot,
                    projectKeyIsMinor = snap.project.keyIsMinor
                )
                repository.replaceClipNotes(newClipId, rowNotes)
            }
            repository.updateClip(cw.clip.copy(isMuted = true))
            showToast("Паттерн разделён на ${activeRows.size} дорожек по инструментам")
        }
    }

    fun inferSessionPlayerType(track: TrackEntity?): SessionPlayerType = when {
        track?.isDrumTrack == true -> SessionPlayerType.DRUMS
        track?.iconKey == TrackIconType.BASS.key -> SessionPlayerType.BASS
        else -> SessionPlayerType.KEYBOARD
    }
}
