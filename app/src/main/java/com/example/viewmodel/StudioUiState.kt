package com.example.viewmodel

import com.example.audio.AutomationPoint
import com.example.audio.ChordAnalyzer
import com.example.audio.CustomChordSpec
import com.example.audio.ExportCompletedResult
import com.example.audio.ExtendedFxConfig
import com.example.audio.KlopfgeistConfig
import com.example.audio.MasteringAssistantState
import com.example.audio.ProjectTuningConfig
import com.example.audio.RemixFxState
import com.example.audio.StepCellData
import com.example.audio.StepRowConfig
import com.example.data.AutomationParams
import com.example.data.AutomationTool
import com.example.data.BrowserFavoriteEntity
import com.example.data.BusInsertFxSlot
import com.example.data.CellQuantizeStart
import com.example.data.ChannelSendSlot
import com.example.data.ChordItemEntity
import com.example.data.ClipWithNotes
import com.example.data.CustomPatchEntity
import com.example.data.GlobalMarkerEntity
import com.example.data.GlobalTimeSignatureEntity
import com.example.data.GlobalTrackType
import com.example.data.LiveLoopCellEntity
import com.example.data.MidiClipEntity
import com.example.data.MidiFxSlot
import com.example.data.MidiNoteEntity
import com.example.data.MixerViewMode
import com.example.data.MoveAutomationWithRegions
import com.example.data.PluginAreaViewMode
import com.example.data.PluginControlSize
import com.example.data.ProjectEntity
import com.example.data.ProjectSnapshot
import com.example.data.SampleFolderEntity
import com.example.data.TrackWithDetails
import com.example.midi.AppSettingsConfig
import com.example.midi.ExternalMidiDeviceInfo
import com.example.midi.LearnMidiAssignment
import com.example.midi.LearnMidiTargetType
import com.example.plugins.PluginKind

enum class BottomDrawerMode {
    NONE,
    PLUGIN_TILES,
    PLAY_SURFACES,
    PIANO_ROLL,
    MIXER,
    REMIX_FX
}

enum class MainWorkspaceView(val label: String) {
    TRACKS("Дорожки"),
    LIVE_LOOPS("Live Loops"),
    SPLIT("Сетка + Дорожки")
}

enum class InspectorLevel(val label: String) {
    TRACK("Дорожка"),
    REGION("Регион"),
    CELL("Ячейка"),
    CELL_DEFAULTS("Умолч. ячейки"),
    CHORD("Аккорд"),
    NOTE("Нота"),
    SCENE("Сцена"),
    AUTOMATION_POINT("Автоматизация"),
    MARKER("Маркер"),
    STEP_SEQ("Секвенсор")
}

enum class PlaySurfaceMode(val label: String) {
    KEYBOARD("Клавиатура"),
    DRUM_PADS("Драм-пэды"),
    FRETBOARD("Гриф"),
    CHORD_STRIPS("AuraChords"),
    ORBIT("AuraOrbit"),
    GUITAR_STRIPS("Гитарные полосы")
}

enum class MusicalScale(val label: String, val intervals: Set<Int>) {
    CHROMATIC("Хром.", setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)),
    MAJOR("Мажор", setOf(0, 2, 4, 5, 7, 9, 11)),
    MINOR("Минор", setOf(0, 2, 3, 5, 7, 8, 10)),
    MINOR_PENT("Мин. пент.", setOf(0, 3, 5, 7, 10)),
    DORIAN("Дорийский", setOf(0, 2, 3, 5, 7, 9, 10))
}

enum class PianoRollTool(val label: String) {
    DRAW("Ноты"),
    SKETCH("Рисовать"),
    BEND("Бенд"),
    MOVE("Двигать"),
    RESIZE("Длина"),
    ERASE("Ластик")
}

enum class QuantizeGrid(val label: String, val stepBeats: Double) {
    Q_1_1("1/1", 4.0),
    Q_1_2("1/2", 2.0),
    Q_1_4("1/4", 1.0),
    Q_1_8("1/8", 0.5),
    Q_1_16("1/16", 0.25),
    Q_1_32("1/32", 0.125),
    Q_1_8T("1/8T", 1.0 / 3.0),
    OFF("Выкл", 0.0625)
}

enum class TracksSnapAutoMode(val label: String) {
    NORMAL("Обычные"),
    SMALL_TRIPLETS("Мелкие триоли"),
    ALL_TRIPLETS("Все триоли")
}

