package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DawDao {
    // Projects
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId")
    fun observeProject(projectId: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId")
    suspend fun getProjectById(projectId: Long): ProjectEntity?

    @Query("SELECT COUNT(*) FROM projects")
    suspend fun getProjectCount(): Int

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getMostRecentProject(): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ProjectEntity): Long

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)

    // Tracks
    @Query("SELECT * FROM tracks WHERE projectId = :projectId ORDER BY orderIndex ASC, id ASC")
    fun observeTracksForProject(projectId: Long): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE projectId = :projectId ORDER BY orderIndex ASC, id ASC")
    suspend fun getTracksForProject(projectId: Long): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Update
    suspend fun updateTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrackById(trackId: Long)

    // Clips / Regions
    @Query(
        """
        SELECT midi_clips.* FROM midi_clips
        INNER JOIN tracks ON midi_clips.trackId = tracks.id
        WHERE tracks.projectId = :projectId
        ORDER BY midi_clips.startBeat ASC
        """
    )
    fun observeClipsForProject(projectId: Long): Flow<List<MidiClipEntity>>

    @Query("SELECT * FROM midi_clips WHERE trackId = :trackId ORDER BY startBeat ASC")
    suspend fun getClipsForTrack(trackId: Long): List<MidiClipEntity>

    @Query("SELECT * FROM midi_clips WHERE id = :clipId")
    suspend fun getClipById(clipId: Long): MidiClipEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(clip: MidiClipEntity): Long

    @Update
    suspend fun updateClip(clip: MidiClipEntity)

    @Update
    suspend fun updateClips(clips: List<MidiClipEntity>)

    @Query("DELETE FROM midi_clips WHERE id = :clipId")
    suspend fun deleteClipById(clipId: Long)

    // Notes
    @Query(
        """
        SELECT midi_notes.* FROM midi_notes
        INNER JOIN midi_clips ON midi_notes.clipId = midi_clips.id
        INNER JOIN tracks ON midi_clips.trackId = tracks.id
        WHERE tracks.projectId = :projectId
        ORDER BY midi_notes.startBeat ASC
        """
    )
    fun observeNotesForProject(projectId: Long): Flow<List<MidiNoteEntity>>

    @Query("SELECT * FROM midi_notes WHERE clipId = :clipId ORDER BY startBeat ASC")
    suspend fun getNotesForClip(clipId: Long): List<MidiNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: MidiNoteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotes(notes: List<MidiNoteEntity>)

    @Update
    suspend fun updateNote(note: MidiNoteEntity)

    @Update
    suspend fun updateNotes(notes: List<MidiNoteEntity>)

    @Query("DELETE FROM midi_notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: Long)

    @Query("DELETE FROM midi_notes WHERE clipId = :clipId")
    suspend fun deleteNotesForClip(clipId: Long)

    // Effects
    @Query(
        """
        SELECT track_effects.* FROM track_effects
        INNER JOIN tracks ON track_effects.trackId = tracks.id
        WHERE tracks.projectId = :projectId
        ORDER BY track_effects.slotIndex ASC
        """
    )
    fun observeEffectsForProject(projectId: Long): Flow<List<TrackEffectEntity>>

    @Query("SELECT * FROM track_effects WHERE trackId = :trackId ORDER BY slotIndex ASC")
    suspend fun getEffectsForTrack(trackId: Long): List<TrackEffectEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEffect(effect: TrackEffectEntity): Long

    @Update
    suspend fun updateEffect(effect: TrackEffectEntity)

    @Query("DELETE FROM track_effects WHERE id = :effectId")
    suspend fun deleteEffectById(effectId: Long)

    @Query("DELETE FROM track_effects WHERE trackId = :trackId")
    suspend fun deleteEffectsForTrack(trackId: Long)

    // Custom Saved Patches
    @Query("SELECT * FROM custom_patches ORDER BY createdAt DESC")
    fun observeCustomPatches(): Flow<List<CustomPatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomPatch(patch: CustomPatchEntity): Long

    @Update
    suspend fun updateCustomPatch(patch: CustomPatchEntity)

    @Query("DELETE FROM custom_patches WHERE id = :patchId")
    suspend fun deleteCustomPatchById(patchId: Long)

    // Browser Favorites & Recents
    @Query("SELECT * FROM browser_favorites")
    fun observeBrowserFavorites(): Flow<List<BrowserFavoriteEntity>>

    @Query("SELECT * FROM browser_favorites WHERE itemId = :itemId")
    suspend fun getBrowserFavorite(itemId: String): BrowserFavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBrowserFavorite(fav: BrowserFavoriteEntity)

    // SAF Sample Folders
    @Query("SELECT * FROM sample_folders ORDER BY addedAt DESC")
    fun observeSampleFolders(): Flow<List<SampleFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSampleFolder(folder: SampleFolderEntity): Long

    @Query("DELETE FROM sample_folders WHERE id = :folderId")
    suspend fun deleteSampleFolderById(folderId: Long)

    // Global Chord Track (v4)
    @Query("SELECT * FROM chord_items WHERE projectId = :projectId ORDER BY startBeat ASC")
    fun observeChordsForProject(projectId: Long): Flow<List<ChordItemEntity>>

    @Query("SELECT * FROM chord_items WHERE projectId = :projectId ORDER BY startBeat ASC")
    suspend fun getChordsForProject(projectId: Long): List<ChordItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChord(chord: ChordItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChords(chords: List<ChordItemEntity>)

    @Update
    suspend fun updateChord(chord: ChordItemEntity)

    @Update
    suspend fun updateChords(chords: List<ChordItemEntity>)

    @Query("DELETE FROM chord_items WHERE id = :chordId")
    suspend fun deleteChordById(chordId: Long)

    @Query("DELETE FROM chord_items WHERE projectId = :projectId")
    suspend fun deleteChordsForProject(projectId: Long)

    // Live Loops Grid Cells & Scenes (v4)
    @Query("SELECT * FROM live_loop_cells WHERE projectId = :projectId ORDER BY sceneIndex ASC")
    fun observeLiveLoopCells(projectId: Long): Flow<List<LiveLoopCellEntity>>

    @Query("SELECT * FROM live_loop_cells WHERE projectId = :projectId ORDER BY sceneIndex ASC")
    suspend fun getLiveLoopCells(projectId: Long): List<LiveLoopCellEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLiveLoopCell(cell: LiveLoopCellEntity): Long

    @Update
    suspend fun updateLiveLoopCell(cell: LiveLoopCellEntity)

    @Update
    suspend fun updateLiveLoopCells(cells: List<LiveLoopCellEntity>)

    @Query("DELETE FROM live_loop_cells WHERE id = :cellId")
    suspend fun deleteLiveLoopCellById(cellId: Long)

    @Query("SELECT * FROM live_loop_scenes WHERE projectId = :projectId ORDER BY sceneIndex ASC")
    fun observeLiveLoopScenes(projectId: Long): Flow<List<LiveLoopSceneEntity>>

    @Query("SELECT * FROM live_loop_scenes WHERE projectId = :projectId ORDER BY sceneIndex ASC")
    suspend fun getLiveLoopScenes(projectId: Long): List<LiveLoopSceneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLiveLoopScene(scene: LiveLoopSceneEntity): Long

    @Update
    suspend fun updateLiveLoopScene(scene: LiveLoopSceneEntity)

    @Update
    suspend fun updateLiveLoopScenes(scenes: List<LiveLoopSceneEntity>)

    @Query("DELETE FROM live_loop_scenes WHERE id = :sceneId")
    suspend fun deleteLiveLoopSceneById(sceneId: Long)

    // Track & Region Automation Lanes (v6)
    @Query("SELECT * FROM track_automation_lanes WHERE projectId = :projectId")
    fun observeAutomationLanes(projectId: Long): Flow<List<TrackAutomationLaneEntity>>

    @Query("SELECT * FROM track_automation_lanes WHERE projectId = :projectId")
    suspend fun getAutomationLanes(projectId: Long): List<TrackAutomationLaneEntity>

    @Query("SELECT * FROM track_automation_lanes WHERE trackId = :trackId AND clipId IS NULL")
    suspend fun getTrackAutomationLanes(trackId: Long): List<TrackAutomationLaneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAutomationLane(lane: TrackAutomationLaneEntity): Long

    @Update
    suspend fun updateAutomationLane(lane: TrackAutomationLaneEntity)

    @Update
    suspend fun updateAutomationLanes(lanes: List<TrackAutomationLaneEntity>)

    @Query("DELETE FROM track_automation_lanes WHERE id = :laneId")
    suspend fun deleteAutomationLaneById(laneId: Long)

    @Query("DELETE FROM track_automation_lanes WHERE trackId = :trackId AND clipId IS NULL")
    suspend fun deleteAllTrackAutomationForTrack(trackId: Long)

    @Query("DELETE FROM track_automation_lanes WHERE projectId = :projectId AND clipId IS NULL")
    suspend fun deleteAllTrackAutomationForProject(projectId: Long)

    @Query("DELETE FROM track_automation_lanes WHERE clipId = :clipId")
    suspend fun deleteAllRegionAutomationForClip(clipId: Long)

    // Aux Buses (v6)
    @Query("SELECT * FROM aux_buses WHERE projectId = :projectId ORDER BY busIndex ASC, id ASC")
    fun observeAuxBuses(projectId: Long): Flow<List<AuxBusEntity>>

    @Query("SELECT * FROM aux_buses WHERE projectId = :projectId ORDER BY busIndex ASC, id ASC")
    suspend fun getAuxBuses(projectId: Long): List<AuxBusEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuxBus(bus: AuxBusEntity): Long

    @Update
    suspend fun updateAuxBus(bus: AuxBusEntity)

    @Update
    suspend fun updateAuxBuses(buses: List<AuxBusEntity>)

    @Query("DELETE FROM aux_buses WHERE id = :auxId")
    suspend fun deleteAuxBusById(auxId: Long)

    // Global Markers (v6)
    @Query("SELECT * FROM global_markers WHERE projectId = :projectId ORDER BY startBeat ASC")
    fun observeGlobalMarkers(projectId: Long): Flow<List<GlobalMarkerEntity>>

    @Query("SELECT * FROM global_markers WHERE projectId = :projectId ORDER BY startBeat ASC")
    suspend fun getGlobalMarkers(projectId: Long): List<GlobalMarkerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGlobalMarker(marker: GlobalMarkerEntity): Long

    @Update
    suspend fun updateGlobalMarker(marker: GlobalMarkerEntity)

    @Update
    suspend fun updateGlobalMarkers(markers: List<GlobalMarkerEntity>)

    @Query("DELETE FROM global_markers WHERE id = :markerId")
    suspend fun deleteGlobalMarkerById(markerId: Long)

    // Global Time Signatures (v6)
    @Query("SELECT * FROM global_time_signatures WHERE projectId = :projectId ORDER BY startBeat ASC")
    fun observeGlobalTimeSignatures(projectId: Long): Flow<List<GlobalTimeSignatureEntity>>

    @Query("SELECT * FROM global_time_signatures WHERE projectId = :projectId ORDER BY startBeat ASC")
    suspend fun getGlobalTimeSignatures(projectId: Long): List<GlobalTimeSignatureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGlobalTimeSignature(sig: GlobalTimeSignatureEntity): Long

    @Update
    suspend fun updateGlobalTimeSignature(sig: GlobalTimeSignatureEntity)

    @Query("DELETE FROM global_time_signatures WHERE id = :sigId")
    suspend fun deleteGlobalTimeSignatureById(sigId: Long)
}
