package com.rpbritton.mapapp.core.data.tiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.rpbritton.mapapp.core.model.SlippyTiles
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch
import com.rpbritton.mapapp.core.model.TileKey
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Point elevation lookup used by trail profiling; swappable independently of the vector source. */
fun interface ElevationSource {
    suspend fun elevationM(lat: Double, lon: Double): Double?
}

/**
 * Samples elevation from bundled Mapzen Terrarium DEM tiles. The same tiles feed the map's
 * hillshade; decoding them locally lets a tapped trail get a distance/elevation profile even
 * when the map is fully offline.
 */
class MbtilesElevationSource(
    private val upstream: TileUpstream,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val tileStore: TileStore? = null,
) : ElevationSource {
    private val cache = ConcurrentHashMap<TileCoord, Bitmap>()

    override suspend fun elevationM(lat: Double, lon: Double): Double? = withContext(io) {
        for (z in ZOOMS) {
            val coord = TileCoord(z, SlippyTiles.lonToTileX(lon, z), SlippyTiles.latToTileY(lat, z))
            val bitmap = tileBitmap(coord) ?: continue
            val bounds = SlippyTiles.tileBounds(coord)
            val fx = ((lon - bounds.west) / (bounds.east - bounds.west)).coerceIn(0.0, 0.999999)
            val fy = ((bounds.north - lat) / (bounds.north - bounds.south)).coerceIn(0.0, 0.999999)
            val px = (fx * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val py = (fy * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            val pixel = bitmap.getPixel(px, py)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            return@withContext (r * 256.0 + g + b / 256.0) - 32768.0
        }
        null
    }

    private suspend fun tileBitmap(coord: TileCoord): Bitmap? {
        cache[coord]?.let { return it }
        val key = TileKey(TileCatalog.SOURCE_TERRAIN, coord)
        val bytes = tileStore?.get(key)?.bytes
            ?: (upstream.fetch(TileCatalog.SOURCE_TERRAIN, coord) as? TileFetch.Data)?.tile?.bytes
            ?: return null
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return null
        if (cache.size > 32) cache.clear()
        cache[coord] = bitmap
        return bitmap
    }

    private companion object {
        val ZOOMS = intArrayOf(13, 12, 11, 10, 9, 8)
    }
}
