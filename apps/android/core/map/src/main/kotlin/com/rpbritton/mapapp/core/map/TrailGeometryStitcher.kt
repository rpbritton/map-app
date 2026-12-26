package com.rpbritton.mapapp.core.map

import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.haversineMeters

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
        return !selectedName.isNullOrBlank() &&
            candidateName == selectedName &&
            candidateClass == selectedClass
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
