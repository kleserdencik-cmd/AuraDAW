package com.example.ui.theme

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Compact UI preferences persisted in SharedPreferences so StudioUiState & Room stay lean.
 */
data class StudioUiPrefs(
    val uiScale: Float = 1.0f,
    val ghostNotesEnabled: Boolean = true,
    val scaleRoot: Int = 0, // 0 = C .. 11 = B
    val scaleId: String = "natural_minor",
    val scaleLockEnabled: Boolean = false,
    val chordStampId: String = "single_note",
    val strumMs: Float = 16f,
    val strumUp: Boolean = true,
    val humanizeVelocity: Int = 10,
    val humanizeTimingTicks: Int = 6,
    val pinnedPluginIds: Set<String> = emptySet()
)

class StudioUiPrefsStore(context: Context? = null) {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<StudioUiPrefs> = _state.asStateFlow()

    private fun loadInitial(): StudioUiPrefs {
        val p = prefs ?: return StudioUiPrefs()
        val rawScale = p.getFloat(KEY_UI_SCALE, 1.0f)
        val validScale = when {
            rawScale <= 0.80f -> 0.75f
            rawScale <= 0.92f -> 0.85f
            else -> 1.0f
        }
        val pinned = p.getStringSet(KEY_PINNED_PLUGINS, emptySet())?.toSet() ?: emptySet()
        return StudioUiPrefs(
            uiScale = validScale,
            ghostNotesEnabled = p.getBoolean(KEY_GHOST_NOTES, true),
            scaleRoot = p.getInt(KEY_SCALE_ROOT, 0).coerceIn(0, 11),
            scaleId = p.getString(KEY_SCALE_ID, "natural_minor") ?: "natural_minor",
            scaleLockEnabled = p.getBoolean(KEY_SCALE_LOCK, false),
            chordStampId = p.getString(KEY_CHORD_STAMP, "single_note") ?: "single_note",
            strumMs = p.getFloat(KEY_STRUM_MS, 16f).coerceIn(0f, 40f),
            strumUp = p.getBoolean(KEY_STRUM_UP, true),
            humanizeVelocity = p.getInt(KEY_HUMANIZE_VEL, 10).coerceIn(0, 20),
            humanizeTimingTicks = p.getInt(KEY_HUMANIZE_TICKS, 6).coerceIn(0, 15),
            pinnedPluginIds = pinned
        )
    }

    fun setUiScale(scale: Float) {
        val clamped = when {
            scale <= 0.80f -> 0.75f
            scale <= 0.92f -> 0.85f
            else -> 1.0f
        }
        _state.update { it.copy(uiScale = clamped) }
        prefs?.edit()?.putFloat(KEY_UI_SCALE, clamped)?.apply()
    }

    fun cycleUiScale(): Float {
        val next = when (_state.value.uiScale) {
            1.0f -> 0.85f
            0.85f -> 0.75f
            else -> 1.0f
        }
        setUiScale(next)
        return next
    }

    fun setGhostNotesEnabled(enabled: Boolean) {
        _state.update { it.copy(ghostNotesEnabled = enabled) }
        prefs?.edit()?.putBoolean(KEY_GHOST_NOTES, enabled)?.apply()
    }

    fun toggleGhostNotes() = setGhostNotesEnabled(!_state.value.ghostNotesEnabled)

    fun setScaleRoot(root: Int) {
        val safe = ((root % 12) + 12) % 12
        _state.update { it.copy(scaleRoot = safe) }
        prefs?.edit()?.putInt(KEY_SCALE_ROOT, safe)?.apply()
    }

    fun setScaleId(id: String) {
        _state.update { it.copy(scaleId = id) }
        prefs?.edit()?.putString(KEY_SCALE_ID, id)?.apply()
    }

    fun setScaleLockEnabled(enabled: Boolean) {
        _state.update { it.copy(scaleLockEnabled = enabled) }
        prefs?.edit()?.putBoolean(KEY_SCALE_LOCK, enabled)?.apply()
    }

    fun toggleScaleLock() = setScaleLockEnabled(!_state.value.scaleLockEnabled)

    fun setChordStampId(id: String) {
        _state.update { it.copy(chordStampId = id) }
        prefs?.edit()?.putString(KEY_CHORD_STAMP, id)?.apply()
    }

    fun togglePinnedPlugin(pluginId: String) {
        val current = _state.value.pinnedPluginIds
        val updated = if (pluginId in current) current - pluginId else current + pluginId
        _state.update { it.copy(pinnedPluginIds = updated) }
        prefs?.edit()?.putStringSet(KEY_PINNED_PLUGINS, updated.toSet())?.apply()
    }

    fun updateStrumHumanize(
        strumMs: Float = _state.value.strumMs,
        strumUp: Boolean = _state.value.strumUp,
        humanizeVelocity: Int = _state.value.humanizeVelocity,
        humanizeTimingTicks: Int = _state.value.humanizeTimingTicks
    ) {
        val ms = strumMs.coerceIn(0f, 40f)
        val vel = humanizeVelocity.coerceIn(0, 20)
        val ticks = humanizeTimingTicks.coerceIn(0, 15)
        _state.update {
            it.copy(
                strumMs = ms,
                strumUp = strumUp,
                humanizeVelocity = vel,
                humanizeTimingTicks = ticks
            )
        }
        prefs?.edit()
            ?.putFloat(KEY_STRUM_MS, ms)
            ?.putBoolean(KEY_STRUM_UP, strumUp)
            ?.putInt(KEY_HUMANIZE_VEL, vel)
            ?.putInt(KEY_HUMANIZE_TICKS, ticks)
            ?.apply()
    }

    companion object {
        private const val PREFS_NAME = "aura_daw_ui_prefs"
        private const val KEY_UI_SCALE = "ui_scale"
        private const val KEY_GHOST_NOTES = "ghost_notes_enabled"
        private const val KEY_SCALE_ROOT = "scale_root"
        private const val KEY_SCALE_ID = "scale_id"
        private const val KEY_SCALE_LOCK = "scale_lock_enabled"
        private const val KEY_CHORD_STAMP = "chord_stamp_id"
        private const val KEY_STRUM_MS = "strum_ms"
        private const val KEY_STRUM_UP = "strum_up"
        private const val KEY_HUMANIZE_VEL = "humanize_velocity"
        private const val KEY_HUMANIZE_TICKS = "humanize_timing_ticks"
        private const val KEY_PINNED_PLUGINS = "pinned_plugin_ids"
    }
}

val LocalStudioUiPrefsStore = staticCompositionLocalOf { StudioUiPrefsStore(null) }
val LocalStudioUiPrefs = compositionLocalOf { StudioUiPrefs() }