enum class TracksSnapValue(val label: String, val beats: Double) {
    BAR("Такт", 4.0),
    HALF("1/2", 2.0),
    QUARTER("1/4", 1.0),
    EIGHTH("1/8", 0.5),
    SIXTEENTH("1/16", 0.25),
    THIRTY_SECOND("1/32", 0.125),
    EIGHTH_T("1/8 T", 1.0 / 3.0),
    SIXTEENTH_T("1/16 T", 1.0 / 6.0)
}

enum class RecordingCycleBehavior(val label: String) {
    MERGE("Объединять"),
    REPLACE("Заменять")
}

enum class MetronomeBehavior(val label: String) {
    SIMPLE("Простой режим"),
    CLICK_WHILE_RECORDING("Клик при записи"),
    ONLY_DURING_COUNT_IN("Только на отсчёте"),
    CLICK_WHILE_PLAYING("Клик при воспроизв.")
}

enum class CountInLength(val label: String, val beats: Int) {
    OFF("Выкл", 0),
    BEAT_1("1 доля", 1),
    BEATS_2("2 доли", 2),
    BAR_1("1 такт", 4),
    BARS_2("2 такта", 8)
}

enum class ControlBarDisplayMode(val label: String) {
    BEATS("Такты и доли"),
    TIME("Время"),
    BEATS_AND_TIME("Такты и время")
}

data class ControlBarConfig(
    val displayMode: ControlBarDisplayMode = ControlBarDisplayMode.BEATS_AND_TIME,
    val showUndo: Boolean = true,
    val showSeparateRedo: Boolean = true,
    val showCountIn: Boolean = true,
    val showMetronome: Boolean = true,
    val showReplaceMode: Boolean = true,
    val showFlashbackCapture: Boolean = true,
    val showTuner: Boolean = true,
    val showMidiActivity: Boolean = true,
    val showCpuDisplay: Boolean = true,
    val showExport: Boolean = true
)

data class TrackHeaderConfig(
    val showPower: Boolean = true,
    val showSolo: Boolean = true,
    val showFreeze: Boolean = true,
    val showRecordEnable: Boolean = true,
    val showInputMonitoring: Boolean = false,
    val showColorBar: Boolean = true,
    val showVolumeSlider: Boolean = true
)

enum class TracksFunctionMode(val label: String) {
    NORMAL("Обычный"),
    SELECT("Выбор"),
    TRIM("Обрезка"),
    LOOP("Петля"),
    SPLIT("Разрез"),
    STRETCH("Растянуть")
}

enum class LiveLoopsMode(val label: String) {
    TRIGGER("Запуск"),
    QUEUE("Очередь"),
    RECORD("Запись"),
    EDIT("Правка")
}

enum class CatchPlayheadMode(val label: String) {
    OFF("Выкл"),
    AUTOMATIC("Авто")
}

enum class SideControlMode(val label: String) {
    PITCH_MOD("Pitch / Mod"),
    NOTE_REPEAT("Note Repeat")
}

enum class NoteRepeatRate(val label: String, val stepBeats: Double) {
    R_1_4("1/4", 1.0),
    R_1_8("1/8", 0.5),
    R_1_16("1/16", 0.25),
    R_1_32("1/32", 0.125),
    R_1_8T("1/8T", 1.0 / 3.0),
    R_1_16T("1/16T", 1.0 / 6.0)
}

enum class VelocityInputMode(val label: String) {
    DYNAMIC("Динамич."),
    FIXED("Фикс."),
    Y_POSITION("По Y")
}

enum class SurfaceSizePreset(val label: String) {
    SMALL("S"),
    MEDIUM("M"),
    LARGE("L")
}

enum class FretboardLayoutPreset(val label: String, val openStringsMidi: List<Int>) {
    GUITAR("Гитара (EADGBE)", listOf(64, 59, 55, 50, 45, 40)),
    DROP_D("Drop D (DADGBE)", listOf(64, 59, 55, 50, 45, 38)),
    BASS("Бас (EADG)", listOf(43, 38, 33, 28)),
    UKULELE("Укулеле (GCEA)", listOf(69, 64, 60, 67))
}

enum class LoopChordsMode(val label: String) {
    KEEP_PROJECT("Сохранять аккорды"),
    APPLY_LOOP("Применять из лупа"),
    AUTO("Авто")
}

