package com.rpbritton.mapapp.core.model

/** Distance/elevation summary for a tapped vector trail. */
data class TrailProfile(
    val distanceM: Double,
    val ascentM: Double,
    val descentM: Double,
    val minEleM: Double?,
    val maxEleM: Double?,
    val samples: List<ElevationSample>,
) {
    val hasElevation: Boolean get() = samples.size >= 2
}

/** A position sampled along a trail polyline at a known distance from the start. */
data class TrailProfilePoint(
    val distanceM: Double,
    val latLng: LatLng,
)

/**
 * Pure polyline sampling and elevation-statistic helpers used when a trail is tapped on the map.
 * Kept free of Android/DEM APIs so it can be tested with a synthetic elevation function.
 */
object TrailProfileBuilder {
    const val DEFAULT_SPACING_M = 12.0
    const val DEFAULT_MAX_SAMPLES = 320
    private const val ASCENT_EPSILON_M = 0.5

    /** Walks [points] and returns coordinates spaced roughly [spacingM] apart, including both ends. */
    fun sampleLine(
        points: List<LatLng>,
        spacingM: Double = DEFAULT_SPACING_M,
        maxSamples: Int = DEFAULT_MAX_SAMPLES,
    ): List<TrailProfilePoint> {
        if (points.size < 2) return emptyList()
        val cumulative = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cumulative[i] = cumulative[i - 1] + haversineMeters(points[i - 1], points[i])
        }
        val total = cumulative.last()
        if (total <= 0.0) return emptyList()
        val count = ((total / spacingM).toInt() + 1).coerceIn(2, maxSamples.coerceAtLeast(2))
        val step = total / (count - 1)
        val out = ArrayList<TrailProfilePoint>(count)
        var segment = 0
        for (i in 0 until count) {
            val target = (i * step).coerceAtMost(total)
            while (segment < points.size - 2 && cumulative[segment + 1] < target) segment++
            val segStart = cumulative[segment]
            val segLen = cumulative[segment + 1] - segStart
            val fraction = if (segLen <= 0.0) 0.0 else ((target - segStart) / segLen).coerceIn(0.0, 1.0)
            val a = points[segment]
            val b = points[segment + 1]
            out += TrailProfilePoint(
                distanceM = target,
                latLng = LatLng(
                    lat = a.lat + (b.lat - a.lat) * fraction,
                    lon = a.lon + (b.lon - a.lon) * fraction,
                ),
            )
        }
        return out
    }

    /** Builds stats/profile from sampled points and corresponding elevations (null where missing). */
    fun build(
        sampled: List<TrailProfilePoint>,
        elevationsM: List<Double?>,
    ): TrailProfile? {
        if (sampled.size < 2) return null
        require(sampled.size == elevationsM.size) { "sampled and elevationsM must match" }
        val samples = ArrayList<ElevationSample>(sampled.size)
        var prevEle: Double? = null
        var ascent = 0.0
        var descent = 0.0
        var minEle: Double? = null
        var maxEle: Double? = null
        for (i in sampled.indices) {
            val ele = elevationsM[i] ?: continue
            samples += ElevationSample(
                distanceM = sampled[i].distanceM,
                eleM = ele,
                lat = sampled[i].latLng.lat,
                lon = sampled[i].latLng.lon,
            )
            minEle = if (minEle == null) ele else minOf(minEle, ele)
            maxEle = if (maxEle == null) ele else maxOf(maxEle, ele)
            val prev = prevEle
            if (prev != null) {
                val delta = ele - prev
                if (delta >= ASCENT_EPSILON_M) ascent += delta else if (delta <= -ASCENT_EPSILON_M) descent -= delta
            }
            prevEle = ele
        }
        return TrailProfile(
            distanceM = sampled.last().distanceM,
            ascentM = ascent,
            descentM = descent,
            minEleM = minEle,
            maxEleM = maxEle,
            samples = samples,
        )
    }

    /** Convenience for tests and offline callers with a synchronous elevation lookup. */
    fun profile(
        points: List<LatLng>,
        elevationAt: (LatLng) -> Double?,
    ): TrailProfile? {
        val sampled = sampleLine(points)
        return build(sampled, sampled.map { elevationAt(it.latLng) })
    }
}
