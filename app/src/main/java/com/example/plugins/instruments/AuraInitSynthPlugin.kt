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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TWO_PI_F = (2.0 * PI).toFloat()

/**
 * Aura Init (`aura_init_synth`):
 * Lightweight, rock-solid 12-voice polyphonic starter synthesizer with 4 core controls:
 * Wave (Saw/Square/Tri/Sine), Cutoff, Attack, Release.
 * Strictly zero heap allocations inside [renderStereo].
 */
object AuraInitSynthPlugin : AuraInstrumentPlugin {

    override val descriptor = AuraPluginDescriptor(
        id = AuraPluginIds.INIT_SYNTH,
        name = "Aura Init",
        shortDescription = "Чистый полифонический синт (4 ручки: Wave, Cutoff, Attack, Release)",
        kind = PluginKind.INSTRUMENT,
        category = PluginCategory.SYNTH,
        badge = "SYNTH",
        accentColor = 0xFF38BDF8,
        supportsExternalLibraries = false,
        parameters = listOf(
            PluginParamSpec(
                id = "wave",
                name = "Wave",
                min = 0f,
                max = 1f,
                defaultValue = 0f,
                valueLabels = listOf("Saw", "Square", "Tri", "Sine")
            ),
            PluginParamSpec(
                id = "cutoff",
                name = "Cutoff",
                min = 0f,
                max = 1f,
                defaultValue = 0.68f,
                formatter = { v ->
                    val hz = (120.0 * 115.0.pow(v.toDouble())).roundToInt()
                    if (hz >= 1000) String.format(java.util.Locale.US, "%.1f kHz", hz / 1000f) else "$hz Hz"
                }
            ),
            PluginParamSpec(
                id = "attack",
                name = "Attack",
                min = 0f,
                max = 1f,
                defaultValue = 0.06f,
                formatter = { v -> "${(3 + v * v * 650).roundToInt()} ms" }
            ),
            PluginParamSpec(
                id = "release",
                name = "Release",
                min = 0f,
                max = 1f,
                defaultValue = 0.30f,
                formatter = { v -> "${(25 + v * v * 1400).roundToInt()} ms" }
            )
        ),
        quickTileParamIds = listOf("wave", "cutoff", "attack", "release"),
        presets = listOf(
            AuraPluginPreset("init_saw", "Init Saw", mapOf("wave" to 0f, "cutoff" to 0.72f, "attack" to 0.04f, "release" to 0.28f)),
            AuraPluginPreset("warm_pad", "Warm Pad", mapOf("wave" to 0f, "cutoff" to 0.52f, "attack" to 0.34f, "release" to 0.64f)),
            AuraPluginPreset("soft_keys", "Soft Keys", mapOf("wave" to 0.67f, "cutoff" to 0.74f, "attack" to 0.02f, "release" to 0.42f)),
            AuraPluginPreset("sub_bass", "Clean Sub", mapOf("wave" to 1.0f, "cutoff" to 0.36f, "attack" to 0.02f, "release" to 0.22f)),
            AuraPluginPreset("square_lead", "Square Lead", mapOf("wave" to 0.33f, "cutoff" to 0.66f, "attack" to 0.02f, "release" to 0.20f))
        )
    )

    override fun createInstance(sampleRate: Float): AuraInstrumentInstance =
        AuraInitSynthInstance(sampleRate)
}

private class AuraInitSynthInstance(private val sampleRate: Float) : AuraInstrumentInstance {
    override val pluginId: String = AuraPluginIds.INIT_SYNTH

    private class Voice {
        var active = false
        var noteId = 0L
        var pitch = 60
        var velocity = 0.8f
        var phase1 = 0f
        var phase2 = 0f
        var env = 0f
        var envStage = 0 // 0=idle, 1=attack, 2=sustain, 3=release
        var ageSamples = 0
        var lpState = 0f
        var bpState = 0f
        var mpeBendTarget = 0f
        var mpeBendSmooth = 0f
    }