data class CellDefaultsConfig(
    val cellLengthBeats: Double = 4.0,
    val recordMode: String = "MERGE",
    val recLengthMode: String = "CELL_LENGTH",
    val atRecEndMode: String = "PLAY_CELL",
    val triggerMode: String = "START_STOP",
    val quantizeStart: String = "GLOBAL"
)

data class CopiedClipData(
    val clip: MidiClipEntity,
    val notes: List<MidiNoteEntity>
)

data class PendingSplitRequest(
    val clipId: Long,
    val splitBeatGlobal: Double
)

data class SavedWorkspaceLayout(
    val isBrowserVisible: Boolean,
    val isInspectorVisible: Boolean,
    val isQuickFaderVisible: Boolean,
    val bottomDrawer: BottomDrawerMode,
    val isBottomDrawerExpanded: Boolean
)

sealed class PluginDetailsTarget {
    data class TrackAudioFx(val trackId: Long, val effectId: Long) : PluginDetailsTarget()
    data class TrackMidiFx(val trackId: Long, val midiFxId: String) : PluginDetailsTarget()
    data class TrackInstrument(val trackId: Long) : PluginDetailsTarget()
    data class AuxAudioFx(val busIndex: Int, val slotId: String) : PluginDetailsTarget()
    data class OutputAudioFx(val slotId: String) : PluginDetailsTarget()
}

data class ChannelStripClipboard(
    val midiFx: List<MidiFxSlot>,
    val audioFx: List<BusInsertFxSlot>,
    val sends: List<ChannelSendSlot>,
    val volume: Float,
    val pan: Float
)

sealed class ExportStatus {
    data object Idle : ExportStatus()
    data class Rendering(val progress: Float) : ExportStatus()
    data class Success(val savedPath: String) : ExportStatus()
    data class Error(val message: String) : ExportStatus()
}

data class PlaySurfaceUiState(
    val playSurfaceMode: PlaySurfaceMode = PlaySurfaceMode.KEYBOARD,
    val playSurfaceLocked: Boolean = false,
    val playSurfaceOctave: Int = 4,
    val playSurfaceRootNote: Int = 9,
    val playSurfaceScale: MusicalScale = MusicalScale.MINOR,
    val showSideControls: Boolean = true,
    val sideControlMode: SideControlMode = SideControlMode.PITCH_MOD,
    val spotEraseActive: Boolean = false,
    val customChordStrips: List<CustomChordSpec> = ChordAnalyzer.defaultCustomChordStrips(9, true),
    val chordStripsEditMode: Boolean = false,
    val noteRepeatRate: NoteRepeatRate = NoteRepeatRate.R_1_16,
    val noteRepeatGate: Float = 0.7f,
    val velocityMode: VelocityInputMode = VelocityInputMode.Y_POSITION,
    val fixedVelocity: Int = 104,
    val pitchBendNormalized: Float = 0f,
    val modWheelValue: Float = 0f,
    val sustainActive: Boolean = false,
    val sustainLocked: Boolean = false,
    val keyboardSize: SurfaceSizePreset = SurfaceSizePreset.MEDIUM,
    val showKeyNoteNames: Boolean = true,
    val polyPitchBend: Boolean = true,
    val drumPadSize: SurfaceSizePreset = SurfaceSizePreset.MEDIUM,
    val showDrumIcons: Boolean = true,
    val showGmDrumNames: Boolean = true,
    val drumBankOffset: Int = 0,
    val fretboardLayout: FretboardLayoutPreset = FretboardLayoutPreset.GUITAR,
    val fretboardTunings: List<Int> = FretboardLayoutPreset.GUITAR.openStringsMidi,
    val fretboardTranspose: Int = 0,
    val fretlessMode: Boolean = false
)

data class Part5UiState(
    val appSettings: AppSettingsConfig = AppSettingsConfig(),
    val klopfgeistConfig: KlopfgeistConfig = KlopfgeistConfig(),
    val tuningConfig: ProjectTuningConfig = ProjectTuningConfig(),
    val extendedFxConfigs: Map<Long, ExtendedFxConfig> = emptyMap(),
    val learnMidiAssignments: List<LearnMidiAssignment> = emptyList(),
    val showLearnMidiDialog: Boolean = false,
    val isLearnMidiActive: Boolean = false,
    val learnMidiPendingTarget: LearnMidiTargetType = LearnMidiTargetType.TRACK_VOLUME,
    val learnMidiPreferFocusedTrack: Boolean = true,
    val learnMidiIgnoreNotes: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val showExportDialog: Boolean = false,
    val lastCompletedExport: ExportCompletedResult? = null
)

