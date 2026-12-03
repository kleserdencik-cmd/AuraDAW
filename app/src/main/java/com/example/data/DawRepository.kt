package com.example.data

import com.example.plugins.AuraPluginIds
import com.example.plugins.PluginParamsJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class DawRepository(private val dao: DawDao) {

    val allProjects: Flow<List<ProjectEntity>> = dao.observeProjects()
    val customPatches: Flow<List<CustomPatchEntity>> = dao.observeCustomPatches()
    val browserFavorites: Flow<List<BrowserFavoriteEntity>> = dao.observeBrowserFavorites()
    val sampleFolders: Flow<List<SampleFolderEntity>> = dao.observeSampleFolders()

    fun observeProjectSnapshot(projectId: Long): Flow<ProjectSnapshot?> {
        val coreFlow = combine(
            dao.observeProject(projectId),
            dao.observeTracksForProject(projectId),
            dao.observeClipsForProject(projectId),
            dao.observeNotesForProject(projectId),
            dao.observeEffectsForProject(projectId)
        ) { project, tracks, clips, notes, effects ->
            if (project == null) return@combine null
            val notesByClip = notes.groupBy { it.clipId }
            val clipsByTrack = clips.groupBy { it.trackId }
            val effectsByTrack = effects.groupBy { it.trackId }

            val detailedTracks = tracks.map { track ->
                val trackClips = clipsByTrack[track.id].orEmpty().map { clip ->
                    ClipWithNotes(clip = clip, notes = notesByClip[clip.id].orEmpty())
                }
                TrackWithDetails(
                    track = track,
                    clips = trackClips,
                    effects = effectsByTrack[track.id].orEmpty().sortedBy { it.slotIndex }
                )
            }
            ProjectSnapshot(project = project, tracks = detailedTracks)
        }
        val midFlow = combine(
            coreFlow,
            dao.observeChordsForProject(projectId),
            dao.observeLiveLoopCells(projectId),
            dao.observeLiveLoopScenes(projectId)
        ) { snap, chords, cells, scenes ->
            snap?.copy(chords = chords, liveLoopCells = cells, liveLoopScenes = scenes)
        }
        val extraFlow = combine(
            dao.observeAutomationLanes(projectId),
            dao.observeAuxBuses(projectId),
            dao.observeGlobalMarkers(projectId),
            dao.observeGlobalTimeSignatures(projectId)
        ) { lanes, aux, markers, timeSigs ->
            V6SnapshotExtras(lanes, aux, markers, timeSigs)
        }
        return combine(midFlow, extraFlow) { snap, ex ->
            snap?.copy(
                automationLanes = ex.lanes,
                auxBuses = ex.auxBuses,
                markers = ex.markers,
                timeSignatures = ex.timeSignatures
            )
        }
    }

    private data class V6SnapshotExtras(
        val lanes: List<TrackAutomationLaneEntity>,
        val auxBuses: List<AuxBusEntity>,
        val markers: List<GlobalMarkerEntity>,
        val timeSignatures: List<GlobalTimeSignatureEntity>
    )

    suspend fun ensureInitialProject(): Long {
        val existing = dao.getMostRecentProject()
        if (existing != null) return existing.id
        return createDemoProject("Neon Sketch")
    }

    suspend fun createEmptyProject(
        name: String,
        bpm: Double = 120.0,
        timeSigNumerator: Int = 4,
        timeSigDenominator: Int = 4,
        keyRoot: Int = 0,
        keyIsMinor: Boolean = false,
        sampleRate: Int = 44100
    ): Long {
        val beatsPerBar = timeSigNumerator.coerceIn(2, 12)
        val projectId = dao.insertProject(
            ProjectEntity(
                name = name,
                bpm = bpm.coerceIn(40.0, 240.0),
                timeSigNumerator = beatsPerBar,
                timeSigDenominator = timeSigDenominator,
                keyRoot = keyRoot.coerceIn(0, 11),
                keyIsMinor = keyIsMinor,
                sampleRate = sampleRate,
                projectEndBars = 32,
                loopStartBeat = 0.0,
                loopEndBeat = (beatsPerBar * 4).toDouble(),
                isLoopEnabled = true
            )
        )
        val synthTrackId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 0,
                name = "Aura Init",
                colorIndex = 0,
                iconKey = TrackIconType.SYNTH.key,
                instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(
                    mapOf("wave" to 0.0f, "cutoff" to 0.72f, "attack" to 0.04f, "release" to 0.28f)
                )
            )
        )
        dao.insertClip(
            MidiClipEntity(
                trackId = synthTrackId,
                name = "Intro Clip",
                startBeat = 0.0,
                lengthBeats = (beatsPerBar * 2).toDouble()
            )
        )
        dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 1,
                name = "Basic Drums",
                colorIndex = 2,
                iconKey = TrackIconType.DRUMS.key,
                instrumentPluginId = AuraPluginIds.DRUMS_BASIC,
                volume = 0.85f
            )
        )
        return projectId
    }

    suspend fun createDemoProject(name: String = "Neon Sketch"): Long {
        val projectId = dao.insertProject(
            ProjectEntity(
                name = name,
                bpm = 120.0,
                timeSigNumerator = 4,
                timeSigDenominator = 4,
                loopStartBeat = 0.0,
                loopEndBeat = 16.0,
                isLoopEnabled = true,
                isMetronomeEnabled = false,
                masterVolume = 0.85f
            )
        )

        // Track 1: Basic Drum Machine
        val drumTrackId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 0,
                name = "Drums 808",
                colorIndex = 2,
                iconKey = TrackIconType.DRUMS.key,
                instrumentPluginId = AuraPluginIds.DRUMS_BASIC,
                instrumentParamsJson = PluginParamsJson.serialize(
                    mapOf("punch" to 0.65f, "tone" to 0.55f, "decay" to 0.48f, "level" to 0.88f)
                ),
                instrumentPresetId = "drums_punch",
                volume = 0.88f,
                pan = 0f
            )
        )
        dao.insertEffect(
            TrackEffectEntity(
                trackId = drumTrackId,
                slotIndex = 0,
                pluginId = AuraPluginIds.COMPRESSOR,
                isBypassed = false,
                paramsJson = PluginParamsJson.serialize(
                    mapOf("threshold" to 0.48f, "ratio" to 0.55f, "makeup" to 0.42f)
                )
            )
        )
        val drumClipId = dao.insertClip(
            MidiClipEntity(
                trackId = drumTrackId,
                name = "Main Groove",
                startBeat = 0.0,
                lengthBeats = 16.0
            )
        )
        val drumNotes = buildList {
            for (bar in 0 until 4) {
                val base = bar * 4.0
                // Kick (36)
                add(MidiNoteEntity(clipId = drumClipId, pitch = 36, startBeat = base + 0.0, durationBeats = 0.25, velocity = 118))
                add(MidiNoteEntity(clipId = drumClipId, pitch = 36, startBeat = base + 1.5, durationBeats = 0.25, velocity = 104))
                add(MidiNoteEntity(clipId = drumClipId, pitch = 36, startBeat = base + 2.0, durationBeats = 0.25, velocity = 115))
                if (bar == 3) {
                    add(MidiNoteEntity(clipId = drumClipId, pitch = 36, startBeat = base + 3.5, durationBeats = 0.25, velocity = 108))
                }
                // Snare (38)
                add(MidiNoteEntity(clipId = drumClipId, pitch = 38, startBeat = base + 1.0, durationBeats = 0.25, velocity = 112))
                add(MidiNoteEntity(clipId = drumClipId, pitch = 38, startBeat = base + 3.0, durationBeats = 0.25, velocity = 116))
                // Clap accent (39)
                if (bar % 2 == 1) {
                    add(MidiNoteEntity(clipId = drumClipId, pitch = 39, startBeat = base + 3.0, durationBeats = 0.25, velocity = 92))
                }
                // Hi-hats (42 closed, 46 open)
                for (step in 0 until 8) {
                    val isOpen = (bar % 2 == 1 && step == 7)
                    val pitch = if (isOpen) 46 else 42
                    val vel = if (step % 2 == 0) 96 else 64
                    add(MidiNoteEntity(clipId = drumClipId, pitch = pitch, startBeat = base + step * 0.5, durationBeats = 0.25, velocity = vel))
                }
            }
        }
        dao.insertNotes(drumNotes)

        // Track 2: Sub Bass (Aura Init - Clean Bass preset)
        val bassTrackId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 1,
                name = "Sub Pulse",
                colorIndex = 3,
                iconKey = TrackIconType.BASS.key,
                instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(
                    mapOf("wave" to 0.35f, "cutoff" to 0.38f, "attack" to 0.02f, "release" to 0.22f)
                ),
                instrumentPresetId = "init_bass",
                volume = 0.80f,
                pan = 0f
            )
        )
        dao.insertEffect(
            TrackEffectEntity(
                trackId = bassTrackId,
                slotIndex = 0,
                pluginId = AuraPluginIds.CHROMA_GLOW,
                isBypassed = false,
                paramsJson = PluginParamsJson.serialize(
                    mapOf("mode" to 0.28f, "drive" to 0.52f, "mix" to 0.35f)
                )
            )
        )
        val bassClipId = dao.insertClip(
            MidiClipEntity(
                trackId = bassTrackId,
                name = "Bassline Am",
                startBeat = 0.0,
                lengthBeats = 16.0
            )
        )
        val bassRoots = listOf(45, 41, 43, 40) // A2, F2, G2, E2
        val bassNotes = buildList {
            bassRoots.forEachIndexed { bar, root ->
                val base = bar * 4.0
                add(MidiNoteEntity(clipId = bassClipId, pitch = root, startBeat = base + 0.0, durationBeats = 1.25, velocity = 112))
                add(MidiNoteEntity(clipId = bassClipId, pitch = root, startBeat = base + 1.5, durationBeats = 0.45, velocity = 98))
                add(MidiNoteEntity(clipId = bassClipId, pitch = root + 12, startBeat = base + 2.0, durationBeats = 0.75, velocity = 94))
                add(MidiNoteEntity(clipId = bassClipId, pitch = root, startBeat = base + 3.0, durationBeats = 0.75, velocity = 105))
            }
        }
        dao.insertNotes(bassNotes)

        // Track 3: Warm Pad Chords (Aura Init - Soft Pad preset)
        val synthTrackId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 2,
                name = "Neon Pad",
                colorIndex = 0,
                iconKey = TrackIconType.SYNTH.key,
                instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(
                    mapOf("wave" to 0.68f, "cutoff" to 0.56f, "attack" to 0.16f, "release" to 0.52f)
                ),
                instrumentPresetId = "init_pad",
                volume = 0.66f,
                pan = -0.18f
            )
        )
        dao.insertEffect(
            TrackEffectEntity(
                trackId = synthTrackId,
                slotIndex = 0,
                pluginId = AuraPluginIds.STUDIO_REVERB,
                isBypassed = false,
                paramsJson = PluginParamsJson.serialize(
                    mapOf("room" to 0.68f, "damp" to 0.40f, "mix" to 0.30f)
                )
            )
        )
        val synthClip1 = dao.insertClip(
            MidiClipEntity(
                trackId = synthTrackId,
                name = "Chords A",
                startBeat = 0.0,
                lengthBeats = 8.0
            )
        )
        val synthClip2 = dao.insertClip(
            MidiClipEntity(
                trackId = synthTrackId,
                name = "Chords B",
                startBeat = 8.0,
                lengthBeats = 8.0
            )
        )
        val chordsA = listOf(
            // Am7 (bar 1)
            listOf(57, 60, 64, 67) to 0.0,
            // Fmaj7 (bar 2)
            listOf(53, 57, 60, 64) to 4.0
        )
        dao.insertNotes(chordsA.flatMap { (pitches, start) ->
            pitches.map { p ->
                MidiNoteEntity(clipId = synthClip1, pitch = p, startBeat = start, durationBeats = 3.75, velocity = 82)
            }
        })
        val chordsB = listOf(
            // G6 (bar 3)
            listOf(55, 59, 62, 64) to 0.0,
            // Em7 (bar 4)
            listOf(52, 55, 59, 62) to 4.0
        )
        dao.insertNotes(chordsB.flatMap { (pitches, start) ->
            pitches.map { p ->
                MidiNoteEntity(clipId = synthClip2, pitch = p, startBeat = start, durationBeats = 3.75, velocity = 84)
            }
        })

        // Track 4: Pluck Keys Arp (Aura Init - Pluck preset)
        val fmTrackId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = 3,
                name = "Neon Pluck Arp",
                colorIndex = 5,
                iconKey = TrackIconType.KEYS.key,
                instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(
                    mapOf("wave" to 0.0f, "cutoff" to 0.78f, "attack" to 0.01f, "release" to 0.34f)
                ),
                instrumentPresetId = "init_pluck",
                volume = 0.68f,
                pan = 0.22f
            )
        )
        dao.insertEffect(
            TrackEffectEntity(
                trackId = fmTrackId,
                slotIndex = 0,
                pluginId = AuraPluginIds.TAPE_DELAY,
                isBypassed = false,
                paramsJson = PluginParamsJson.serialize(
                    mapOf("time" to 0.375f, "feedback" to 0.38f, "wet" to 0.28f)
                )
            )
        )
        val fmClipId = dao.insertClip(
            MidiClipEntity(
                trackId = fmTrackId,
                name = "Neon Melody",
                startBeat = 0.0,
                lengthBeats = 16.0
            )
        )
        val arpPattern = listOf(
            69 to 0.0, 72 to 0.5, 76 to 1.0, 79 to 1.5, 76 to 2.5, 72 to 3.0,
            69 to 4.0, 72 to 4.5, 77 to 5.0, 76 to 6.0, 72 to 7.0,
            71 to 8.0, 74 to 8.5, 79 to 9.0, 76 to 10.0, 74 to 11.0,
            71 to 12.0, 74 to 12.5, 76 to 13.0, 79 to 14.0, 76 to 15.0
        )
        dao.insertNotes(arpPattern.mapIndexed { idx, (pitch, beat) ->
            MidiNoteEntity(
                clipId = fmClipId,
                pitch = pitch,
                startBeat = beat,
                durationBeats = 0.45,
                velocity = if (idx % 3 == 0) 104 else 82
            )
        })

        return projectId
    }

    suspend fun duplicateProject(sourceId: Long, newName: String): Long {
        val src = dao.getProjectById(sourceId) ?: dao.getMostRecentProject()
        val tracks = dao.getTracksForProject(sourceId)
        val newProjId = dao.insertProject(
            ProjectEntity(
                name = newName,
                bpm = src?.bpm ?: 120.0,
                timeSigNumerator = src?.timeSigNumerator ?: 4,
                timeSigDenominator = src?.timeSigDenominator ?: 4,
                keyRoot = src?.keyRoot ?: 0,
                keyIsMinor = src?.keyIsMinor ?: false,
                sampleRate = src?.sampleRate ?: 44100,
                projectEndBars = src?.projectEndBars ?: 32,
                loopStartBeat = src?.loopStartBeat ?: 0.0,
                loopEndBeat = src?.loopEndBeat ?: 16.0,
                isLoopEnabled = src?.isLoopEnabled ?: true,
                masterVolume = src?.masterVolume ?: 0.85f
            )
        )
        val trackIdMap = mutableMapOf<Long, Long>()
        for (track in tracks) {
            val newTrackId = dao.insertTrack(
                track.copy(id = 0, projectId = newProjId, stackParentId = null)
            )
            trackIdMap[track.id] = newTrackId
            dao.getEffectsForTrack(track.id).forEach { fx ->
                dao.insertEffect(fx.copy(id = 0, trackId = newTrackId))
            }
            for (clip in dao.getClipsForTrack(track.id)) {
                val newClipId = dao.insertClip(clip.copy(id = 0, trackId = newTrackId))
                val notes = dao.getNotesForClip(clip.id)
                dao.insertNotes(notes.map { it.copy(id = 0, clipId = newClipId) })
            }
        }
        tracks.filter { it.stackParentId != null }.forEach { old ->
            val newId = trackIdMap[old.id] ?: return@forEach
            val newParent = trackIdMap[old.stackParentId] ?: return@forEach
            dao.updateTrack(old.copy(id = newId, projectId = newProjId, stackParentId = newParent))
        }
        return newProjId
    }

    suspend fun getProjectSnapshotOnce(projectId: Long): ProjectSnapshot? {
        val project = dao.getProjectById(projectId) ?: return null
        val tracks = dao.getTracksForProject(projectId)
        val detailed = tracks.map { track ->
            val clips = dao.getClipsForTrack(track.id).map { clip ->
                ClipWithNotes(clip = clip, notes = dao.getNotesForClip(clip.id))
            }
            TrackWithDetails(track = track, clips = clips, effects = dao.getEffectsForTrack(track.id))
        }
        return ProjectSnapshot(
            project = project,
            tracks = detailed,
            chords = dao.getChordsForProject(projectId),
            liveLoopCells = dao.getLiveLoopCells(projectId),
            liveLoopScenes = dao.getLiveLoopScenes(projectId),
            automationLanes = dao.getAutomationLanes(projectId),
            auxBuses = dao.getAuxBuses(projectId),
            markers = dao.getGlobalMarkers(projectId),
            timeSignatures = dao.getGlobalTimeSignatures(projectId)
        )
    }

    suspend fun updateProject(project: ProjectEntity) =
        dao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))

    suspend fun deleteProject(projectId: Long) = dao.deleteProjectById(projectId)

    suspend fun addTrack(track: TrackEntity): Long = dao.insertTrack(track)
    suspend fun updateTrack(track: TrackEntity) = dao.updateTrack(track)
    suspend fun updateTracks(tracks: List<TrackEntity>) = dao.updateTracks(tracks)
    suspend fun deleteTrack(trackId: Long) = dao.deleteTrackById(trackId)

    suspend fun duplicateTrack(projectId: Long, sourceTrack: TrackEntity, withContent: Boolean): Long {
        val existing = dao.getTracksForProject(projectId).sortedBy { it.orderIndex }
        val insertIndex = (sourceTrack.orderIndex + 1).coerceAtMost(existing.size)
        val shifted = existing.map { t ->
            if (t.orderIndex >= insertIndex) t.copy(orderIndex = t.orderIndex + 1) else t
        }
        dao.updateTracks(shifted)
        val newTrackId = dao.insertTrack(
            sourceTrack.copy(
                id = 0,
                orderIndex = insertIndex,
                name = "${sourceTrack.name} Copy",
                isFrozen = false
            )
        )
        dao.getEffectsForTrack(sourceTrack.id).forEach { fx ->
            dao.insertEffect(fx.copy(id = 0, trackId = newTrackId))
        }
        if (withContent) {
            for (clip in dao.getClipsForTrack(sourceTrack.id)) {
                val newClipId = dao.insertClip(clip.copy(id = 0, trackId = newTrackId))
                val notes = dao.getNotesForClip(clip.id)
                dao.insertNotes(notes.map { it.copy(id = 0, clipId = newClipId) })
            }
            // Carry track automation when duplicating track with content (Guide p. 367)
            dao.getTrackAutomationLanes(sourceTrack.id).forEach { lane ->
                dao.upsertAutomationLane(lane.copy(id = 0, trackId = newTrackId))
            }
        }
        return newTrackId
    }

    suspend fun reorderTrack(projectId: Long, trackId: Long, moveUp: Boolean) {
        val sorted = dao.getTracksForProject(projectId).sortedBy { it.orderIndex }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == trackId }
        if (idx < 0) return
        val target = if (moveUp) idx - 1 else idx + 1
        if (target !in sorted.indices) return
        val item = sorted.removeAt(idx)
        sorted.add(target, item)
        dao.updateTracks(sorted.mapIndexed { i, t -> t.copy(orderIndex = i) })
    }

    suspend fun createTrackStack(
        projectId: Long,
        memberIds: List<Long>,
        stackType: TrackStackType
    ): Long? {
        if (memberIds.isEmpty()) return null
        val allTracks = dao.getTracksForProject(projectId).sortedBy { it.orderIndex }
        val members = allTracks.filter { it.id in memberIds && it.stackType == null }
        if (members.isEmpty()) return null
        val firstIndex = members.minOf { it.orderIndex }
        val masterName = if (stackType == TrackStackType.SUMMING) "Summing Stack" else "Folder Stack"
        val masterId = dao.insertTrack(
            TrackEntity(
                projectId = projectId,
                orderIndex = firstIndex,
                name = masterName,
                colorIndex = members.first().colorIndex,
                iconKey = TrackIconType.FX.key,
                stackType = stackType.name,
                isStackCollapsed = false,
                volume = 0.85f
            )
        )
        val persistedMaster = dao.getTracksForProject(projectId).first { it.id == masterId }
        val updatedMembers = members.map { it.copy(stackParentId = masterId) }
        val reordered = mutableListOf<TrackEntity>()
        val memberSet = members.map { it.id }.toSet()
        var insertedStack = false
        for (t in allTracks) {
            if (!insertedStack && t.orderIndex >= firstIndex) {
                reordered.add(persistedMaster)
                reordered.addAll(updatedMembers)
                insertedStack = true
            }
            if (t.id !in memberSet) reordered.add(t)
        }
        if (!insertedStack) {
            reordered.add(persistedMaster)
            reordered.addAll(updatedMembers)
        }
        dao.updateTracks(reordered.mapIndexed { i, t -> t.copy(orderIndex = i) })
        return masterId
    }

    suspend fun convertFolderToSummingStack(masterTrack: TrackEntity) {
        if (masterTrack.stackType == TrackStackType.FOLDER.name) {
            dao.updateTrack(
                masterTrack.copy(
                    stackType = TrackStackType.SUMMING.name,
                    name = if (masterTrack.name == "Folder Stack") "Summing Stack" else masterTrack.name
                )
            )
        }
    }

    suspend fun flattenTrackStack(projectId: Long, masterTrackId: Long) {
        val tracks = dao.getTracksForProject(projectId)
        val children = tracks.filter { it.stackParentId == masterTrackId }
        if (children.isNotEmpty()) {
            dao.updateTracks(children.map { it.copy(stackParentId = null) })
        }
        dao.deleteTrackById(masterTrackId)
        val remaining = dao.getTracksForProject(projectId).sortedBy { it.orderIndex }
        dao.updateTracks(remaining.mapIndexed { i, t -> t.copy(orderIndex = i) })
    }

    suspend fun saveCustomPatch(patch: CustomPatchEntity): Long = dao.insertCustomPatch(patch)
    suspend fun updateCustomPatch(patch: CustomPatchEntity) = dao.updateCustomPatch(patch)
    suspend fun deleteCustomPatch(id: Long) = dao.deleteCustomPatchById(id)

    suspend fun toggleBrowserFavorite(itemKey: String) {
        val existing = dao.getBrowserFavorite(itemKey)
        val derivedType = itemKey.substringBefore(":", "PATCH").uppercase()
        if (existing == null) {
            dao.upsertBrowserFavorite(
                BrowserFavoriteEntity(
                    itemId = itemKey,
                    itemType = derivedType,
                    isFavorite = true,
                    lastUsedAt = System.currentTimeMillis()
                )
            )
        } else {
            dao.upsertBrowserFavorite(existing.copy(isFavorite = !existing.isFavorite))
        }
    }

    suspend fun markBrowserItemUsed(itemKey: String) {
        val existing = dao.getBrowserFavorite(itemKey)
        val derivedType = existing?.itemType ?: itemKey.substringBefore(":", "PATCH").uppercase()
        dao.upsertBrowserFavorite(
            BrowserFavoriteEntity(
                itemId = itemKey,
                itemType = derivedType,
                isFavorite = existing?.isFavorite ?: false,
                lastUsedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun addSampleFolder(displayName: String, treeUri: String): Long =
        dao.insertSampleFolder(SampleFolderEntity(displayName = displayName, treeUri = treeUri))

    suspend fun deleteSampleFolder(id: Long) = dao.deleteSampleFolderById(id)

    suspend fun addClip(clip: MidiClipEntity): Long = dao.insertClip(clip)
    suspend fun updateClip(clip: MidiClipEntity) = dao.updateClip(clip)
    suspend fun deleteClip(clipId: Long) = dao.deleteClipById(clipId)

    suspend fun duplicateClip(clip: MidiClipEntity, targetStartBeat: Double): Long {
        val newClipId = dao.insertClip(
            clip.copy(id = 0, name = "${clip.name} Copy", startBeat = targetStartBeat)
        )
        val notes = dao.getNotesForClip(clip.id)
        dao.insertNotes(notes.map { it.copy(id = 0, clipId = newClipId) })
        return newClipId
    }

    suspend fun splitClip(clip: MidiClipEntity, splitBeatGlobal: Double): Long? {
        val localSplit = splitBeatGlobal - clip.startBeat
        if (localSplit <= 0.5 || localSplit >= clip.lengthBeats - 0.5) return null
        val notes = dao.getNotesForClip(clip.id)
        dao.updateClip(clip.copy(lengthBeats = localSplit))
        val rightClipId = dao.insertClip(
            clip.copy(
                id = 0,
                name = "${clip.name} II",
                startBeat = splitBeatGlobal,
                lengthBeats = clip.lengthBeats - localSplit
            )
        )
        val leftNotes = mutableListOf<MidiNoteEntity>()
        val rightNotes = mutableListOf<MidiNoteEntity>()
        for (note in notes) {
            if (note.startBeat < localSplit) {
                val clampedDur = (localSplit - note.startBeat).coerceAtMost(note.durationBeats)
                leftNotes.add(note.copy(durationBeats = clampedDur.coerceAtLeast(0.125)))
            } else {
                rightNotes.add(
                    note.copy(
                        id = 0,
                        clipId = rightClipId,
                        startBeat = note.startBeat - localSplit
                    )
                )
            }
        }
        dao.deleteNotesForClip(clip.id)
        dao.insertNotes(leftNotes.map { it.copy(id = 0) })
        dao.insertNotes(rightNotes)
        return rightClipId
    }

    suspend fun addNote(note: MidiNoteEntity): Long = dao.insertNote(note)
    suspend fun updateNote(note: MidiNoteEntity) = dao.updateNote(note)
    suspend fun updateNotes(notes: List<MidiNoteEntity>) = dao.updateNotes(notes)
    suspend fun deleteNote(noteId: Long) = dao.deleteNoteById(noteId)
    suspend fun replaceClipNotes(clipId: Long, notes: List<MidiNoteEntity>) {
        dao.deleteNotesForClip(clipId)
        if (notes.isNotEmpty()) {
            dao.insertNotes(notes.map { it.copy(id = 0, clipId = clipId) })
        }
    }

    suspend fun addEffect(effect: TrackEffectEntity): Long = dao.insertEffect(effect)
    suspend fun updateEffect(effect: TrackEffectEntity) = dao.updateEffect(effect)
    suspend fun deleteEffect(effectId: Long) = dao.deleteEffectById(effectId)

    suspend fun getTracksForProject(projectId: Long): List<TrackEntity> = dao.getTracksForProject(projectId)
    suspend fun getClipsForTrack(trackId: Long): List<MidiClipEntity> = dao.getClipsForTrack(trackId)
    suspend fun getClipById(clipId: Long): MidiClipEntity? = dao.getClipById(clipId)
    suspend fun getNotesForClip(clipId: Long): List<MidiNoteEntity> = dao.getNotesForClip(clipId)
    suspend fun updateClips(clips: List<MidiClipEntity>) = dao.updateClips(clips)

    suspend fun splitClipWithOverlapMode(
        clip: MidiClipEntity,
        splitBeatGlobal: Double,
        overlapMode: String // "KEEP", "SHORTEN", "SPLIT"
    ): Long? {
        val localSplit = splitBeatGlobal - clip.startBeat
        if (localSplit <= 0.125 || localSplit >= clip.lengthBeats - 0.125) return null
        val notes = dao.getNotesForClip(clip.id)
        dao.updateClip(clip.copy(lengthBeats = localSplit))
        val rightName = if (clip.regionTypeEnum == DefaultRegionType.AUDIO) "${clip.name}.1" else clip.name
        val rightClipId = dao.insertClip(
            clip.copy(
                id = 0,
                name = rightName,
                startBeat = splitBeatGlobal,
                lengthBeats = clip.lengthBeats - localSplit
            )
        )
        val leftNotes = mutableListOf<MidiNoteEntity>()
        val rightNotes = mutableListOf<MidiNoteEntity>()
        for (note in notes) {
            val noteEnd = note.startBeat + note.durationBeats
            if (note.startBeat < localSplit && noteEnd > localSplit) {
                when (overlapMode) {
                    "KEEP" -> leftNotes.add(note)
                    "SPLIT" -> {
                        leftNotes.add(note.copy(durationBeats = (localSplit - note.startBeat).coerceAtLeast(0.0625)))
                        rightNotes.add(
                            note.copy(
                                id = 0,
                                clipId = rightClipId,
                                startBeat = 0.0,
                                durationBeats = (noteEnd - localSplit).coerceAtLeast(0.0625)
                            )
                        )
                    }
                    else -> { // SHORTEN
                        leftNotes.add(note.copy(durationBeats = (localSplit - note.startBeat).coerceAtLeast(0.0625)))
                    }
                }
            } else if (note.startBeat < localSplit) {
                leftNotes.add(note)
            } else {
                rightNotes.add(note.copy(id = 0, clipId = rightClipId, startBeat = note.startBeat - localSplit))
            }
        }
        dao.deleteNotesForClip(clip.id)
        dao.insertNotes(leftNotes.map { it.copy(id = 0) })
        dao.insertNotes(rightNotes)
        return rightClipId
    }

    // Global Chord Track CRUD
    suspend fun addChord(chord: ChordItemEntity): Long = dao.insertChord(chord)
    suspend fun addChords(chords: List<ChordItemEntity>) = dao.insertChords(chords)
    suspend fun updateChord(chord: ChordItemEntity) = dao.updateChord(chord)
    suspend fun updateChords(chords: List<ChordItemEntity>) = dao.updateChords(chords)
    suspend fun deleteChord(chordId: Long) = dao.deleteChordById(chordId)
    suspend fun replaceProjectChords(projectId: Long, chords: List<ChordItemEntity>) {
        dao.deleteChordsForProject(projectId)
        if (chords.isNotEmpty()) dao.insertChords(chords.map { it.copy(id = 0, projectId = projectId) })
    }

    // Live Loops Grid CRUD
    suspend fun addLiveLoopCell(cell: LiveLoopCellEntity): Long = dao.insertLiveLoopCell(cell)
    suspend fun updateLiveLoopCell(cell: LiveLoopCellEntity) = dao.updateLiveLoopCell(cell)
    suspend fun updateLiveLoopCells(cells: List<LiveLoopCellEntity>) = dao.updateLiveLoopCells(cells)
    suspend fun deleteLiveLoopCell(cellId: Long) = dao.deleteLiveLoopCellById(cellId)
    suspend fun upsertLiveLoopScene(scene: LiveLoopSceneEntity): Long = dao.insertLiveLoopScene(scene)
    suspend fun updateLiveLoopScene(scene: LiveLoopSceneEntity) = dao.updateLiveLoopScene(scene)
    suspend fun updateLiveLoopScenes(scenes: List<LiveLoopSceneEntity>) = dao.updateLiveLoopScenes(scenes)
    suspend fun deleteLiveLoopScene(sceneId: Long) = dao.deleteLiveLoopSceneById(sceneId)

    /**
     * Create a Live Loops Starter Grid project (Logic Pro Guide p. 182).
     */
    suspend fun createLiveLoopsStarterProject(name: String, style: String = "Deep House"): Long {
        val bpm = when (style) {
            "Trap & 808" -> 140.0
            "Chill Lo-Fi" -> 86.0
            else -> 124.0
        }
        val projectId = dao.insertProject(
            ProjectEntity(
                name = name,
                bpm = bpm,
                timeSigNumerator = 4,
                timeSigDenominator = 4,
                keyRoot = 9,
                keyIsMinor = true,
                isLoopEnabled = true,
                loopStartBeat = 0.0,
                loopEndBeat = 16.0
            )
        )
        val tDrums = dao.insertTrack(
            TrackEntity(
                projectId = projectId, orderIndex = 0, name = "Basic Drums", colorIndex = 2,
                iconKey = TrackIconType.DRUMS.key, instrumentPluginId = AuraPluginIds.DRUMS_BASIC, volume = 0.88f
            )
        )
        val tBass = dao.insertTrack(
            TrackEntity(
                projectId = projectId, orderIndex = 1, name = "Bass Synth", colorIndex = 4,
                iconKey = TrackIconType.BASS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.35f, "cutoff" to 0.42f, "attack" to 0.02f, "release" to 0.22f)),
                volume = 0.82f
            )
        )
        val tChords = dao.insertTrack(
            TrackEntity(
                projectId = projectId, orderIndex = 2, name = "Warm Keys", colorIndex = 0,
                iconKey = TrackIconType.KEYS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.60f, "attack" to 0.05f, "release" to 0.42f)),
                volume = 0.76f
            )
        )
        val tLead = dao.insertTrack(
            TrackEntity(
                projectId = projectId, orderIndex = 3, name = "Init Lead", colorIndex = 1,
                iconKey = TrackIconType.SYNTH.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH,
                instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.0f, "cutoff" to 0.78f, "attack" to 0.02f, "release" to 0.30f)),
                volume = 0.72f
            )
        )

        listOf("Intro", "Groove A", "Build", "Drop").forEachIndexed { idx, sName ->
            dao.insertLiveLoopScene(LiveLoopSceneEntity(projectId = projectId, sceneIndex = idx, name = sName))
        }

        // Scene 0: Intro
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tDrums, sceneIndex = 0, name = "Hat Pulse", notesSpec = "42:0.0:0.2:82;42:0.5:0.2:74;42:1.0:0.2:88;42:1.5:0.2:70;42:2.0:0.2:84;42:2.5:0.2:74;42:3.0:0.2:90;42:3.5:0.2:72", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tChords, sceneIndex = 0, name = "Am Pad", notesSpec = "57:0.0:3.8:84;60:0.0:3.8:80;64:0.0:3.8:82;67:0.0:3.8:78", cellLengthBeats = 4.0, loopLengthBeats = 4.0))

        // Scene 1: Groove A
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tDrums, sceneIndex = 1, name = "4-on-Floor", notesSpec = "36:0.0:0.25:118;36:1.0:0.25:116;38:1.0:0.25:96;36:2.0:0.25:118;36:3.0:0.25:116;38:3.0:0.25:102;42:0.5:0.2:84;42:1.5:0.2:84;42:2.5:0.2:84;42:3.5:0.2:88", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tBass, sceneIndex = 1, name = "Deep Bass", notesSpec = "45:0.0:0.75:110;45:1.5:0.5:98;48:2.0:0.75:106;43:3.0:0.75:102", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tChords, sceneIndex = 1, name = "Stab Chords", notesSpec = "57:0.0:0.4:94;60:0.0:0.4:90;64:0.0:0.4:92;57:1.5:0.4:88;60:1.5:0.4:86;64:1.5:0.4:88;55:2.5:0.5:92;59:2.5:0.5:88;62:2.5:0.5:90", cellLengthBeats = 4.0, loopLengthBeats = 4.0))

        // Scene 2: Build
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tDrums, sceneIndex = 2, name = "Snare Roll", notesSpec = "38:0.0:0.2:90;38:0.5:0.2:96;38:1.0:0.2:102;38:1.5:0.2:108;38:2.0:0.15:110;38:2.25:0.15:112;38:2.5:0.15:114;38:2.75:0.15:116;38:3.0:0.12:118;38:3.25:0.12:120;38:3.5:0.12:122;38:3.75:0.12:124", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tLead, sceneIndex = 2, name = "Arp Rise", notesSpec = "69:0.0:0.4:92;72:0.5:0.4:96;76:1.0:0.4:100;79:1.5:0.4:104;81:2.0:0.4:108;79:2.5:0.4:102;76:3.0:0.4:98;84:3.5:0.4:112", cellLengthBeats = 4.0, loopLengthBeats = 4.0))

        // Scene 3: Drop
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tDrums, sceneIndex = 3, name = "Full Beat", notesSpec = "36:0.0:0.25:122;42:0.0:0.15:90;42:0.5:0.15:82;36:1.0:0.25:118;38:1.0:0.25:112;42:1.5:0.15:84;36:2.0:0.25:122;46:2.5:0.35:96;36:3.0:0.25:118;38:3.0:0.25:116;36:3.5:0.2:108", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tBass, sceneIndex = 3, name = "Drop Sub", notesSpec = "45:0.0:0.9:118;45:1.0:0.4:106;48:1.5:0.45:112;50:2.0:0.9:114;43:3.0:0.9:110", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tChords, sceneIndex = 3, name = "Full Chords", notesSpec = "57:0.0:1.8:96;60:0.0:1.8:92;64:0.0:1.8:94;53:2.0:1.8:96;57:2.0:1.8:92;60:2.0:1.8:94", cellLengthBeats = 4.0, loopLengthBeats = 4.0))
        dao.insertLiveLoopCell(LiveLoopCellEntity(projectId = projectId, trackId = tLead, sceneIndex = 3, name = "Hook Synth", notesSpec = "76:0.0:0.45:108;79:0.5:0.45:104;81:1.0:0.9:114;79:2.0:0.45:104;76:2.5:0.45:100;72:3.0:0.9:108", cellLengthBeats = 4.0, loopLengthBeats = 4.0))

        // Add starter chord track progression
        dao.insertChords(
            listOf(
                ChordItemEntity(projectId = projectId, startBeat = 0.0, lengthBeats = 4.0, rootPitch = 9, quality = "Min"),
                ChordItemEntity(projectId = projectId, startBeat = 4.0, lengthBeats = 4.0, rootPitch = 5, quality = "Maj"),
                ChordItemEntity(projectId = projectId, startBeat = 8.0, lengthBeats = 4.0, rootPitch = 0, quality = "Maj"),
                ChordItemEntity(projectId = projectId, startBeat = 12.0, lengthBeats = 4.0, rootPitch = 7, quality = "Maj")
            )
        )
        return projectId
    }

    /**
     * Logic Pro for iPad Starter Project Templates for beginners (Electronic Beat, Hip-Hop / Trap, Lo-Fi Chill).
     * Showcases Drums, Sub Bass, Quick Sampler, Sample Alchemy, Beat Breaker, ChromaGlow, and Phat Chorus.
     */
    suspend fun createStarterTemplateProject(templateId: String): Long {
        return when (templateId) {
            "hiphop" -> {
                val pid = dao.insertProject(
                    ProjectEntity(name = "Trap & 808 Session", bpm = 140.0, keyRoot = 2, keyIsMinor = true, loopStartBeat = 0.0, loopEndBeat = 16.0, isLoopEnabled = true)
                )
                val tDrums = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 0, name = "Trap Drums", colorIndex = 2, iconKey = TrackIconType.DRUMS.key, instrumentPluginId = AuraPluginIds.DRUMS_BASIC, volume = 0.90f))
                val t808 = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 1, name = "808 Sub Glide", colorIndex = 4, iconKey = TrackIconType.BASS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 1.0f, "cutoff" to 0.36f, "attack" to 0.02f, "release" to 0.35f)), volume = 0.86f))
                val tVocal = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 2, name = "Synth Chops", colorIndex = 5, iconKey = TrackIconType.SYNTH.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.0f, "cutoff" to 0.68f, "attack" to 0.02f, "release" to 0.25f)), volume = 0.78f))
                val tPad = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 3, name = "Dark Pad", colorIndex = 1, iconKey = TrackIconType.SYNTH.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.45f, "attack" to 0.25f, "release" to 0.60f)), volume = 0.70f))

                dao.insertEffect(TrackEffectEntity(trackId = t808, slotIndex = 0, pluginId = AuraPluginIds.CHROMA_GLOW, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("mode" to 0.25f, "drive" to 0.52f, "mix" to 0.65f))))
                dao.insertEffect(TrackEffectEntity(trackId = tVocal, slotIndex = 0, pluginId = AuraPluginIds.AUTO_FILTER, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("cutoff" to 0.62f, "resonance" to 0.35f, "mod" to 0.45f))))
                dao.insertEffect(TrackEffectEntity(trackId = tVocal, slotIndex = 1, pluginId = AuraPluginIds.STUDIO_REVERB, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("room" to 0.68f, "damp" to 0.40f, "mix" to 0.30f))))

                val cDrums = dao.insertClip(MidiClipEntity(trackId = tDrums, name = "Trap Beat", startBeat = 0.0, lengthBeats = 16.0))
                val dNotes = buildList {
                    for (bar in 0 until 4) {
                        val b = bar * 4.0
                        add(MidiNoteEntity(clipId = cDrums, pitch = 36, startBeat = b + 0.0, durationBeats = 0.25, velocity = 122))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 36, startBeat = b + 2.5, durationBeats = 0.25, velocity = 114))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 38, startBeat = b + 2.0, durationBeats = 0.25, velocity = 118))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 39, startBeat = b + 2.0, durationBeats = 0.25, velocity = 104))
                        for (s in 0 until 8) {
                            add(MidiNoteEntity(clipId = cDrums, pitch = 42, startBeat = b + s * 0.5, durationBeats = 0.2, velocity = if (s % 2 == 0) 94 else 68))
                        }
                        if (bar % 2 == 1) {
                            add(MidiNoteEntity(clipId = cDrums, pitch = 42, startBeat = b + 3.25, durationBeats = 0.12, velocity = 86))
                            add(MidiNoteEntity(clipId = cDrums, pitch = 42, startBeat = b + 3.625, durationBeats = 0.12, velocity = 92))
                        }
                    }
                }
                dao.insertNotes(dNotes)

                val c808 = dao.insertClip(MidiClipEntity(trackId = t808, name = "808 Pattern", startBeat = 0.0, lengthBeats = 16.0))
                dao.insertNotes(listOf(
                    MidiNoteEntity(clipId = c808, pitch = 38, startBeat = 0.0, durationBeats = 2.0, velocity = 116),
                    MidiNoteEntity(clipId = c808, pitch = 38, startBeat = 2.5, durationBeats = 1.25, velocity = 108),
                    MidiNoteEntity(clipId = c808, pitch = 41, startBeat = 4.0, durationBeats = 2.0, velocity = 114),
                    MidiNoteEntity(clipId = c808, pitch = 36, startBeat = 8.0, durationBeats = 2.0, velocity = 116),
                    MidiNoteEntity(clipId = c808, pitch = 33, startBeat = 12.0, durationBeats = 3.5, velocity = 118)
                ))

                val cVox = dao.insertClip(MidiClipEntity(trackId = tVocal, name = "Chop Melody", startBeat = 0.0, lengthBeats = 16.0))
                dao.insertNotes(listOf(
                    MidiNoteEntity(clipId = cVox, pitch = 62, startBeat = 0.0, durationBeats = 1.5, velocity = 98),
                    MidiNoteEntity(clipId = cVox, pitch = 65, startBeat = 2.0, durationBeats = 1.5, velocity = 94),
                    MidiNoteEntity(clipId = cVox, pitch = 69, startBeat = 4.0, durationBeats = 1.5, velocity = 102),
                    MidiNoteEntity(clipId = cVox, pitch = 67, startBeat = 6.0, durationBeats = 1.5, velocity = 92),
                    MidiNoteEntity(clipId = cVox, pitch = 65, startBeat = 8.0, durationBeats = 1.5, velocity = 98),
                    MidiNoteEntity(clipId = cVox, pitch = 64, startBeat = 10.0, durationBeats = 1.5, velocity = 90),
                    MidiNoteEntity(clipId = cVox, pitch = 62, startBeat = 12.0, durationBeats = 3.0, velocity = 104)
                ))
                pid
            }
            "lofi" -> {
                val pid = dao.insertProject(
                    ProjectEntity(name = "Lo-Fi Chill Tape", bpm = 84.0, keyRoot = 5, keyIsMinor = false, loopStartBeat = 0.0, loopEndBeat = 16.0, isLoopEnabled = true)
                )
                val tDrums = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 0, name = "Dusty Kit", colorIndex = 2, iconKey = TrackIconType.DRUMS.key, instrumentPluginId = AuraPluginIds.DRUMS_BASIC, instrumentParamsJson = PluginParamsJson.serialize(mapOf("punch" to 0.45f, "tone" to 0.35f, "decay" to 0.42f, "level" to 0.80f)), volume = 0.80f))
                val tKeys = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 1, name = "Warm Keys", colorIndex = 0, iconKey = TrackIconType.KEYS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.52f, "attack" to 0.04f, "release" to 0.48f)), volume = 0.82f))
                val tAlch = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 2, name = "Tape Pad", colorIndex = 3, iconKey = TrackIconType.STRINGS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 1.0f, "cutoff" to 0.45f, "attack" to 0.30f, "release" to 0.70f)), volume = 0.64f))

                dao.insertEffect(TrackEffectEntity(trackId = tKeys, slotIndex = 0, pluginId = AuraPluginIds.CHROMA_GLOW, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("mode" to 0.45f, "drive" to 0.40f, "mix" to 0.55f))))
                dao.insertEffect(TrackEffectEntity(trackId = tKeys, slotIndex = 1, pluginId = AuraPluginIds.MODULATION_FX, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("rate" to 0.25f, "depth" to 0.60f, "mix" to 0.45f))))
                dao.insertEffect(TrackEffectEntity(trackId = tKeys, slotIndex = 2, pluginId = AuraPluginIds.STUDIO_REVERB, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("room" to 0.55f, "damp" to 0.58f, "mix" to 0.28f))))

                val cDrums = dao.insertClip(MidiClipEntity(trackId = tDrums, name = "Boom Bap", startBeat = 0.0, lengthBeats = 16.0))
                val dNotes = buildList {
                    for (bar in 0 until 4) {
                        val b = bar * 4.0
                        add(MidiNoteEntity(clipId = cDrums, pitch = 36, startBeat = b + 0.0, durationBeats = 0.25, velocity = 104))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 36, startBeat = b + 2.5, durationBeats = 0.25, velocity = 92))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 38, startBeat = b + 1.0, durationBeats = 0.25, velocity = 96))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 38, startBeat = b + 3.0, durationBeats = 0.25, velocity = 100))
                        for (s in 0 until 8) {
                            add(MidiNoteEntity(clipId = cDrums, pitch = 42, startBeat = b + s * 0.5 + if (s % 2 == 1) 0.06 else 0.0, durationBeats = 0.2, velocity = if (s % 2 == 0) 76 else 54))
                        }
                    }
                }
                dao.insertNotes(dNotes)

                val cKeys = dao.insertClip(MidiClipEntity(trackId = tKeys, name = "Fmaj9 Chords", startBeat = 0.0, lengthBeats = 16.0))
                val chords = listOf(
                    0.0 to listOf(53, 57, 60, 64, 67),
                    4.0 to listOf(50, 53, 57, 60, 64),
                    8.0 to listOf(55, 58, 62, 65, 69),
                    12.0 to listOf(48, 52, 55, 58, 62)
                )
                dao.insertNotes(chords.flatMap { (st, ps) -> ps.map { p -> MidiNoteEntity(clipId = cKeys, pitch = p, startBeat = st, durationBeats = 3.75, velocity = 82) } })

                val cAlch = dao.insertClip(MidiClipEntity(trackId = tAlch, name = "Ambient Wash", startBeat = 0.0, lengthBeats = 16.0))
                dao.insertNotes(listOf(
                    MidiNoteEntity(clipId = cAlch, pitch = 65, startBeat = 0.0, durationBeats = 7.8, velocity = 78),
                    MidiNoteEntity(clipId = cAlch, pitch = 60, startBeat = 8.0, durationBeats = 7.8, velocity = 76)
                ))
                pid
            }
            else -> { // "electronic" (House / EDM Starter)
                val pid = dao.insertProject(
                    ProjectEntity(name = "Electronic Club Beat", bpm = 126.0, keyRoot = 9, keyIsMinor = true, loopStartBeat = 0.0, loopEndBeat = 16.0, isLoopEnabled = true)
                )
                val tDrums = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 0, name = "Club Drums", colorIndex = 2, iconKey = TrackIconType.DRUMS.key, instrumentPluginId = AuraPluginIds.DRUMS_BASIC, volume = 0.90f))
                val tBass = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 1, name = "Acid Bass", colorIndex = 3, iconKey = TrackIconType.BASS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.35f, "cutoff" to 0.50f, "attack" to 0.01f, "release" to 0.22f)), volume = 0.84f))
                val tSynth = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 2, name = "Init Pluck", colorIndex = 0, iconKey = TrackIconType.SYNTH.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.0f, "cutoff" to 0.78f, "attack" to 0.01f, "release" to 0.28f)), volume = 0.78f))
                val tSampler = dao.insertTrack(TrackEntity(projectId = pid, orderIndex = 3, name = "Synth Hook", colorIndex = 5, iconKey = TrackIconType.KEYS.key, instrumentPluginId = AuraPluginIds.INIT_SYNTH, instrumentParamsJson = PluginParamsJson.serialize(mapOf("wave" to 0.68f, "cutoff" to 0.72f, "attack" to 0.02f, "release" to 0.36f)), volume = 0.74f))

                dao.insertEffect(TrackEffectEntity(trackId = tSynth, slotIndex = 0, pluginId = AuraPluginIds.MODULATION_FX, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("rate" to 0.35f, "depth" to 0.62f, "mix" to 0.48f))))
                dao.insertEffect(TrackEffectEntity(trackId = tSynth, slotIndex = 1, pluginId = AuraPluginIds.TAPE_DELAY, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("time" to 0.375f, "feedback" to 0.42f, "wet" to 0.28f))))
                dao.insertEffect(TrackEffectEntity(trackId = tDrums, slotIndex = 0, pluginId = AuraPluginIds.COMPRESSOR, isBypassed = false, paramsJson = PluginParamsJson.serialize(mapOf("threshold" to 0.48f, "ratio" to 0.55f, "makeup" to 0.45f))))

                val cDrums = dao.insertClip(MidiClipEntity(trackId = tDrums, name = "4-on-Floor", startBeat = 0.0, lengthBeats = 16.0))
                val dNotes = buildList {
                    for (bar in 0 until 4) {
                        val b = bar * 4.0
                        for (beat in 0 until 4) {
                            add(MidiNoteEntity(clipId = cDrums, pitch = 36, startBeat = b + beat, durationBeats = 0.25, velocity = 122))
                            add(MidiNoteEntity(clipId = cDrums, pitch = 46, startBeat = b + beat + 0.5, durationBeats = 0.25, velocity = 88))
                        }
                        add(MidiNoteEntity(clipId = cDrums, pitch = 39, startBeat = b + 1.0, durationBeats = 0.25, velocity = 108))
                        add(MidiNoteEntity(clipId = cDrums, pitch = 39, startBeat = b + 3.0, durationBeats = 0.25, velocity = 112))
                    }
                }
                dao.insertNotes(dNotes)

                val cBass = dao.insertClip(MidiClipEntity(trackId = tBass, name = "Rolling Bass", startBeat = 0.0, lengthBeats = 16.0))
                val roots = listOf(45, 41, 48, 43)
                val bNotes = buildList {
                    roots.forEachIndexed { bar, r ->
                        val b = bar * 4.0
                        add(MidiNoteEntity(clipId = cBass, pitch = r, startBeat = b + 0.5, durationBeats = 0.45, velocity = 112))
                        add(MidiNoteEntity(clipId = cBass, pitch = r, startBeat = b + 1.5, durationBeats = 0.45, velocity = 106))
                        add(MidiNoteEntity(clipId = cBass, pitch = r + 12, startBeat = b + 2.5, durationBeats = 0.45, velocity = 108))
                        add(MidiNoteEntity(clipId = cBass, pitch = r, startBeat = b + 3.5, durationBeats = 0.45, velocity = 110))
                    }
                }
                dao.insertNotes(bNotes)

                val cSynth = dao.insertClip(MidiClipEntity(trackId = tSynth, name = "Club Riff", startBeat = 0.0, lengthBeats = 16.0))
                val sNotes = buildList {
                    val riff = listOf(69 to 0.0, 72 to 0.75, 76 to 1.5, 74 to 2.5, 72 to 3.25)
                    for (bar in 0 until 4) {
                        val b = bar * 4.0
                        val shift = if (bar == 1) -4 else if (bar == 3) -2 else 0
                        riff.forEach { (p, o) ->
                            add(MidiNoteEntity(clipId = cSynth, pitch = p + shift, startBeat = b + o, durationBeats = 0.45, velocity = 102))
                        }
                    }
                }
                dao.insertNotes(sNotes)

                val cVox = dao.insertClip(MidiClipEntity(trackId = tSampler, name = "Vocal Chops", startBeat = 0.0, lengthBeats = 16.0))
                dao.insertNotes(listOf(
                    MidiNoteEntity(clipId = cVox, pitch = 69, startBeat = 0.0, durationBeats = 1.0, velocity = 96),
                    MidiNoteEntity(clipId = cVox, pitch = 72, startBeat = 4.0, durationBeats = 1.0, velocity = 96),
                    MidiNoteEntity(clipId = cVox, pitch = 76, startBeat = 8.0, durationBeats = 1.5, velocity = 100),
                    MidiNoteEntity(clipId = cVox, pitch = 74, startBeat = 12.0, durationBeats = 1.5, velocity = 98)
                ))
                pid
            }
        }
    }

    suspend fun replaceTrackEffects(trackId: Long, effects: List<TrackEffectEntity>) {
        dao.deleteEffectsForTrack(trackId)
        effects.forEachIndexed { idx, fx ->
            dao.insertEffect(fx.copy(id = 0, trackId = trackId, slotIndex = idx))
        }
    }

    // Track & Region Automation CRUD (v6)
    suspend fun upsertAutomationLane(lane: TrackAutomationLaneEntity): Long = dao.upsertAutomationLane(lane)
    suspend fun updateAutomationLane(lane: TrackAutomationLaneEntity) = dao.updateAutomationLane(lane)
    suspend fun updateAutomationLanes(lanes: List<TrackAutomationLaneEntity>) = dao.updateAutomationLanes(lanes)
    suspend fun deleteAutomationLane(laneId: Long) = dao.deleteAutomationLaneById(laneId)
    suspend fun deleteAllTrackAutomationForTrack(trackId: Long) = dao.deleteAllTrackAutomationForTrack(trackId)
    suspend fun deleteAllTrackAutomationForProject(projectId: Long) = dao.deleteAllTrackAutomationForProject(projectId)
    suspend fun deleteAllRegionAutomationForClip(clipId: Long) = dao.deleteAllRegionAutomationForClip(clipId)

    // Aux Buses CRUD (v6)
    suspend fun addAuxBus(bus: AuxBusEntity): Long = dao.insertAuxBus(bus)
    suspend fun updateAuxBus(bus: AuxBusEntity) = dao.updateAuxBus(bus)
    suspend fun updateAuxBuses(buses: List<AuxBusEntity>) = dao.updateAuxBuses(buses)
    suspend fun deleteAuxBus(auxId: Long) = dao.deleteAuxBusById(auxId)

    // Global Markers CRUD (v6)
    suspend fun addGlobalMarker(marker: GlobalMarkerEntity): Long = dao.insertGlobalMarker(marker)
    suspend fun updateGlobalMarker(marker: GlobalMarkerEntity) = dao.updateGlobalMarker(marker)
    suspend fun updateGlobalMarkers(markers: List<GlobalMarkerEntity>) = dao.updateGlobalMarkers(markers)
    suspend fun deleteGlobalMarker(markerId: Long) = dao.deleteGlobalMarkerById(markerId)

    // Global Time Signatures CRUD (v6)
    suspend fun addGlobalTimeSignature(sig: GlobalTimeSignatureEntity): Long = dao.insertGlobalTimeSignature(sig)
    suspend fun updateGlobalTimeSignature(sig: GlobalTimeSignatureEntity) = dao.updateGlobalTimeSignature(sig)
    suspend fun deleteGlobalTimeSignature(sigId: Long) = dao.deleteGlobalTimeSignatureById(sigId)
}
