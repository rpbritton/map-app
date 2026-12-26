package com.rpbritton.mapapp.core.model

/** Where a route came from. */
enum class RouteSourceKind {
    SAMPLE,
    LOCAL_FILE,
}

/** GPX points in creation order; a track can have multiple segments but we keep one list of points. */
data class GpxPoint(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val timeEpochMs: Long? = null,
) {
    val latLng: LatLng get() = LatLng(lat, lon)
}

/** A named point of interest embedded in a GPX file (`<wpt>`). */
data class GpxWaypoint(
    val lat: Double,
    val lon: Double,
    val name: String? = null,
    val description: String? = null,
    val type: String? = null,
    val sym: String? = null,
    val ele: Double? = null,
) {
    val latLng: LatLng get() = LatLng(lat, lon)

    /** Short label for map display, falling back to type/symbol when the waypoint is unnamed. */
    val label: String get() = name ?: type ?: sym ?: ""
}

data class GpxTrack(
    val name: String?,
    val description: String?,
    val points: List<GpxPoint>,
    val waypoints: List<GpxWaypoint> = emptyList(),
) {
    val latLngs: List<LatLng> by lazy { points.map { it.latLng } }
}

data class RouteStats(
    val distanceM: Double,
    val ascentM: Double,
    val descentM: Double,
    val minEleM: Double?,
    val maxEleM: Double?,
)

/**
 * One point on the distance/elevation profile used by the elevation chart. GPS samples also carry
 * their coordinates so scrubbing the profile can place a marker on the map.
 */
data class ElevationSample(
    val distanceM: Double,
    val eleM: Double,
    val lat: Double? = null,
    val lon: Double? = null,
) {
    val latLng: LatLng? get() = if (lat != null && lon != null) LatLng(lat, lon) else null
}

/** A waypoint projected onto an elevation profile, ready to draw as a pin on the chart. */
data class ElevationMarker(
    val distanceM: Double,
    val eleM: Double,
)

/** Pure profile interpolation + viewport slicing used by zoom/pan/scrub on elevation charts. */
object ElevationProfile {
    /** Linearly interpolates elevation and coordinates at [distanceM] along [samples]. */
    fun sampleAt(samples: List<ElevationSample>, distanceM: Double): ElevationSample? {
        if (samples.isEmpty()) return null
        if (distanceM <= samples.first().distanceM) return samples.first()
        if (distanceM >= samples.last().distanceM) return samples.last()
        var lo = 0
        var hi = samples.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (samples[mid].distanceM <= distanceM) lo = mid else hi = mid
        }
        val a = samples[lo]
        val b = samples[hi]
        val span = b.distanceM - a.distanceM
        val f = if (span <= 0.0) 0.0 else ((distanceM - a.distanceM) / span).coerceIn(0.0, 1.0)
        return ElevationSample(
            distanceM = distanceM,
            eleM = a.eleM + (b.eleM - a.eleM) * f,
            lat = a.lat?.let { latA -> b.lat?.let { latB -> latA + (latB - latA) * f } },
            lon = a.lon?.let { lonA -> b.lon?.let { lonB -> lonA + (lonB - lonA) * f } },
        )
    }

    /**
     * Projects GPX [waypoints] onto the nearest point of the route polyline and returns their
     * distance/elevation positions on the profile. Waypoints only project when samples carry
     * coordinates (GPX tracks always do; synthetic trail profiles do not).
     */
    fun waypointMarkers(samples: List<ElevationSample>, waypoints: List<GpxWaypoint>): List<ElevationMarker> {
        if (samples.size < 2 || waypoints.isEmpty()) return emptyList()
        val out = ArrayList<ElevationMarker>(waypoints.size)
        for (waypoint in waypoints) {
            var bestDist2 = Double.MAX_VALUE
            var bestDistanceM = Double.NaN
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                val aLat = a.lat ?: continue
                val aLon = a.lon ?: continue
                val bLat = b.lat ?: continue
                val bLon = b.lon ?: continue
                val mPerLat = 111_320.0
                val mPerLon = mPerLat * kotlin.math.cos(Math.toRadians((aLat + bLat) / 2.0))
                val bx = (bLon - aLon) * mPerLon
                val by = (bLat - aLat) * mPerLat
                val px = (waypoint.lon - aLon) * mPerLon
                val py = (waypoint.lat - aLat) * mPerLat
                val len2 = bx * bx + by * by
                val t = if (len2 <= 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
                val dx = px - t * bx
                val dy = py - t * by
                val dist2 = dx * dx + dy * dy
                if (dist2 < bestDist2) {
                    bestDist2 = dist2
                    bestDistanceM = a.distanceM + t * (b.distanceM - a.distanceM)
                }
            }
            if (!bestDistanceM.isNaN()) {
                val ele = sampleAt(samples, bestDistanceM)?.eleM ?: samples.first().eleM
                out += ElevationMarker(bestDistanceM, ele)
            }
        }
        return out
    }

    /** Samples inside [startM, endM] including interpolated edge points so scrolling is smooth. */
    fun visibleSamples(samples: List<ElevationSample>, startM: Double, endM: Double): List<ElevationSample> {
        if (samples.size < 2 || endM <= startM) return emptyList()
        val out = ArrayList<ElevationSample>()
        sampleAt(samples, startM)?.let(out::add)
        for (s in samples) {
            if (s.distanceM > startM && s.distanceM < endM) out.add(s)
        }
        sampleAt(samples, endM)?.let { if (out.isEmpty() || it.distanceM > out.last().distanceM) out.add(it) }
        return out
    }
}

data class Route(
    val id: String,
    val name: String,
    val description: String?,
    val source: RouteSourceKind,
    val localPath: String,
    val bounds: GeoBounds,
    val stats: RouteStats,
    val elevationProfile: List<ElevationSample>,
    val offlineState: OfflineState,
    val offlineBytes: Long = 0,
    val offlineTileCount: Int = 0,
    val offlineProgress: Float? = null,
    val offlineError: String? = null,
    val hintsCached: Boolean = false,
    val createdAtEpochMs: Long = 0,
) {
    val isOffline: Boolean get() = offlineState == OfflineState.READY
}
