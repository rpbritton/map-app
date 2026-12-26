package com.rpbritton.mapapp.core.model

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/** A Web Mercator / slippy-map tile address. All sources in the app use XYZ (y grows south). */
data class TileCoord(val z: Int, val x: Int, val y: Int) {
    init {
        require(z in 0..MAX_ZOOM) { "Zoom out of range: $z" }
        val n = 1 shl z
        require(x in 0 until n) { "Tile x out of range: $x at z=$z" }
        require(y in 0 until n) { "Tile y out of range: $y at z=$z" }
    }

    /** MBTiles stores rows bottom-up (TMS). */
    val tmsY: Int get() = (1 shl z) - 1 - y

    companion object {
        const val MAX_ZOOM = 22
    }
}

/** Pure slippy-map math shared by the corridor calculator, tile server and tests. */
object SlippyTiles {
    private const val MAX_LAT = 85.05112878

    fun lonToTileX(lon: Double, z: Int): Int {
        val n = 1 shl z
        val x = floor((lon.coerceIn(-180.0, 180.0) + 180.0) / 360.0 * n).toInt()
        return x.coerceIn(0, n - 1)
    }

    fun latToTileY(lat: Double, z: Int): Int {
        val n = 1 shl z
        val clamped = lat.coerceIn(-MAX_LAT, MAX_LAT)
        val rad = Math.toRadians(clamped)
        val y = floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n).toInt()
        return y.coerceIn(0, n - 1)
    }

    fun tileXToLon(x: Int, z: Int): Double = (x.toDouble() / (1 shl z)) * 360.0 - 180.0

    fun tileYToLat(y: Int, z: Int): Double {
        val n = PI - 2.0 * PI * y.toDouble() / (1 shl z)
        return Math.toDegrees(atan(sinh(n)))
    }

    fun tileBounds(coord: TileCoord): GeoBounds = GeoBounds(
        south = tileYToLat(coord.y + 1, coord.z),
        west = tileXToLon(coord.x, coord.z),
        north = tileYToLat(coord.y, coord.z),
        east = tileXToLon(coord.x + 1, coord.z),
    )

    /** Every tile at [z] intersecting [bounds], in row-major order. */
    fun tilesCovering(bounds: GeoBounds, z: Int): List<TileCoord> {
        require(bounds.isValid) { "Invalid bounds: $bounds" }
        val minX = lonToTileX(bounds.west, z)
        val maxX = lonToTileX(bounds.east, z)
        val minY = latToTileY(bounds.north, z)
        val maxY = latToTileY(bounds.south, z)
        val out = ArrayList<TileCoord>((maxX - minX + 1) * (maxY - minY + 1))
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                out += TileCoord(z, x, y)
            }
        }
        return out
    }

    fun tileCount(bounds: GeoBounds, z: Int): Int {
        val minX = lonToTileX(bounds.west, z)
        val maxX = lonToTileX(bounds.east, z)
        val minY = latToTileY(bounds.north, z)
        val maxY = latToTileY(bounds.south, z)
        return (maxX - minX + 1) * (maxY - minY + 1)
    }
}
