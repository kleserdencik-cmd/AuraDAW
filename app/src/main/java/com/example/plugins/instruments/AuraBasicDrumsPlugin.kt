package com.example.plugins.instruments

import com.example.audio.FastDspMath
import com.example.plugins.AuraInstrumentInstance
import com.example.plugins.AuraInstrumentPlugin
import com.example.plugins.AuraPluginDescriptor
import com.example.plugins.AuraPluginIds
import com.example.plugins.AuraPluginPreset
import com.example.plugins.PluginCategory
import com.example.plugins.PluginKind
import com.example.plugins.PluginParamSpec
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

private const val TWO_PI_DRUM = (2.0 * PI).toFloat()

/**
 * Aura Basic Drums (`aura_drums_basic`):
 * Compact 8-voice synthesized drum kit for Drum Pads & Step Sequencer.
 * Voices: Kick (35/36), Rim (37), Snare (38/40), Clap (39), Closed Hat (42/44), Open Hat (46), Toms.
 * Strictly zero heap allocations inside [renderStereo].
 */
object AuraBasicDrumsPlugin : AuraInstrumentPlugin {

    override val descriptor = AuraPluginDescriptor(
        id = AuraPluginIds.DRUMS_BASIC,
        name = "Aura Basic Drums",
        shortDescription = "Компактная 8-голосная драм-машина для пэдов и Step Sequencer",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.DRUMS,
        badge = "DRUMS",
        accentColor = 0xFFFF9F0A,
        supportsExternalLibraries = false,
        isDrumInstrument = true,
        parameters = listOf(
            PluginParamSpec("punch", "Punch", 0f, 1f, 0.65f, "%"),
            PluginParamSpec("tone", "Tone", 0f, 1f, 0.55f, "%"),
            PluginParamSpec("decay", "Decay", 0f, 1f, 0.50f, "%"),
            PluginParamSpec("level", "Level", 0f, 1f, 0.85f, "%")
        ),
        quickTileParamIds = listOf("punch", "tone", "decay", "level"),
        presets = listOf(
            AuraPluginPreset("drums_808", "808 Studio", mapOf("punch" to 0.72f, "tone" to 0.52f, "decay" to 0.58f, "level" to 0.86f)),
            AuraPluginPreset("drums_club", "Tight Club", mapOf("punch" to 0.82f, "tone" to 0.68f, "decay" to 0.36f, "level" to 0.88f)),
            AuraPluginPreset("drums_lofi", "Dusty Lo-Fi", mapOf("punch" to 0.45f, "tone" to 0.30f, "decay" to 0.44f, "level" to 0.80f)),
            AuraPluginPreset("drums_trap", "Trap Heavy", mapOf("punch" to 0.90f, "tone" to 0.60f, "decay" to 0.74f, "level" to 0.90f))
        )
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraBasicDrumsInstance(sampleRate)
}

private class AuraBasicDrumsInstance(private val sampleRate: Float) : AuraInstrumentInstance {
    override val pluginId: String = AuraPluginIds.DRUMS_BASIC

    private class DrumVoice {
        var active = false
        var pitch = 36
        var velocity = 0.9f
        var phase1 = 0f
        var phase2 = 0f
        var lpState = 0f
        var ageSamples = 0
        var noiseSeed = 135791

        fun nextNoise(): Float {
            noiseSeed = noiseSeed * 1664525 + 1013904223
            return ((noiseSeed ushr 16) and 0x7FFF) / 16384f - 1f
        }
    }

    private val voices = Array(8) { idx -> DrumVoice().also { it.noiseSeed = 88421 + idx * 7919 } }

    private var punchParam = 0.65f
    private var toneParam = 0.55f
    private var decayParam = 0.50f
    private var levelParam = 0.85f

    override fun setParameter(paramId: String, value: Float) {
        when (paramId) {
            "punch" -> punchParam = value.coerceIn(0f, 1f)
            "tone" -> toneParam = value.coerceIn(0f, 1f)
            "decay" -> decayParam = value.coerceIn(0f, 1f)
            "level" -> levelParam = value.coerceIn(0f, 1f)
        }
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        val p = pitch.coerceIn(0, 127)
        // Closed hi-hat chokes open hi-hat cleanly
        if (p == 42 || p == 44) {
            for (i in voices.indices) {
                if (voices[i].active && voices[i].pitch == 46) voices[i].active = false
            }
        }
        var chosen: DrumVoice? = null
        var oldest = voices[0]
        for (i in voices.indices) {
            val v = voices[i]
            if (!v.active) {
                chosen = v
                break
            }
            if (v.pitch == p) {
                chosen = v
                break
            }
            if (v.ageSamples > oldest.ageSamples) oldest = v
        }
        val target = chosen ?: oldest
        target.active = true
        target.pitch = p
        target.velocity = velocity.coerceIn(0.05f, 1f)
        target.phase1 = 0f
        target.phase2 = 0f
        target.lpState = 0f
        target.ageSamples = 0
    }

    override fun noteOff(pitch: Int) {
        // One-shot percussive drums ignore noteOff
    }

