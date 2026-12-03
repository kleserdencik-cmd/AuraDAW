package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.audio.AudioEngine
import com.example.audio.AudioGraphSnapshot
import com.example.data.CustomPatchEntity
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.ProjectSnapshot
import com.example.data.TrackEntity
import com.example.data.TrackIconType
import com.example.data.TrackStackType
import com.example.midi.SmfMidiParser
import com.example.plugin.BrowserLoopItem
import com.example.plugin.BrowserOneShotItem
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import com.example.plugins.PluginCategory
import com.example.plugins.PluginParamsJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.round

/**
 * Extracted controller handling Logic Pro Track operations, Track Stacks, Custom Patches,
 * Loop/One-Shot insertion, Standard MIDI File (.mid) import via SAF, and Project Quick Look preview.
 */
class TrackActionsController(
    private val context: Context,
    private val repository: DawRepository
) {

    suspend fun createTracks(
        snap: ProjectSnapshot,
        baseName: String,
        instrumentPluginId: String = AuraPluginIds.INIT_SYNTH,
        defaultRegionType: DefaultRegionType,
        colorIndex: Int,
        count: Int
    ): Pair<Long, Long> {
        val safeCount = count.coerceIn(1, 8)
        val desc = AuraPluginRegistry.getInstrumentDescriptor(instrumentPluginId)
        val icon = when {
            desc.id == AuraPluginIds.DRUMS_BASIC || desc.category == PluginCategory.DRUMS -> TrackIconType.DRUMS.key
            desc.category == PluginCategory.SAMPLER -> TrackIconType.KEYS.key
            else -> TrackIconType.SYNTH.key
        }
        val defaultParamsJson = PluginParamsJson.serialize(desc.defaultParams())
        var lastTrackId = 0L
        var lastClipId = 0L
        val existingCount = snap.tracks.size
        for (i in 0 until safeCount) {
            val label = if (safeCount == 1) {
                baseName.ifBlank { desc.name }
            } else {
                "${baseName.ifBlank { desc.name }} ${i + 1}"
            }
            val trackId = repository.addTrack(
                TrackEntity(
                    projectId = snap.project.id,
                    orderIndex = existingCount + i,
                    name = label,
                    colorIndex = (colorIndex + i) % 8,
                    iconKey = icon,
                    defaultRegionType = defaultRegionType.name,
                    instrumentPluginId = desc.id,
                    instrumentParamsJson = defaultParamsJson,
                    instrumentPresetId = desc.presets.firstOrNull()?.id
                )
            )
            val clipId = repository.addClip(
                MidiClipEntity(
                    trackId = trackId,
                    name = if (defaultRegionType == DefaultRegionType.PATTERN) "Pattern 1" else "Region 1",
                    startBeat = 0.0,
                    lengthBeats = (snap.project.timeSigNumerator * 2).toDouble()
                )
            )
            lastTrackId = trackId
            lastClipId = clipId
        }
        return lastTrackId to lastClipId
    }

    suspend fun saveTrackAsCustomPatch(track: TrackEntity, customName: String): String {
        val name = customName.ifBlank { "${track.name} Patch" }
        val desc = track.instrumentDescriptor()
        repository.saveCustomPatch(
            CustomPatchEntity(
                name = name,
                category = desc.category.label,
                instrumentPluginId = track.instrumentPluginId,
                instrumentParamsJson = track.instrumentParamsJson,
                instrumentLibraryPath = track.instrumentLibraryPath,
                instrumentPresetId = track.instrumentPresetId
            )
        )
        return "Патч «$name» сохранён в Мои звуки"
    }

    suspend fun applyCustomPatch(track: TrackEntity, patch: CustomPatchEntity): String {
        repository.updateTrack(
            track.copy(
                name = patch.name,
                instrumentPluginId = patch.instrumentPluginId,
                instrumentParamsJson = patch.instrumentParamsJson,
                instrumentLibraryPath = patch.instrumentLibraryPath,
                instrumentPresetId = patch.instrumentPresetId
            )
        )
        return "Загружен пользовательский патч «${patch.name}»"
    }

    suspend fun insertLoopAtPlayhead(
        trackId: Long,
        loop: BrowserLoopItem,
        playheadBeat: Double
    ): Long {
        val start = (round(playheadBeat * 2.0) / 2.0).coerceAtLeast(0.0)
        val clipId = repository.addClip(
            MidiClipEntity(
                trackId = trackId,
                name = loop.name,
                startBeat = start,
                lengthBeats = loop.lengthBeats
            )
        )
        val notes = loop.notes.map { n ->
            MidiNoteEntity(
                clipId = clipId,
                pitch = n.pitch,
                startBeat = n.startBeat,
                durationBeats = n.durationBeats,
                velocity = n.velocity
            )
        }
        repository.replaceClipNotes(clipId, notes)
        repository.markBrowserItemUsed(loop.id)
        return clipId
    }

    suspend fun createTrackWithLoop(
        snap: ProjectSnapshot,
        loop: BrowserLoopItem,
        playheadBeat: Double
    ): Pair<Long, Long> {
        val icon = when {
            loop.instrumentPluginId == AuraPluginIds.DRUMS_BASIC -> TrackIconType.DRUMS.key
            loop.name.contains("Bass", ignoreCase = true) || loop.name.contains("Бас", ignoreCase = true) -> TrackIconType.BASS.key
            loop.name.contains("Keys", ignoreCase = true) || loop.name.contains("Piano", ignoreCase = true) || loop.name.contains("Pad", ignoreCase = true) -> TrackIconType.KEYS.key
            else -> TrackIconType.SYNTH.key
        }
        val trackId = repository.addTrack(
            TrackEntity(
                projectId = snap.project.id,
                orderIndex = snap.tracks.size,
                name = loop.name,
                colorIndex = snap.tracks.size % 8,
                iconKey = icon,
                instrumentPluginId = loop.instrumentPluginId,
                instrumentParamsJson = loop.instrumentParamsJson
            )
        )
        val clipId = insertLoopAtPlayhead(trackId, loop, playheadBeat)
        return trackId to clipId
    }

    suspend fun insertOneShotAtPlayhead(
        trackId: Long,
        oneShot: BrowserOneShotItem,
        playheadBeat: Double
    ): Long {
        val start = (round(playheadBeat * 4.0) / 4.0).coerceAtLeast(0.0)
        val clipId = repository.addClip(
            MidiClipEntity(
                trackId = trackId,
                name = oneShot.name,
                startBeat = start,
                lengthBeats = 2.0
            )
        )
        repository.replaceClipNotes(
            clipId,
            listOf(MidiNoteEntity(clipId = clipId, pitch = oneShot.pitch, startBeat = 0.0, durationBeats = 0.5, velocity = 114))
        )
        repository.markBrowserItemUsed(oneShot.id)
        return clipId
    }

    suspend fun importStandardMidiFile(
        uri: Uri,
        snap: ProjectSnapshot
    ): Result<Pair<Long, String>> = withContext(Dispatchers.IO) {
        try {
            val fileName = resolveDisplayName(uri) ?: "Imported MIDI"
            val cleanName = fileName.substringBeforeLast('.')
            val parsed = context.contentResolver.openInputStream(uri)?.use { stream ->
                SmfMidiParser.parse(stream, cleanName)
            } ?: return@withContext Result.failure(IllegalArgumentException("Не удалось прочитать MIDI-файл"))

            var firstTrackId = 0L
            val baseOrder = snap.tracks.size
            parsed.tracks.take(8).forEachIndexed { idx, midiTrack ->
                val isPerc = midiTrack.notes.all { it.pitch in 35..54 } && midiTrack.name.contains("drum", ignoreCase = true)
                val trackId = repository.addTrack(
                    TrackEntity(
                        projectId = snap.project.id,
                        orderIndex = baseOrder + idx,
                        name = midiTrack.name.take(28),
                        colorIndex = (baseOrder + idx) % 8,
                        iconKey = if (isPerc) TrackIconType.DRUMS.key else TrackIconType.KEYS.key,
                        instrumentPluginId = if (isPerc) AuraPluginIds.DRUMS_BASIC else AuraPluginIds.INIT_SYNTH
                    )
                )
                if (idx == 0) firstTrackId = trackId
                val clipId = repository.addClip(
                    MidiClipEntity(
                        trackId = trackId,
                        name = midiTrack.name.take(24),
                        startBeat = 0.0,
                        lengthBeats = parsed.totalBeats
                    )
                )
                repository.replaceClipNotes(
                    clipId,
                    midiTrack.notes.map { n ->
                        MidiNoteEntity(
                            clipId = clipId,
                            pitch = n.pitch.coerceIn(0, 96),
                            startBeat = n.startBeat,
                            durationBeats = n.durationBeats,
                            velocity = n.velocity.coerceIn(1, 127)
                        )
                    }
                )
            }
            Result.success(firstTrackId to "Импортировано дорожек MIDI: ${parsed.tracks.size.coerceAtMost(8)} ($cleanName)")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun startQuickLookPreview(projectId: Long, audioEngine: AudioEngine): Boolean {
        val snap = repository.getProjectSnapshotOnce(projectId) ?: return false
        audioEngine.stop()
        audioEngine.updateGraph(AudioGraphSnapshot.fromProjectSnapshot(snap))
        audioEngine.seekToBeat(0.0)
        audioEngine.play()
        return true
    }

    fun stopQuickLookPreview(activeSnapshot: ProjectSnapshot?, audioEngine: AudioEngine) {
        audioEngine.stop()
        if (activeSnapshot != null) {
            audioEngine.updateGraph(AudioGraphSnapshot.fromProjectSnapshot(activeSnapshot))
        }
    }

    fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    suspend fun createStack(projectId: Long, memberIds: List<Long>, type: TrackStackType): Long? =
        repository.createTrackStack(projectId, memberIds, type)

    suspend fun convertStackToSumming(track: TrackEntity) = repository.convertFolderToSummingStack(track)

    suspend fun flattenStack(projectId: Long, masterTrackId: Long) =
        repository.flattenTrackStack(projectId, masterTrackId)
}
