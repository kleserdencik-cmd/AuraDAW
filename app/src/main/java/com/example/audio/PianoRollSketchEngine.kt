package com.example.audio

import com.example.plugins.effects.vocal.VocalPitchAnalysisResult
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Brush sub-modes for the Piano Roll `✏️ Рисовать` (Cymatics SKETCH) tool.
 */
enum class SketchBrushMode(val label: String) {
    MELODY("Мелодия"),
    SLIDE_LINE("Слайд-линия")
}

/**
 * Instant harmony layering for `✏️ Рисовать` (`Мелодия`) mode.
 */
enum class SketchHarmonyLayer(val label: String) {
    SINGLE("1 голос"),
    OCTAVE("+ Октава"),
    SCALE_THIRD("+ Терция")
}

/**
 * Raw finger stroke sample captured on the Piano Roll canvas in beat / continuous-MIDI coordinates.
 */
data class RawStrokeSample(
    val beat: Double,
    val midiFloat: Float,
    val timeMs: Long
)

/**
 * Pure note draft produced by [PianoRollSketchEngine] before persisting to Room as [com.example.data.MidiNoteEntity].
 */
data class SketchedNoteDraft(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int,
    val pitchCurveJson: String? = null
)

/**
 * Pure-Kotlin algorithmic engine powering:
 *  1. `✏️ Рисовать` -> **Мелодия** (scale-locked quantized melody + velocity from stroke speed + harmony layers)
 *  2. `✏️ Рисовать` -> **Слайд-линия** (single MPE note with RDP-simplified [NotePitchCurve])
 *  3. `🎙️ Напеть` (Hum-to-MIDI conversion from [VocalPitchAnalysisResult] preserving vocal glides/vibrato in [NotePitchCurve])
 */
object PianoRollSketchEngine {

