package com.example.audio

import com.example.plugins.AuraInstrumentInstance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * Single anchor point on an MPE per-note pitch curve.
 *
 * @param t Normalized time along the note's duration (`0f..1f`).
 * @param semitones Pitch offset in semitones relative to the note's base MIDI pitch (`-48f..+48f`).
 * @param curve Curvature for the outgoing segment (`-1f..+1f`): `0f` = linear, `<0f` = fast-then-slow
 *   exponential ease-out, `>0f` = slow-then-fast exponential ease-in (or smooth S-like arc).
 */
data class PitchPoint(
    val t: Float,
    val semitones: Float,
    val curve: Float = 0f
)

/**
 * Editable per-note MPE pitch bend + vibrato contour stored as compact JSON in [com.example.data.MidiNoteEntity.pitchCurveJson].
 */
data class NotePitchCurve(
    val points: List<PitchPoint>,
    val vibratoRateHz: Float = 5.5f,
    val vibratoDepthSt: Float = 0f,
    val vibratoDelaySec: Float = 0.25f
) {
    /** True when the curve produces effectively zero pitch deviation and no vibrato. */
    val isFlat: Boolean
        get() = vibratoDepthSt <= 0.01f && points.all { abs(it.semitones) <= 0.01f }

    /** Ensures points are sorted by `t`, clamped to valid ranges, and start/end anchors exist. */
    fun normalized(): NotePitchCurve {
        val cleaned = points
            .map {
                PitchPoint(
                    t = it.t.coerceIn(0f, 1f),
                    semitones = it.semitones.coerceIn(MIN_SEMITONES, MAX_SEMITONES),
                    curve = it.curve.coerceIn(-1f, 1f)
                )
            }
            .sortedBy { it.t }
        val result = if (cleaned.isEmpty()) {
            listOf(PitchPoint(0f, 0f, 0f), PitchPoint(1f, 0f, 0f))
        } else {
            val mutable = cleaned.toMutableList()
            if (mutable.first().t > 0.002f) {
                mutable.add(0, PitchPoint(0f, mutable.first().semitones, 0f))
            } else {
                mutable[0] = mutable[0].copy(t = 0f)
            }
            if (mutable.last().t < 0.998f) {
                mutable.add(PitchPoint(1f, mutable.last().semitones, 0f))
            } else {
                mutable[mutable.lastIndex] = mutable.last().copy(t = 1f)
            }
            mutable
        }
        return copy(
            points = result,
            vibratoRateHz = vibratoRateHz.coerceIn(0.5f, 14f),
            vibratoDepthSt = vibratoDepthSt.coerceIn(0f, 4f),
            vibratoDelaySec = vibratoDelaySec.coerceIn(0f, 2f)
        )
    }

    /** Evaluates the curve at normalized position `t ∈ 0..1` and elapsed seconds (for UI preview). */
    fun evaluateSemitones(tNormalized: Float, elapsedSec: Float = 0f): Float {
        if (points.isEmpty()) return 0f
        val t = tNormalized.coerceIn(0f, 1f)
        var baseSemi = points.last().semitones
        if (t <= points.first().t) {
            baseSemi = points.first().semitones
        } else {
            for (i in 0 until points.size - 1) {
                val p0 = points[i]
                val p1 = points[i + 1]
                if (t <= p1.t || i == points.size - 2) {
                    val span = (p1.t - p0.t).coerceAtLeast(1e-5f)
                    val u = ((t - p0.t) / span).coerceIn(0f, 1f)
                    baseSemi = interpolateSegment(p0.semitones, p1.semitones, u, p0.curve)
                    break
                }
            }
        }
        val vib = evaluateVibrato(elapsedSec, vibratoRateHz, vibratoDepthSt, vibratoDelaySec)
        return (baseSemi + vib).coerceIn(MIN_SEMITONES, MAX_SEMITONES)
    }

    fun withInsertedPoint(t: Float, semitones: Float, curve: Float = 0f): NotePitchCurve {
        val clampedT = t.coerceIn(0.01f, 0.99f)
        val clampedSt = semitones.coerceIn(MIN_SEMITONES, MAX_SEMITONES)
        val updated = (points + PitchPoint(clampedT, clampedSt, curve.coerceIn(-1f, 1f)))
            .sortedBy { it.t }
        return copy(points = updated).normalized()
    }

    fun withUpdatedPoint(index: Int, t: Float, semitones: Float): NotePitchCurve {
        if (index !in points.indices) return this
        val mutable = points.toMutableList()
        val lockedT = when (index) {
            0 -> 0f
            mutable.lastIndex -> 1f
            else -> {
                val minT = (mutable[index - 1].t + 0.015f).coerceAtMost(0.985f)
                val maxT = (mutable[index + 1].t - 0.015f).coerceAtLeast(minT)
                t.coerceIn(minT, maxT)
            }
        }
        mutable[index] = mutable[index].copy(
            t = lockedT,
            semitones = semitones.coerceIn(MIN_SEMITONES, MAX_SEMITONES)
        )
        return copy(points = mutable)
    }

    fun withUpdatedSegmentCurve(segmentIndex: Int, curve: Float): NotePitchCurve {
        if (segmentIndex !in 0 until (points.size - 1)) return this
        val mutable = points.toMutableList()
        mutable[segmentIndex] = mutable[segmentIndex].copy(curve = curve.coerceIn(-1f, 1f))
        return copy(points = mutable)
    }

    fun withRemovedPoint(index: Int): NotePitchCurve {
        if (points.size <= 2 || index <= 0 || index >= points.lastIndex) return this
        val mutable = points.toMutableList()
        mutable.removeAt(index)
        return copy(points = mutable)
    }

    fun toJson(): String {
        val norm = normalized()
        val sb = StringBuilder(128)
        sb.append("{\"vr\":")
        appendCompactFloat(sb, norm.vibratoRateHz)
        sb.append(",\"vd\":")
        appendCompactFloat(sb, norm.vibratoDepthSt)
        sb.append(",\"vl\":")
        appendCompactFloat(sb, norm.vibratoDelaySec)
        sb.append(",\"p\":[")
        for (i in norm.points.indices) {
            if (i > 0) sb.append(',')
            val pt = norm.points[i]
            sb.append('[')
            appendCompactFloat(sb, pt.t)
            sb.append(',')
            appendCompactFloat(sb, pt.semitones)
            sb.append(',')
            appendCompactFloat(sb, pt.curve)
            sb.append(']')
        }
        sb.append("]}")
        return sb.toString()
    }

    companion object {
        const val MIN_SEMITONES = -48f
        const val MAX_SEMITONES = 48f

        fun flat(): NotePitchCurve = NotePitchCurve(
            points = listOf(PitchPoint(0f, 0f, 0f), PitchPoint(1f, 0f, 0f))
        )

        /** 808 Slide +12: holds root until 60%, then shoots smoothly up +12 semitones. */
        fun preset808SlideUp12(): NotePitchCurve = NotePitchCurve(
            points = listOf(
                PitchPoint(0f, 0f, 0f),
                PitchPoint(0.58f, 0f, 0.45f),
                PitchPoint(0.92f, 12f, 0f),
                PitchPoint(1f, 12f, 0f)
            )
        )

        /** Bass Drop -12: starts at root, drops gracefully down an octave. */
        fun presetBassDrop12(): NotePitchCurve = NotePitchCurve(
            points = listOf(
                PitchPoint(0f, 0f, 0f),
                PitchPoint(0.28f, 0f, 0.5f),
                PitchPoint(1f, -12f, 0f)
            )
        )

        /** Noir Scoop: slides smoothly up from -2 semitones into pitch at the start of the note. */
        fun presetNoirScoop(): NotePitchCurve = NotePitchCurve(
            points = listOf(
                PitchPoint(0f, -2f, -0.55f),
                PitchPoint(0.22f, 0f, 0f),
                PitchPoint(1f, 0f, 0f)
            )
        )

        /** Expressive delayed vibrato without altering pitch envelope. */
        fun presetVibrato(
            rateHz: Float = 5.6f,
            depthSt: Float = 0.45f,
            delaySec: Float = 0.22f
        ): NotePitchCurve = NotePitchCurve(
            points = listOf(PitchPoint(0f, 0f, 0f), PitchPoint(1f, 0f, 0f)),
            vibratoRateHz = rateHz,
            vibratoDepthSt = depthSt,
            vibratoDelaySec = delaySec
        )

        /**
         * Pure-Kotlin compact JSON parser (no `org.json` dependency so unit tests run fast without Robolectric).
         */
        fun fromJson(json: String?): NotePitchCurve? {
            if (json.isNullOrBlank()) return null
            val trimmed = json.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
            return try {
                val vr = extractNumberField(trimmed, "\"vr\"") ?: 5.5f
                val vd = extractNumberField(trimmed, "\"vd\"") ?: 0f
                val vl = extractNumberField(trimmed, "\"vl\"") ?: 0.25f
                val points = extractPointsArray(trimmed)
                if (points.isEmpty() && vd <= 0.001f) null
                else NotePitchCurve(
                    points = points,
                    vibratoRateHz = vr,
                    vibratoDepthSt = vd,
                    vibratoDelaySec = vl
                ).normalized()
            } catch (_: Throwable) {
                null
            }
        }

        internal fun interpolateSegment(y0: Float, y1: Float, u: Float, curve: Float): Float {
            val uc = u.coerceIn(0f, 1f)
            val shaped = if (abs(curve) < 1e-4f) {
                uc
            } else if (curve > 0f) {
                // Slow start, fast finish (convex ease-in)
                val exp = 1f + curve * 3.5f
                uc.pow(exp)
            } else {
                // Fast start, smooth settle (concave ease-out)
                val exp = 1f + (-curve) * 3.5f
                1f - (1f - uc).pow(exp)
            }
            return y0 + (y1 - y0) * shaped
        }

        internal fun evaluateVibrato(
            elapsedSec: Float,
            rateHz: Float,
            depthSt: Float,
            delaySec: Float
        ): Float {
            if (depthSt <= 1e-4f || rateHz <= 1e-3f) return 0f
            val afterDelay = elapsedSec - delaySec
            if (afterDelay <= 0f) return 0f
            // Smooth 180 ms ramp-in so vibrato enters musically with zero step clicks
            val ramp = (afterDelay / 0.18f).coerceIn(0f, 1f)
            val smoothRamp = ramp * ramp * (3f - 2f * ramp)
            val phase = 2.0 * PI * rateHz.toDouble() * afterDelay.toDouble()
            return (sin(phase) * depthSt.toDouble() * smoothRamp.toDouble()).toFloat()
        }

        private fun appendCompactFloat(sb: StringBuilder, value: Float) {
            val rounded = kotlin.math.round(value * 1000f) / 1000f
            val asInt = rounded.toInt()
            if (abs(rounded - asInt) < 1e-4f) {
                sb.append(asInt)
            } else {
                sb.append(rounded)
            }
        }

        private fun extractNumberField(json: String, key: String): Float? {
            val keyIdx = json.indexOf(key)
            if (keyIdx < 0) return null
            val colonIdx = json.indexOf(':', keyIdx + key.length)
            if (colonIdx < 0) return null
            var start = colonIdx + 1
            while (start < json.length && json[start].isWhitespace()) start++
            var end = start
            while (end < json.length && (json[end].isDigit() || json[end] == '-' || json[end] == '+' || json[end] == '.' || json[end] == 'e' || json[end] == 'E')) {
                end++
            }
            if (end <= start) return null
            return json.substring(start, end).toFloatOrNull()
        }

        private fun extractPointsArray(json: String): List<PitchPoint> {
            val pIdx = json.indexOf("\"p\"")
            if (pIdx < 0) return emptyList()
            val arrStart = json.indexOf('[', pIdx + 3)
            if (arrStart < 0) return emptyList()
            val result = ArrayList<PitchPoint>(8)
            var i = arrStart + 1
            val n = json.length
            while (i < n) {
                val c = json[i]
                if (c == ']') break
                if (c == '[') {
                    val close = json.indexOf(']', i + 1)
                    if (close < 0) break
                    val inner = json.substring(i + 1, close)
                    val parts = inner.split(',')
                    val t = parts.getOrNull(0)?.trim()?.toFloatOrNull()
                    val st = parts.getOrNull(1)?.trim()?.toFloatOrNull()
                    val cv = parts.getOrNull(2)?.trim()?.toFloatOrNull() ?: 0f
                    if (t != null && st != null) {
                        result.add(PitchPoint(t, st, cv))
                    }
                    i = close + 1
                } else {
                    i++
                }
            }
            return result
        }
    }
}

