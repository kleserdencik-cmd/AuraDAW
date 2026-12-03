package com.example.plugins.effects.vocal

import com.example.audio.DecodedAudioBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Pure-Kotlin Nondestructive TD-PSOLA (Time-Domain Pitch-Synchronous Overlap-Add) resynthesizer.
 *
 * - Locates pitch marks (period peaks) on voiced [VocalPitchBlob] regions.
 * - Resynthesizes with Hann-windowed 2-period grains under the edited target pitch curve,
 *   vibrato scale, drift flattening, and per-syllable gainDb.
 * - Safely clamps pitch shift ratio to `[0.5f, 2.0f]` and normalizes by accumulated window weights
 *   so there is zero amplitude pulsing.
 * - Leaves unvoiced consonant sections completely untouched and blends blob edges with a smooth
 *   10 ms raised-cosine crossfade (zero clicks).
 */
object TdPsolaResynthesizer {

    data class ResynthesizedAudio(
        val left: FloatArray,
        val right: FloatArray,
        val sampleRate: Int
    )

    suspend fun resynthesize(
        source: DecodedAudioBuffer,
        blobs: List<VocalPitchBlob>,
        onProgress: (Float) -> Unit = {}
    ): ResynthesizedAudio = withContext(Dispatchers.Default) {
        resynthesizeSync(
            srcL = source.left,
            srcR = source.right,
            sampleRate = source.sampleRate,
            blobs = blobs,
            onProgress = onProgress
        )
    }

    fun resynthesizeSync(
        srcL: FloatArray,
        srcR: FloatArray,
        sampleRate: Int,
        blobs: List<VocalPitchBlob>,
        onProgress: (Float) -> Unit = {}
    ): ResynthesizedAudio {
        val total = minOf(srcL.size, srcR.size)
        val outL = srcL.copyOf(total)
        val outR = srcR.copyOf(total)
        if (total == 0 || blobs.isEmpty()) {
            onProgress(1f)
            return ResynthesizedAudio(outL, outR, sampleRate)
        }

        val xfadeSamples = (sampleRate * 0.010f).toInt().coerceIn(64, 600) // 10 ms edge crossfade

        blobs.forEachIndexed { idx, blob ->
            val needsPitchOrVib =
                abs(blob.targetMidiFloat - blob.originalMidiFloat) > 0.008f ||
                    abs(blob.vibratoScale - 1.0f) > 0.01f ||
                    blob.driftFlatten > 0.01f
            val needsGain = abs(blob.gainDb) > 0.05f

            if (needsPitchOrVib || needsGain) {
                processBlobPsola(
                    srcL = srcL,
                    srcR = srcR,
                    outL = outL,
                    outR = outR,
                    sampleRate = sampleRate,
                    blob = blob,
                    xfadeSamples = xfadeSamples,
                    pitchEditActive = needsPitchOrVib
                )
            }
            onProgress((idx + 1).toFloat() / blobs.size.toFloat())
        }

        // Final safety sweep: prevent any NaN/Infinity or harsh digital clipping
        for (i in 0 until total) {
            val l = outL[i]
            val r = outR[i]
            outL[i] = if (l.isFinite()) softLimit(l) else 0f
            outR[i] = if (r.isFinite()) softLimit(r) else 0f
        }

        return ResynthesizedAudio(outL, outR, sampleRate)
    }

