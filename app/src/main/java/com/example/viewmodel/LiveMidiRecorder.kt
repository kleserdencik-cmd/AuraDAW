package com.example.viewmodel

import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.TrackWithDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

data class FlashbackMidiEvent(
    val trackId: Long,
    val pitch: Int,
    val beat: Double,
    val durationBeats: Double,
    val velocity: Int
)

/**
 * Handles live MIDI note capture from Play Surfaces & external MIDI:
 * - Standard Merge & Replace recording modes
 * - Spot Erase in real time during playback/recording
 * - MIDI Flashback Capture rolling buffer when playing without Record armed
 */
internal class LiveMidiRecorder(
    private val repository: DawRepository,
    private val scope: CoroutineScope
) {
    private val activeRecordedNotes = mutableMapOf<Int, Pair<Double, Int>>() // pitch -> (beat, velocity)
    private val activeFlashbackNotes = mutableMapOf<Int, Pair<Double, Int>>()
    private val flashbackBuffer = ArrayDeque<FlashbackMidiEvent>()
    private var currentSessionClipId: Long? = null

    val hasFlashbackMidi: Boolean
        get() = flashbackBuffer.isNotEmpty()

    fun clearActiveNotes() {
        activeRecordedNotes.clear()
        activeFlashbackNotes.clear()
        currentSessionClipId = null
    }

    fun startNewRecordingSession() {
        activeRecordedNotes.clear()
        currentSessionClipId = null
    }

    fun captureFlashbackNoteOn(trackId: Long, pitch: Int, beatNow: Double, velocity: Int, isDrum: Boolean) {
        if (isDrum) {
            pushFlashbackEvent(FlashbackMidiEvent(trackId, pitch, beatNow, 0.25, velocity))
        } else {
            activeFlashbackNotes[pitch] = beatNow to velocity
        }
    }

    fun captureFlashbackNoteOff(trackId: Long, pitch: Int, beatNow: Double) {
        val (startBeat, vel) = activeFlashbackNotes.remove(pitch) ?: return
        val dur = (beatNow - startBeat).let { if (it < 0.05) 0.5 else it.coerceIn(0.125, 4.0) }
        pushFlashbackEvent(FlashbackMidiEvent(trackId, pitch, startBeat, dur, vel))
    }

    private fun pushFlashbackEvent(ev: FlashbackMidiEvent) {
        flashbackBuffer.addLast(ev)
        while (flashbackBuffer.size > 256) flashbackBuffer.removeFirst()
    }

    fun consumeFlashbackEvents(): List<FlashbackMidiEvent> {
        if (flashbackBuffer.isEmpty()) return emptyList()
        val copy = flashbackBuffer.toList()
        flashbackBuffer.clear()
        activeFlashbackNotes.clear()
        return copy
    }

    fun spotErasePitchAtBeat(trackDetails: TrackWithDetails, pitch: Int, beatNow: Double) {
        val clipWithNotes = trackDetails.clips.firstOrNull { cw ->
            beatNow >= cw.clip.startBeat && beatNow < cw.clip.effectiveEndBeat
        } ?: return
        val localBeat = beatNow - clipWithNotes.clip.startBeat
        val toDelete = clipWithNotes.notes.filter { n ->
            n.pitch == pitch && abs(n.startBeat - localBeat) <= 0.35
        }
        if (toDelete.isEmpty()) return
        scope.launch {
            toDelete.forEach { repository.deleteNote(it.id) }
        }
    }

    fun onNotePressed(
        trackDetails: TrackWithDetails,
        pitch: Int,
        beatNow: Double,
        velocity: Int,
        quantizeGrid: QuantizeGrid,
        isReplaceMode: Boolean
    ) {
        if (trackDetails.track.isDrumTrack) {
            recordCapturedNote(trackDetails, pitch, beatNow, 0.25, velocity, quantizeGrid, isReplaceMode)
        } else {
            activeRecordedNotes[pitch] = beatNow to velocity
        }
    }

    fun onNoteReleased(
        trackDetails: TrackWithDetails,
        pitch: Int,
        beatNow: Double,
        quantizeGrid: QuantizeGrid,
        isReplaceMode: Boolean
    ) {
        val (startBeat, vel) = activeRecordedNotes.remove(pitch) ?: return
        val rawDur = (beatNow - startBeat).let { if (it < 0.05) 0.5 else it }
        recordCapturedNote(trackDetails, pitch, startBeat, rawDur.coerceIn(0.125, 4.0), vel, quantizeGrid, isReplaceMode)
    }

    fun recordCapturedNote(
        trackDetails: TrackWithDetails,
        pitch: Int,
        globalStartBeat: Double,
        durationBeats: Double,
        velocity: Int,
        quantizeGrid: QuantizeGrid,
        isReplaceMode: Boolean = false
    ) {
        val snappedGlobal = if (quantizeGrid == QuantizeGrid.OFF) {
            globalStartBeat
        } else {
            round(globalStartBeat / quantizeGrid.stepBeats) * quantizeGrid.stepBeats
        }.coerceAtLeast(0.0)

        scope.launch {
            val sessionClip = currentSessionClipId?.let { id ->
                trackDetails.clips.firstOrNull { it.clip.id == id }?.clip ?: repository.getClipById(id)
            }
            val targetClip = sessionClip ?: trackDetails.clips.firstOrNull { c ->
                snappedGlobal >= c.clip.startBeat && snappedGlobal < c.clip.startBeat + c.clip.lengthBeats
            }?.clip ?: run {
                val clipStart = floor(snappedGlobal / 4.0) * 4.0
                val created = MidiClipEntity(
                    trackId = trackDetails.track.id,
                    name = "Rec ${trackDetails.clips.size + 1}",
                    startBeat = clipStart,
                    lengthBeats = 16.0
                )
                val newId = repository.addClip(created)
                currentSessionClipId = newId
                created.copy(id = newId)
            }

            val localStart = (snappedGlobal - targetClip.startBeat)
                .coerceIn(0.0, (targetClip.lengthBeats - 0.125).coerceAtLeast(0.0))
            val clampedDur = durationBeats.coerceAtMost((targetClip.lengthBeats - localStart).coerceAtLeast(0.125))

            if (isReplaceMode) {
                val existingNotes = trackDetails.clips.firstOrNull { it.clip.id == targetClip.id }?.notes.orEmpty()
                existingNotes.filter { n ->
                    n.startBeat >= localStart - 0.1 && n.startBeat < localStart + clampedDur
                }.forEach { repository.deleteNote(it.id) }
            }

            repository.addNote(
                MidiNoteEntity(
                    clipId = targetClip.id,
                    pitch = pitch.coerceIn(0, 96),
                    startBeat = localStart,
                    durationBeats = clampedDur,
                    velocity = velocity.coerceIn(1, 127)
                )
            )
        }
    }
}
