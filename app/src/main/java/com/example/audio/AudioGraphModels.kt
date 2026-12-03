package com.example.audio

import com.example.data.AudioChannelFormat
import com.example.data.AutomationMode
import com.example.data.BusInsertFxSlot
import com.example.data.ChannelSendSlot
import com.example.data.DefaultRegionType
import com.example.data.EffectType
import com.example.data.GlobalTempoEvent
import com.example.data.LiveLoopCellEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiFxSlot
import com.example.data.MidiFxType
import com.example.data.MidiNoteEntity
import com.example.data.PanMode
import com.example.data.ProjectSnapshot
import com.example.data.TrackStackType
import com.example.plugins.effects.StudioEffectPlugins
import kotlin.math.abs
import kotlin.math.round

const val SAMPLE_RATE = 44100
const val MASTER_BUS_ID = -1L
const val AUX_BUS_ID_BASE = -1000L

sealed class UmpEvent {
    data class NoteOn(
        val trackId: Long,
        val pitch: Int,
        val velocity: Float,
        val bypassMidiFx: Boolean = false
    ) : UmpEvent()

    data class NoteOff(
        val trackId: Long,
        val pitch: Int,
        val bypassMidiFx: Boolean = false
    ) : UmpEvent()

    data class PitchBend(
        val trackId: Long,
        val semitones: Float
    ) : UmpEvent()

    data class Sustain(
        val trackId: Long,
        val pressed: Boolean
    ) : UmpEvent()

    data class ControlChange(
        val trackId: Long,
        val cc: Int,
        val value01: Float
    ) : UmpEvent()

    data class AllNotesOff(val trackId: Long? = null) : UmpEvent()
}

data class StereoPeakLevel(
    val left: Float = 0f,
    val right: Float = 0f
)

data class ScheduledNoteEvent(
    val pitch: Int,
    val startBeat: Double,
    val endBeat: Double,
    val velocity: Float,
    val noteId: Long = 0L,
    val pitchCurve: CompiledPitchCurve? = null
)

data class ScheduledAudioRegion(
    val clipId: Long,
    val filePath: String,
    val startBeat: Double,
    val endBeat: Double,
    val loopLengthBeats: Double,
    val gainDb: Float,
    val transpose: Int,
    val fineTuneCents: Int,
    val playbackSpeed: Float,
    val isReversed: Boolean,
    val isMuted: Boolean,
    val fadeInMs: Int,
    val fadeInCurve: Int,
    val fadeOutMs: Int,
    val fadeOutCurve: Int
)

data class ActiveLiveCellSpec(
    val cellId: Long,
    val trackId: Long,
    val isLooped: Boolean,
    val cellLengthBeats: Double,
    val loopStartBeats: Double,
    val loopLengthBeats: Double,
    val startOffsetBeats: Double,
    val triggerOriginBeat: Double,
    val notes: List<ScheduledNoteEvent>,
    val audioRegion: ScheduledAudioRegion?
)

data class InsertFxSpec(
    val id: Long,
    val pluginId: String,
    val type: EffectType,
    val isEnabled: Boolean,
    val param1: Float,
    val param2: Float,
    val param3: Float,
    val params: Map<String, Float> = emptyMap(),
    val extConfig: ExtendedFxConfig? = null
)

data class AuxBusGraphSpec(
    val busIndex: Int,
    val volume: Float = 0.80f,
    val pan: Float = 0f,
    val panMode: PanMode = PanMode.BALANCE,
    val stereoPanSpread: Float = 1f,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    val isSoloSafe: Boolean = true,
    val outputBusIndex: Int = 0,
    val effects: List<InsertFxSpec> = emptyList(),
    val sends: List<ChannelSendSlot> = emptyList()
)

