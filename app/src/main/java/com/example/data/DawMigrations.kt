package com.example.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit, non-destructive Room schema migrations for AuraDAW.
 * Every migration preserves existing user projects, tracks, clips, notes, and FX chains.
 */
object DawMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "tracks", "lfoRate", "REAL NOT NULL DEFAULT 0.25")
            addColumnIfMissing(db, "tracks", "lfoDepth", "REAL NOT NULL DEFAULT 0.0")
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "projects", "keyRoot", "INTEGER NOT NULL DEFAULT 9")
            addColumnIfMissing(db, "projects", "keyIsMinor", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "projects", "sampleRate", "INTEGER NOT NULL DEFAULT 44100")
            addColumnIfMissing(db, "projects", "projectEndBars", "INTEGER NOT NULL DEFAULT 32")

            addColumnIfMissing(db, "tracks", "iconKey", "TEXT NOT NULL DEFAULT 'synth'")
            addColumnIfMissing(db, "tracks", "defaultRegionType", "TEXT NOT NULL DEFAULT 'MIDI'")
            addColumnIfMissing(db, "tracks", "isEnabled", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "tracks", "isFrozen", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "freezeMode", "TEXT NOT NULL DEFAULT 'PRE_FADER'")
            addColumnIfMissing(db, "tracks", "isRecordArmed", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "isInputMonitoring", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "transpose", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "velocityOffset", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "keyLimitLow", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "keyLimitHigh", "INTEGER NOT NULL DEFAULT 127")
            addColumnIfMissing(db, "tracks", "delayMs", "REAL NOT NULL DEFAULT 0.0")
            addColumnIfMissing(db, "tracks", "noTranspose", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "noReset", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "stackParentId", "INTEGER")
            addColumnIfMissing(db, "tracks", "stackType", "TEXT")
            addColumnIfMissing(db, "tracks", "isStackCollapsed", "INTEGER NOT NULL DEFAULT 0")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `custom_patches` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `instrumentType` TEXT NOT NULL,
                    `waveform` TEXT NOT NULL,
                    `cutoff` REAL NOT NULL,
                    `resonance` REAL NOT NULL,
                    `attack` REAL NOT NULL,
                    `release` REAL NOT NULL,
                    `detune` REAL NOT NULL,
                    `lfoRate` REAL NOT NULL,
                    `lfoDepth` REAL NOT NULL,
                    `effectsSpec` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `browser_favorites` (
                    `itemId` TEXT NOT NULL,
                    `itemType` TEXT NOT NULL,
                    `isFavorite` INTEGER NOT NULL,
                    `lastUsedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`itemId`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sample_folders` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `treeUri` TEXT NOT NULL,
                    `addedAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    /**
     * v3 -> v4: Added Logic Pro Guide (pp. 101-200) track routing/Solo Safe/Mixer Groups/Internal MIDI,
     * Region Inspector parameters (Audio, Fades, Quantize, Takes/Comps, Region Chords),
     * Global Chord Track, and Live Loops Grid cells & scenes.
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Tracks v4 columns
            addColumnIfMissing(db, "tracks", "isSoloSafe", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "mixerGroupId", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "audioInputChannel", "TEXT NOT NULL DEFAULT 'INPUT_1_2'")
            addColumnIfMissing(db, "tracks", "audioChannelFormat", "TEXT NOT NULL DEFAULT 'STEREO'")
            addColumnIfMissing(db, "tracks", "audioOutputTarget", "TEXT NOT NULL DEFAULT 'STEREO_OUT'")
            addColumnIfMissing(db, "tracks", "midiInPort", "TEXT NOT NULL DEFAULT 'ALL'")
            addColumnIfMissing(db, "tracks", "midiInChannel", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "internalMidiSourceTrackId", "INTEGER")
            addColumnIfMissing(db, "tracks", "internalMidiTapPoint", "TEXT NOT NULL DEFAULT 'OFF'")
            addColumnIfMissing(db, "tracks", "internalMidiRecordMode", "TEXT NOT NULL DEFAULT 'INTERNAL_ONLY'")
            addColumnIfMissing(db, "tracks", "lowLatencySafeSend", "INTEGER NOT NULL DEFAULT 0")

            // MidiClipEntity (Regions) v4 columns
            addColumnIfMissing(db, "midi_clips", "regionType", "TEXT NOT NULL DEFAULT 'MIDI'")
            addColumnIfMissing(db, "midi_clips", "colorIndex", "INTEGER")
            addColumnIfMissing(db, "midi_clips", "isMuted", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "isLooped", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "loopTotalBeats", "REAL NOT NULL DEFAULT 0.0")
            addColumnIfMissing(db, "midi_clips", "isPositionLocked", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "audioFilePath", "TEXT")
            addColumnIfMissing(db, "midi_clips", "gainDb", "REAL NOT NULL DEFAULT 0.0")
            addColumnIfMissing(db, "midi_clips", "transpose", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "fineTuneCents", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "velocityOffset", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "delayTicks", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "isReversed", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "playbackSpeed", "REAL NOT NULL DEFAULT 1.0")
            addColumnIfMissing(db, "midi_clips", "pitchSource", "TEXT NOT NULL DEFAULT 'OFF'")
            addColumnIfMissing(db, "midi_clips", "followTempo", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "midi_clips", "flexEnabled", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "smartTempoMode", "TEXT NOT NULL DEFAULT 'OFF'")
            addColumnIfMissing(db, "midi_clips", "fileTempo", "REAL NOT NULL DEFAULT 120.0")
            addColumnIfMissing(db, "midi_clips", "dynamicsPercent", "INTEGER NOT NULL DEFAULT 100")
            addColumnIfMissing(db, "midi_clips", "gateTimePercent", "INTEGER NOT NULL DEFAULT 100")
            addColumnIfMissing(db, "midi_clips", "clipLengthCut", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "quantizeGrid", "TEXT NOT NULL DEFAULT 'OFF'")
            addColumnIfMissing(db, "midi_clips", "qSwing", "INTEGER NOT NULL DEFAULT 50")
            addColumnIfMissing(db, "midi_clips", "qStrength", "INTEGER NOT NULL DEFAULT 100")
            addColumnIfMissing(db, "midi_clips", "qRange", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "qFlam", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "qVelocity", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "qLength", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "qAlgorithm", "TEXT NOT NULL DEFAULT 'CLASSIC'")
            addColumnIfMissing(db, "midi_clips", "fadeInMs", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "fadeInCurve", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "fadeInStyle", "TEXT NOT NULL DEFAULT 'FADE_IN'")
            addColumnIfMissing(db, "midi_clips", "fadeOutMs", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "fadeOutCurve", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "fadeOutStyle", "TEXT NOT NULL DEFAULT 'FADE_OUT'")
            addColumnIfMissing(db, "midi_clips", "fadeOutType", "TEXT NOT NULL DEFAULT 'OUT'")
            addColumnIfMissing(db, "midi_clips", "regionChordsJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "midi_clips", "takeFolderId", "INTEGER")
            addColumnIfMissing(db, "midi_clips", "takeIndex", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "isActiveTake", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "midi_clips", "compSectionsJson", "TEXT NOT NULL DEFAULT ''")

            // Global Chord Track table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chord_items` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `startBeat` REAL NOT NULL,
                    `lengthBeats` REAL NOT NULL,
                    `rootPitch` INTEGER NOT NULL,
                    `quality` TEXT NOT NULL,
                    `extensions` TEXT NOT NULL,
                    `bassPitch` INTEGER,
                    `scaleName` TEXT NOT NULL,
                    `groupId` INTEGER,
                    `colorIndex` INTEGER NOT NULL,
                    `loopTotalBeats` REAL NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chord_items_projectId` ON `chord_items` (`projectId`)")

            // Live Loops cells table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `live_loop_cells` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `trackId` INTEGER NOT NULL,
                    `sceneIndex` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `regionType` TEXT NOT NULL,
                    `colorIndex` INTEGER,
                    `isMuted` INTEGER NOT NULL,
                    `isLooped` INTEGER NOT NULL,
                    `gainDb` REAL NOT NULL,
                    `transpose` INTEGER NOT NULL,
                    `fineTuneCents` INTEGER NOT NULL,
                    `isReversed` INTEGER NOT NULL,
                    `triggerMode` TEXT NOT NULL,
                    `quantizeStart` TEXT NOT NULL,
                    `quantizeLoopStart` TEXT NOT NULL,
                    `playFrom` TEXT NOT NULL,
                    `startOffsetBeats` REAL NOT NULL,
                    `loopStartBeats` REAL NOT NULL,
                    `loopLengthBeats` REAL NOT NULL,
                    `cellLengthBeats` REAL NOT NULL,
                    `recordMode` TEXT NOT NULL,
                    `recLengthMode` TEXT NOT NULL,
                    `atRecEndMode` TEXT NOT NULL,
                    `audioFilePath` TEXT,
                    `notesSpec` TEXT NOT NULL,
                    `takesJson` TEXT NOT NULL,
                    `activeTakeIndex` INTEGER NOT NULL,
                    FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_loop_cells_trackId` ON `live_loop_cells` (`trackId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_loop_cells_projectId` ON `live_loop_cells` (`projectId`)")

            // Live Loops scenes table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `live_loop_scenes` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `sceneIndex` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `quantizeStart` TEXT NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_loop_scenes_projectId` ON `live_loop_scenes` (`projectId`)")
        }
    }

    /**
     * v4 -> v5: Added Logic Pro Guide (pp. 201-300) Track Flex Time & Articulations,
     * Region Session Player / Step Sequencer / Automation / Spatial Voice Isolation,
     * Note Inspector attributes, Live Loop Cell Speed/Flex/Pattern/Automation, and Scene Trigger Mode.
     */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Tracks v5 columns
            addColumnIfMissing(db, "tracks", "flexEnabled", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "flexMode", "TEXT NOT NULL DEFAULT 'POLYPHONIC'")
            addColumnIfMissing(db, "tracks", "flexPercussive", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "tracks", "flexFillGaps", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "tracks", "flexDecay", "REAL NOT NULL DEFAULT 0.5")
            addColumnIfMissing(db, "tracks", "flexSliceLength", "INTEGER NOT NULL DEFAULT 100")
            addColumnIfMissing(db, "tracks", "flexLoopOffsetMs", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "flexComplex", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "flexGrainSize", "INTEGER NOT NULL DEFAULT 50")
            addColumnIfMissing(db, "tracks", "flexCrossfade", "REAL NOT NULL DEFAULT 0.5")
            addColumnIfMissing(db, "tracks", "articulationSetName", "TEXT NOT NULL DEFAULT ''")

            // MidiClipEntity (Regions) v5 columns
            addColumnIfMissing(db, "midi_clips", "sessionPlayerJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "midi_clips", "patternJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "midi_clips", "regionAutomationJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "midi_clips", "spatialVoiceIsolation", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_clips", "spatialFormat", "TEXT NOT NULL DEFAULT 'STEREO'")
            addColumnIfMissing(db, "midi_clips", "spatialIsolationMode", "TEXT NOT NULL DEFAULT 'ALL_VOICES'")
            addColumnIfMissing(db, "midi_clips", "spatialAmbienceRemoval", "REAL NOT NULL DEFAULT 0.5")

            // MidiNoteEntity v5 columns
            addColumnIfMissing(db, "midi_notes", "isMuted", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_notes", "isPositionLocked", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_notes", "midiChannel", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "midi_notes", "releaseVelocity", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "midi_notes", "articulationId", "INTEGER NOT NULL DEFAULT 0")

            // LiveLoopCellEntity v5 columns
            addColumnIfMissing(db, "live_loop_cells", "playbackSpeed", "REAL NOT NULL DEFAULT 1.0")
            addColumnIfMissing(db, "live_loop_cells", "flexEnabled", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "live_loop_cells", "smartTempoMode", "TEXT NOT NULL DEFAULT 'ON'")
            addColumnIfMissing(db, "live_loop_cells", "patternJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "live_loop_cells", "sessionPlayerJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "live_loop_cells", "cellAutomationJson", "TEXT NOT NULL DEFAULT ''")

            // LiveLoopSceneEntity v5 columns
            addColumnIfMissing(db, "live_loop_scenes", "triggerMode", "TEXT NOT NULL DEFAULT 'START_STOP'")
        }
    }

    /**
     * v5 -> v6: Added Logic Pro Guide (pp. 301-400) Track/Region Automation Lanes,
     * Aux Buses (1..8) & Sends, Mixer Groups (up to 64), Output FX Chain, Stereo Pan Spread,
     * MIDI FX, Effect Side Chain & Presets, Global Markers, Time/Key Signatures & Tempo.
     */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Projects v6 columns
            addColumnIfMissing(db, "projects", "outputFxJson", "TEXT NOT NULL DEFAULT '[]'")
            addColumnIfMissing(db, "projects", "groupsActive", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "projects", "globalKeySigsJson", "TEXT NOT NULL DEFAULT '[]'")
            addColumnIfMissing(db, "projects", "globalTempoJson", "TEXT NOT NULL DEFAULT '[]'")

            // Tracks v6 columns
            addColumnIfMissing(db, "tracks", "panMode", "TEXT NOT NULL DEFAULT 'BALANCE'")
            addColumnIfMissing(db, "tracks", "stereoPanSpread", "REAL NOT NULL DEFAULT 1.0")
            addColumnIfMissing(db, "tracks", "outputBusIndex", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "automationMode", "TEXT NOT NULL DEFAULT 'READ'")
            addColumnIfMissing(db, "tracks", "automationTarget", "TEXT NOT NULL DEFAULT 'TRACK'")
            addColumnIfMissing(db, "tracks", "visibleAutomationParam", "TEXT NOT NULL DEFAULT 'Volume'")
            addColumnIfMissing(db, "tracks", "midiFxJson", "TEXT NOT NULL DEFAULT '[]'")
            addColumnIfMissing(db, "tracks", "sendsJson", "TEXT NOT NULL DEFAULT '[]'")
            addColumnIfMissing(db, "tracks", "mixerGroupIds", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "tracks", "stepTrackTemplateJson", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "tracks", "isMultiOutEnabled", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "isAuxTrack", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "tracks", "auxBusIndex", "INTEGER NOT NULL DEFAULT 0")

            // Track Effects v6 columns
            addColumnIfMissing(db, "track_effects", "sideChainSourceTrackId", "INTEGER")
            addColumnIfMissing(db, "track_effects", "sideChainSourceBus", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "track_effects", "presetName", "TEXT NOT NULL DEFAULT 'Default'")

            // Track & Region Automation Lanes table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `track_automation_lanes` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `trackId` INTEGER NOT NULL,
                    `clipId` INTEGER,
                    `parameterId` TEXT NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `midiChannel` INTEGER NOT NULL,
                    `pointsJson` TEXT NOT NULL,
                    FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_automation_lanes_projectId` ON `track_automation_lanes` (`projectId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_automation_lanes_trackId` ON `track_automation_lanes` (`trackId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_automation_lanes_clipId` ON `track_automation_lanes` (`clipId`)")

            // Aux Buses table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `aux_buses` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `busIndex` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `volume` REAL NOT NULL,
                    `pan` REAL NOT NULL,
                    `panMode` TEXT NOT NULL,
                    `stereoPanSpread` REAL NOT NULL,
                    `isMuted` INTEGER NOT NULL,
                    `isSolo` INTEGER NOT NULL,
                    `isSoloSafe` INTEGER NOT NULL,
                    `outputBusIndex` INTEGER NOT NULL,
                    `effectsJson` TEXT NOT NULL,
                    `sendsJson` TEXT NOT NULL,
                    `automationMode` TEXT NOT NULL,
                    `mixerGroupIds` TEXT NOT NULL,
                    `colorIndex` INTEGER NOT NULL,
                    `hasTrack` INTEGER NOT NULL,
                    `sourceMultiOutTrackId` INTEGER,
                    `multiOutPieceLabel` TEXT NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_aux_buses_projectId` ON `aux_buses` (`projectId`)")

            // Mixer Groups table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `mixer_groups` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `groupNumber` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `isEnabled` INTEGER NOT NULL,
                    `propEditing` INTEGER NOT NULL,
                    `propRecord` INTEGER NOT NULL,
                    `propInput` INTEGER NOT NULL,
                    `propColor` INTEGER NOT NULL,
                    `autoMode` INTEGER NOT NULL,
                    `autoVolume` INTEGER NOT NULL,
                    `autoPan` INTEGER NOT NULL,
                    `autoMute` INTEGER NOT NULL,
                    `autoSolo` INTEGER NOT NULL,
                    `autoAllSends` INTEGER NOT NULL,
                    `autoIndividualSendsMask` INTEGER NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_mixer_groups_projectId` ON `mixer_groups` (`projectId`)")

            // Global Markers table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `global_markers` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `startBeat` REAL NOT NULL,
                    `lengthBeats` REAL NOT NULL,
                    `colorIndex` INTEGER NOT NULL,
                    `notes` TEXT NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_global_markers_projectId` ON `global_markers` (`projectId`)")

            // Global Time Signatures table
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `global_time_signatures` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `projectId` INTEGER NOT NULL,
                    `startBeat` REAL NOT NULL,
                    `numerator` INTEGER NOT NULL,
                    `denominator` INTEGER NOT NULL,
                    FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_global_time_signatures_projectId` ON `global_time_signatures` (`projectId`)")
        }
    }

    /**
     * v8 -> v9: Nondestructive Vocal Pitch Editing (AuraTune Lite-Melodyne) columns on `midi_clips`.
     * Original `audioFilePath` is never overwritten; tuned audio renders to `filesDir/tuned_clips/`.
     */
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "midi_clips", "tunedAudioPath", "TEXT")
            addColumnIfMissing(db, "midi_clips", "pitchEditsJson", "TEXT")
        }
    }

    /**
     * v9 -> v10: AuraChords MIDI FX per-track JSON configuration column on `tracks`.
     */
    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "tracks", "midiFxConfigJson", "TEXT")
        }
    }

    /**
     * v10 -> v11: Per-note MPE pitch bend curve JSON column on `midi_notes` (Cymatics SKETCH & MIDISketch).
     */
    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "midi_notes", "pitchCurveJson", "TEXT")
        }
    }

    /**
     * v11 -> v12: Frozen Track pre-fader audio cache path column on `tracks`.
     */
    val MIGRATION_11_12: Migration = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "tracks", "frozenAudioPath", "TEXT")
        }
    }

    /**
     * v12 -> v13: AuraOrbit generative MIDI FX JSON configuration column on `tracks`.
     */
    val MIGRATION_12_13: Migration = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "tracks", "orbitConfigJson", "TEXT")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13
    )

    internal fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx) == column) {
                    return true
                }
            }
        }
        return false
    }

    internal fun addColumnIfMissing(
        db: SupportSQLiteDatabase,
        table: String,
        column: String,
        definition: String
    ) {
        if (!hasColumn(db, table, column)) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
        }
    }
}