    private val voices = Array(12) { Voice() }
    private val sustainedFlags = BooleanArray(128)
    private var sustainDown = false
    private var pitchBendSemitones = 0f
    private var tuningCents = 0f
    private val mpeSmoothCoeff = (1.0 - exp(-1.0 / (0.003 * sampleRate.toDouble()))).toFloat().coerceIn(0.001f, 1f)

    private var waveParam = 0f
    private var cutoffParam = 0.68f
    private var attackParam = 0.06f
    private var releaseParam = 0.30f

    override fun setParameter(paramId: String, value: Float) {
        when (paramId) {
            "wave" -> waveParam = value.coerceIn(0f, 1f)
            "cutoff" -> cutoffParam = value.coerceIn(0.02f, 1f)
            "attack" -> attackParam = value.coerceIn(0f, 1f)
            "release" -> releaseParam = value.coerceIn(0f, 1f)
        }
    }

    override fun setPitchBend(semitones: Float) {
        pitchBendSemitones = semitones.coerceIn(-12f, 12f)
    }

    override fun setNotePitchBend(noteId: Long, semitoneOffset: Float) {
        if (noteId == 0L) return
        val clamped = semitoneOffset.coerceIn(-48f, 48f)
        for (i in voices.indices) {
            val v = voices[i]
            if (v.active && v.noteId == noteId) {
                v.mpeBendTarget = clamped
            }
        }
    }

    override fun setSustain(pressed: Boolean) {
        sustainDown = pressed
        if (!pressed) {
            for (p in 0 until 128) {
                if (sustainedFlags[p]) {
                    sustainedFlags[p] = false
                    releasePitch(p)
                }
            }
        }
    }

    override fun setTuningOffsetCents(cents: Float) {
        tuningCents = cents.coerceIn(-100f, 100f)
    }

    override fun noteOn(pitch: Int, velocity: Float) {
        noteOn(0L, pitch, velocity)
    }

    override fun noteOn(noteId: Long, pitch: Int, velocity: Float) {
        val p = pitch.coerceIn(0, 127)
        sustainedFlags[p] = false
        var chosen: Voice? = null
        var oldest: Voice = voices[0]
        for (i in voices.indices) {
            val v = voices[i]
            if (!v.active) {
                chosen = v
                break
            }
            if ((noteId != 0L && v.noteId == noteId) || (noteId == 0L && v.pitch == p)) {
                chosen = v
                break
            }
            if (v.ageSamples > oldest.ageSamples) {
                oldest = v
            }
        }
        val target = chosen ?: oldest
        target.active = true
        target.noteId = noteId
        target.pitch = p
        target.velocity = velocity.coerceIn(0.05f, 1f)
        target.phase1 = 0f
        target.phase2 = 0f
        target.env = 0f
        target.envStage = 1
        target.ageSamples = 0
        target.lpState = 0f
        target.bpState = 0f
        target.mpeBendTarget = 0f
        target.mpeBendSmooth = 0f
    }

    override fun noteOff(pitch: Int) {
        noteOff(0L, pitch)
    }

    override fun noteOff(noteId: Long, pitch: Int) {
        val p = pitch.coerceIn(0, 127)
        if (sustainDown) {
            sustainedFlags[p] = true
            return
        }
        if (noteId != 0L) {
            for (i in voices.indices) {
                val v = voices[i]
                if (v.active && v.noteId == noteId && v.envStage != 3) {
                    v.envStage = 3
                }
            }
        } else {
            releasePitch(p)
        }
    }

    private fun releasePitch(pitch: Int) {
        for (i in voices.indices) {
            val v = voices[i]
            if (v.active && v.pitch == pitch && v.envStage != 3) {
                v.envStage = 3
            }
        }
    }

    override fun allNotesOff() {
        sustainDown = false
        for (p in 0 until 128) sustainedFlags[p] = false
        for (i in voices.indices) {
            val v = voices[i]
            if (v.active) v.envStage = 3
        }
    }

