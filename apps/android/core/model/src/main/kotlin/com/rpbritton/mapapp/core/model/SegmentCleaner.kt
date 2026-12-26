package com.rpbritton.mapapp.core.model

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Tunable thresholds for [SegmentCleaner]; profiles/layers may override any value. */
data class SegmentCleanupOptions(
    val minPointSpacingMeters: Double = 1.5,
    val minSegmentLengthMeters: Double = 12.0,
    val simplifyToleranceMeters: Double = 2.0,
    val sampleStepMeters: Double = 12.0,
    val matchToleranceMeters: Double = 18.0,
    val overlapThreshold: Double = 0.85,
)

/**
 * Cleans raw segment trajectories and merges overlapping duplicates so a busy trail network does
 * not stack the same line/chevrons many times. Reverse duplicates become one feature marked
 * [TrailSegment.bidirectional]; near-identical overlaps keep the longest geometry.
 */
object SegmentCleaner {
    private const val EARTH_RADIUS_M = 6371008.8

    fun clean(
        segments: List<TrailSegment>,
        cleanup: Boolean = true,
        dedupe: Boolean = true,
        options: SegmentCleanupOptions = SegmentCleanupOptions(),
    ): List<TrailSegment> {
        val sanitized = segments.mapNotNull { normalize(it, cleanup, options) }
        if (!dedupe || sanitized.size < 2) return sanitized

        val clusters = ArrayList<MutableList<TrailSegment>>()
        for (segment in sanitized) {
            val cluster = clusters.firstOrNull { members ->
                val representative = members.maxByOrNull { lengthMeters(it.points) } ?: return@firstOrNull false
                sameGeometry(segment, representative, options)
            }
            if (cluster != null) cluster += segment else clusters += mutableListOf(segment)
        }
        return clusters.map(::merge)
    }

    private fun normalize(segment: TrailSegment, cleanup: Boolean, options: SegmentCleanupOptions): TrailSegment? {
        var points = removeNearDuplicates(segment.points, options.minPointSpacingMeters)
        if (cleanup) points = simplify(points, options.simplifyToleranceMeters)
        if (points.size < 2) return null
        val length = lengthMeters(points)
        if (cleanup && length < options.minSegmentLengthMeters) return null
        return segment.copy(points = points)
    }

    private fun merge(members: List<TrailSegment>): TrailSegment {
        val representative = members.maxByOrNull { lengthMeters(it.points) } ?: members.first()
        var hasForward = true
        var hasReverse = representative.bidirectional
        for (member in members) {
            if (member === representative) continue
            if (isReversed(member, representative)) hasReverse = true else hasForward = true
        }
        val name = representative.name?.takeIf { it.isNotBlank() }
            ?: members.firstNotNullOfOrNull { it.name?.takeIf(String::isNotBlank) }
        return representative.copy(
            name = name,
            bidirectional = hasForward && hasReverse,
        )
    }

    private fun removeNearDuplicates(points: List<LatLng>, minSpacingM: Double): List<LatLng> {
        if (points.size < 2) return points
        val out = ArrayList<LatLng>(points.size)
        out += points.first()
        for (i in 1 until points.size) {
            val point = points[i]
            if (distanceMeters(out.last(), point) >= minSpacingM) out += point
        }
        val last = points.last()
        if (out.size >= 2 && out.last() != last) {
            if (distanceMeters(out.last(), last) < minSpacingM) {
                out[out.size - 1] = last
            } else {
                out += last
            }
        }
        return out
    }

    /** Douglas-Peucker simplification in local metres. */
    private fun simplify(points: List<LatLng>, toleranceM: Double): List<LatLng> {
        if (points.size <= 2) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.add(0 to points.size - 1)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            var maxDist = 0.0
            var index = -1
            for (i in start + 1 until end) {
                val d = distanceToSegmentMeters(points[i], points[start], points[end])
                if (d > maxDist) {
                    maxDist = d
                    index = i
                }
            }
            if (index >= 0 && maxDist > toleranceM) {
                keep[index] = true
                stack.add(start to index)
                stack.add(index to end)
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    private fun sameGeometry(a: TrailSegment, b: TrailSegment, options: SegmentCleanupOptions): Boolean =
        coverage(a.points, b.points, options) >= options.overlapThreshold ||
            coverage(b.points, a.points, options) >= options.overlapThreshold

    /** Fraction of points sampled along [line] that lie within tolerance of [reference]. */
    private fun coverage(line: List<LatLng>, reference: List<LatLng>, options: SegmentCleanupOptions): Double {
        val samples = sample(line, options.sampleStepMeters)
        if (samples.isEmpty()) return 0.0
        val matched = samples.count { point ->
            distanceToPolylineMeters(point, reference) <= options.matchToleranceMeters
        }
        return matched.toDouble() / samples.size
    }

    private fun sample(points: List<LatLng>, stepMeters: Double): List<LatLng> {
        if (points.size < 2) return points
        val out = ArrayList<LatLng>()
        out += points.first()
        val step = stepMeters.coerceAtLeast(0.1)
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val length = distanceMeters(a, b)
            val steps = max(1, ceil(length / step).toInt())
            for (s in 1..steps) {
                val t = s.toDouble() / steps
                out += LatLng(
                    lat = a.lat + (b.lat - a.lat) * t,
                    lon = a.lon + (b.lon - a.lon) * t,
                )
            }
        }
        return out
    }

    private fun isReversed(segment: TrailSegment, reference: TrailSegment): Boolean {
        val forward = distanceMeters(segment.points.first(), reference.points.first()) +
            distanceMeters(segment.points.last(), reference.points.last())
        val reverse = distanceMeters(segment.points.first(), reference.points.last()) +
            distanceMeters(segment.points.last(), reference.points.first())
        return reverse < forward
    }

    private fun lengthMeters(points: List<LatLng>): Double {
        var total = 0.0
        for (i in 0 until points.size - 1) total += distanceMeters(points[i], points[i + 1])
        return total
    }

    private fun distanceToPolylineMeters(point: LatLng, line: List<LatLng>): Double {
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            best = min(best, distanceToSegmentMeters(point, line[i], line[i + 1]))
        }
        return best
    }

    /** Distance from [point] to segment [a]-[b], projected locally around [point]. */
    private fun distanceToSegmentMeters(point: LatLng, a: LatLng, b: LatLng): Double {
        val cosLat = cos(Math.toRadians(point.lat))
        fun xy(p: LatLng): Pair<Double, Double> {
            val x = Math.toRadians(p.lon - point.lon) * EARTH_RADIUS_M * cosLat
            val y = Math.toRadians(p.lat - point.lat) * EARTH_RADIUS_M
            return x to y
        }
        val (ax, ay) = xy(a)
        val (bx, by) = xy(b)
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 1e-9) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + dx * t
        val cy = ay + dy * t
        return hypot(cx, cy)
    }

    private fun distanceMeters(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.lon - a.lon)
        val sinLat = kotlin.math.sin(dLat / 2)
        val sinLon = kotlin.math.sin(dLon / 2)
        val h = sinLat * sinLat + kotlin.math.cos(lat1) * kotlin.math.cos(lat2) * sinLon * sinLon
        return 2 * EARTH_RADIUS_M * kotlin.math.asin(min(1.0, kotlin.math.sqrt(h)))
    }
}