    /**
     * Converts a finger stroke into clean quantized MIDI notes strictly snapped to [scale] & [scaleRoot]
     * and the rhythm grid [gridStepBeats]. Holding pitch sustains a single note; moving up/down
     * triggers new scale-degree notes; stroke speed modulates MIDI velocity.
     */
    fun convertStrokeToMelodyNotes(
        samples: List<RawStrokeSample>,
        scaleRoot: Int,
        scale: ScaleDefinition,
        gridStepBeats: Double,
        harmonyLayer: SketchHarmonyLayer = SketchHarmonyLayer.SINGLE,
        clipLengthBeats: Double = 64.0,
        minPitch: Int = 24,
        maxPitch: Int = 96
    ): List<SketchedNoteDraft> {
        if (samples.isEmpty()) return emptyList()
        val ordered = samples.sortedBy { it.beat }
        val step = gridStepBeats.coerceIn(0.125, 2.0)

        val firstBeat = (floor(ordered.first().beat / step) * step).coerceAtLeast(0.0)
        val rawLastBeat = ordered.last().beat
        val endBeat = max(firstBeat + step, ceil(rawLastBeat / step) * step)
            .coerceAtMost(clipLengthBeats.coerceAtLeast(firstBeat + step))

        val slotCount = ((endBeat - firstBeat) / step).roundToInt().coerceIn(1, 512)
        val slotPitches = IntArray(slotCount)
        val slotVelocities = IntArray(slotCount)

        for (sIdx in 0 until slotCount) {
            val slotStart = firstBeat + sIdx * step
            val slotEnd = slotStart + step
            val slotMid = slotStart + step * 0.5

            var midiSum = 0.0
            var speedSum = 0.0
            var count = 0
            for (k in ordered.indices) {
                val pt = ordered[k]
                if (pt.beat >= slotStart && pt.beat <= slotEnd) {
                    midiSum += pt.midiFloat.toDouble()
                    if (k > 0) {
                        val prev = ordered[k - 1]
                        val dtSec = ((pt.timeMs - prev.timeMs).coerceAtLeast(4L)) / 1000.0
                        val dBeats = abs(pt.beat - prev.beat)
                        val dSemi = abs(pt.midiFloat - prev.midiFloat).toDouble()
                        speedSum += hypot(dBeats * 4.0, dSemi) / dtSec
                    }
                    count++
                }
            }

            val chosenMidiFloat: Float
            val avgSpeed: Double
            if (count > 0) {
                chosenMidiFloat = (midiSum / count).toFloat()
                avgSpeed = speedSum / count
            } else {
                // Interpolate linearly between nearest left & right stroke samples
                val nearest = interpolateSampleAtBeat(ordered, slotMid)
                chosenMidiFloat = nearest.first
                avgSpeed = nearest.second
            }

            val snappedPitch = ScaleCatalog.snapPitchToScale(
                pitch = chosenMidiFloat.roundToInt(),
                root = scaleRoot,
                scale = scale,
                minPitch = minPitch,
                maxPitch = maxPitch
            )
            slotPitches[sIdx] = snappedPitch
            // Expressive musical velocity mapping from stroke velocity (68..122)
            val normSpeed = (avgSpeed / 28.0).coerceIn(0.0, 1.0)
            slotVelocities[sIdx] = (72 + (normSpeed * 48.0).roundToInt()).coerceIn(60, 124)
        }

        // Merge contiguous slots holding the exact same pitch into sustained notes
        val primaryNotes = ArrayList<SketchedNoteDraft>(slotCount)
        var runStartIdx = 0
        while (runStartIdx < slotCount) {
            val pitch = slotPitches[runStartIdx]
            var runEndIdx = runStartIdx + 1
            var velPeak = slotVelocities[runStartIdx]
            while (runEndIdx < slotCount && slotPitches[runEndIdx] == pitch) {
                if (slotVelocities[runEndIdx] > velPeak) velPeak = slotVelocities[runEndIdx]
                runEndIdx++
            }
            val startBeat = firstBeat + runStartIdx * step
            val durBeats = ((runEndIdx - runStartIdx) * step).coerceAtLeast(step)
            primaryNotes.add(
                SketchedNoteDraft(
                    pitch = pitch,
                    startBeat = startBeat,
                    durationBeats = durBeats,
                    velocity = velPeak
                )
            )
            runStartIdx = runEndIdx
        }

        if (harmonyLayer == SketchHarmonyLayer.SINGLE) return primaryNotes

        val layered = ArrayList<SketchedNoteDraft>(primaryNotes.size * 2)
        for (note in primaryNotes) {
            layered.add(note)
            val harmonyPitch = when (harmonyLayer) {
                SketchHarmonyLayer.SINGLE -> null
                SketchHarmonyLayer.OCTAVE -> {
                    val up = note.pitch + 12
                    if (up <= maxPitch) up else (note.pitch - 12).takeIf { it >= minPitch }
                }
                SketchHarmonyLayer.SCALE_THIRD -> {
                    if (scale.id == ScaleCatalog.CHROMATIC.id) {
                        (note.pitch + 4).takeIf { it <= maxPitch }
                    } else {
                        val chord = ScaleCatalog.buildDiatonicChord(
                            basePitch = note.pitch,
                            root = scaleRoot,
                            scale = scale,
                            degrees = listOf(0, 2),
                            minPitch = minPitch,
                            maxPitch = maxPitch
                        )
                        chord.getOrNull(1)
                    }
                }
            }
            if (harmonyPitch != null && harmonyPitch != note.pitch) {
                layered.add(
                    note.copy(
                        pitch = harmonyPitch,
                        velocity = (note.velocity * 0.84f).roundToInt().coerceIn(48, 120)
                    )
                )
            }
        }
        return layered
    }

    /**
     * Converts a continuous finger stroke into ONE long MPE note whose [NotePitchCurve]
     * tracks every rise, drop, and bend (simplified with Ramer-Douglas-Peucker).
     */
    fun convertStrokeToSlideNote(
        samples: List<RawStrokeSample>,
        scaleRoot: Int,
        scale: ScaleDefinition,
        scaleLockEnabled: Boolean,
        gridStepBeats: Double,
        clipLengthBeats: Double = 64.0,
        minPitch: Int = 24,
        maxPitch: Int = 96
    ): SketchedNoteDraft? {
        if (samples.isEmpty()) return null
        val ordered = samples.sortedBy { it.beat }
        val step = gridStepBeats.coerceIn(0.0625, 2.0)

        val rawStart = ordered.first().beat.coerceAtLeast(0.0)
        val rawEnd = ordered.last().beat.coerceAtLeast(rawStart + max(step, 0.25))
        val snappedStart = if (gridStepBeats > 0.063) {
            (round(rawStart / step) * step).coerceAtLeast(0.0)
        } else {
            rawStart
        }
        val rawDuration = (rawEnd - rawStart).coerceAtLeast(max(step, 0.25))
        val finalDuration = rawDuration.coerceAtMost((clipLengthBeats - snappedStart).coerceAtLeast(0.25))

        val firstMidi = ordered.first().midiFloat.roundToInt().coerceIn(minPitch, maxPitch)
        val basePitch = if (scaleLockEnabled && scale.id != ScaleCatalog.CHROMATIC.id) {
            ScaleCatalog.snapPitchToScale(firstMidi, scaleRoot, scale, minPitch, maxPitch)
        } else {
            firstMidi
        }

        val spanBeats = (ordered.last().beat - ordered.first().beat).coerceAtLeast(1e-4)
        val rawPoints = ArrayList<PitchPoint>(ordered.size)
        for (s in ordered) {
            val t = ((s.beat - ordered.first().beat) / spanBeats).toFloat().coerceIn(0f, 1f)
            val semi = (s.midiFloat - basePitch.toFloat())
                .coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
            rawPoints.add(PitchPoint(t = t, semitones = semi, curve = 0f))
        }

        val simplified = simplifyPointsRdp(rawPoints, epsilon = 0.22f, maxPoints = 20)
        val curve = NotePitchCurve(points = simplified).normalized()

        // Velocity based on average gesture energy
        var speedSum = 0.0
        for (i in 1 until ordered.size) {
            val dtSec = ((ordered[i].timeMs - ordered[i - 1].timeMs).coerceAtLeast(4L)) / 1000.0
            speedSum += hypot(
                abs(ordered[i].beat - ordered[i - 1].beat) * 4.0,
                abs(ordered[i].midiFloat - ordered[i - 1].midiFloat).toDouble()
            ) / dtSec
        }
        val avgSpeed = if (ordered.size > 1) speedSum / (ordered.size - 1) else 8.0
        val velocity = (82 + ((avgSpeed / 30.0).coerceIn(0.0, 1.0) * 38.0).roundToInt()).coerceIn(70, 122)

        return SketchedNoteDraft(
            pitch = basePitch,
            startBeat = snappedStart,
            durationBeats = finalDuration,
            velocity = velocity,
            pitchCurveJson = if (curve.isFlat) null else curve.toJson()
        )
    }