    private fun processBlobPsola(
        srcL: FloatArray,
        srcR: FloatArray,
        outL: FloatArray,
        outR: FloatArray,
        sampleRate: Int,
        blob: VocalPitchBlob,
        xfadeSamples: Int,
        pitchEditActive: Boolean
    ) {
        val total = minOf(srcL.size, srcR.size)
        val start = blob.startSample.coerceIn(0, total - 1)
        val end = blob.endSample.coerceIn(start + 1, total)
        val len = end - start
        val gainLinear = 10.0.pow((blob.gainDb.coerceIn(-12f, 12f) / 20.0)).toFloat()

        // Fast path: gain-only edit with smooth 10 ms crossfade
        if (!pitchEditActive) {
            val xf = minOf(xfadeSamples, len / 3).coerceAtLeast(1)
            for (i in 0 until len) {
                val blend = edgeEnvelope(i, len, xf)
                val g = 1f + (gainLinear - 1f) * blend
                outL[start + i] = srcL[start + i] * g
                outR[start + i] = srcR[start + i] * g
            }
            return
        }

        // Helper: instantaneous original MIDI at local offset [localIdx]
        val track = blob.pitchTrack
        fun originalMidiAt(localIdx: Int): Float {
            if (track.isEmpty()) return blob.originalMidiFloat
            val pos = (localIdx.toFloat() / len.toFloat()) * (track.size - 1).coerceAtLeast(1)
            val i0 = pos.toInt().coerceIn(0, track.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(track.lastIndex)
            val frac = (pos - i0).coerceIn(0f, 1f)
            return track[i0] * (1f - frac) + track[i1] * frac
        }

        // Step 1: Locate analysis pitch marks (period peaks) across [start, end)
        val marks = IntArray((len / 32).coerceAtLeast(8))
        var markCount = 0

        val initHz = VocalScaleSnapper.midiFloatToHz(originalMidiAt(0)).coerceIn(70f, 1150f)
        val initPeriod = (sampleRate / initHz).roundToInt().coerceIn(38, 620)
        // Find initial peak near start
        var curPeak = findLocalPeak(srcL, srcR, start, minOf(start + initPeriod, end - 1))
        if (markCount < marks.size) marks[markCount++] = curPeak

        while (curPeak < end - 16 && markCount < marks.size) {
            val local = (curPeak - start).coerceIn(0, len - 1)
            val f0 = VocalScaleSnapper.midiFloatToHz(originalMidiAt(local)).coerceIn(70f, 1150f)
            val period = (sampleRate / f0).coerceIn(38f, 620f)
            val expected = curPeak + period.roundToInt()
            if (expected >= end) break
            val searchHalf = (period * 0.28f).roundToInt().coerceAtLeast(6)
            val sFrom = (expected - searchHalf).coerceAtLeast(curPeak + (period * 0.55f).roundToInt())
            val sTo = (expected + searchHalf).coerceAtMost(end - 1)
            curPeak = if (sFrom <= sTo) findLocalPeak(srcL, srcR, sFrom, sTo) else expected.coerceAtMost(end - 1)
            marks[markCount++] = curPeak
        }

        if (markCount < 2) {
            // Fallback for ultra-short blob: preserve original + gain
            val xf = minOf(xfadeSamples, len / 3).coerceAtLeast(1)
            for (i in 0 until len) {
                val blend = edgeEnvelope(i, len, xf)
                val g = 1f + (gainLinear - 1f) * blend
                outL[start + i] = srcL[start + i] * g
                outR[start + i] = srcR[start + i] * g
            }
            return
        }

        // Step 2: TD-PSOLA synthesis over [0, len) with Hann windows and exact weight normalization
        val synL = FloatArray(len)
        val synR = FloatArray(len)
        val weightSum = FloatArray(len)

        var synPos = (marks[0] - start).toFloat().coerceIn(0f, (len - 1).toFloat())
        var nearestIdx = 0

        while (synPos < len.toFloat()) {
            val synSampleAbs = start + synPos.roundToInt()
            val localPos = synPos.roundToInt().coerceIn(0, len - 1)

            // Advance pointer to nearest analysis pitch mark
            while (nearestIdx + 1 < markCount &&
                abs(marks[nearestIdx + 1] - synSampleAbs) <= abs(marks[nearestIdx] - synSampleAbs)
            ) {
                nearestIdx++
            }
            val markCenter = marks[nearestIdx]

            // Estimate analysis period around markCenter
            val anaPeriod = when {
                nearestIdx in 1 until markCount - 1 ->
                    0.5f * (marks[nearestIdx + 1] - marks[nearestIdx - 1]).toFloat()
                nearestIdx == 0 ->
                    (marks[1] - marks[0]).toFloat()
                else ->
                    (marks[markCount - 1] - marks[markCount - 2]).toFloat()
            }.coerceIn(38f, 620f)

            // Compute target instantaneous MIDI (with vibratoScale & driftFlatten)
            val rawMidi = originalMidiAt(localPos)
            val deviation = rawMidi - blob.originalMidiFloat
            val shapedDeviation = deviation * blob.vibratoScale.coerceIn(0f, 1.5f) * (1f - blob.driftFlatten.coerceIn(0f, 1f) * 0.72f)
            val desiredMidi = (blob.targetMidiFloat + shapedDeviation).coerceIn(24f, 108f)

            // Safe shift ratio clamped to [0.5f, 2.0f]
            val ratio = 2.0.pow(((desiredMidi - rawMidi) / 12.0)).toFloat().coerceIn(0.5f, 2.0f)
            val synPeriod = (anaPeriod / ratio).coerceIn(28f, 800f)

            // Hann window half-width = 1 analysis period (total grain = 2 periods)
            val halfWin = anaPeriod.roundToInt().coerceIn(32, 650)
            val invTwoHalf = (2.0 * PI) / (2.0 * halfWin)

            for (k in -halfWin..halfWin) {
                val dstIdx = localPos + k
                if (dstIdx !in 0 until len) continue
                val srcIdx = markCenter + k
                if (srcIdx !in 0 until total) continue
                val w = (0.5 * (1.0 - cos((k + halfWin) * invTwoHalf))).toFloat()
                synL[dstIdx] += srcL[srcIdx] * w
                synR[dstIdx] += srcR[srcIdx] * w
                weightSum[dstIdx] += w
            }

            synPos += synPeriod
        }

        // Step 3: Normalize by window weight sum, apply syllable gain, and 10 ms raised-cosine crossfade
        val xf = minOf(xfadeSamples, len / 3).coerceAtLeast(1)
        for (i in 0 until len) {
            val w = weightSum[i]
            val resL = if (w > 1e-4f) (synL[i] / w) * gainLinear else srcL[start + i] * gainLinear
            val resR = if (w > 1e-4f) (synR[i] / w) * gainLinear else srcR[start + i] * gainLinear
            val blend = edgeEnvelope(i, len, xf)
            outL[start + i] = srcL[start + i] * (1f - blend) + resL * blend
            outR[start + i] = srcR[start + i] * (1f - blend) + resR * blend
        }
    }

    private fun findLocalPeak(left: FloatArray, right: FloatArray, from: Int, to: Int): Int {
        var bestIdx = from
        var bestVal = -Float.MAX_VALUE
        for (i in from..to) {
            val m = 0.5f * (left[i] + right[i])
            if (m > bestVal) {
                bestVal = m
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun edgeEnvelope(index: Int, length: Int, xfade: Int): Float {
        if (xfade <= 1) return 1f
        if (index < xfade) {
            val t = index.toFloat() / xfade.toFloat()
            return 0.5f * (1f - cos((PI * t).toDouble()).toFloat())
        }
        val fromEnd = length - 1 - index
        if (fromEnd < xfade) {
            val t = fromEnd.toFloat() / xfade.toFloat()
            return 0.5f * (1f - cos((PI * t).toDouble()).toFloat())
        }
        return 1f
    }

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        return if (ax <= 0.92f) x else tanh(x.toDouble()).toFloat()
    }
}