    override fun getActiveVoiceCount(): Int {
        var c = 0
        for (i in voices.indices) if (voices[i].active) c++
        return c
    }

    override fun renderStereo(left: FloatArray, right: FloatArray, frames: Int) {
        left.fill(0f, 0, frames)
        right.fill(0f, 0, frames)

        val waveIdx = (waveParam * 3f).roundToInt().coerceIn(0, 3)
        val attackSec = 0.003f + attackParam * attackParam * 0.65f
        val releaseSec = 0.025f + releaseParam * releaseParam * 1.40f
        val attackStep = 1f / (attackSec * sampleRate).coerceAtLeast(16f)
        val releaseCoeff = exp(-4.5 / (releaseSec * sampleRate).coerceAtLeast(64f).toDouble()).toFloat()

        val cutoffHz = 120f * 115f.pow(cutoffParam)
        val fCoeff = (2.0 * sin(PI * (cutoffHz / sampleRate).coerceAtMost(0.42f).toDouble())).toFloat()
        val qDamp = 0.92f
        val globalSemi = pitchBendSemitones + tuningCents * 0.01f

        for (vi in voices.indices) {
            val v = voices[vi]
            if (!v.active) continue
            val baseFreq = FastDspMath.midiToFreqFast(v.pitch + globalSemi)
            val hasMpe = abs(v.mpeBendTarget) > 1e-4f || abs(v.mpeBendSmooth) > 1e-4f
            var inc1 = baseFreq / sampleRate
            var inc2 = (baseFreq * 1.0045f) / sampleRate
            val gain = v.velocity * 0.18f

            for (i in 0 until frames) {
                if (!v.active) break
                v.ageSamples++

                if (hasMpe && (i and 15) == 0) {
                    v.mpeBendSmooth += (v.mpeBendTarget - v.mpeBendSmooth) * (mpeSmoothCoeff * 16f).coerceAtMost(1f)
                    val mpeMult = FastDspMath.fastPow2(v.mpeBendSmooth / 12f)
                    val freq = (baseFreq * mpeMult).coerceIn(10f, sampleRate * 0.45f)
                    inc1 = freq / sampleRate
                    inc2 = (freq * 1.0045f) / sampleRate
                }

                when (v.envStage) {
                    1 -> {
                        v.env += attackStep
                        if (v.env >= 1f) {
                            v.env = 1f
                            v.envStage = 2
                        }
                    }
                    2 -> {
                        v.env = 0.80f + (v.env - 0.80f) * 0.9997f
                    }
                    3 -> {
                        v.env *= releaseCoeff
                        if (v.env < FastDspMath.VOICE_KILL_EPS) {
                            v.active = false
                            v.env = 0f
                            break
                        }
                    }
                }

                val s1 = osc(waveIdx, v.phase1)
                val s2 = osc(waveIdx, v.phase2)
                v.phase1 += inc1; if (v.phase1 >= 1f) v.phase1 -= 1f
                v.phase2 += inc2; if (v.phase2 >= 1f) v.phase2 -= 1f

                val monoIn = (s1 + s2) * 0.5f
                val hp = monoIn - v.lpState - qDamp * v.bpState
                v.bpState += fCoeff * hp
                v.lpState += fCoeff * v.bpState
                val filtered = v.lpState.coerceIn(-2.2f, 2.2f)

                val stereoDiff = (s1 - s2) * 0.10f
                left[i] += (filtered + stereoDiff) * v.env * gain
                right[i] += (filtered - stereoDiff) * v.env * gain
            }
        }
    }

    private fun osc(waveIdx: Int, phase: Float): Float = when (waveIdx) {
        0 -> 2f * phase - 1f                           // Saw
        1 -> if (phase < 0.5f) 0.85f else -0.85f       // Square
        2 -> 1f - 4f * abs(phase - 0.5f)               // Triangle
        else -> FastDspMath.fastSin01(phase)           // Sine
    }
}