data class StudioUiState(
    val isLoading: Boolean = true,
    val projects: List<ProjectEntity> = emptyList(),
    val activeSnapshot: ProjectSnapshot? = null,
    // Working Areas & View Control Bar
    val mainWorkspaceView: MainWorkspaceView = MainWorkspaceView.TRACKS,
    val isInspectorVisible: Boolean = false,
    val isBrowserVisible: Boolean = false,
    val isQuickFaderVisible: Boolean = false,
    val showSecondFader: Boolean = true,
    val isInspectorPinned: Boolean = false,
    val inspectorLevel: InspectorLevel = InspectorLevel.TRACK,
    val bottomDrawer: BottomDrawerMode = BottomDrawerMode.PLUGIN_TILES,
    val isBottomDrawerExpanded: Boolean = false,
    val drawerHeightFraction: Float = 0.42f,
    val savedHiddenLayout: SavedWorkspaceLayout? = null,
    // Control Bar, Transport, Recording, Metronome, Low Latency & Flashback Capture
    val controlBarConfig: ControlBarConfig = ControlBarConfig(),
    val isRecording: Boolean = false,
    val isCountInEnabled: Boolean = true,
    val countInLength: CountInLength = CountInLength.BAR_1,
    val countInBeatRemaining: Int = 0,
    val isReplaceRecordingMode: Boolean = false,
    val recordingCycleOnBehavior: RecordingCycleBehavior = RecordingCycleBehavior.MERGE,
    val recordingCycleOffBehavior: RecordingCycleBehavior = RecordingCycleBehavior.MERGE,
    val metronomeBehavior: MetronomeBehavior = MetronomeBehavior.SIMPLE,
    val hasMidiFlashback: Boolean = false,
    val hasAudioFlashback: Boolean = false,
    val lastPlayStartBeat: Double = 0.0,
    val catchPlayheadMode: CatchPlayheadMode = CatchPlayheadMode.OFF,
    val catchNowPulse: Long = 0L,
    val copiedPositionBeat: Double? = null,
    val copiedLengthBeats: Double? = null,
    // Tracks Area, Snap, Global Tracks & Headers
    val trackHeaderConfig: TrackHeaderConfig = TrackHeaderConfig(),
    val tracksFunctionMode: TracksFunctionMode = TracksFunctionMode.NORMAL,
    val isCopyModifierActive: Boolean = false,
    val tracksSnapToGrid: Boolean = true,
    val tracksSnapAuto: Boolean = true,
    val tracksSnapAutoMode: TracksSnapAutoMode = TracksSnapAutoMode.NORMAL,
    val tracksSnapManualValue: TracksSnapValue = TracksSnapValue.QUARTER,
    val selectRegionsOnTrackSelection: Boolean = false,
    val showGlobalTracks: Boolean = false,
    val showGlobalChordsTrack: Boolean = true,
    val showGlobalSignatureTrack: Boolean = true,
    val selectedTrackIds: Set<Long> = emptySet(),
    val selectedClipIds: Set<Long> = emptySet(),
    val selectedChordIds: Set<Long> = emptySet(),
    val clipClipboard: List<CopiedClipData> = emptyList(),
    val chordClipboard: List<ChordItemEntity> = emptyList(),
    val savedSoloTrackIds: Set<Long> = emptySet(),
    val duplicateTrackWithContent: Boolean = false,
    val showOutputTrack: Boolean = false,
    val trackRowHeightDp: Float = 86f,
    // Live Loops Grid state (pp. 180-200)
    val liveLoopsMode: LiveLoopsMode = LiveLoopsMode.TRIGGER,
    val liveLoopsQuantizeStart: CellQuantizeStart = CellQuantizeStart.BAR_1,
    val liveLoopsSmartPickup: Boolean = true,
    val activeLiveCellsByTrack: Map<Long, Pair<Long, Double>> = emptyMap(),
    val queuedLiveCellsByTrack: Map<Long, Long> = emptyMap(),
    val tracksUsingLiveLoops: Set<Long> = emptySet(),
    val recordingLiveCellId: Long? = null,
    val selectedLiveCellIds: Set<Long> = emptySet(),
    val selectedLiveSceneIndex: Int? = null,
    val selectedLiveSceneIndices: Set<Int> = emptySet(),
    val liveLoopsMultiSelectMode: Boolean = false,
    val liveCellClipboard: LiveLoopCellEntity? = null,
    val liveCellMultiClipboard: List<LiveLoopCellEntity> = emptyList(),
    val showBounceCellsDialog: Boolean = false,
    val editingCellInEditorId: Long? = null,
    // Cell Defaults
    val cellDefaults: CellDefaultsConfig = CellDefaultsConfig(),
    // Play Surfaces, Side Controls, Spot Erase & Custom Chords (nested to stay under JVM 255-slot method limit)
    val playSurface: PlaySurfaceUiState = PlaySurfaceUiState(),
    // Selection & Editors
    val selectedTrackId: Long? = null,
    val selectedClipId: Long? = null,
    val pianoRollTool: PianoRollTool = PianoRollTool.DRAW,
    val pianoRollToolMode: com.example.data.PianoRollToolMode = com.example.data.PianoRollToolMode.PENCIL,
    val pianoRollSelectMode: Boolean = false,
    val pianoRollCopyMode: Boolean = false,
    val selectedNoteIds: Set<Long> = emptySet(),
    val noteClipboard: List<MidiNoteEntity> = emptyList(),
    val pianoRollShowNoteLabels: Boolean = true,
    val pianoRollNoteColorMode: com.example.data.NoteColorMode = com.example.data.NoteColorMode.VELOCITY,
    val pianoRollScaleQuantizeRoot: Int = 9,
    val pianoRollScaleQuantizeName: String = "Natural Minor (Aeolian)",
    val editorAutomationView: Boolean = false,
    val editorAutomationParam: String = "Volume",
    val editorCatchPlayheadMode: CatchPlayheadMode = CatchPlayheadMode.OFF,
    // Step Sequencer state (pp. 283-300)
    val stepSequencerLearnMode: String = "OFF", // OFF, ADD, ASSIGN
    val stepSequencerSelectedRowId: String? = null,
    val stepSequencerPageClipboard: String? = null,
    val stepSequencerTemplates: Map<String, String> = emptyMap(),
    val stepSequencerLiveRecord: Boolean = false,
    val stepSequencerMidiIn: Boolean = false,
    val quantizeGrid: QuantizeGrid = QuantizeGrid.Q_1_16,
    val arrangerZoomX: Float = 1.0f,
    val pianoRollZoomX: Float = 1.0f,
    val pianoRollZoomY: Float = 1.0f,
    // Browser & Library
    val browserReplaceMode: Boolean = true,
    val browserPreviewVolume: Float = 0.85f,
    val browserFlatView: Boolean = false,
    val loopChordsMode: LoopChordsMode = LoopChordsMode.AUTO,
    val installedSoundPacks: Set<String> = setOf("pack_essentials", "pack_analog_heat", "pack_club_drums", "pack_neosoul"),
    val customPatches: List<CustomPatchEntity> = emptyList(),
    val browserFavorites: List<BrowserFavoriteEntity> = emptyList(),
    val sampleFolders: List<SampleFolderEntity> = emptyList(),
    // External MIDI
    val midiDevices: List<ExternalMidiDeviceInfo> = emptyList(),
    val virtualMidiInEnabled: Boolean = true,
    val virtualMidiOutEnabled: Boolean = false,
    val lastMidiActivityMs: Long = 0L,
    val lastMidiNoteSummary: String = "—",
    // Modals & Dialogs
    val showMediaBaySheet: Boolean = false,
    val quickLookProjectId: Long? = null,
    val showPluginLibrarySheet: Boolean = false,
    val pluginLibraryInitialTab: PluginKind = PluginKind.INSTRUMENT,
    val pluginLibraryTargetTrackId: Long? = null,
    val pluginLibraryReplaceFxId: Long? = null,
    val showAddTrackDialog: Boolean = false,
    val showBpmDialog: Boolean = false,
    val showSignaturesDialog: Boolean = false,
    val showCustomizeControlBarDialog: Boolean = false,
    val showTunerDialog: Boolean = false,
    val showMidiSettingsDialog: Boolean = false,
    val showTrackSearchDialog: Boolean = false,
    val showRecordingSettingsDialog: Boolean = false,
    val showBounceInPlaceDialog: Boolean = false,
    val showNormalizeGainDialog: Boolean = false,
    val editingChordId: Long? = null,
    val midiChordCaptureActive: Boolean = false,
    val pendingSplitRequest: PendingSplitRequest? = null,
    // Step Sequencer Advanced (pp. 301-317)
    val stepLiveRecVelocity: Boolean = true,
    val stepLiveRecNoteLength: Boolean = true,
    val stepLiveRecQuantize: Boolean = true,
    val stepLiveRecMpe: Boolean = false,
    val stepSelectMode: Boolean = false,
    val selectedStepCoord: Pair<String, Int>? = null, // rowId to stepIndex
    val stepCellClipboard: StepCellData? = null,
    val stepRowClipboard: StepRowConfig? = null,
    val stepVerticalAutoZoom: Boolean = false,
    val stepZoomFocusedRow: Boolean = false,
    val showStepPatternsBrowser: Boolean = false,
    val stepMidiInCursor: Int = 0,
    val stepInspectorTab: Int = 0, // 0=Pattern, 1=Row, 2=Step
    // Plug-ins Area & Plug-in Details View (pp. 318-329)
    val pluginAreaView: PluginAreaViewMode = PluginAreaViewMode.TRACK,
    val pluginAreaEditMode: Boolean = false,
    val pluginDetailsTarget: PluginDetailsTarget? = null,
    val pluginDetailsFromMixer: Boolean = false,
    val pluginControlSize: PluginControlSize = PluginControlSize.STANDARD,
    val pluginAdaptiveLayout: Boolean = true,
    val pluginSectionOverlayVisible: Boolean = false,
    val pluginClipboard: BusInsertFxSlot? = null,
    val channelStripClipboard: ChannelStripClipboard? = null,
    val presetClipboard: Triple<Float, Float, Float>? = null,
    // Mixer, Sends & Aux/Bus
    val mixerViewMode: MixerViewMode = MixerViewMode.MIX,
    val mixerOnOffQuickMode: Boolean = false,
    val mixerShowMeterBridge: Boolean = false,
    val mixerTypeFilter: Set<String> = setOf("Audio", "Instrument", "Aux", "Output", "Master", "Utility"),
    val mixerComponentFilter: Set<String> = setOf(
        "MIDI FX", "Input/Inst", "Output", "Audio FX", "Sends", "Auto", "Pan", "Fader", "R/I"
    ),
    val mixerSelectedStripIds: Set<Long> = emptySet(),
    val mixerMultiSelectMode: Boolean = false,
    val mixerAutoscroll: Boolean = true,
    val mixerPinnedAuxBus: Int? = null,
    val mixerMiniViewTarget: PluginDetailsTarget? = null,
    // Track, Region & Cell Automation (pp. 354-395)
    val isTrackAutomationView: Boolean = false,
    val automationTool: AutomationTool = AutomationTool.MOVE,
    val automationSelectMode: Boolean = false,
    val automationCopyMode: Boolean = false,
    val automationSteppedMode: Boolean = false,
    val automationSnapBeats: Double = 0.25,
    val selectedAutomationPointIds: Set<String> = emptySet(),
    val activeAutomationLaneTrackId: Long? = null,
    val activeAutomationLaneParam: String = AutomationParams.VOLUME,
    val automationClipboard: List<AutomationPoint> = emptyList(),
    val moveAutomationWithRegions: MoveAutomationWithRegions = MoveAutomationWithRegions.ALWAYS,
    // Global Tracks (pp. 396-400)
    val globalTracksSingleMode: Boolean = false,
    val activeSingleGlobalTrack: GlobalTrackType = GlobalTrackType.MARKER,
    val visibleGlobalTracks: Set<GlobalTrackType> = setOf(
        GlobalTrackType.MARKER,
        GlobalTrackType.TEMPO,
        GlobalTrackType.TIME_SIGNATURE,
        GlobalTrackType.KEY_SIGNATURE,
        GlobalTrackType.CHORD
    ),
    val selectedMarkerId: Long? = null,
    val selectedTimeSigId: Long? = null,
    // Signature Logic Pro Features: Mastering Assistant, Remix FX, Samplers & Quick Help
    val masteringState: MasteringAssistantState = MasteringAssistantState(),
    val showMasteringAssistantDialog: Boolean = false,
    val isAnalyzingMaster: Boolean = false,
    val remixFxState: RemixFxState = RemixFxState(),
    val quickHelpEnabled: Boolean = false,
    // Part 5 Logic Pro Features (nested to stay well under JVM 255-slot method signature limit)
    val part5: Part5UiState = Part5UiState(),
    // History & Status
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val exportStatus: ExportStatus = ExportStatus.Idle,
    val toastMessage: String? = null
) {
    // Delegating getters for PlaySurfaceUiState
    val playSurfaceMode: PlaySurfaceMode get() = playSurface.playSurfaceMode
    val playSurfaceLocked: Boolean get() = playSurface.playSurfaceLocked
    val playSurfaceOctave: Int get() = playSurface.playSurfaceOctave
    val playSurfaceRootNote: Int get() = playSurface.playSurfaceRootNote
    val playSurfaceScale: MusicalScale get() = playSurface.playSurfaceScale
    val showSideControls: Boolean get() = playSurface.showSideControls
    val sideControlMode: SideControlMode get() = playSurface.sideControlMode
    val spotEraseActive: Boolean get() = playSurface.spotEraseActive
    val customChordStrips: List<CustomChordSpec> get() = playSurface.customChordStrips
    val chordStripsEditMode: Boolean get() = playSurface.chordStripsEditMode
    val noteRepeatRate: NoteRepeatRate get() = playSurface.noteRepeatRate
    val noteRepeatGate: Float get() = playSurface.noteRepeatGate
    val velocityMode: VelocityInputMode get() = playSurface.velocityMode
    val fixedVelocity: Int get() = playSurface.fixedVelocity
    val pitchBendNormalized: Float get() = playSurface.pitchBendNormalized
    val modWheelValue: Float get() = playSurface.modWheelValue
    val sustainActive: Boolean get() = playSurface.sustainActive
    val sustainLocked: Boolean get() = playSurface.sustainLocked
    val keyboardSize: SurfaceSizePreset get() = playSurface.keyboardSize
    val showKeyNoteNames: Boolean get() = playSurface.showKeyNoteNames
    val polyPitchBend: Boolean get() = playSurface.polyPitchBend
    val drumPadSize: SurfaceSizePreset get() = playSurface.drumPadSize
    val showDrumIcons: Boolean get() = playSurface.showDrumIcons
    val showGmDrumNames: Boolean get() = playSurface.showGmDrumNames
    val drumBankOffset: Int get() = playSurface.drumBankOffset
    val fretboardLayout: FretboardLayoutPreset get() = playSurface.fretboardLayout
    val fretboardTunings: List<Int> get() = playSurface.fretboardTunings
    val fretboardTranspose: Int get() = playSurface.fretboardTranspose
    val fretlessMode: Boolean get() = playSurface.fretlessMode

    // Delegating getters for Part5UiState
    val appSettings: AppSettingsConfig get() = part5.appSettings
    val klopfgeistConfig: KlopfgeistConfig get() = part5.klopfgeistConfig
    val tuningConfig: ProjectTuningConfig get() = part5.tuningConfig
    val extendedFxConfigs: Map<Long, ExtendedFxConfig> get() = part5.extendedFxConfigs
    val learnMidiAssignments: List<LearnMidiAssignment> get() = part5.learnMidiAssignments
    val showLearnMidiDialog: Boolean get() = part5.showLearnMidiDialog
    val isLearnMidiActive: Boolean get() = part5.isLearnMidiActive
    val learnMidiPendingTarget: LearnMidiTargetType get() = part5.learnMidiPendingTarget
    val learnMidiPreferFocusedTrack: Boolean get() = part5.learnMidiPreferFocusedTrack
    val learnMidiIgnoreNotes: Boolean get() = part5.learnMidiIgnoreNotes
    val showSettingsDialog: Boolean get() = part5.showSettingsDialog
    val showExportDialog: Boolean get() = part5.showExportDialog
    val lastCompletedExport: ExportCompletedResult? get() = part5.lastCompletedExport

    val inspectorLevelIsRegion: Boolean get() = inspectorLevel == InspectorLevel.REGION

    val selectedTrack: TrackWithDetails?
        get() = activeSnapshot?.tracks?.firstOrNull { it.track.id == selectedTrackId }
            ?: activeSnapshot?.tracks?.firstOrNull()

    val selectedClipWithTrack: Pair<TrackWithDetails, ClipWithNotes>?
        get() {
            val snap = activeSnapshot ?: return null
            if (selectedClipId != null) {
                for (t in snap.tracks) {
                    val found = t.clips.firstOrNull { it.clip.id == selectedClipId }
                    if (found != null) return t to found
                }
            }
            val track = selectedTrack ?: return null
            val firstClip = track.clips.firstOrNull() ?: return null
            return track to firstClip
        }

    val selectedClips: List<ClipWithNotes>
        get() {
            val snap = activeSnapshot ?: return emptyList()
            val all = snap.tracks.flatMap { it.clips }
            if (selectedClipIds.isNotEmpty()) {
                return all.filter { it.clip.id in selectedClipIds }
            }
            return selectedClipWithTrack?.second?.let { listOf(it) } ?: emptyList()
        }

    val selectedLiveCell: LiveLoopCellEntity?
        get() {
            val id = editingCellInEditorId ?: selectedLiveCellIds.firstOrNull() ?: return null
            return activeSnapshot?.liveLoopCells?.firstOrNull { it.id == id }
        }

    val selectedLiveScene: com.example.data.LiveLoopSceneEntity?
        get() {
            val idx = selectedLiveSceneIndex ?: selectedLiveSceneIndices.firstOrNull() ?: return null
            return activeSnapshot?.liveLoopScenes?.firstOrNull { it.sceneIndex == idx }
        }

    val selectedNotesInActiveClip: List<MidiNoteEntity>
        get() {
            val notes = selectedClipWithTrack?.second?.notes.orEmpty()
            return if (selectedNoteIds.isNotEmpty()) notes.filter { it.id in selectedNoteIds } else emptyList()
        }

    val selectedChord: ChordItemEntity?
        get() {
            val id = editingChordId ?: selectedChordIds.firstOrNull() ?: return null
            return activeSnapshot?.chords?.firstOrNull { it.id == id }
        }

    val effectiveTracksSnapBeats: Double
        get() {
            if (!tracksSnapToGrid) return 0.0
            if (!tracksSnapAuto) return tracksSnapManualValue.beats
            return when (tracksSnapAutoMode) {
                TracksSnapAutoMode.NORMAL -> when {
                    arrangerZoomX < 0.65f -> 4.0
                    arrangerZoomX < 1.15f -> 1.0
                    arrangerZoomX < 1.9f -> 0.5
                    else -> 0.25
                }
                TracksSnapAutoMode.SMALL_TRIPLETS -> when {
                    arrangerZoomX < 1.1f -> 1.0 / 3.0
                    arrangerZoomX < 1.9f -> 1.0 / 6.0
                    else -> 1.0 / 12.0
                }
                TracksSnapAutoMode.ALL_TRIPLETS -> when {
                    arrangerZoomX < 0.7f -> 2.0 / 3.0
                    arrangerZoomX < 1.3f -> 1.0 / 3.0
                    else -> 1.0 / 6.0
                }
            }
        }

    val effectiveTracksSnapLabel: String
        get() {
            if (!tracksSnapToGrid) return "Off"
            if (!tracksSnapAuto) return tracksSnapManualValue.label
            val b = effectiveTracksSnapBeats
            return when {
                b >= 3.9 -> "Bar"
                b >= 1.9 -> "1/2"
                b >= 0.9 -> "1/4"
                b >= 0.6 -> "1/4 T"
                b >= 0.45 -> "1/8"
                b >= 0.3 -> "1/8 T"
                b >= 0.2 -> "1/16"
                b >= 0.14 -> "1/16 T"
                else -> "1/32 T"
            }
        }

    val anyTrackSoloed: Boolean
        get() = activeSnapshot?.tracks?.any { it.track.isSolo } == true ||
            activeSnapshot?.auxBuses?.any { it.isSolo } == true

    val selectedMarker: GlobalMarkerEntity?
        get() = selectedMarkerId?.let { id -> activeSnapshot?.markers?.firstOrNull { it.id == id } }

    val selectedTimeSignature: GlobalTimeSignatureEntity?
        get() = selectedTimeSigId?.let { id -> activeSnapshot?.timeSignatures?.firstOrNull { it.id == id } }
}
