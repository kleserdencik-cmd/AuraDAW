package com.example.plugins.effects.vocal

import com.example.audio.DecodedAudioBuffer
import com.example.audio.ScaleCatalog
import com.example.audio.ScaleDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * Editable vocal note segment ("blob" / «колбаска») for Lite-Melodyne [AuraTunePitchEditor].
 */
data class VocalPitchBlob(
    val id: Int,
    val startSample: Int,
    val endSample: Int,
    val originalMidiFloat: Float,
    val targetMidiFloat: Float,
    val pitchTrack: FloatArray,
    val vibratoScale: Float = 1.0f,
    val driftFlatten: Float = 0.0f,
    val gainDb: Float = 0.0f
) {
    val lengthSamples: Int get() = (endSample - startSample).coerceAtLeast(1)

    val centerOffsetCents: Float
        get() = (targetMidiFloat - originalMidiFloat) * 100f

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VocalPitchBlob) return false
        return id == other.id &&
            startSample == other.startSample &&
            endSample == other.endSample &&
            originalMidiFloat == other.originalMidiFloat &&
            targetMidiFloat == other.targetMidiFloat &&
            vibratoScale == other.vibratoScale &&
            driftFlatten == other.driftFlatten &&
            gainDb == other.gainDb &&
            pitchTrack.contentEquals(other.pitchTrack)
    }

    override fun hashCode(): Int {
        var r = id
        r = 31 * r + startSample
        r = 31 * r + endSample
        r = 31 * r + originalMidiFloat.hashCode()
        r = 31 * r + targetMidiFloat.hashCode()
        r = 31 * r + vibratoScale.hashCode()
        r = 31 * r + driftFlatten.hashCode()
        r = 31 * r + gainDb.hashCode()
        r = 31 * r + pitchTrack.contentHashCode()
        return r
    }
}

data class VocalPitchAnalysisResult(
    val sampleRate: Int,
    val totalSamples: Int,
    val hopSamples: Int,
    val blobs: List<VocalPitchBlob>,
    val unvoicedRanges: List<IntRange>,
    val waveformPeaks: FloatArray
)

/**
 * Compact JSON serializer for saving/restoring user edits on vocal blobs in `MidiClipEntity.pitchEditsJson`.
 */
object VocalPitchEditsJson {
    data class SavedBlobEdit(
        val id: Int,
        val targetMidiFloat: Float,
        val vibratoScale: Float,
        val driftFlatten: Float,
        val gainDb: Float
    )

    fun serialize(blobs: List<VocalPitchBlob>): String {
        if (blobs.isEmpty()) return ""
        return blobs.joinToString(";") { b ->
            String.format(
                Locale.US,
                "%d:%.4f:%.3f:%.3f:%.2f",
                b.id,
                b.targetMidiFloat,
                b.vibratoScale,
                b.driftFlatten,
                b.gainDb
            )
        }
    }

    fun parse(json: String?): Map<Int, SavedBlobEdit> {
        if (json.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<Int, SavedBlobEdit>()
        for (entry in json.split(';')) {
            val parts = entry.split(':')
            if (parts.size < 5) continue
            val id = parts[0].toIntOrNull() ?: continue
            val target = parts[1].toFloatOrNull() ?: continue
            val vib = parts[2].toFloatOrNull() ?: 1f
            val drift = parts[3].toFloatOrNull() ?: 0f
            val gain = parts[4].toFloatOrNull() ?: 0f
            if (target.isFinite() && vib.isFinite() && drift.isFinite() && gain.isFinite()) {
                out[id] = SavedBlobEdit(
                    id = id,
                    targetMidiFloat = target.coerceIn(24f, 108f),
                    vibratoScale = vib.coerceIn(0f, 1.5f),
                    driftFlatten = drift.coerceIn(0f, 1f),
                    gainDb = gain.coerceIn(-12f, 12f)
                )
            }
        }
        return out
    }

    fun applySavedEdits(blobs: List<VocalPitchBlob>, json: String?): List<VocalPitchBlob> {
        val saved = parse(json)
        if (saved.isEmpty()) return blobs
        return blobs.map { b ->
            val e = saved[b.id]
            if (e != null) {
                b.copy(
                    targetMidiFloat = e.targetMidiFloat,
                    vibratoScale = e.vibratoScale,
                    driftFlatten = e.driftFlatten,
                    gainDb = e.gainDb
                )
            } else b
        }
    }
}

/**
 * Offline YIN vocal analyzer (~25 ms window, 10 ms hop) that segments an audio clip into
 * voiced editable pitch blobs («колбаски») and unvoiced consonant sections.
 */
object VocalPitchAnalyzer {

