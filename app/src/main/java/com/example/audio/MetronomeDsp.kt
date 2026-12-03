package com.example.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Standard A440 Hz tuning with optional fine-tune cents and global transpose.
 */
data class ProjectTuningConfig(
    val tuneCents: Float = 0f,      // -50..+50 ct (0 = A440.0 Hz)
    val globalTranspose: Int = 0    // -12..+12 semitones
) {
    val referenceA4Hz: Double
        get() = 440.0 * 2.0.pow(tuneCents.coerceIn(-50f, 50f) / 1200.0)
}

fun tunedMidiToFreq(pitch: Int, config: ProjectTuningConfig, keyRoot: Int = 0): Float {
    val transposedPitch = (pitch + config.globalTranspose).coerceIn(0, 127)
    val totalCents = config.tuneCents.coerceIn(-50f, 50f).toDouble()
    return (440.0 * 2.0.pow(((transposedPitch - 69) * 100.0 + totalCents) / 1200.0)).toFloat()
}

/**
 * Clean percussive metronome click configuration.
 */
data class KlopfgeistConfig(
    val barEnabled: Boolean = true,
    val barNote: Int = 88,      // E5
    val barVelocity: Int = 115,
    val groupEnabled: Boolean = false,
    val groupNote: Int = 81,    // A4
    val groupVelocity: Int = 95,
    val beatEnabled: Boolean = true,
    val beatNote: Int = 76,     // E4
    val beatVelocity: Int = 88,
    val divisionEnabled: Boolean = false,
    val divisionNote: Int = 72, // C4
    val divisionVelocity: Int = 62,
    val tone: Float = 0.55f,
    val volume: Float = 0.72f
)

/**
 * Real-time percussive click synthesizer (woodblock body + crisp transient).
 */
class KlopfgeistSynthesizer(private val sampleRate: Int = SAMPLE_RATE) {
    private var samplesLeft = 0
    private var totalSamples = 1
    private var phase1 = 0f
    private var phase2 = 0f
    private var freq1 = 1000f
    private var freq2 = 2400f
    private var amplitude = 0f
    private var toneAmount = 0.55f

    fun trigger(midiNote: Int, velocity: Int, config: KlopfgeistConfig) {
        val baseFreq = (440.0 * 2.0.pow((midiNote.coerceIn(36, 108) - 69) / 12.0)).toFloat()
        freq1 = baseFreq
        freq2 = baseFreq * 2.756f
        toneAmount = config.tone.coerceIn(0f, 1f)
        amplitude = (velocity.coerceIn(1, 127) / 127f) * config.volume.coerceIn(0f, 1f) * 0.48f
        totalSamples = (sampleRate * (0.024 + (1f - toneAmount) * 0.022)).toInt().coerceAtLeast(128)
        samplesLeft = totalSamples
        phase1 = 0f
        phase2 = 0f
    }

    fun mixInto(left: FloatArray, right: FloatArray, frameCount: Int) {
        if (samplesLeft <= 0 || amplitude <= 0.0001f) return
        val twoPi = (2.0 * PI).toFloat()
        for (i in 0 until frameCount) {
            if (samplesLeft <= 0) break
            val progress = 1f - (samplesLeft.toFloat() / totalSamples.toFloat())
            val bodyEnv = exp(-progress * 7.5).toFloat()
            val transientEnv = exp(-progress * 28.0).toFloat()
            val body = sin(phase1 * twoPi) * bodyEnv
            val overtone = sin(phase2 * twoPi) * transientEnv * (0.18f + toneAmount * 0.65f)
            val click = (body + overtone) * amplitude
            phase1 += freq1 / sampleRate
            if (phase1 >= 1f) phase1 -= 1f
            phase2 += freq2 / sampleRate
            if (phase2 >= 1f) phase2 -= 1f
            left[i] += click
            right[i] += click
            samplesLeft--
        }
    }
}