/**
 * RT-safe compiled pitch curve using flat primitive arrays.
 * Compiled off the audio thread during [AudioGraphSnapshot.fromProjectSnapshot];
 * performs ZERO allocations inside [evaluateSemitones].
 */
class CompiledPitchCurve(
    private val times: FloatArray,
    private val semitones: FloatArray,
    private val curves: FloatArray,
    val vibratoRateHz: Float,
    val vibratoDepthSt: Float,
    val vibratoDelaySec: Float
) {
    val pointCount: Int get() = times.size

    /**
     * Zero-allocation real-time evaluation of pitch offset in semitones.
     */
    fun evaluateSemitones(tNormalized: Float, elapsedSec: Float): Float {
        val count = times.size
        var baseSemi = 0f
        if (count > 0) {
            val t = tNormalized.coerceIn(0f, 1f)
            if (count == 1 || t <= times[0]) {
                baseSemi = semitones[0]
            } else if (t >= times[count - 1]) {
                baseSemi = semitones[count - 1]
            } else {
                var idx = 0
                while (idx < count - 2 && t > times[idx + 1]) {
                    idx++
                }
                val t0 = times[idx]
                val t1 = times[idx + 1]
                val span = t1 - t0
                val u = if (span > 1e-5f) ((t - t0) / span).coerceIn(0f, 1f) else 1f
                baseSemi = NotePitchCurve.interpolateSegment(
                    semitones[idx],
                    semitones[idx + 1],
                    u,
                    curves[idx]
                )
            }
        }
        val vib = NotePitchCurve.evaluateVibrato(elapsedSec, vibratoRateHz, vibratoDepthSt, vibratoDelaySec)
        val total = baseSemi + vib
        return total.coerceIn(NotePitchCurve.MIN_SEMITONES, NotePitchCurve.MAX_SEMITONES)
    }

    companion object {
        fun compile(curve: NotePitchCurve?): CompiledPitchCurve? {
            if (curve == null || curve.isFlat) return null
            val norm = curve.normalized()
            val n = norm.points.size
            val ts = FloatArray(n)
            val sts = FloatArray(n)
            val cvs = FloatArray(n)
            for (i in 0 until n) {
                val p = norm.points[i]
                ts[i] = p.t
                sts[i] = p.semitones
                cvs[i] = p.curve
            }
            return CompiledPitchCurve(
                times = ts,
                semitones = sts,
                curves = cvs,
                vibratoRateHz = norm.vibratoRateHz,
                vibratoDepthSt = norm.vibratoDepthSt,
                vibratoDelaySec = norm.vibratoDelaySec
            )
        }

        fun compileJson(json: String?): CompiledPitchCurve? {
            if (json.isNullOrBlank()) return null
            return compile(NotePitchCurve.fromJson(json))
        }
    }
}

