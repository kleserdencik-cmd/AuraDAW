package com.example.audio

import com.example.data.ChordItemEntity
import com.example.data.MidiNoteEntity
import com.example.data.SessionPlayerStyle
import com.example.data.SessionPlayerType
import org.json.JSONObject
import kotlin.random.Random

/**
 * Compact Pattern Generator config (replaces bloated multi-tab Session Player matrices).
 * Generates clean, musical Drums, Bass, or Chord/Key patterns directly into MIDI clips.
 */
data class SessionPlayerConfig(
    val playerType: String = SessionPlayerType.KEYBOARD.name,
    val style: String = SessionPlayerStyle.KB_BLOCK_CHORDS.name,
    val complexity: Float = 0.50f,
    val intensity: Float = 0.60f,
    val swing: Float = 0.0f,
    val seed: Int = 1
) {
    val playerTypeEnum: SessionPlayerType get() = SessionPlayerType.fromName(playerType)
    val styleEnum: SessionPlayerStyle get() = SessionPlayerStyle.fromName(style)

    fun toJson(): String = JSONObject().apply {
        put("pt", playerType)
        put("st", style)
        put("cx", complexity.toDouble())
        put("in", intensity.toDouble())
        put("sw", swing.toDouble())
        put("sd", seed)
    }.toString()

    companion object {
        fun fromJson(json: String?, fallbackType: SessionPlayerType = SessionPlayerType.KEYBOARD): SessionPlayerConfig {
            if (json.isNullOrBlank()) return defaultFor(fallbackType)
            return try {
                val o = JSONObject(json)
                val pt = SessionPlayerType.fromName(o.optString("pt", fallbackType.name))
                val st = SessionPlayerStyle.fromName(o.optString("st", defaultStyleFor(pt).name))
                SessionPlayerConfig(
                    playerType = pt.name,
                    style = st.name,
                    complexity = o.optDouble("cx", 0.5).toFloat().coerceIn(0f, 1f),
                    intensity = o.optDouble("in", 0.6).toFloat().coerceIn(0f, 1f),
                    swing = o.optDouble("sw", 0.0).toFloat().coerceIn(0f, 0.5f),
                    seed = o.optInt("sd", 1)
                )
            } catch (_: Exception) {
                defaultFor(fallbackType)
            }
        }

        fun defaultStyleFor(type: SessionPlayerType): SessionPlayerStyle = when (type) {
            SessionPlayerType.KEYBOARD -> SessionPlayerStyle.KB_BLOCK_CHORDS
            SessionPlayerType.BASS -> SessionPlayerStyle.BASS_MODERN
            SessionPlayerType.DRUMS -> SessionPlayerStyle.DRUM_POP_ROCK
        }

        fun defaultFor(type: SessionPlayerType): SessionPlayerConfig =
            SessionPlayerConfig(playerType = type.name, style = defaultStyleFor(type).name)
    }
}

object SessionPlayerEngine {

    fun generateNotes(
        clipId: Long,
        config: SessionPlayerConfig,
        regionStartBeat: Double,
        lengthBeats: Double,
        projectKeyRoot: Int,
        projectIsMinor: Boolean,
        chords: List<ChordItemEntity>
    ): List<MidiNoteEntity> {
        val rng = Random(config.seed * 7919 + config.style.hashCode())
        val safeLen = lengthBeats.coerceAtLeast(1.0)
        return when (config.playerTypeEnum) {
            SessionPlayerType.DRUMS -> generateDrums(clipId, config, safeLen, rng)
            SessionPlayerType.BASS -> generateBass(clipId, config, regionStartBeat, safeLen, projectKeyRoot, projectIsMinor, chords, rng)
            SessionPlayerType.KEYBOARD -> generateKeyboard(clipId, config, regionStartBeat, safeLen, projectKeyRoot, projectIsMinor, chords, rng)
        }
    }

    private fun swingOffset(beat: Double, swing: Float): Double {
        val step = ((beat * 4.0).toInt()) % 2
        return if (step == 1) swing * 0.12 else 0.0
    }

    private fun activeChordAt(
        globalBeat: Double,
        keyRoot: Int,
        isMinor: Boolean,
        chords: List<ChordItemEntity>
    ): Pair<Int, List<Int>> {
        val match = chords.lastOrNull { globalBeat >= it.startBeat && globalBeat < it.startBeat + it.lengthBeats }
        if (match != null) {
            val intervals = when (match.quality) {
                "Min" -> listOf(0, 3, 7)
                "Sus2" -> listOf(0, 2, 7)
                "Sus4" -> listOf(0, 5, 7)
                "Dim" -> listOf(0, 3, 6)
                "Aug" -> listOf(0, 4, 8)
                else -> listOf(0, 4, 7)
            }
            return (match.rootPitch % 12) to intervals
        }
        val bar = (globalBeat / 4.0).toInt() % 4
        val progOffsets = if (isMinor) listOf(0, 8, 3, 10) else listOf(0, 7, 9, 5)
        val root = (keyRoot + progOffsets[bar]) % 12
        val intervals = if (isMinor && (bar == 0)) listOf(0, 3, 7) else if (!isMinor && bar == 2) listOf(0, 3, 7) else listOf(0, 4, 7)
        return root to intervals
    }