    suspend fun analyze(
        buffer: DecodedAudioBuffer,
        savedEditsJson: String? = null
    ): VocalPitchAnalysisResult = withContext(Dispatchers.Default) {
        analyzeSync(buffer.left, buffer.right, buffer.sampleRate, savedEditsJson)
    }

    fun analyzeSync(
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int,
        savedEditsJson: String? = null
    ): VocalPitchAnalysisResult {
        val total = minOf(left.size, right.size)
        if (total < 1024) {
            return VocalPitchAnalysisResult(
                sampleRate = sampleRate,
                totalSamples = total,
                hopSamples = (sampleRate * 0.010f).toInt().coerceAtLeast(128),
                blobs = emptyList(),
                unvoicedRanges = emptyList(),
                waveformPeaks = FloatArray(0)
            )
        }

        val mono = FloatArray(total) { i -> 0.5f * (left[i] + right[i]) }
        val hopSamples = (sampleRate * 0.010f).toInt().coerceIn(220, 512) // 10 ms hop
        val windowSamples = (sampleRate * 0.025f).toInt().coerceIn(768, 1200) // ~25 ms window
        val detector = YinPitchDetector(
            sampleRate = sampleRate.toFloat(),
            windowSize = windowSamples,
            minFreqHz = 75f,
            maxFreqHz = 1100f,
            yinThreshold = 0.18f
        )

        val frameCount = ((total - detector.requiredSamples) / hopSamples).coerceAtLeast(0) + 1
        val rawMidi = FloatArray(frameCount)
        val voicedFlags = BooleanArray(frameCount)
        val consonantFlags = BooleanArray(frameCount)
        val peaks = FloatArray(frameCount)

        for (f in 0 until frameCount) {
            val offset = (f * hopSamples).coerceAtMost((total - detector.requiredSamples).coerceAtLeast(0))
            // Frame peak for UI background waveform
            var pk = 0f
            val pkEnd = (offset + hopSamples).coerceAtMost(total)
            for (k in offset until pkEnd) {
                val a = abs(mono[k])
                if (a > pk) pk = a
            }
            peaks[f] = pk

            if (offset + detector.requiredSamples <= total) {
                detector.analyzeBlock(mono, offset)
                if (detector.isVoiced && detector.detectedHz > 65f) {
                    rawMidi[f] = VocalScaleSnapper.hzToMidiFloat(detector.detectedHz)
                    voicedFlags[f] = true
                } else {
                    consonantFlags[f] = detector.isConsonant || pk > 0.015f
                }
            }
        }

        // 3-frame median filter on voiced MIDI track to suppress isolated octave glitches
        val smoothMidi = rawMidi.copyOf()
        for (f in 1 until frameCount - 1) {
            if (voicedFlags[f] && voicedFlags[f - 1] && voicedFlags[f + 1]) {
                val a = rawMidi[f - 1]
                val b = rawMidi[f]
                val c = rawMidi[f + 1]
                smoothMidi[f] = maxOf(minOf(a, b), minOf(maxOf(a, b), c))
            }
        }

        // Fill single-frame unvoiced dropouts inside continuous vowels
        for (f in 1 until frameCount - 1) {
            if (!voicedFlags[f] && voicedFlags[f - 1] && voicedFlags[f + 1] && abs(smoothMidi[f - 1] - smoothMidi[f + 1]) < 0.75f) {
                voicedFlags[f] = true
                smoothMidi[f] = 0.5f * (smoothMidi[f - 1] + smoothMidi[f + 1])
            }
        }

        // Merge neighboring voiced frames of the same note into Pitch Blobs ("колбаски")
        val blobs = ArrayList<VocalPitchBlob>()
        val unvoicedRanges = ArrayList<IntRange>()
        var nextBlobId = 1

        var i = 0
        while (i < frameCount) {
            if (!voicedFlags[i]) {
                if (consonantFlags[i]) {
                    val uStart = i
                    while (i < frameCount && !voicedFlags[i] && consonantFlags[i]) i++
                    val s0 = (uStart * hopSamples).coerceIn(0, total)
                    val s1 = (i * hopSamples).coerceIn(s0, total)
                    if (s1 - s0 >= hopSamples * 2) {
                        unvoicedRanges.add(s0..s1)
                    }
                } else {
                    i++
                }
                continue
            }

            // Start new note blob
            val segStart = i
            var runningSum = smoothMidi[i]
            var runningCount = 1
            var anchor = smoothMidi[i]
            i++
            while (i < frameCount && voicedFlags[i]) {
                val cur = smoothMidi[i]
                // Split into a new blob if pitch jumps by more than 0.68 semitones from blob center
                if (abs(cur - anchor) > 0.68f && runningCount >= 3) {
                    break
                }
                runningSum += cur
                runningCount++
                anchor = runningSum / runningCount
                i++
            }

            // Keep blobs at least ~40 ms long (4 hops) so tiny transients stay untouched
            if (runningCount >= 4) {
                val track = FloatArray(runningCount) { idx -> smoothMidi[segStart + idx] }
                val sorted = track.copyOf().apply { sort() }
                val medianMidi = sorted[sorted.size / 2]
                val startSample = (segStart * hopSamples).coerceIn(0, total)
                val endSample = ((segStart + runningCount) * hopSamples + hopSamples).coerceIn(startSample + 1, total)
                blobs.add(
                    VocalPitchBlob(
                        id = nextBlobId++,
                        startSample = startSample,
                        endSample = endSample,
                        originalMidiFloat = medianMidi,
                        targetMidiFloat = medianMidi,
                        pitchTrack = track,
                        vibratoScale = 1.0f,
                        driftFlatten = 0.0f,
                        gainDb = 0.0f
                    )
                )
            } else {
                val s0 = (segStart * hopSamples).coerceIn(0, total)
                val s1 = ((segStart + runningCount) * hopSamples).coerceIn(s0, total)
                if (s1 > s0) unvoicedRanges.add(s0..s1)
            }
        }

        val hydrated = VocalPitchEditsJson.applySavedEdits(blobs, savedEditsJson)
        return VocalPitchAnalysisResult(
            sampleRate = sampleRate,
            totalSamples = total,
            hopSamples = hopSamples,
            blobs = hydrated,
            unvoicedRanges = unvoicedRanges,
            waveformPeaks = peaks
        )
    }

