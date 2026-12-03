package com.example.plugins.orbit

import com.example.audio.AudioEngine
import com.example.data.DawRepository
import com.example.data.DefaultRegionType
import com.example.data.MidiClipEntity
import com.example.data.MidiNoteEntity
import com.example.data.TrackEntity
import com.example.viewmodel.StudioNoteHistory
import com.example.viewmodel.StudioUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random

/**
 * Dedicated AuraOrbit generative & polyrhythmic sequencer controller.
 * Manages per-track JSON persistence (`TrackEntity.orbitConfigJson`), 12 presets,
 * smart musical Remix (respecting locked rings), and deterministic 2/4-bar Dump MIDI.
 */
internal class AuraOrbitController(
    private val scope: CoroutineScope,
    private val repository: DawRepository,
    private val audioEngine: AudioEngine,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val noteHistory: StudioNoteHistory,
    private val onPendingClipSelected: (Long) -> Unit = {}
) {
    private val _state = MutableStateFlow(AuraOrbitState())
    val state: StateFlow<AuraOrbitState> = _state.asStateFlow()

    private var syncedTrackId: Long? = null
    private var lastSyncedJson: String? = null
    private val remixRng = Random(System.currentTimeMillis())

    fun syncFromSelectedTrack(track: TrackEntity?) {
        if (track == null || track.isAudioTrack) return
        if (syncedTrackId == track.id && lastSyncedJson == track.orbitConfigJson) return
        syncedTrackId = track.id
        lastSyncedJson = track.orbitConfigJson
        val parsed = AuraOrbitTrackConfig.fromJson(track.orbitConfigJson)
        _state.update { it.copy(config = parsed, showAutoBypassPrompt = false) }
    }

    fun updateTrackOrbitConfig(
        trackId: Long,
        transform: (AuraOrbitTrackConfig) -> AuraOrbitTrackConfig
    ) {
        val snap = uiState.value.activeSnapshot ?: return
        val track = snap.tracks.firstOrNull { it.track.id == trackId }?.track ?: return
        if (track.isAudioTrack) return
        val cur = AuraOrbitTrackConfig.fromJson(track.orbitConfigJson)
        val next = transform(cur)
        val json = next.toJson()
        if (syncedTrackId == trackId) {
            lastSyncedJson = json
            _state.update { it.copy(config = next) }
        }
        scope.launch {
            repository.updateTrack(track.copy(orbitConfigJson = json))
        }
    }

    private fun updateAndPersist(transform: (AuraOrbitTrackConfig) -> AuraOrbitTrackConfig) {
        val track = uiState.value.selectedTrack?.track
        if (track == null || track.isAudioTrack) {
            _state.update { it.copy(config = transform(it.config)) }
            return
        }
        val next = transform(_state.value.config)
        val json = next.toJson()
        syncedTrackId = track.id
        lastSyncedJson = json
        _state.update { it.copy(config = next) }
        scope.launch {
            repository.updateTrack(track.copy(orbitConfigJson = json))
        }
    }

    fun selectLane(index: Int) {
        _state.update { it.copy(selectedIndex = index.coerceIn(0, 3)) }
    }

    fun toggleEnabled() = updateAndPersist { it.copy(enabled = !it.enabled) }

    fun setMode(mode: OrbitMode) = updateAndPersist { it.copy(mode = mode) }

    fun setRootNote(root: Int) = updateAndPersist { it.copy(rootNote = ((root % 12) + 12) % 12) }

    fun setScaleId(scaleId: String) = updateAndPersist { it.copy(scaleId = scaleId) }

    fun setSwing(swing: Float) = updateAndPersist { it.copy(swing = swing.coerceIn(0f, 0.75f)) }

    fun setHumanizeMs(ms: Float) = updateAndPersist { it.copy(humanizeMs = ms.coerceIn(0f, 15f)) }

    fun applyPreset(presetId: String) {
        val preset = AuraOrbitPresetCatalog.findById(presetId)
        updateAndPersist { cur ->
            preset.config.copy(enabled = true, presetId = preset.id)
        }
        uiState.update { it.copy(toastMessage = "AuraOrbit: пресет «${preset.name}»") }
    }

    fun updateRing(ringIndex: Int, transform: (OrbitRingConfig) -> OrbitRingConfig) {
        val idx = ringIndex.coerceIn(0, 3)
        updateAndPersist { cfg ->
            val list = cfg.normalizedRings().toMutableList()
            val updated = transform(list[idx])
            val safeSteps = updated.steps.coerceIn(1, 32)
            val safeHits = updated.hits.coerceIn(0, safeSteps)
            val safeRot = ((updated.rotate % safeSteps) + safeSteps) % safeSteps
            val safeMin = updated.velMin.coerceIn(0.1f, 1f)
            val safeMax = updated.velMax.coerceIn(safeMin, 1f)
            list[idx] = updated.copy(
                steps = safeSteps,
                hits = safeHits,
                rotate = safeRot,
                velMin = safeMin,
                velMax = safeMax,
                probability = updated.probability.coerceIn(0f, 1f),
                ratchetChance = updated.ratchetChance.coerceIn(0f, 1f),
                ratchetCount = updated.ratchetCount.coerceIn(2, 4),
                gateLength = updated.gateLength.coerceIn(0.1f, 1f),
                midiNote = updated.midiNote.coerceIn(24, 96),
                octaveOffset = updated.octaveOffset.coerceIn(-2, 2)
            )
            cfg.copy(rings = list)
        }
    }

    fun toggleRingManualStep(ringIndex: Int, step: Int) {
        val idx = ringIndex.coerceIn(0, 3)
        updateRing(idx) { r ->
            val s = ((step % r.steps) + r.steps) % r.steps
            val bit = 1 shl s
            r.copy(manualToggleMask = r.manualToggleMask xor bit)
        }
    }

    fun clearRingManualEdits(ringIndex: Int) {
        updateRing(ringIndex) { it.copy(manualToggleMask = 0) }
    }

    fun updatePlayhead(headIndex: Int, transform: (FuguePlayheadConfig) -> FuguePlayheadConfig) {
        val idx = headIndex.coerceIn(0, 3)
        updateAndPersist { cfg ->
            val list = cfg.normalizedPlayheads().toMutableList()
            val updated = transform(list[idx])
            list[idx] = updated.copy(
                startStep = updated.startStep.coerceIn(0, 15),
                probability = updated.probability.coerceIn(0f, 1f),
                velocity = updated.velocity.coerceIn(0.2f, 1f)
            )
            cfg.copy(playheads = list)
        }
    }

    fun setFugueCell(step: Int, degreeRow: Int, active: Boolean) {
        if (step !in 0..15 || degreeRow !in 0..11) return
        val bit = 1 shl degreeRow
        updateAndPersist { cfg ->
            val grid = cfg.normalizedFugueGrid().toMutableList()
            val curMask = grid[step]
            val nextMask = if (active) (curMask or bit) else (curMask and bit.inv())
            if (nextMask == curMask) return@updateAndPersist cfg
            grid[step] = nextMask
            cfg.copy(fugueGrid = grid)
        }
    }

    fun clearFugueGrid() {
        updateAndPersist { it.copy(fugueGrid = List(16) { 0 }) }
    }

    /**
     * Musical smart Remix:
     * - In RINGS mode: mutates steps, hits, rotate, probability, ratchetChance ONLY on unlocked rings (`!locked`),
     *   preserving groove foundation (kick ring stays punchy, hat/perc rings get syncopation & rolls).
     * - In FUGUE mode: generates a fresh 5–8 note melodic phrase in the chosen scale + subtle playhead variation.
     */
    fun remix() {
        val cur = _state.value.config
        if (cur.mode == OrbitMode.RINGS) {
            val stepChoicesKick = intArrayOf(8, 12, 16)
            val stepChoicesPoly = intArrayOf(5, 7, 8, 9, 11, 12, 13, 15, 16)
            val newRings = cur.normalizedRings().mapIndexed { idx, r ->
                if (r.locked) return@mapIndexed r
                if (r.melodicMode) {
                    val steps = stepChoicesPoly[remixRng.nextInt(stepChoicesPoly.size)]
                    val hits = remixRng.nextInt((steps / 3).coerceAtLeast(2), ((steps * 2) / 3).coerceAtLeast(3) + 1).coerceIn(1, steps)
                    val rot = remixRng.nextInt(0, steps)
                    val prob = (0.72f + remixRng.nextFloat() * 0.28f).coerceIn(0.5f, 1f)
                    val rChance = if (remixRng.nextFloat() < 0.35f) remixRng.nextFloat() * 0.30f else 0f
                    r.copy(
                        steps = steps,
                        hits = hits,
                        rotate = rot,
                        probability = prob,
                        ratchetChance = rChance,
                        ratchetCount = intArrayOf(2, 3, 4)[remixRng.nextInt(3)],
                        manualToggleMask = 0
                    )
                } else {
                    when (idx) {
                        0 -> { // Kick / anchor: keep strong rhythmic drive
                            val steps = stepChoicesKick[remixRng.nextInt(stepChoicesKick.size)]
                            val hits = if (steps == 8) remixRng.nextInt(2, 5) else remixRng.nextInt(3, 6)
                            r.copy(
                                steps = steps,
                                hits = hits.coerceIn(1, steps),
                                rotate = if (remixRng.nextFloat() < 0.3f) 1 else 0,
                                probability = 1.0f,
                                ratchetChance = 0f,
                                manualToggleMask = 0
                            )
                        }
                        1 -> { // Snare / clap: musical backbeat
                            val steps = intArrayOf(8, 12, 16)[remixRng.nextInt(3)]
                            val hits = remixRng.nextInt(2, 5).coerceIn(1, steps)
                            val rot = (steps / 4).coerceAtLeast(1) + remixRng.nextInt(0, 2)
                            r.copy(
                                steps = steps,
                                hits = hits,
                                rotate = rot % steps,
                                probability = (0.85f + remixRng.nextFloat() * 0.15f).coerceIn(0.6f, 1f),
                                ratchetChance = if (remixRng.nextFloat() < 0.25f) 0.15f else 0f,
                                manualToggleMask = 0
                            )
                        }
                        2 -> { // Hi-Hat: dense syncopation + ratchet rolls
                            val steps = intArrayOf(12, 14, 16)[remixRng.nextInt(3)]
                            val hits = remixRng.nextInt(steps / 2, steps - 1).coerceIn(3, steps)
                            r.copy(
                                steps = steps,
                                hits = hits,
                                rotate = remixRng.nextInt(0, steps),
                                probability = (0.75f + remixRng.nextFloat() * 0.25f).coerceIn(0.55f, 1f),
                                ratchetChance = (0.15f + remixRng.nextFloat() * 0.35f).coerceIn(0f, 0.55f),
                                ratchetCount = intArrayOf(2, 3, 4)[remixRng.nextInt(3)],
                                manualToggleMask = 0
                            )
                        }
                        else -> { // Perc / Open Hat: polymetric flavor
                            val steps = stepChoicesPoly[remixRng.nextInt(stepChoicesPoly.size)]
                            val hits = remixRng.nextInt(2, (steps / 2).coerceAtLeast(3) + 1).coerceIn(1, steps)
                            r.copy(
                                steps = steps,
                                hits = hits,
                                rotate = remixRng.nextInt(0, steps),
                                probability = (0.50f + remixRng.nextFloat() * 0.40f).coerceIn(0.4f, 0.95f),
                                ratchetChance = if (remixRng.nextFloat() < 0.30f) remixRng.nextFloat() * 0.25f else 0f,
                                manualToggleMask = 0
                            )
                        }
                    }
                }
            }
            updateAndPersist { it.copy(rings = newRings) }
            uiState.update { it.copy(toastMessage = "🎲 AuraOrbit Rings: паттерн обновлён") }
        } else {
            // FUGUE mode: compose a fresh 5–8 note melodic contour in scale degrees 0..11
            val noteCount = remixRng.nextInt(5, 9)
            val grid = IntArray(16)
            // Pick rhythmic positions favoring musical syncopation (always anchor step 0)
            val chosenSteps = LinkedHashSet<Int>()
            chosenSteps.add(0)
            val preferredSteps = intArrayOf(2, 3, 4, 6, 7, 8, 10, 11, 12, 14, 15, 1, 5, 9, 13)
            var guard = 0
            while (chosenSteps.size < noteCount && guard < 64) {
                guard++
                val pick = preferredSteps[remixRng.nextInt(preferredSteps.size)]
                chosenSteps.add(pick)
            }
            val anchorDegrees = intArrayOf(0, 2, 4, 5, 7, 9, 11)
            var prevDeg = anchorDegrees[remixRng.nextInt(3)]
            chosenSteps.sorted().forEachIndexed { idx, step ->
                val deg = if (idx == 0) {
                    if (remixRng.nextBoolean()) 0 else 4
                } else {
                    // Stepwise motion with occasional 3rd/5th leap for musical phrasing
                    val delta = intArrayOf(-3, -2, -1, 1, 2, 3, 4)[remixRng.nextInt(7)]
                    (prevDeg + delta).coerceIn(0, 11)
                }
                prevDeg = deg
                grid[step] = 1 shl deg
            }
            updateAndPersist { it.copy(fugueGrid = grid.toList()) }
            uiState.update { it.copy(toastMessage = "🎲 AuraOrbit Fugue: новая фраза ($noteCount нот)") }
        }
    }

    /**
     * Deterministic "Dump MIDI" (2 Bars or 4 Bars): simulates AuraOrbit forward and writes notes into the track's clip.
     */
    fun dumpMidi(bars: Int) {
        val snapshot = uiState.value.activeSnapshot ?: return
        val trackDetails = uiState.value.selectedTrack ?: return
        if (trackDetails.track.isAudioTrack) {
            uiState.update { it.copy(toastMessage = "Выберите MIDI-дорожку для экспорта AuraOrbit") }
            return
        }
        val cfg = _state.value.config
        val bpm = snapshot.project.bpm.coerceIn(40.0, 240.0)
        val safeBars = if (bars <= 2) 2 else 4
        val baked = AuraOrbitMidiProcessor.bakeToMidiNotes(
            config = cfg,
            bars = safeBars,
            bpm = bpm,
            seed = (cfg.hashCode() xor (safeBars * 9973)) or 1
        )
        if (baked.isEmpty()) {
            uiState.update { it.copy(toastMessage = "Паттерн пуст — включите кольцо или добавьте ноты") }
            return
        }

        val neededBeats = (safeBars * 4).toDouble()
        val rawStartBeat = floor(audioEngine.playheadBeat.value / 4.0) * 4.0
        val modeTag = if (cfg.mode == OrbitMode.RINGS) "Rings" else "Fugue"
        val presetName = AuraOrbitPresetCatalog.findById(cfg.presetId).name
        val desiredName = "Orbit $modeTag · $presetName"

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
                    name = desiredName.take(28),
                    startBeat = startBeat,
                    lengthBeats = neededBeats
                )
                targetClipId = repository.addClip(newClip)
                clipName = newClip.name
                noteHistory.pushCreatedClip(targetClipId)
            }

            val entities = baked.map { n ->
                MidiNoteEntity(
                    clipId = targetClipId,
                    pitch = n.pitch.coerceIn(0, 108),
                    startBeat = n.startBeat,
                    durationBeats = n.durationBeats,
                    velocity = n.velocity.coerceIn(1, 127)
                )
            }
            repository.replaceClipNotes(targetClipId, entities)

            onPendingClipSelected(targetClipId)
            uiState.update {
                it.copy(
                    selectedTrackId = trackDetails.track.id,
                    selectedClipId = targetClipId,
                    selectedClipIds = setOf(targetClipId),
                    editingCellInEditorId = null,
                    canUndo = noteHistory.canUndo,
                    canRedo = noteHistory.canRedo,
                    toastMessage = "Экспортировано ${entities.size} нот ($safeBars такт.) в «$clipName»"
                )
            }
            if (cfg.enabled) {
                _state.update {
                    it.copy(
                        showAutoBypassPrompt = true,
                        lastDumpedBars = safeBars,
                        lastDumpedNoteCount = entities.size
                    )
                }
            }
        }
    }

    fun dismissAutoBypassPrompt(bypassOrbit: Boolean) {
        _state.update { it.copy(showAutoBypassPrompt = false) }
        if (bypassOrbit) {
            updateAndPersist { it.copy(enabled = false) }
            uiState.update { it.copy(toastMessage = "AuraOrbit переведён в байпас во избежание дублирования нот") }
        }
    }

    fun readLiveTelemetry(
        outRingSteps: IntArray,
        outRingHitNanos: LongArray,
        outFugueSteps: IntArray,
        outFugueHitNanos: LongArray
    ) {
        val tid = uiState.value.selectedTrack?.track?.id ?: return
        audioEngine.readAuraOrbitTelemetry(tid, outRingSteps, outRingHitNanos, outFugueSteps, outFugueHitNanos)
    }
}