    /**
     * Converts voiced vocal pitch blobs from [VocalPitchAnalysisResult] (`🎙️ Напеть`) into
     * editable MIDI notes snapped to [scale] and [bpm], preserving smooth vocal glides/vibrato
     * inside each note's [NotePitchCurve].
     */
    fun convertVocalBlobsToMidiNotes(
        result: VocalPitchAnalysisResult,
        bpm: Double,
        scaleRoot: Int,
        scale: ScaleDefinition,
        scaleLockEnabled: Boolean,
        gridStepBeats: Double = 0.25,
        insertStartBeat: Double = 0.0,
        maxClipBeats: Double = 64.0,
        minPitch: Int = 24,
        maxPitch: Int = 96
    ): List<SketchedNoteDraft> {
        if (result.blobs.isEmpty() || result.sampleRate <= 0) return emptyList()
        val beatsPerSample = bpm.coerceIn(40.0, 240.0) / (60.0 * result.sampleRate.toDouble())
        val firstBlobSample = result.blobs.minOf { it.startSample }
        val step = gridStepBeats.coerceIn(0.125, 1.0)
        val out = ArrayList<SketchedNoteDraft>(result.blobs.size)

        for (blob in result.blobs) {
            val relStartBeats = (blob.startSample - firstBlobSample) * beatsPerSample
            val rawDurBeats = blob.lengthSamples * beatsPerSample
            if (rawDurBeats < 0.06) continue

            val absStartRaw = insertStartBeat + relStartBeats
            val snappedStart = (round(absStartRaw / step) * step).coerceAtLeast(0.0)
            if (snappedStart >= maxClipBeats) continue
            val snappedDur = max(step * 0.5, round(rawDurBeats / (step * 0.5)) * (step * 0.5))
                .coerceAtMost((maxClipBeats - snappedStart).coerceAtLeast(0.125))

            val rawPitch = blob.originalMidiFloat.roundToInt().coerceIn(minPitch, maxPitch)
            val basePitch = if (scaleLockEnabled && scale.id != ScaleCatalog.CHROMATIC.id) {
                ScaleCatalog.snapPitchToScale(rawPitch, scaleRoot, scale, minPitch, maxPitch)
            } else {
                rawPitch
            }

            // Build expressive MPE pitch curve from the blob's frame-by-frame pitchTrack
            val track = blob.pitchTrack
            val curveJson = if (track.size >= 3) {
                val pts = ArrayList<PitchPoint>(track.size)
                val denom = (track.size - 1).coerceAtLeast(1).toFloat()
                // Center pitch track on the snapped base pitch so intonation matches scale while keeping scoops/vibrato!
                val pitchShift = basePitch.toFloat() - blob.originalMidiFloat
                for (i in track.indices) {
                    val m = track[i]
                    if (!m.isFinite()) continue
                    val offsetSt = ((m + pitchShift) - basePitch.toFloat())
                        .coerceIn(-12f, 12f)
                    pts.add(PitchPoint(t = i / denom, semitones = offsetSt, curve = 0f))
                }
                if (pts.size >= 2) {
                    val simplified = simplifyPointsRdp(pts, epsilon = 0.16f, maxPoints = 16)
                    val curve = NotePitchCurve(points = simplified).normalized()
                    if (curve.isFlat) null else curve.toJson()
                } else null
            } else null

            out.add(
                SketchedNoteDraft(
                    pitch = basePitch,
                    startBeat = snappedStart,
                    durationBeats = snappedDur,
                    velocity = 104,
                    pitchCurveJson = curveJson
                )
            )
        }

        // Prevent identical-pitch overlapping notes by trimming predecessor duration cleanly
        out.sortBy { it.startBeat }
        for (i in 0 until out.size - 1) {
            val cur = out[i]
            val next = out[i + 1]
            if (cur.pitch == next.pitch && cur.startBeat + cur.durationBeats > next.startBeat) {
                val trimmed = (next.startBeat - cur.startBeat).coerceAtLeast(0.0625)
                out[i] = cur.copy(durationBeats = trimmed)
            }
        }
        return out
    }