/**
 * RT-safe, zero-allocation per-track MPE playback tracker & 64-sample sub-block renderer.
 * Shared across live [AudioEngine], [WavExporter], and [ProjectExportEngine] so live audio
 * and offline WAV/MP3 export produce bit-identical MPE pitch slides and vibrato.
 */
class TrackMpeDriver {
    private val noteIds = LongArray(MAX_ACTIVE_NOTES)
    private val pitches = IntArray(MAX_ACTIVE_NOTES)
    private val startBeats = DoubleArray(MAX_ACTIVE_NOTES)
    private val endBeats = DoubleArray(MAX_ACTIVE_NOTES)
    private val curves = arrayOfNulls<CompiledPitchCurve>(MAX_ACTIVE_NOTES)
    private val active = BooleanArray(MAX_ACTIVE_NOTES)
    private var activeCurvedCount = 0

    // Pre-allocated 64-sample scratch buffers for sub-block MPE rendering (zero allocations in RT loop)
    private val subL = FloatArray(SUB_BLOCK_FRAMES)
    private val subR = FloatArray(SUB_BLOCK_FRAMES)

    fun reset() {
        for (i in 0 until MAX_ACTIVE_NOTES) {
            active[i] = false
            curves[i] = null
            noteIds[i] = 0L
        }
        activeCurvedCount = 0
    }