data class TrackGraphSpec(
    val trackId: Long,
    val trackName: String = "",
    val instrumentPluginId: String,
    val instrumentParams: Map<String, Float>,
    val instrumentLibraryPath: String? = null,
    val instrumentPresetId: String? = null,
    val volume: Float,
    val pan: Float,
    val isMuted: Boolean,
    val isSolo: Boolean,
    val isSoloSafe: Boolean,
    val isEnabled: Boolean,
    val isStackMaster: Boolean,
    val isRecordArmed: Boolean,
    val transpose: Int,
    val noTranspose: Boolean,
    val velocityOffset: Int,
    val keyLimitLow: Int,
    val keyLimitHigh: Int,
    val notes: List<ScheduledNoteEvent>,
    val audioRegions: List<ScheduledAudioRegion>,
    val activeLiveCell: ActiveLiveCellSpec?,
    val useLiveLoopsSource: Boolean,
    val effects: List<InsertFxSpec>,
    val audioChannelFormat: AudioChannelFormat = AudioChannelFormat.STEREO,
    val panMode: PanMode = PanMode.BALANCE,
    val stereoPanSpread: Float = 1f,
    val outputBusIndex: Int = 0,
    val sends: List<ChannelSendSlot> = emptyList(),
    val automationCurves: List<CompiledAutomationCurve> = emptyList(),
    val auraChordsConfig: com.example.plugins.chords.CompiledAuraChordsConfig = com.example.plugins.chords.CompiledAuraChordsConfig.DISABLED,
    val orbitConfig: com.example.plugins.orbit.CompiledAuraOrbitConfig = com.example.plugins.orbit.CompiledAuraOrbitConfig.DISABLED,
    val isFrozen: Boolean = false,
    val frozenAudioPath: String? = null
)