    override fun allNotesOff() {
        for (i in voices.indices) voices[i].active = false
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in voices.indices) if (voices[i].active) c++
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        left.fill(0f, 0, frames)
        right.fill(0f, 0, frames)

        val masterScale = 0.46f * (0.35f + levelParam * 0.85f)
        val decayMult = 0.55f + decayParam * 1.10f
        val toneScale = 0.65f + toneParam * 0.70f
        val punchDrive = 1.0f + punchParam * 0.85f

        for (vi in voices.indices) {
            val v = voices[vi]
            if (!v.active) continue
            val vel = v.velocity * masterScale

            for (i in 0 until frames) {
                if (!v.active) break
                val t = v.ageSamples / sampleRate
                v.ageSamples++

                var sample = 0f
                var panOffset = 0f

                when (v.pitch) {
                    35, 36 -> { // Kick
                        val maxT = 0.36f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val freq = (46f + 135f * punchParam * FastDspMath.fastExp(-t * 38f)) * (0.85f + toneParam * 0.3f)
                        v.phase1 += freq / sampleRate
                        if (v.phase1 >= 1f) v.phase1 -= 1f
                        val amp = FastDspMath.fastExp(-t * (9.5f / decayMult))
                        val click = FastDspMath.fastExp(-t * 160f) * 0.36f * punchParam
                        sample = FastDspMath.fastTanh(FastDspMath.fastSin01(v.phase1) * punchDrive + click) * amp * vel * 1.25f
                    }
                    38, 40 -> { // Snare
                        val maxT = 0.28f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val toneFreq = (175f + 70f * FastDspMath.fastExp(-t * 45f)) * toneScale
                        v.phase1 += toneFreq / sampleRate
                        if (v.phase1 >= 1f) v.phase1 -= 1f
                        val body = FastDspMath.fastSin01(v.phase1) * FastDspMath.fastExp(-t * (18f / decayMult)) * 0.55f
                        val noise = v.nextNoise()
                        val hpNoise = noise - v.lpState
                        v.lpState += (0.16f + toneParam * 0.24f) * hpNoise
                        val snap = hpNoise * FastDspMath.fastExp(-t * (14f / decayMult)) * (0.60f + punchParam * 0.25f)
                        sample = (body + snap) * vel
                    }
                    39 -> { // Clap
                        val maxT = 0.30f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val burst = when {
                            t < 0.010f -> 1f
                            t < 0.020f -> 0.85f
                            t < 0.032f -> 0.95f
                            else -> FastDspMath.fastExp(-(t - 0.032f) * (18f / decayMult))
                        }
                        val n = v.nextNoise()
                        val bp = (n - v.lpState) * 0.72f
                        v.lpState += (0.20f + toneParam * 0.25f) * (n - v.lpState)
                        sample = bp * burst * vel * 0.95f
                        panOffset = 0.12f
                    }
                    42, 44 -> { // Closed Hi-Hat
                        val maxT = 0.085f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val n = v.nextNoise()
                        val hp = n - v.lpState
                        v.lpState += (0.50f + toneParam * 0.28f) * hp
                        val amp = FastDspMath.fastExp(-t * (52f / decayMult))
                        sample = hp * amp * vel * 0.60f
                        panOffset = -0.18f
                    }
                    46 -> { // Open Hi-Hat
                        val maxT = 0.38f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val n = v.nextNoise()
                        val hp = n - v.lpState
                        v.lpState += (0.48f + toneParam * 0.28f) * hp
                        val amp = FastDspMath.fastExp(-t * (8.5f / decayMult))
                        sample = hp * amp * vel * 0.56f
                        panOffset = -0.18f
                    }
                    37 -> { // Rimshot
                        if (t > 0.07f) { v.active = false; break }
                        v.phase1 += (880f * toneScale) / sampleRate
                        if (v.phase1 >= 1f) v.phase1 -= 1f
                        v.phase2 += (1440f * toneScale) / sampleRate
                        if (v.phase2 >= 1f) v.phase2 -= 1f
                        val amp = FastDspMath.fastExp(-t * 65f)
                        sample = (FastDspMath.fastSin01(v.phase1) * 0.6f + FastDspMath.fastSin01(v.phase2) * 0.4f) * amp * vel * 0.85f
                        panOffset = 0.20f
                    }
                    else -> { // Toms / Perc
                        val maxT = 0.32f * decayMult
                        if (t > maxT) { v.active = false; break }
                        val base = (88f + ((v.pitch - 36).coerceIn(0, 24) * 14f)) * toneScale
                        val freq = base + base * 0.65f * FastDspMath.fastExp(-t * 25f)
                        v.phase1 += freq / sampleRate
                        if (v.phase1 >= 1f) v.phase1 -= 1f
                        val amp = FastDspMath.fastExp(-t * (10.5f / decayMult))
                        sample = FastDspMath.fastSin01(v.phase1) * amp * vel * 0.90f
                        panOffset = ((v.pitch % 5) - 2) * 0.12f
                    }
                }

                left[i] += sample * (1f - panOffset)
                right[i] += sample * (1f + panOffset)
            }
        }
    }
}