    fun hasActiveCurvedNotes(): Boolean = activeCurvedCount > 0

    fun registerCurvedNoteOn(
        noteId: Long,
        pitch: Int,
        startBeat: Double,
        endBeat: Double,
        curve: CompiledPitchCurve
    ) {
        if (noteId == 0L) return
        // Reuse existing slot if same noteId or pick first free slot (steal oldest if full)
        var slot = -1
        for (i in 0 until MAX_ACTIVE_NOTES) {
            if (active[i] && noteIds[i] == noteId) {
                slot = i
                break
            }
            if (!active[i] && slot < 0) {
                slot = i
            }
        }
        if (slot < 0) slot = 0
        val wasActive = active[slot]
        noteIds[slot] = noteId
        pitches[slot] = pitch
        startBeats[slot] = startBeat
        endBeats[slot] = endBeat
        curves[slot] = curve
        active[slot] = true
        if (!wasActive) activeCurvedCount++
    }

    fun unregisterNote(noteId: Long) {
        if (activeCurvedCount == 0 || noteId == 0L) return
        for (i in 0 until MAX_ACTIVE_NOTES) {
            if (active[i] && noteIds[i] == noteId) {
                active[i] = false
                curves[i] = null
                activeCurvedCount = (activeCurvedCount - 1).coerceAtLeast(0)
                return
            }
        }
    }

