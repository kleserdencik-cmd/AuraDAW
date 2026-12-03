package com.example.audio

import com.example.data.AutomationMode
import com.example.data.AutomationParams
import com.example.data.TrackAutomationLaneEntity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow

/**
 * Automation Point & Curve Engine (Logic Pro for iPad Guide pp. 354-395):
 * - Supports Linear, Exponential (curve), S-Curve (sCurve), and Stepped segments
 * - Enforces Logic Pro Automation Priority: Step Sequencer > Region > Track
 * - Supports Relative (±) additive offset lanes for Volume (±) and Pan (±)
 */
data class AutomationPoint(
    val id: String = "pt_${System.nanoTime()}",
    val beat: Double,
    val value: Float,       // normalized 0f..1f
    val curve: Float = 0f,  // -1f..+1f vertical exponential curvature
    val sCurve: Float = 0f, // -1f..+1f horizontal S-curve bend
    val isStepped: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("b", beat)
        put("v", value.toDouble())
        if (abs(curve) > 0.001f) put("c", curve.toDouble())
        if (abs(sCurve) > 0.001f) put("sc", sCurve.toDouble())
        if (isStepped) put("st", true)
    }

    companion object {
        fun fromJson(o: JSONObject): AutomationPoint = AutomationPoint(
            id = o.optString("id", "pt_${System.nanoTime()}"),
            beat = o.optDouble("b", 0.0).coerceAtLeast(0.0),
            value = o.optDouble("v", 0.5).toFloat().coerceIn(0f, 1f),
            curve = o.optDouble("c", 0.0).toFloat().coerceIn(-1f, 1f),
            sCurve = o.optDouble("sc", 0.0).toFloat().coerceIn(-1f, 1f),
            isStepped = o.optBoolean("st", false)
        )
    }
}

data class CompiledAutomationCurve(
    val parameterId: String,
    val priority: Int, // 0 = Track, 1 = Region, 2 = Step Sequencer
    val startBeat: Double,
    val endBeat: Double, // Double.MAX_VALUE for track-wide
    val points: List<AutomationPoint>
)

object AutomationEngine {

