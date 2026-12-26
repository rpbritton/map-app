package com.rpbritton.mapapp.core.data.offline

import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.OfflineEstimate
import com.rpbritton.mapapp.core.model.OfflineSourceRange
import com.rpbritton.mapapp.core.model.OfflineSpec
import com.rpbritton.mapapp.core.model.SlippyTiles
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.TileKey

/**
 * Turns a route's bounds + a buffer into the exact set of tiles needed offline.
 *
 * Pure functions only: the downloader, the estimator, and tests all use the same math.
 */
object CorridorCalculator {

    fun corridorBounds(routeBounds: GeoBounds, bufferKm: Int): GeoBounds =
        routeBounds.expandByKm(bufferKm.toDouble())

    /**
     * Builds the offline spec. [extraOverlaySources] are cache keys of enabled raster layer
     * sources; [overlayZoomRanges] overrides their default zoom range (from layer settings).
     * [coreZoomRanges] comes from profile offline settings and defaults to the built-in fallback.
     */
    fun spec(
        routeBounds: GeoBounds,
        bufferKm: Int,
        extraOverlaySources: List<String> = emptyList(),
        overlayZoomRanges: Map<String, IntRange> = emptyMap(),
        coreZoomRanges: Map<String, IntRange> = TileCatalog.offlineZoomRanges,
    ): OfflineSpec {
        val effectiveBufferKm = bufferKm.coerceAtLeast(0)
        val bounds = corridorBounds(routeBounds, effectiveBufferKm)
        val ranges = TileCatalog.coreSources.mapNotNull { source ->
            coreZoomRanges[source]?.let { OfflineSourceRange(source, it.first, it.last) }
        }.toMutableList()
        for (overlay in extraOverlaySources.distinct()) {
            val zoom = overlayZoomRanges[overlay] ?: (OVERLAY_MIN_ZOOM..OVERLAY_MAX_ZOOM)
            ranges += OfflineSourceRange(overlay, zoom.first, zoom.last)
        }
        return OfflineSpec(bounds = bounds, bufferKm = effectiveBufferKm.toDouble(), ranges = ranges)
    }

    /** Estimated size before downloading (tile counts × typical bytes per tile). */
    fun estimate(
        routeBounds: GeoBounds,
        bufferKm: Int,
        extraOverlaySources: List<String> = emptyList(),
        overlayZoomRanges: Map<String, IntRange> = emptyMap(),
        coreZoomRanges: Map<String, IntRange> = TileCatalog.offlineZoomRanges,
        estimatedBytesPerTile: Map<String, Int> = TileCatalog.estimatedTileBytes,
        overlayBytesPerTile: Int = OVERLAY_BYTES_PER_TILE,
    ): OfflineEstimate {
        val spec = spec(routeBounds, bufferKm, extraOverlaySources, overlayZoomRanges, coreZoomRanges)
        var count = 0
        var bytes = 0L
        for (range in spec.ranges) {
            val perTile = when {
                TileCatalog.isOverlay(range.source) -> overlayBytesPerTile
                else -> estimatedBytesPerTile[range.source] ?: TileCatalog.DEFAULT_ESTIMATE_BYTES_PER_TILE
            }
            for (z in range.minZoom..range.maxZoom) {
                val n = SlippyTiles.tileCount(spec.bounds, z)
                count += n
                bytes += n.toLong() * perTile
            }
        }
        return OfflineEstimate(bufferKm = bufferKm, tileCount = count, estimatedBytes = bytes, bounds = spec.bounds)
    }

    /** Deduplicated keys covered by [spec], preserving deterministic order (source, zoom, x, y). */
    fun keys(spec: OfflineSpec): List<TileKey> {
        val seen = LinkedHashSet<TileKey>()
        for (range in spec.ranges) {
            for (z in range.minZoom..range.maxZoom) {
                for (coord in SlippyTiles.tilesCovering(spec.bounds, z)) {
                    seen += TileKey(range.source, coord)
                }
            }
        }
        return seen.toList()
    }

    const val OVERLAY_MIN_ZOOM = 11
    const val OVERLAY_MAX_ZOOM = 15
    private const val OVERLAY_BYTES_PER_TILE = 25_000
}