    /**
     * Pushes current evaluated semitone bend to [inst] for all active curved notes at [beatNow].
     */
    fun applyBendsAtBeat(inst: AuraInstrumentInstance, beatNow: Double, bpm: Double) {
        if (activeCurvedCount <= 0) return
        val secPerBeat = 60.0 / bpm.coerceIn(20.0, 300.0)
        for (i in 0 until MAX_ACTIVE_NOTES) {
            if (!active[i]) continue
            val curve = curves[i] ?: continue
            val sBeat = startBeats[i]
            val durBeats = (endBeats[i] - sBeat).coerceAtLeast(1e-5)
            val elapsedBeats = (beatNow - sBeat).coerceAtLeast(0.0)
            val tNorm = (elapsedBeats / durBeats).toFloat().coerceIn(0f, 1f)
            val elapsedSec = (elapsedBeats * secPerBeat).toFloat()
            val bendSt = curve.evaluateSemitones(tNorm, elapsedSec)
            inst.setNotePitchBend(noteIds[i], bendSt)
        }
    }

    /**
     * Renders [frames] of stereo audio from [inst] into [outL]/[outR].
     * When any MPE pitch-curved notes are currently sounding, subdivides into 64-sample sub-blocks
     * and updates per-note MPE pitch bend on every sub-block (zero heap allocations).
     */
    fun renderStereoSubBlocked(
        inst: AuraInstrumentInstance,
        outL: FloatArray,
        outR: FloatArray,
        frames: Int,
        blockStartBeat: Double,
        blockEndBeat: Double,
        bpm: Double
    ) {
        if (activeCurvedCount <= 0 || frames <= SUB_BLOCK_FRAMES) {
            if (activeCurvedCount > 0) {
                applyBendsAtBeat(inst, blockStartBeat, bpm)
            }
            inst.renderStereo(outL, outR, frames)
            return
        }
        val beatSpan = blockEndBeat - blockStartBeat
        val invFrames = 1.0 / frames.coerceAtLeast(1)
        var offset = 0
        while (offset < frames) {
            val chunk = (frames - offset).coerceAtMost(SUB_BLOCK_FRAMES)
            val subBeat = blockStartBeat + beatSpan * (offset * invFrames)
            applyBendsAtBeat(inst, subBeat, bpm)
            subL.fill(0f, 0, chunk)
            subR.fill(0f, 0, chunk)
            inst.renderStereo(subL, subR, chunk)
            System.arraycopy(subL, 0, outL, offset, chunk)
            System.arraycopy(subR, 0, outR, offset, chunk)
            offset += chunk
        }
    }

    companion object {
        const val MAX_ACTIVE_NOTES = 32
        const val SUB_BLOCK_FRAMES = 64
    }
}
