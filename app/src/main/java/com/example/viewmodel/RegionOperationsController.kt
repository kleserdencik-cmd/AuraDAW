package com.example.viewmodel

import com.example.audio.AudioClipStore
import com.example.audio.AudioEngine
import com.example.audio.AudioGraphSnapshot
import com.example.audio.ChordAnalyzer
import com.example.audio.NormalizeMode
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.PitchSourceMode
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.floor

/**
 * Modular controller for all Logic Pro Region & Take Folder operations (Guide pp. 124-167):
 * - Cut/Copy/Paste, Move/Shuffle Left & Right, Trim/Crop, Loop/Repeat, Time Stretch
 * - Split (playhead, locators, overlapping notes Keep/Shorten/Split) & Join Regions
 * - Convert (Separate by Note Pitch, Convert to Pattern, Replace with Session Player)
 * - Bounce in Place, Nondestructive Normalize Region Gain, DSP Stem Splitter
 * - Take Folders (Pack, Unpack, Flatten, Flatten & Join, Export/Move Take, Quick Swipe Comping)
 */
class RegionOperationsController(
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val clipStore: AudioClipStore,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val showToast: (String) -> Unit,
    private val saveUndoSnapshot: () -> Unit
) {

    // ======================== SELECTION & CLIPBOARD (pp. 136-138) ========================

    fun selectAllRegionsOnTrack(trackId: Long) {
        val snap = uiState.value.activeSnapshot ?: return
        val ids = snap.tracks.firstOrNull { it.track.id == trackId }?.clips?.map { it.clip.id }?.toSet().orEmpty()
        uiState.update { it.copy(selectedClipIds = ids, selectedClipId = ids.firstOrNull()) }
    }

    fun selectAllFollowing(sameTrackOnly: Boolean) {
        val snap = uiState.value.activeSnapshot ?: return
        val anchor = uiState.value.selectedClipWithTrack ?: return
        val startThreshold = anchor.second.clip.startBeat
        val ids = if (sameTrackOnly) {
            anchor.first.clips.filter { it.clip.startBeat >= startThreshold }.map { it.clip.id }.toSet()
        } else {
            snap.tracks.flatMap { it.clips }.filter { it.clip.startBeat >= startThreshold }.map { it.clip.id }.toSet()
        }
        uiState.update { it.copy(selectedClipIds = ids) }
    }

    fun selectAllInsideCycle() {
        val snap = uiState.value.activeSnapshot ?: return
        val s = snap.project.loopStartBeat
        val e = snap.project.loopEndBeat
        val ids = snap.tracks.flatMap { it.clips }
            .filter { it.clip.startBeat < e && it.clip.effectiveEndBeat > s }
            .map { it.clip.id }.toSet()
        uiState.update { it.copy(selectedClipIds = ids, selectedClipId = ids.firstOrNull()) }
    }

    fun selectAllRegionsInProject() {
        val snap = uiState.value.activeSnapshot ?: return
        val ids = snap.tracks.flatMap { it.clips }.map { it.clip.id }.toSet()
        uiState.update { it.copy(selectedClipIds = ids, selectedClipId = ids.firstOrNull()) }
    }

    fun copySelectedRegions(cut: Boolean = false) {
        val selected = uiState.value.selectedClips
        if (selected.isEmpty()) return
        val copied = selected.map { CopiedClipData(it.clip, it.notes) }
        uiState.update { it.copy(clipClipboard = copied) }
        if (cut) {
            scope.launch {
                saveUndoSnapshot()
                selected.forEach { repository.deleteClip(it.clip.id) }
                uiState.update { it.copy(selectedClipIds = emptySet(), selectedClipId = null) }
            }
            showToast("Вырезано регионов: ${selected.size}")
        } else {
            showToast("Скопировано регионов: ${selected.size}")
        }
    }

    fun pasteRegions(targetTrackId: Long?, targetBeat: Double?) {
        val clipboard = uiState.value.clipClipboard
        if (clipboard.isEmpty()) {
            showToast("Буфер обмена пуст")
            return
        }
        val minStart = clipboard.minOf { it.clip.startBeat }
        val delta = targetBeat?.let { it - minStart } ?: 0.0
        scope.launch {
            saveUndoSnapshot()
            val newIds = mutableSetOf<Long>()
            for (item in clipboard) {
                val trackId = if (clipboard.size == 1 && targetTrackId != null) targetTrackId else item.clip.trackId
                val newId = repository.addClip(
                    item.clip.copy(
                        id = 0,
                        trackId = trackId,
                        startBeat = (item.clip.startBeat + delta).coerceAtLeast(0.0)
                    )
                )
                if (item.notes.isNotEmpty()) repository.replaceClipNotes(newId, item.notes)
                newIds.add(newId)
            }
            uiState.update { it.copy(selectedClipIds = newIds, selectedClipId = newIds.firstOrNull()) }
            showToast("Вставлено регионов: ${newIds.size}")
        }
    }

    // ======================== MOVE, SHUFFLE, TRIM, LOOP, REPEAT, STRETCH (pp. 138-144) ========================

    fun moveSelectedRegionsToPlayhead() {
        val selected = uiState.value.selectedClips
        if (selected.isEmpty()) return
        val minStart = selected.minOf { it.clip.startBeat }
        val delta = audioEngine.playheadBeat.value - minStart
        scope.launch {
            saveUndoSnapshot()
            repository.updateClips(
                selected.filter { !it.clip.isPositionLocked }.map {
                    it.clip.copy(startBeat = (it.clip.startBeat + delta).coerceAtLeast(0.0))
                }
            )
        }
    }

    fun shuffleRegions(shuffleLeft: Boolean) {
        val snap = uiState.value.activeSnapshot ?: return
        val selectedIds = uiState.value.selectedClips.map { it.clip.id }.toSet()
        if (selectedIds.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            val updates = mutableListOf<MidiClipEntity>()
            for (tw in snap.tracks) {
                val sorted = tw.clips.map { it.clip }.sortedBy { it.startBeat }.toMutableList()
                if (shuffleLeft) {
                    var prevEnd = 0.0
                    for (i in sorted.indices) {
                        val c = sorted[i]
                        if (c.id in selectedIds && !c.isPositionLocked) {
                            val moved = c.copy(startBeat = prevEnd)
                            sorted[i] = moved
                            updates.add(moved)
                            prevEnd = moved.effectiveEndBeat
                        } else {
                            prevEnd = c.effectiveEndBeat
                        }
                    }
                } else {
                    for (i in sorted.indices.reversed()) {
                        val c = sorted[i]
                        val nextStart = sorted.getOrNull(i + 1)?.startBeat ?: continue
                        if (c.id in selectedIds && !c.isPositionLocked) {
                            val newStart = (nextStart - (c.effectiveEndBeat - c.startBeat)).coerceAtLeast(0.0)
                            val moved = c.copy(startBeat = newStart)
                            sorted[i] = moved
                            updates.add(moved)
                        }
                    }
                }
            }
            if (updates.isNotEmpty()) repository.updateClips(updates)
            showToast(if (shuffleLeft) "Пробелы слева убраны (Shuffle Left)" else "Сдвинуто вправо (Shuffle Right)")
        }
    }

    fun trimSelectedRegion(mode: String) {
        val snap = uiState.value.activeSnapshot ?: return
        val cw = uiState.value.selectedClipWithTrack ?: return
        val clip = cw.second.clip
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        val locStart = snap.project.loopStartBeat
        val locEnd = snap.project.loopEndBeat

        val updated = when (mode) {
            "START_TO_BAR" -> {
                val barStart = floor(clip.startBeat / barLen) * barLen
                val diff = clip.startBeat - barStart
                clip.copy(startBeat = barStart, lengthBeats = (clip.lengthBeats + diff).coerceAtLeast(0.25))
            }
            "END_TO_NEXT" -> {
                val next = cw.first.clips.map { it.clip }.filter { it.startBeat > clip.startBeat }.minByOrNull { it.startBeat }
                if (next != null) clip.copy(lengthBeats = (next.startBeat - clip.startBeat).coerceAtLeast(0.25)) else clip
            }
            "FILL_LOCATORS" -> clip.copy(startBeat = locStart, lengthBeats = (locEnd - locStart).coerceAtLeast(0.25))
            "CROP_LOCATORS" -> {
                val newStart = maxOf(clip.startBeat, locStart)
                val newEnd = minOf(clip.startBeat + clip.lengthBeats, locEnd)
                if (newEnd > newStart) clip.copy(startBeat = newStart, lengthBeats = newEnd - newStart) else clip
            }
            else -> clip
        }
        scope.launch {
            saveUndoSnapshot()
            repository.updateClip(updated)
        }
    }

    fun repeatSelectedRegions() {
        val selected = uiState.value.selectedClips
        if (selected.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            val newIds = mutableSetOf<Long>()
            for (cw in selected) {
                val targetBeat = cw.clip.effectiveEndBeat
                val newId = repository.duplicateClip(cw.clip, targetBeat)
                newIds.add(newId)
            }
            uiState.update { it.copy(selectedClipIds = newIds, selectedClipId = newIds.firstOrNull()) }
            showToast("Повторено регионов: ${newIds.size}")
        }
    }

    fun timeStretchClip(clipId: Long, newLengthBeats: Double) {
        val snap = uiState.value.activeSnapshot ?: return
        val cw = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId } ?: return
        val oldLen = cw.clip.lengthBeats.coerceAtLeast(0.25)
        val clampedNew = newLengthBeats.coerceIn(0.5, 64.0)
        val ratio = clampedNew / oldLen
        scope.launch {
            saveUndoSnapshot()
            if (cw.clip.regionTypeEnum == DefaultRegionType.AUDIO) {
                val newSpeed = (cw.clip.playbackSpeed / ratio.toFloat()).coerceIn(0.25f, 4f)
                repository.updateClip(cw.clip.copy(lengthBeats = clampedNew, playbackSpeed = newSpeed))
            } else {
                repository.updateClip(cw.clip.copy(lengthBeats = clampedNew))
                val stretched = cw.notes.map {
                    it.copy(
                        startBeat = it.startBeat * ratio,
                        durationBeats = (it.durationBeats * ratio).coerceAtLeast(0.0625)
                    )
                }
                repository.replaceClipNotes(clipId, stretched)
            }
        }
    }

    // ======================== SPLIT, JOIN & CYCLE SECTION EDITS (pp. 134, 142-144) ========================

    fun requestSplitClip(clipId: Long, splitBeatGlobal: Double) {
        val snap = uiState.value.activeSnapshot ?: return
        val cw = snap.tracks.flatMap { it.clips }.firstOrNull { it.clip.id == clipId } ?: return
        val localSplit = splitBeatGlobal - cw.clip.startBeat
        if (localSplit <= 0.125 || localSplit >= cw.clip.lengthBeats - 0.125) return
        val hasOverlappingNotes = cw.clip.regionTypeEnum != DefaultRegionType.AUDIO &&
            cw.notes.any { it.startBeat < localSplit && (it.startBeat + it.durationBeats) > localSplit }
        if (hasOverlappingNotes) {
            uiState.update { it.copy(pendingSplitRequest = PendingSplitRequest(clipId, splitBeatGlobal)) }
        } else {
            executeSplitClip(clipId, splitBeatGlobal, "SHORTEN")
        }
    }

    fun executeSplitClip(clipId: Long, splitBeatGlobal: Double, overlapMode: String) {
        uiState.update { it.copy(pendingSplitRequest = null) }
        scope.launch {
            val clip = repository.getClipById(clipId) ?: return@launch
            saveUndoSnapshot()
            val rightId = repository.splitClipWithOverlapMode(clip, splitBeatGlobal, overlapMode)
            if (rightId != null) {
                uiState.update { it.copy(selectedClipId = rightId, selectedClipIds = setOf(rightId)) }
                showToast("Регион разрезан")
            }
        }
    }

    fun splitAllUnderPlayhead() {
        val snap = uiState.value.activeSnapshot ?: return
        val beat = audioEngine.playheadBeat.value
        val targets = snap.tracks.flatMap { it.clips }.filter {
            beat > it.clip.startBeat + 0.125 && beat < it.clip.startBeat + it.clip.lengthBeats - 0.125
        }
        if (targets.isEmpty()) {
            showToast("Под playhead нет регионов для разреза")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            targets.forEach { repository.splitClipWithOverlapMode(it.clip, beat, "SHORTEN") }
            showToast("Разрезано регионов под playhead: ${targets.size}")
        }
    }

    fun splitSelectedByLocators() {
        val snap = uiState.value.activeSnapshot ?: return
        val cw = uiState.value.selectedClipWithTrack?.second ?: return
        val cStart = snap.project.loopStartBeat
        val cEnd = snap.project.loopEndBeat
        scope.launch {
            saveUndoSnapshot()
            var target = cw.clip
            if (cEnd > target.startBeat + 0.125 && cEnd < target.startBeat + target.lengthBeats - 0.125) {
                repository.splitClipWithOverlapMode(target, cEnd, "SHORTEN")
                target = repository.getClipById(target.id) ?: return@launch
            }
            if (cStart > target.startBeat + 0.125 && cStart < target.startBeat + target.lengthBeats - 0.125) {
                repository.splitClipWithOverlapMode(target, cStart, "SHORTEN")
            }
            showToast("Регион разрезан по локаторам цикла")
        }
    }

    fun joinSelectedRegions() {
        val selected = uiState.value.selectedClips.sortedBy { it.clip.startBeat }
        if (selected.size < 2) {
            showToast("Выберите минимум 2 региона для объединения (Join)")
            return
        }
        val first = selected.first().clip
        val minStart = selected.minOf { it.clip.startBeat }
        val maxEnd = selected.maxOf { it.clip.effectiveEndBeat }
        scope.launch {
            saveUndoSnapshot()
            val mergedNotes = selected.flatMap { cw ->
                cw.notes.map { n ->
                    n.copy(id = 0, clipId = first.id, startBeat = (cw.clip.startBeat - minStart) + n.startBeat)
                }
            }
            repository.updateClip(first.copy(startBeat = minStart, lengthBeats = (maxEnd - minStart).coerceAtLeast(0.5)))
            repository.replaceClipNotes(first.id, mergedNotes)
            selected.drop(1).forEach { repository.deleteClip(it.clip.id) }
            uiState.update { it.copy(selectedClipIds = setOf(first.id), selectedClipId = first.id) }
            showToast("Объединено регионов: ${selected.size}")
        }
    }

    fun cycleSectionOperation(op: String) {
        val snap = uiState.value.activeSnapshot ?: return
        val cStart = snap.project.loopStartBeat
        val cEnd = snap.project.loopEndBeat
        val cLen = (cEnd - cStart).coerceAtLeast(1.0)
        scope.launch {
            saveUndoSnapshot()
            when (op) {
                "INSERT_SILENCE" -> {
                    val toShift = snap.tracks.flatMap { it.clips }.map { it.clip }.filter { it.startBeat >= cStart }
                    repository.updateClips(toShift.map { it.copy(startBeat = it.startBeat + cLen) })
                    showToast("Вставлена тишина в зоне цикла (${cLen.toInt()} долей)")
                }
                "REPEAT_CYCLE" -> {
                    val inside = snap.tracks.flatMap { it.clips }.filter { it.clip.startBeat >= cStart && it.clip.startBeat < cEnd }
                    for (cw in inside) {
                        repository.duplicateClip(cw.clip, cw.clip.startBeat + cLen)
                    }
                    showToast("Секция цикла повторена (${inside.size} рег.)")
                }
                "COPY_CYCLE", "CUT_CYCLE" -> {
                    val inside = snap.tracks.flatMap { it.clips }.filter { it.clip.startBeat >= cStart && it.clip.startBeat < cEnd }
                    uiState.update { it.copy(clipClipboard = inside.map { c -> CopiedClipData(c.clip, c.notes) }) }
                    if (op == "CUT_CYCLE") {
                        inside.forEach { repository.deleteClip(it.clip.id) }
                        showToast("Вырезано регионов в цикле: ${inside.size}")
                    } else {
                        showToast("Скопировано регионов в цикле: ${inside.size}")
                    }
                }
            }
        }
    }

    // ======================== CONVERT, CREATE, RENAME & COLOR (pp. 144-150) ========================

    fun createEmptyRegionOnTrack(trackId: Long, beat: Double, type: DefaultRegionType) {
        val snap = uiState.value.activeSnapshot ?: return
        val track = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        val barLen = snap.project.timeSigNumerator.coerceIn(2, 12).toDouble()
        scope.launch {
            saveUndoSnapshot()
            val clipId = repository.addClip(
                MidiClipEntity(
                    trackId = trackId,
                    name = when (type) {
                        DefaultRegionType.PATTERN -> "${track.name} Pattern"
                        DefaultRegionType.SESSION_PLAYER -> "Pattern Generator"
                        else -> "${track.name} Region"
                    },
                    startBeat = beat.coerceAtLeast(0.0),
                    lengthBeats = barLen * 2,
                    regionType = type.name,
                    pitchSource = if (type == DefaultRegionType.SESSION_PLAYER) PitchSourceMode.CHORD_TRACK.name else PitchSourceMode.OFF.name
                )
            )
            if (type == DefaultRegionType.SESSION_PLAYER) {
                val notes = ChordAnalyzer.generateSessionPlayerNotes(
                    clipId = clipId,
                    clipStartBeat = beat,
                    clipLengthBeats = barLen * 2,
                    chords = snap.chords,
                    isBassInstrument = track.iconKey == TrackIconType.BASS.key,
                    isDrumInstrument = track.isDrumTrack
                )
                repository.replaceClipNotes(clipId, notes)
            }
            uiState.update { it.copy(selectedClipId = clipId, selectedClipIds = setOf(clipId), inspectorLevel = InspectorLevel.REGION) }
        }
    }

    fun separateMidiRegionByNotePitch(clipId: Long) {
        val snap = uiState.value.activeSnapshot ?: return
        val tw = snap.tracks.firstOrNull { t -> t.clips.any { it.clip.id == clipId } } ?: return
        val cw = tw.clips.firstOrNull { it.clip.id == clipId } ?: return
        val byPitch = cw.notes.groupBy { it.pitch }.toSortedMap()
        if (byPitch.size <= 1) {
            showToast("В регионе только одна высота ноты")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            val maxOrder = snap.tracks.maxOfOrNull { it.track.orderIndex } ?: 0
            var offset = 1
            byPitch.forEach { (pitch, notes) ->
                val noteLabel = "${com.example.data.MUSICAL_KEY_ROOTS[pitch % 12]}${(pitch / 12) - 1}"
                val newTrackId = repository.addTrack(
                    tw.track.copy(id = 0, orderIndex = maxOrder + offset++, name = "${tw.track.name} ($noteLabel)")
                )
                val newClipId = repository.addClip(cw.clip.copy(id = 0, trackId = newTrackId, name = "${cw.clip.name} $noteLabel"))
                repository.replaceClipNotes(newClipId, notes)
            }
            repository.updateClip(cw.clip.copy(isMuted = true))
            showToast("Регион разделён по нотам на ${byPitch.size} дорожек")
        }
    }

    fun convertSelectedRegionType(targetType: DefaultRegionType) {
        val snap = uiState.value.activeSnapshot ?: return
        val pair = uiState.value.selectedClipWithTrack ?: return
        val clip = pair.second.clip
        scope.launch {
            saveUndoSnapshot()
            repository.updateClip(
                clip.copy(
                    regionType = targetType.name,
                    pitchSource = if (targetType == DefaultRegionType.SESSION_PLAYER) PitchSourceMode.CHORD_TRACK.name else clip.pitchSource
                )
            )
            if (targetType == DefaultRegionType.SESSION_PLAYER) {
                val notes = ChordAnalyzer.generateSessionPlayerNotes(
                    clipId = clip.id,
                    clipStartBeat = clip.startBeat,
                    clipLengthBeats = clip.lengthBeats,
                    chords = snap.chords,
                    isBassInstrument = pair.first.track.iconKey == TrackIconType.BASS.key,
                    isDrumInstrument = pair.first.track.isDrumTrack
                )
                repository.replaceClipNotes(clip.id, notes)
            }
            showToast("Конвертировано в ${targetType.label}")
        }
    }

    fun renameSelectedRegionsWithAutoNumbering(newName: String) {
        val selected = uiState.value.selectedClips.sortedBy { it.clip.startBeat }
        if (selected.isEmpty() || newName.isBlank()) return
        val trimmed = newName.trim()
        val match = Regex("^(.*?)(\\d+)$").find(trimmed)
        scope.launch {
            saveUndoSnapshot()
            val updates = selected.mapIndexed { idx, cw ->
                val computed = if (selected.size > 1 && match != null) {
                    val prefix = match.groupValues[1]
                    val numStr = match.groupValues[2]
                    val startNum = numStr.toIntOrNull() ?: 1
                    "$prefix${(startNum + idx).toString().padStart(numStr.length, '0')}"
                } else trimmed
                cw.clip.copy(name = computed)
            }
            repository.updateClips(updates)
        }
    }

    fun renameRegionsByTracks() {
        val snap = uiState.value.activeSnapshot ?: return
        val trackNames = snap.tracks.associate { it.track.id to it.track.name }
        val selected = uiState.value.selectedClips
        if (selected.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateClips(selected.map { cw -> cw.clip.copy(name = trackNames[cw.clip.trackId] ?: cw.clip.name) })
            showToast("Регионы переименованы по именам дорожек")
        }
    }

    fun colorRegionsByTracks() {
        val selected = uiState.value.selectedClips
        if (selected.isEmpty()) return
        scope.launch {
            saveUndoSnapshot()
            repository.updateClips(selected.map { it.clip.copy(colorIndex = null) })
            showToast("Цвет регионов привязан к дорожкам")
        }
    }

    // ======================== BOUNCE IN PLACE, NORMALIZE & STEM SPLITTER (pp. 145-147, 165-167) ========================

    fun bounceSelectedRegionsInPlace(
        name: String,
        newTrack: Boolean,
        sourceBehavior: String, // "MUTE", "DELETE", "LEAVE"
        includeEffects: Boolean,
        includeTail: Boolean,
        normalizeMode: NormalizeMode,
        includeVolumePanAutomation: Boolean = true
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val pair = uiState.value.selectedClipWithTrack ?: return
        val clip = pair.second.clip
        val graph = AudioGraphSnapshot.fromProjectSnapshot(snap)
        val rawTrackSpec = graph.tracks.firstOrNull { it.trackId == pair.first.track.id } ?: return
        val trackSpec = if (includeVolumePanAutomation) {
            rawTrackSpec
        } else {
            rawTrackSpec.copy(
                automationCurves = rawTrackSpec.automationCurves.filterNot {
                    it.parameterId == com.example.data.AutomationParams.VOLUME ||
                        it.parameterId == com.example.data.AutomationParams.PAN
                }
            )
        }

        scope.launch {
            saveUndoSnapshot()
            val wavPath = clipStore.bounceTrackRangeToWav(
                baseName = name.ifBlank { "${clip.name}_bip" },
                trackSpec = trackSpec,
                bpm = snap.project.bpm,
                startBeat = clip.startBeat,
                lengthBeats = clip.lengthBeats,
                includeEffects = includeEffects,
                includeTail = includeTail,
                normalizeMode = normalizeMode
            )
            val targetTrackId = if (newTrack || !pair.first.track.isAudioTrack) {
                val maxOrder = snap.tracks.maxOfOrNull { it.track.orderIndex } ?: 0
                repository.addTrack(
                    TrackEntity(
                        projectId = snap.project.id,
                        orderIndex = maxOrder + 1,
                        name = name.ifBlank { "${clip.name}_bip" },
                        colorIndex = 0,
                        iconKey = TrackIconType.MIC.key,
                        defaultRegionType = DefaultRegionType.AUDIO.name,
                        volume = 0.85f
                    )
                )
            } else {
                pair.first.track.id
            }

            val newClipId = repository.addClip(
                MidiClipEntity(
                    trackId = targetTrackId,
                    name = name.ifBlank { "${clip.name}_bip" },
                    startBeat = clip.startBeat,
                    lengthBeats = clip.lengthBeats,
                    regionType = DefaultRegionType.AUDIO.name,
                    audioFilePath = wavPath
                )
            )
            when (sourceBehavior) {
                "MUTE" -> repository.updateClip(clip.copy(isMuted = true))
                "DELETE" -> repository.deleteClip(clip.id)
            }
            uiState.update {
                it.copy(
                    showBounceInPlaceDialog = false,
                    selectedClipId = newClipId,
                    selectedClipIds = setOf(newClipId),
                    selectedTrackId = targetTrackId
                )
            }
            showToast("Bounce in Place завершён: $name")
        }
    }

    fun normalizeSelectedAudioRegions(useLoudness: Boolean, targetLevel: Float, processEqually: Boolean) {
        val selected = uiState.value.selectedClips.filter { !it.clip.audioFilePath.isNullOrBlank() }
        if (selected.isEmpty()) {
            showToast("Выберите аудио-регион для нормализации")
            return
        }
        scope.launch {
            saveUndoSnapshot()
            val gains = selected.map { cw ->
                cw.clip to clipStore.computeNormalizationGainDb(cw.clip.audioFilePath!!, useLoudness, targetLevel)
            }
            val updates = if (processEqually) {
                val commonGain = gains.minOf { it.second }
                gains.map { (clip, _) -> clip.copy(gainDb = commonGain) }
            } else {
                gains.map { (clip, g) -> clip.copy(gainDb = g) }
            }
            repository.updateClips(updates)
            uiState.update { it.copy(showNormalizeGainDialog = false) }
            showToast("Нормализация применена (${if (useLoudness) "${targetLevel.toInt()} LUFS" else "${targetLevel.toInt()} dB"})")
        }
    }
}