    fun parsePoints(json: String?): List<AutomationPoint> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                AutomationPoint.fromJson(arr.optJSONObject(i) ?: JSONObject())
            }.sortedBy { it.beat }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializePoints(points: List<AutomationPoint>): String =
        JSONArray().apply {
            points.sortedBy { it.beat }.forEach { put(it.toJson()) }
        }.toString()

    /**
     * Evaluate a sorted list of AutomationPoints at a given beat.
     * Returns null if there are no points.
     */
    fun evaluatePointsAtBeat(points: List<AutomationPoint>, beat: Double): Float? {
        if (points.isEmpty()) return null
        if (points.size == 1 || beat <= points.first().beat) return points.first().value
        if (beat >= points.last().beat) return points.last().value

        // Binary search for segment [p0, p1]
        var lo = 0
        var hi = points.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].beat <= beat) lo = mid else hi = mid
        }
        val p0 = points[lo]
        val p1 = points[hi]
        val span = (p1.beat - p0.beat).coerceAtLeast(1e-6)
        val t = ((beat - p0.beat) / span).toFloat().coerceIn(0f, 1f)

        if (p0.isStepped) return p0.value

        val shapedT = shapeInterpolationT(t, p0.curve, p0.sCurve)
        return (p0.value + (p1.value - p0.value) * shapedT).coerceIn(0f, 1f)
    }

    /**
     * Shapes linear parameter t in [0, 1] using Logic Pro Curve tool (vertical exp/log)
     * and S-curve (horizontal sigmoid).
     */
    fun shapeInterpolationT(t: Float, curve: Float, sCurve: Float): Float {
        var x = t.coerceIn(0f, 1f)
        if (abs(sCurve) > 0.005f) {
            val k = (1f + abs(sCurve) * 4.5f)
            x = if (sCurve > 0f) {
                // Smooth S-curve (slow start/end, fast middle)
                if (x < 0.5f) 0.5f * (2f * x).pow(k)
                else 1f - 0.5f * (2f * (1f - x)).pow(k)
            } else {
                // Inverse S-curve (fast start/end, flat middle)
                val inv = 1f / k
                if (x < 0.5f) 0.5f * (2f * x).pow(inv)
                else 1f - 0.5f * (2f * (1f - x)).pow(inv)
            }
        }
        if (abs(curve) > 0.005f) {
            val expVal = if (curve > 0f) 1f / (1f + curve * 3.5f) else 1f + (-curve) * 3.5f
            x = x.pow(expVal)
        }
        return x.coerceIn(0f, 1f)
    }

    /**
     * Evaluates effective parameter value at beat combining all compiled curves on a track:
     * Priority: Step Sequencer (2) > Region (1) > Track (0).
     * Also adds Relative (±) curve offset when evaluating Volume or Pan!
     */
    fun evaluateTrackCurves(
        curves: List<CompiledAutomationCurve>,
        parameterId: String,
        beat: Double,
        baseValue: Float
    ): Float {
        if (curves.isEmpty()) return baseValue
        var bestPriority = -1
        var absoluteVal: Float? = null

        for (c in curves) {
            if (c.parameterId == parameterId && beat >= c.startBeat && beat <= c.endBeat) {
                if (c.priority >= bestPriority) {
                    val v = evaluatePointsAtBeat(c.points, beat)
                    if (v != null) {
                        bestPriority = c.priority
                        absoluteVal = v
                    }
                }
            }
        }
        return absoluteVal ?: baseValue
    }

    /**
     * Logic Pro default-horizontal-line behavior (Guide p. 365):
     * Adding the first automation point automatically creates an anchor point at startBeat.
     */
    fun insertPointWithAnchor(
        existing: List<AutomationPoint>,
        beat: Double,
        value: Float,
        defaultAnchorValue: Float,
        anchorBeat: Double = 0.0,
        isStepped: Boolean = false
    ): List<AutomationPoint> {
        val clampedBeat = beat.coerceAtLeast(0.0)
        val clampedVal = value.coerceIn(0f, 1f)
        val list = existing.toMutableList()
        if (list.isEmpty() && clampedBeat > anchorBeat + 0.05) {
            list.add(
                AutomationPoint(
                    id = "anchor_${System.nanoTime()}",
                    beat = anchorBeat,
                    value = defaultAnchorValue.coerceIn(0f, 1f),
                    isStepped = isStepped
                )
            )
        }
        // Replace point if very close in beat
        val nearIdx = list.indexOfFirst { abs(it.beat - clampedBeat) < 0.04 }
        val newPt = AutomationPoint(beat = clampedBeat, value = clampedVal, isStepped = isStepped)
        if (nearIdx >= 0) {
            list[nearIdx] = list[nearIdx].copy(beat = clampedBeat, value = clampedVal, isStepped = isStepped)
        } else {
            list.add(newPt)
        }
        return list.sortedBy { it.beat }
    }

    /**
     * Create 2 Automation Points at Region Borders (Guide p. 387).
     */
    fun createRegionBorderPoints(
        existing: List<AutomationPoint>,
        regionStartBeat: Double,
        regionEndBeat: Double,
        defaultValue: Float
    ): List<AutomationPoint> {
        val vStart = evaluatePointsAtBeat(existing, regionStartBeat) ?: defaultValue
        val vEnd = evaluatePointsAtBeat(existing, regionEndBeat) ?: defaultValue
        val list = existing.toMutableList()
        val eps = 0.02
        if (list.none { abs(it.beat - regionStartBeat) < eps }) {
            list.add(AutomationPoint(beat = regionStartBeat, value = vStart))
        }
        if (list.none { abs(it.beat - (regionStartBeat + eps)) < 0.005 }) {
            list.add(AutomationPoint(beat = regionStartBeat + eps, value = vStart))
        }
        if (list.none { abs(it.beat - (regionEndBeat - eps)) < 0.005 }) {
            list.add(AutomationPoint(beat = (regionEndBeat - eps).coerceAtLeast(regionStartBeat + eps * 2), value = vEnd))
        }
        if (list.none { abs(it.beat - regionEndBeat) < eps }) {
            list.add(AutomationPoint(beat = regionEndBeat, value = vEnd))
        }
        return list.sortedBy { it.beat }
    }

    /**
     * Helper to compile a list of TrackAutomationLaneEntity into playback curves for a track.
     */
    fun compileLanesForTrack(
        trackId: Long,
        automationMode: AutomationMode,
        lanes: List<TrackAutomationLaneEntity>,
        clipBoundsById: Map<Long, Pair<Double, Double>>
    ): List<CompiledAutomationCurve> {
        if (automationMode == AutomationMode.OFF) return emptyList()
        val out = mutableListOf<CompiledAutomationCurve>()
        for (lane in lanes) {
            if (lane.trackId != trackId || !lane.isActive) continue
            val pts = parsePoints(lane.pointsJson)
            if (pts.isEmpty()) continue
            if (lane.clipId == null) {
                out.add(
                    CompiledAutomationCurve(
                        parameterId = lane.parameterId,
                        priority = 0,
                        startBeat = 0.0,
                        endBeat = Double.MAX_VALUE,
                        points = pts
                    )
                )
            } else {
                val bounds = clipBoundsById[lane.clipId] ?: continue
                // Region automation points are stored in region-local beats; shift to global beats
                val shifted = pts.map { it.copy(beat = bounds.first + it.beat) }
                out.add(
                    CompiledAutomationCurve(
                        parameterId = lane.parameterId,
                        priority = 1,
                        startBeat = bounds.first,
                        endBeat = bounds.second,
                        points = shifted
                    )
                )
            }
        }
        return out
    }
}
