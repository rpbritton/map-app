package com.rpbritton.mapapp.core.model

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** A WGS84 coordinate. */
data class LatLng(val lat: Double, val lon: Double)

/** A north-east geographic bounding box in degrees. */
data class GeoBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    val center: LatLng get() = LatLng((south + north) / 2.0, (west + east) / 2.0)

    val latitudeSpan: Double get() = (north - south).coerceAtLeast(0.0)
    val isValid: Boolean get() = south <= north && west <= east && south >= -90 && north <= 90

    fun contains(point: LatLng): Boolean =
        point.lat in south..north && point.lon in west..east

    fun intersects(other: GeoBounds): Boolean =
        west <= other.east && east >= other.west && south <= other.north && north >= other.south

    /**
     * Expands the box by [km] on every side. Longitude padding is adjusted by cos(latitude) so the
     * corridor is roughly [km] wide on the ground; results are clamped to valid Web Mercator bounds.
     */
    fun expandByKm(km: Double): GeoBounds {
        require(km >= 0) { "Buffer must not be negative: $km" }
        val latPad = km / KM_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(center.lat)).coerceAtLeast(MIN_COS_LAT)
        val lonPad = km / (KM_PER_DEGREE_LAT * cosLat)
        return GeoBounds(
            south = max(SOUTH_MERCATOR, south - latPad),
            west = max(-180.0, west - lonPad),
            north = min(NORTH_MERCATOR, north + latPad),
            east = min(180.0, east + lonPad),
        )
    }

    fun union(other: GeoBounds): GeoBounds = GeoBounds(
        south = min(south, other.south),
        west = min(west, other.west),
        north = max(north, other.north),
        east = max(east, other.east),
    )

    companion object {
        const val KM_PER_DEGREE_LAT = 111.32
        private const val SOUTH_MERCATOR = -85.05112878
        private const val NORTH_MERCATOR = 85.05112878
        private const val MIN_COS_LAT = 0.01

        fun of(points: List<LatLng>): GeoBounds {
            require(points.isNotEmpty()) { "Cannot compute bounds of an empty track" }
            var south = Double.POSITIVE_INFINITY
            var west = Double.POSITIVE_INFINITY
            var north = Double.NEGATIVE_INFINITY
            var east = Double.NEGATIVE_INFINITY
            for (p in points) {
                south = min(south, p.lat)
                north = max(north, p.lat)
                west = min(west, p.lon)
                east = max(east, p.lon)
            }
            return GeoBounds(south, west, north, east)
        }
    }
}

/** Great-circle distance in metres between two coordinates. */
fun haversineMeters(a: LatLng, b: LatLng): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val sinLat = kotlin.math.sin(dLat / 2)
    val sinLon = kotlin.math.sin(dLon / 2)
    val h = sinLat * sinLat + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sinLon * sinLon
    return 2 * EARTH_RADIUS_M * kotlin.math.asin(min(1.0, kotlin.math.sqrt(h)))
}

/** Initial bearing in degrees clockwise from north (0..360) from [from] to [to]. */
fun initialBearingDegrees(from: LatLng, to: LatLng): Double {
    val lat1 = Math.toRadians(from.lat)
    val lat2 = Math.toRadians(to.lat)
    val dLon = Math.toRadians(to.lon - from.lon)
    val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
    val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) -
        kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
    return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
}

private const val EARTH_RADIUS_M = 6_371_008.8
