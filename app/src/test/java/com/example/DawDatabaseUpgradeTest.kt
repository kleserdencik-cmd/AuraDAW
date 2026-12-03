package com.example

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.DawDatabase
import com.example.data.DawRepository
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DawDatabaseUpgradeTest {

    @Test
    fun openingLegacyVersion7DatabaseUpgradesCleanlyToVersion8AndSeedsModularDemo() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbFile = context.getDatabasePath("auradaw_local.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Simulate an existing v7 install on disk with legacy synth columns
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { legacyDb ->
            legacyDb.execSQL("CREATE TABLE projects (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL)")
            legacyDb.execSQL("CREATE TABLE tracks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, instrument TEXT NOT NULL, cutoff REAL NOT NULL)")
            legacyDb.version = 7
        }

        // Open through Room v8 — must fall back cleanly instead of throwing IllegalStateException
        val db = DawDatabase.getInstance(context)
        val count = db.dawDao().getProjectCount()
        assertEquals("Expected empty freshly migrated v8 DB", 0, count)

        val repo = DawRepository(db.dawDao())
        val demoId = repo.ensureInitialProject()
        val snap = repo.observeProjectSnapshot(demoId).first()
        assertTrue("Demo project must exist after seed", snap != null)
        assertTrue("Demo project must contain tracks", snap!!.tracks.isNotEmpty())
        val usedPluginIds = snap.tracks.map { it.track.instrumentPluginId }.toSet()
        assertTrue("Demo must use aura_init_synth", AuraPluginIds.INIT_SYNTH in usedPluginIds)
        assertTrue("Demo must use aura_drums_basic", AuraPluginIds.DRUMS_BASIC in usedPluginIds)
        assertTrue(
            "Every track plugin ID must resolve in AuraPluginRegistry",
            usedPluginIds.all { AuraPluginRegistry.getDescriptor(it) != null }
        )
    }

    @Test
    fun modularStarterPluginsRenderFiniteStereoAudio() {
        val sampleRate = 48000f
        val frames = 256
        val left = FloatArray(frames)
        val right = FloatArray(frames)

        val synth = AuraPluginRegistry.createInstrument(AuraPluginIds.INIT_SYNTH, sampleRate)
        synth.setParameter("wave", 0f)
        synth.setParameter("cutoff", 0.8f)
        synth.noteOn(60, 0.9f)
        synth.renderStereo(left, right, frames)
        val synthPeak = left.maxOf { kotlin.math.abs(it) }
        assertTrue("Aura Init should render audible non-zero PCM (peak=$synthPeak)", synthPeak > 0.001f)
        assertTrue("Aura Init output must be finite", left.all { it.isFinite() } && right.all { it.isFinite() })

        left.fill(0f)
        right.fill(0f)
        val drums = AuraPluginRegistry.createInstrument(AuraPluginIds.DRUMS_BASIC, sampleRate)
        drums.noteOn(36, 1.0f)
        drums.renderStereo(left, right, frames)
        val drumPeak = left.maxOf { kotlin.math.abs(it) }
        assertTrue("Aura Basic Drums should render audible kick PCM (peak=$drumPeak)", drumPeak > 0.01f)
        assertTrue("Aura Basic Drums output must be finite", left.all { it.isFinite() } && right.all { it.isFinite() })

        val eq = AuraPluginRegistry.createEffect(AuraPluginIds.CHANNEL_EQ, sampleRate)
        eq.processStereo(left, right, frames)
        assertTrue("Effect output must be finite", left.all { it.isFinite() } && right.all { it.isFinite() })
    }
}