    /**
     * Ramer–Douglas–Peucker polyline simplification for MPE pitch curves.
     * Preserves musical scoops, peaks, and slide corners while removing dense touchscreen jitter.
     */
    fun simplifyPointsRdp(
        points: List<PitchPoint>,
        epsilon: Float = 0.20f,
        maxPoints: Int = 20
    ): List<PitchPoint> {
        if (points.size <= 2) return points
        val sorted = points.sortedBy { it.t }
        var curEps = epsilon.coerceAtLeast(0.02f)
        var simplified = rdpRecursive(sorted, 0, sorted.lastIndex, curEps)
        // If still above maxPoints budget, gently increase tolerance so curve handles remain easy to touch
        var tries = 0
        while (simplified.size > maxPoints && tries < 8) {
            curEps *= 1.45f
            simplified = rdpRecursive(sorted, 0, sorted.lastIndex, curEps)
            tries++
        }
        if (simplified.size > maxPoints) {
            val stride = (simplified.size - 1).toFloat() / (maxPoints - 1).coerceAtLeast(1)
            val decimated = ArrayList<PitchPoint>(maxPoints)
            for (i in 0 until maxPoints - 1) {
                decimated.add(simplified[(i * stride).roundToInt().coerceIn(0, simplified.lastIndex)])
            }
            decimated.add(simplified.last())
            simplified = decimated
        }
        return simplified
    }

    private fun rdpRecursive(pts: List<PitchPoint>, start: Int, end: Int, epsilon: Float): List<PitchPoint> {
        if (end <= start + 1) {
            return if (start == end) listOf(pts[start]) else listOf(pts[start], pts[end])
        }
        val a = pts[start]
        val b = pts[end]
        var maxDist = -1f
        var maxIdx = start
        for (i in start + 1 until end) {
            val d = pointToSegmentDistance(pts[i], a, b)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > epsilon) {
            val left = rdpRecursive(pts, start, maxIdx, epsilon)
            val right = rdpRecursive(pts, maxIdx, end, epsilon)
            left.dropLast(1) + right
        } else {
            listOf(a, b)
        }
    }

    private fun pointToSegmentDistance(p: PitchPoint, a: PitchPoint, b: PitchPoint): Float {
        // Scale time axis so 1.0 full note length roughly matches ~6 semitones of geometric weight
        val ax = a.t * 6f
        val ay = a.semitones
        val bx = b.t * 6f
        val by = b.semitones
        val px = p.t * 6f
        val py = p.semitones
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8f) return hypot(px - ax, py - ay)
        val proj = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
        val cx = ax + proj * dx
        val cy = ay + proj * dy
        return hypot(px - cx, py - cy)
    }

    private fun interpolateSampleAtBeat(ordered: List<RawStrokeSample>, beat: Double): Pair<Float, Double> {
        if (beat <= ordered.first().beat) return ordered.first().midiFloat to 6.0
        if (beat >= ordered.last().beat) return ordered.last().midiFloat to 6.0
        var lo = 0
        var hi = ordered.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (ordered[mid].beat <= beat) lo = mid else hi = mid
        }
        val a = ordered[lo]
        val b = ordered[hi]
        val span = (b.beat - a.beat).coerceAtLeast(1e-5)
        val u = ((beat - a.beat) / span).toFloat().coerceIn(0f, 1f)
        val midi = a.midiFloat + (b.midiFloat - a.midiFloat) * u
        val dtSec = ((b.timeMs - a.timeMs).coerceAtLeast(4L)) / 1000.0
        val speed = hypot(abs(b.beat - a.beat) * 4.0, abs(b.midiFloat - a.midiFloat).toDouble()) / dtSec
        return midi to speed
    }
}
