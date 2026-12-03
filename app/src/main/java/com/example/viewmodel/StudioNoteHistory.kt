package com.example.viewmodel

import com.example.data.MidiNoteEntity
import com.example.data.ProjectSnapshot

/**
 * Bounded per-clip MIDI note Undo/Redo history stack for Piano Roll edits.
 */
internal class StudioNoteHistory(private val maxEntries: Int = 30) {

    data class NoteSnapshotEntry(
        val clipId: Long,
        val notes: List<MidiNoteEntity>,
        val deleteClipOnUndo: Boolean = false,
        val deleteTrackIdOnUndo: Long? = null
    )

    private val undoStack = ArrayDeque<NoteSnapshotEntry>()
    private val redoStack = ArrayDeque<NoteSnapshotEntry>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun pushSnapshot(snapshot: ProjectSnapshot?, clipId: Long) {
        val notes = findClipNotes(snapshot, clipId) ?: return
        undoStack.addLast(NoteSnapshotEntry(clipId, notes))
        if (undoStack.size > maxEntries) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun pushCreatedClip(clipId: Long) {
        undoStack.addLast(NoteSnapshotEntry(clipId = clipId, notes = emptyList(), deleteClipOnUndo = true))
        if (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear()
    }

    fun pushCreatedTrack(trackId: Long) {
        undoStack.addLast(NoteSnapshotEntry(clipId = -1L, notes = emptyList(), deleteTrackIdOnUndo = trackId))
        if (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear()
    }

    fun popUndo(snapshot: ProjectSnapshot?): NoteSnapshotEntry? {
        val entry = undoStack.removeLastOrNull() ?: return null
        if (!entry.deleteClipOnUndo && entry.deleteTrackIdOnUndo == null) {
            val currentNotes = findClipNotes(snapshot, entry.clipId).orEmpty()
            redoStack.addLast(NoteSnapshotEntry(entry.clipId, currentNotes))
        }
        return entry
    }

    fun popRedo(snapshot: ProjectSnapshot?): NoteSnapshotEntry? {
        val entry = redoStack.removeLastOrNull() ?: return null
        val currentNotes = findClipNotes(snapshot, entry.clipId).orEmpty()
        undoStack.addLast(NoteSnapshotEntry(entry.clipId, currentNotes))
        return entry
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    private fun findClipNotes(snapshot: ProjectSnapshot?, clipId: Long): List<MidiNoteEntity>? {
        return snapshot?.tracks
            ?.flatMap { it.clips }
            ?.firstOrNull { it.clip.id == clipId }
            ?.notes
    }
}
