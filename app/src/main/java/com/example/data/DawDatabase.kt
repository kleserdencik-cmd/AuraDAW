package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        TrackEntity::class,
        MidiClipEntity::class,
        MidiNoteEntity::class,
        TrackEffectEntity::class,
        CustomPatchEntity::class,
        BrowserFavoriteEntity::class,
        SampleFolderEntity::class,
        ChordItemEntity::class,
        LiveLoopCellEntity::class,
        LiveLoopSceneEntity::class,
        TrackAutomationLaneEntity::class,
        AuxBusEntity::class,
        GlobalMarkerEntity::class,
        GlobalTimeSignatureEntity::class
    ],
    version = 13,
    exportSchema = true
)
abstract class DawDatabase : RoomDatabase() {
    abstract fun dawDao(): DawDao

    companion object {
        @Volatile
        private var INSTANCE: DawDatabase? = null

        fun getInstance(context: Context): DawDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DawDatabase::class.java,
                    "auradaw_local.db"
                )
                    .addMigrations(*DawMigrations.ALL_MIGRATIONS)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