    private fun generateDrums(
        clipId: Long,
        cfg: SessionPlayerConfig,
        lengthBeats: Double,
        rng: Random
    ): List<MidiNoteEntity> {
        val out = mutableListOf<MidiNoteEntity>()
        val totalSteps = (lengthBeats * 4.0).toInt().coerceAtLeast(4)
        val velBase = (68 + cfg.intensity * 52).toInt().coerceIn(40, 124)

        val kickSteps = when (cfg.styleEnum) {
            SessionPlayerStyle.DRUM_HOUSE -> setOf(0, 4, 8, 12)
            SessionPlayerStyle.DRUM_TRAP -> setOf(0, 6, 10)
            else -> setOf(0, 8, 10)
        }
        val snareSteps = when (cfg.styleEnum) {
            SessionPlayerStyle.DRUM_TRAP -> setOf(8)
            else -> setOf(4, 12)
        }

        for (s in 0 until totalSteps) {
            val stepInBar = s % 16
            val beat = s * 0.25 + swingOffset(s * 0.25, cfg.swing)
            if (beat >= lengthBeats) break

            if (stepInBar in kickSteps || (cfg.complexity > 0.65f && stepInBar == 14 && rng.nextFloat() < 0.5f)) {
                out += MidiNoteEntity(clipId = clipId, pitch = 36, startBeat = beat, durationBeats = 0.25, velocity = velBase)
            }
            if (stepInBar in snareSteps) {
                out += MidiNoteEntity(clipId = clipId, pitch = 38, startBeat = beat, durationBeats = 0.25, velocity = (velBase - 4).coerceAtLeast(40))
            }
            val hihatDensity = if (cfg.complexity > 0.55f) 1 else 2
            if (stepInBar % hihatDensity == 0) {
                val open = (stepInBar == 14 && cfg.complexity > 0.4f)
                val pitch = if (open) 46 else 42
                val v = if (stepInBar % 4 == 0) (velBase - 14) else (velBase - 30)
                out += MidiNoteEntity(clipId = clipId, pitch = pitch, startBeat = beat, durationBeats = 0.2, velocity = v.coerceIn(32, 118))
            }
        }
        return out
    }

    private fun generateBass(
        clipId: Long,
        cfg: SessionPlayerConfig,
        regionStartBeat: Double,
        lengthBeats: Double,
        keyRoot: Int,
        isMinor: Boolean,
        chords: List<ChordItemEntity>,
        rng: Random
    ): List<MidiNoteEntity> {
        val out = mutableListOf<MidiNoteEntity>()
        val stepBeats = if (cfg.complexity > 0.6f) 0.5 else 1.0
        val velBase = (74 + cfg.intensity * 44).toInt().coerceIn(45, 122)
        var beat = 0.0
        var idx = 0
        while (beat < lengthBeats - 0.01) {
            val (root, intervals) = activeChordAt(regionStartBeat + beat, keyRoot, isMinor, chords)
            val basePitch = 36 + root
            val pitch = when {
                idx % 4 == 0 -> basePitch
                cfg.styleEnum == SessionPlayerStyle.BASS_808 -> basePitch
                cfg.complexity > 0.5f && idx % 4 == 3 -> basePitch + (intervals.getOrNull(2) ?: 7)
                cfg.complexity > 0.7f && rng.nextFloat() < 0.35f -> basePitch + 12
                else -> basePitch
            }
            val dur = (stepBeats * 0.85).coerceAtMost(lengthBeats - beat)
            out += MidiNoteEntity(
                clipId = clipId,
                pitch = pitch.coerceIn(28, 60),
                startBeat = beat + swingOffset(beat, cfg.swing),
                durationBeats = dur.coerceAtLeast(0.15),
                velocity = (velBase - (if (idx % 2 == 1) 12 else 0)).coerceIn(35, 124)
            )
            beat += stepBeats
            idx++
        }
        return out
    }

    private fun generateKeyboard(
        clipId: Long,
        cfg: SessionPlayerConfig,
        regionStartBeat: Double,
        lengthBeats: Double,
        keyRoot: Int,
        isMinor: Boolean,
        chords: List<ChordItemEntity>,
        rng: Random
    ): List<MidiNoteEntity> {
        val out = mutableListOf<MidiNoteEntity>()
        val velBase = (66 + cfg.intensity * 46).toInt().coerceIn(40, 118)
        val isArp = cfg.styleEnum == SessionPlayerStyle.KB_ARPEGGIATED
        val stepBeats = when {
            isArp -> if (cfg.complexity > 0.55f) 0.25 else 0.5
            cfg.complexity > 0.65f -> 1.0
            else -> 2.0
        }
        var beat = 0.0
        var stepIdx = 0
        while (beat < lengthBeats - 0.01) {
            val (root, intervals) = activeChordAt(regionStartBeat + beat, keyRoot, isMinor, chords)
            val basePitch = 60 + root
            if (isArp) {
                val noteInterval = intervals[stepIdx % intervals.size] + if (stepIdx % 6 >= 3) 12 else 0
                out += MidiNoteEntity(
                    clipId = clipId,
                    pitch = (basePitch + noteInterval).coerceIn(48, 84),
                    startBeat = beat + swingOffset(beat, cfg.swing),
                    durationBeats = (stepBeats * 0.9).coerceAtMost(lengthBeats - beat).coerceAtLeast(0.15),
                    velocity = velBase
                )
            } else {
                val dur = (stepBeats * 0.92).coerceAtMost(lengthBeats - beat).coerceAtLeast(0.25)
                intervals.forEachIndexed { ni, iv ->
                    out += MidiNoteEntity(
                        clipId = clipId,
                        pitch = (basePitch + iv).coerceIn(48, 84),
                        startBeat = beat + swingOffset(beat, cfg.swing),
                        durationBeats = dur,
                        velocity = (velBase - ni * 4 + rng.nextInt(-3, 4)).coerceIn(36, 122)
                    )
                }
            }
            beat += stepBeats
            stepIdx++
        }
        return out
    }
}
