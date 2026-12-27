package com.rpbritton.mapapp.core.data.tiles

import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileCoord
import com.rpbritton.mapapp.core.model.TileFetch

/** Fetches a tile from the network or a configured overlay source. */
fun interface TileUpstream {
    suspend fun fetch(source: String, coord: TileCoord): TileFetch
}

/** Fetches overlay (heatmap) tiles for one provider + URL. */
interface OverlayTileSource {
    /** Cache key, e.g. `overlay:direct:<urlHash>`. */
    val sourceKey: String

    suspend fun fetch(coord: TileCoord): TileFetch
}

fun interface OverlayTileSourceProvider {
    fun forSource(source: String): OverlayTileSource?
}

/** Routes tile requests to configured map sources or overlay sources. */
class AppTileUpstream(
    private val mapSources: MapSourceResolver,
    private val overlays: OverlayTileSourceProvider,
) : TileUpstream {
    override suspend fun fetch(source: String, coord: TileCoord): TileFetch {
        if (TileCatalog.isOverlay(source)) {
            return overlays.forSource(source)?.fetch(coord) ?: TileFetch.NotFound
        }
        return mapSources.fetch(source, coord) ?: TileFetch.NotFound
    }
}