data class AudioGraphSnapshot(
    val projectId: Long = 0L,
    val bpm: Double = 120.0,
    val timeSigNumerator: Int = 4,
    val loopStartBeat: Double = 0.0,
    val loopEndBeat: Double = 16.0,
    val isLoopEnabled: Boolean = true,
    val isMetronomeEnabled: Boolean = false,
    val masterVolume: Float = 0.85f,
    val tracks: List<TrackGraphSpec> = emptyList(),
    val arrangementEndBeat: Double = 128.0,
    val auxBuses: List<AuxBusGraphSpec> = emptyList(),
    val outputEffects: List<InsertFxSpec> = emptyList(),
    val globalTempoEvents: List<GlobalTempoEvent> = emptyList(),
    val tempoTrackDeactivated: Boolean = false,
    val tuningConfig: ProjectTuningConfig = ProjectTuningConfig(),
    val klopfgeistConfig: KlopfgeistConfig = KlopfgeistConfig(),
    val keyRoot: Int = 0
) {
    companion object {
        fun fromProjectSnapshot(
            snapshot: ProjectSnapshot,
            effectiveMetronomeActive: Boolean = snapshot.project.isMetronomeEnabled,
            activeLiveCellIdsByTrack: Map<Long, Pair<Long, Double>> = emptyMap(), // trackId -> (cellId, originBeat)
            tracksUsingLiveLoops: Set<Long> = emptySet(),
            extendedFxConfigs: Map<Long, ExtendedFxConfig> = emptyMap(),
            tuningConfig: ProjectTuningConfig = ProjectTuningConfig(),
            klopfgeistConfig: KlopfgeistConfig = KlopfgeistConfig(),
            tempoTrackDeactivated: Boolean = false
        ): AudioGraphSnapshot {
            val beatsPerBar = snapshot.project.timeSigNumerator.coerceIn(2, 12)
            val projectEndBeat = (snapshot.project.projectEndBars.coerceIn(4, 128) * beatsPerBar).toDouble()
            val bpm = snapshot.project.bpm.coerceIn(40.0, 240.0)
            val tracksById = snapshot.tracks.associateBy { it.track.id }
            val cellsById = snapshot.liveLoopCells.associateBy { it.id }
            val keySigEvents = com.example.data.GlobalKeySigEvent.parseList(snapshot.project.globalKeySigsJson)
            val sortedChords = snapshot.chords.sortedBy { it.startBeat }

            val trackSpecs = snapshot.tracks.map { tw ->
                val tr = tw.track
                val parentStack = tr.stackParentId?.let { tracksById[it]?.track }

                val effectiveMuted = tr.isMuted || (parentStack?.isMuted == true)
                val effectiveSolo = tr.isSolo || (parentStack?.isSolo == true)
                val effectiveEnabled = tr.isEnabled && (parentStack?.isEnabled != false)
                val effectiveVolume = (tr.volume * (parentStack?.volume ?: 1f)).coerceIn(0f, 1.5f)
                val trackDelayBeats = (tr.delayMs.toDouble() / 1000.0) * (bpm / 60.0)
                val trackTranspose = if (tr.noTranspose) 0 else tr.transpose.coerceIn(-24, 24)

                val scheduledNotes = mutableListOf<ScheduledNoteEvent>()
                val scheduledAudio = mutableListOf<ScheduledAudioRegion>()
                val stepAutoCurves = mutableListOf<CompiledAutomationCurve>()
                val clipBoundsById = HashMap<Long, Pair<Double, Double>>()

                if (effectiveEnabled && !tr.isStackMaster) {
                    val playableClips = tw.clips.sortedBy { it.clip.startBeat }

                    for (idx in playableClips.indices) {
                        val cw = playableClips[idx]
                        val clip = cw.clip
                        if (clip.isMuted) continue

                        val nextClipStart = playableClips.getOrNull(idx + 1)?.clip?.startBeat ?: projectEndBeat
                        val effectiveEnd = when {
                            clip.isLooped && clip.loopTotalBeats > clip.lengthBeats -> clip.startBeat + clip.loopTotalBeats
                            clip.isLooped -> maxOf(clip.startBeat + clip.lengthBeats, nextClipStart)
                            else -> clip.startBeat + clip.lengthBeats
                        }
                        clipBoundsById[clip.id] = clip.startBeat to effectiveEnd
                        val regionDelayBeats = clip.delayTicks / 480.0
                        val totalDelayBeats = trackDelayBeats + regionDelayBeats

                        // Compile Step Sequencer Automation Rows (highest priority = 2)
                        if (clip.regionTypeEnum == DefaultRegionType.PATTERN && clip.patternJson.isNotBlank()) {
                            val pat = StepPatternConfig.fromJson(
                                json = clip.patternJson,
                                isDrum = tr.isDrumTrack,
                                keyRoot = snapshot.project.keyRoot
                            )
                            stepAutoCurves.addAll(
                                StepSequencerEngine.compileAutomationRowsToCurves(
                                    pattern = pat,
                                    clipStartBeat = clip.startBeat + totalDelayBeats,
                                    clipLengthBeats = (effectiveEnd - clip.startBeat).coerceAtLeast(0.25)
                                )
                            )
                        }

                        val effectiveAudio = clip.effectiveAudioFilePath
                        if (clip.regionTypeEnum == DefaultRegionType.AUDIO && !effectiveAudio.isNullOrBlank()) {
                            scheduledAudio.add(
                                ScheduledAudioRegion(
                                    clipId = clip.id,
                                    filePath = effectiveAudio,
                                    startBeat = (clip.startBeat + totalDelayBeats).coerceAtLeast(0.0),
                                    endBeat = (effectiveEnd + totalDelayBeats).coerceAtLeast(0.0),
                                    loopLengthBeats = clip.lengthBeats.coerceAtLeast(0.25),
                                    gainDb = clip.gainDb,
                                    transpose = clip.transpose + trackTranspose,
                                    fineTuneCents = clip.fineTuneCents,
                                    playbackSpeed = clip.playbackSpeed.coerceIn(0.25f, 4f),
                                    isReversed = clip.isReversed,
                                    isMuted = false,
                                    fadeInMs = clip.fadeInMs,
                                    fadeInCurve = clip.fadeInCurve,
                                    fadeOutMs = clip.fadeOutMs,
                                    fadeOutCurve = clip.fadeOutCurve
                                )
                            )
                        } else {
                            // MIDI / Pattern / Session Player notes with full Logic Pro Region Inspector DSP
                            val processedNotes = applyRegionMidiParameters(cw.notes, clip)
                            val unitLen = clip.lengthBeats.coerceAtLeast(0.25)
                            val totalSpan = (effectiveEnd - clip.startBeat).coerceAtLeast(unitLen)
                            val reps = if (clip.isLooped) kotlin.math.ceil(totalSpan / unitLen).toInt().coerceIn(1, 64) else 1
                            for (rep in 0 until reps) {
                                val repStart = clip.startBeat + rep * unitLen
                                val repEnd = minOf(repStart + unitLen, effectiveEnd)
                                for (note in processedNotes) {
                                    if (note.startBeat >= unitLen) continue
                                    val absStart = (repStart + note.startBeat + totalDelayBeats).coerceAtLeast(0.0)
                                    val pitchSourceShift = when (clip.pitchSourceEnum) {
                                        com.example.data.PitchSourceMode.KEY_SIGNATURE -> {
                                            val activeKeyRoot = keySigEvents.lastOrNull { it.startBeat <= absStart }?.keyRoot
                                                ?: snapshot.project.keyRoot
                                            val delta = activeKeyRoot - snapshot.project.keyRoot
                                            if (delta > 6) delta - 12 else if (delta < -6) delta + 12 else delta
                                        }
                                        com.example.data.PitchSourceMode.CHORD_TRACK -> {
                                            val activeChord = sortedChords.lastOrNull { it.startBeat <= absStart }
                                            if (activeChord != null) {
                                                val delta = activeChord.rootPitch - snapshot.project.keyRoot
                                                if (delta > 6) delta - 12 else if (delta < -6) delta + 12 else delta
                                            } else 0
                                        }
                                        else -> 0
                                    }
                                    val rawPitch = note.pitch + clip.transpose + trackTranspose + pitchSourceShift
                                    if (note.pitch < tr.keyLimitLow || note.pitch > tr.keyLimitHigh) continue
                                    val shiftedPitch = rawPitch.coerceIn(0, 127)
                                    val shiftedVel = (note.velocity + tr.velocityOffset).coerceIn(1, 127)
                                    val rawEnd = absStart + note.durationBeats
                                    val absEnd = if (clip.clipLengthCut) minOf(rawEnd, repEnd + totalDelayBeats) else rawEnd
                                    if (absEnd > absStart && absStart < effectiveEnd + totalDelayBeats) {
                                        val compiledCurve = CompiledPitchCurve.compileJson(note.pitchCurveJson)
                                        val baseId = if (note.id != 0L) note.id else ((clip.id + 1L) * 100_000L + note.pitch * 100L + (note.startBeat * 16).toLong())
                                        val instanceNoteId = ((baseId and 0x00FF_FFFF_FFFF_FFFFL) shl 8) or (rep.toLong() and 0xFFL)
                                        scheduledNotes.add(
                                            ScheduledNoteEvent(
                                                pitch = shiftedPitch,
                                                startBeat = absStart,
                                                endBeat = absEnd,
                                                velocity = shiftedVel / 127f,
                                                noteId = if (instanceNoteId == 0L) 1L else instanceNoteId,
                                                pitchCurve = compiledCurve
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Apply enabled MIDI FX chain (Guide p. 319: Transposer, Velocity Processor, Chord Trigger, Note Repeater, Arpeggiator)
                val midiFxChain = MidiFxSlot.parseList(tr.midiFxJson).filter { it.isEnabled }
                val finalNotes = if (midiFxChain.isEmpty() || scheduledNotes.isEmpty()) {
                    scheduledNotes
                } else {
                    applyMidiFxChain(scheduledNotes, midiFxChain)
                }

                // Active Live Loops cell for this track
                val liveInfo = activeLiveCellIdsByTrack[tr.id]
                val activeCellSpec = liveInfo?.let { (cellId, originBeat) ->
                    cellsById[cellId]?.takeIf { !it.isMuted }?.let { cell ->
                        buildLiveCellSpec(cell, originBeat, trackTranspose, tr.velocityOffset)
                    }
                }

                val combinedEffects = buildList {
                    tw.effects.forEach { fx ->
                        add(
                            InsertFxSpec(
                                id = fx.id,
                                pluginId = fx.pluginId,
                                type = fx.type,
                                isEnabled = fx.isEnabled,
                                param1 = fx.param1,
                                param2 = fx.param2,
                                param3 = fx.param3,
                                params = fx.paramsMap(),
                                extConfig = extendedFxConfigs[fx.id]
                            )
                        )
                    }
                    if (parentStack?.stackType == TrackStackType.SUMMING.name) {
                        tracksById[parentStack.id]?.effects?.forEach { pfx ->
                            add(
                                InsertFxSpec(
                                    id = pfx.id + 100_000L,
                                    pluginId = pfx.pluginId,
                                    type = pfx.type,
                                    isEnabled = pfx.isEnabled,
                                    param1 = pfx.param1,
                                    param2 = pfx.param2,
                                    param3 = pfx.param3,
                                    params = pfx.paramsMap()
                                )
                            )
                        }
                    }
                }

                val trackAutoCurves = AutomationEngine.compileLanesForTrack(
                    trackId = tr.id,
                    automationMode = tr.automationModeEnum,
                    lanes = snapshot.automationLanes,
                    clipBoundsById = clipBoundsById
                ) + stepAutoCurves

                TrackGraphSpec(
                    trackId = tr.id,
                    trackName = tr.name,
                    instrumentPluginId = tr.instrumentPluginId,
                    instrumentParams = tr.instrumentParamsMap(),
                    instrumentLibraryPath = tr.instrumentLibraryPath,
                    instrumentPresetId = tr.instrumentPresetId,
                    volume = effectiveVolume,
                    pan = tr.pan,
                    isMuted = effectiveMuted,
                    isSolo = effectiveSolo,
                    isSoloSafe = tr.isSoloSafe,
                    isEnabled = effectiveEnabled,
                    isStackMaster = tr.isStackMaster,
                    isRecordArmed = tr.isRecordArmed,
                    transpose = trackTranspose,
                    noTranspose = tr.noTranspose,
                    velocityOffset = tr.velocityOffset,
                    keyLimitLow = tr.keyLimitLow,
                    keyLimitHigh = tr.keyLimitHigh,
                    notes = finalNotes,
                    audioRegions = scheduledAudio,
                    activeLiveCell = activeCellSpec,
                    useLiveLoopsSource = activeCellSpec != null || tr.id in tracksUsingLiveLoops,
                    effects = combinedEffects,
                    audioChannelFormat = tr.channelFormatEnum,
                    panMode = tr.panModeEnum,
                    stereoPanSpread = tr.stereoPanSpread,
                    outputBusIndex = tr.outputBusIndex.coerceIn(0, 8),
                    sends = ChannelSendSlot.parseList(tr.sendsJson),
                    automationCurves = trackAutoCurves,
                    auraChordsConfig = com.example.plugins.chords.CompiledAuraChordsConfig.compile(tr.midiFxConfigJson),
                    orbitConfig = com.example.plugins.orbit.CompiledAuraOrbitConfig.compile(tr.orbitConfigJson),
                    isFrozen = tr.isFrozen,
                    frozenAudioPath = tr.frozenAudioPath
                )
            }

            // Build Aux Buses 1..8 graph specs
            val auxSpecs = snapshot.auxBuses.sortedBy { it.busIndex }.map { bus ->
                val busFx = BusInsertFxSlot.parseList(bus.effectsJson).mapIndexed { idx, slot ->
                    val auxFxId = (bus.busIndex * 1000L) + idx + 1L
                    InsertFxSpec(
                        id = auxFxId,
                        pluginId = slot.resolvedPluginId,
                        type = slot.type,
                        isEnabled = slot.isEnabled,
                        param1 = slot.param1,
                        param2 = slot.param2,
                        param3 = slot.param3,
                        params = slot.paramsMap(),
                        extConfig = extendedFxConfigs[auxFxId]
                    )
                }
                AuxBusGraphSpec(
                    busIndex = bus.busIndex.coerceIn(1, 8),
                    volume = bus.volume.coerceIn(0f, 1.5f),
                    pan = bus.pan.coerceIn(-1f, 1f),
                    panMode = bus.panModeEnum,
                    stereoPanSpread = bus.stereoPanSpread.coerceIn(-1f, 1f),
                    isMuted = bus.isMuted,
                    isSolo = bus.isSolo,
                    isSoloSafe = bus.isSoloSafe,
                    outputBusIndex = bus.outputBusIndex.coerceIn(0, 8),
                    effects = busFx,
                    sends = ChannelSendSlot.parseList(bus.sendsJson)
                )
            }

            // Build Stereo Out mastering FX chain
            val outputFxSpecs = BusInsertFxSlot.parseList(snapshot.project.outputFxJson).mapIndexed { idx, slot ->
                val outFxId = 900_000L + idx
                InsertFxSpec(
                    id = outFxId,
                    pluginId = slot.resolvedPluginId,
                    type = slot.type,
                    isEnabled = slot.isEnabled,
                    param1 = slot.param1,
                    param2 = slot.param2,
                    param3 = slot.param3,
                    params = slot.paramsMap(),
                    extConfig = extendedFxConfigs[outFxId]
                )
            }

            val globalTempoEvents = GlobalTempoEvent.parseList(snapshot.project.globalTempoJson)

            return AudioGraphSnapshot(
                projectId = snapshot.project.id,
                bpm = bpm,
                timeSigNumerator = beatsPerBar,
                loopStartBeat = snapshot.project.loopStartBeat.coerceAtLeast(0.0),
                loopEndBeat = snapshot.project.loopEndBeat.coerceAtLeast(snapshot.project.loopStartBeat + 1.0),
                isLoopEnabled = snapshot.project.isLoopEnabled,
                isMetronomeEnabled = effectiveMetronomeActive,
                masterVolume = snapshot.project.masterVolume.coerceIn(0f, 1.25f),
                tracks = trackSpecs,
                arrangementEndBeat = projectEndBeat,
                auxBuses = auxSpecs,
                outputEffects = outputFxSpecs,
                globalTempoEvents = globalTempoEvents,
                tempoTrackDeactivated = tempoTrackDeactivated,
                tuningConfig = tuningConfig,
                klopfgeistConfig = klopfgeistConfig,
                keyRoot = snapshot.project.keyRoot
            )
        }

        private fun applyMidiFxChain(
            input: List<ScheduledNoteEvent>,
            chain: List<MidiFxSlot>
        ): List<ScheduledNoteEvent> {
            var notes = input
            for (fx in chain) {
                notes = when (fx.type) {
                    MidiFxType.TRANSPOSER -> {
                        val semi = ((fx.param1 - 0.5f) * 24f).toInt()
                        notes.map { it.copy(pitch = (it.pitch + semi).coerceIn(0, 127)) }
                    }
                    MidiFxType.VELOCITY_PROCESSOR -> {
                        val comp = fx.param1.coerceIn(0f, 1f)
                        val offset = (fx.param3 - 0.5f) * 0.6f
                        notes.map { n ->
                            val compressed = 0.65f + (n.velocity - 0.65f) * (1f - comp * 0.7f)
                            n.copy(velocity = (compressed + offset).coerceIn(0.05f, 1f))
                        }
                    }
                    MidiFxType.CHORD_TRIGGER -> {
                        val intervals = when {
                            fx.param1 < 0.25f -> listOf(0, 4, 7)      // Major triad
                            fx.param1 < 0.50f -> listOf(0, 3, 7)      // Minor triad
                            fx.param1 < 0.75f -> listOf(0, 4, 7, 11)  // Maj7
                            else -> listOf(0, 3, 7, 10)               // Min7
                        }
                        val spreadBeats = (fx.param2 * 0.06).coerceIn(0.0, 0.08)
                        notes.flatMap { n ->
                            intervals.mapIndexed { idx, semi ->
                                n.copy(
                                    pitch = (n.pitch + semi).coerceIn(0, 127),
                                    startBeat = n.startBeat + idx * spreadBeats,
                                    velocity = (n.velocity * fx.param3.coerceIn(0.3f, 1f)).coerceIn(0.05f, 1f)
                                )
                            }
                        }
                    }
                    MidiFxType.NOTE_REPEATER -> {
                        val reps = (1 + (fx.param1 * 5f).toInt()).coerceIn(1, 6)
                        val delayBeats = when {
                            fx.param2 < 0.33f -> 0.25
                            fx.param2 < 0.66f -> 0.5
                            else -> 0.75
                        }
                        val decay = fx.param3.coerceIn(0.35f, 0.95f)
                        notes.flatMap { n ->
                            var vel = n.velocity
                            List(reps) { r ->
                                val out = n.copy(
                                    startBeat = n.startBeat + r * delayBeats,
                                    endBeat = n.endBeat + r * delayBeats,
                                    velocity = vel.coerceIn(0.05f, 1f)
                                )
                                vel *= decay
                                out
                            }
                        }
                    }
                    MidiFxType.ARPEGGIATOR -> {
                        val stepBeats = when {
                            fx.param1 < 0.25f -> 0.5
                            fx.param1 < 0.6f -> 0.25
                            else -> 0.125
                        }
                        val octaves = (1 + (fx.param2 * 2f).toInt()).coerceIn(1, 3)
                        val gate = fx.param3.coerceIn(0.2f, 0.95f)
                        notes.flatMap { n ->
                            val span = (n.endBeat - n.startBeat).coerceAtLeast(stepBeats)
                            val steps = (span / stepBeats).toInt().coerceIn(1, 32)
                            val pattern = List(octaves) { o -> listOf(0, 4, 7).map { it + o * 12 } }.flatten()
                            List(steps) { s ->
                                val sStart = n.startBeat + s * stepBeats
                                ScheduledNoteEvent(
                                    pitch = (n.pitch + pattern[s % pattern.size]).coerceIn(0, 127),
                                    startBeat = sStart,
                                    endBeat = sStart + stepBeats * gate,
                                    velocity = n.velocity
                                )
                            }
                        }
                    }
                    MidiFxType.MODULATOR -> notes
                }
            }
            return notes
        }

        private fun applyRegionMidiParameters(notes: List<MidiNoteEntity>, clip: MidiClipEntity): List<MidiNoteEntity> {
            val activeNotes = notes.filterNot { it.isMuted }
            if (activeNotes.isEmpty()) return emptyList()
            val qStep = when (clip.quantizeGrid) {
                "1/1" -> 4.0
                "1/2" -> 2.0
                "1/4" -> 1.0
                "1/8" -> 0.5
                "1/16" -> 0.25
                "1/32" -> 0.125
                "1/8T" -> 1.0 / 3.0
                "1/16T" -> 1.0 / 6.0
                else -> 0.0
            }
            val strength = (clip.qStrength / 100.0).coerceIn(0.0, 1.0)
            val swingOffset = ((clip.qSwing - 50) / 50.0) * qStep * 0.45

            val sorted = activeNotes.sortedWith(compareBy<MidiNoteEntity> { it.startBeat }.thenBy { it.pitch })
            val result = ArrayList<MidiNoteEntity>(sorted.size)

            for (i in sorted.indices) {
                val n = sorted[i]
                var start = n.startBeat

                if (qStep > 0.0) {
                    val gridIdx = round(start / qStep)
                    var target = gridIdx * qStep
                    if (gridIdx.toInt() % 2 != 0) target += swingOffset
                    start += (target - start) * strength
                }

                // Dynamics scaling around velocity 64
                val baseVel = if (clip.dynamicsPercent <= 0) {
                    64
                } else {
                    (64 + ((n.velocity - 64) * (clip.dynamicsPercent / 100.0))).toInt()
                }
                val vel = (baseVel + clip.velocityOffset).coerceIn(1, 127)

                // Gate Time scaling
                val dur = when {
                    clip.gateTimePercent <= 0 -> 0.125
                    clip.gateTimePercent >= 200 -> {
                        val nextSame = sorted.drop(i + 1).firstOrNull { it.startBeat > n.startBeat + 0.02 }
                        if (nextSame != null) (nextSame.startBeat - n.startBeat).coerceAtLeast(0.125) else n.durationBeats * 1.5
                    }
                    else -> (n.durationBeats * (clip.gateTimePercent / 100.0)).coerceAtLeast(0.0625)
                }

                result.add(n.copy(startBeat = start.coerceAtLeast(0.0), durationBeats = dur, velocity = vel))
            }
            return result
        }

        private fun buildLiveCellSpec(
            cell: LiveLoopCellEntity,
            originBeat: Double,
            trackTranspose: Int,
            trackVelOffset: Int
        ): ActiveLiveCellSpec {
            val cellLen = cell.cellLengthBeats.coerceAtLeast(0.5)
            val loopLen = cell.loopLengthBeats.coerceIn(0.5, cellLen)
            val notes = parseNotesSpec(cell.notesSpec).map { (pitch, start, dur, vel) ->
                ScheduledNoteEvent(
                    pitch = (pitch + cell.transpose + trackTranspose).coerceIn(0, 127),
                    startBeat = start,
                    endBeat = start + dur,
                    velocity = ((vel + trackVelOffset).coerceIn(1, 127) / 127f)
                )
            }
            val audio = cell.audioFilePath?.takeIf { it.isNotBlank() }?.let { path ->
                ScheduledAudioRegion(
                    clipId = cell.id,
                    filePath = path,
                    startBeat = 0.0,
                    endBeat = cellLen,
                    loopLengthBeats = loopLen,
                    gainDb = cell.gainDb,
                    transpose = cell.transpose + trackTranspose,
                    fineTuneCents = cell.fineTuneCents,
                    playbackSpeed = cell.playbackSpeed.coerceIn(0.25f, 4f),
                    isReversed = cell.isReversed,
                    isMuted = false,
                    fadeInMs = 5,
                    fadeInCurve = 0,
                    fadeOutMs = 5,
                    fadeOutCurve = 0
                )
            }
            return ActiveLiveCellSpec(
                cellId = cell.id,
                trackId = cell.trackId,
                isLooped = cell.isLooped,
                cellLengthBeats = cellLen,
                loopStartBeats = cell.loopStartBeats.coerceIn(0.0, (cellLen - 0.25).coerceAtLeast(0.0)),
                loopLengthBeats = loopLen,
                startOffsetBeats = cell.startOffsetBeats.coerceIn(0.0, (cellLen - 0.25).coerceAtLeast(0.0)),
                triggerOriginBeat = originBeat,
                notes = notes,
                audioRegion = audio
            )
        }

        fun parseNotesSpec(spec: String): List<NoteTuple> {
            if (spec.isBlank()) return emptyList()
            return spec.split(";").mapNotNull { entry ->
                val p = entry.split(":")
                if (p.size < 4) return@mapNotNull null
                NoteTuple(
                    pitch = (p[0].toIntOrNull() ?: 60).coerceIn(0, 127),
                    startBeat = (p[1].toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                    durationBeats = (p[2].toDoubleOrNull() ?: 0.5).coerceAtLeast(0.0625),
                    velocity = (p[3].toIntOrNull() ?: 100).coerceIn(1, 127)
                )
            }
        }

        fun serializeNotesSpec(notes: List<MidiNoteEntity>): String =
            notes.joinToString(";") { "${it.pitch}:${it.startBeat}:${it.durationBeats}:${it.velocity}" }
    }
}

data class NoteTuple(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int
)