    /**
     * One-tap "✨ Выровнять всё по ладу": snaps all off-key blobs cleanly to nearest notes in [scale]
     * and applies gentle drift smoothing for natural studio tuning.
     */
    fun autoSnapAllToScale(
        blobs: List<VocalPitchBlob>,
        root: Int,
        scale: ScaleDefinition
    ): List<VocalPitchBlob> = blobs.map { b ->
        val snapped = VocalScaleSnapper.snapMidiFloatToScale(b.originalMidiFloat, root, scale)
        b.copy(
            targetMidiFloat = snapped,
            driftFlatten = maxOf(b.driftFlatten, 0.35f)
        )
    }

    /**
     * Pulls a single blob's center pitch toward nearest semitone (or scale note) by [percent01] (`0..1`).
     */
    fun applyPitchCenterStrength(
        blob: VocalPitchBlob,
        percent01: Float,
        root: Int,
        scale: ScaleDefinition,
        scaleLock: Boolean
    ): VocalPitchBlob {
        val ideal = if (scaleLock && scale.id != ScaleCatalog.CHROMATIC.id) {
            VocalScaleSnapper.snapMidiFloatToScale(blob.originalMidiFloat, root, scale)
        } else {
            round(blob.originalMidiFloat)
        }
        val blended = blob.originalMidiFloat + (ideal - blob.originalMidiFloat) * percent01.coerceIn(0f, 1f)
        return blob.copy(targetMidiFloat = blended)
    }
}
