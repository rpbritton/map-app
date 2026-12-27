package com.rpbritton.mapapp.core.map

import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.haversineMeters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Rebuilds a complete trail polyline from tile-clipped / multi-way OSM segments.
 *
 * Vector tiles clip ways at tile borders and OSM frequently splits one named trail into several
 * ways. MapLibre exposes those pieces as separate features; this joins the connected component
 * containing the tapped segment so distance, elevation and selection cover the whole trail.
 */
object TrailGeometryStitcher {
    const val DEFAULT_TOLERANCE_M = 25.0

    /**
     * Whether [candidate] belongs to the same rendered trail as the tapped feature.
     *
     * Same OSM way always matches (tile-clipped pieces of one way). Named OSM ways only stitch
     * when their trail class also matches: a preserve can reuse one name for both a forest road
     * (`highway=track`) and singletrack (`highway=path`), and those are distinct trails.
     */
    fun isRelated(
        selectedOsmId: Long?,
        selectedName: String?,
        selectedClass: String?,
        candidateOsmId: Long?,
        candidateName: String?,
        candidateClass: String?,
    ): Boolean {
        if (selectedOsmId != null && candidateOsmId == selectedOsmId) return true
        if (!selectedName.isNullOrBlank() || !candidateName.isNullOrBlank()) {
            return candidateName == selectedName && candidateClass == selectedClass
        }
        // Without an OSM id (Sourdough does not carry one), only join unnamed pieces across
        // matching classes and let endpoint proximity in `stitch` decide which belong together.
        return selectedOsmId == null && candidateOsmId == null &&
            selectedClass != null && selectedClass == candidateClass
    }

    /** Splits a GeoJSON LineString/MultiLineString into independent components. */
    fun parseComponents(geometryJson: String?): List<List<LatLng>> {
        if (geometryJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val obj = Json.parseToJsonElement(geometryJson)!!.jsonObject
            val coordinates = obj["coordinates"]!!.jsonArray
            fun parseLine(line: kotlinx.serialization.json.JsonArray): List<LatLng> =
                line.map { point ->
                    val arr = point.jsonArray
                    LatLng(arr[1].jsonPrimitive.double, arr[0].jsonPrimitive.double)
                }
            when (obj["type"]!!.jsonPrimitive.content) {
                "LineString" -> listOf(parseLine(coordinates))
                "MultiLineString" -> coordinates.map { parseLine(it.jsonArray) }
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    /** Picks the connected component under [tap] from a multi-part feature. */
    fun nearestComponent(components: List<List<LatLng>>, tap: LatLng): List<LatLng> =
        components.minByOrNull { distanceToLineMeters(tap, it) }.orEmpty()

    /** Minimum distance between any vertex in [points] and any segment in [line]. */
    fun distanceToLineMeters(points: List<LatLng>, line: List<LatLng>): Double {
        if (points.isEmpty() || line.isEmpty()) return Double.POSITIVE_INFINITY
        return points.minOf { distanceToLineMeters(it, line) }
    }

    fun distanceToLineMeters(point: LatLng, line: List<LatLng>): Double {
        if (line.isEmpty()) return Double.POSITIVE_INFINITY
        if (line.size == 1) return haversineMeters(point, line.first())
        var best = Double.POSITIVE_INFINITY
        for (i in 0 until line.size - 1) {
            best = minOf(best, distanceToSegmentMeters(point, line[i], line[i + 1]))
        }
        return best
    }

    private fun distanceToSegmentMeters(point: LatLng, a: LatLng, b: LatLng): Double {
        val dx = b.lon - a.lon
        val dy = b.lat - a.lat
        val lengthSq = dx * dx + dy * dy
        if (lengthSq == 0.0) return haversineMeters(point, a)
        val t = (((point.lon - a.lon) * dx + (point.lat - a.lat) * dy) / lengthSq).coerceIn(0.0, 1.0)
        return haversineMeters(point, LatLng(a.lat + dy * t, a.lon + dx * t))
    }

    fun stitch(
        seed: List<LatLng>,
        candidates: List<List<LatLng>>,
        toleranceM: Double = DEFAULT_TOLERANCE_M,
    ): List<LatLng> {
        if (seed.size < 2) return seed
        val segments = ArrayList<List<LatLng>>()
        segments += seed
        for (candidate in candidates) {
            if (candidate.size < 2) continue
            if (segments.any { sameSegment(it, candidate, toleranceM) }) continue
            segments += candidate
        }
        val used = BooleanArray(segments.size)
        used[0] = true
        var chain = seed.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            val endMatch = closestMatching(segments, used, chain.last(), toleranceM)
            if (endMatch != null) {
                val segment = segments[endMatch.second]
                // Append so the matching endpoint connects to chain.last().
                val oriented = if (endMatch.third) segment else segment.reversed()
                chain.addAll(oriented.drop(1))
                used[endMatch.second] = true
                changed = true
                continue
            }
            val startMatch = closestMatching(segments, used, chain.first(), toleranceM)
            if (startMatch != null) {
                val segment = segments[startMatch.second]
                // Prepend so the matching endpoint connects to chain.first().
                val oriented = if (startMatch.third) segment.reversed() else segment
                chain = (oriented.dropLast(1) + chain).toMutableList()
                used[startMatch.second] = true
                changed = true
            }
        }
        return dedupe(chain)
    }

    /** Finds the unused segment endpoint closest to [anchor]; third = anchor matches segment start. */
    private fun closestMatching(
        segments: List<List<LatLng>>,
        used: BooleanArray,
        anchor: LatLng,
        toleranceM: Double,
    ): Triple<Double, Int, Boolean>? {
        var best: Triple<Double, Int, Boolean>? = null
        for (i in segments.indices) {
            if (used[i] || segments[i].size < 2) continue
            val segment = segments[i]
            val startDistance = haversineMeters(anchor, segment.first())
            val endDistance = haversineMeters(anchor, segment.last())
            if (endDistance <= toleranceM && (best == null || endDistance < best.first)) {
                best = Triple(endDistance, i, false)
            }
            if (startDistance <= toleranceM && (best == null || startDistance < best.first)) {
                best = Triple(startDistance, i, true)
            }
        }
        return best
    }

    private fun sameSegment(a: List<LatLng>, b: List<LatLng>, toleranceM: Double): Boolean {
        val forward = haversineMeters(a.first(), b.first()) <= toleranceM &&
            haversineMeters(a.last(), b.last()) <= toleranceM
        val reverse = haversineMeters(a.first(), b.last()) <= toleranceM &&
            haversineMeters(a.last(), b.first()) <= toleranceM
        return forward || reverse
    }

    private fun dedupe(points: List<LatLng>): List<LatLng> {
        val out = ArrayList<LatLng>(points.size)
        for (point in points) {
            if (out.isEmpty() || haversineMeters(out.last(), point) > 1.0) out += point
        }
        return out
    }
}
